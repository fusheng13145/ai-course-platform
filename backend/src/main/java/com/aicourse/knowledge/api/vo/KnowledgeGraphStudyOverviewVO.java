package com.aicourse.knowledge.api.vo;

import com.aicourse.learning.model.MasteryVO;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程图谱学情总览出参（P0-2）。
 *
 * <p>一个接口同时服务三种场景：学生看自己的全图着色；教师指定学生看个人图谱；
 * 教师不指定学生时看班级按知识点聚合 + 按人汇总。掌握度沿用
 * {@link MasteryVO} 的证据口径（考试优先、练习其次、错题本兜底，无证据为未评估）；
 * 完成率拆成两个不混用的口径：{@code practiceCompletionRate} 是练习覆盖
 * （已作答题数 / 关联题数），{@code chapterCompletionRate} 是章节任务点完成率。</p>
 */
@Data
public class KnowledgeGraphStudyOverviewVO {

    private Long courseId;

    /** student：单个学生；class：班级聚合。 */
    private String scope;

    /** 单学生视角的学生 ID；班级视角为空。 */
    private Long studentId;

    private String studentName;

    private LocalDateTime generatedAt;

    private Summary summary;

    private List<PointStudyVO> points;

    /** 仅班级视角返回；按学生汇总，供教师按人查看。 */
    private List<StudentStudyVO> students;

    @Data
    public static class Summary {
        private int pointCount;
        private int assessedPointCount;
        private int studentCount;
        private BigDecimal averageMastery;
        private BigDecimal averagePracticeCompletion;
        private BigDecimal averageChapterCompletion;
    }

    @Data
    public static class PointStudyVO {
        private Long pointId;
        private String pointName;
        private String pointType;

        private BigDecimal masteryScore;
        private String masteryLevel;
        private boolean answered;
        private int totalQuestions;
        private int answeredQuestions;
        private int correctQuestions;
        private int wrongQuestions;

        /** 练习覆盖：已作答 / 关联题；无关联题时为 null。 */
        private BigDecimal practiceCompletionRate;

        /** 章节任务点完成率；知识点未挂到已发布章节或章节无任务点时为 null。 */
        private BigDecimal chapterCompletionRate;
        private Long chapterId;
        private String chapterTitle;
        private Integer chapterTaskDone;
        private Integer chapterTaskTotal;

        /** 班级视角：有掌握度证据的学生数。 */
        private int answeredStudentCount;
        /** 班级视角：掌握度低于 60 分的学生数。 */
        private int weakStudentCount;

        private String note;
    }

    @Data
    public static class StudentStudyVO {
        private Long studentId;
        private String studentName;
        private String studentNo;
        private BigDecimal averageMastery;
        private BigDecimal averagePracticeCompletion;
        private BigDecimal averageChapterCompletion;
        private int assessedPointCount;
        private int weakPointCount;
    }
}
