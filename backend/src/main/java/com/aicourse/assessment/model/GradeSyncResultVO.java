package com.aicourse.assessment.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 过程性成绩自动汇总结果出参（P0-7）。
 *
 * <p>放在 VO 层而不是组件层：控制器只能接触接口与公共契约类型（ArchUnit
 * {@code controllerShouldNotDependOnServiceComponent}），汇总结果需经 service 接口透出。</p>
 */
@Data
@JsonInclude(JsonInclude.Include.ALWAYS)
public class GradeSyncResultVO {

    /** 本次写入自动维度的数量 */
    private int syncedDimensions;
    /** 因来源消失而被清空的维度数量 */
    private int clearedDimensions;
    /** 无自动来源、需教师手工录入的维度键 */
    private List<String> manualDimensions = new ArrayList<>();
    /** 过程中的提示（如方案缺失、来源为空） */
    private List<String> notes = new ArrayList<>();

    public GradeSyncResultVO() {
    }

    public GradeSyncResultVO(int syncedDimensions, int clearedDimensions,
                             List<String> manualDimensions, List<String> notes) {
        this.syncedDimensions = syncedDimensions;
        this.clearedDimensions = clearedDimensions;
        this.manualDimensions = manualDimensions == null ? new ArrayList<>() : manualDimensions;
        this.notes = notes == null ? new ArrayList<>() : notes;
    }
}
