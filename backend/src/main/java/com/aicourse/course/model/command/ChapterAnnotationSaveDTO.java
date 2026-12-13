package com.aicourse.course.model.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 章节图文标注创建DTO（V46）。
 */
@Schema(name = "ChapterAnnotationSaveDTO", description = "章节图文标注创建；归属与学生由服务端写入")
@Data
public class ChapterAnnotationSaveDTO {

    @NotBlank(message = "标注原文不能为空")
    @Size(max = 1000, message = "标注原文不能超过 1000 字")
    @Schema(description = "被标注的原文", requiredMode = Schema.RequiredMode.REQUIRED)
    private String quote;

    @Size(max = 40, message = "前文片段过长")
    @Schema(description = "原文前文片段（定位辅助）")
    private String prefix;

    @Size(max = 40, message = "后文片段过长")
    @Schema(description = "原文后文片段（定位辅助）")
    private String suffix;

    @Size(max = 1000, message = "批注不能超过 1000 字")
    @Schema(description = "标注批注")
    private String note;

    @Pattern(regexp = "yellow|green|blue|pink", message = "标注颜色不合法")
    @Schema(description = "标注颜色：yellow / green / blue / pink", example = "yellow")
    private String color;
}
