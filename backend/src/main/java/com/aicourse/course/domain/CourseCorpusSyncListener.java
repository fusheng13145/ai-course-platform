package com.aicourse.course.domain;

import com.aicourse.storage.domain.ResourceLifecycleService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;

/**
 * 课程语料变更监听器（SC-05c）：事务提交后再重建/复查共享索引。
 *
 * <p>这里刻意吞掉异常：业务事务已经提交，索引同步失败不能反向把用户操作判成失败；
 * 失败会写日志，并由资源中心的生命周期检查接口暴露 stale 残留。</p>
 */
@Component
@Slf4j
public class CourseCorpusSyncListener {

    private final ResourceLifecycleService resourceLifecycleService;

    public CourseCorpusSyncListener(ResourceLifecycleService resourceLifecycleService) {
        this.resourceLifecycleService = resourceLifecycleService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCourseCorpusChanged(CourseCorpusChangedEvent event) {
        if (event == null || event.courseId() == null) {
            return;
        }
        try {
            Map<String, Object> result = resourceLifecycleService.reconcile(event.courseId());
            log.info("课程语料提交后同步: courseId={}, trigger={}, ragSync={}, stale={}",
                    event.courseId(), event.trigger(), result.get("ragSync"), result.get("stale"));
        } catch (RuntimeException e) {
            log.warn("课程语料提交后同步失败: courseId={}, trigger={}, error={}",
                    event.courseId(), event.trigger(), e.getMessage());
        }
    }
}
