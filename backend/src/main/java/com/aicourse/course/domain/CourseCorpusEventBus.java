package com.aicourse.course.domain;

/**
 * 课程语料变更事件总线（D-02）：默认投递到 Redis Stream，Redis 不可用时回退本地事件。
 */
public interface CourseCorpusEventBus {

    void publish(Long courseId, String trigger);
}