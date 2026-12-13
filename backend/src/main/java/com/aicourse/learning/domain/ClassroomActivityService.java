package com.aicourse.learning.domain;

import com.aicourse.learning.model.ClassroomActivityVOs;
import org.springframework.security.core.Authentication;

import java.util.List;

/**
 * 课堂活动服务：抢答与随机选人。
 */
public interface ClassroomActivityService {

    /** 教师发起抢答，创建即开放。 */
    ClassroomActivityVOs.RushVO createRush(Long courseId, String question, Long userId, Authentication auth);

    /** 教师查看本课程抢答活动。 */
    List<ClassroomActivityVOs.RushVO> listRushByCourse(Long courseId, Long userId, Authentication auth);

    /** 学生查看本课程抢答活动（必须已选课）。 */
    List<ClassroomActivityVOs.RushVO> listRushForStudent(Long courseId, Long userId);

    /** 学生抢答：首个条件更新成功者为胜者。 */
    ClassroomActivityVOs.RushVO buzz(Long id, Long userId);

    /** 教师结束抢答。 */
    ClassroomActivityVOs.RushVO closeRush(Long id, Long userId, Authentication auth);

    /** 教师按课程随机抽取一名在读学生。 */
    ClassroomActivityVOs.RandomStudentVO pickRandomStudent(Long courseId, Long userId, Authentication auth);
}
