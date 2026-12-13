package com.aicourse.course.model.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

/**
 * 章节任务点学习进度上报DTO（V46）。
 *
 * <p>客户端上报只作为增量线索：服务端按真实经过时长约束有效观看 / 停留秒数，
 * 完成判定只认服务端累计值。</p>
 */
@Schema(description = "章节任务点学习进度上报")
@Data
public class ChapterItemProgressDTO {

    @Min(value = 0, message = "播放位置不能为负")
    @Max(value = 86400, message = "播放位置超出范围")
    @Schema(description = "视频当前播放位置（秒）", example = "120")
    private Integer position;

    @Min(value = 0, message = "总时长不能为负")
    @Max(value = 86400, message = "总时长超出范围")
    @Schema(description = "视频总时长（秒）", example = "600")
    private Integer totalDuration;

    @Min(value = 1, message = "播放倍速异常")
    @Max(value = 16, message = "播放倍速异常")
    @Schema(description = "播放倍速", example = "1.0")
    private Double playbackSpeed;

    @Schema(description = "视频是否已播放到结尾")
    private Boolean ended;

    @Min(value = 0, message = "停留时长不能为负")
    @Max(value = 600, message = "单次上报停留时长过大")
    @Schema(description = "自上次上报以来的停留秒数（图文 / 文档）", example = "15")
    private Integer dwellSeconds;
}
