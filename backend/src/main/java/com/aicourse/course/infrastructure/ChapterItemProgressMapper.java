package com.aicourse.course.infrastructure;

import com.aicourse.course.model.ChapterItemProgress;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * ChapterItemProgress 数据访问 Mapper 接口（章节任务点学习进度）。
 *
 * <p>除继承 MyBatis-Plus {@code BaseMapper} 的常规读写外，另提供三条<b>历史完成态回填</b>语句
 * （V47）：把旧表 {@code task_completions} / {@code learning_records} / {@code submissions} 里的
 * 完成记录搬进本表。回填一律走 {@code INSERT ... ON DUPLICATE KEY UPDATE}，幂等、可重复执行，
 * 且不会把已完成改回未完成。</p>
 *
 * <p><b>与迁移脚本的关系</b>：{@code V47__unify_completion_state.sql} 是同一套映射规则的一次性
 * 全量快照；本文件三条语句是同一规则在<b>单门课程</b>范围内的增量版本（任务点由对账补建后
 * 补搬）。二者必须同步修改——映射规则只此一份。</p>
 */
@Mapper
public interface ChapterItemProgressMapper extends BaseMapper<ChapterItemProgress> {

    /**
     * 回填 A：旧完成表 {@code task_completions}（completed = 1）→ 作业型任务点。
     *
     * <p>映射：{@code task_completions.task_id = chapter_items.task_id}（唯一键 uk_chapter_items_task）。
     * 视频／文档型任务点没有 task_id，旧表里的 VIDEO/DOC/READING 行无映射，不参与回填。</p>
     */
    @Insert("""
            INSERT INTO chapter_item_progress
                (student_id, course_id, chapter_id, item_id, watched_seconds, last_position, total_duration,
                 dwell_seconds, completed, completed_at, created_at, updated_at)
            SELECT tc.student_id,
                   ci.course_id,
                   ci.chapter_id,
                   ci.id,
                   COALESCE(tc.watched_duration, 0),
                   COALESCE(tc.last_position, 0),
                   COALESCE(tc.total_duration, 0),
                   0,
                   1,
                   COALESCE(tc.completed_at, tc.updated_at, tc.created_at, CURRENT_TIMESTAMP),
                   COALESCE(tc.created_at, CURRENT_TIMESTAMP),
                   COALESCE(tc.updated_at, CURRENT_TIMESTAMP)
            FROM task_completions tc
            JOIN users u ON u.id = tc.student_id
            JOIN chapter_items ci ON ci.task_id = tc.task_id
            WHERE tc.completed = 1
              AND ci.course_id = #{courseId}
            ON DUPLICATE KEY UPDATE
                chapter_item_progress.completed = 1,
                chapter_item_progress.completed_at =
                    COALESCE(chapter_item_progress.completed_at, VALUES(completed_at)),
                chapter_item_progress.watched_seconds =
                    GREATEST(chapter_item_progress.watched_seconds, VALUES(watched_seconds)),
                chapter_item_progress.last_position =
                    GREATEST(chapter_item_progress.last_position, VALUES(last_position)),
                chapter_item_progress.total_duration =
                    GREATEST(chapter_item_progress.total_duration, VALUES(total_duration)),
                chapter_item_progress.updated_at = VALUES(updated_at)
            """)
    int backfillFromTaskCompletions(@Param("courseId") Long courseId);

    /**
     * 回填 B：学习记录 {@code learning_records}（action_type = 'complete'）→ 该章节的 PAGE 型任务点。
     *
     * <p>映射：{@code learning_records.chapter_id = chapter_items.chapter_id} 且任务点为 PAGE 型。
     * 章节还没有 PAGE 任务点时无映射（V46 的任务点由对账按章节旧正文补建）。</p>
     */
    @Insert("""
            INSERT INTO chapter_item_progress
                (student_id, course_id, chapter_id, item_id, watched_seconds, last_position, total_duration,
                 dwell_seconds, completed, completed_at, created_at, updated_at)
            SELECT lr.user_id,
                   ci.course_id,
                   ci.chapter_id,
                   ci.id,
                   0,
                   0,
                   0,
                   COALESCE(lr.duration, 0),
                   1,
                   COALESCE(lr.created_at, CURRENT_TIMESTAMP),
                   COALESCE(lr.created_at, CURRENT_TIMESTAMP),
                   COALESCE(lr.created_at, CURRENT_TIMESTAMP)
            FROM learning_records lr
            JOIN users u ON u.id = lr.user_id
            JOIN chapter_items ci
              ON ci.chapter_id = lr.chapter_id
             AND ci.item_type = 'PAGE'
             AND ci.is_published = 1
            WHERE lr.action_type = 'complete'
              AND lr.chapter_id IS NOT NULL
              AND ci.course_id = #{courseId}
            ON DUPLICATE KEY UPDATE
                chapter_item_progress.completed = 1,
                chapter_item_progress.completed_at =
                    COALESCE(chapter_item_progress.completed_at, VALUES(completed_at)),
                chapter_item_progress.dwell_seconds =
                    GREATEST(chapter_item_progress.dwell_seconds, VALUES(dwell_seconds)),
                chapter_item_progress.updated_at = VALUES(updated_at)
            """)
    int backfillFromLearningRecords(@Param("courseId") Long courseId);

    /**
     * 回填 C：作业提交记录 {@code submissions}（非草稿）→ 作业型任务点。
     *
     * <p>作业型任务点「提交即完成」，不搬提交记录会让历史作业完成态在新表里凭空消失。</p>
     */
    @Insert("""
            INSERT INTO chapter_item_progress
                (student_id, course_id, chapter_id, item_id, watched_seconds, last_position, total_duration,
                 dwell_seconds, completed, completed_at, created_at, updated_at)
            SELECT s.student_id,
                   ci.course_id,
                   ci.chapter_id,
                   ci.id,
                   0,
                   0,
                   0,
                   0,
                   1,
                   COALESCE(s.submitted_at, s.created_at, CURRENT_TIMESTAMP),
                   COALESCE(s.created_at, CURRENT_TIMESTAMP),
                   COALESCE(s.updated_at, s.created_at, CURRENT_TIMESTAMP)
            FROM submissions s
            JOIN users u ON u.id = s.student_id
            JOIN chapter_items ci ON ci.task_id = s.task_id
            WHERE s.status <> 'DRAFT'
              AND ci.course_id = #{courseId}
            ON DUPLICATE KEY UPDATE
                chapter_item_progress.completed = 1,
                chapter_item_progress.completed_at =
                    COALESCE(chapter_item_progress.completed_at, VALUES(completed_at)),
                chapter_item_progress.updated_at = VALUES(updated_at)
            """)
    int backfillFromSubmissions(@Param("courseId") Long courseId);
}
