package com.aicourse.service.impl;

import com.aicourse.service.StudentLearningService;
import com.aicourse.service.component.student.StudentDashboardComponent;
import com.aicourse.service.component.student.StudentTodoComponent;
import com.aicourse.service.component.student.StudentVisualizationComponent;
import com.aicourse.vo.StudentTodosVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 学生端学习核心服务门面：驾驶舱/成绩/学情可视化职责委托给协作者组件。
 * <p>拆分自原 944 行单类（2026-08-29），组件位于 service.component 包，各组件只持有自己需要的依赖。</p>
 *
 * <p><b>V47（2026-12-05）</b>：章节任务点的完成态读写已统一到 V46 的
 * {@code chapter_item_progress}，旧 {@code task_completions} 写入链路（学生任务组件 /
 * 任务完成支持组件）与学习中心汇总组件随之下线。</p>
 */
@Service
public class StudentLearningServiceImpl implements StudentLearningService {

    private final StudentDashboardComponent dashboardComponent;
    private final StudentVisualizationComponent visualizationComponent;
    private final StudentTodoComponent todoComponent;

    @Autowired
    public StudentLearningServiceImpl(StudentDashboardComponent dashboardComponent,
                                      StudentVisualizationComponent visualizationComponent,
                                      StudentTodoComponent todoComponent) {
        this.dashboardComponent = dashboardComponent;
        this.visualizationComponent = visualizationComponent;
        this.todoComponent = todoComponent;
    }

    @Override
    public Map<String, Object> getStudentDashboard(Long userId) {
        return dashboardComponent.getStudentDashboard(userId);
    }

    @Override
    public Map<String, Object> getGrades(Long userId) {
        return dashboardComponent.getGrades(userId);
    }

    @Override
    public Map<String, Object> getVisualizationData(Long userId) {
        return visualizationComponent.getVisualizationData(userId);
    }

    @Override
    public StudentTodosVO getTodos(Long userId) {
        return todoComponent.collect(userId);
    }
}
