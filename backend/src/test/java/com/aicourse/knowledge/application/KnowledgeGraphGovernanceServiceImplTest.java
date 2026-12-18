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
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeGraphGovernanceServiceImplTest {

    @Mock private KnowledgeGraphCandidateBatchMapper batchMapper;
    @Mock private KnowledgeGraphCandidateMapper candidateMapper;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private Authentication auth;

    private KnowledgeGraphGovernanceServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeGraphGovernanceServiceImpl(batchMapper, candidateMapper, courseAccessControl,
                new ObjectMapper());
        org.mockito.Mockito.lenient().when(auth.getPrincipal()).thenReturn(4L);
    }

    @Test
    void importBatchPersistsPendingCandidatesAndIgnoresProvidedReviewStatus() {
        when(batchMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        int[] candidateIds = {0};
        doAnswer(invocation -> {
            KnowledgeGraphCandidateBatch batch = invocation.getArgument(0);
            batch.setId(100L);
            return 1;
        }).when(batchMapper).insert(any(KnowledgeGraphCandidateBatch.class));
        doAnswer(invocation -> {
            KnowledgeGraphCandidate candidate = invocation.getArgument(0);
            candidate.setId(1000L + candidateIds[0]++);
            return 1;
        }).when(candidateMapper).insert(any(KnowledgeGraphCandidate.class));
        when(candidateMapper.selectList(any(Wrapper.class))).thenReturn(new ArrayList<>());

        GraphCandidateBatchVO vo = service.importBatch(validImport(), auth);

        assertEquals(100L, vo.getId());
        assertEquals(KnowledgeGraphCandidateBatch.STATUS_CREATED, vo.getStatus());
        ArgumentCaptor<KnowledgeGraphCandidate> captor = ArgumentCaptor.forClass(KnowledgeGraphCandidate.class);
        verify(candidateMapper).insert(captor.capture());
        KnowledgeGraphCandidate saved = captor.getValue();
        assertEquals(KnowledgeGraphCandidate.STATUS_PENDING, saved.getReviewStatus());
        assertEquals("POINT", saved.getEntityType());
        assertEquals("shadow-v1", saved.getExtractor());
        assertEquals(0, new BigDecimal("0.8").compareTo(saved.getConfidence()));
        assertTrue(saved.getSourceRefsJson().contains("CSMA/CD 的核心思想是先听后发"));
        verify(courseAccessControl).assertCanManageCourseForWrite(4178L, auth);
    }

    @Test
    void importBatchIsIdempotentByCourseAndBatchKey() {
        KnowledgeGraphCandidateBatch existing = new KnowledgeGraphCandidateBatch();
        existing.setId(100L);
        existing.setCourseId(4178L);
        existing.setBatchKey("shadow-ch3");
        existing.setStatus(KnowledgeGraphCandidateBatch.STATUS_CREATED);
        existing.setInputManifestJson("{\"chapters\":[3]}");
        existing.setCreatedAt(LocalDateTime.now());
        when(batchMapper.selectOne(any(Wrapper.class))).thenReturn(existing);
        when(candidateMapper.selectList(any(Wrapper.class))).thenReturn(new ArrayList<>());

        GraphCandidateBatchVO vo = service.importBatch(validImport(), auth);

        assertEquals(100L, vo.getId());
        verify(batchMapper, never()).insert(any(KnowledgeGraphCandidateBatch.class));
        verify(candidateMapper, never()).insert(any(KnowledgeGraphCandidate.class));
    }

    @Test
    void importRejectsCandidateWithoutEvidenceQuote() {
        GraphCandidateBatchImportDTO dto = validImport();
        dto.getCandidates().get(0).getSourceRefs().get(0).setQuote("  ");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.importBatch(dto, auth));

        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        assertTrue(ex.getMessage().contains("证据引文不能为空"));
    }

    @Test
    void importRejectsDuplicateCandidateKeyInBatch() {
        GraphCandidateBatchImportDTO dto = validImport();
        dto.getCandidates().add(validImport().getCandidates().get(0));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.importBatch(dto, auth));

        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        assertTrue(ex.getMessage().contains("候选键重复"));
    }

    @Test
    void reviewApproveMovesBatchToReviewingThenApproved() {
        KnowledgeGraphCandidate c1 = pendingCandidate(11L, 100L);
        KnowledgeGraphCandidate c2 = pendingCandidate(12L, 100L);
        List<KnowledgeGraphCandidate> candidates = new ArrayList<>(List.of(c1, c2));
        KnowledgeGraphCandidateBatch batch = batch(100L);
        when(candidateMapper.selectById(11L)).thenReturn(c1);
        when(batchMapper.selectById(100L)).thenReturn(batch);
        when(candidateMapper.selectList(any(Wrapper.class))).thenReturn(candidates);

        GraphCandidateReviewDTO dto = new GraphCandidateReviewDTO();
        dto.setStatus("approved");
        GraphCandidateVO vo = service.reviewCandidate(11L, dto, auth);
        assertEquals(KnowledgeGraphCandidate.STATUS_APPROVED, vo.getReviewStatus());
        assertEquals(KnowledgeGraphCandidateBatch.STATUS_REVIEWING, batch.getStatus());

        when(candidateMapper.selectById(12L)).thenReturn(c2);
        GraphCandidateVO second = service.reviewCandidate(12L, dto, auth);
        assertEquals(KnowledgeGraphCandidate.STATUS_APPROVED, second.getReviewStatus());
        assertEquals(KnowledgeGraphCandidateBatch.STATUS_APPROVED, batch.getStatus());
    }

    @Test
    void reviewRejectRequiresNote() {
        KnowledgeGraphCandidate c = pendingCandidate(11L, 100L);
        when(candidateMapper.selectById(11L)).thenReturn(c);
        when(batchMapper.selectById(100L)).thenReturn(batch(100L));
        GraphCandidateReviewDTO dto = new GraphCandidateReviewDTO();
        dto.setStatus("REJECTED");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.reviewCandidate(11L, dto, auth));

        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        assertTrue(ex.getMessage().contains("审核备注"));
        assertEquals(KnowledgeGraphCandidate.STATUS_PENDING, c.getReviewStatus());
    }

    @Test
    void reviewMergeRequiresMergeOfAndNote() {
        KnowledgeGraphCandidate c = pendingCandidate(11L, 100L);
        KnowledgeGraphCandidateBatch batch = batch(100L);
        when(candidateMapper.selectById(11L)).thenReturn(c);
        when(batchMapper.selectById(100L)).thenReturn(batch);
        GraphCandidateReviewDTO dto = new GraphCandidateReviewDTO();
        dto.setStatus("MERGED");
        dto.setNote("与既有知识点重复");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.reviewCandidate(11L, dto, auth));
        assertTrue(ex.getMessage().contains("mergeOf"));

        dto.setMergeOf(88L);
        when(candidateMapper.selectList(any(Wrapper.class))).thenReturn(new ArrayList<>(List.of(c)));
        GraphCandidateVO vo = service.reviewCandidate(11L, dto, auth);
        assertEquals(KnowledgeGraphCandidate.STATUS_MERGED, vo.getReviewStatus());
        assertEquals(88L, vo.getMergeOf());
        assertEquals(KnowledgeGraphCandidateBatch.STATUS_REJECTED, batch.getStatus());
    }

    @Test
    void reviewRejectsAlreadyTerminalCandidate() {
        KnowledgeGraphCandidate c = pendingCandidate(11L, 100L);
        c.setReviewStatus(KnowledgeGraphCandidate.STATUS_APPROVED);
        when(candidateMapper.selectById(11L)).thenReturn(c);
        when(batchMapper.selectById(100L)).thenReturn(batch(100L));
        GraphCandidateReviewDTO dto = new GraphCandidateReviewDTO();
        dto.setStatus("REJECTED");
        dto.setNote("改判");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.reviewCandidate(11L, dto, auth));

        assertEquals(ApiCode.CONFLICT, ex.getCode());
        assertTrue(ex.getMessage().contains("仅 PENDING"));
    }

    @Test
    void reviewRejectsPublishedBatch() {
        KnowledgeGraphCandidate c = pendingCandidate(11L, 100L);
        KnowledgeGraphCandidateBatch batch = batch(100L);
        batch.setStatus(KnowledgeGraphCandidateBatch.STATUS_PUBLISHED);
        when(candidateMapper.selectById(11L)).thenReturn(c);
        when(batchMapper.selectById(100L)).thenReturn(batch);
        GraphCandidateReviewDTO dto = new GraphCandidateReviewDTO();
        dto.setStatus("APPROVED");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.reviewCandidate(11L, dto, auth));

        assertEquals(ApiCode.CONFLICT, ex.getCode());
        assertTrue(ex.getMessage().contains("已发布"));
    }

    @Test
    void listBatchesRequiresCourseManageAndReturnsSummaries() {
        KnowledgeGraphCandidateBatch batch = batch(100L);
        when(batchMapper.selectList(any(Wrapper.class))).thenReturn(List.of(batch));

        List<GraphCandidateBatchVO> list = service.listBatches(4178L, auth);

        assertEquals(1, list.size());
        assertNotNull(list.get(0).getInputManifest());
        verify(courseAccessControl).assertCanManageCourse(4178L, auth);
    }

    private GraphCandidateBatchImportDTO validImport() {
        GraphCandidateSourceRefDTO ref = new GraphCandidateSourceRefDTO();
        ref.setDocumentId("chapter:7003003");
        ref.setChapterId(7003003L);
        ref.setQuote("CSMA/CD 的核心思想是先听后发、边发边听。");
        GraphCandidateImportItemDTO item = new GraphCandidateImportItemDTO();
        item.setCandidateKey("POINT:1");
        item.setEntityType("point");
        item.setPayload(Map.of("name", "CSMA/CD"));
        item.setSourceRefs(new ArrayList<>(List.of(ref)));
        item.setConfidence(new BigDecimal("0.8"));
        item.setDedupKey("point:csma/cd");
        GraphCandidateBatchImportDTO dto = new GraphCandidateBatchImportDTO();
        dto.setCourseId(4178L);
        dto.setBatchKey("shadow-ch3");
        dto.setInputManifest(Map.of("chapters", List.of(3)));
        dto.setExtractor("shadow-v1");
        dto.setCandidates(new ArrayList<>(List.of(item)));
        return dto;
    }

    private KnowledgeGraphCandidate pendingCandidate(Long id, Long batchId) {
        KnowledgeGraphCandidate c = new KnowledgeGraphCandidate();
        c.setId(id);
        c.setBatchId(batchId);
        c.setCourseId(4178L);
        c.setEntityType("POINT");
        c.setCandidateKey("POINT:" + id);
        c.setPayloadJson("{}");
        c.setSourceRefsJson("[{\"quote\":\"证据\"}]");
        c.setDedupKey("d" + id);
        c.setReviewStatus(KnowledgeGraphCandidate.STATUS_PENDING);
        return c;
    }

    private KnowledgeGraphCandidateBatch batch(Long id) {
        KnowledgeGraphCandidateBatch batch = new KnowledgeGraphCandidateBatch();
        batch.setId(id);
        batch.setCourseId(4178L);
        batch.setBatchKey("shadow-ch3");
        batch.setStatus(KnowledgeGraphCandidateBatch.STATUS_CREATED);
        batch.setInputManifestJson("{}");
        return batch;
    }
}