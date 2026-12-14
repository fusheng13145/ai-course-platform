package com.aicourse.identity.api;

import com.aicourse.identity.domain.UserService;
import com.aicourse.identity.model.User;
import com.aicourse.testsupport.ControllerTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TeacherDirectoryController 接口测试。 */
@WebMvcTest(TeacherDirectoryController.class)
class TeacherDirectoryControllerTest extends ControllerTestBase {

    @MockitoBean
    private UserService userService;

    @Test
    @DisplayName("GET /common/teachers - 教师返回 id/name/department/collegeId")
    void teachers_returnsDirectory() throws Exception {
        User teacher = new User();
        teacher.setId(7L);
        teacher.setUsername("t001");
        teacher.setFullName("张老师");
        teacher.setDepartment("计算机学院");
        teacher.setCollegeId(3L);
        when(userService.list(org.mockito.ArgumentMatchers.<Wrapper<User>>any())).thenReturn(List.of(teacher));

        mockMvc.perform(get("/common/teachers").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value(7))
                .andExpect(jsonPath("$.data[0].name").value("张老师"))
                .andExpect(jsonPath("$.data[0].department").value("计算机学院"))
                .andExpect(jsonPath("$.data[0].collegeId").value(3));
    }

    @Test
    @DisplayName("GET /common/teachers - 未登录返回 401")
    void teachers_unauthenticated_returns401() throws Exception {
        mockMvc.perform(get("/common/teachers"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(userService);
    }
}
