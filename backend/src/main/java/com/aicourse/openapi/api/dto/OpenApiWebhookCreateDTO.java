package com.aicourse.openapi.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class OpenApiWebhookCreateDTO {
    @NotBlank(message = "订阅名称不能为空")
    @Size(max = 128, message = "订阅名称不能超过 128 字")
    private String name;
    @NotBlank(message = "回调地址不能为空")
    @Size(max = 1024, message = "回调地址过长")
    private String url;
    @Size(max = 500, message = "事件类型列表过长")
    private String eventTypes;
}
