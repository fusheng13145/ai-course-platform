package com.aicourse.assessment.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.validation.Valid;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.course.model.Course;
import com.aicourse.assessment.model.GradeItem;
import com.aicourse.course.model.CurriculumVOs;
import com.aicourse.assessment.model.GradePolicy;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.AdminScopeGuard;
import com.aicourse.course.domain.CourseService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.assessment.domain.GradeAggregationService;
import com.aicourse.assessment.domain.GradeService;
import com.aicourse.assessment.model.FinalGradeVO;
import com.aicourse.assessment.model.GradeSyncResultVO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.aicourse.assessment.api.dto.GradeItemSaveDTO;
import com.aicourse.assessment.api.dto.GradePolicySaveDTO;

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
    private final com.aicourse.assessment.domain.GradeAdjustmentService gradeAdjustmentService;

    public GradeController(GradeService gradeService, CourseService courseService,
                           AdminScopeGuard adminScopeGuard, GradeAggregationService gradeAggregationService,
                           CourseEnrollmentService courseEnrollmentService,
                           com.aicourse.assessment.domain.GradeAdjustmentService gradeAdjustmentService) {
        this.gradeService = gradeService;
        this.courseService = courseService;
        this.adminScopeGuard = adminScopeGuard;
        this.gradeAggregationService = gradeAggregationService;
        this.courseEnrollmentService = courseEnrollmentService;
        this.gradeAdjustmentService = gradeAdjustmentService;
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
        // 改分留痕：先取旧值，再写入，最后记录（同分不记）
        GradeItem previous = gradeService.findItem(item.getPolicyId(), item.getStudentId(),
                item.getComponentKey());
        GradeItem saved = gradeService.upsertItem(item.getPolicyId(), item.getStudentId(),
                item.getComponentKey(), item.getScore(), item.getRawScore(), item.getSourceId(), uid,
                item.getRemark());
        gradeAdjustmentService.record(policy.getCourseId(), saved,
                previous == null ? null : previous.getScore(), item.getScore(), uid, item.getRemark());
        return ApiResponse.success("成绩已保存", CurriculumVOs.GradeItemVO.from(saved));
    }

    /**
     * 某课程最近的手动改分记录（教师/管理员）。
     * 自动汇总不写留痕，因此这里只出现人工录入与人工改分。
     */
    @GetMapping("/changes/course/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<com.aicourse.assessment.model.GradeAdjustmentVO>> courseAdjustments(
            @PathVariable Long courseId,
            @RequestParam(defaultValue = "50") int limit,
            Authentication auth) {
        assertCourseOwner(courseId, auth);
        return ApiResponse.success(gradeAdjustmentService.listByCourse(courseId, limit));
    }

    /**
     * 导出某课程成绩报表为 CSV（UTF-8 带 BOM，Excel 直接打开不乱码）。
     *
     * <p>列：学生ID、姓名、各成绩维度（按方案顺序）、总评、提示。未评分的维度输出空单元格，
     * 不用 0 分冒充；文件名按课程名生成。</p>
     */
    @GetMapping("/report/course/{courseId}/export")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public org.springframework.http.ResponseEntity<byte[]> exportCourseReport(@PathVariable Long courseId,
                                                                            Authentication auth) {
        assertCourseOwner(courseId, auth);
        List<FinalGradeVO> report = gradeService.courseReport(courseId);
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("学生ID,姓名");
        if (!report.isEmpty() && report.get(0).getComponents() != null) {
            for (com.aicourse.assessment.model.GradeComponentDetailVO component : report.get(0).getComponents()) {
                csv.append(',').append(csvCell(component.getName() != null
                        ? component.getName() : component.getKey()));
            }
        }
        csv.append(",总评,提示\n");
        for (FinalGradeVO row : report) {
            csv.append(row.getStudentId() == null ? "" : row.getStudentId());
            csv.append(',').append(csvCell(row.getStudentName()));
            if (row.getComponents() != null) {
                for (com.aicourse.assessment.model.GradeComponentDetailVO component : row.getComponents()) {
                    csv.append(',').append(component.getScore() == null ? ""
                            : component.getScore().stripTrailingZeros().toPlainString());
                }
            }
            csv.append(',').append(row.getFinalScore() == null ? ""
                    : row.getFinalScore().stripTrailingZeros().toPlainString());
            csv.append(',').append(csvCell(row.getWarnings() == null ? ""
                    : String.join("；", row.getWarnings())));
            csv.append('\n');
        }
        Course course = courseService.getById(courseId);
        String courseName = course != null && course.getName() != null
                ? course.getName() : ("course-" + courseId);
        String fileName = courseName + "-成绩报表.csv";
        String encoded = java.net.URLEncoder.encode(fileName, java.nio.charset.StandardCharsets.UTF_8)
                .replace("+", "%20");
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encoded)
                .contentType(org.springframework.http.MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private String csvCell(String value) {
        if (value == null) {
            return "";
        }
        String escaped = value.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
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


