package com.aicourse.learning.model;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 随堂练习视图（L1-05）。
 *
 * <p>学生活动视图在未提交时只给题面与选项，不带正确答案/解析；提交结果与关闭后的分布
 * 才展示答案，避免通过接口提前拿到答案。</p>
 */
public final class ClassroomQuizVOs {

    private ClassroomQuizVOs() {
    }

    /** 教师端活动列表行。 */
    @Data
    public static class ActivityVO {
        private Long id;
        private Long courseId;
        private String title;
        private String status;
        private Integer questionCount;
        private Integer timeLimitSeconds;
        private LocalDateTime startedAt;
        private LocalDateTime closedAt;
        private long submittedCount;
        private long totalCount;
        private BigDecimal averageScore;
    }

    /** 学生端活动行：含题面、本人提交状态与结果。 */
    @Data
    public static class StudentActivityVO {
        private Long id;
        private Long courseId;
        private String title;
        private String status;
        private Integer questionCount;
        private Integer timeLimitSeconds;
        private LocalDateTime startedAt;
        private LocalDateTime closedAt;
        private boolean submitted;
        private boolean accepting;
        private BigDecimal myScore;
        private BigDecimal myFullScore;
        private Integer myCorrectCount;
        private List<QuestionVO> questions;
    }

    /** 单题题面；提交前 correctAnswer/explanation 为空。 */
    @Data
    public static class QuestionVO {
        private Long id;
        private String type;
        private String content;
        private List<String> options;
        private BigDecimal score;
        private String difficulty;
        private String studentAnswer;
        private Boolean correct;
        private String correctAnswer;
        private String explanation;
    }

    /** 提交结果。 */
    @Data
    public static class SubmitResultVO {
        private Long activityId;
        private BigDecimal score;
        private BigDecimal fullScore;
        private BigDecimal percentage;
        private Integer correctCount;
        private Integer questionCount;
        private List<QuestionVO> questions;
    }

    /** 关闭后的分布：分数段、逐题正确率与未提交人数。 */
    @Data
    public static class DistributionVO {
        private Long activityId;
        private String title;
        private String status;
        private long submittedCount;
        private long totalCount;
        private long notSubmittedCount;
        private BigDecimal averageScore;
        private BigDecimal averagePercentage;
        private List<BucketVO> buckets;
        private List<QuestionStatVO> questions;
    }

    /** 分数段人数（按百分比）。 */
    @Data
    public static class BucketVO {
        private String label;
        private long count;

        public BucketVO() {
        }

        public BucketVO(String label, long count) {
            this.label = label;
            this.count = count;
        }
    }

    /** 逐题正确率。 */
    @Data
    public static class QuestionStatVO {
        private Long id;
        private String content;
        private long answeredCount;
        private long correctCount;
        private BigDecimal correctRate;
    }
}
