package com.aicourse.course.api;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.command.ChapterItemReorderDTO;
import com.aicourse.course.model.command.ChapterItemSaveDTO;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.chapter.ChapterLearningService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.model.ChapterItemCompletionDetailVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 章节任务点接口（V46）：读写分角色、鉴权先于对账、写端点仅教师可用（管理员只读矩阵）。
 */
@WebMvcTest(ChapterItemController.class)
class ChapterItemControllerTest extends ControllerTestBase {

    @MockitoBean
    private ChapterLearningService learningService;
    @MockitoBean
    private CourseChapterService chapterService;
    @MockitoBean
    private CourseAccessControl courseAccessControl;

    private CourseChapter chapter(Long id, Long courseId, boolean published) {
        CourseChapter chapter = new CourseChapter();
        chapter.setId(id);
        chapter.setCourseId(courseId);
        chapter.setTitle("第一章");
        chapter.setIsPublished(published);
        when(chapterService.getById(id)).thenReturn(chapter);
        return chapter;
    }

    @Test
    @DisplayName("GET /chapters/course/{courseId}/outline - 教师取大纲：先鉴权、再对账、后取数")
    void teacherOutline_delegatesInOrder() throws Exception {
        Map<String, Object> outline = Map.of("courseId", 10L, "taskPointTotal", 3);
        when(learningService.teacherOutline(10L)).thenReturn(outline);

        mockMvc.perform(get("/chapters/course/10/outline").with(withUser(7L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.taskPointTotal").value(3));

        verify(courseAccessControl).assertCanManageCourse(eq(10L), any());
        verify(learningService).reconcile(10L);
        verify(learningService).teacherOutline(10L);
    }

    @Test
    @DisplayName("GET /chapters/course/{courseId}/outline - 未认证 401")
    void teacherOutline_unauthorized() throws Exception {
        mockMvc.perform(get("/chapters/course/10/outline"))
                .andExpect(status().isUnauthorized());
        verify(learningService, never()).reconcile(any());
    }

    @Test
    @DisplayName("GET /chapters/course/{courseId}/outline - 无管理权限 403，且不得触发对账写入")
    void teacherOutline_forbiddenSkipsReconcile() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作该课程"))
                .when(courseAccessControl).assertCanManageCourse(eq(10L), any());

        mockMvc.perform(get("/chapters/course/10/outline").with(withUser(7L, "TEACHER")))
                .andExpect(status().isForbidden());

        verify(learningService, never()).reconcile(any());
        verify(learningService, never()).teacherOutline(any());
    }

    @Test
    @DisplayName("GET /chapters/{chapterId}/items - 学生：校验可读后取已发布章节的任务点与本人进度")
    void chapterItems_student() throws Exception {
        chapter(1L, 10L, true);
        when(courseAccessControl.isStudent(any())).thenReturn(true);
        Map<String, Object> payload = Map.of("chapterId", 1L, "nextChapterId", 2L);
        when(learningService.chapterItems(1L, true, 7L)).thenReturn(payload);

        mockMvc.perform(get("/chapters/1/items").with(withUser(7L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextChapterId").value(2));

        verify(learningService).assertStudentReadable(7L, 10L);
        verify(learningService).chapterItems(1L, true, 7L);
        verify(courseAccessControl, never()).assertCanReadCourse(any(), any());
    }

    @Test
    @DisplayName("GET /chapters/{chapterId}/items - 学生访问未发布章节 403，不返回任何任务点")
    void chapterItems_studentUnpublishedChapter() throws Exception {
        chapter(1L, 10L, false);
        when(courseAccessControl.isStudent(any())).thenReturn(true);

        mockMvc.perform(get("/chapters/1/items").with(withUser(7L, "STUDENT")))
                .andExpect(status().isForbidden());

        verify(learningService, never()).chapterItems(any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("GET /chapters/{chapterId}/items - 学生不可读该课程时 403，不返回任何任务点")
    void chapterItems_studentNotReadable() throws Exception {
        chapter(1L, 10L, true);
        when(courseAccessControl.isStudent(any())).thenReturn(true);
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "尚未加入该课程，无权查看课程章节"))
                .when(learningService).assertStudentReadable(7L, 10L);

        mockMvc.perform(get("/chapters/1/items").with(withUser(7L, "STUDENT")))
                .andExpect(status().isForbidden());

        verify(learningService, never()).chapterItems(any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("GET /chapters/{chapterId}/items - 教师 / 管理员：取全量任务点（不带学生进度）")
    void chapterItems_teacher() throws Exception {
        chapter(1L, 10L, true);
        when(courseAccessControl.isStudent(any())).thenReturn(false);
        when(learningService.chapterItems(1L, false, null)).thenReturn(Map.of("studentCount", 5));

        mockMvc.perform(get("/chapters/1/items").with(withUser(7L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.studentCount").value(5));

        verify(courseAccessControl).assertCanReadCourse(eq(10L), any());
        verify(learningService).chapterItems(1L, false, null);
    }

    @Test
    @DisplayName("GET /chapters/{chapterId}/items - 章节不存在 404")
    void chapterItems_chapterMissing() throws Exception {
        when(chapterService.getById(99L)).thenReturn(null);

        mockMvc.perform(get("/chapters/99/items").with(withUser(7L, "TEACHER")))
                .andExpect(status().isNotFound());

        verify(learningService, never()).reconcile(any());
    }

    @Test
    @DisplayName("POST /chapters/{chapterId}/items - 教师新增任务点，载荷原样交给服务层")
    void createItem_teacher() throws Exception {
        Map<String, Object> created = Map.of("id", 88L, "itemType", "QUIZ");
        when(learningService.createItem(eq(1L), any(), any())).thenReturn(created);

        mockMvc.perform(post("/chapters/1/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemType\":\"QUIZ\",\"title\":\"第一章测验\",\"questionIds\":[11,12],"
                                + "\"questionScores\":{\"11\":10,\"12\":5},\"maxAttempts\":2}")
                        .with(withUser(7L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(88));

        ArgumentCaptor<ChapterItemSaveDTO> captor = ArgumentCaptor.forClass(ChapterItemSaveDTO.class);
        verify(learningService).createItem(eq(1L), captor.capture(), any());
        assertEquals("QUIZ", captor.getValue().getItemType());
        assertEquals(List.of(11L, 12L), captor.getValue().getQuestionIds());
        assertEquals(2, captor.getValue().getMaxAttempts());
        assertEquals(10, captor.getValue().getQuestionScores().get(11L).intValue());
    }

    @Test
    @DisplayName("POST /chapters/{chapterId}/items - 学生 403，管理员同样 403（教学写面不含 ADMIN）")
    void writeEndpoints_teacherOnly() throws Exception {
        String body = "{\"itemType\":\"PAGE\",\"title\":\"图文\"}";
        mockMvc.perform(post("/chapters/1/items").contentType(MediaType.APPLICATION_JSON).content(body)
                        .with(withUser(7L, "STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/chapters/1/items").contentType(MediaType.APPLICATION_JSON).content(body)
                        .with(withSchoolAdmin(3L)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/chapters/items/88").contentType(MediaType.APPLICATION_JSON).content(body)
                        .with(withSchoolAdmin(3L)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/chapters/items/88").with(withSchoolAdmin(3L)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/chapters/1/items/reorder").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderList\":[{\"id\":88,\"orderIndex\":0}]}")
                        .with(withSchoolAdmin(3L)))
                .andExpect(status().isForbidden());

        verify(learningService, never()).createItem(any(), any(), any());
        verify(learningService, never()).updateItem(any(), any(), any());
        verify(learningService, never()).deleteItem(any(), any());
        verify(learningService, never()).reorderItems(any(), any(), any());
    }

    @Test
    @DisplayName("PUT /chapters/items/{itemId} - 教师修改任务点")
    void updateItem_teacher() throws Exception {
        Map<String, Object> updated = new LinkedHashMap<>();
        updated.put("id", 88L);
        when(learningService.updateItem(eq(88L), any(), any())).thenReturn(updated);

        mockMvc.perform(put("/chapters/items/88")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemType\":\"VIDEO\",\"resourceId\":55,\"requiredValue\":90,\"isTaskPoint\":true}")
                        .with(withUser(7L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(88));

        ArgumentCaptor<ChapterItemSaveDTO> captor = ArgumentCaptor.forClass(ChapterItemSaveDTO.class);
        verify(learningService).updateItem(eq(88L), captor.capture(), any());
        assertEquals("VIDEO", captor.getValue().getItemType());
        assertEquals(55L, captor.getValue().getResourceId());
        assertEquals(90, captor.getValue().getRequiredValue());
    }

    @Test
    @DisplayName("DELETE /chapters/items/{itemId} - 教师删除任务点")
    void deleteItem_teacher() throws Exception {
        mockMvc.perform(delete("/chapters/items/88").with(withUser(7L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(learningService).deleteItem(eq(88L), any());
    }

    @Test
    @DisplayName("PUT /chapters/{chapterId}/items/reorder - 教师调整章内排序")
    void reorderItems_teacher() throws Exception {
        mockMvc.perform(put("/chapters/1/items/reorder")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderList\":[{\"id\":88,\"orderIndex\":0},{\"id\":89,\"orderIndex\":1}]}")
                        .with(withUser(7L, "TEACHER")))
                .andExpect(status().isOk());

        ArgumentCaptor<ChapterItemReorderDTO> captor = ArgumentCaptor.forClass(ChapterItemReorderDTO.class);
        verify(learningService).reorderItems(eq(1L), captor.capture(), any());
        assertEquals(2, captor.getValue().getOrderList().size());
        assertEquals(89L, captor.getValue().getOrderList().get(1).getId());
        assertEquals(1, captor.getValue().getOrderList().get(1).getOrderIndex());
    }

    @Test
    @DisplayName("写端点参数校验 - 类型为空 400、排序列表为空 400，均不触达服务层")
    void validationRejectsBeforeService() throws Exception {
        mockMvc.perform(post("/chapters/1/items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"缺类型\"}")
                        .with(withUser(7L, "TEACHER")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/chapters/1/items/reorder").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderList\":[]}")
                        .with(withUser(7L, "TEACHER")))
                .andExpect(status().isBadRequest());

        verify(learningService, never()).createItem(any(), any(), any());
        verify(learningService, never()).reorderItems(any(), any(), any());
    }

    @Test
    @DisplayName("GET /chapter-items/{itemId}/completion-detail - 状态筛选透传，学生 403 不到服务层")
    void completionDetail_delegatesAndGuards() throws Exception {
        ChapterItemCompletionDetailVO detail = new ChapterItemCompletionDetailVO(
                2, 1, 0,
                List.of(new ChapterItemCompletionDetailVO.Row(1L, "2422107001", "张三",
                        "COMPLETED", 620, java.time.LocalDateTime.of(2026, 12, 10, 9, 30),
                        java.time.LocalDateTime.of(2026, 12, 10, 9, 30))));
        when(learningService.completionDetail(eq(501L), eq("COMPLETED"), any())).thenReturn(detail);

        mockMvc.perform(get("/chapter-items/501/completion-detail").param("status", "COMPLETED")
                        .with(withUser(7L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.studentCount").value(2))
                .andExpect(jsonPath("$.data.completedCount").value(1))
                .andExpect(jsonPath("$.data.rows[0].studentNo").value("2422107001"))
                .andExpect(jsonPath("$.data.rows[0].effectiveSeconds").value(620));

        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作该课程"))
                .when(learningService).completionDetail(eq(501L), any(), any());
        mockMvc.perform(get("/chapter-items/501/completion-detail").with(withUser(8L, "STUDENT")))
                .andExpect(status().isForbidden());
        verify(learningService).completionDetail(eq(501L), eq("COMPLETED"), any());
    }

    @Test
    @DisplayName("GET /chapter-items/{itemId}/completion-detail/export - UTF-8 BOM、中文表头与空时间单元格")
    void exportCompletionDetail_writesCsvWithBom() throws Exception {
        ChapterItemCompletionDetailVO detail = new ChapterItemCompletionDetailVO(
                2, 1, 0,
                List.of(new ChapterItemCompletionDetailVO.Row(1L, "2422107001", "张三",
                                "COMPLETED", 620, java.time.LocalDateTime.of(2026, 12, 10, 9, 30),
                                java.time.LocalDateTime.of(2026, 12, 10, 9, 30)),
                        new ChapterItemCompletionDetailVO.Row(2L, "2422107002", "李四",
                                "NOT_STARTED", 0, null, null)));
        when(learningService.completionDetail(eq(501L), eq(null), any())).thenReturn(detail);

        byte[] body = mockMvc.perform(get("/chapter-items/501/completion-detail/export")
                        .with(withUser(7L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("text/csv")))
                .andReturn().getResponse().getContentAsByteArray();

        String csv = new String(body, java.nio.charset.StandardCharsets.UTF_8);
        assertEquals('\uFEFF', csv.charAt(0));
        assertTrue(csv.contains("学号,姓名,状态,有效秒,最近学习时间,完成时间"));
        assertTrue(csv.contains("\"2422107001\",\"张三\",已完成,620,2026-12-10 09:30,2026-12-10 09:30"));
        assertTrue(csv.contains("\"2422107002\",\"李四\",未开始,0,,\n"));
    }

    @Test
    @DisplayName("写端点未认证 401")
    void writeEndpoints_unauthorized() throws Exception {
        mockMvc.perform(post("/chapters/1/items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemType\":\"PAGE\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/chapters/items/88").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemType\":\"PAGE\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/chapters/items/88"))
                .andExpect(status().isUnauthorized());
    }
}
