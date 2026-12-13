package com.aicourse.course.api;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.course.domain.CourseGroupService;
import com.aicourse.course.model.CourseGroupVOs;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 课程分组控制器：角色边界与路由装配。 */
@WebMvcTest(CourseGroupController.class)
class CourseGroupControllerSecurityTest extends ControllerTestBase {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CourseGroupService courseGroupService;

    @Test
    void studentBoard_returns403() throws Exception {
        mvc.perform(get("/courses/10/groups/board").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void teacherBoard_returns200() throws Exception {
        when(courseGroupService.board(eq(10L), any())).thenReturn(new CourseGroupVOs.BoardVO());
        mvc.perform(get("/courses/10/groups/board").with(withUser(20L, "TEACHER")))
                .andExpect(status().isOk());
    }

    @Test
    void studentMine_returns200() throws Exception {
        when(courseGroupService.mine(eq(10L), eq(2L), any())).thenReturn(null);
        mvc.perform(get("/courses/10/groups/mine").with(withUser(2L, "STUDENT")))
                .andExpect(status().isOk());
    }

    @Test
    void studentCreate_returns403() throws Exception {
        mvc.perform(post("/courses/10/groups")
                        .with(withUser(2L, "STUDENT"))
                        .contentType("application/json")
                        .content("{\"name\":\"第1组\"}"))
                .andExpect(status().isForbidden());
    }
}
