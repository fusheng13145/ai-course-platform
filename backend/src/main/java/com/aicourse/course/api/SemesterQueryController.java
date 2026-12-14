package com.aicourse.course.api;

import com.aicourse.course.api.vo.SemesterVO;
import com.aicourse.course.domain.SemesterService;
import com.aicourse.course.model.Semester;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;

/** 学期查询端点（沿用历史 {@code /common} 路径，避免破坏既有前端契约）。 */
@RestController
@RequestMapping("/common")
@Tag(name = "学期")
public class SemesterQueryController {

    private final SemesterService semesterService;

    public SemesterQueryController(SemesterService semesterService) {
        this.semesterService = semesterService;
    }

    /** 当前 ACTIVE 学期；无在册学期时 data 为 null。 */
    @GetMapping("/semester/active")
    @Operation(summary = "当前学期", description = "返回 ACTIVE 学期（含 10A 展示别名）；无则 null")
    public ApiResponse<SemesterVO> activeSemester() {
        return ApiResponse.success(semesterService.listByStatus("ACTIVE").stream()
                .findFirst()
                .map(SemesterVO::from)
                .orElse(null));
    }

    /** 学期列表（教师发起开课任务时选择；管理员也可见）。 */
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @GetMapping("/semesters")
    @Operation(summary = "学期列表", description = "返回全部学期，按开始日期倒序")
    public ApiResponse<List<SemesterVO>> semesters() {
        return ApiResponse.success(semesterService.list().stream()
                .sorted(Comparator.comparing(Semester::getStartDate,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(SemesterVO::from)
                .toList());
    }
}
