package com.aicourse.learning.api;

import com.aicourse.learning.api.LearningPathController;
import com.aicourse.learning.application.LearningPathApplicationService;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.learning.domain.LearningPathNodeService;
import com.aicourse.learning.domain.LearningPathService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 学习路径课程的课程可读性门禁：未选课/非本课程教师不得生成或读取他课路径。 */
@ExtendWith(MockitoExtension.class)
class LearningPathControllerAccessTest {

    @Mock
    private LearningPathService learningPathService;
    @Mock
    private LearningPathNodeService learningPathNodeService;
    @Mock
    private CourseEnrollmentService enrollmentService;
    @Mock
    private LearningPathApplicationService learningPathApplicationService;
    @Mock
    private CourseAccessControl courseAccessControl;
    @Mock
    private Authentication auth;

    private LearningPathController controller() {
        return new LearningPathController(learningPathService, learningPathNodeService,
                enrollmentService, learningPathApplicationService, courseAccessControl);
    }

    @Test
    @DisplayName("生成学习路径：课程不可读时拒绝，且不触达知识点/路径服务")
    void generate_denied_whenCourseNotReadable() {
        when(auth.getPrincipal()).thenReturn(1L);
        doThrow(new BusinessException(403, "无权访问该课程"))
                .when(courseAccessControl).assertCanReadCourse(eq(99L), any());

        assertThrows(BusinessException.class, () -> controller().generate(99L, auth));

        verify(learningPathService, never()).generateLearningPath(any(), any());
    }

    @Test
    @DisplayName("活跃路径：课程不可读时拒绝，且不查路径")
    void activePath_denied_whenCourseNotReadable() {
        doThrow(new BusinessException(403, "无权访问该课程"))
                .when(courseAccessControl).assertCanReadCourse(eq(99L), any());

        assertThrows(BusinessException.class, () -> controller().getActivePath(99L, auth));

        verify(learningPathService, never()).getActivePath(any(), any());
    }
}
