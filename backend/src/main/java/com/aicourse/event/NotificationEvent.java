package com.aicourse.event;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 类型化通知事件。
 *
 * <p>用 sealed interface + record 固定载荷字段；通知服务用 pattern switch 穷尽处理，
 * 新增事件类型时若漏写处理器会直接编译失败，避免历史字符串 switch 的 default 静默吞事件。</p>
 */
public sealed interface NotificationEvent
        permits NotificationEvent.TaskCreated,
                NotificationEvent.ExamPublished,
                NotificationEvent.SubmissionGraded,
                NotificationEvent.SubmissionCreated,
                NotificationEvent.DiscussionReplied,
                NotificationEvent.DiscussionMentioned {

    NotificationEventType type();

    /** 写入 outbox / 兼容旧 Map 通道的载荷。 */
    Map<String, Object> payload();

    record TaskCreated(Long courseId, String taskTitle, Long taskId) implements NotificationEvent {
        @Override
        public NotificationEventType type() {
            return NotificationEventType.TASK_CREATED;
        }

        @Override
        public Map<String, Object> payload() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("courseId", courseId);
            data.put("taskTitle", taskTitle);
            data.put("taskId", taskId);
            return data;
        }
    }

    record ExamPublished(Long courseId, String examTitle, Long examId) implements NotificationEvent {
        @Override
        public NotificationEventType type() {
            return NotificationEventType.EXAM_PUBLISHED;
        }

        @Override
        public Map<String, Object> payload() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("courseId", courseId);
            data.put("examTitle", examTitle);
            data.put("examId", examId);
            return data;
        }
    }

    record SubmissionGraded(Long studentId, String taskTitle, Long submissionId) implements NotificationEvent {
        @Override
        public NotificationEventType type() {
            return NotificationEventType.SUBMISSION_GRADED;
        }

        @Override
        public Map<String, Object> payload() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("studentId", studentId);
            data.put("taskTitle", taskTitle);
            data.put("submissionId", submissionId);
            return data;
        }
    }

    record SubmissionCreated(
            Long teacherId,
            Long courseId,
            String taskTitle,
            Long submissionId,
            String studentName,
            String attemptNumber,
            Boolean resubmitted) implements NotificationEvent {
        @Override
        public NotificationEventType type() {
            return NotificationEventType.SUBMISSION_CREATED;
        }

        @Override
        public Map<String, Object> payload() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("teacherId", teacherId);
            data.put("courseId", courseId);
            data.put("taskTitle", taskTitle);
            data.put("submissionId", submissionId);
            data.put("studentName", studentName);
            data.put("attemptNumber", attemptNumber);
            data.put("resubmitted", resubmitted);
            return data;
        }
    }

    record DiscussionReplied(Long recipientId, Long topicId, String topicTitle, Long postId)
            implements NotificationEvent {
        @Override
        public NotificationEventType type() {
            return NotificationEventType.DISCUSSION_REPLIED;
        }

        @Override
        public Map<String, Object> payload() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("recipientId", recipientId);
            data.put("topicId", topicId);
            data.put("topicTitle", topicTitle);
            data.put("postId", postId);
            return data;
        }
    }

    record DiscussionMentioned(Long recipientId, Long topicId, String topicTitle, Long postId)
            implements NotificationEvent {
        @Override
        public NotificationEventType type() {
            return NotificationEventType.DISCUSSION_MENTIONED;
        }

        @Override
        public Map<String, Object> payload() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("recipientId", recipientId);
            data.put("topicId", topicId);
            data.put("topicTitle", topicTitle);
            data.put("postId", postId);
            return data;
        }
    }

    /** 从 outbox 持久化的 type + payload 还原事件；未知类型抛 IllegalArgumentException。 */
    static NotificationEvent fromPayload(String type, Map<String, Object> data) {
        NotificationEventType eventType = NotificationEventType.fromCode(type);
        if (eventType == null) {
            throw new IllegalArgumentException("未知通知事件类型: " + type);
        }
        Map<String, Object> safe = data == null ? Map.of() : data;
        return switch (eventType) {
            case TASK_CREATED -> new TaskCreated(asLong(safe.get("courseId")),
                    asString(safe.get("taskTitle")), asLong(safe.get("taskId")));
            case EXAM_PUBLISHED -> new ExamPublished(asLong(safe.get("courseId")),
                    asString(safe.get("examTitle")), asLong(safe.get("examId")));
            case SUBMISSION_GRADED -> new SubmissionGraded(asLong(safe.get("studentId")),
                    asString(safe.get("taskTitle")), asLong(safe.get("submissionId")));
            case SUBMISSION_CREATED -> new SubmissionCreated(
                    asLong(safe.get("teacherId")),
                    asLong(safe.get("courseId")),
                    asString(safe.get("taskTitle")),
                    asLong(safe.get("submissionId")),
                    asString(safe.get("studentName")),
                    asString(safe.get("attemptNumber")),
                    asBoolean(safe.get("resubmitted")));
            case DISCUSSION_REPLIED -> new DiscussionReplied(asLong(safe.get("recipientId")),
                    asLong(safe.get("topicId")), asString(safe.get("topicTitle")), asLong(safe.get("postId")));
            case DISCUSSION_MENTIONED -> new DiscussionMentioned(asLong(safe.get("recipientId")),
                    asLong(safe.get("topicId")), asString(safe.get("topicTitle")), asLong(safe.get("postId")));
        };
    }

    private static Long asLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : Long.valueOf(text);
    }

    private static String asString(Object value) {
        return value == null ? "" : value.toString();
    }

    private static Boolean asBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value == null ? null : Boolean.parseBoolean(value.toString());
    }
}
