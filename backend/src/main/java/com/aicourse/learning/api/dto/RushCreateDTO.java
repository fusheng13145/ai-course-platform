package com.aicourse.learning.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 发起抢答入参：创建者与状态由服务端写入。
 */
@Schema(name = "RushCreateDTO", description = "发起抢答入参")
@Data
public class RushCreateDTO {

    @Schema(description = "课程ID", example = "12")
    @NotNull(message = "课程ID不能为空")
    private Long courseId;

    @Schema(description = "抢答题目", example = "TCP 三次握手第二次握手的标志位是什么？")
    @NotBlank(message = "抢答题目不能为空")
    @Size(max = 500, message = "抢答题目不能超过 500 字")
    private String question;
}
