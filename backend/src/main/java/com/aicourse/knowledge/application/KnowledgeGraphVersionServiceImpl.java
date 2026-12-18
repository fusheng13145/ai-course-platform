package com.aicourse.knowledge.application;

import com.aicourse.knowledge.api.dto.GraphVersionPublishDTO;
import com.aicourse.knowledge.api.dto.GraphVersionRollbackDTO;
import com.aicourse.knowledge.api.vo.GraphVersionVO;
import com.aicourse.knowledge.domain.KnowledgeGraphService;
import com.aicourse.knowledge.infrastructure.KnowledgeGraphCandidateBatchMapper;
import com.aicourse.knowledge.infrastructure.KnowledgeGraphCandidateMapper;
import com.aicourse.knowledge.infrastructure.KnowledgeGraphSnapshotRepository;
import com.aicourse.knowledge.infrastructure.KnowledgeGraphVersionMapper;
import com.aicourse.knowledge.model.KnowledgeGraphCandidate;
import com.aicourse.knowledge.model.KnowledgeGraphCandidateBatch;
import com.aicourse.knowledge.model.KnowledgeGraphVersion;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** X-01-3：发布前证据复验、批次发布为版本、历史快照回滚并生成新版本。 */
@Service
public class KnowledgeGraphVersionServiceImpl implements KnowledgeGraphVersionService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeGraphVersionServiceImpl.class);
    private static final String MANIFEST_SCHEMA = "kg-version-manifest/v1";

    private final KnowledgeGraphCandidateBatchMapper batchMapper;
    private final KnowledgeGraphCandidateMapper candidateMapper;
    private final KnowledgeGraphVersionMapper versionMapper;
    private final KnowledgeGraphSnapshotRepository snapshotRepository;
    private final KnowledgeGraphService knowledgeGraphService;
    private final CourseAccessControl courseAccessControl;
    private final ObjectMapper objectMapper;

    public KnowledgeGraphVersionServiceImpl(KnowledgeGraphCandidateBatchMapper batchMapper,
                                            KnowledgeGraphCandidateMapper candidateMapper,
                                            KnowledgeGraphVersionMapper versionMapper,
                                            KnowledgeGraphSnapshotRepository snapshotRepository,
                                            KnowledgeGraphService knowledgeGraphService,
                                            CourseAccessControl courseAccessControl,
                                            ObjectMapper objectMapper) {
        this.batchMapper = batchMapper;
        this.candidateMapper = candidateMapper;
        this.versionMapper = versionMapper;
        this.snapshotRepository = snapshotRepository;
        this.knowledgeGraphService = knowledgeGraphService;
        this.courseAccessControl = courseAccessControl;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GraphVersionVO publishBatch(Long batchId, GraphVersionPublishDTO dto, Authentication auth) {
        Long userId = AccessSupport.requirePrincipalId(auth);
        KnowledgeGraphCandidateBatch batch = requireBatch(batchId);
        courseAccessControl.assertCanManageCourseForWrite(batch.getCourseId(), auth);
        if (!KnowledgeGraphCandidateBatch.STATUS_APPROVED.equals(batch.getStatus())) {
            throw new BusinessException(ApiCode.CONFLICT, "仅 APPROVED 批次可发布，当前为 " + batch.getStatus());
        }
        List<KnowledgeGraphCandidate> candidates = loadCandidates(batchId);
        if (candidates.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "批次没有候选，无法发布");
        }
        Map<String, Object> inputManifest = readMap(batch.getInputManifestJson(), "输入清单");
        String frozenText = snapshotRepository.readFrozenText(
                requiredText(inputManifest, "frozenTextPath", "输入清单"),
                requiredText(inputManifest, "frozenTextSha256", "输入清单"));
        Long manifestChapterId = toNullableLong(inputManifest.get("chapterId"), "章节 ID");
        List<KnowledgeGraphCandidate> approved = new ArrayList<>();
        int rejected = 0;
        int merged = 0;
        int evidenceCount = 0;
        for (KnowledgeGraphCandidate candidate : candidates) {
            if (KnowledgeGraphCandidate.STATUS_PENDING.equals(candidate.getReviewStatus())) {
                throw new BusinessException(ApiCode.CONFLICT, "批次仍有 PENDING 候选，不可发布");
            }
            if (!KnowledgeGraphCandidate.STATUS_REJECTED.equals(candidate.getReviewStatus())) {
                evidenceCount += verifyEvidence(manifestChapterId, frozenText, candidate);
            }
            if (KnowledgeGraphCandidate.STATUS_APPROVED.equals(candidate.getReviewStatus())) {
                approved.add(candidate);
            } else if (KnowledgeGraphCandidate.STATUS_REJECTED.equals(candidate.getReviewStatus())) {
                rejected++;
            } else if (KnowledgeGraphCandidate.STATUS_MERGED.equals(candidate.getReviewStatus())) {
                merged++;
            }
        }
        if (approved.isEmpty()) {
            throw new BusinessException(ApiCode.CONFLICT, "批次没有 APPROVED 候选，无法发布");
        }
        applyApprovedCandidates(batch.getCourseId(), approved);
        List<Map<String, Object>> nodes = snapshotRepository.listPoints(batch.getCourseId());
        List<Map<String, Object>> relations = snapshotRepository.listRelations(batch.getCourseId());
        Map<String, Object> syncInfo = syncGraph(batch.getCourseId());

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("approved", approved.size());
        stats.put("rejected", rejected);
        stats.put("merged", merged);
        stats.put("evidenceRefs", evidenceCount);
        stats.put("appliedCandidates", approved.size());
        GraphVersionVO vo = createVersion(batch.getCourseId(), batchId, null, trimToNull(dto == null ? null : dto.getNote()),
                userId, nodes, relations, stats, syncInfo);
        batch.setStatus(KnowledgeGraphCandidateBatch.STATUS_PUBLISHED);
        batch.setUpdatedAt(LocalDateTime.now());
        batchMapper.updateById(batch);
        return vo;
    }

    @Override
    public List<GraphVersionVO> listVersions(Long courseId, Authentication auth) {
        courseAccessControl.assertCanManageCourse(courseId, auth);
        List<KnowledgeGraphVersion> versions = versionMapper.selectList(
                new LambdaQueryWrapper<KnowledgeGraphVersion>()
                        .eq(KnowledgeGraphVersion::getCourseId, courseId)
                        .orderByDesc(KnowledgeGraphVersion::getVersionNo));
        List<GraphVersionVO> result = new ArrayList<>();
        for (KnowledgeGraphVersion version : versions) {
            result.add(toVO(version, false));
        }
        return result;
    }

    @Override
    public GraphVersionVO getVersion(Long versionId, Authentication auth) {
        KnowledgeGraphVersion version = requireVersion(versionId);
        courseAccessControl.assertCanManageCourse(version.getCourseId(), auth);
        return toVO(version, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GraphVersionVO rollbackToVersion(Long versionId, GraphVersionRollbackDTO dto, Authentication auth) {
        Long userId = AccessSupport.requirePrincipalId(auth);
        KnowledgeGraphVersion target = requireVersion(versionId);
        courseAccessControl.assertCanManageCourseForWrite(target.getCourseId(), auth);
        String note = dto == null || dto.getNote() == null ? "" : dto.getNote().trim();
        if (note.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "回滚原因不能为空");
        }
        Map<String, Object> manifest = readMap(target.getManifestJson(), "版本清单");
        List<Map<String, Object>> nodes = readList(manifest.get("nodes"), "版本清单节点");
        List<Map<String, Object>> relations = readList(manifest.get("relations"), "版本清单关系");
        if (nodes.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "目标版本缺少节点快照，不能回滚");
        }
        Set<Long> targetPointIds = collectIds(nodes, "节点");
        Set<Long> targetRelationIds = collectIds(relations, "关系");
        restoreSnapshot(target.getCourseId(), nodes, relations, targetPointIds, targetRelationIds);
        List<Map<String, Object>> currentNodes = snapshotRepository.listPoints(target.getCourseId());
        List<Map<String, Object>> currentRelations = snapshotRepository.listRelations(target.getCourseId());
        Map<String, Object> syncInfo = syncGraph(target.getCourseId());

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("rolledBack", true);
        stats.put("restoredNodes", currentNodes.size());
        stats.put("restoredRelations", currentRelations.size());
        return createVersion(target.getCourseId(), target.getSourceBatchId(), target.getId(), note,
                userId, currentNodes, currentRelations, stats, syncInfo);
    }

    private void applyApprovedCandidates(Long courseId, List<KnowledgeGraphCandidate> approved) {
        List<Map<String, Object>> pointPayloads = new ArrayList<>();
        List<Map<String, Object>> relationPayloads = new ArrayList<>();
        Set<Long> pointIds = new HashSet<>();
        Set<Long> relationIds = new HashSet<>();
        for (KnowledgeGraphCandidate candidate : approved) {
            Map<String, Object> payload = readMap(candidate.getPayloadJson(), "候选载荷");
            if ("POINT".equals(candidate.getEntityType())) {
                Long id = requiredLong(payload, "id", candidate.getCandidateKey());
                if (!pointIds.add(id)) {
                    throw new BusinessException(ApiCode.CONFLICT, "同一发布批次知识点 ID 重复：" + id);
                }
                if (requiredText(payload, "name", candidate.getCandidateKey()) == null) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "候选知识点缺少名称：" + id);
                }
                Map<String, Object> node = new LinkedHashMap<>(payload);
                node.put("courseId", courseId);
                pointPayloads.add(node);
            } else if ("RELATION".equals(candidate.getEntityType())) {
                Long id = requiredLong(payload, "id", candidate.getCandidateKey());
                if (!relationIds.add(id)) {
                    throw new BusinessException(ApiCode.CONFLICT, "同一发布批次关系 ID 重复：" + id);
                }
                requiredLong(payload, "sourceId", candidate.getCandidateKey());
                requiredLong(payload, "targetId", candidate.getCandidateKey());
                requiredText(payload, "relationType", candidate.getCandidateKey());
                relationPayloads.add(payload);
            } else {
                throw new BusinessException(ApiCode.BAD_REQUEST, "未知实体类型：" + candidate.getEntityType());
            }
        }
        Set<Long> pendingIds = new HashSet<>();
        for (Map<String, Object> node : pointPayloads) {
            pendingIds.add(toLong(node.get("id"), "节点 ID"));
        }
        boolean progress = true;
        List<Map<String, Object>> remaining = new ArrayList<>(pointPayloads);
        while (!remaining.isEmpty() && progress) {
            progress = false;
            List<Map<String, Object>> stillRemaining = new ArrayList<>();
            for (Map<String, Object> node : remaining) {
                Long parentId = toNullableLong(node.get("parentId"), "父节点 ID");
                if (parentId == null || parentId == 0L || parentId == -1L) {
                    snapshotRepository.upsertPoint(node);
                    pendingIds.remove(toLong(node.get("id"), "节点 ID"));
                    progress = true;
                } else if (!pendingIds.contains(parentId)
                        && snapshotRepository.pointExistsInCourse(parentId, courseId)) {
                    snapshotRepository.upsertPoint(node);
                    pendingIds.remove(toLong(node.get("id"), "节点 ID"));
                    progress = true;
                } else if (!pendingIds.contains(parentId)) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "父知识点不属于本课程：" + parentId);
                } else {
                    stillRemaining.add(node);
                }
            }
            remaining = stillRemaining;
        }
        if (!remaining.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "候选知识点父子关系无法解析（存在循环或缺失父节点）");
        }
        for (Map<String, Object> relation : relationPayloads) {
            Long sourceId = requiredLong(relation, "sourceId", "relation");
            Long targetId = requiredLong(relation, "targetId", "relation");
            if (!snapshotRepository.pointExistsInCourse(sourceId, courseId)
                    || !snapshotRepository.pointExistsInCourse(targetId, courseId)) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "关系端点不属于本课程：" + sourceId + " -> " + targetId);
            }
            snapshotRepository.upsertRelation(relation);
        }
    }

    private void restoreSnapshot(Long courseId, List<Map<String, Object>> nodes, List<Map<String, Object>> relations,
                                 Set<Long> targetPointIds, Set<Long> targetRelationIds) {
        List<Map<String, Object>> currentNodes = snapshotRepository.listPoints(courseId);
        Set<Long> currentPointIds = collectIds(currentNodes, "当前节点");
        List<Map<String, Object>> currentRelations = snapshotRepository.listRelations(courseId);
        for (Map<String, Object> relation : currentRelations) {
            Long id = toLong(relation.get("id"), "关系 ID");
            if (!targetRelationIds.contains(id)) {
                snapshotRepository.deleteRelation(id);
            }
        }
        for (Long pointId : currentPointIds) {
            if (targetPointIds.contains(pointId)) {
                continue;
            }
            List<String> blockers = snapshotRepository.findPointReferenceBlockers(pointId);
            if (!blockers.isEmpty()) {
                throw new BusinessException(ApiCode.CONFLICT,
                        "无法回滚：知识点 " + pointId + " 仍被引用（" + String.join("、", blockers) + "）");
            }
        }
        for (Long pointId : currentPointIds) {
            if (!targetPointIds.contains(pointId)) {
                snapshotRepository.deletePoint(pointId);
            }
        }
        for (Map<String, Object> node : nodes) {
            Map<String, Object> copy = new LinkedHashMap<>(node);
            copy.put("courseId", courseId);
            snapshotRepository.upsertPoint(copy);
        }
        for (Map<String, Object> relation : relations) {
            snapshotRepository.upsertRelation(relation);
        }
    }

    private int verifyEvidence(Long manifestChapterId, String frozenText, KnowledgeGraphCandidate candidate) {
        List<Map<String, Object>> refs = readListFromJson(candidate.getSourceRefsJson(), "候选证据");
        if (refs.isEmpty()) {
            throw new BusinessException(ApiCode.CONFLICT, "候选缺少证据：" + candidate.getCandidateKey());
        }
        int verified = 0;
        for (Map<String, Object> ref : refs) {
            Object quoteObj = ref.get("quote");
            String quote = quoteObj == null ? "" : quoteObj.toString().trim();
            if (quote.isEmpty()) {
                throw new BusinessException(ApiCode.CONFLICT, "候选证据引文为空：" + candidate.getCandidateKey());
            }
            Long chapterId = parseChapterId(ref);
            if (chapterId == null) {
                throw new BusinessException(ApiCode.CONFLICT, "候选证据缺少章节定位：" + candidate.getCandidateKey());
            }
            if (manifestChapterId != null && !manifestChapterId.equals(chapterId)) {
                throw new BusinessException(ApiCode.CONFLICT,
                        "候选证据章节与冻结输入不一致：" + candidate.getCandidateKey());
            }
            if (!frozenText.contains(quote)) {
                throw new BusinessException(ApiCode.CONFLICT,
                        "候选证据未在冻结原文命中：" + candidate.getCandidateKey() + "（chapter " + chapterId + "）");
            }
            verified++;
        }
        return verified;
    }

    private Map<String, Object> syncGraph(Long courseId) {
        String raw = knowledgeGraphService.ingest(courseId);
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ApiCode.SERVICE_UNAVAILABLE, "图谱引擎未返回同步结果");
        }
        try {
            JsonNode root = objectMapper.readTree(raw);
            JsonNode code = root.get("code");
            if (code == null || !code.isNumber() || code.asInt() != 200) {
                throw new BusinessException(ApiCode.SERVICE_UNAVAILABLE,
                        "图谱引擎同步失败：" + (code == null ? "无 code" : code.asText()));
            }
            return objectMapper.convertValue(root, new TypeReference<Map<String, Object>>() { });
        } catch (JsonProcessingException e) {
            log.warn("图谱引擎同步响应解析失败 courseId={}", courseId, e);
            throw new BusinessException(ApiCode.SERVICE_UNAVAILABLE, "图谱引擎同步响应不是合法 JSON");
        }
    }

    private GraphVersionVO createVersion(Long courseId, Long sourceBatchId, Long rolledBackFrom, String note,
                                         Long userId, List<Map<String, Object>> nodes,
                                         List<Map<String, Object>> relations, Map<String, Object> stats,
                                         Map<String, Object> syncInfo) {
        List<KnowledgeGraphVersion> existing = versionMapper.selectList(
                new LambdaQueryWrapper<KnowledgeGraphVersion>()
                        .eq(KnowledgeGraphVersion::getCourseId, courseId)
                        .orderByDesc(KnowledgeGraphVersion::getVersionNo));
        int nextVersionNo = existing.isEmpty() ? 1 : existing.get(0).getVersionNo() + 1;
        LocalDateTime now = LocalDateTime.now();
        for (KnowledgeGraphVersion old : existing) {
            if (KnowledgeGraphVersion.STATUS_PUBLISHED.equals(old.getStatus())) {
                old.setStatus(KnowledgeGraphVersion.STATUS_SUPERSEDED);
                old.setUpdatedAt(now);
                versionMapper.updateById(old);
            }
        }
        int relationCount = 0;
        for (Map<String, Object> relation : relations) {
            if (!Boolean.TRUE.equals(relation.get("isQuarantined"))) {
                relationCount++;
            }
        }
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schema", MANIFEST_SCHEMA);
        manifest.put("courseId", courseId);
        manifest.put("sourceBatchId", sourceBatchId);
        manifest.put("rolledBackFrom", rolledBackFrom);
        manifest.put("summary", stats);
        manifest.put("sync", syncInfo);
        manifest.put("nodes", nodes);
        manifest.put("relations", relations);

        KnowledgeGraphVersion version = new KnowledgeGraphVersion();
        version.setCourseId(courseId);
        version.setVersionNo(nextVersionNo);
        version.setStatus(KnowledgeGraphVersion.STATUS_PUBLISHED);
        version.setSourceBatchId(sourceBatchId);
        version.setManifestJson(writeJson(manifest, "版本清单"));
        version.setNodeCount(nodes.size());
        version.setRelationCount(relationCount);
        version.setCreatedBy(userId);
        version.setPublishedAt(now);
        version.setRolledBackFrom(rolledBackFrom);
        version.setNote(note);
        version.setCreatedAt(now);
        version.setUpdatedAt(now);
        versionMapper.insert(version);
        return toVO(version, true);
    }

    private KnowledgeGraphCandidateBatch requireBatch(Long batchId) {
        KnowledgeGraphCandidateBatch batch = batchMapper.selectById(batchId);
        if (batch == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "候选批次不存在：" + batchId);
        }
        return batch;
    }

    private KnowledgeGraphVersion requireVersion(Long versionId) {
        KnowledgeGraphVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "图谱版本不存在：" + versionId);
        }
        return version;
    }

    private List<KnowledgeGraphCandidate> loadCandidates(Long batchId) {
        return candidateMapper.selectList(new LambdaQueryWrapper<KnowledgeGraphCandidate>()
                .eq(KnowledgeGraphCandidate::getBatchId, batchId)
                .orderByAsc(KnowledgeGraphCandidate::getId));
    }

    private GraphVersionVO toVO(KnowledgeGraphVersion version, boolean includeManifest) {
        GraphVersionVO vo = new GraphVersionVO();
        vo.setId(version.getId());
        vo.setCourseId(version.getCourseId());
        vo.setVersionNo(version.getVersionNo());
        vo.setStatus(version.getStatus());
        vo.setSourceBatchId(version.getSourceBatchId());
        vo.setNodeCount(version.getNodeCount());
        vo.setRelationCount(version.getRelationCount());
        vo.setCreatedBy(version.getCreatedBy());
        vo.setPublishedAt(version.getPublishedAt());
        vo.setRolledBackFrom(version.getRolledBackFrom());
        vo.setNote(version.getNote());
        vo.setCreatedAt(version.getCreatedAt());
        if (includeManifest) {
            vo.setManifest(readMap(version.getManifestJson(), "版本清单"));
        }
        return vo;
    }

    private Long parseChapterId(Map<String, Object> ref) {
        Object chapterId = ref.get("chapterId");
        if (chapterId != null) {
            return toNullableLong(chapterId, "章节 ID");
        }
        Object documentId = ref.get("documentId");
        if (documentId != null) {
            String text = documentId.toString().trim();
            if (text.startsWith("chapter:")) {
                String suffix = text.substring("chapter:".length());
                if (!suffix.isEmpty() && suffix.chars().allMatch(Character::isDigit)) {
                    return Long.parseLong(suffix);
                }
            }
        }
        return null;
    }

    private Set<Long> collectIds(List<Map<String, Object>> rows, String label) {
        Set<Long> ids = new HashSet<>();
        for (Map<String, Object> row : rows) {
            Long id = toLong(row.get("id"), label + " ID");
            if (!ids.add(id)) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "版本快照" + label + " ID 重复：" + id);
            }
        }
        return ids;
    }

    private Long requiredLong(Map<String, Object> map, String key, String label) {
        Object value = map.get(key);
        if (value == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "候选缺少字段 " + key + "：" + label);
        }
        Long result = toNullableLong(value, key);
        if (result == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "候选字段 " + key + " 为空：" + label);
        }
        return result;
    }

    private String requiredText(Map<String, Object> map, String key, String label) {
        Object value = map.get(key);
        if (value == null || value.toString().isBlank()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "候选缺少字段 " + key + "：" + label);
        }
        return value.toString();
    }

    private static Long toLong(Object value, String label) {
        Long result = toNullableLong(value, label);
        if (result == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "缺少" + label);
        }
        return result;
    }

    private static Long toNullableLong(Object value, String label) {
        if (value == null) {
            return null;
        }
        try {
            if (value instanceof Number number) {
                return number.longValue();
            }
            String text = value.toString().trim();
            return text.isEmpty() ? null : Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw new BusinessException(ApiCode.BAD_REQUEST, label + " 不是合法整数：" + value);
        }
    }

    private String writeJson(Object value, String label) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ApiCode.BAD_REQUEST, label + "序列化失败");
        }
    }

    private Map<String, Object> readMap(String json, String label) {
        try {
            return objectMapper.readValue(json == null ? "{}" : json, new TypeReference<Map<String, Object>>() { });
        } catch (JsonProcessingException e) {
            log.warn("图谱版本 JSON 解析失败（{}）", label, e);
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, label + "解析失败");
        }
    }

    private List<Map<String, Object>> readListFromJson(String json, String label) {
        try {
            return objectMapper.readValue(json == null ? "[]" : json,
                    new TypeReference<List<Map<String, Object>>>() { });
        } catch (JsonProcessingException e) {
            log.warn("图谱版本 JSON 解析失败（{}）", label, e);
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, label + "解析失败");
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> readList(Object value, String label) {
        if (!(value instanceof List<?> raw)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, label + "不是数组");
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : raw) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new BusinessException(ApiCode.BAD_REQUEST, label + "包含非对象元素");
            }
            result.add((Map<String, Object>) map);
        }
        return result;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}