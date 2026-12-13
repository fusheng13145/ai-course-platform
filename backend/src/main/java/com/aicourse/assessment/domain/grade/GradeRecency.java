package com.aicourse.assessment.domain.grade;

import com.aicourse.assessment.model.ExamSession;
import com.aicourse.assessment.model.Submission;

/**
 * 「同一任务/试卷有多条记录时取最新一条」的新旧判定。
 *
 * <p>这是聚合口径里最容易写错的一段：批改时间/交卷时间可能缺失或相同，必须用 ID 兜底，
 * 否则同一任务重做会把历史成绩重复计入。抽成独立类是为了让三处聚合（作业、考试、分组任务）
 * 共用同一份判定，而不是各写一遍。</p>
 */
final class GradeRecency {

    private GradeRecency() {
    }

    /**
     * 提交新旧判定：已批改时间较晚者更新，缺失时按ID兜底。
     *
     * <p>包级可见而非 private：这是「同一任务多次提交只取最新一次」的核心语义，
     * 各时间组合（缺失、相同、早于、晚于）都值得直接钉住，靠聚合链路间接覆盖会漏分支。</p>
     */
    static boolean isLaterSubmission(Submission candidate, Submission current) {
        if (candidate.getGradedAt() == null) {
            return current.getGradedAt() == null
                    && candidate.getId() != null && current.getId() != null
                    && candidate.getId() > current.getId();
        }
        if (current.getGradedAt() == null) {
            return true;
        }
        if (candidate.getGradedAt().isAfter(current.getGradedAt())) {
            return true;
        }
        if (candidate.getGradedAt().isEqual(current.getGradedAt())) {
            return candidate.getId() != null && current.getId() != null
                    && candidate.getId() > current.getId();
        }
        return false;
    }

    /**
     * 会话新旧判定：交卷时间较晚者更新，缺失时按ID兜底。
     *
     * <p>包级可见而非 private：与 {@link #isLaterSubmission} 同理，「同一试卷多次作答只取最新一场」
     * 的各时间组合需要直接单测。</p>
     */
    static boolean isLaterSession(ExamSession candidate, ExamSession current) {
        if (candidate.getSubmitTime() == null) {
            return current.getSubmitTime() == null
                    && candidate.getId() != null && current.getId() != null
                    && candidate.getId() > current.getId();
        }
        if (current.getSubmitTime() == null) {
            return true;
        }
        if (candidate.getSubmitTime().isAfter(current.getSubmitTime())) {
            return true;
        }
        if (candidate.getSubmitTime().isEqual(current.getSubmitTime())) {
            return candidate.getId() != null && current.getId() != null
                    && candidate.getId() > current.getId();
        }
        return false;
    }
}
