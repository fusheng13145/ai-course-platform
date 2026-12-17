package com.aicourse.course.domain;

import java.util.List;

/**
 * 课程语料事件的持久化流传输抽象（D-02）。
 */
public interface CourseCorpusStreamTransport {

    record Message(String recordId, Long courseId, String trigger) {
    }

    /** 写入持久化流；返回 false 表示当前传输不可用，调用方应回退。 */
    boolean publish(Long courseId, String trigger);

    /** 拉取待处理消息（不自动 ack，由消费者处理成功后确认）。 */
    List<Message> poll();

    void ack(String recordId);
}