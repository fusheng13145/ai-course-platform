package com.aicourse.knowledge.domain;

import com.aicourse.knowledge.infrastructure.kg.KnowledgeGraphContract;

import com.aicourse.knowledge.model.RelationType;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.knowledge.model.KnowledgePointRelation;
import com.aicourse.shared.web.ContractPaths;
import com.aicourse.knowledge.domain.KnowledgePointRelationService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 知识图谱<b>本地占位实现</b>（当前阶段默认）。
 * <p>
 * 不依赖任何 Python 服务，完全基于消费侧 MySQL 的 {@code knowledge_points} /
 * {@code knowledge_point_relations} 完成：
 * <ul>
 *   <li>{@link #planLearningPath} —— 仅沿 PREREQUISITE / FOLLOW_UP 的有向边做 BFS；
 *       无先修路径时才用 RELATED 生成“参考路径”，章节/归属边永不参与；</li>
 *   <li>{@link #ingest} —— 仅确认消费侧该课程知识点数量（不真正摄取至引擎）；</li>
 *   <li>{@link #getSubGraph} —— 直接返回消费侧该课程的知识点节点与关系边；</li>
 *   <li>{@link #healthCheck} —— 返回 false（无 Python 引擎）。</li>
 * </ul>
 * 这是「当前阶段仅实现接口定义与占位逻辑，不依赖具体 Python 实现」的落地：系统默认以本类运行，
 * 接入 Python 8001 后经 {@code knowledge-graph.enabled=true} 切换为 {@link HttpKnowledgeGraphProvider}。
 * </p>
 */
@Slf4j
public class LocalKnowledgeGraphProvider implements KnowledgeGraphContract {

    /** 请求未指定跳数（{@code <=0}）时的语义：不设上限，直接给出真实最短路径。 */
    private static final int UNLIMITED_HOPS = Integer.MAX_VALUE;

    /** 真正能构成学习先后顺序的关系；章节/归属/包含边一律不参与。 */
    private static final Set<RelationType> LEARNING_RELATIONS =
            EnumSet.of(RelationType.PREREQUISITE, RelationType.FOLLOW_UP);

    /** 先修路径不存在时的参考路径：只允许 RELATED，且明确标注“不代表学习先后顺序”。 */
    private static final Set<RelationType> REFERENCE_RELATIONS =
            EnumSet.of(RelationType.RELATED);

    private final KnowledgePointService knowledgePointService;
    private final KnowledgePointRelationService relationService;
    /** 仅用于 {@link #getSubGraph} 的子图扩图跳数缺省值（GraphRAG 语境，与路径规划无关）。 */
    private final int defaultMaxHops;

    public LocalKnowledgeGraphProvider(KnowledgePointService knowledgePointService,
                                       KnowledgePointRelationService relationService,
                                       int defaultMaxHops) {
        this.knowledgePointService = knowledgePointService;
        this.relationService = relationService;
        this.defaultMaxHops = Math.max(defaultMaxHops, 1);
    }

    @Override
    public HealthStatus healthCheck() {
        // 本地占位无 Python 引擎，健康状态恒为 false（由 HttpKnowledgeGraphProvider 探活远端）
        return new HealthStatus(false);
    }

    @Override
    public PathPlanResult planLearningPath(PathPlanRequest request) {
        long sourceId = request.sourceId() == null ? -1 : request.sourceId();
        long targetId = request.targetId() == null ? -1 : request.targetId();
        int maxHops = request.maxHops() > 0 ? request.maxHops() : UNLIMITED_HOPS;

        if (request.sourceId() == null || request.targetId() == null) {
            return notFound(request.sourceId(), request.targetId(), "起点或目标知识点ID为空");
        }

        // 按起点知识点归属课程隔离关系加载：既避免每次全表加载所有课程关系（O(全表)），
        // 也消除跨课程知识点被错误连通的风险（BFS 仅在同课程关系图上运行）。
        // 起点知识点不存在/归属课程未知时回退全量加载，保持占位场景可用性。
        Long sourceCourseId = null;
        try {
            KnowledgePoint sourcePoint = knowledgePointService.getById(sourceId);
            if (sourcePoint != null) {
                sourceCourseId = sourcePoint.getCourseId();
            }
        } catch (Exception e) {
            log.debug("本地路径规划查询起点知识点归属课程失败：{}", e.getMessage());
        }

        List<KnowledgePointRelation> allRelations = sourceCourseId != null
                ? safeList(relationService.listByCourse(sourceCourseId))
                : safeList(relationService.list());
        Set<Long> coursePointIds = loadCoursePointIds(sourceCourseId);
        List<KnowledgePointRelation> scopedRelations = scopeRelations(allRelations, coursePointIds);

        // 第一优先级：只走 PREREQUISITE / FOLLOW_UP 的有向边。
        // 这是“学习路径”与“图上最短路”的分界线：BELONGS_TO / CONTAINS_CHAPTER 等
        // 目录边即使跳数更少，也绝不能把学生从一章“传送”到另一章。
        SearchResult learning = shortestPath(
                buildAdjacency(scopedRelations, LEARNING_RELATIONS, true), sourceId, targetId);
        if (learning.reachable()) {
            if (learning.hops() > maxHops) {
                return notFound(request.sourceId(), request.targetId(),
                        "先修路径需 " + learning.hops() + " 跳，超过所设上限 " + maxHops + " 跳");
            }
            return new PathPlanResult(request.sourceId(), request.targetId(), learning.path(),
                    buildPathEdges(learning.path(), scopedRelations, LEARNING_RELATIONS, true),
                    learning.hops(), true, Mode.LOCAL,
                    "按先修/后继关系规划（不经过章节/归属边）");
        }

        // 第二优先级：没有先修路径时，只允许 RELATED 作无向参考路径，
        // 并在 note 中明确“不代表学习先后顺序”。绝不把目录边混进来充数。
        SearchResult reference = shortestPath(
                buildAdjacency(scopedRelations, REFERENCE_RELATIONS, false), sourceId, targetId);
        if (reference.reachable()) {
            if (reference.hops() > maxHops) {
                return notFound(request.sourceId(), request.targetId(),
                        "相关参考路径需 " + reference.hops() + " 跳，超过所设上限 " + maxHops + " 跳");
            }
            return new PathPlanResult(request.sourceId(), request.targetId(), reference.path(),
                    buildPathEdges(reference.path(), scopedRelations, REFERENCE_RELATIONS, false),
                    reference.hops(), true, Mode.LOCAL,
                    "未找到先修路径，已按相关关系给出参考路径；该路径不代表学习先后顺序");
        }

        return notFound(request.sourceId(), request.targetId(),
                "先修/后继关系与相关关系中均未找到可达路径");
    }

    /**
     * 从关系表构建遍历图。
     *
     * @param directed true：只允许 source → target（先修/后继）；false：双向（相关参考路径）
     */
    private Map<Long, List<Edge>> buildAdjacency(List<KnowledgePointRelation> relations,
                                                  Set<RelationType> allowed,
                                                  boolean directed) {
        Map<Long, List<Edge>> adj = new HashMap<>();
        for (KnowledgePointRelation relation : relations) {
            if (relation == null || relation.getSourceId() == null || relation.getTargetId() == null) {
                continue;
            }
            RelationType type = RelationType.known(relation.getRelationType());
            if (type == null || !allowed.contains(type)) {
                continue;
            }
            adj.computeIfAbsent(relation.getSourceId(), key -> new ArrayList<>())
                    .add(new Edge(relation.getSourceId(), relation.getTargetId(), type.code()));
            if (!directed) {
                adj.computeIfAbsent(relation.getTargetId(), key -> new ArrayList<>())
                        .add(new Edge(relation.getTargetId(), relation.getSourceId(), type.code()));
            }
        }
        return adj;
    }

    /**
     * 全量 BFS 求最短跳数；不因 maxHops 剪枝，便于区分“真的不可达”和“超过上限”。
     */
    private SearchResult shortestPath(Map<Long, List<Edge>> adj, long sourceId, long targetId) {
        if (sourceId == targetId) {
            return new SearchResult(true, List.of(sourceId), 0);
        }
        if (!adj.containsKey(sourceId)) {
            return SearchResult.unreachable();
        }

        Map<Long, Long> prev = new HashMap<>();
        Map<Long, Integer> dist = new HashMap<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(sourceId);
        dist.put(sourceId, 0);
        prev.put(sourceId, null);

        while (!queue.isEmpty()) {
            long cur = queue.removeFirst();
            int d = dist.get(cur);
            for (Edge edge : adj.getOrDefault(cur, Collections.emptyList())) {
                if (!dist.containsKey(edge.to)) {
                    dist.put(edge.to, d + 1);
                    prev.put(edge.to, cur);
                    queue.add(edge.to);
                }
            }
        }

        Integer shortest = dist.get(targetId);
        if (shortest == null) {
            return SearchResult.unreachable();
        }

        List<Long> path = new ArrayList<>();
        Long step = targetId;
        while (step != null) {
            path.add(step);
            step = prev.get(step);
        }
        Collections.reverse(path);
        return new SearchResult(true, path, shortest);
    }

    /** 按实际遍历方向回填路径边的原始关系类型。 */
    private List<PathEdge> buildPathEdges(List<Long> path,
                                          List<KnowledgePointRelation> relations,
                                          Set<RelationType> allowed,
                                          boolean directed) {
        List<PathEdge> edges = new ArrayList<>();
        for (int i = 0; i < path.size() - 1; i++) {
            long from = path.get(i);
            long to = path.get(i + 1);
            for (KnowledgePointRelation relation : relations) {
                if (relation == null || relation.getSourceId() == null || relation.getTargetId() == null) {
                    continue;
                }
                RelationType type = RelationType.known(relation.getRelationType());
                if (type == null || !allowed.contains(type)) {
                    continue;
                }
                boolean forward = relation.getSourceId().equals(from) && relation.getTargetId().equals(to);
                boolean backward = !directed
                        && relation.getSourceId().equals(to) && relation.getTargetId().equals(from);
                if (forward || backward) {
                    edges.add(new PathEdge(from, to, relation.getRelationType()));
                    break;
                }
            }
        }
        return edges;
    }

    /** 只保留两端都在本课程内的关系，避免跨课程边被本地 BFS 误用。 */
    private List<KnowledgePointRelation> scopeRelations(List<KnowledgePointRelation> relations,
                                                        Set<Long> coursePointIds) {
        if (coursePointIds == null) {
            return relations;
        }
        if (coursePointIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<KnowledgePointRelation> scoped = new ArrayList<>();
        for (KnowledgePointRelation relation : relations) {
            if (relation != null
                    && relation.getSourceId() != null
                    && relation.getTargetId() != null
                    && coursePointIds.contains(relation.getSourceId())
                    && coursePointIds.contains(relation.getTargetId())) {
                scoped.add(relation);
            }
        }
        return scoped;
    }

    private Set<Long> loadCoursePointIds(Long courseId) {
        if (courseId == null) {
            return null;
        }
        try {
            Set<Long> ids = new HashSet<>();
            for (KnowledgePoint point : safeList(knowledgePointService.listByCourse(courseId))) {
                if (point != null && point.getId() != null) {
                    ids.add(point.getId());
                }
            }
            return ids;
        } catch (Exception e) {
            log.debug("本地路径规划加载课程知识点失败：{}", e.getMessage());
            return Collections.emptySet();
        }
    }

    private PathPlanResult notFound(Long sourceId, Long targetId, String note) {
        return new PathPlanResult(sourceId, targetId, Collections.emptyList(), Collections.emptyList(),
                0, false, Mode.LOCAL, note);
    }

    @Override
    public IngestResult ingest(IngestRequest request) {
        // 未接入引擎：不写入任何图存储，只回报本次快照条数；本地 BFS 始终直接读 MySQL。
        long nodes = request.nodes() == null ? 0 : request.nodes().size();
        long relations = request.relations() == null ? 0 : request.relations().size();
        return new IngestResult(200, "local", ContractPaths.MODE_LOCAL, request.courseId(), nodes, relations,
                "知识图谱引擎未接入，已在消费侧确认快照条数（未真正摄取至引擎）");
    }

    @Override
    public SubGraphResult getSubGraph(Long courseId, int maxHops) {
        int hops = maxHops > 0 ? maxHops : defaultMaxHops;
        List<KnowledgePoint> nodes = Collections.emptyList();
        List<KnowledgePointRelation> edges = Collections.emptyList();
        try {
            if (courseId != null) {
                nodes = safeList(knowledgePointService.listByCourse(courseId));
                edges = safeList(relationService.listByCourse(courseId));
            }
        } catch (Exception e) {
            log.debug("本地子图查询失败：{}", e.getMessage());
        }
        return new SubGraphResult(200, null, ContractPaths.MODE_LOCAL, courseId, hops,
                new ArrayList<>(nodes), new ArrayList<>(edges),
                "知识图谱引擎未接入，已基于消费侧 MySQL 返回课程子图（本地降级）");
    }

    private static <T> List<T> safeList(List<T> in) {
        return in == null ? Collections.emptyList() : in;
    }

    /** 一次最短路搜索结果：reachable=false 时 path 为空。 */
    private record SearchResult(boolean reachable, List<Long> path, int hops) {
        static SearchResult unreachable() {
            return new SearchResult(false, Collections.emptyList(), 0);
        }
    }

    /** 本地 BFS 用轻量有向边（含关系类型）。 */
    private static class Edge {
        final long from;
        final long to;
        final String relationType;

        Edge(long from, long to, String relationType) {
            this.from = from;
            this.to = to;
            this.relationType = relationType;
        }
    }
}
