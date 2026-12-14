package com.aicourse.assessment.domain.exam;

import com.aicourse.assessment.model.constant.ExamSessionStatus;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.assessment.model.ExamSessionVO;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * 考试成绩可见性裁定（showScore / showCorrectAnswer / allowReview）。
 *
 * <p><b>解决的问题</b>：试卷实体与保存 DTO 上有三个开关，但判分、结果与查卷链路没有一个消费方——
 * 教师把「交卷后不显示分数」「不展示正确答案」「不开放试卷回顾」关掉，学生仍然能在交卷响应、
 * 结果接口、成绩报告与我的考试列表里看到总分、每题得分与逐题明细。开关是死的，控制权在系统而不在教师。</p>
 *
 * <p><b>口径</b>（三个开关彼此独立）：</p>
 * <ul>
 *   <li>{@code showScore}：缺省视为开启（历史试卷未写入该列，默认隐藏会改变既有演示行为）；
 *       显式 false 时，学生视角的总分、得分率、每题得分、评语一律不下发；</li>
 *   <li>{@code showCorrectAnswer}：缺省视为关闭；只在试卷回顾里决定是否下发标准答案与解析；</li>
 *   <li>{@code allowReview}：缺省视为关闭；且只对已判分（{@code GRADED}）的会话生效——
 *       未判分就回顾等于提前看到判分结果。</li>
 * </ul>
 *
 * <p>教师与管理员不受这三项约束（阅卷、复核需要看到全量数据）。</p>
 */
@Component
public class ExamResultVisibilityComponent {

    private final ExamPaperService examPaperService;

    public ExamResultVisibilityComponent(ExamPaperService examPaperService) {
        this.examPaperService = examPaperService;
    }

    /** 一门试卷的可见性策略。 */
    public record Policy(boolean scoreVisible, boolean correctAnswerVisible, boolean reviewVisible) {
    }

    /** 读试卷策略；试卷缺失时退化为「显示分数、不展示答案、不开放回顾」。 */
    public Policy policyOf(Long examPaperId) {
        ExamPaper paper = examPaperId == null ? null : examPaperService.getById(examPaperId);
        if (paper == null) {
            return new Policy(true, false, false);
        }
        return new Policy(
                !Boolean.FALSE.equals(paper.getShowScore()),
                Boolean.TRUE.equals(paper.getShowCorrectAnswer()),
                Boolean.TRUE.equals(paper.getAllowReview()));
    }

    /** 学生视角的会话视图：按策略裁掉分数与明细，并回填两个可见性标记。 */
    public ExamSessionVO maskForStudent(ExamSession session, Policy policy) {
        ExamSessionVO vo = ExamSessionVO.forStudent(session);
        if (vo == null) {
            return null;
        }
        boolean scoreVisible = policy.scoreVisible();
        if (!scoreVisible) {
            vo.setTotalScore(null);
            vo.setPercentage(null);
            vo.setQuestionScores(null);
            vo.setQuestionComments(null);
            vo.setPendingReviewCount(null);
        }
        vo.setScoreVisible(scoreVisible);
        vo.setReviewVisible(policy.reviewVisible()
                && ExamSessionStatus.GRADED.equals(session.getStatus()));
        return vo;
    }

    /**
     * 学生视角的成绩报告：不公布分数时只保留考试过程信息。
     *
     * <p>报告里的 {@code questionDetails} / {@code gradeLevel} 都能反推得分，
     * 属于分数本身，必须与总分同进同退。</p>
     */
    public Map<String, Object> maskReportForStudent(Map<String, Object> report, Policy policy) {
        if (report == null) {
            return null;
        }
        Map<String, Object> masked = new HashMap<>(report);
        masked.put("scoreVisible", policy.scoreVisible());
        if (!policy.scoreVisible()) {
            masked.remove("totalScore");
            masked.remove("percentage");
            masked.remove("questionDetails");
            masked.remove("questionComments");
            masked.remove("gradeLevel");
        }
        return masked;
    }

    /**
     * 学生视角的「我的考试」行：隐去作弊标记，并在未公布分数时裁掉分数与逐题得分。
     *
     * <p>该端点直接返回实体字段的 Map（不是 VO），因此这里按同一口径补齐：
     * 作弊标记本就属于教学侧信息，学生自查列表里不应出现。</p>
     */
    public Map<String, Object> maskSessionRowForStudent(Map<String, Object> row, Policy policy) {
        if (row == null) {
            return null;
        }
        Map<String, Object> masked = new HashMap<>(row);
        masked.put("cheatingFlags", null);
        masked.put("scoreVisible", policy.scoreVisible());
        masked.put("reviewVisible", policy.reviewVisible()
                && ExamSessionStatus.GRADED.equals(String.valueOf(masked.get("status"))));
        if (!policy.scoreVisible()) {
            masked.put("totalScore", null);
            masked.put("percentage", null);
            masked.put("questionScores", null);
            masked.put("questionComments", null);
            masked.put("pendingReviewCount", null);
        }
        return masked;
    }
}
