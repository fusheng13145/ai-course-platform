package com.aicourse.communication.domain;

import com.aicourse.communication.model.command.InterventionCreateDTO;
import com.aicourse.communication.model.InterventionPracticeQuestionVO;
import com.aicourse.communication.model.InterventionRetestVO;
import com.aicourse.communication.model.InterventionVO;

import java.util.List;

/** 学情干预闭环（L1-11）：发起 → 通知 → 7 天复核 → 结论关闭。 */
public interface InterventionService {

    /**
     * 教师课程干预列表。
     *
     * @param teacherId 当前教师
     * @param courseId  课程
     * @param status    OPEN / CLOSED；空为全部
     * @param dueOnly   true 时只返回 OPEN 且已到复核时间
     */
    List<InterventionVO> listForCourse(Long teacherId, Long courseId, String status, boolean dueOnly);

    /** 学生本人可见的干预记录（按课程）。 */
    List<InterventionVO> listForStudent(Long studentId, Long courseId);

    /** 发起干预：风险等级由服务端风险预测快照，PRACTICE 自动派 3-5 题。 */
    InterventionVO create(Long teacherId, InterventionCreateDTO dto);

    /** 关闭干预：结论必填，重复关闭幂等返回。 */
    InterventionVO close(Long teacherId, Long interventionId, String conclusion);

    /** 学生读取自己某条 PRACTICE 干预的题目（不返回答案）。 */
    List<InterventionPracticeQuestionVO> practiceQuestions(Long studentId, Long interventionId);

    /** 教师查看干预发起后学生的再测证据摘要（仅课程负责人）。 */
    InterventionRetestVO retestEvidence(Long teacherId, Long interventionId);
}
