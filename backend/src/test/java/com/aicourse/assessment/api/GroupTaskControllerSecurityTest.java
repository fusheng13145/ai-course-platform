package com.aicourse.assessment.api;

import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.assessment.domain.GroupTaskService;
import com.aicourse.assessment.model.GroupTaskVOs;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 分组任务控制器：教师管理面与学生提交面的角色边界。 */
@WebMvcTest(GroupTaskController.class)
class GroupTaskControllerSecurityTest extends ControllerTestBase {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private GroupTaskService groupTaskService;

    @Test
    void studentManageList_returns403() throws Exception {
        mvc.perform(get("/courses/10/group-tasks/manage").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void teacherManageList_returns200() throws Exception {
        when(groupTaskService.listForTeacher(eq(10L), any())).thenReturn(List.of());
        mvc.perform(get("/courses/10/group-tasks/manage").with(withUser(20L, "TEACHER")))
                .andExpect(status().isOk());
    }

    @Test
    void studentTaskList_returns200() throws Exception {
        when(groupTaskService.listForStudent(eq(10L), eq(2L), any())).thenReturn(List.of());
        mvc.perform(get("/courses/10/group-tasks").with(withUser(2L, "STUDENT")))
                .andExpect(status().isOk());
    }

    @Test
    void studentCreate_returns403() throws Exception {
        mvc.perform(post("/courses/10/group-tasks")
                        .with(withUser(2L, "STUDENT"))
                        .contentType("application/json")
                        .content("{\"title\":\"项目调研\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void teacherBoard_returns200() throws Exception {
        when(groupTaskService.board(eq(10L), eq(1L), any())).thenReturn(new GroupTaskVOs.BoardVO());
        mvc.perform(get("/courses/10/group-tasks/1/board").with(withUser(20L, "TEACHER")))
                .andExpect(status().isOk());
    }
}
