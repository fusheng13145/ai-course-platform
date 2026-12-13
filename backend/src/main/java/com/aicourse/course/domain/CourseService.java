package com.aicourse.course.domain;

import com.aicourse.course.model.Course;
import com.baomidou.mybatisplus.extension.service.IService;


/**
 * 课程接口：相关业务逻辑入口，提供增删改查与编排能力。
 */
public interface CourseService extends IService<Course> {

    /**
     * 创建课程：绑定创建者为授课教师后保存。
     */
    Course createCourse(Course course, Long teacherId);

    /**
     * 更新课程（含权限校验）：课程不存在抛「课程不存在」，非创建者且非管理员抛「无权修改该课程」。
     */
    Course updateCourse(Long id, Course course, Long operatorId, boolean isAdmin);

    /**
     * 仅执行写操作的课程更新（权限已由调用方校验），返回更新后课程。
     */
    Course updateCourseById(Long id, Course course);

    /**
     * 删除课程（软删除）。
     */
    void deleteCourseById(Long id);

    /**
     * 审批通过课程：置 APPROVED/ACTIVE。
     */
    Course approveCourse(Long id);

    /**
     * 审批通过课程并记录审批人（V13 审批流水）。
     * @param id 课程ID
     * @param operatorId 审批人ID
     * @return 审批后的课程
     */
    Course approveCourse(Long id, Long operatorId);

    /**
     * 切换课程启用/禁用状态。
     */
    Course toggleCourseStatus(Long id);

    /**
     * 结课归档：课程负责人或管理员可操作；写入 completed_at，关闭教学班。
     */
    Course completeCourse(Long id, Long operatorId, boolean isAdmin);

    /**
     * 撤销结课归档：清空 completed_at、课程恢复启用，教学班按课程状态重新同步。
     *
     * <p>归档是教师侧教学写入的冻结开关（P1-10），必须有反方向动作，否则一次误点就让课程永久只读。</p>
     */
    Course reopenCourse(Long id, Long operatorId, boolean isAdmin);

    /**
     * 审批驳回课程：置 REJECTED 并记录原因。
     */
    Course rejectCourse(Long id, String reason);

    /**
     * 重新提交被驳回的课程：仅允许 REJECTED → PENDING。
     * @param id 课程ID
     * @return 重提后的课程
     */
    Course resubmitCourse(Long id);
}
