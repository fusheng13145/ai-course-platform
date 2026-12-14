package com.aicourse.shared.security;

import com.aicourse.shared.web.ApiCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.stream.Collectors;

/**
 * 过滤器链的认证入口：把「未登录」与「已登录但越权」拆成两种语义。
 *
 * <p>Spring Security 的 {@code ExceptionTranslationFilter} 在 URL 级规则拒绝请求时，
 * 无论主体是否已认证都会走 EntryPoint。若一律回 401，前端就无法区分「请重新登录」
 * 与「你没有这个权限」，403 页面也永远不可达。本类按上下文中的主体状态分流：
 * 已认证（非匿名）回 403，匿名或凭证失效回 401，响应体统一经
 * {@link SecurityResponseWriter} 输出。</p>
 */
@Component
public class JwtAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationEntryPoint.class);

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (isAuthenticated(authentication)) {
            log.warn("[JwtAuth] 已认证但权限不足，按 403 返回：uri={}, user={}, roles={}, msg={}",
                    request.getRequestURI(), authentication.getName(),
                    rolesOf(authentication), authException.getMessage());
            SecurityResponseWriter.write(response, HttpServletResponse.SC_FORBIDDEN,
                    ApiCode.FORBIDDEN, "权限不足，禁止访问");
            return;
        }

        log.warn("[JwtAuth] 未认证/令牌无效，返回 401：uri={}, msg={}",
                request.getRequestURI(), authException.getMessage());
        SecurityResponseWriter.write(response, HttpServletResponse.SC_UNAUTHORIZED,
                ApiCode.UNAUTHORIZED, "未授权，请先登录");
    }

    /** 上下文主体是否为「已认证且非匿名」。 */
    private boolean isAuthenticated(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private String rolesOf(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(Object::toString)
                .collect(Collectors.joining(","));
    }
}
