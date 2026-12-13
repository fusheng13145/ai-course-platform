package com.aicourse.storage.api.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 资源语料生命周期变更请求（SC-05b）。
 *
 * <p>与内容审核分离：本请求只改 {@code lifecycle_status}，不动 {@code moderation_status}。
 * action 取值：PUBLISH / ARCHIVE / OFFLINE。</p>
 */
@Data
public class ResourceLifecycleDTO {

    @NotBlank(message = "action 不能为空")
    private String action;

    /** 变更原因，写入操作日志；可为空。 */
    private String reason;
}
