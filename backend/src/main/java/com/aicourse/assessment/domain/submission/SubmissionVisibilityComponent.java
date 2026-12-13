package com.aicourse.assessment.domain.submission;

import com.aicourse.course.model.Task;
import com.aicourse.assessment.model.SubmissionVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 学生侧提交可见性：按任务配置裁掉「分数」与「答案/解析」。
 *
 * <p>这是服务端权威裁剪，不依赖前端隐藏。教师/管理员视图不经过本组件，
 * 因此不会影响批改页。{@code scoreVisibleAt}/{@code answerVisibleAt} 为空时
 * 保持历史行为（批改/判分后立即可见），避免存量作业突然看不到结果。</p>
 */
@Component
@Slf4j
public class SubmissionVisibilityComponent {

    private static final ObjectMapper JSON = new ObjectMapper();

    public void applyForStudent(SubmissionVO vo, Task task) {
        if (vo == null || task == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        boolean hideScore = task.getScoreVisibleAt() != null && now.isBefore(task.getScoreVisibleAt());
        boolean hideAnswer = task.getAnswerVisibleAt() != null && now.isBefore(task.getAnswerVisibleAt());
        if (hideScore) {
            vo.setScore(null);
            vo.setPercentage(null);
            vo.setFeedback(null);
            vo.setAiFeedback(null);
            vo.setGraderId(null);
        }
        if (hideScore || hideAnswer) {
            vo.setSubmissionData(redact(vo.getSubmissionData(), hideScore, hideAnswer));
        }
    }

    private String redact(String raw, boolean hideScore, boolean hideAnswer) {
        if (raw == null || raw.isBlank()) {
            return raw;
        }
        try {
            JsonNode root = JSON.readTree(raw);
            if (root instanceof ObjectNode obj) {
                if (hideScore) {
                    obj.remove("aiSuggestedScore");
                    obj.remove("aiFeedback");
                    obj.remove("aiHighlights");
                    obj.remove("aiSuggestions");
                    obj.remove("aiAnswerEvidence");
                }
                JsonNode grade = obj.get("questionGrade");
                if (grade instanceof ObjectNode gradeObj) {
                    if (hideScore) {
                        gradeObj.remove("objectiveScore");
                        gradeObj.remove("fullScore");
                        gradeObj.remove("correct");
                        gradeObj.remove("objectiveCount");
                        gradeObj.remove("autoFinalized");
                    }
                    JsonNode rows = gradeObj.get("rows");
                    if (rows instanceof ArrayNode rowArray) {
                        for (JsonNode row : rowArray) {
                            if (row instanceof ObjectNode rowObj) {
                                if (hideAnswer) {
                                    rowObj.remove("correctAnswer");
                                    rowObj.remove("explanation");
                                }
                                if (hideScore) {
                                    rowObj.remove("score");
                                    rowObj.remove("correct");
                                    rowObj.remove("fullScore");
                                }
                            }
                        }
                    }
                }
            }
            return JSON.writeValueAsString(root);
        } catch (Exception e) {
            // 无法解析时按空载荷返回：宁可让学生看不到，也不能把答案/分数透出去。
            log.warn("提交载荷解析失败，学生侧按空载荷返回: {}", e.getMessage());
            return "{}";
        }
    }
}
