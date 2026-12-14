package com.aicourse.knowledge.application;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.persistence.JsonUtils;
import com.aicourse.knowledge.model.PointType;
import com.aicourse.knowledge.model.RelationType;
import com.aicourse.knowledge.api.dto.KnowledgeExtractionApplyDTO;
import com.aicourse.knowledge.model.ChapterKnowledgePoint;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.knowledge.model.KnowledgePointRelation;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.knowledge.domain.ChapterKnowledgePointService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.knowledge.domain.KnowledgePointRelationService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.knowledge.api.vo.KnowledgeExtractionPreviewVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * AI 建图工作台的服务端闭环：先预览候选，再由教师确认后落库。
 *
 * <p>预览不写任何数据；落库只创建选中的新节点与关系，并重新解析课程内既有节点，
 * 不信任前端传来的 ID / existing 标记。关系仍走 {@link KnowledgePointRelationService}
 * 的归一与去重逻辑，避免在应用层另造一套写入口径。</p>
 */
@Service
@Slf4j
public class KnowledgeExtractionApplicationService {

    private static final ObjectMapper OM = new ObjectMapper();
    private static final int MAX_NAME_LENGTH = 120;
    private static final int MAX_CONTENT_LENGTH = 1000;
    private static final Set<String> POINT_TYPES = Set.of(
            PointType.CONCEPT.code(), PointType.PRINCIPLE.code(),
            PointType.METHOD.code(), PointType.FACT.code());

    private final KnowledgePointService knowledgePointService;
    private final KnowledgePointRelationService relationService;
    private final ChapterKnowledgePointService chapterKnowledgePointService;
    private final CourseChapterService courseChapterService;

    public KnowledgeExtractionApplicationService(KnowledgePointService knowledgePointService,
                                                  KnowledgePointRelationService relationService,
                                                  ChapterKnowledgePointService chapterKnowledgePointService,
                                                  CourseChapterService courseChapterService) {
        this.knowledgePointService = knowledgePointService;
        this.relationService = relationService;
        this.chapterKnowledgePointService = chapterKnowledgePointService;
        this.courseChapterService = courseChapterService;
    }

    /** 解析 AI 结构化 JSON，返回带 existing/valid/duplicate 标记的候选；不落库。 */
    public KnowledgeExtractionPreviewVO preview(Long courseId, String rawJson) {
        JsonNode root = parseRoot(rawJson);
        List<KnowledgePoint> existingPoints = loadPoints(courseId);
        Map<String, KnowledgePoint> existingByName = byName(existingPoints);
        Set<String> existingEdges = loadEdgeKeys(existingPoints);

        KnowledgeExtractionPreviewVO vo = new KnowledgeExtractionPreviewVO();
        vo.setCourseId(courseId);
        Map<String, KnowledgeExtractionPreviewVO.Node> candidates = new LinkedHashMap<>();
        JsonNode rawNodes = root.get("nodes");
        if (rawNodes != null && rawNodes.isArray()) {
            vo.setRawNodeCount(rawNodes.size());
            for (JsonNode raw : rawNodes) {
                String name = text(raw, "name");
                if (name == null || name.length() > MAX_NAME_LENGTH || candidates.containsKey(nameKey(name))) {
                    continue;
                }
                KnowledgePoint existing = existingByName.get(nameKey(name));
                KnowledgeExtractionPreviewVO.Node node = new KnowledgeExtractionPreviewVO.Node();
                node.setName(name);
                node.setType(existing != null && existing.getPointType() != null
                        ? existing.getPointType() : normalizePointType(text(raw, "type")));
                node.setContent(existing != null && existing.getDescription() != null
                        && !existing.getDescription().isBlank()
                        ? existing.getDescription() : clip(text(raw, "content"), MAX_CONTENT_LENGTH));
                node.setExisting(existing != null);
                node.setExistingId(existing == null ? null : existing.getId());
                candidates.put(nameKey(name), node);
                vo.getNodes().add(node);
            }
        }

        Set<String> seenEdges = new HashSet<>();
        Set<String> knownNames = new HashSet<>(existingByName.keySet());
        knownNames.addAll(candidates.keySet());
        JsonNode rawRelations = root.get("relations");
        if (rawRelations != null && rawRelations.isArray()) {
            vo.setRawRelationCount(rawRelations.size());
            for (JsonNode raw : rawRelations) {
                String source = text(raw, "source");
                String target = text(raw, "target");
                if (source == null || target == null) {
                    continue;
                }
                String type = normalizeRelationType(text(raw, "relationType"));
                boolean sourceKnown = knownNames.contains(nameKey(source));
                boolean targetKnown = knownNames.contains(nameKey(target));
                boolean self = nameKey(source).equals(nameKey(target));
                boolean duplicate = sourceKnown && targetKnown
                        && existingEdges.contains(edgeKey(source, target, type));
                String edge = edgeKey(source, target, type);
                duplicate = duplicate || (sourceKnown && targetKnown && !seenEdges.add(edge));
                KnowledgeExtractionPreviewVO.Relation relation = new KnowledgeExtractionPreviewVO.Relation();
                relation.setSource(source);
                relation.setTarget(target);
                relation.setRelationType(type);
                relation.setValid(sourceKnown && targetKnown && !self);
                relation.setDuplicate(duplicate);
                if (self) {
                    relation.setNote("起点与终点相同");
                } else if (!sourceKnown || !targetKnown) {
                    relation.setNote("端点不在候选或课程既有知识点中");
                } else if (duplicate) {
                    relation.setNote("课程中已有相同关系");
                }
                vo.getRelations().add(relation);
            }
        }
        vo.setNewNodeCount((int) vo.getNodes().stream().filter(node -> !node.isExisting()).count());
        vo.setExistingNodeCount(vo.getNodes().size() - vo.getNewNodeCount());
        vo.setValidRelationCount((int) vo.getRelations().stream()
                .filter(relation -> relation.isValid() && !relation.isDuplicate()).count());
        vo.setInvalidRelationCount(vo.getRelations().size() - vo.getValidRelationCount());
        return vo;
    }

    /** 教师确认后落库：只创建选中的新节点/关系，可同时挂到指定章节。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> apply(KnowledgeExtractionApplyDTO dto) {
        Long courseId = dto.getCourseId();
        List<KnowledgePoint> existingPoints = loadPoints(courseId);
        Map<String, KnowledgePoint> resolved = byName(existingPoints);

        int createdNodes = 0;
        int existingNodes = 0;
        Set<Long> selectedPointIds = new LinkedHashSet<>();
        for (KnowledgeExtractionApplyDTO.Node candidate : dto.getNodes()) {
            String name = clip(candidate.getName(), MAX_NAME_LENGTH);
            if (name == null) {
                continue;
            }
            KnowledgePoint point = resolved.get(nameKey(name));
            if (point == null) {
                point = new KnowledgePoint();
                point.setCourseId(courseId);
                point.setName(name);
                point.setDescription(clip(candidate.getContent(), MAX_CONTENT_LENGTH));
                point.setPointType(normalizePointType(candidate.getType()));
                if (!knowledgePointService.save(point) || point.getId() == null) {
                    throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "知识点保存失败，请稍后重试");
                }
                resolved.put(nameKey(name), point);
                createdNodes++;
            } else {
                existingNodes++;
            }
            selectedPointIds.add(point.getId());
        }

        int createdRelations = 0;
        List<String> skippedRelations = new ArrayList<>();
        for (KnowledgeExtractionApplyDTO.Relation candidate : dto.getRelations()) {
            String source = clip(candidate.getSource(), MAX_NAME_LENGTH);
            String target = clip(candidate.getTarget(), MAX_NAME_LENGTH);
            if (source == null || target == null) {
                continue;
            }
            KnowledgePoint sourcePoint = resolved.get(nameKey(source));
            KnowledgePoint targetPoint = resolved.get(nameKey(target));
            if (sourcePoint == null || targetPoint == null) {
                skippedRelations.add(source + " → " + target + "：端点不存在");
                continue;
            }
            if (sourcePoint.getId().equals(targetPoint.getId())) {
                skippedRelations.add(source + " → " + target + "：起点与终点相同");
                continue;
            }
            try {
                relationService.createRelation(sourcePoint.getId(), targetPoint.getId(),
                        normalizeRelationType(candidate.getRelationType()), null, null);
                createdRelations++;
            } catch (BusinessException ex) {
                log.debug("AI 建图关系跳过：{} → {}，{}", source, target, ex.getMessage());
                skippedRelations.add(source + " → " + target + "：" + ex.getMessage());
            }
        }

        int chapterBindings = 0;
        if (dto.getChapterId() != null && !selectedPointIds.isEmpty()) {
            CourseChapter chapter = courseChapterService.getById(dto.getChapterId());
            if (chapter == null || !Objects.equals(courseId, chapter.getCourseId())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "章节不属于当前课程");
            }
            for (Long pointId : selectedPointIds) {
                long exists = chapterKnowledgePointService.count(
                        new LambdaQueryWrapper<ChapterKnowledgePoint>()
                                .eq(ChapterKnowledgePoint::getChapterId, chapter.getId())
                                .eq(ChapterKnowledgePoint::getKnowledgePointId, pointId));
                if (exists > 0) {
                    continue;
                }
                ChapterKnowledgePoint mapping = new ChapterKnowledgePoint();
                mapping.setChapterId(chapter.getId());
                mapping.setKnowledgePointId(pointId);
                chapterKnowledgePointService.save(mapping);
                chapterBindings++;
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("courseId", courseId);
        result.put("createdNodes", createdNodes);
        result.put("existingNodes", existingNodes);
        result.put("createdRelations", createdRelations);
        result.put("chapterBindings", chapterBindings);
        result.put("skippedRelations", skippedRelations);
        return result;
    }

    private JsonNode parseRoot(String rawJson) {
        String raw = JsonUtils.extractJsonObject(rawJson);
        if (raw == null) {
            throw new BusinessException(ApiCode.SERVICE_UNAVAILABLE, "AI 未返回有效结构，请稍后重试");
        }
        try {
            JsonNode root = OM.readTree(raw);
            if (root == null || !root.isObject()) {
                throw new BusinessException(ApiCode.SERVICE_UNAVAILABLE, "AI 返回结构不是对象");
            }
            return root;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ApiCode.SERVICE_UNAVAILABLE, "AI 返回结构解析失败，请稍后重试", ex);
        }
    }

    private List<KnowledgePoint> loadPoints(Long courseId) {
        return knowledgePointService.list(new LambdaQueryWrapper<KnowledgePoint>()
                .eq(KnowledgePoint::getCourseId, courseId));
    }

    private Set<String> loadEdgeKeys(List<KnowledgePoint> points) {
        Set<String> keys = new HashSet<>();
        if (points.isEmpty()) {
            return keys;
        }
        Map<Long, String> names = new HashMap<>();
        List<Long> ids = new ArrayList<>();
        for (KnowledgePoint point : points) {
            if (point.getId() != null && point.getName() != null) {
                names.put(point.getId(), point.getName());
                ids.add(point.getId());
            }
        }
        for (KnowledgePointRelation relation : relationService.list(
                new LambdaQueryWrapper<KnowledgePointRelation>()
                        .in(KnowledgePointRelation::getSourceId, ids))) {
            String source = names.get(relation.getSourceId());
            String target = names.get(relation.getTargetId());
            if (source != null && target != null) {
                keys.add(edgeKey(source, target, relation.getRelationType()));
            }
        }
        return keys;
    }

    private static Map<String, KnowledgePoint> byName(List<KnowledgePoint> points) {
        Map<String, KnowledgePoint> map = new HashMap<>();
        for (KnowledgePoint point : points) {
            if (point.getName() != null) {
                map.put(nameKey(point.getName()), point);
            }
        }
        return map;
    }

    private static String normalizePointType(String raw) {
        if (raw == null || raw.isBlank()) {
            return PointType.CONCEPT.code();
        }
        String type = PointType.canonicalCode(raw.trim());
        return POINT_TYPES.contains(type) ? type : PointType.CONCEPT.code();
    }

    /**
     * 六值知识关系归一：AI 提示词里的 INCLUDES/EXTENDS 不是持久化编码，
     * 分别落到包含/后续；其余未知谓语回落 RELATED，避免把自由文本写进关系列。
     */
    private static String normalizeRelationType(String raw) {
        RelationType known = RelationType.known(raw);
        if (known != null) {
            return known.code();
        }
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "INCLUDES", "INCLUDE" -> RelationType.CONTAINS.code();
            case "EXTENDS", "EXTEND" -> RelationType.FOLLOW_UP.code();
            default -> RelationType.RELATED.code();
        };
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static String clip(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        return text.length() <= max ? text : text.substring(0, max);
    }

    private static String nameKey(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    private static String edgeKey(String source, String target, String type) {
        return nameKey(source) + "|" + nameKey(target) + "|" + normalizeRelationType(type);
    }
}
