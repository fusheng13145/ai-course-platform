package com.aicourse.course.model.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 章节任务点创建／更新入参（V46）。
 *
 * <p>归属章节取路径参数、课程由章节解析、{@code id} 与时间戳由服务端写入——这些都不接受客户端传入。
 * 类型与载荷列的对应：PAGE 用 {@code content}；VIDEO / DOCUMENT 用 {@code resourceId}；
 * QUIZ 用 {@code questionIds} + {@code questionScores}；ASSIGNMENT 用 {@code taskId}。</p>
 */
@Schema(name = "ChapterItemSaveDTO", description = "章节任务点创建／更新入参；归属与时间戳不接受客户端传入")
@Data
public class ChapterItemSaveDTO {

    @NotBlank(message = "任务点类型不能为空")
    @Schema(description = "类型：PAGE-图文；VIDEO-视频；DOCUMENT-文档；QUIZ-章节测验；ASSIGNMENT-作业",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String itemType;

    @Size(max = 255, message = "任务点标题不能超过 255 字")
    @Schema(description = "任务点标题")
    private String title;

    @Size(max = 60000, message = "图文正文过长")
    @Schema(description = "图文正文 HTML（仅 PAGE）")
    private String content;

    @Schema(description = "资源ID（仅 VIDEO / DOCUMENT）")
    private Long resourceId;

    @Schema(description = "作业ID（仅 ASSIGNMENT）")
    private Long taskId;

    @Size(max = 100, message = "章节测验最多 100 题")
    @Schema(description = "QUIZ 题目ID有序数组")
    private List<Long> questionIds;

    @Schema(description = "QUIZ 每题分值 {questionId: score}；缺省取题目分值")
    private Map<Long, BigDecimal> questionScores;

    @Min(value = 0, message = "最多次数不能为负")
    @Max(value = 100, message = "最多次数不能超过 100")
    @Schema(description = "QUIZ 最多次数；0 表示不限")
    private Integer maxAttempts;

    @Min(value = 0, message = "限时不能为负")
    @Max(value = 600, message = "限时不能超过 600 分钟")
    @Schema(description = "QUIZ 限时（分钟）；0 或空表示不限时", example = "30")
    private Integer timeLimit;

    @Schema(description = "是否计入任务点")
    private Boolean isTaskPoint;

    @Min(value = 0, message = "完成阈值不能为负")
    @Max(value = 6000, message = "完成阈值过大")
    @Schema(description = "完成阈值：VIDEO 为观看百分比（50–100）；PAGE / DOCUMENT 为停留秒数")
    private Integer requiredValue;

    @Schema(description = "章节内排序")
    private Integer orderIndex;

    @Schema(description = "是否发布；未发布对学生隐藏")
    private Boolean isPublished;
}
