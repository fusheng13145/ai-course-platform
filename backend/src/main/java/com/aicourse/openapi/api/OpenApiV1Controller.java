package com.aicourse.openapi.api;

import com.aicourse.openapi.application.OpenApiV1ApplicationService;
import com.aicourse.openapi.model.OpenApiCourseVO;
import com.aicourse.openapi.model.OpenApiKey;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 开放 API v1（D-06）：使用 X-API-Key 鉴权，只读查询，不开放写业务。 */
@RestController
@RequestMapping("/open-api/v1")
@Tag(name = "开放 API", description = "第三方只读开放接口（X-API-Key 鉴权）")
public class OpenApiV1Controller {

    private final OpenApiV1ApplicationService v1Service;

    public OpenApiV1Controller(OpenApiV1ApplicationService v1Service) {
        this.v1Service = v1Service;
    }

    @GetMapping("/health")
    @Operation(summary = "开放 API 健康检查（校验 API Key）")
    public ApiResponse<Map<String, Object>> health(
            @RequestHeader(value = "X-API-Key", required = false) String apiKey) {
        OpenApiKey key = v1Service.requireKey(apiKey);
        return ApiResponse.success(v1Service.health(key));
    }

    @GetMapping("/courses")
    @Operation(summary = "只读课程目录（按 API Key 租户过滤）")
    public ApiResponse<List<OpenApiCourseVO>> courses(
            @RequestHeader(value = "X-API-Key", required = false) String apiKey) {
        OpenApiKey key = v1Service.requireKey(apiKey);
        return ApiResponse.success(v1Service.listCourses(key));
    }
}
