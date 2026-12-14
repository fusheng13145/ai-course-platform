package com.aicourse.storage.api;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.storage.api.dto.ResourceTeachingClassDTO;
import com.aicourse.storage.model.Resource;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.shared.security.ResourceAccessSupport;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.storage.domain.FileStorageService;
import com.aicourse.storage.domain.ResourceLifecycleService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.enrollment.domain.TeachingClassService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ResourceMutationControllerTeachingClassTest {

    @Mock
    private ResourceService resourceService;
    @Mock
    private ResourceAccessSupport resourceAccessSupport;
    @Mock
    private FileStorageService fileStorageService;
    @Mock
    private CourseChapterService courseChapterService;
    @Mock
    private ResourceLifecycleService resourceLifecycleService;
    @Mock
    private TeachingClassService teachingClassService;
    @Mock
    private Authentication auth;

    private ResourceMutationController controller;

    @BeforeEach
    void setUp() {
        controller = new ResourceMutationController(resourceService, resourceAccessSupport,
                fileStorageService, courseChapterService, resourceLifecycleService, teachingClassService);
    }

    private Resource resource() {
        Resource resource = new Resource();
        resource.setId(9L);
        resource.setCourseId(1L);
        return resource;
    }

    @Test
    @DisplayName("bindTeachingClass：资源不存在 / 无权 / 参数为空 / 班级不存在或跨课程或未启用")
    void bindTeachingClass_rejectsInvalidInputs() {
        when(resourceService.getById(9L)).thenReturn(null);
        assertEquals(ApiCode.NOT_FOUND,
                controller.bindTeachingClass(9L, params(null), auth).getCode());

        Resource resource = resource();
        when(resourceService.getById(9L)).thenReturn(resource);
        when(resourceAccessSupport.canAccessResource(resource, auth)).thenReturn(false);
        assertEquals(ApiCode.FORBIDDEN,
                controller.bindTeachingClass(9L, params(5L), auth).getCode());

        when(resourceAccessSupport.canAccessResource(resource, auth)).thenReturn(true);
        assertEquals(200, controller.bindTeachingClass(9L, null, auth).getCode());
        verify(resourceService).updateById(resource);
        assertNull(resource.getTeachingClassId());

        when(teachingClassService.getById(5L)).thenReturn(null);
        assertEquals(ApiCode.BAD_REQUEST,
                controller.bindTeachingClass(9L, params(5L), auth).getCode());

        TeachingClass wrongCourse = teachingClass(2L, "ACTIVE");
        when(teachingClassService.getById(5L)).thenReturn(wrongCourse);
        assertEquals(ApiCode.BAD_REQUEST,
                controller.bindTeachingClass(9L, params(5L), auth).getCode());

        TeachingClass inactive = teachingClass(1L, "CLOSED");
        when(teachingClassService.getById(5L)).thenReturn(inactive);
        assertEquals(ApiCode.BAD_REQUEST,
                controller.bindTeachingClass(9L, params(5L), auth).getCode());
    }

    @Test
    @DisplayName("bindTeachingClass：合法班级落库并重建；重建异常不阻断资源设置")
    void bindTeachingClass_updatesAndSwallowsReconcileFailure() {
        Resource resource = resource();
        when(resourceService.getById(9L)).thenReturn(resource);
        when(resourceAccessSupport.canAccessResource(resource, auth)).thenReturn(true);
        when(teachingClassService.getById(5L)).thenReturn(teachingClass(1L, "ACTIVE"));
        when(resourceLifecycleService.reconcile(1L)).thenThrow(new IllegalStateException("engine down"));

        ApiResponse<Void> response = controller.bindTeachingClass(9L, params(5L), auth);

        assertEquals(200, response.getCode());
        assertEquals(5L, resource.getTeachingClassId());
        verify(resourceService).updateById(resource);
        verify(resourceLifecycleService).reconcile(1L);
    }

    private ResourceTeachingClassDTO params(Long classId) {
        ResourceTeachingClassDTO dto = new ResourceTeachingClassDTO();
        dto.setTeachingClassId(classId);
        return dto;
    }

    private TeachingClass teachingClass(Long courseId, String status) {
        TeachingClass teachingClass = new TeachingClass();
        teachingClass.setId(5L);
        teachingClass.setCourseId(courseId);
        teachingClass.setStatus(status);
        return teachingClass;
    }
}
