package com.aicourse.ai.model.command;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * AI 助手创建/更新入参。默认助手只能由管理员更新，个人助手只能由创建者更新。
 */
@Data
public class AiAssistantRequest {

    @NotBlank(message = "助手名称不能为空")
    @Size(max = 60, message = "助手名称最长 60 字符")
    private String name;

    @Size(max = 255, message = "头像地址最长 255 字符")
    private String avatarUrl;

    @Size(max = 1000, message = "人设最长 1000 字符")
    private String persona;

    @Size(max = 4000, message = "系统提示词最长 4000 字符")
    private String systemPrompt;

    @Pattern(regexp = "inherit|deepseek|openai|qwen|ollama",
            message = "API 供应商只支持 inherit/deepseek/openai/qwen/ollama")
    private String apiProvider = "inherit";

    @Size(max = 255, message = "API Base URL 最长 255 字符")
    private String apiBaseUrl;

    @Size(max = 80, message = "模型名最长 80 字符")
    private String apiModel;

    /** 传空表示保留原 Key；clearApiKey=true 才清除。 */
    @Size(max = 512, message = "API Key 过长")
    private String apiKey;

    private Boolean clearApiKey;

    @DecimalMin(value = "0.00", message = "temperature 不能小于 0")
    @DecimalMax(value = "2.00", message = "temperature 不能大于 2")
    private BigDecimal temperature;

    @Min(value = 128, message = "maxTokens 不能小于 128")
    @Max(value = 8192, message = "maxTokens 不能大于 8192")
    private Integer maxTokens;

    @Min(value = 0, message = "historyLimit 不能小于 0")
    @Max(value = 40, message = "historyLimit 不能大于 40")
    private Integer historyLimit;
}
