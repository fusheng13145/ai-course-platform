package com.aicourse.assessment.api;

import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.course.model.Course;
import com.aicourse.assessment.model.GradePolicy;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.GradeService;
import com.aicourse.assessment.domain.GradeAggregationService;
import com.aicourse.assessment.model.GradeSyncResultVO;
import com.aicourse.assessment.model.FinalGradeVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 成绩汇总端点测试（P0-7）。
 *
 * <p>覆盖教师重算（整班 / 单学生）与学生查看自己总评构成三个新端点，
 * 重点验证对象级授权：学生只能看自己、未选课拿不到数据。</p>
 */
@WebMvcTest(GradeController.class)
class GradeSyncControllerTest extends ControllerTestBase {

    @MockitoBean
    private GradeService gradeService;

    @MockitoBean
    private CourseService courseService;

    @MockitoBean
    private com.aicourse.shared.security.AdminScopeGuard adminScopeGuard;

    @MockitoBean
    private GradeAggregationService gradeAggregationService;

    @MockitoBean
    private com.aicourse.enrollment.domain.CourseEnrollmentService courseEnrollmentService;

    /** V53：GradeController 新增的手工改分留痕服务；本用例只验证同步接口，不触碰改分分支。 */
    @MockitoBean
    private com.aicourse.assessment.domain.GradeAdjustmentService gradeAdjustmentService;

    private Course ownedCourse(Long id, Long teacherId) {
        Course course = new Course();
        course.setId(id);
        course.setTeacherId(teacherId);
        return course;
    }

    @Test
    @DisplayName("POST /grade/sync/course/{id} - 教师重算全班成绩回执汇总统计")
    void syncCourseForTeacher() throws Exception {
        when(courseService.getById(4178L)).thenReturn(ownedCourse(4178L, 1L));
        when(gradeAggregationService.syncCourse(4178L)).thenReturn(Map.of(
                "courseId", 4178L, "students", 5, "syncedDimensions", 10, "clearedDimensions", 0));

        mockMvc.perform(post("/grade/sync/course/4178").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.students").value(5))
                .andExpect(jsonPath("$.data.syncedDimensions").value(10));

        verify(gradeAggregationService).syncCourse(4178L);
    }

    @Test
    @DisplayName("POST /grade/sync/course/{id}/student/{sid} - 教师重算单个学生")
    void syncStudentForTeacher() throws Exception {
        when(courseService.getById(4178L)).thenReturn(ownedCourse(4178L, 1L));
        when(gradeAggregationService.syncStudentCourse(45L, 4178L))
                .thenReturn(new GradeSyncResultVO(2, 0, List.of("usual"), List.of()));

        mockMvc.perform(post("/grade/sync/course/4178/student/45").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.syncedDimensions").value(2))
                .andExpect(jsonPath("$.data.manualDimensions[0]").value("usual"));
    }

    @Test
    @DisplayName("POST /grade/sync/course/{id} - 非课程教师被拒（对象级授权）")
    void syncCourseRejectsOtherTeacher() throws Exception {
        when(courseService.getById(4178L)).thenReturn(ownedCourse(4178L, 2L));

        mockMvc.perform(post("/grade/sync/course/4178").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /grade/final/me/{courseId} - 学生查看自己的总评构成")
    void studentReadsOwnFinalGrade() throws Exception {
        when(courseEnrollmentService.hasApprovedEnrollment(45L, 4178L)).thenReturn(true);
        GradePolicy policy = new GradePolicy();
        policy.setId(580031L);
        policy.setCourseId(4178L);
        when(gradeService.getPolicy(4178L)).thenReturn(policy);
        when(gradeService.computeFinal(eq(580031L), eq(45L)))
                .thenReturn(new FinalGradeVO(580031L, 45L, List.of(), new BigDecimal("88.50"), List.of()));

        mockMvc.perform(get("/grade/final/me/4178").with(withUser(45L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.studentId").value(45))
                .andExpect(jsonPath("$.data.finalScore").value(88.50));
    }

    @Test
    @DisplayName("GET /grade/final/me/{courseId} - 未加入课程的学生拿不到总评")
    void studentWithoutEnrollmentIsRejected() throws Exception {
        when(courseEnrollmentService.hasApprovedEnrollment(45L, 4178L)).thenReturn(false);

        mockMvc.perform(get("/grade/final/me/4178").with(withUser(45L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /grade/final/me/{courseId} - 课程无成绩方案时明确报错")
    void studentGetsNotFoundWithoutPolicy() throws Exception {
        when(courseEnrollmentService.hasApprovedEnrollment(45L, 4178L)).thenReturn(true);
        when(gradeService.getPolicy(4178L)).thenReturn(null);

        mockMvc.perform(get("/grade/final/me/4178").with(withUser(45L, "STUDENT")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /grade/sync/course/{id} - 学生无权触发重算")
    void studentCannotTriggerSync() throws Exception {
        mockMvc.perform(post("/grade/sync/course/4178").with(withUser(45L, "STUDENT")))
                .andExpect(status().isForbidden());
        verify(gradeAggregationService, org.mockito.Mockito.never()).syncCourse(anyLong());
    }
}
