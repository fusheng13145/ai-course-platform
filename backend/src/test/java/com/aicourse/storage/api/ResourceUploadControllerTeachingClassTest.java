package com.aicourse.storage.api;

import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.ResourceAccessSupport;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.storage.domain.FileStorageService;
import com.aicourse.storage.domain.FileUploadSessionService;
import com.aicourse.storage.domain.FileVirusScanService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.storage.domain.ResourceVersionService;
import com.aicourse.enrollment.domain.TeachingClassService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ResourceUploadControllerTeachingClassTest {

    @Mock
    private ResourceService resourceService;
    @Mock
    private CourseService courseService;
    @Mock
    private CourseChapterService courseChapterService;
    @Mock
    private ResourceVersionService resourceVersionService;
    @Mock
    private FileStorageService fileStorageService;
    @Mock
    private FileUploadSessionService fileUploadSessionService;
    @Mock
    private FileVirusScanService fileVirusScanService;
    @Mock
    private ResourceAccessSupport resourceAccessSupport;
    @Mock
    private TeachingClassService teachingClassService;

    private ResourceUploadController controller;

    @BeforeEach
    void setUp() {
        controller = new ResourceUploadController(resourceService, courseService, courseChapterService,
                resourceVersionService, fileStorageService, fileUploadSessionService,
                fileVirusScanService, resourceAccessSupport, teachingClassService);
    }

    @Test
    @DisplayName("requireTeachingClassInCourse：null 跳过校验；未找到/跨课程/未启用拒绝；ACTIVE 放行")
    void requireTeachingClassInCourse_branches() {
        assertDoesNotThrow(() -> invoke(1L, null));

        when(teachingClassService.getById(5L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> invoke(1L, 5L));

        when(teachingClassService.getById(5L)).thenReturn(teachingClass(2L, "ACTIVE"));
        assertThrows(BusinessException.class, () -> invoke(1L, 5L));

        when(teachingClassService.getById(5L)).thenReturn(teachingClass(1L, "CLOSED"));
        assertThrows(BusinessException.class, () -> invoke(1L, 5L));

        when(teachingClassService.getById(5L)).thenReturn(teachingClass(1L, "ACTIVE"));
        assertDoesNotThrow(() -> invoke(1L, 5L));
    }

    private void invoke(Long courseId, Long classId) {
        ReflectionTestUtils.invokeMethod(controller, "requireTeachingClassInCourse", courseId, classId);
    }

    private TeachingClass teachingClass(Long courseId, String status) {
        TeachingClass teachingClass = new TeachingClass();
        teachingClass.setId(5L);
        teachingClass.setCourseId(courseId);
        teachingClass.setStatus(status);
        return teachingClass;
    }
}
