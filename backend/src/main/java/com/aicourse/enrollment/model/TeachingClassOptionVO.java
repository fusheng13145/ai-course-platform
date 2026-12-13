package com.aicourse.enrollment.model;

import com.aicourse.enrollment.model.TeachingClass;
import lombok.Data;

/**
 * 学生端「可选教学班」出参模型（3E-05B · Q-05 全量改 VO）。
 *
 * <p>字段名与历史 {@code Map} 键（id / name / code / capacity）逐字一致，前端零改动。</p>
 */
@Data
public class TeachingClassOptionVO {

    private Long id;
    private String name;
    private String code;
    private Integer capacity;
    /** 当前有效选课人数（含待审批）；仅在「可加入课程」聚合中填充。 */
    private Long enrolled;
    /** 剩余名额；null 表示不限制。 */
    private Integer remaining;

    public static TeachingClassOptionVO from(TeachingClass item) {
        TeachingClassOptionVO vo = new TeachingClassOptionVO();
        vo.setId(item.getId());
        vo.setName(item.getName());
        vo.setCode(item.getCode());
        vo.setCapacity(item.getCapacity());
        return vo;
    }

    public static TeachingClassOptionVO from(TeachingClass item, long enrolled, Integer max) {
        TeachingClassOptionVO vo = from(item);
        vo.setEnrolled(enrolled);
        vo.setRemaining(max == null || max <= 0 ? null : Math.max(0, max - (int) enrolled));
        return vo;
    }
}
