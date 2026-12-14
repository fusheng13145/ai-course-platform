package com.aicourse.storage.api;

import com.aicourse.storage.model.Resource;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 资源写路径的课程语料同步入口（SC-03c 收口）。
 *
 * <p>覆盖两件事：章节绑定落库后必须同步一次索引；教师可手动触发整门课程重建，
 * 但只能操作自己有权限的课程。</p>
 */
@ExtendWith(MockitoExtension.class)
class ResourceMutationControllerCorpusSyncTest {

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

    @Test
    @DisplayName("章节绑定后同步语料；同步异常不阻断资源设置")
    void bindChapter_syncsCorpusAndSwallowsFailure() {
        Resource resource = new Resource();
        resource.setId(9L);
        resource.setCourseId(1L);
        when(resourceService.getById(9L)).thenReturn(resource);
        when(resourceAccessSupport.canAccessResource(resource, auth)).thenReturn(true);

        assertEquals(200, controller.bindChapter(9L, null, auth).getCode());
        verify(resourceLifecycleService).reconcile(1L);

        doThrow(new IllegalStateException("engine down"))
                .when(resourceLifecycleService).reconcile(1L);
        assertEquals(200, controller.bindChapter(9L, null, auth).getCode());
    }

    @Test
    @DisplayName("课程知识库重建：无权 403；有权透传 reconcile 结果")
    void rebuildCourseCorpus_coversForbiddenAndSuccess() {
        when(resourceAccessSupport.canAccessCourse(1L, auth)).thenReturn(false);
        assertEquals(403, controller.rebuildCourseCorpus(1L, auth).getCode());

        Map<String, Object> expected = Map.of("ragSync", "ENGINE", "stale", 0);
        when(resourceAccessSupport.canAccessCourse(1L, auth)).thenReturn(true);
        when(resourceLifecycleService.reconcile(1L)).thenReturn(expected);
        var response = controller.rebuildCourseCorpus(1L, auth);
        assertEquals(200, response.getCode());
        assertSame(expected, response.getData());
    }
}
