package com.aicourse.openapi.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class OpenApiKeyCreateDTO {
    @NotBlank(message = "密钥名称不能为空")
    @Size(max = 128, message = "密钥名称不能超过 128 字")
    private String name;
    @Min(value = 1, message = "有效期至少 1 天")
    @Max(value = 3650, message = "有效期最多 3650 天")
    private Integer expiresInDays;
}
