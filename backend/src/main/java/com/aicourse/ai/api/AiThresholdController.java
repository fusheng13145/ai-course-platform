package com.aicourse.ai.api;

import com.aicourse.ai.api.dto.AiSceneThresholdDTO;
import com.aicourse.ai.application.AiThresholdApplicationService;
import com.aicourse.ai.model.AiSceneThreshold;
import com.aicourse.ai.model.AiThresholdEvaluationVO;
import com.aicourse.shared.security.AdminScopeGuard;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** X-06-5 AI 场景质量/成本阈值看板与维护（仅校级管理员可写）。 */
@RestController
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "AI 场景阈值", description = "关键场景成功率/平均耗时/回落率/日均成本阈值评估与维护")
public class AiThresholdController {

    private final AiThresholdApplicationService thresholdService;
    private final AdminScopeGuard adminScopeGuard;

    public AiThresholdController(AiThresholdApplicationService thresholdService, AdminScopeGuard adminScopeGuard) {
        this.thresholdService = thresholdService;
        this.adminScopeGuard = adminScopeGuard;
    }

    @GetMapping("/admin/statistics/ai-thresholds")
    @Operation(summary = "AI 场景阈值评估", description = "按时间窗对 ai_call_logs 真实读数评估成功率/延迟/回落率/成本阈值")
    public ApiResponse<List<AiThresholdEvaluationVO>> evaluate(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.success(thresholdService.evaluate(days));
    }

    @PostMapping("/admin/ai-scene-thresholds")
    @Operation(summary = "维护场景阈值", description = "按 scene upsert；仅校级管理员可写")
    public ApiResponse<AiSceneThreshold> upsert(@Valid @RequestBody AiSceneThresholdDTO body,
                                                Authentication auth) {
        adminScopeGuard.assertSchoolOnly();
        Long adminId = auth != null && auth.getPrincipal() instanceof Long id ? id : null;
        return ApiResponse.success("已保存场景阈值", thresholdService.upsert(body, adminId));
    }
}