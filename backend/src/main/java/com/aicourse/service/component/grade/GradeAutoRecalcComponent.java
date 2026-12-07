package com.aicourse.service.component.grade;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;

/**
 * 成绩自动汇总的事件触发器。
 *
 * <p>此前成绩的自动维度只能靠教师在成绩页点「重新汇总」，学生交了章节测验、签了到、
 * 看完任务点，成绩单仍是旧值。这里把「数据源变了」的事件接上汇总，但坚持三条边界：</p>
 * <ol>
 *   <li><b>不拖累业务事务</b>：汇总在<b>业务提交之后</b>才跑（{@link TransactionSynchronization#afterCommit()}），
 *       且跑在独立事务里；汇总失败只记日志，绝不把已经成功的提交/签到回滚。</li>
 *   <li><b>看得见新数据</b>：若在业务事务内直接开新事务，读不到未提交的作答/进度行，
 *       会把旧值写进成绩；afterCommit 保证了可见性。</li>
 *   <li><b>口径只此一份</b>：聚合规则仍在 {@link GradeSyncComponent}，这里只负责「何时触发」。</li>
 * </ol>
 */
@Slf4j
@Component
public class GradeAutoRecalcComponent {

    private final GradeSyncComponent gradeSyncComponent;
    private final TransactionTemplate transactionTemplate;

    public GradeAutoRecalcComponent(GradeSyncComponent gradeSyncComponent,
                                    PlatformTransactionManager transactionManager) {
        this.gradeSyncComponent = gradeSyncComponent;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 事件入口：本事务提交后重算「某学生某课程」的自动维度。
     * 无活动事务时立即执行。
     */
    public void recalcAfterCommit(Long studentId, Long courseId) {
        if (studentId == null || courseId == null) {
            return;
        }
        runAfterCommit(() -> runQuietly(() -> gradeSyncComponent.syncStudentCourse(studentId, courseId),
                "student=" + studentId + ", course=" + courseId));
    }

    /** 事件入口：本事务提交后重算整门课的自动维度（如签到关闭，影响全班出勤率）。 */
    public void recalcCourseAfterCommit(Long courseId) {
        if (courseId == null) {
            return;
        }
        runAfterCommit(() -> runQuietly(() -> gradeSyncComponent.syncCourse(courseId),
                "course=" + courseId));
    }

    /**
     * 事件入口：本事务提交后重算指定学生集合（如小组评分，只影响该组成员）。
     * 一次事务内完成整组重算，避免按人开事务把大组评分放大成多次提交。
     */
    public void recalcStudentsAfterCommit(List<Long> studentIds, Long courseId) {
        if (studentIds == null || studentIds.isEmpty() || courseId == null) {
            return;
        }
        List<Long> ids = studentIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return;
        }
        runAfterCommit(() -> runQuietly(() -> {
            for (Long studentId : ids) {
                gradeSyncComponent.syncStudentCourse(studentId, courseId);
            }
        }, "course=" + courseId + ", students=" + ids.size()));
    }

    private void runAfterCommit(Runnable task) {
        // 有事务同步上下文即视为「正处在业务事务里」：推迟到提交后。
        // 只看 actualTransactionActive 会漏掉编程式/只读事务的边界，导致在提交前读旧值。
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
            return;
        }
        task.run();
    }

    private void runQuietly(Runnable task, String target) {
        long started = System.currentTimeMillis();
        try {
            transactionTemplate.executeWithoutResult(status -> task.run());
        } catch (RuntimeException e) {
            // 成绩是派生读数：汇总失败不能反向影响签到/作答/学习进度本身
            log.warn("成绩自动汇总失败（不影响本次业务）: {} err={}", target, e.getMessage());
            return;
        }
        long cost = System.currentTimeMillis() - started;
        if (cost > 1000) {
            log.info("成绩自动汇总耗时 {}ms: {}", cost, target);
        }
    }
}
