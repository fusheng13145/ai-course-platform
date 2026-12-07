package com.aicourse.service.component.grade;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 成绩自动汇总触发器：只在提交后跑、失败不外抛、无事务时立即跑。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GradeAutoRecalcComponentTest {

    @Mock private GradeSyncComponent gradeSyncComponent;
    @Mock private PlatformTransactionManager transactionManager;

    private GradeAutoRecalcComponent component;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        component = new GradeAutoRecalcComponent(gradeSyncComponent, transactionManager);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("无事务时立即重算该生该课")
    void recalcWithoutTransactionRunsImmediately() {
        component.recalcAfterCommit(11L, 4178L);
        verify(gradeSyncComponent).syncStudentCourse(11L, 4178L);
    }

    @Test
    @DisplayName("有事务时推迟到提交后执行，提交前不重算")
    void recalcWaitsForCommit() {
        TransactionSynchronizationManager.initSynchronization();

        component.recalcAfterCommit(11L, 4178L);
        verify(gradeSyncComponent, never()).syncStudentCourse(any(), any());

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(gradeSyncComponent).syncStudentCourse(11L, 4178L);
    }

    @Test
    @DisplayName("汇总抛异常只记日志，不把异常抛回业务调用方")
    void recalcSwallowsFailure() {
        doThrow(new IllegalStateException("db down")).when(gradeSyncComponent).syncStudentCourse(11L, 4178L);
        component.recalcAfterCommit(11L, 4178L);
        verify(gradeSyncComponent).syncStudentCourse(11L, 4178L);
    }

    @Test
    @DisplayName("参数缺失直接返回，不触发汇总")
    void recalcIgnoresNullArgs() {
        component.recalcAfterCommit(null, 4178L);
        component.recalcAfterCommit(11L, null);
        component.recalcCourseAfterCommit(null);
        verify(gradeSyncComponent, never()).syncStudentCourse(any(), any());
        verify(gradeSyncComponent, never()).syncCourse(any());
    }

    @Test
    @DisplayName("签到关闭后重算整门课")
    void recalcCourse() {
        component.recalcCourseAfterCommit(4178L);
        verify(gradeSyncComponent).syncCourse(4178L);
    }

    @Test
    @DisplayName("小组评分后按去重后的组员集合重算")
    void recalcStudents() {
        component.recalcStudentsAfterCommit(java.util.Arrays.asList(11L, 12L, 11L, null), 4178L);
        verify(gradeSyncComponent).syncStudentCourse(11L, 4178L);
        verify(gradeSyncComponent).syncStudentCourse(12L, 4178L);
    }

    @Test
    @DisplayName("学生集合为空或课程为空时不重算")
    void recalcStudentsIgnoresEmpty() {
        component.recalcStudentsAfterCommit(java.util.List.of(), 4178L);
        component.recalcStudentsAfterCommit(null, 4178L);
        component.recalcStudentsAfterCommit(java.util.List.of(11L), null);
        verify(gradeSyncComponent, never()).syncStudentCourse(any(), any());
    }
}
