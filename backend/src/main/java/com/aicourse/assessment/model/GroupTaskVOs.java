package com.aicourse.assessment.model;

import com.aicourse.course.api.vo.TaskVO;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 分组任务出参（V61）。 */
public final class GroupTaskVOs {

    private GroupTaskVOs() {
    }

    @Data
    public static class TaskVO {
        private Long id;
        private Long courseId;
        private String title;
        private String description;
        private LocalDateTime dueAt;
        private BigDecimal maxScore;
        private String status;
        private Integer groupCount;
        private Integer submittedCount;
        private Integer gradedCount;
        private LocalDateTime createdAt;
    }

    @Data
    public static class GroupSubmissionVO {
        private Long groupId;
        private String groupName;
        private Integer memberCount;
        private Long submissionId;
        private String status;
        private String content;
        private Long submittedBy;
        private String submittedByName;
        private LocalDateTime submittedAt;
        private BigDecimal score;
        private String feedback;
        private LocalDateTime gradedAt;
    }

    @Data
    public static class BoardVO {
        private TaskVO task;
        private List<GroupSubmissionVO> groups;
    }

    /** 学生视角：任务 + 自己小组的提交状态。 */
    @Data
    public static class StudentTaskVO {
        private Long id;
        private Long courseId;
        private String title;
        private String description;
        private LocalDateTime dueAt;
        private BigDecimal maxScore;
        private String status;
        private Long groupId;
        private String groupName;
        private Integer memberCount;
        private Long submissionId;
        private String submissionStatus;
        private String content;
        private LocalDateTime submittedAt;
        private BigDecimal score;
        private String feedback;
        private LocalDateTime gradedAt;
        private Boolean canEdit;
        private Boolean canSubmit;
    }
}
