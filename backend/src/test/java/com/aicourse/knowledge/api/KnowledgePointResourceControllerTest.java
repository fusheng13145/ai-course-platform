package com.aicourse.knowledge.api;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.knowledge.application.KnowledgePointResourceApplicationService;
import com.aicourse.knowledge.api.vo.KnowledgePointResourceBindVO;
import com.aicourse.storage.model.ResourceVOs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(KnowledgePointResourceController.class)
@DisplayName("KnowledgePointResourceController：点级资源挂接接口")
class KnowledgePointResourceControllerTest extends ControllerTestBase {

    @MockitoBean
    private KnowledgePointResourceApplicationService applicationService;

    @Test
    @DisplayName("学生可查询知识点资源")
    void list_allowsStudent() throws Exception {
        ResourceVOs.ResourceVO resource = new ResourceVOs.ResourceVO();
        resource.setId(11L);
        resource.setFileName("tcp.pdf");
        when(applicationService.list(eq(1L), any())).thenReturn(List.of(resource));

        mockMvc.perform(get("/knowledge/points/1/resources").with(withUser(4L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value(11))
                .andExpect(jsonPath("$.data[0].fileName").value("tcp.pdf"));
    }

    @Test
    @DisplayName("教师可批量绑定")
    void bind_allowsTeacher() throws Exception {
        KnowledgePointResourceBindVO result = new KnowledgePointResourceBindVO();
        result.setBound(2);
        result.setSkipped(1);
        when(applicationService.bind(eq(1L), any(), any())).thenReturn(result);

        mockMvc.perform(post("/knowledge/points/1/resources")
                        .with(withUser(2L, "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resourceIds\":[11,12,11]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bound").value(2))
                .andExpect(jsonPath("$.data.skipped").value(1));

        verify(applicationService).bind(eq(1L), any(), any());
    }

    @Test
    @DisplayName("学生不能绑定")
    void bind_rejectsStudent() throws Exception {
        mockMvc.perform(post("/knowledge/points/1/resources")
                        .with(withUser(4L, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resourceIds\":[11]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("空资源列表被 Bean Validation 拦下")
    void bind_rejectsEmptyList() throws Exception {
        mockMvc.perform(post("/knowledge/points/1/resources")
                        .with(withUser(2L, "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resourceIds\":[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("教师可解绑单个资源")
    void unbind_allowsTeacher() throws Exception {
        when(applicationService.unbind(eq(1L), eq(11L), any())).thenReturn(true);

        mockMvc.perform(delete("/knowledge/points/1/resources/11")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(true));
    }

    @Test
    @DisplayName("教师可批量解绑，返回实际删除条数")
    void unbindBatch_allowsTeacher() throws Exception {
        when(applicationService.unbindBatch(eq(1L), any(), any())).thenReturn(2);

        mockMvc.perform(post("/knowledge/points/1/resources/unbind")
                        .with(withUser(2L, "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resourceIds\":[11,12,13]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(2));

        verify(applicationService).unbindBatch(eq(1L), any(), any());
    }

    @Test
    @DisplayName("学生不能批量解绑")
    void unbindBatch_rejectsStudent() throws Exception {
        mockMvc.perform(post("/knowledge/points/1/resources/unbind")
                        .with(withUser(4L, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resourceIds\":[11]}"))
                .andExpect(status().isForbidden());
    }
}
