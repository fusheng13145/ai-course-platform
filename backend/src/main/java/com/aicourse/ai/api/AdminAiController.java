package com.aicourse.ai.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.tags.Tag;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.ai.model.command.AiAssistantRequest;
import com.aicourse.ai.domain.llm.RoutingLLMProvider;
import com.aicourse.ai.domain.AiAssistantService;
import com.aicourse.ai.model.AdminAiCurrentVO;
import com.aicourse.ai.model.AdminAiTestVO;
import com.aicourse.ai.model.AiAssistantVO;
import com.aicourse.ai.model.ProviderSwitchVO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import com.aicourse.shared.web.ApiCode;

/**
 * 管理端 AI 供应商运行时热切换控制器
 * 基础路径：/api/admin/ai
 * 管理员可在此切换底层大模型（deepseek / openai / qwen / ollama）并即时生效，无需重启。
 */
@Tag(name = "AI 供应商管理", description = "管理端大模型供应商热切换（deepseek/openai/qwen/ollama）")
@RestController
@RequestMapping("/admin/ai")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAiController {

    private static final Logger log = LoggerFactory.getLogger(AdminAiController.class);

    private final RoutingLLMProvider routingLLMProvider;
    private final AiAssistantService aiAssistantService;

    public AdminAiController(RoutingLLMProvider routingLLMProvider,
                             AiAssistantService aiAssistantService) {
        this.routingLLMProvider = routingLLMProvider;
        this.aiAssistantService = aiAssistantService;
    }

    /**
     * 查询当前供应商与配置状态
     * GET /api/admin/ai/current
     */
    @GetMapping("/current")
    public ApiResponse<AdminAiCurrentVO> current() {
        AdminAiCurrentVO vo = new AdminAiCurrentVO(
                currentKey(), routingLLMProvider.name(), routingLLMProvider.isConfigured());
        vo.setEffectiveProvider(routingLLMProvider.activeProviderName());
        vo.setPrimaryConfigured(routingLLMProvider.primaryConfigured());
        vo.setFallbackActive(routingLLMProvider.fallbackActive());
        return ApiResponse.success(vo);
    }

    /**
     * 切换底层大模型（运行时热切换，持久化至 system_configs.ai.provider）
     * POST /api/admin/ai/provider  body: { "provider": "deepseek" | "openai" | "qwen" | "ollama" }
     */
    @PostMapping("/provider")
    public ApiResponse<ProviderSwitchVO> switchProvider(@Valid @RequestBody Map<String, String> body) {
        String provider = body.get("provider");
        log.debug("切换AI供应商 provider={}", provider);
        if (provider == null || provider.isBlank()) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "provider 不能为空");
        }
        routingLLMProvider.switchTo(provider);
        return ApiResponse.success("切换成功，已即时生效",
                new ProviderSwitchVO(currentKey(), routingLLMProvider.name()));
    }

    /**
     * 连通性测试：用当前供应商做一次最小补全
     * GET /api/admin/ai/test
     */
    @GetMapping("/test")
    public ApiResponse<AdminAiTestVO> test() {
        boolean ok = routingLLMProvider.testConnection();
        String message = ok ? "连接正常"
                : (routingLLMProvider.isConfigured()
                        ? "调用失败，请检查供应商配置与服务可达性（Ollama 需先启动 `ollama serve`）"
                        : "未配置 API Key 或服务端点");
        return ApiResponse.success(new AdminAiTestVO(
                ok, currentKey(), routingLLMProvider.isConfigured(), message));
    }

    /**
     * 读取全站唯一默认助手（所有课程与通用问答共用）。
     * GET /api/admin/ai/assistant
     */
    @GetMapping("/assistant")
    public ApiResponse<AiAssistantVO> defaultAssistant(Authentication auth) {
        return ApiResponse.success(aiAssistantService.getDefaultVO(auth));
    }

    /**
     * 更新默认助手。头像由服务端强制固定为平台 Logo（avatarUrl=null），
     * 不允许各课程/各用户各自漂移。
     * PUT /api/admin/ai/assistant
     */
    @PutMapping("/assistant")
    public ApiResponse<AiAssistantVO> updateDefaultAssistant(
            @Valid @RequestBody AiAssistantRequest request, Authentication auth) {
        return ApiResponse.success(aiAssistantService.updateDefault(request, auth));
    }

    private String currentKey() {
        // 与 RoutingLLMProvider 解析逻辑保持一致
        String n = routingLLMProvider.name(); // 形如 router(deepseek)
        int s = n.indexOf('(');
        int e = n.lastIndexOf(')');
        return (s >= 0 && e > s) ? n.substring(s + 1, e) : n;
    }
}
