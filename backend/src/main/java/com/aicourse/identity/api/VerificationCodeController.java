package com.aicourse.identity.api;

import com.aicourse.identity.domain.AuthService;
import com.aicourse.shared.security.ClientInfoResolver;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 邮箱验证码发送端点（公开接口，沿用历史 {@code /common} 路径）。 */
@RestController
@RequestMapping("/common")
@Tag(name = "账号验证")
public class VerificationCodeController {

    private final AuthService authService;
    private final ClientInfoResolver clientInfoResolver;

    public VerificationCodeController(AuthService authService, ClientInfoResolver clientInfoResolver) {
        this.authService = authService;
        this.clientInfoResolver = clientInfoResolver;
    }

    /** 发送验证码。 */
    @PostMapping("/verify-code")
    @Operation(summary = "发送验证码", description = "按邮箱与用途发送验证码，受邮箱维度限流")
    public ApiResponse<Void> sendVerifyCode(@Valid @RequestBody Map<String, String> body,
                                            HttpServletRequest request) {
        String email = body.get("email");
        String type = body.getOrDefault("type", "FORGOT_PASSWORD");
        if (email == null || email.isEmpty()) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "邮箱不能为空");
        }
        return authService.sendVerificationCode(email, type, clientInfoResolver.resolve(request));
    }
}
