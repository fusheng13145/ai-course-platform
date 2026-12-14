package com.aicourse.knowledge.application;

import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.knowledge.model.KnowledgePointResource;
import com.aicourse.storage.model.Resource;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.knowledge.domain.KnowledgePointResourceService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.knowledge.api.vo.KnowledgePointResourceBindVO;
import com.aicourse.knowledge.api.vo.KnowledgeVOs;
import com.aicourse.storage.model.ResourceVOs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("KnowledgePointResourceApplicationService：点级资源挂接")
class KnowledgePointResourceApplicationServiceTest {

    @Mock private KnowledgePointService knowledgePointService;
    @Mock private KnowledgePointResourceService mappingService;
    @Mock private ResourceService resourceService;
    @Mock private CourseAccessControl courseAccessControl;

    private KnowledgePointResourceApplicationService service;
    private Authentication auth;

    @BeforeEach
    void setUp() {
        service = new KnowledgePointResourceApplicationService(
                knowledgePointService, mappingService, resourceService, courseAccessControl);
        auth = new UsernamePasswordAuthenticationToken(9L, "n/a", List.of());
        KnowledgePoint point = new KnowledgePoint();
        point.setId(1L);
        point.setCourseId(100L);
        point.setName("TCP");
        lenient().when(knowledgePointService.getById(1L)).thenReturn(point);
    }

    @Test
    @DisplayName("学生可见显式挂接资源，只排除审核隐藏，并保持绑定顺序")
    void list_studentFiltersHiddenOnly() {
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(mappingService.resourceIdsOf(1L)).thenReturn(List.of(11L, 12L, 13L));
        when(resourceService.listByIds(any())).thenReturn(List.of(
                resource(11L, 100L, true, null),
                resource(12L, 100L, false, null),
                resource(13L, 100L, true, Resource.MODERATION_HIDDEN)));

        List<ResourceVOs.ResourceVO> result = service.list(1L, auth);

        assertEquals(2, result.size());
        assertEquals(11L, result.get(0).getId());
        assertEquals(12L, result.get(1).getId());
    }

    @Test
    @DisplayName("教师绑定：跳过已存在，只保存新增")
    void bind_skipsExistingAndSavesNew() {
        when(resourceService.listByIds(any())).thenReturn(List.of(
                resource(11L, 100L, true, null), resource(12L, 100L, true, null)));
        KnowledgePointResource existing = new KnowledgePointResource();
        existing.setKnowledgePointId(1L);
        existing.setResourceId(11L);
        when(mappingService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(List.of(existing));

        KnowledgePointResourceBindVO result = service.bind(1L, List.of(11L, 12L), auth);

        assertEquals(1, result.getBound());
        assertEquals(1, result.getSkipped());
        verify(mappingService).save(any(KnowledgePointResource.class));
    }

    @Test
    @DisplayName("跨课程资源不能挂到该知识点")
    void bind_rejectsCrossCourseResource() {
        when(resourceService.listByIds(any())).thenReturn(List.of(
                resource(11L, 200L, true, null)));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.bind(1L, List.of(11L), auth));

        assertTrue(error.getMessage().contains("不属于当前知识点所在课程"));
        verify(mappingService, never()).save(any());
    }

    @Test
    @DisplayName("解绑按知识点+资源精确删除")
    void unbind_removesOnlyTargetMapping() {
        when(mappingService.remove(any())).thenReturn(true);

        assertTrue(service.unbind(1L, 11L, auth));

        verify(mappingService).remove(any());
        verify(courseAccessControl).assertCanManageCourseForWrite(anyLong(), any());
    }

    @Test
    @DisplayName("批量解绑返回真实命中数：没挂过的 ID 不计入")
    void unbindBatch_returnsActualRemovedCount() {
        KnowledgePointResource first = mapping(501L, 1L, 11L);
        KnowledgePointResource second = mapping(502L, 1L, 12L);
        when(mappingService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(List.of(first, second));

        int removed = service.unbindBatch(1L, List.of(11L, 12L, 99L), auth);

        assertEquals(2, removed);
        verify(mappingService).removeByIds(List.of(501L, 502L));
    }

    @Test
    @DisplayName("批量解绑：一个都没挂时不发删除语句")
    void unbindBatch_noopWhenNothingBound() {
        when(mappingService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(List.of());

        assertEquals(0, service.unbindBatch(1L, List.of(11L), auth));
        verify(mappingService, never()).removeByIds(any());
    }

    @Test
    @DisplayName("批量解绑：空列表 400，且要求先过课程管理权限")
    void unbindBatch_rejectsEmpty() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.unbindBatch(1L, List.of(), auth));

        assertTrue(error.getMessage().contains("至少选择一个资源"));
        verify(courseAccessControl).assertCanManageCourseForWrite(anyLong(), any());
        verify(mappingService, never()).list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
    }

    @Test
    @DisplayName("资源侧反查按绑定顺序返回同课程知识点")
    void pointsOfResource_keepsOrder() {
        when(resourceService.getById(11L)).thenReturn(resource(11L, 100L, false, null));
        KnowledgePointResource first = new KnowledgePointResource();
        first.setResourceId(11L);
        first.setKnowledgePointId(2L);
        KnowledgePointResource second = new KnowledgePointResource();
        second.setResourceId(11L);
        second.setKnowledgePointId(1L);
        when(mappingService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(List.of(first, second));
        when(knowledgePointService.listByIds(any())).thenReturn(List.of(
                point(1L, 100L, "TCP"), point(2L, 100L, "IP")));

        List<KnowledgeVOs.PointVO> result = service.pointsOfResource(11L, auth);

        assertEquals(List.of(2L, 1L), result.stream().map(KnowledgeVOs.PointVO::getId).toList());
    }

    @Test
    @DisplayName("资源侧整组替换拒绝跨课程知识点，且不清理旧挂接")
    void replaceForResource_rejectsCrossCoursePoint() {
        when(resourceService.getById(11L)).thenReturn(resource(11L, 100L, false, null));
        when(knowledgePointService.listByIds(any())).thenReturn(List.of(point(1L, 200L, "别的课")));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.replaceForResource(11L, List.of(1L), auth));

        assertTrue(error.getMessage().contains("不属于当前资源所在课程"));
        verify(mappingService, never()).remove(any());
    }

    private KnowledgePointResource mapping(Long id, Long pointId, Long resourceId) {
        KnowledgePointResource mapping = new KnowledgePointResource();
        mapping.setId(id);
        mapping.setKnowledgePointId(pointId);
        mapping.setResourceId(resourceId);
        return mapping;
    }

    private KnowledgePoint point(Long id, Long courseId, String name) {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(id);
        point.setCourseId(courseId);
        point.setName(name);
        return point;
    }

    private Resource resource(Long id, Long courseId, boolean visible, String moderation) {
        Resource resource = new Resource();
        resource.setId(id);
        resource.setCourseId(courseId);
        resource.setFileName("r" + id + ".pdf");
        resource.setVisibleToAll(visible);
        resource.setModerationStatus(moderation);
        return resource;
    }
}
