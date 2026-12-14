package com.aicourse.ai.api;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.ai.model.command.AiAssistantRequest;
import com.aicourse.ai.domain.AiAssistantService;
import com.aicourse.ai.model.AiAssistantVO;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 课程问答的助手选择与个人助手维护。
 * 默认助手由管理员维护，普通用户只能查看与选择；个人助手仅创建者可见。
 */
@Tag(name = "AI 助手配置", description = "默认助手选择与个人助手增删改查")
@RestController
@RequestMapping("/ai/assistants")
@PreAuthorize("isAuthenticated()")
public class AiAssistantController {

    private final AiAssistantService assistantService;

    public AiAssistantController(AiAssistantService assistantService) {
        this.assistantService = assistantService;
    }

    @GetMapping
    public ApiResponse<List<AiAssistantVO>> list(Authentication auth) {
        return ApiResponse.success(assistantService.list(auth));
    }

    @PostMapping
    public ApiResponse<AiAssistantVO> create(@Valid @RequestBody AiAssistantRequest request,
                                             Authentication auth) {
        return ApiResponse.success(assistantService.createPersonal(request, auth));
    }

    @PutMapping("/{id}")
    public ApiResponse<AiAssistantVO> update(@PathVariable Long id,
                                             @Valid @RequestBody AiAssistantRequest request,
                                             Authentication auth) {
        return ApiResponse.success(assistantService.update(id, request, auth));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Map<String, Object>> delete(@PathVariable Long id, Authentication auth) {
        assistantService.delete(id, auth);
        return ApiResponse.success(Map.of("id", id, "deleted", true));
    }
}
