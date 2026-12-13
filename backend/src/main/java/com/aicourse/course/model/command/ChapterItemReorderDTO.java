package com.aicourse.course.model.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 章节任务点批量排序请求DTO（V46）。
 */
@Schema(description = "章节任务点批量排序请求")
@Data
public class ChapterItemReorderDTO {

    @NotEmpty(message = "排序列表不能为空")
    @Valid
    @Schema(description = "排序项列表", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<OrderItem> orderList;

    @Data
    @Schema(description = "任务点排序项")
    public static class OrderItem {

        @NotNull(message = "任务点ID不能为空")
        @Schema(description = "任务点ID", requiredMode = Schema.RequiredMode.REQUIRED)
        private Long id;

        @NotNull(message = "排序序号不能为空")
        @Schema(description = "排序序号（从小到大排列）", requiredMode = Schema.RequiredMode.REQUIRED)
        private Integer orderIndex;
    }
}
