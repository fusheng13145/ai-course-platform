package com.aicourse.shared.security;

import com.aicourse.shared.web.ApiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * 安全过滤链的统一 JSON 响应出口。
 *
 * <p>认证失败与授权失败发生在 MVC 之外，不能复用 {@code @RestControllerAdvice}，
 * 因此由本类集中写出业务信封。序列化器只在这里构建一次：注册 JavaTime 模块、
 * 关闭时间戳输出，保证 {@code timestamp} 字段在所有安全响应中格式一致。</p>
 *
 * <p>写成静态工具而非 Spring Bean，是为了让两个 Handler 都能在过滤器链最前端
 * 无依赖地调用，不必把 Bean 装配顺序引入安全配置。</p>
 */
public final class SecurityResponseWriter {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private SecurityResponseWriter() {
    }

    /**
     * 写出标准业务信封。
     *
     * @param response   HTTP 响应
     * @param httpStatus HTTP 状态码
     * @param bizCode    业务码（{@link com.aicourse.shared.web.ApiCode}）
     * @param message    提示文案
     */
    public static void write(HttpServletResponse response, int httpStatus, int bizCode, String message)
            throws IOException {
        response.setContentType("application/json;charset=UTF-8");
        response.setStatus(httpStatus);
        ApiResponse<Object> envelope = ApiResponse.error(bizCode, message);
        MAPPER.writeValue(response.getOutputStream(), envelope);
    }
}
