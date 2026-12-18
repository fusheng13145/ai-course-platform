package com.aicourse.learning.api;

import com.aicourse.learning.api.dto.RecommendationEventDTO;
import com.aicourse.learning.application.NextBestActionService;
import com.aicourse.learning.model.NextBestActionVO;
import com.aicourse.shared.security.RoleUtil;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.web.exception.BusinessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 学习数据飞轮与自适应推荐接口（X-04）。 */
@RestController
@RequestMapping("/learning/next-best-actions")
@PreAuthorize("isAuthenticated()")
@Tag(name = "自适应推荐")
public class NextBestActionController {

    private final NextBestActionService service;

    public NextBestActionController(NextBestActionService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "下一步最佳动作", description = "先修薄弱 > 逾期任务 > 同点巩固，每条带知识点、证据与完成判定")
    public ApiResponse<List<NextBestActionVO>> recommend(
            @RequestParam Long courseId,
            @RequestParam(required = false) Long studentId,
            Authentication auth) {
        Long target = resolveTarget(studentId, auth);
        return ApiResponse.success(service.recommend(target, courseId, auth));
    }

    @PostMapping("/events")
    @Operation(summary = "上报推荐动作事件", description = "VIEW/CLICK/COMPLETE 按学生+动作键+事件类型幂等记录")
    public ApiResponse<NextBestActionVO.Summary> recordEvent(
            @RequestBody RecommendationEventDTO dto, Authentication auth) {
        Long current = currentUserId(auth);
        return ApiResponse.success(service.recordEvent(current, dto, auth));
    }

    @GetMapping("/summary")
    @Operation(summary = "推荐使用汇总", description = "返回点击/完成率与前后测掌握度描述；未采集时明确标记")
    public ApiResponse<NextBestActionVO.Summary> summary(
            @RequestParam Long courseId,
            @RequestParam(required = false) Long studentId,
            Authentication auth) {
        Long target = resolveTarget(studentId, auth);
        return ApiResponse.success(service.summary(target, courseId, auth));
    }

    @GetMapping("/class")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "班级共性薄弱知识点", description = "按已阅卷/练习/错题诊断聚合薄弱知识点、共性错因与干预建议")
    public ApiResponse<NextBestActionVO.ClassSummary> classWeakPoints(
            @RequestParam Long courseId, Authentication auth) {
        return ApiResponse.success(service.classWeakPoints(courseId, auth));
    }

    private Long resolveTarget(Long studentId, Authentication auth) {
        Long current = currentUserId(auth);
        Long target = studentId != null ? studentId : current;
        if (!target.equals(current) && !RoleUtil.isTeacherOrAdmin(auth)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权查看其他学生的推荐结果");
        }
        return target;
    }

    private static Long currentUserId(Authentication auth) {
        Long id = auth != null ? (Long) auth.getPrincipal() : null;
        if (id == null) {
            throw new BusinessException(ApiCode.UNAUTHORIZED, "未登录");
        }
        return id;
    }
}