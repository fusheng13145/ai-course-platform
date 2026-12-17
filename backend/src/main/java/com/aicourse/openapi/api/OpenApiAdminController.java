package com.aicourse.openapi.api;

import com.aicourse.openapi.api.dto.OpenApiKeyCreateDTO;
import com.aicourse.openapi.api.dto.OpenApiWebhookCreateDTO;
import com.aicourse.openapi.application.OpenApiAdminApplicationService;
import com.aicourse.openapi.model.OpenApiKeyCreatedVO;
import com.aicourse.openapi.model.OpenApiKeyVO;
import com.aicourse.openapi.model.OpenApiWebhookCreatedVO;
import com.aicourse.openapi.model.OpenApiWebhookVO;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 开放 API 管理端（D-06）：管理员签发/撤销 API Key 与维护 Webhook 订阅。 */
@RestController
@RequestMapping("/admin/open-api")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "开放 API 管理", description = "API Key 签发与撤销、Webhook 订阅与测试投递")
public class OpenApiAdminController {

    private final OpenApiAdminApplicationService adminService;

    public OpenApiAdminController(OpenApiAdminApplicationService adminService) {
        this.adminService = adminService;
    }

    @PostMapping("/keys")
    @Operation(summary = "签发 API Key（明文仅返回一次）")
    public ApiResponse<OpenApiKeyCreatedVO> createKey(@Valid @RequestBody OpenApiKeyCreateDTO dto,
                                                      Authentication auth) {
        return ApiResponse.success("签发成功",
                adminService.createKey(dto.getName(), dto.getExpiresInDays(), (Long) auth.getPrincipal()));
    }

    @GetMapping("/keys")
    @Operation(summary = "列出 API Key（不含明文）")
    public ApiResponse<List<OpenApiKeyVO>> listKeys() {
        return ApiResponse.success(adminService.listKeys());
    }

    @DeleteMapping("/keys/{id}")
    @Operation(summary = "撤销 API Key")
    public ApiResponse<Void> revokeKey(@PathVariable Long id) {
        adminService.revokeKey(id);
        return ApiResponse.success("已撤销", null);
    }

    @PostMapping("/webhooks")
    @Operation(summary = "创建 Webhook 订阅（签名密钥仅返回一次）")
    public ApiResponse<OpenApiWebhookCreatedVO> createWebhook(@Valid @RequestBody OpenApiWebhookCreateDTO dto,
                                                              Authentication auth) {
        return ApiResponse.success("创建成功", adminService.createWebhook(
                dto.getName(), dto.getUrl(), dto.getEventTypes(), (Long) auth.getPrincipal()));
    }

    @GetMapping("/webhooks")
    @Operation(summary = "列出 Webhook 订阅")
    public ApiResponse<List<OpenApiWebhookVO>> listWebhooks() {
        return ApiResponse.success(adminService.listWebhooks());
    }

    @DeleteMapping("/webhooks/{id}")
    @Operation(summary = "停用 Webhook 订阅")
    public ApiResponse<Void> deactivateWebhook(@PathVariable Long id) {
        adminService.deactivateWebhook(id);
        return ApiResponse.success("已停用", null);
    }

    @PostMapping("/webhooks/{id}/test")
    @Operation(summary = "入队一条 test.ping 测试投递")
    public ApiResponse<Void> testWebhook(@PathVariable Long id) {
        adminService.testWebhook(id);
        return ApiResponse.success("已入队", null);
    }
}
