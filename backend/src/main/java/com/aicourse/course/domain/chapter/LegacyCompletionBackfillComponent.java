package com.aicourse.course.domain.chapter;

import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 历史完成态回填协作者：把旧表里的完成记录搬进 {@code chapter_item_progress}（V47）。
 *
 * <p><b>为什么迁移之外还要有运行时回填</b>：V46 的任务点（{@code chapter_items}）不是迁移建出来的，
 * 而是由 {@code ChapterItemReconcileComponent} 在<b>读取时</b>按章节旧正文／资料／作业归属补建的
 * （规则只此一份，迁移不复制一遍）。因此 V47 迁移执行的那一刻，一门课程可能还没有任何任务点，
 * 那门课的历史完成态就搬不过来——迁移后再第一次对账出任务点时，必须补搬一次，否则旧完成态
 * 永远迁不过来。</p>
 *
 * <p>三条回填语句与迁移 {@code V47__unify_completion_state.sql} 是同一套映射规则的
 * 课程范围版本，幂等；单条失败只记日志、不影响其余两条，更不影响对账本身。</p>
 */
@Component
public class LegacyCompletionBackfillComponent {

    private static final Logger log = LoggerFactory.getLogger(LegacyCompletionBackfillComponent.class);

    private final ChapterItemProgressMapper progressMapper;

    public LegacyCompletionBackfillComponent(ChapterItemProgressMapper progressMapper) {
        this.progressMapper = progressMapper;
    }

    /**
     * 把某门课程的历史完成态回填进 {@code chapter_item_progress}。
     *
     * @param courseId 课程ID
     * @return 本次实际影响到的行数（三条语句之和）
     */
    public int backfillForCourse(Long courseId) {
        if (courseId == null) {
            return 0;
        }
        int total = 0;
        total += run("task_completions", courseId, () -> progressMapper.backfillFromTaskCompletions(courseId));
        total += run("learning_records", courseId, () -> progressMapper.backfillFromLearningRecords(courseId));
        total += run("submissions", courseId, () -> progressMapper.backfillFromSubmissions(courseId));
        if (total > 0) {
            log.info("历史完成态已回填到 chapter_item_progress: courseId={}, rows={}", courseId, total);
        }
        return total;
    }

    /** 单条回填语句的执行包装：失败只记日志，不让一条语句拖垮整个回填。 */
    private int run(String source, Long courseId, java.util.function.IntSupplier action) {
        try {
            return action.getAsInt();
        } catch (RuntimeException e) {
            log.warn("历史完成态回填失败（已跳过该来源）: source={}, courseId={}, err={}",
                    source, courseId, e.getMessage());
            return 0;
        }
    }
}
