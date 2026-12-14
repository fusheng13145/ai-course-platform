package com.aicourse.learning.api;

import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.command.ChapterAnnotationSaveDTO;
import com.aicourse.course.model.command.ChapterItemProgressDTO;
import com.aicourse.course.model.command.ChapterQuizSubmitDTO;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.domain.chapter.ChapterLearningService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 学生章节学习接口（V46）：仅学生可用、当前用户取自登录态（不收客户端传入）、参数校验先于服务层。
 */
@WebMvcTest(StudentChapterLearningController.class)
class StudentChapterLearningControllerTest extends ControllerTestBase {

    @MockitoBean
    private ChapterLearningService learningService;

    @Test
    @DisplayName("GET /student/courses/{courseId}/outline - 学生取大纲：先校验可读，再对账，后取完成度")
    void outline_student() throws Exception {
        Map<String, Object> outline = Map.of("taskPointDone", 2, "taskPointTotal", 9);
        when(learningService.studentOutline(7L, 10L)).thenReturn(outline);

        mockMvc.perform(get("/student/courses/10/outline").with(withUser(7L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.taskPointDone").value(2))
                .andExpect(jsonPath("$.data.taskPointTotal").value(9));

        verify(learningService).assertStudentReadable(7L, 10L);
        verify(learningService).reconcile(10L);
        verify(learningService).studentOutline(7L, 10L);
    }

    @Test
    @DisplayName("GET /student/courses/{courseId}/outline - 不可读 403，且不触发对账写入")
    void outline_forbiddenSkipsReconcile() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "尚未加入该课程，无权查看课程章节"))
                .when(learningService).assertStudentReadable(7L, 10L);

        mockMvc.perform(get("/student/courses/10/outline").with(withUser(7L, "STUDENT")))
                .andExpect(status().isForbidden());

        verify(learningService, never()).reconcile(any());
        verify(learningService, never()).studentOutline(any(), any());
    }

    @Test
    @DisplayName("学生端点 - 未认证 401")
    void endpoints_unauthorized() throws Exception {
        mockMvc.perform(get("/student/courses/10/outline")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/student/courses/10/items/5/progress").contentType(MediaType.APPLICATION_JSON)
                .content("{\"dwellSeconds\":15}")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/student/courses/10/items/5/quiz")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/student/courses/10/items/5/quiz-submit").contentType(MediaType.APPLICATION_JSON)
                .content("{\"answers\":{}}")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/student/courses/10/items/5/quiz/attempts/901")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/student/courses/10/chapters/1/annotations")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/student/courses/10/items/5/annotations").contentType(MediaType.APPLICATION_JSON)
                .content("{\"quote\":\"重点\"}")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/student/courses/10/annotations/9")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("学生端点 - 教师与管理员一律 403，全部端点都不触达服务层")
    void endpoints_studentOnly() throws Exception {
        String progress = "{\"dwellSeconds\":15}";
        String submit = "{\"answers\":{\"101\":\"B\"}}";
        String annotation = "{\"quote\":\"重点\"}";
        for (var caller : List.of(withUser(7L, "TEACHER"), withSchoolAdmin(3L))) {
            mockMvc.perform(get("/student/courses/10/outline").with(caller))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/student/courses/10/items/5/progress")
                    .contentType(MediaType.APPLICATION_JSON).content(progress).with(caller))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/student/courses/10/items/5/quiz").with(caller))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/student/courses/10/items/5/quiz-submit")
                    .contentType(MediaType.APPLICATION_JSON).content(submit).with(caller))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/student/courses/10/items/5/quiz/attempts/901").with(caller))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/student/courses/10/chapters/1/annotations").with(caller))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/student/courses/10/items/5/annotations")
                    .contentType(MediaType.APPLICATION_JSON).content(annotation).with(caller))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/student/courses/10/annotations/9").with(caller))
                    .andExpect(status().isForbidden());
        }

        verify(learningService, never()).studentOutline(any(), any());
        verify(learningService, never()).reportProgress(any(), any(), any(), any());
        verify(learningService, never()).getQuiz(any(), any(), any());
        verify(learningService, never()).submitQuiz(any(), any(), any(), any());
        verify(learningService, never()).getQuizAttempt(any(), any(), any(), any());
        verify(learningService, never()).listAnnotations(any(), any(), any());
        verify(learningService, never()).addAnnotation(any(), any(), any(), any());
        verify(learningService, never()).deleteAnnotation(any(), any());
    }

    @Test
    @DisplayName("POST .../items/{itemId}/progress - 视频心跳透传，当前用户取自登录态")
    void reportProgress_videoHeartbeat() throws Exception {
        when(learningService.reportProgress(eq(7L), eq(10L), eq(5L), any()))
                .thenReturn(Map.of("completed", true));

        mockMvc.perform(post("/student/courses/10/items/5/progress")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"position\":95,\"totalDuration\":600,\"playbackSpeed\":1.5,\"ended\":false}")
                        .with(withUser(7L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completed").value(true));

        ArgumentCaptor<ChapterItemProgressDTO> captor = ArgumentCaptor.forClass(ChapterItemProgressDTO.class);
        verify(learningService).reportProgress(eq(7L), eq(10L), eq(5L), captor.capture());
        assertEquals(95, captor.getValue().getPosition());
        assertEquals(600, captor.getValue().getTotalDuration());
        assertEquals(1.5, captor.getValue().getPlaybackSpeed());
    }

    @Test
    @DisplayName("POST .../items/{itemId}/progress - 停留时长超单次上限 400")
    void reportProgress_rejectsOversizedDwell() throws Exception {
        mockMvc.perform(post("/student/courses/10/items/5/progress")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dwellSeconds\":700}")
                        .with(withUser(7L, "STUDENT")))
                .andExpect(status().isBadRequest());

        verify(learningService, never()).reportProgress(any(), any(), any(), any());
    }

    @Test
    @DisplayName("GET .../quiz 与 POST .../quiz-submit - 取题与提交判分")
    void quiz_getAndSubmit() throws Exception {
        when(learningService.getQuiz(7L, 10L, 5L)).thenReturn(Map.of("fullScore", 20));
        mockMvc.perform(get("/student/courses/10/items/5/quiz").with(withUser(7L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullScore").value(20));

        when(learningService.submitQuiz(eq(7L), eq(10L), eq(5L), any()))
                .thenReturn(Map.of("attemptCount", 1));
        mockMvc.perform(post("/student/courses/10/items/5/quiz-submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\":{\"101\":\"B\",\"102\":\"A,C\"},\"timeSpent\":42}")
                        .with(withUser(7L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptCount").value(1));

        ArgumentCaptor<ChapterQuizSubmitDTO> captor = ArgumentCaptor.forClass(ChapterQuizSubmitDTO.class);
        verify(learningService).submitQuiz(eq(7L), eq(10L), eq(5L), captor.capture());
        assertEquals("B", captor.getValue().getAnswers().get(101L));
        assertEquals("A,C", captor.getValue().getAnswers().get(102L));
        assertEquals(42, captor.getValue().getTimeSpent());
    }

    @Test
    @DisplayName("POST .../quiz-submit - 答案缺失 400（不接受空提交刷完成态）")
    void submitQuiz_rejectsMissingAnswers() throws Exception {
        mockMvc.perform(post("/student/courses/10/items/5/quiz-submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"timeSpent\":3}")
                        .with(withUser(7L, "STUDENT")))
                .andExpect(status().isBadRequest());

        verify(learningService, never()).submitQuiz(any(), any(), any(), any());
    }

    @Test
    @DisplayName("GET .../quiz/attempts/{attemptId} - 回看作答")
    void quizAttempt_get() throws Exception {
        when(learningService.getQuizAttempt(7L, 10L, 5L, 901L)).thenReturn(Map.of("totalScore", 18));
        mockMvc.perform(get("/student/courses/10/items/5/quiz/attempts/901").with(withUser(7L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalScore").value(18));
        verify(learningService).getQuizAttempt(7L, 10L, 5L, 901L);
    }

    @Test
    @DisplayName("annotations - 列表 / 新建 / 删除，本人身份取自登录态")
    void annotations_crud() throws Exception {
        when(learningService.listAnnotations(7L, 10L, 1L)).thenReturn(List.of(Map.of("id", 9L, "quote", "重点")));
        mockMvc.perform(get("/student/courses/10/chapters/1/annotations").with(withUser(7L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].quote").value("重点"));

        when(learningService.addAnnotation(eq(7L), eq(10L), eq(5L), any()))
                .thenReturn(Map.of("id", 9L));
        mockMvc.perform(post("/student/courses/10/items/5/annotations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quote\":\"重点段落\",\"prefix\":\"前文\",\"suffix\":\"后文\",\"note\":\"批注\",\"color\":\"green\"}")
                        .with(withUser(7L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(9));
        ArgumentCaptor<ChapterAnnotationSaveDTO> captor = ArgumentCaptor.forClass(ChapterAnnotationSaveDTO.class);
        verify(learningService).addAnnotation(eq(7L), eq(10L), eq(5L), captor.capture());
        assertEquals("重点段落", captor.getValue().getQuote());
        assertEquals("green", captor.getValue().getColor());

        mockMvc.perform(delete("/student/courses/10/annotations/9").with(withUser(7L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(learningService).deleteAnnotation(7L, 9L);
    }

    @Test
    @DisplayName("annotations - 原文为空或颜色不在可选范围 400")
    void annotations_validation() throws Exception {
        mockMvc.perform(post("/student/courses/10/items/5/annotations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quote\":\"  \"}")
                        .with(withUser(7L, "STUDENT")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/student/courses/10/items/5/annotations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quote\":\"重点\",\"color\":\"red\"}")
                        .with(withUser(7L, "STUDENT")))
                .andExpect(status().isBadRequest());

        verify(learningService, never()).addAnnotation(any(), any(), any(), any());
    }
}
