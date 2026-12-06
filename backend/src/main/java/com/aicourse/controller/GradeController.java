package com.aicourse.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.validation.Valid;

import com.aicourse.common.ApiCode;
import com.aicourse.security.AccessSupport;
import com.aicourse.common.ApiResponse;
import com.aicourse.entity.Course;
import com.aicourse.entity.GradeItem;
import com.aicourse.vo.CurriculumVOs;
import com.aicourse.entity.GradePolicy;
import com.aicourse.exception.BusinessException;
import com.aicourse.security.AdminScopeGuard;
import com.aicourse.service.CourseService;
import com.aicourse.service.CourseEnrollmentService;
import com.aicourse.service.GradeAggregationService;
import com.aicourse.service.GradeService;
import com.aicourse.vo.FinalGradeVO;
import com.aicourse.vo.GradeSyncResultVO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.aicourse.dto.GradeItemSaveDTO;
import com.aicourse.dto.GradePolicySaveDTO;

/**
 * 过程性成绩（多维加权）接口
 * 基础路径：/api/grade
 */
@RestController
@RequestMapping("/grade")
@Tag(name = "成绩管理")
public class GradeController {

    private static final Logger log = LoggerFactory.getLogger(GradeController.class);

    private final GradeService gradeService;
    private final CourseService courseService;
    private final AdminScopeGuard adminScopeGuard;
    private final GradeAggregationService gradeAggregationService;
    private final CourseEnrollmentService courseEnrollmentService;

    public GradeController(GradeService gradeService, CourseService courseService,
                           AdminScopeGuard adminScopeGuard, GradeAggregationService gradeAggregationService,
                           CourseEnrollmentService courseEnrollmentService) {
        this.gradeService = gradeService;
        this.courseService = courseService;
        this.adminScopeGuard = adminScopeGuard;
        this.gradeAggregationService = gradeAggregationService;
        this.courseEnrollmentService = courseEnrollmentService;
    }

    /** 保存（新增或更新）课程的过程性成绩方案 */
    @PostMapping("/policy")
    @PreAuthorize("hasRole('TEACHER')")  // WP9 管理员只读矩阵：教学写面不含 ADMIN
    public ApiResponse<CurriculumVOs.GradePolicyVO> savePolicy(@Valid @RequestBody GradePolicySaveDTO dto, Authentication auth) {
        GradePolicy policy = dto.toEntity();
        assertCourseOwner(policy.getCourseId(), auth);
        return ApiResponse.success("方案已保存",
                CurriculumVOs.GradePolicyVO.from(gradeService.savePolicy(policy, (Long) auth.getPrincipal())));
    }

    /** 获取某课程的成绩方案 */
    @GetMapping("/policy/course/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<CurriculumVOs.GradePolicyVO> getPolicy(@PathVariable Long courseId, Authentication auth) {
        assertCourseOwner(courseId, auth);
        return ApiResponse.success(CurriculumVOs.GradePolicyVO.from(gradeService.getPolicy(courseId)));
    }

    /** 新增或更新某学生的单项成绩记录 */
    @PostMapping("/item")
    @PreAuthorize("hasRole('TEACHER')")  // WP9 管理员只读矩阵：教学写面不含 ADMIN
    public ApiResponse<CurriculumVOs.GradeItemVO> upsertItem(@Valid @RequestBody GradeItemSaveDTO dto, Authentication auth) {
        GradeItem item = dto.toEntity();
        GradePolicy policy = requirePolicy(item.getPolicyId());
        assertCourseOwner(policy.getCourseId(), auth);
        Long uid = (Long) auth.getPrincipal();
        return ApiResponse.success("成绩已保存",
                CurriculumVOs.GradeItemVO.from(gradeService.upsertItem(item.getPolicyId(), item.getStudentId(),
                        item.getComponentKey(), item.getScore(), item.getRawScore(), item.getSourceId(), uid,
                        item.getRemark())));
    }

    /** 按成绩方案计算单个学生的最终总评成绩 */
    @GetMapping("/final/{policyId}/student/{studentId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<FinalGradeVO> computeFinal(@PathVariable Long policyId,
                                                  @PathVariable Long studentId,
                                                  Authentication auth) {
        GradePolicy policy = requirePolicy(policyId);
        assertCourseOwner(policy.getCourseId(), auth);
        return ApiResponse.success(gradeService.computeFinal(policyId, studentId));
    }

    /** 生成某课程的全班成绩报表 */
    @GetMapping("/report/course/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<FinalGradeVO>> courseReport(@PathVariable Long courseId, Authentication auth) {
        assertCourseOwner(courseId, auth);
        return ApiResponse.success(gradeService.courseReport(courseId));
    }

    /**
     * 重新汇总某课程全班的过程性成绩（P0-7）。
     *
     * <p>考试判分与作业批改后会自动同步，这里供教师在<b>历史数据补录</b>或<b>口径调整</b>后手动重算，
     * 使总评不必依赖事件时序即可得到与当前数据一致的结果。</p>
     */
    @PostMapping("/sync/course/{courseId}")
    @PreAuthorize("hasRole('TEACHER')")  // WP9 管理员只读矩阵：教学写面不含 ADMIN
    public ApiResponse<Map<String, Object>> syncCourse(@PathVariable Long courseId, Authentication auth) {
        assertCourseOwner(courseId, auth);
        return ApiResponse.success("成绩已重新汇总", gradeAggregationService.syncCourse(courseId));
    }

    /** 重新汇总某个学生在某课程的过程性成绩（P0-7）。 */
    @PostMapping("/sync/course/{courseId}/student/{studentId}")
    @PreAuthorize("hasRole('TEACHER')")  // WP9 管理员只读矩阵：教学写面不含 ADMIN
    public ApiResponse<GradeSyncResultVO> syncStudent(@PathVariable Long courseId,
                                                       @PathVariable Long studentId,
                                                       Authentication auth) {
        assertCourseOwner(courseId, auth);
        return ApiResponse.success("成绩已重新汇总",
                gradeAggregationService.syncStudentCourse(studentId, courseId));
    }

    /**
     * 学生查看自己在某课程的总评构成（P0-7）。
     *
     * <p>超星学习通的核心体验之一是「学生随时看得到自己每一项的分数构成」。
     * 本端点只读当前登录者本人的数据，课程范围以选课记录为准。</p>
     */
    @GetMapping("/final/me/{courseId}")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<FinalGradeVO> myFinal(@PathVariable Long courseId, Authentication auth) {
        Long studentId = (Long) auth.getPrincipal();
        if (!courseEnrollmentService.hasApprovedEnrollment(studentId, courseId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "你尚未加入该课程，无法查看总评");
        }
        GradePolicy policy = gradeService.getPolicy(courseId);
        if (policy == null || policy.getId() == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "该课程尚未配置成绩方案");
        }
        return ApiResponse.success(gradeService.computeFinal(policy.getId(), studentId));
    }

    // ===================== 对象级授权 =====================

    private GradePolicy requirePolicy(Long policyId) {
        GradePolicy policy = gradeService.getPolicyById(policyId);
        if (policy == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "成绩方案不存在");
        }
        return policy;
    }

    private void assertCourseOwner(Long courseId, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        boolean isAdmin = AccessSupport.isAdmin(auth);
        if (isAdmin) {
            // 校级管理员保持全平台治理读；院系管理员必须落在本院课程作用域内。
            if (adminScopeGuard.isCollegeAdmin()) {
                Course adminCourse = courseService.getById(courseId);
                if (adminCourse == null) {
                    throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
                }
                adminScopeGuard.assertCourseAccess(adminCourse);
            }
            return;
        }
        Course course = courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
        }
        if (!userId.equals(course.getTeacherId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程成绩");
        }
    }
}


