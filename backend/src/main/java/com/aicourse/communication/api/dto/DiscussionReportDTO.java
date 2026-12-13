package com.aicourse.communication.api.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** 讨论举报入参：仅理由，帖 ID 在路径上。 */
@Data
public class DiscussionReportDTO {

    @Size(max = 500, message = "举报理由最多 500 字")
    private String reason;
}
