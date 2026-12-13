package com.aicourse.learning.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 学生待办聚合视图（L1-08）。
 * <p>四类来源实时派生、不落表：未交作业 / 未完成任务点 / 待考 / 待签到。
 * 计数字段与 {@link #items} 同源同口径，前端用 {@code total} 做 KPI、用 {@code items} 做列表。</p>
 */
public class StudentTodosVO {

    /** 未交作业 */
    public static final String TYPE_ASSIGNMENT = "ASSIGNMENT";
    /** 未完成任务点（章节内的 PAGE / VIDEO / DOCUMENT / QUIZ） */
    public static final String TYPE_CHAPTER_ITEM = "CHAPTER_ITEM";
    /** 待考（已发布、未结束、本人无考试会话） */
    public static final String TYPE_EXAM = "EXAM";
    /** 待签到（进行中、本人未签） */
    public static final String TYPE_SIGN_IN = "SIGN_IN";

    private int total;
    private int assignmentCount;
    private int chapterItemCount;
    private int examCount;
    private int signInCount;
    private int overdueCount;
    private List<Item> items = new ArrayList<>();

    public int getTotal() {
        return total;
    }

    public void setTotal(int total) {
        this.total = total;
    }

    public int getAssignmentCount() {
        return assignmentCount;
    }

    public void setAssignmentCount(int assignmentCount) {
        this.assignmentCount = assignmentCount;
    }

    public int getChapterItemCount() {
        return chapterItemCount;
    }

    public void setChapterItemCount(int chapterItemCount) {
        this.chapterItemCount = chapterItemCount;
    }

    public int getExamCount() {
        return examCount;
    }

    public void setExamCount(int examCount) {
        this.examCount = examCount;
    }

    public int getSignInCount() {
        return signInCount;
    }

    public void setSignInCount(int signInCount) {
        this.signInCount = signInCount;
    }

    public int getOverdueCount() {
        return overdueCount;
    }

    public void setOverdueCount(int overdueCount) {
        this.overdueCount = overdueCount;
    }

    public List<Item> getItems() {
        return items;
    }

    public void setItems(List<Item> items) {
        this.items = items;
    }

    /**
     * 单条待办。{@code refId} 的语义由 {@code type} 决定：
     * ASSIGNMENT → taskId；CHAPTER_ITEM → chapterItemId；EXAM → examPaperId；SIGN_IN → signInId。
     */
    public static class Item {

        private String type;
        private Long refId;
        private String title;
        private Long courseId;
        private String courseName;
        private Long chapterId;
        private String chapterTitle;
        private String itemType;
        private LocalDateTime startAt;
        private LocalDateTime dueAt;
        private LocalDateTime endAt;
        private LocalDateTime closedAt;
        private boolean overdue;

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public Long getRefId() {
            return refId;
        }

        public void setRefId(Long refId) {
            this.refId = refId;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public Long getCourseId() {
            return courseId;
        }

        public void setCourseId(Long courseId) {
            this.courseId = courseId;
        }

        public String getCourseName() {
            return courseName;
        }

        public void setCourseName(String courseName) {
            this.courseName = courseName;
        }

        public Long getChapterId() {
            return chapterId;
        }

        public void setChapterId(Long chapterId) {
            this.chapterId = chapterId;
        }

        public String getChapterTitle() {
            return chapterTitle;
        }

        public void setChapterTitle(String chapterTitle) {
            this.chapterTitle = chapterTitle;
        }

        public String getItemType() {
            return itemType;
        }

        public void setItemType(String itemType) {
            this.itemType = itemType;
        }

        public LocalDateTime getStartAt() {
            return startAt;
        }

        public void setStartAt(LocalDateTime startAt) {
            this.startAt = startAt;
        }

        public LocalDateTime getDueAt() {
            return dueAt;
        }

        public void setDueAt(LocalDateTime dueAt) {
            this.dueAt = dueAt;
        }

        public LocalDateTime getEndAt() {
            return endAt;
        }

        public void setEndAt(LocalDateTime endAt) {
            this.endAt = endAt;
        }

        public LocalDateTime getClosedAt() {
            return closedAt;
        }

        public void setClosedAt(LocalDateTime closedAt) {
            this.closedAt = closedAt;
        }

        public boolean isOverdue() {
            return overdue;
        }

        public void setOverdue(boolean overdue) {
            this.overdue = overdue;
        }
    }
}
