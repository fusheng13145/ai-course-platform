package com.aicourse.knowledge.domain;

import com.aicourse.knowledge.infrastructure.kg.KnowledgeGraphContract;

import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.knowledge.model.KnowledgePointRelation;
import com.aicourse.knowledge.domain.KnowledgePointRelationService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * 本地 BFS 兜底路径规划（{@link LocalKnowledgeGraphProvider}）单元测试。
 *
 * <p>该实现是知识图谱引擎（Python 8001）未接入时的<strong>消费侧兜底</strong>：直接读取
 * {@code knowledge_point_relations} 关系，但只把 PREREQUISITE / FOLLOW_UP 当作有向学习边；
 * 没有先修路径时才用 RELATED 生成参考路径，章节/归属边永不参与。</p>
 * <p>本测试脱离 Spring 上下文，仅用 Mockito 桩 {@link KnowledgePointRelationService}，
 * 验证路径语义、边界与课程隔离。</p>
 */
@ExtendWith(MockitoExtension.class)
class KnowledgeGraphBfsUnitTest {

    @Mock
    private KnowledgePointService knowledgePointService;

    @Mock
    private KnowledgePointRelationService relationService;

    private LocalKnowledgeGraphProvider provider(int defaultMaxHops) {
        return new LocalKnowledgeGraphProvider(knowledgePointService, relationService, defaultMaxHops);
    }

    private static KnowledgePointRelation rel(long source, long target, String type) {
        KnowledgePointRelation r = new KnowledgePointRelation();
        r.setSourceId(source);
        r.setTargetId(target);
        r.setRelationType(type);
        return r;
    }

    @Test
    void pathFound_linearGraph_shortestHops() {
        when(relationService.list()).thenReturn(List.of(
                rel(1L, 2L, "PREREQUISITE"),
                rel(2L, 3L, "PREREQUISITE")));

        KnowledgeGraphContract.PathPlanResult res =
                provider(5).planLearningPath(new KnowledgeGraphContract.PathPlanRequest(1L, 3L, 5));

        assertTrue(res.found());
        assertEquals(List.of(1L, 2L, 3L), res.path());
        assertEquals(2, res.hops());
        assertEquals(KnowledgeGraphContract.Mode.LOCAL, res.mode());
        assertNotNull(res.edges());
        assertEquals(2, res.edges().size());
        assertEquals("PREREQUISITE", res.edges().get(0).relationType());
    }

    @Test
    void pathNotFound_whenExceedsMaxHops() {
        when(relationService.list()).thenReturn(List.of(
                rel(1L, 2L, "X"),
                rel(2L, 3L, "X")));

        KnowledgeGraphContract.PathPlanResult res =
                provider(5).planLearningPath(new KnowledgeGraphContract.PathPlanRequest(1L, 3L, 1));

        assertFalse(res.found());
        assertTrue(res.path().isEmpty());
    }

    @Test
    void pathNotFound_whenSourceHasNoRelations() {
        when(relationService.list()).thenReturn(List.of(rel(2L, 3L, "PREREQUISITE")));

        KnowledgeGraphContract.PathPlanResult res =
                provider(5).planLearningPath(new KnowledgeGraphContract.PathPlanRequest(1L, 3L, 5));

        assertFalse(res.found());
        assertTrue(res.note().contains("未找到"));
    }

    @Test
    void pathFound_whenSourceEqualsTarget() {
        when(relationService.list()).thenReturn(List.of(rel(1L, 2L, "X")));

        KnowledgeGraphContract.PathPlanResult res =
                provider(5).planLearningPath(new KnowledgeGraphContract.PathPlanRequest(1L, 1L, 5));

        assertTrue(res.found());
        assertEquals(List.of(1L), res.path());
        assertEquals(0, res.hops());
    }

    @Test
    void pathNotFound_whenSourceOrTargetIdNull() {
        // 注意：sourceId 为 null 时方法在调用 relationService.list() 之前即提前返回，
        // 故此处不桩 list()（避免 Mockito 严格模式报多余桩）。
        KnowledgeGraphContract.PathPlanResult res =
                provider(5).planLearningPath(new KnowledgeGraphContract.PathPlanRequest(null, 3L, 5));

        assertFalse(res.found());
        assertTrue(res.note().contains("为空"));
    }

    @Test
    void crossCourseEdgesAreFiltered() {
        // 起点课程 1 只包含 10、20；20→30 的边指向课程外节点，必须被过滤。
        KnowledgePoint source = new KnowledgePoint();
        source.setId(10L);
        source.setCourseId(1L);
        KnowledgePoint second = new KnowledgePoint();
        second.setId(20L);
        second.setCourseId(1L);
        when(knowledgePointService.getById(10L)).thenReturn(source);
        when(knowledgePointService.listByCourse(1L)).thenReturn(List.of(source, second));
        when(relationService.listByCourse(1L)).thenReturn(List.of(
                rel(10L, 20L, "PREREQUISITE"),
                rel(20L, 30L, "PREREQUISITE")));

        KnowledgeGraphContract.PathPlanResult inside =
                provider(5).planLearningPath(new KnowledgeGraphContract.PathPlanRequest(10L, 20L, 5));
        assertTrue(inside.found());
        assertEquals(List.of(10L, 20L), inside.path());

        KnowledgeGraphContract.PathPlanResult outside =
                provider(5).planLearningPath(new KnowledgeGraphContract.PathPlanRequest(10L, 30L, 5));
        assertFalse(outside.found());
    }

    /** 1—2—3—4—5 线性链：端点 1→5 的真实最短距离为 4 跳。 */
    private void stubFourHopChain() {
        when(relationService.list()).thenReturn(List.of(
                rel(1L, 2L, "PREREQUISITE"),
                rel(2L, 3L, "PREREQUISITE"),
                rel(3L, 4L, "PREREQUISITE"),
                rel(4L, 5L, "PREREQUISITE")));
    }

    @Test
    void unsetMaxHops_returnsTrueShortestPath_beyondConstructorDefault() {
        // 未指定跳数（<=0）时必须给出真实最短路径，而不是套用 GraphRAG 子图扩图上限。
        // 回归缺陷：原先借用 rag.max-hops=2，65 节点课程图上约八成合法查询假性「未找到」。
        stubFourHopChain();

        KnowledgeGraphContract.PathPlanResult res =
                provider(2).planLearningPath(new KnowledgeGraphContract.PathPlanRequest(1L, 5L, 0));

        assertTrue(res.found(), "未指定跳数时应能给出 4 跳真实路径");
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), res.path());
        assertEquals(4, res.hops());
    }

    @Test
    void capExceeded_noteReportsTrueShortestDistance() {
        // 显式上限不足时，note 需回传真实最短跳数，避免用户面对「未找到」却无从判断该调到几。
        stubFourHopChain();

        KnowledgeGraphContract.PathPlanResult res =
                provider(2).planLearningPath(new KnowledgeGraphContract.PathPlanRequest(1L, 5L, 2));

        assertFalse(res.found());
        assertTrue(res.note().contains("4"), "note 应含真实最短跳数 4，实际：" + res.note());
        assertTrue(res.note().contains("2"), "note 应含本次上限 2，实际：" + res.note());
    }
}
