package com.aicourse.shared.security;

import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.model.Question;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.Task;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * {@link TeacherAccessGuard} 内容编辑面单测（V80 / SC-09）。
 *
 * <p>两档口径：{@code assert*Owner} 负责人专属；{@code assert*ContentManage} 负责人或协作者。
 * 管理员放行；不存在 404/业务异常；越权 403。</p>
 */
@ExtendWith(MockitoExtension.class)
class TeacherAccessGuardTest {

    @Mock
    private CourseService courseService;
    @Mock
    private TaskService taskService;
    @Mock
    private QuestionService questionService;
    @Mock
    private CourseChapterService chapterService;
    @Mock
    private CourseEnrollmentService enrollmentService;
    @Mock
    private CourseAccessControl courseAccessControl;

    @InjectMocks
    private TeacherAccessGuard guard;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Course.class);
    }

    private Authentication auth(long userId, String... roles) {
        return new UsernamePasswordAuthenticationToken(userId, null,
                Arrays.stream(roles).map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }

    private Course course(long id, long teacherId) {
        Course course = new Course();
        course.setId(id);
        course.setTeacherId(teacherId);
        return course;
    }

    // ---------- assertCourseContentManage ----------

    @Test
    @DisplayName("内容面：管理员直接放行，不查课程")
    void courseContentManage_adminPasses() {
        guard.assertCourseContentManage(1L, auth(1L, "ADMIN"));
        org.mockito.Mockito.verifyNoInteractions(courseService);
    }

    @Test
    @DisplayName("内容面：负责人放行；协作者放行；两者都不是 403")
    void courseContentManage_ownerAndCollaboratorPass() {
        when(courseService.getById(1L)).thenReturn(course(1L, 7L));
        guard.assertCourseContentManage(1L, auth(7L, "TEACHER"));

        when(courseAccessControl.isCollaborator(1L, 8L)).thenReturn(true);
        guard.assertCourseContentManage(1L, auth(8L, "TEACHER"));

        when(courseService.getById(2L)).thenReturn(course(2L, 7L));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> guard.assertCourseContentManage(2L, auth(8L, "TEACHER")));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
    }

    @Test
    @DisplayName("内容面：课程不存在 404")
    void courseContentManage_missingCourseNotFound() {
        when(courseService.getById(9L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> guard.assertCourseContentManage(9L, auth(7L, "TEACHER")));
        assertEquals(ApiCode.NOT_FOUND, ex.getCode());
    }

    // ---------- assertTaskContentManage / assertQuestionContentManage ----------

    @Test
    @DisplayName("作业内容面：不存在 404；存在则校验课程内容编辑权")
    void taskContentManage_missingAndDelegates() {
        when(taskService.getById(1L)).thenReturn(null);
        BusinessException missing = assertThrows(BusinessException.class,
                () -> guard.assertTaskContentManage(1L, auth(7L, "TEACHER")));
        assertEquals(ApiCode.NOT_FOUND, missing.getCode());

        Task task = new Task();
        task.setId(2L);
        task.setCourseId(10L);
        when(taskService.getById(2L)).thenReturn(task);
        when(courseService.getById(10L)).thenReturn(course(10L, 7L));
        when(courseAccessControl.isCollaborator(10L, 8L)).thenReturn(true);

        guard.assertTaskContentManage(2L, auth(8L, "TEACHER"));
    }

    @Test
    @DisplayName("题目内容面：不存在抛业务异常；无课程归属的历史题放行；有课程归属查内容编辑权")
    void questionContentManage_branches() {
        when(questionService.getById(1L)).thenReturn(null);
        BusinessException missing = assertThrows(BusinessException.class,
                () -> guard.assertQuestionContentManage(1L, auth(7L, "TEACHER")));
        assertEquals("题目不存在", missing.getMessage());

        Question noCourse = new Question();
        noCourse.setId(2L);
        when(questionService.getById(2L)).thenReturn(noCourse);
        guard.assertQuestionContentManage(2L, auth(8L, "TEACHER"));

        Question withCourse = new Question();
        withCourse.setId(3L);
        withCourse.setCourseId(10L);
        when(questionService.getById(3L)).thenReturn(withCourse);
        when(courseService.getById(10L)).thenReturn(course(10L, 7L));
        BusinessException forbidden = assertThrows(BusinessException.class,
                () -> guard.assertQuestionContentManage(3L, auth(8L, "TEACHER")));
        assertEquals(ApiCode.FORBIDDEN, forbidden.getCode());
    }

    // ---------- contentEditableCourseIds ----------

    @Test
    @DisplayName("可编辑课程集合：负责人课程 ∪ 协作者课程，去重保序")
    void contentEditableCourseIds_unionsOwnAndCollaborated() {
        when(courseService.list(any(Wrapper.class))).thenReturn(List.of(course(1L, 7L), course(2L, 7L)));
        when(courseAccessControl.collaboratedCourseIds(7L)).thenReturn(List.of(2L, 3L));

        assertEquals(List.of(1L, 2L, 3L), guard.contentEditableCourseIds(7L));
    }
}