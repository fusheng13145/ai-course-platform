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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeGraphVersionServiceImplTest {

    @Mock private KnowledgeGraphCandidateBatchMapper batchMapper;
    @Mock private KnowledgeGraphCandidateMapper candidateMapper;
    @Mock private KnowledgeGraphVersionMapper versionMapper;
    @Mock private KnowledgeGraphSnapshotRepository snapshotRepository;
    @Mock private KnowledgeGraphService knowledgeGraphService;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private Authentication auth;

    private KnowledgeGraphVersionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeGraphVersionServiceImpl(batchMapper, candidateMapper, versionMapper,
                snapshotRepository, knowledgeGraphService, courseAccessControl, new ObjectMapper());
        lenient().when(auth.getPrincipal()).thenReturn(4L);
    }

    @Test
    void publishBatchAppliesApprovedCandidateAndRecordsPublishedVersion() {
        KnowledgeGraphCandidateBatch batch = batch(100L, KnowledgeGraphCandidateBatch.STATUS_APPROVED);
        when(batchMapper.selectById(100L)).thenReturn(batch);
        when(candidateMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                candidate(11L, KnowledgeGraphCandidate.STATUS_APPROVED, "POINT",
                        "{\"id\":20050,\"name\":\"CSMA/CD 与交换机\",\"parentId\":7000016}"),
                candidate(12L, KnowledgeGraphCandidate.STATUS_REJECTED, "RELATION",
                        "{\"id\":7001003,\"sourceId\":7000011,\"targetId\":7000016,\"relationType\":\"PREREQUISITE\"}")));
        when(snapshotRepository.readFrozenText("tools/calibration/frozen.txt", "abc")).thenReturn("原文包含 CSMA/CD 的核心思想。");
        when(snapshotRepository.pointExistsInCourse(7000016L, 4178L)).thenReturn(true);
        when(snapshotRepository.listPoints(4178L)).thenReturn(List.of(point(20050L)));
        when(snapshotRepository.listRelations(4178L)).thenReturn(List.of(relation(7001003L)));
        when(knowledgeGraphService.ingest(4178L)).thenReturn("{\"code\":200,\"nodes\":1,\"relations\":1}");
        when(versionMapper.selectList(any(Wrapper.class))).thenReturn(new ArrayList<>());
        int[] ids = {0};
        doAnswer(invocation -> {
            KnowledgeGraphVersion version = invocation.getArgument(0);
            version.setId(900L + ids[0]++);
            return 1;
        }).when(versionMapper).insert(any(KnowledgeGraphVersion.class));

        GraphVersionVO vo = service.publishBatch(100L, publishDto("首版发布"), auth);

        assertEquals(900L, vo.getId());
        assertEquals(1, vo.getVersionNo());
        assertEquals(KnowledgeGraphVersion.STATUS_PUBLISHED, vo.getStatus());
        assertEquals(100L, vo.getSourceBatchId());
        assertEquals(1, vo.getNodeCount());
        assertEquals(1, vo.getRelationCount());
        assertNotNull(vo.getManifest());
        verify(snapshotRepository).upsertPoint(any());
        verify(knowledgeGraphService).ingest(4178L);
        assertEquals(KnowledgeGraphCandidateBatch.STATUS_PUBLISHED, batch.getStatus());
        ArgumentCaptor<KnowledgeGraphVersion> captor = ArgumentCaptor.forClass(KnowledgeGraphVersion.class);
        verify(versionMapper).insert(captor.capture());
        assertTrue(captor.getValue().getManifestJson().contains("\"schema\":\"kg-version-manifest/v1\""));
        assertTrue(captor.getValue().getManifestJson().contains("\"approved\":1"));
    }

    @Test
    void publishRejectsBatchNotApproved() {
        when(batchMapper.selectById(100L)).thenReturn(batch(100L, KnowledgeGraphCandidateBatch.STATUS_REVIEWING));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.publishBatch(100L, new GraphVersionPublishDTO(), auth));

        assertEquals(ApiCode.CONFLICT, ex.getCode());
        assertTrue(ex.getMessage().contains("仅 APPROVED"));
        verify(candidateMapper, never()).selectList(any(Wrapper.class));
    }

    @Test
    void publishRejectsEvidenceNotInChapterText() {
        when(batchMapper.selectById(100L)).thenReturn(batch(100L, KnowledgeGraphCandidateBatch.STATUS_APPROVED));
        when(candidateMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                candidate(11L, KnowledgeGraphCandidate.STATUS_APPROVED, "POINT",
                        "{\"id\":20050,\"name\":\"CSMA/CD 与交换机\"}")));
        when(snapshotRepository.readFrozenText("tools/calibration/frozen.txt", "abc"))
                .thenReturn("章节正文不包含这句引文。");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.publishBatch(100L, new GraphVersionPublishDTO(), auth));

        assertEquals(ApiCode.CONFLICT, ex.getCode());
        assertTrue(ex.getMessage().contains("未在冻结原文命中"));
        verify(snapshotRepository, never()).upsertPoint(any());
        verify(knowledgeGraphService, never()).ingest(anyLong());
    }

    @Test
    void publishFailsWhenGraphEngineUnavailable() {
        when(batchMapper.selectById(100L)).thenReturn(batch(100L, KnowledgeGraphCandidateBatch.STATUS_APPROVED));
        when(candidateMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                candidate(11L, KnowledgeGraphCandidate.STATUS_APPROVED, "POINT",
                        "{\"id\":20050,\"name\":\"CSMA/CD 与交换机\"}")));
        when(snapshotRepository.readFrozenText("tools/calibration/frozen.txt", "abc")).thenReturn("原文包含 CSMA/CD 的核心思想。");
        when(snapshotRepository.listPoints(4178L)).thenReturn(List.of(point(20050L)));
        when(snapshotRepository.listRelations(4178L)).thenReturn(List.of());
        when(knowledgeGraphService.ingest(4178L)).thenReturn("{\"code\":503}");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.publishBatch(100L, new GraphVersionPublishDTO(), auth));

        assertEquals(ApiCode.SERVICE_UNAVAILABLE, ex.getCode());
        verify(versionMapper, never()).insert(any(KnowledgeGraphVersion.class));
    }

    @Test
    void rollbackCreatesNewVersionFromHistoricalManifest() {
        KnowledgeGraphVersion target = version(1L, 1, KnowledgeGraphVersion.STATUS_SUPERSEDED, 100L, null);
        when(versionMapper.selectById(1L)).thenReturn(target);
        when(snapshotRepository.listPoints(4178L)).thenReturn(new ArrayList<>(List.of(point(20050L))));
        when(snapshotRepository.listRelations(4178L)).thenReturn(new ArrayList<>(List.of(relation(7001003L))));
        when(knowledgeGraphService.ingest(4178L)).thenReturn("{\"code\":200}");
        when(versionMapper.selectList(any(Wrapper.class))).thenReturn(new ArrayList<>(List.of(target)));
        int[] ids = {0};
        doAnswer(invocation -> {
            KnowledgeGraphVersion version = invocation.getArgument(0);
            version.setId(910L + ids[0]++);
            return 1;
        }).when(versionMapper).insert(any(KnowledgeGraphVersion.class));

        GraphVersionRollbackDTO dto = new GraphVersionRollbackDTO();
        dto.setNote("演练回滚到 v1");
        GraphVersionVO vo = service.rollbackToVersion(1L, dto, auth);

        assertEquals(910L, vo.getId());
        assertEquals(2, vo.getVersionNo());
        assertEquals(1L, vo.getRolledBackFrom());
        assertEquals(KnowledgeGraphVersion.STATUS_PUBLISHED, vo.getStatus());
        assertEquals(1, vo.getNodeCount());
        verify(snapshotRepository).upsertPoint(any());
        verify(snapshotRepository).upsertRelation(any());
        ArgumentCaptor<KnowledgeGraphVersion> captor = ArgumentCaptor.forClass(KnowledgeGraphVersion.class);
        verify(versionMapper).insert(captor.capture());
        assertEquals(1L, captor.getValue().getRolledBackFrom());
        assertEquals(KnowledgeGraphVersion.STATUS_SUPERSEDED, target.getStatus());
        assertTrue(captor.getValue().getManifestJson().contains("\"rolledBackFrom\":1"));
    }

    @Test
    void rollbackRefusesToDeletePointStillReferenced() {
        KnowledgeGraphVersion target = version(1L, 1, KnowledgeGraphVersion.STATUS_PUBLISHED, 100L, null);
        when(versionMapper.selectById(1L)).thenReturn(target);
        when(snapshotRepository.listPoints(4178L)).thenReturn(List.of(point(20050L), point(99999L)));
        when(snapshotRepository.listRelations(4178L)).thenReturn(List.of());
        when(snapshotRepository.findPointReferenceBlockers(99999L)).thenReturn(List.of("题目绑定"));

        GraphVersionRollbackDTO dto = new GraphVersionRollbackDTO();
        dto.setNote("回滚");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.rollbackToVersion(1L, dto, auth));

        assertEquals(ApiCode.CONFLICT, ex.getCode());
        assertTrue(ex.getMessage().contains("仍被引用"));
        verify(snapshotRepository, never()).deletePoint(anyLong());
        verify(knowledgeGraphService, never()).ingest(anyLong());
    }

    private GraphVersionPublishDTO publishDto(String note) {
        GraphVersionPublishDTO dto = new GraphVersionPublishDTO();
        dto.setNote(note);
        return dto;
    }

    private KnowledgeGraphCandidateBatch batch(Long id, String status) {
        KnowledgeGraphCandidateBatch batch = new KnowledgeGraphCandidateBatch();
        batch.setId(id);
        batch.setCourseId(4178L);
        batch.setBatchKey("shadow-ch3");
        batch.setStatus(status);
        batch.setInputManifestJson("{\"chapterId\":7003003,\"frozenTextPath\":\"tools/calibration/frozen.txt\","
                + "\"frozenTextSha256\":\"abc\"}");
        return batch;
    }

    private KnowledgeGraphCandidate candidate(Long id, String status, String entityType, String payloadJson) {
        KnowledgeGraphCandidate c = new KnowledgeGraphCandidate();
        c.setId(id);
        c.setBatchId(100L);
        c.setCourseId(4178L);
        c.setEntityType(entityType);
        c.setCandidateKey(entityType + ":" + id);
        c.setPayloadJson(payloadJson);
        c.setSourceRefsJson("[{\"documentId\":\"chapter:7003003\",\"chapterId\":7003003,"
                + "\"quote\":\"CSMA/CD 的核心思想\"}]");
        c.setDedupKey("d" + id);
        c.setReviewStatus(status);
        return c;
    }

    private Map<String, Object> point(Long id) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put("name", "CSMA/CD 与交换机");
        node.put("courseId", 4178L);
        node.put("parentId", 7000016L);
        node.put("pointType", "PRINCIPLE");
        return node;
    }

    private Map<String, Object> relation(Long id) {
        Map<String, Object> relation = new LinkedHashMap<>();
        relation.put("id", id);
        relation.put("sourceId", 7000011L);
        relation.put("targetId", 7000016L);
        relation.put("relationType", "PREREQUISITE");
        relation.put("isQuarantined", false);
        return relation;
    }

    private KnowledgeGraphVersion version(Long id, int no, String status, Long sourceBatchId, Long rolledBackFrom) {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schema", "kg-version-manifest/v1");
        manifest.put("courseId", 4178L);
        manifest.put("nodes", List.of(point(20050L)));
        manifest.put("relations", List.of(relation(7001003L)));
        KnowledgeGraphVersion version = new KnowledgeGraphVersion();
        version.setId(id);
        version.setCourseId(4178L);
        version.setVersionNo(no);
        version.setStatus(status);
        version.setSourceBatchId(sourceBatchId);
        version.setRolledBackFrom(rolledBackFrom);
        version.setNodeCount(1);
        version.setRelationCount(1);
        version.setCreatedAt(LocalDateTime.now());
        try {
            version.setManifestJson(new ObjectMapper().writeValueAsString(manifest));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return version;
    }
}