package com.aicourse.assessment.domain.grade;

import com.aicourse.learning.model.ClassroomQuizActivity;
import com.aicourse.learning.model.ClassroomQuizAnswer;
import com.aicourse.learning.infrastructure.ClassroomQuizActivityMapper;
import com.aicourse.learning.infrastructure.ClassroomQuizAnswerMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 随堂练习成绩聚合：已关闭活动的作答百分比算术平均。
 *
 * <p>只统计 {@code CLOSED} 活动：进行中的活动仍可作答，提前计入会把「尚未提交」误判为最终成绩。
 * 学生未提交的活动不进入分母（未参加不按 0 分），与讨论质量「未评分不按 0」一致。</p>
 */
@Component
public class ClassroomQuizGradeAggregator {

    private final ClassroomQuizActivityMapper activityMapper;
    private final ClassroomQuizAnswerMapper answerMapper;

    public ClassroomQuizGradeAggregator(ClassroomQuizActivityMapper activityMapper,
                                        ClassroomQuizAnswerMapper answerMapper) {
        this.activityMapper = activityMapper;
        this.answerMapper = answerMapper;
    }

    public GradeSyncComponent.Aggregate aggregate(Long studentId, Long courseId) {
        List<ClassroomQuizActivity> activities = activityMapper.selectList(
                new LambdaQueryWrapper<ClassroomQuizActivity>()
                        .eq(ClassroomQuizActivity::getCourseId, courseId)
                        .eq(ClassroomQuizActivity::getStatus, ClassroomQuizActivity.STATUS_CLOSED));
        if (activities == null || activities.isEmpty()) {
            return null;
        }
        List<Long> activityIds = new ArrayList<>();
        for (ClassroomQuizActivity activity : activities) {
            if (activity != null && activity.getId() != null) {
                activityIds.add(activity.getId());
            }
        }
        if (activityIds.isEmpty()) {
            return null;
        }
        List<ClassroomQuizAnswer> answers = answerMapper.selectList(
                new LambdaQueryWrapper<ClassroomQuizAnswer>()
                        .in(ClassroomQuizAnswer::getActivityId, activityIds)
                        .eq(ClassroomQuizAnswer::getStudentId, studentId));
        if (answers == null || answers.isEmpty()) {
            return null;
        }
        BigDecimal sum = BigDecimal.ZERO;
        int counted = 0;
        Long latestSourceId = null;
        LocalDateTime latestAt = null;
        for (ClassroomQuizAnswer answer : answers) {
            if (answer == null || answer.getScore() == null || answer.getFullScore() == null
                    || answer.getFullScore().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal percent = answer.getScore()
                    .divide(answer.getFullScore(), 4, RoundingMode.HALF_UP)
                    .multiply(new BigDecimal("100"));
            sum = sum.add(percent);
            counted++;
            if (answer.getSubmittedAt() != null
                    && (latestAt == null || answer.getSubmittedAt().isAfter(latestAt))) {
                latestAt = answer.getSubmittedAt();
                latestSourceId = answer.getId();
            }
        }
        if (counted == 0) {
            return null;
        }
        return new GradeSyncComponent.Aggregate(
                sum.divide(BigDecimal.valueOf(counted), 2, RoundingMode.HALF_UP),
                null, latestSourceId,
                AutoSource.CLASSROOM_QUIZ.getLabel() + "维度按 " + counted + " 个已关闭活动平均");
    }
}
