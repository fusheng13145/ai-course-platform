package com.aicourse.enrollment.model;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 学生端「待审核选课」出参。
 *
 * <p>审批型课程加入后落 PENDING，但 {@code /student/courses} 只返回已通过的有效选课；
 * 若没有独立入口，学生会以为「加入了却看不到课」。本 VO 只暴露申请状态所需字段。</p>
 */
@Data
public class PendingEnrollmentVO {

    private Long enrollmentId;
    private Long courseId;
    private String courseName;
    private String courseCode;
    private Long teachingClassId;
    private String teachingClassName;
    private LocalDateTime enrolledAt;
}
