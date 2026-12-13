package com.aicourse.learning.model;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 图谱先修约束检查结果（L0-03）。
 *
 * <p>只检查直接 {@code PREREQUISITE} 边，不做多跳推断；掌握度沿用知识点掌握度口径。
 * {@code WARN} 只返回提示且 {@code blocked=false}；{@code LOCK} 在存在未掌握先修时
 * {@code blocked=true}，由服务端在进入学习上下文时拒绝。</p>
 */
@Data
public class PrerequisiteGuardVO {

    private Long pointId;

    /** OFF / WARN / LOCK */
    private String mode;

    private boolean blocked;

    private String message;

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {
        private Long id;
        private String name;
        /** 0-100；未评估时为 null */
        private BigDecimal score;
        private String level;
        /** MASTERED / WEAK / UNASSESSED */
        private String status;
    }
}
