package com.aicourse.extension.api;

import com.aicourse.extension.application.AiBacklogService;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "AI 能力遗留收口")
public class AiBacklogController {
    private final AiBacklogService service;

    public AiBacklogController(AiBacklogService service) { this.service = service; }

    @PostMapping("/ai/qa/graph-constrained")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> graphQa(@RequestBody Map<String, Object> body, Authentication auth) {
        Long courseId = body.get("courseId") == null ? null : ((Number) body.get("courseId")).longValue();
        return ApiResponse.success(service.graphConstrainedQa(courseId, body, auth));
    }

    @PostMapping("/questions/ai-constrained/course/{courseId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> constrained(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("约束出题已完成", service.constrainedGenerate(courseId, body, auth));
    }

    @PostMapping("/submissions/{id}/grading-suggestions")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> suggestions(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success("批改建议已生成", service.buildGradingSuggestions(id, auth));
    }

    @GetMapping("/submissions/{id}/grading-suggestions")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<Map<String, Object>>> listSuggestions(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success(service.listGradingSuggestions(id, auth));
    }

    @PostMapping("/submissions/{id}/grading-suggestions/adopt")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> adopt(@PathVariable Long id, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("已批量采纳", service.batchAdoptSuggestions(id, body, auth));
    }

    @PostMapping("/questions/{id}/variants")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> variant(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success("变式题已生成", service.generateVariant(id, auth));
    }

    @PostMapping("/questions/variants/{variantId}/attempt")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> attempt(@PathVariable Long variantId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success(service.submitVariantAttempt(variantId, body, auth));
    }
}