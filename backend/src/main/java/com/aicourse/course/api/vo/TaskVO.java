package com.aicourse.course.api.vo;

import com.aicourse.course.model.Task;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 任务（作业/测验/项目）出参。
 *
 * <p>字段与 {@link Task} 实体当前序列化的全部字段一一对应，含非表字段
 * `teachingClassIds`（目标教学班回填项），不含任何敏感信息，因此不做裁剪——
 * 目的是切断「HTTP 出参 = 表结构」耦合，不是脱敏。
 */
@Slf4j
@Data
public class TaskVO {

    private Long id;
    private String title;
    private String description;
    private String taskType;
    private Long courseId;
    private Long creatorId;
    private Long chapterId;
    private LocalDateTime dueDate;
    private BigDecimal maxScore;
    private BigDecimal latePenaltyPerDay;
    private Integer maxSubmissions;
    private String status;
    private String visibility;
    /** 非表字段：目标教学班 ID 列表。 */
    private List<Long> teachingClassIds;
    private Boolean isPublished;
    private String submissionFormat;
    /** 是否允许逾期提交：null/true 允许，false 截止后拒收。 */
    private Boolean allowLate;
    /** 分数公布时间；null 表示批改后立即可见。 */
    private LocalDateTime scoreVisibleAt;
    /** 答案与解析公布时间；null 表示提交后立即可见。 */
    private LocalDateTime answerVisibleAt;
    /** 及格分；null 表示不启用自动打回。 */
    private BigDecimal passScore;
    private String requirements;
    private String attachmentUrl;

    /**
     * 作业挂题ID（题目化作业）：教师端回显所选题号，学生端据此取题作答。
     * 未挂题时为空列表。
     */
    private List<Long> questionIds;
    private LocalDateTime startDate;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 实体 → 出参。 */
    public static TaskVO from(Task task) {
        if (task == null) {
            return null;
        }
        TaskVO vo = new TaskVO();
        vo.setId(task.getId());
        vo.setTitle(task.getTitle());
        vo.setDescription(task.getDescription());
        vo.setTaskType(task.getTaskType());
        vo.setCourseId(task.getCourseId());
        vo.setCreatorId(task.getCreatorId());
        vo.setChapterId(task.getChapterId());
        vo.setDueDate(task.getDueDate());
        vo.setMaxScore(task.getMaxScore());
        vo.setLatePenaltyPerDay(task.getLatePenaltyPerDay());
        vo.setMaxSubmissions(task.getMaxSubmissions());
        vo.setStatus(task.getStatus());
        vo.setVisibility(task.getVisibility());
        vo.setTeachingClassIds(task.getTeachingClassIds());
        vo.setIsPublished(task.getIsPublished());
        vo.setSubmissionFormat(task.getSubmissionFormat());
        vo.setAllowLate(task.getAllowLate());
        vo.setScoreVisibleAt(task.getScoreVisibleAt());
        vo.setAnswerVisibleAt(task.getAnswerVisibleAt());
        vo.setPassScore(task.getPassScore());
        vo.setRequirements(task.getRequirements());
        vo.setAttachmentUrl(task.getAttachmentUrl());
        vo.setQuestionIds(parseQuestionIds(task.getQuestionIds()));
        vo.setStartDate(task.getStartDate());
        vo.setCreatedAt(task.getCreatedAt());
        vo.setUpdatedAt(task.getUpdatedAt());
        return vo;
    }

    /** 批量转换。 */
    public static List<TaskVO> from(List<Task> tasks) {
        return tasks == null ? List.of() : tasks.stream().map(TaskVO::from).toList();
    }

    /** 挂题载荷解析用的共享 mapper（只读，无自定义配置需求）。 */
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * 解析挂题ID载荷（JSON 有序数组；载荷缺失或损坏时按未挂题处理）。
     */
    private static List<Long> parseQuestionIds(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return JSON.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<List<Long>>() {});
        } catch (Exception e) {
            log.debug("任务挂题ID载荷解析失败，按未挂题处理：json={}", json, e);
            return List.of();
        }
    }
}
