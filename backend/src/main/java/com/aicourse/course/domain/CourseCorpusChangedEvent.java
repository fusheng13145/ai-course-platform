package com.aicourse.course.domain;

/**
 * 课程语料变更事件（SC-05c）。
 *
 * <p>章节发布状态/正文/层级变化、资源审核处置后，课程共享索引需要重建。
 * 事件在业务事务内发布，由监听器在事务提交后执行，避免“索引先变、数据库回滚”的
 * 不可逆分叉；没有事务时监听器按 fallback 立即执行。</p>
 *
 * @param courseId 受影响的课程；为空时监听器直接忽略
 * @param trigger  触发来源，仅用于日志与排查
 */
public record CourseCorpusChangedEvent(Long courseId, String trigger) {
}
