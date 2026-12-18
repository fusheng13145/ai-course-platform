package com.aicourse.knowledge.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 回滚到历史版本必须填写原因。 */
@Data
public class GraphVersionRollbackDTO {
    @NotBlank(message = "回滚原因不能为空")
    @Size(max = 512, message = "回滚原因过长")
    private String note;
}