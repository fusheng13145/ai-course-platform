package com.aicourse.course.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 任务评分量规保存入参（L0-05）：整表替换，分项总分必须等于任务满分。 */
@Data
@Schema(description = "任务评分量规")
public class TaskRubricSaveDTO {

    @Valid
    @Size(max = 20, message = "量规分项不能超过 20 个")
    @Schema(description = "分项列表；空数组表示清除量规")
    private List<Criterion> criteria;

    @Data
    @Schema(description = "量规分项")
    public static class Criterion {

        @NotBlank(message = "分项名称不能为空")
        @Size(max = 120, message = "分项名称过长")
        @Schema(description = "分项名称")
        private String name;

        @Size(max = 1000, message = "分项说明过长")
        @Schema(description = "分项说明")
        private String description;

        @NotNull(message = "分项满分不能为空")
        @DecimalMin(value = "0.01", message = "分项满分必须大于 0")
        @Schema(description = "分项满分")
        private BigDecimal maxScore;

        @Schema(description = "展示顺序（从 0 开始）")
        private Integer sortOrder;
    }
}
