package com.aicourse.shared.security;

import com.aicourse.shared.web.ApiCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 方法级或 URL 级授权拒绝的响应出口：统一返回 403 + 业务信封。
 *
 * <p>与 {@link JwtAuthenticationEntryPoint} 分工：EntryPoint 处理「身份不明」，
 * 本类处理「身份已明但无权」。此前只配置了 EntryPoint，已认证用户的越权请求
 * 会落到默认实现，返回没有响应体的 403，前端拿不到 code/message。现在两者
 * 共用 {@link SecurityResponseWriter}，状态码与文案保持一致。</p>
 */
@Component
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private static final Logger log = LoggerFactory.getLogger(RestAccessDeniedHandler.class);

    @Override
    public void handle(HttpServletRequest request,
                       HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        log.warn("[AccessDenied] 已认证但权限不足：uri={}, msg={}",
                request.getRequestURI(), accessDeniedException.getMessage());
        SecurityResponseWriter.write(response, HttpServletResponse.SC_FORBIDDEN,
                ApiCode.FORBIDDEN, "权限不足，禁止访问");
    }
}
