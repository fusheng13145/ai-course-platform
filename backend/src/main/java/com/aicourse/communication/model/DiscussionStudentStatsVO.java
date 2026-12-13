package com.aicourse.communication.model;

import com.aicourse.assessment.model.GradeComponentDetailVO;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 学生本人讨论得分（L1-13）。
 *
 * <p>参与分与质量分始终按与 {@code GradeSyncComponent} 相同的口径计算：
 * 参与分 = 参与过的话题数 / 课程话题总数（发起或回复均算参与）；
 * 质量分 = 教师已评分回复的平均分，未评分返回 {@code null}，不以 0 冒充。
 * {@code gradeComponents} 只包含成绩方案中来源为讨论参与 / 讨论质量的构成项，
 * 用于回答「是否计入、权重多少、当前贡献多少」。</p>
 */
@Data
public class DiscussionStudentStatsVO {

    private Long courseId;
    /** 课程话题总数 */
    private int topicCount;
    /** 本人参与过的话题数（发起或回复） */
    private int participatedTopicCount;
    /** 参与分（0-100，两位小数） */
    private BigDecimal participationScore;
    /** 本人在课程话题下的回复总数 */
    private int postCount;
    /** 已被教师评分的回复数 */
    private int scoredPostCount;
    /** 质量分（0-100，两位小数）；没有已评分回复时为 null */
    private BigDecimal qualityScore;
    /** 成绩方案中来源为讨论的构成项；未配置或未计入时为空 */
    private List<GradeComponentDetailVO> gradeComponents;
}
