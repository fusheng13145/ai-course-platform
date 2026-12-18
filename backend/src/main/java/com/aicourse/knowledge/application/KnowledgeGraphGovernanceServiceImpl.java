package com.aicourse.knowledge.application;

import com.aicourse.knowledge.api.dto.GraphCandidateBatchImportDTO;
import com.aicourse.knowledge.api.dto.GraphCandidateImportItemDTO;
import com.aicourse.knowledge.api.dto.GraphCandidateReviewDTO;
import com.aicourse.knowledge.api.dto.GraphCandidateSourceRefDTO;
import com.aicourse.knowledge.api.vo.GraphCandidateBatchVO;
import com.aicourse.knowledge.api.vo.GraphCandidateVO;
import com.aicourse.knowledge.infrastructure.KnowledgeGraphCandidateBatchMapper;
import com.aicourse.knowledge.infrastructure.KnowledgeGraphCandidateMapper;
import com.aicourse.knowledge.model.KnowledgeGraphCandidate;
import com.aicourse.knowledge.model.KnowledgeGraphCandidateBatch;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** X-01-2：候选批次导入幂等、证据硬校验与 PENDING→APPROVED/REJECTED/MERGED 审核状态机。 */
@Service
public class KnowledgeGraphGovernanceServiceImpl implements KnowledgeGraphGovernanceService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeGraphGovernanceServiceImpl.class);
    private static final Set<String> ENTITY_TYPES = Set.of("POINT", "RELATION");
    private static final Set<String> REVIEW_TARGETS = Set.of(
            KnowledgeGraphCandidate.STATUS_APPROVED,
            KnowledgeGraphCandidate.STATUS_REJECTED,
            KnowledgeGraphCandidate.STATUS_MERGED);

    private final KnowledgeGraphCandidateBatchMapper batchMapper;
    private final KnowledgeGraphCandidateMapper candidateMapper;
    private final CourseAccessControl courseAccessControl;
    private final ObjectMapper objectMapper;

    public KnowledgeGraphGovernanceServiceImpl(KnowledgeGraphCandidateBatchMapper batchMapper,
                                               KnowledgeGraphCandidateMapper candidateMapper,
                                               CourseAccessControl courseAccessControl,
                                               ObjectMapper objectMapper) {
        this.batchMapper = batchMapper;
        this.candidateMapper = candidateMapper;
        this.courseAccessControl = courseAccessControl;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GraphCandidateBatchVO importBatch(GraphCandidateBatchImportDTO dto, Authentication auth) {
        Long userId = AccessSupport.requirePrincipalId(auth);
        courseAccessControl.assertCanManageCourseForWrite(dto.getCourseId(), auth);
        validateImport(dto);

        KnowledgeGraphCandidateBatch existing = batchMapper.selectOne(
                new LambdaQueryWrapper<KnowledgeGraphCandidateBatch>()
                        .eq(KnowledgeGraphCandidateBatch::getCourseId, dto.getCourseId())
                        .eq(KnowledgeGraphCandidateBatch::getBatchKey, dto.getBatchKey()));
        if (existing != null) {
            return toBatchVO(existing, loadCandidates(existing.getId()));
        }

        LocalDateTime now = LocalDateTime.now();
        KnowledgeGraphCandidateBatch batch = new KnowledgeGraphCandidateBatch();
        batch.setCourseId(dto.getCourseId());
        batch.setBatchKey(dto.getBatchKey().trim());
        batch.setInputManifestJson(writeJson(dto.getInputManifest(), "输入清单"));
        batch.setExtractor(dto.getExtractor().trim());
        batch.setModelName(trimToNull(dto.getModelName()));
        batch.setPromptVersion(trimToNull(dto.getPromptVersion()));
        batch.setStatus(KnowledgeGraphCandidateBatch.STATUS_CREATED);
        batch.setCreatedBy(userId);
        batch.setCreatedAt(now);
        batch.setUpdatedAt(now);
        batchMapper.insert(batch);

        for (GraphCandidateImportItemDTO item : dto.getCandidates()) {
            KnowledgeGraphCandidate candidate = new KnowledgeGraphCandidate();
            candidate.setBatchId(batch.getId());
            candidate.setCourseId(dto.getCourseId());
            candidate.setEntityType(item.getEntityType().trim().toUpperCase());
            candidate.setCandidateKey(item.getCandidateKey().trim());
            candidate.setPayloadJson(writeJson(item.getPayload(), "候选载荷"));
            candidate.setSourceRefsJson(writeJson(item.getSourceRefs(), "候选证据"));
            candidate.setExtractor(firstNonBlank(item.getExtractor(), dto.getExtractor()));
            candidate.setModelName(firstNonBlank(item.getModelName(), dto.getModelName()));
            candidate.setPromptVersion(firstNonBlank(item.getPromptVersion(), dto.getPromptVersion()));
            candidate.setConfidence(item.getConfidence());
            candidate.setDedupKey(item.getDedupKey().trim());
            candidate.setMergeOf(item.getMergeOf());
            candidate.setReviewStatus(KnowledgeGraphCandidate.STATUS_PENDING);
            candidate.setCreatedAt(now);
            candidate.setUpdatedAt(now);
            candidateMapper.insert(candidate);
        }
        return toBatchVO(batch, loadCandidates(batch.getId()));
    }

    @Override
    public List<GraphCandidateBatchVO> listBatches(Long courseId, Authentication auth) {
        courseAccessControl.assertCanManageCourse(courseId, auth);
        List<KnowledgeGraphCandidateBatch> batches = batchMapper.selectList(
                new LambdaQueryWrapper<KnowledgeGraphCandidateBatch>()
                        .eq(KnowledgeGraphCandidateBatch::getCourseId, courseId)
                        .orderByDesc(KnowledgeGraphCandidateBatch::getId));
        List<GraphCandidateBatchVO> result = new ArrayList<>();
        for (KnowledgeGraphCandidateBatch batch : batches) {
            result.add(toBatchVO(batch, null));
        }
        return result;
    }

    @Override
    public GraphCandidateBatchVO getBatch(Long batchId, Authentication auth) {
        KnowledgeGraphCandidateBatch batch = requireBatch(batchId);
        courseAccessControl.assertCanManageCourse(batch.getCourseId(), auth);
        return toBatchVO(batch, loadCandidates(batchId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GraphCandidateVO reviewCandidate(Long candidateId, GraphCandidateReviewDTO dto, Authentication auth) {
        Long userId = AccessSupport.requirePrincipalId(auth);
        KnowledgeGraphCandidate candidate = candidateMapper.selectById(candidateId);
        if (candidate == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "候选不存在：" + candidateId);
        }
        KnowledgeGraphCandidateBatch batch = requireBatch(candidate.getBatchId());
        courseAccessControl.assertCanManageCourseForWrite(batch.getCourseId(), auth);
        if (KnowledgeGraphCandidateBatch.STATUS_PUBLISHED.equals(batch.getStatus())) {
            throw new BusinessException(ApiCode.CONFLICT, "已发布批次不可再修改候选审核状态");
        }
        if (!KnowledgeGraphCandidate.STATUS_PENDING.equals(candidate.getReviewStatus())) {
            throw new BusinessException(ApiCode.CONFLICT, "仅 PENDING 状态候选可审核，当前为 " + candidate.getReviewStatus());
        }

        String target = dto.getStatus() == null ? "" : dto.getStatus().trim().toUpperCase();
        if (!REVIEW_TARGETS.contains(target)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "审核目标状态只能是 APPROVED、REJECTED 或 MERGED");
        }
        String note = trimToNull(dto.getNote());
        if ((KnowledgeGraphCandidate.STATUS_REJECTED.equals(target)
                || KnowledgeGraphCandidate.STATUS_MERGED.equals(target)) && note == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "拒绝或合并候选必须填写审核备注");
        }
        if (KnowledgeGraphCandidate.STATUS_MERGED.equals(target) && dto.getMergeOf() == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "合并候选必须指定 mergeOf");
        }

        LocalDateTime now = LocalDateTime.now();
        candidate.setReviewStatus(target);
        candidate.setReviewNote(note);
        candidate.setReviewedBy(userId);
        candidate.setReviewedAt(now);
        if (KnowledgeGraphCandidate.STATUS_MERGED.equals(target)) {
            candidate.setMergeOf(dto.getMergeOf());
        }
        candidate.setUpdatedAt(now);
        candidateMapper.updateById(candidate);

        List<KnowledgeGraphCandidate> candidates = loadCandidates(batch.getId());
        batch.setStatus(deriveBatchStatus(candidates));
        batch.setUpdatedAt(now);
        batchMapper.updateById(batch);
        return toCandidateVO(candidate);
    }

    private void validateImport(GraphCandidateBatchImportDTO dto) {
        if (dto.getCandidates() == null || dto.getCandidates().isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "候选列表不能为空");
        }
        Set<String> keys = new HashSet<>();
        for (GraphCandidateImportItemDTO item : dto.getCandidates()) {
            if (item.getCandidateKey() == null || item.getCandidateKey().isBlank()) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "候选键不能为空");
            }
            if (!keys.add(item.getCandidateKey().trim())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "同一批次候选键重复：" + item.getCandidateKey());
            }
            String entityType = item.getEntityType() == null ? "" : item.getEntityType().trim().toUpperCase();
            if (!ENTITY_TYPES.contains(entityType)) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "实体类型只能是 POINT 或 RELATION");
            }
            if (item.getPayload() == null || item.getPayload().isEmpty()) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "候选载荷不能为空：" + item.getCandidateKey());
            }
            if (item.getSourceRefs() == null || item.getSourceRefs().isEmpty()) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "候选必须携带至少一条证据：" + item.getCandidateKey());
            }
            for (GraphCandidateSourceRefDTO ref : item.getSourceRefs()) {
                if (ref == null || ref.getQuote() == null || ref.getQuote().isBlank()) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "证据引文不能为空：" + item.getCandidateKey());
                }
            }
            if (item.getDedupKey() == null || item.getDedupKey().isBlank()) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "去重键不能为空：" + item.getCandidateKey());
            }
            BigDecimal confidence = item.getConfidence();
            if (confidence != null && (confidence.compareTo(BigDecimal.ZERO) < 0
                    || confidence.compareTo(BigDecimal.ONE) > 0)) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "置信度必须在 0 到 1 之间：" + item.getCandidateKey());
            }
        }
    }

    private KnowledgeGraphCandidateBatch requireBatch(Long batchId) {
        KnowledgeGraphCandidateBatch batch = batchMapper.selectById(batchId);
        if (batch == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "候选批次不存在：" + batchId);
        }
        return batch;
    }

    private List<KnowledgeGraphCandidate> loadCandidates(Long batchId) {
        return candidateMapper.selectList(new LambdaQueryWrapper<KnowledgeGraphCandidate>()
                .eq(KnowledgeGraphCandidate::getBatchId, batchId)
                .orderByAsc(KnowledgeGraphCandidate::getId));
    }

    private String deriveBatchStatus(List<KnowledgeGraphCandidate> candidates) {
        int pending = 0;
        int approved = 0;
        for (KnowledgeGraphCandidate candidate : candidates) {
            if (KnowledgeGraphCandidate.STATUS_PENDING.equals(candidate.getReviewStatus())) {
                pending++;
            } else if (KnowledgeGraphCandidate.STATUS_APPROVED.equals(candidate.getReviewStatus())) {
                approved++;
            }
        }
        if (pending > 0) {
            return KnowledgeGraphCandidateBatch.STATUS_REVIEWING;
        }
        return approved > 0 ? KnowledgeGraphCandidateBatch.STATUS_APPROVED
                : KnowledgeGraphCandidateBatch.STATUS_REJECTED;
    }

    private GraphCandidateBatchVO toBatchVO(KnowledgeGraphCandidateBatch batch, List<KnowledgeGraphCandidate> candidates) {
        GraphCandidateBatchVO vo = new GraphCandidateBatchVO();
        vo.setId(batch.getId());
        vo.setCourseId(batch.getCourseId());
        vo.setBatchKey(batch.getBatchKey());
        vo.setInputManifest(readMap(batch.getInputManifestJson(), "输入清单"));
        vo.setExtractor(batch.getExtractor());
        vo.setModelName(batch.getModelName());
        vo.setPromptVersion(batch.getPromptVersion());
        vo.setStatus(batch.getStatus());
        vo.setCreatedBy(batch.getCreatedBy());
        vo.setCreatedAt(batch.getCreatedAt());
        List<GraphCandidateVO> candidateVOs = new ArrayList<>();
        int pending = 0;
        int approved = 0;
        int rejected = 0;
        int merged = 0;
        if (candidates != null) {
            for (KnowledgeGraphCandidate candidate : candidates) {
                if (KnowledgeGraphCandidate.STATUS_PENDING.equals(candidate.getReviewStatus())) {
                    pending++;
                } else if (KnowledgeGraphCandidate.STATUS_APPROVED.equals(candidate.getReviewStatus())) {
                    approved++;
                } else if (KnowledgeGraphCandidate.STATUS_REJECTED.equals(candidate.getReviewStatus())) {
                    rejected++;
                } else if (KnowledgeGraphCandidate.STATUS_MERGED.equals(candidate.getReviewStatus())) {
                    merged++;
                }
                candidateVOs.add(toCandidateVO(candidate));
            }
        }
        vo.setPendingCount(pending);
        vo.setApprovedCount(approved);
        vo.setRejectedCount(rejected);
        vo.setMergedCount(merged);
        vo.setCandidates(candidateVOs);
        return vo;
    }

    private GraphCandidateVO toCandidateVO(KnowledgeGraphCandidate candidate) {
        GraphCandidateVO vo = new GraphCandidateVO();
        vo.setId(candidate.getId());
        vo.setBatchId(candidate.getBatchId());
        vo.setCourseId(candidate.getCourseId());
        vo.setEntityType(candidate.getEntityType());
        vo.setCandidateKey(candidate.getCandidateKey());
        vo.setPayload(readMap(candidate.getPayloadJson(), "候选载荷"));
        vo.setSourceRefs(readList(candidate.getSourceRefsJson(), "候选证据"));
        vo.setExtractor(candidate.getExtractor());
        vo.setModelName(candidate.getModelName());
        vo.setPromptVersion(candidate.getPromptVersion());
        vo.setConfidence(candidate.getConfidence());
        vo.setDedupKey(candidate.getDedupKey());
        vo.setMergeOf(candidate.getMergeOf());
        vo.setReviewStatus(candidate.getReviewStatus());
        vo.setReviewedBy(candidate.getReviewedBy());
        vo.setReviewedAt(candidate.getReviewedAt());
        vo.setReviewNote(candidate.getReviewNote());
        vo.setCreatedAt(candidate.getCreatedAt());
        return vo;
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
            log.warn("候选批次 JSON 解析失败（{}）", label, e);
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, label + "解析失败");
        }
    }

    private List<Map<String, Object>> readList(String json, String label) {
        try {
            return objectMapper.readValue(json == null ? "[]" : json,
                    new TypeReference<List<Map<String, Object>>>() { });
        } catch (JsonProcessingException e) {
            log.warn("候选批次 JSON 解析失败（{}）", label, e);
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, label + "解析失败");
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(String preferred, String fallback) {
        String first = trimToNull(preferred);
        return first != null ? first : trimToNull(fallback);
    }
}