package com.aicourse.storage.domain;

import com.aicourse.governance.domain.OperationLogService;
import com.aicourse.governance.model.OperationLog;
import com.aicourse.storage.model.Resource;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.domain.CourseKnowledgeBaseService;
import com.aicourse.storage.domain.ResourceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** SC-05b：资源生命周期状态变更、知识库同步与复查。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ResourceLifecycleServiceImplTest {

    @Mock
    private ResourceService resourceService;
    @Mock
    private CourseKnowledgeBaseService courseKnowledgeBaseService;
    @Mock
    private com.aicourse.governance.domain.OperationLogService operationLogService;

    private ResourceLifecycleServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ResourceLifecycleServiceImpl(resourceService, courseKnowledgeBaseService,
                operationLogService);
        when(resourceService.updateById(any())).thenReturn(true);
    }

    private Resource resource(Long id, Long courseId, String lifecycle) {
        Resource r = new Resource();
        r.setId(id);
        r.setCourseId(courseId);
        r.setFileName("讲义.pdf");
        r.setLifecycleStatus(lifecycle);
        return r;
    }

    @Test
    @DisplayName("OFFLINE：落库为 OFFLINE，重建后复查 stale=0")
    void transition_offline_reconcilesAndRechecks() {
        Resource r = resource(21L, 4178L, Resource.LIFECYCLE_PUBLISHED);
        when(resourceService.getById(21L)).thenReturn(r);
        when(courseKnowledgeBaseService.buildFromCourse(4178L))
                .thenReturn("{\"mode\":\"ENGINE\",\"corpusVersion\":\"v2\",\"removed\":1}");
        when(courseKnowledgeBaseService.inspectLifecycle(4178L))
                .thenReturn("{\"mode\":\"ENGINE\",\"stale\":[],\"missing\":[],\"unmanaged\":[{\"name\":\"教师手写\"}]}");

        Map<String, Object> out = service.transition(21L, "OFFLINE", "学期结束");

        assertEquals(Resource.LIFECYCLE_OFFLINE, r.getLifecycleStatus());
        verify(resourceService).updateById(r);
        assertEquals("ENGINE", out.get("ragSync"));
        assertEquals("v2", out.get("corpusVersion"));
        assertEquals(0, out.get("stale"));
        assertEquals(1, out.get("unmanaged"));
        assertEquals(Resource.LIFECYCLE_PUBLISHED, out.get("before"));
        assertEquals(Resource.LIFECYCLE_OFFLINE, out.get("lifecycleStatus"));
    }

    @Test
    @DisplayName("PUBLISH / ARCHIVE 映射到独立状态，不影响审核状态")
    void transition_mapsActions() {
        Resource r = resource(22L, 1L, Resource.LIFECYCLE_OFFLINE);
        r.setModerationStatus(Resource.MODERATION_NORMAL);
        when(resourceService.getById(22L)).thenReturn(r);
        when(courseKnowledgeBaseService.buildFromCourse(1L)).thenReturn("{\"mode\":\"ENGINE\"}");
        when(courseKnowledgeBaseService.inspectLifecycle(1L))
                .thenReturn("{\"mode\":\"ENGINE\",\"stale\":[],\"missing\":[]}");

        service.transition(22L, "archive", null);
        assertEquals(Resource.LIFECYCLE_ARCHIVED, r.getLifecycleStatus());
        assertEquals(Resource.MODERATION_NORMAL, r.getModerationStatus());

        service.transition(22L, "publish", null);
        assertEquals(Resource.LIFECYCLE_PUBLISHED, r.getLifecycleStatus());
        assertEquals(Resource.MODERATION_NORMAL, r.getModerationStatus());
    }

    @Test
    @DisplayName("非法 action 返回 400，且不落库")
    void transition_unknownAction_rejected() {
        when(resourceService.getById(21L)).thenReturn(resource(21L, 1L, Resource.LIFECYCLE_PUBLISHED));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.transition(21L, "DELETE", null));

        assertEquals(400, e.getCode());
        verify(resourceService, never()).updateById(any());
    }

    @Test
    @DisplayName("资源不存在返回 404")
    void transition_missingResource_404() {
        when(resourceService.getById(99L)).thenReturn(null);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.transition(99L, "OFFLINE", null));
        assertEquals(404, e.getCode());
        verifyNoInteractions(courseKnowledgeBaseService);
    }

    @Test
    @DisplayName("状态写入失败：500，且不重建、不留假审计")
    void transition_updateFails_500() {
        Resource r = resource(25L, 1L, Resource.LIFECYCLE_PUBLISHED);
        r.setModerationStatus(Resource.MODERATION_NORMAL);
        when(resourceService.getById(25L)).thenReturn(r);
        when(resourceService.updateById(any())).thenReturn(false);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.transition(25L, "OFFLINE", null, 7L));

        assertEquals(500, e.getCode());
        verifyNoInteractions(courseKnowledgeBaseService, operationLogService);
    }

    @Test
    @DisplayName("审核隐藏的资源不能直接发布为语料：409，且不落库、不重建")
    void transition_publishHidden_conflict() {
        Resource r = resource(23L, 1L, Resource.LIFECYCLE_OFFLINE);
        r.setModerationStatus(Resource.MODERATION_HIDDEN);
        when(resourceService.getById(23L)).thenReturn(r);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.transition(23L, "PUBLISH", "误操作", 7L));

        assertEquals(409, e.getCode());
        assertEquals(Resource.LIFECYCLE_OFFLINE, r.getLifecycleStatus());
        verify(resourceService, never()).updateById(any());
        verifyNoInteractions(courseKnowledgeBaseService, operationLogService);
    }

    @Test
    @DisplayName("状态变更写操作日志：模块/动作/原因/操作人可追溯")
    void transition_writesAuditLog() {
        Resource r = resource(24L, 1L, Resource.LIFECYCLE_PUBLISHED);
        r.setModerationStatus(Resource.MODERATION_NORMAL);
        when(resourceService.getById(24L)).thenReturn(r);
        when(courseKnowledgeBaseService.buildFromCourse(1L)).thenReturn("{\"mode\":\"ENGINE\"}");
        when(courseKnowledgeBaseService.inspectLifecycle(1L))
                .thenReturn("{\"mode\":\"ENGINE\",\"stale\":[],\"missing\":[]}");

        service.transition(24L, "OFFLINE", "学期结束", 7L);

        var captor = org.mockito.ArgumentCaptor.forClass(com.aicourse.governance.model.OperationLog.class);
        verify(operationLogService).save(captor.capture());
        var saved = captor.getValue();
        assertEquals("ResourceLifecycle", saved.getModule());
        assertEquals("OFFLINE", saved.getAction());
        assertEquals("24", saved.getTargetId());
        assertEquals(7L, saved.getUserId());
        assertTrue(saved.getParams().contains("学期结束"));
    }

    @Test
    @DisplayName("引擎不可用：状态仍落库，ragSync=UNAVAILABLE，不伪造复查结果")
    void transition_engineUnavailable_keepsStatus() {
        Resource r = resource(21L, 1L, Resource.LIFECYCLE_PUBLISHED);
        when(resourceService.getById(21L)).thenReturn(r);
        when(courseKnowledgeBaseService.buildFromCourse(1L))
                .thenReturn("{\"mode\":\"UNAVAILABLE\",\"code\":503}");

        Map<String, Object> out = service.transition(21L, "OFFLINE", null);

        assertEquals(Resource.LIFECYCLE_OFFLINE, r.getLifecycleStatus());
        assertEquals("UNAVAILABLE", out.get("ragSync"));
        assertTrue(out.get("note").toString().contains("引擎不可用"));
        verify(courseKnowledgeBaseService, never()).inspectLifecycle(anyLong());
    }

    @Test
    @DisplayName("重建抛异常：返回 FAILED，不把异常抛给调用方")
    void reconcile_buildFailure_reported() {
        when(courseKnowledgeBaseService.buildFromCourse(1L)).thenThrow(new RuntimeException("boom"));

        Map<String, Object> out = service.reconcile(1L);

        assertEquals("FAILED", out.get("ragSync"));
        assertTrue(out.get("note").toString().contains("请稍后重建"));
    }
}
