package com.aicourse.learning.api;

import com.aicourse.learning.application.DiagnosisApplicationService;
import com.aicourse.learning.model.DiagnosisResultVO;
import com.aicourse.shared.security.RoleUtil;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.web.exception.BusinessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 图谱驱动可解释诊断接口（X-02，只读派生）。
 */
@RestController
@RequestMapping("/learning/diagnosis")
@PreAuthorize("isAuthenticated()")
@Tag(name = "学情诊断")
public class DiagnosisController {

    private final DiagnosisApplicationService diagnosisApplicationService;

    public DiagnosisController(DiagnosisApplicationService diagnosisApplicationService) {
        this.diagnosisApplicationService = diagnosisApplicationService;
    }

    /**
     * 读取当前学生（或教师/管理员按 studentId 指定）在课程内的诊断结果。
     * 学生只能看自己；教师/管理员仍需课程可读与目标学生有效选课校验。
     */
    @GetMapping
    @Operation(summary = "获取课程学情诊断", description = "只读返回知识点掌握、证据链、先修路径与建议动作")
    public ApiResponse<DiagnosisResultVO> diagnose(
            @RequestParam Long courseId,
            @RequestParam(required = false) Long studentId,
            Authentication auth) {
        Long currentUserId = auth != null ? (Long) auth.getPrincipal() : null;
        Long targetStudentId = studentId != null ? studentId : currentUserId;
        if (targetStudentId == null) {
            throw new BusinessException(ApiCode.UNAUTHORIZED, "未登录");
        }
        if (!targetStudentId.equals(currentUserId) && !RoleUtil.isTeacherOrAdmin(auth)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权查看其他学生的诊断结果");
        }
        return ApiResponse.success(diagnosisApplicationService.diagnose(targetStudentId, courseId, auth));
    }
}