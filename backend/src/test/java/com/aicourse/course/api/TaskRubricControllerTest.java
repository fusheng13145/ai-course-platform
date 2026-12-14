package com.aicourse.course.api;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.course.model.Task;
import com.aicourse.course.model.TaskRubricCriterion;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.TaskRubricService;
import com.aicourse.course.domain.TaskService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 任务评分量规接口：教师配置、学生可读，越权与非法入参不得落到 service。 */
@WebMvcTest(TaskRubricController.class)
class TaskRubricControllerTest extends ControllerTestBase {

    @MockitoBean private TaskService taskService;
    @MockitoBean private TaskRubricService rubricService;
    @MockitoBean private CourseAccessControl accessControl;

    private Task task() {
        Task task = new Task();
        task.setId(7L);
        task.setCourseId(4178L);
        task.setMaxScore(new BigDecimal("100"));
        return task;
    }

    private TaskRubricCriterion criterion() {
        TaskRubricCriterion item = new TaskRubricCriterion();
        item.setId(1L);
        item.setTaskId(7L);
        item.setName("论点");
        item.setMaxScore(new BigDecimal("40"));
        return item;
    }

    @Test
    @DisplayName("GET /tasks/{id}/rubric - 学生可读，返回分项数组")
    void list_student_200() throws Exception {
        when(taskService.getById(7L)).thenReturn(task());
        when(rubricService.listByTask(7L)).thenReturn(List.of(criterion()));

        mockMvc.perform(get("/tasks/7/rubric").with(withUser(3L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("论点"))
                .andExpect(jsonPath("$.data[0].maxScore").value(40));
    }

    @Test
    @DisplayName("GET /tasks/{id}/rubric - 匿名 401，任务不存在 404")
    void list_anonymous_401_and_missing_404() throws Exception {
        mockMvc.perform(get("/tasks/7/rubric")).andExpect(status().isUnauthorized());

        when(taskService.getById(99L)).thenReturn(null);
        mockMvc.perform(get("/tasks/99/rubric").with(withUser(2L, "TEACHER")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("PUT /tasks/{id}/rubric - 教师保存，入参原样透传")
    void save_teacher_200() throws Exception {
        when(taskService.getById(7L)).thenReturn(task());
        when(rubricService.replace(eq(7L), any(), any())).thenReturn(List.of(criterion()));

        mockMvc.perform(put("/tasks/7/rubric")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"criteria\":[{\"name\":\"论点\",\"maxScore\":40,\"sortOrder\":0}]}")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("论点"));
        verify(rubricService).replace(eq(7L), any(), any());
    }

    @Test
    @DisplayName("PUT /tasks/{id}/rubric - 学生 403，缺名称 400，均不落 service")
    void save_student_403_and_invalid_400() throws Exception {
        mockMvc.perform(put("/tasks/7/rubric")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"criteria\":[{\"name\":\"论点\",\"maxScore\":40}]}")
                        .with(withUser(3L, "STUDENT")))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/tasks/7/rubric")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"criteria\":[{\"maxScore\":40}]}")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isBadRequest());
        verify(rubricService, never()).replace(any(), any(), any());
    }
}
