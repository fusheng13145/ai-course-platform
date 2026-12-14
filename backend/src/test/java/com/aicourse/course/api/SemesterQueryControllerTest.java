package com.aicourse.course.api;

import com.aicourse.course.api.vo.SemesterVO;
import com.aicourse.course.domain.SemesterService;
import com.aicourse.course.model.Semester;
import com.aicourse.testsupport.ControllerTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** SemesterQueryController 接口测试。 */
@WebMvcTest(SemesterQueryController.class)
class SemesterQueryControllerTest extends ControllerTestBase {

    @MockitoBean
    private SemesterService semesterService;

    @Test
    @DisplayName("GET /common/semester/active - 返回 ACTIVE 学期")
    void activeSemester_returnsActive() throws Exception {
        Semester s = new Semester();
        s.setId(1L); s.setName("2026-2027-1"); s.setStatus("ACTIVE");
        s.setStartDate(LocalDate.of(2026, 9, 1)); s.setEndDate(LocalDate.of(2027, 1, 31));
        when(semesterService.listByStatus("ACTIVE")).thenReturn(List.of(s));

        mockMvc.perform(get("/common/semester/active").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(jsonPath("$.data.name").value("2026-2027-1"));
    }

    @Test
    @DisplayName("GET /common/semesters - 未登录返回 401")
    void semesters_unauthenticated_returns401() throws Exception {
        mockMvc.perform(get("/common/semesters"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(semesterService);
    }
}
