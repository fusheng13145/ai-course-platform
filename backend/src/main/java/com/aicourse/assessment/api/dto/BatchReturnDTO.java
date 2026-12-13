package com.aicourse.assessment.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量退回请求：一次最多 200 份提交，逐份独立处理并返回失败明细。
 */
@Schema(description = "批量退回作业请求")
@lombok.Data
public class BatchReturnDTO {

    @NotEmpty(message = "请选择要退回的提交")
    @Size(max = 200, message = "单次最多退回 200 份提交")
    @Schema(description = "提交记录 ID 列表", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<Long> submissionIds;

    @NotBlank(message = "请填写退回原因")
    @Size(max = 500, message = "退回原因过长")
    @Schema(description = "退回原因", requiredMode = Schema.RequiredMode.REQUIRED)
    private String reason;
}
