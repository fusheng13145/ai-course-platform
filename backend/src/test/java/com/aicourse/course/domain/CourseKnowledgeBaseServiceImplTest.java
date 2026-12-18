package com.aicourse.course.domain;

import com.aicourse.course.domain.CourseKnowledgeBaseServiceImpl;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.storage.model.Resource;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.ai.domain.RAGService;
import com.aicourse.storage.domain.ResourceService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 课程知识库编排服务单元测试。
 * <p>
 * 覆盖四条主路径：
 * <ol>
 *   <li>{@code rag.enabled=false} → 只枚举不写入（mode=LOCAL，绝不调用引擎，不误导为「已入库」）；</li>
 *   <li>引擎可用 → 幂等写入（同名比对正文：相同跳过、不同覆盖）+ 重建索引（mode=ENGINE）；</li>
 *   <li>引擎不可用（列表/写入/建索引任一返回 503）→ mode=UNAVAILABLE + code=503（失败可见，不静默）；</li>
 *   <li>课程不存在 → 抛 {@code BusinessException(404)}；课程无可入库资料 → total=0 且不触碰引擎。</li>
 * </ol>
 * 说明：断言用 {@code LambdaQueryWrapper} 桩匹配（MyBatis-Plus 的列名解析是惰性的，
 * 单测中构造 wrapper 不会触发 TableInfo 解析），因此无需启动 Spring 上下文。
 */
class CourseKnowledgeBaseServiceImplTest {

    private static final ObjectMapper OM = new ObjectMapper();

    private final RAGService ragService = mock(RAGService.class);
    private final CourseService courseService = mock(CourseService.class);
    private final CourseChapterService courseChapterService = mock(CourseChapterService.class);
    private final ResourceService resourceService = mock(ResourceService.class);
    private final com.aicourse.course.domain.CourseCorpusVersionService corpusVersionService =
            mock(com.aicourse.course.domain.CourseCorpusVersionService.class);
    private final com.aicourse.enrollment.domain.CourseEnrollmentService enrollmentService =
            mock(com.aicourse.enrollment.domain.CourseEnrollmentService.class);

    private CourseKnowledgeBaseServiceImpl service(boolean ragEnabled) {
        return new CourseKnowledgeBaseServiceImpl(
                ragEnabled, ragService, courseService, courseChapterService, resourceService,
                corpusVersionService, enrollmentService);
    }

    // ---------- 1. 引擎未启用 ----------

    @Test
    @DisplayName("rag.enabled=false：枚举课程资料但不写入引擎，mode=LOCAL")
    void disabled_enumerates_without_writing() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());

        JsonNode node = read(service(false).buildFromCourse(1L));

        assertEquals("LOCAL", node.get("mode").asText());
        assertEquals(3, node.get("total").asInt());
        assertEquals(0, node.get("added").asInt());
        assertEquals(0, node.get("skipped").asInt());
        assertEquals(3, node.get("documents").size());
        assertEquals("[课程简介] 数据结构", node.get("documents").get(0).get("name").asText());
        assertEquals("[章节] 第一章 线性表", node.get("documents").get(1).get("name").asText());
        assertEquals("章节", node.get("documents").get(1).get("source").asText());
        assertEquals("[资源] 讲义.pdf", node.get("documents").get(2).get("name").asText());
        assertEquals("资源", node.get("documents").get(2).get("source").asText());
        assertTrue(node.get("note").asText().contains("rag.enabled=false"));
        assertNull(node.get("code"));

        verify(ragService, never()).addDocument(anyLong(), anyString(), anyString());
        verify(ragService, never()).listDocuments(any());
        verify(ragService, never()).buildIndex(anyLong());
    }

    @Test
    @DisplayName("未发布章节不进入共享知识库（SC-03 阴性对照）")
    void unpublished_chapter_not_indexed() throws Exception {
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                chapter(11L, "第一章 线性表", "顺序表与链表的实现", 1, true),
                chapter(12L, "第二章 栈（备课草稿）", "教师尚未发布的备课内容", 2, false)));
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        JsonNode node = read(service(false).buildFromCourse(1L));

        assertEquals(2, node.get("total").asInt());
        List<String> names = new java.util.ArrayList<>();
        node.get("documents").forEach(d -> names.add(d.get("name").asText()));
        assertTrue(names.contains("[章节] 第一章 线性表"));
        assertFalse(names.contains("[章节] 第二章 栈（备课草稿）"));
        assertTrue(names.stream().noneMatch(n -> n.contains("备课草稿")));
    }

    @Test
    @DisplayName("父章节未发布时，子章节自身发布也不进入共享索引（SC-05c 阴性对照）")
    void child_chapter_under_unpublished_parent_not_indexed() throws Exception {
        CourseChapter parent = chapter(11L, "第一章 线性表", "顺序表与链表", 1, false);
        CourseChapter child = chapter(12L, "1.1 顺序表", "顺序表实现", 2, true);
        child.setParentId(11L);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(parent, child));
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        JsonNode node = read(service(false).buildFromCourse(1L));

        assertEquals(1, node.get("total").asInt(), "只剩课程简介；父章节隐藏会连带隐藏子章节正文");
        assertEquals("[课程简介] 数据结构", node.get("documents").get(0).get("name").asText());
    }

    @Test
    @DisplayName("根章节 parentId=0 仍按已发布处理并进入共享索引")
    void root_chapter_with_zero_parent_is_indexed() throws Exception {
        CourseChapter root = chapter(11L, "第一章 线性表", "顺序表与链表", 1, true);
        root.setParentId(0L);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(root));
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        JsonNode node = read(service(false).buildFromCourse(1L));

        assertEquals(2, node.get("total").asInt(), "课程简介 + 根章节");
        assertEquals("[章节] 第一章 线性表", node.get("documents").get(1).get("name").asText());
    }

    @Test
    @DisplayName("父章节缺失（脏数据）时子章节不进入共享索引，避免悬空挂接泄漏")
    void orphan_chapter_not_indexed() throws Exception {
        CourseChapter orphan = chapter(12L, "1.1 顺序表", "顺序表实现", 2, true);
        orphan.setParentId(99L);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(orphan));
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        JsonNode node = read(service(false).buildFromCourse(1L));

        assertEquals(1, node.get("total").asInt(), "只剩课程简介；悬空父章节按不可见处理");
    }

    @Test
    @DisplayName("章节父子环引用不进入共享索引，递归不会死循环")
    void cyclic_chapter_not_indexed() throws Exception {
        CourseChapter a = chapter(11L, "A", "A 正文", 1, true);
        CourseChapter b = chapter(12L, "B", "B 正文", 2, true);
        a.setParentId(12L);
        b.setParentId(11L);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(a, b));
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        JsonNode node = read(service(false).buildFromCourse(1L));

        assertEquals(1, node.get("total").asInt(), "只剩课程简介；环引用双方均按不可见处理");
    }

    @Test
    @DisplayName("已发布章节标题为空时不写入空文档")
    void blank_chapter_title_skipped() throws Exception {
        CourseChapter blank = chapter(11L, " ", "有正文但无标题", 1, true);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(blank));
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        JsonNode node = read(service(false).buildFromCourse(1L));

        assertEquals(1, node.get("total").asInt(), "只有课程简介；无标题章节不生成空文档");
    }

    @Test
    @DisplayName("资源 chapterId=0 视为未绑定章节，不因根章节约定被误排除")
    void resource_with_zero_chapter_id_treated_as_unbound() throws Exception {
        CourseChapter chapter = chapter(11L, "第一章 线性表", "顺序表", 1, true);
        Resource resource = resource(21L, "讲义.pdf", "第一章讲义", Resource.MODERATION_NORMAL);
        resource.setChapterId(0L);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(chapter));
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(resource));

        JsonNode node = read(service(false).buildFromCourse(1L));

        assertEquals(3, node.get("total").asInt(), "课程简介 + 章节 + 未绑定章节资源");
        assertEquals("[资源] 讲义.pdf", node.get("documents").get(2).get("name").asText());
    }

    @Test
    @DisplayName("绑定未发布章节的资源不进入共享索引；绑定有效章节的资源保留")
    void resource_bound_to_unpublished_chapter_not_indexed() throws Exception {
        CourseChapter draft = chapter(12L, "第二章 栈（草稿）", "备课中", 2, false);
        CourseChapter published = chapter(13L, "第三章 队列", "队列实现", 3, true);
        Resource draftResource = resource(21L, "栈练习.pdf", "草稿章节附件", Resource.MODERATION_NORMAL);
        draftResource.setChapterId(12L);
        Resource publishedResource = resource(22L, "队列练习.pdf", "已发布章节附件", Resource.MODERATION_NORMAL);
        publishedResource.setChapterId(13L);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(draft, published));
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(draftResource, publishedResource));

        JsonNode node = read(service(false).buildFromCourse(1L));

        List<String> names = new java.util.ArrayList<>();
        node.get("documents").forEach(d -> names.add(d.get("name").asText()));
        assertEquals(3, node.get("total").asInt(), "课程简介 + 已发布章节 + 已发布章节资源");
        assertTrue(names.contains("[章节] 第三章 队列"));
        assertTrue(names.contains("[资源] 队列练习.pdf"));
        assertFalse(names.contains("[章节] 第二章 栈（草稿）"));
        assertFalse(names.contains("[资源] 栈练习.pdf"));
    }

    @Test
    @DisplayName("仅课程成员可见的资源仍进入知识库（visibleToAll 不是教师私有开关）")
    void course_member_only_resource_still_indexed() throws Exception {
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        Resource memberOnly = resource(21L, "讲义.pdf", "第一章讲义", Resource.MODERATION_NORMAL);
        memberOnly.setVisibleToAll(false);
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(memberOnly));

        JsonNode node = read(service(false).buildFromCourse(1L));

        assertEquals(2, node.get("total").asInt());
        assertEquals("[资源] 讲义.pdf", node.get("documents").get(1).get("name").asText());
    }

    @Test
    @DisplayName("课程无可入库资料：total=0 且完全不触碰引擎")
    void empty_candidates_skip_engine() throws Exception {
        Course empty = new Course();
        empty.setId(7L);
        empty.setName("空课程");
        when(courseService.getById(7L)).thenReturn(empty);
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        JsonNode node = read(service(false).buildFromCourse(7L));

        assertEquals(0, node.get("total").asInt());
        assertEquals("LOCAL", node.get("mode").asText());
        assertTrue(node.get("note").asText().contains("暂无可入库资料"));
        verifyNoInteractions(ragService);
    }

    // ---------- 2. 引擎可用 ----------

    @Test
    @DisplayName("引擎可用：写入全部资料并重建索引，mode=ENGINE")
    void enabled_writes_documents_and_builds_index() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        when(ragService.listDocuments(1L)).thenReturn("{\"documents\":[]}");
        when(ragService.addDocument(eq(1L), anyString(), anyString()))
                .thenReturn("{\"id\":1,\"documentName\":\"x\",\"mode\":\"ENGINE\"}");
        when(ragService.buildIndex(1L)).thenReturn("{\"success\":true,\"indexedChunks\":9}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals("ENGINE", node.get("mode").asText());
        assertEquals(3, node.get("total").asInt());
        assertEquals(3, node.get("added").asInt());
        assertEquals(0, node.get("skipped").asInt());
        assertEquals(9, node.get("indexedChunks").asInt());
        assertNull(node.get("code"));
        assertEquals(16, node.get("corpusVersion").asText().length());
        assertFalse(node.get("corpusVersionStored").asBoolean());

        verify(ragService, times(3)).addDocument(eq(1L), anyString(), anyString());
        verify(ragService, times(1)).buildIndex(1L);
        verify(corpusVersionService).recordVersion(eq(1L),
                argThat(v -> v != null && v.length() == 16), eq(3));
    }

    @Test
    @DisplayName("引擎可用：知识库已存在的文档按文档名幂等跳过")
    void enabled_skips_existing_documents() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        when(ragService.listDocuments(1L))
                .thenReturn("{\"documents\":[{\"documentName\":\"[章节] 第一章 线性表\"}]}");
        when(ragService.addDocument(eq(1L), anyString(), anyString()))
                .thenReturn("{\"id\":1,\"documentName\":\"x\",\"mode\":\"ENGINE\"}");
        when(ragService.buildIndex(1L)).thenReturn("{\"success\":true,\"indexedChunks\":4}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals("ENGINE", node.get("mode").asText());
        assertEquals(2, node.get("added").asInt());
        assertEquals(1, node.get("skipped").asInt());

        verify(ragService, times(2)).addDocument(eq(1L), anyString(), anyString());
    }

    @Test
    @DisplayName("未发布章节的旧文档从知识库移除，并重建索引（SC-03 清理）")
    void stale_unpublished_document_is_removed() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        when(ragService.listDocuments(1L)).thenReturn(
                "{\"documents\":["
                        + "{\"id\":1,\"documentName\":\"[课程简介] 数据结构\",\"content\":\"数据结构\\n本课程讲授线性表、树与图\"},"
                        + "{\"id\":2,\"documentName\":\"[章节] 第一章 线性表\",\"content\":\"第一章 线性表\\n顺序表与链表的实现\"},"
                        + "{\"id\":3,\"documentName\":\"[资源] 讲义.pdf\",\"content\":\"讲义.pdf\\n第一章讲义\"},"
                        + "{\"id\":6,\"documentName\":\"[章节] 第二章 栈（备课草稿）\",\"content\":\"教师尚未发布的备课内容\"},"
                        + "{\"id\":7,\"documentName\":\"[教师手写] 保留\",\"content\":\"非本服务托管文档\"}"
                        + "]}");
        when(ragService.deleteDocument(6L)).thenReturn("{\"id\":6,\"mode\":\"ENGINE\"}");
        when(ragService.buildIndex(1L)).thenReturn("{\"success\":true,\"indexedChunks\":4}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals("ENGINE", node.get("mode").asText());
        assertEquals(1, node.get("removed").asInt());
        assertEquals(0, node.get("added").asInt());
        assertEquals(3, node.get("skipped").asInt());
        verify(ragService).deleteDocument(6L);
        verify(ragService, never()).deleteDocument(7L);
        verify(ragService).buildIndex(1L);
    }

    @Test
    @DisplayName("旧文档删除失败：整批判 UNAVAILABLE，不继续写入也不重建索引")
    void stale_document_delete_failure_fails_closed() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        when(ragService.listDocuments(1L)).thenReturn(
                "{\"documents\":[{\"id\":6,\"documentName\":\"[章节] 第二章 栈（备课草稿）\","
                        + "\"content\":\"教师尚未发布的备课内容\"}]}");
        when(ragService.deleteDocument(6L)).thenReturn("{\"error\":\"引擎未接入\",\"code\":503}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals("UNAVAILABLE", node.get("mode").asText());
        assertEquals(503, node.get("code").asInt());
        assertTrue(node.get("note").asText().contains("未能从知识库移除"));
        verify(ragService, never()).addDocument(anyLong(), anyString(), anyString());
        verify(ragService, never()).buildIndex(anyLong());
    }

    @Test
    @DisplayName("同名且正文相同：跳过后不调用 updateDocument（幂等不变更）")
    void same_name_same_content_skips_without_update() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        // 正文与 collectDocuments 生成的 "[章节] 第一章 线性表" 完全一致
        when(ragService.listDocuments(1L)).thenReturn(
                "{\"documents\":[{\"id\":5,\"documentName\":\"[章节] 第一章 线性表\","
                        + "\"content\":\"第一章 线性表\\n顺序表与链表的实现\"}]}");
        when(ragService.addDocument(eq(1L), anyString(), anyString()))
                .thenReturn("{\"id\":1,\"documentName\":\"x\",\"mode\":\"ENGINE\"}");
        when(ragService.buildIndex(1L)).thenReturn("{\"success\":true,\"indexedChunks\":6}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals(2, node.get("added").asInt());
        assertEquals(0, node.get("updated").asInt());
        assertEquals(1, node.get("skipped").asInt());
        verify(ragService, never()).updateDocument(anyLong(), anyString());
    }

    @Test
    @DisplayName("同名但正文不同：走 updateDocument 覆盖，并重建索引")
    void same_name_changed_content_updates_and_rebuilds_index() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        when(ragService.listDocuments(1L)).thenReturn(
                "{\"documents\":[{\"id\":5,\"documentName\":\"[章节] 第一章 线性表\","
                        + "\"content\":\"第一章 线性表\\n旧版正文\"}]}");
        when(ragService.addDocument(eq(1L), anyString(), anyString()))
                .thenReturn("{\"id\":1,\"documentName\":\"x\",\"mode\":\"ENGINE\"}");
        when(ragService.updateDocument(eq(5L), anyString()))
                .thenReturn("{\"id\":5,\"documentName\":\"[章节] 第一章 线性表\",\"mode\":\"ENGINE\"}");
        when(ragService.buildIndex(1L)).thenReturn("{\"success\":true,\"indexedChunks\":7}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals(2, node.get("added").asInt());
        assertEquals(1, node.get("updated").asInt());
        assertEquals(0, node.get("skipped").asInt());
        verify(ragService).updateDocument(5L, "第一章 线性表\n顺序表与链表的实现");
        // 即便 added>0，也必须为"仅更新"的场景重建索引——这里一并断言索引被调用
        verify(ragService).buildIndex(1L);
    }

    @Test
    @DisplayName("只有更新、无新增：仍必须重建索引（否则检索继续命中旧文本）")
    void updated_only_still_rebuilds_index() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        // 三篇都已存在，其中章节正文有变更
        when(ragService.listDocuments(1L)).thenReturn(
                "{\"documents\":["
                        + "{\"id\":1,\"documentName\":\"[课程简介] 数据结构\",\"content\":\"数据结构\\n本课程讲授线性表、树与图\"},"
                        + "{\"id\":2,\"documentName\":\"[章节] 第一章 线性表\",\"content\":\"第一章 线性表\\n旧版正文\"},"
                        + "{\"id\":3,\"documentName\":\"[资源] 讲义.pdf\",\"content\":\"讲义.pdf\\n第一章讲义\"}"
                        + "]}");
        when(ragService.updateDocument(eq(2L), anyString()))
                .thenReturn("{\"id\":2,\"documentName\":\"[章节] 第一章 线性表\",\"mode\":\"ENGINE\"}");
        when(ragService.buildIndex(1L)).thenReturn("{\"success\":true,\"indexedChunks\":9}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals(0, node.get("added").asInt());
        assertEquals(1, node.get("updated").asInt());
        assertEquals(2, node.get("skipped").asInt());
        verify(ragService, never()).addDocument(anyLong(), anyString(), anyString());
        verify(ragService).buildIndex(1L);
    }

    @Test
    @DisplayName("已有文档未返回正文：保守跳过，绝不误覆盖")
    void missing_content_falls_back_to_skip() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        when(ragService.listDocuments(1L))
                .thenReturn("{\"documents\":[{\"id\":5,\"documentName\":\"[章节] 第一章 线性表\"}]}");
        when(ragService.addDocument(eq(1L), anyString(), anyString()))
                .thenReturn("{\"id\":1,\"documentName\":\"x\",\"mode\":\"ENGINE\"}");
        when(ragService.buildIndex(1L)).thenReturn("{\"success\":true,\"indexedChunks\":4}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals(2, node.get("added").asInt());
        assertEquals(0, node.get("updated").asInt());
        assertEquals(1, node.get("skipped").asInt());
        verify(ragService, never()).updateDocument(anyLong(), anyString());
    }

    // ---------- 3. 引擎不可用 ----------

    @Test
    @DisplayName("读已有文档列表即 503：mode=UNAVAILABLE 且不发起任何写入")
    void unavailable_when_list_documents_fails() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        when(ragService.listDocuments(1L)).thenReturn("{\"error\":\"引擎未接入\",\"code\":503}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals("UNAVAILABLE", node.get("mode").asText());
        assertEquals(503, node.get("code").asInt());
        assertEquals(0, node.get("added").asInt());
        assertNotNull(node.get("error"));
        assertEquals(3, node.get("total").asInt());

        verify(ragService, never()).addDocument(anyLong(), anyString(), anyString());
        verify(ragService, never()).buildIndex(anyLong());
    }

    @Test
    @DisplayName("写入阶段 503：mode=UNAVAILABLE、added=0，且不重建索引")
    void unavailable_when_add_document_fails() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        when(ragService.listDocuments(1L)).thenReturn("{\"documents\":[]}");
        when(ragService.addDocument(eq(1L), anyString(), anyString()))
                .thenReturn("{\"error\":\"引擎未接入\",\"code\":503}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals("UNAVAILABLE", node.get("mode").asText());
        assertEquals(503, node.get("code").asInt());
        assertEquals(0, node.get("added").asInt());
        assertTrue(node.get("note").asText().contains("未能写入"));

        verify(ragService, never()).buildIndex(anyLong());
    }

    @Test
    @DisplayName("索引阶段 503：文档已写入但 mode=UNAVAILABLE，note 如实说明索引未重建")
    void unavailable_when_build_index_fails() throws Exception {
        stubCourseWithChapterAndResource();
        when(courseService.getById(1L)).thenReturn(course());
        when(ragService.listDocuments(1L)).thenReturn("{\"documents\":[]}");
        when(ragService.addDocument(eq(1L), anyString(), anyString()))
                .thenReturn("{\"id\":1,\"mode\":\"ENGINE\"}");
        when(ragService.buildIndex(1L)).thenReturn("{\"error\":\"引擎未接入\",\"code\":503}");

        JsonNode node = read(service(true).buildFromCourse(1L));

        assertEquals("UNAVAILABLE", node.get("mode").asText());
        assertEquals(3, node.get("added").asInt());
        assertTrue(node.get("note").asText().contains("索引"));
    }

    // ---------- 4. 入参边界 ----------

    @Test
    @DisplayName("课程不存在：抛 BusinessException(404)")
    void course_not_found_throws_404() {
        when(courseService.getById(99L)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service(false).buildFromCourse(99L));
        assertEquals(404, ex.getCode());
    }

    @Test
    @DisplayName("courseId 为 null：同样抛 BusinessException(404)，不触碰引擎")
    void null_course_id_throws_404() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service(false).buildFromCourse(null));
        assertEquals(404, ex.getCode());
        verifyNoInteractions(ragService);
    }

    // ---------- 语料生命周期检查（SC-05a） ----------

    @Test
    @DisplayName("生命周期检查：已下线资源仍在索引时列入 stale，教师手写文档列入 unmanaged")
    void inspectLifecycle_flagsStaleHiddenResource() throws Exception {
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                chapter(11L, "第一章 线性表", "顺序表", 1, true),
                chapter(12L, "第二章 栈（未发布）", "备课草稿", 2, false)));
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                resource(21L, "讲义.pdf", "正常讲义", Resource.MODERATION_NORMAL),
                resource(22L, "旧版讲义.pdf", "已隐藏", Resource.MODERATION_HIDDEN)));
        when(ragService.listDocuments(1L)).thenReturn("{\"documents\":["
                + "{\"id\":91,\"documentName\":\"[资源] 旧版讲义.pdf\"},"
                + "{\"id\":92,\"documentName\":\"[章节] 第二章 栈（未发布）\"},"
                + "{\"id\":93,\"documentName\":\"教师手写补充\"}]}");

        JsonNode node = read(service(true).inspectLifecycle(1L));

        assertEquals("ENGINE", node.get("mode").asText());
        assertEquals(3, node.get("totalCandidates").asInt(), "隐藏资源与未发布章节都不得进入候选集");
        assertEquals(2, node.get("stale").size());
        List<String> staleNames = new java.util.ArrayList<>();
        node.get("stale").forEach(s -> staleNames.add(s.get("name").asText()));
        assertTrue(staleNames.contains("[资源] 旧版讲义.pdf"));
        assertTrue(staleNames.contains("[章节] 第二章 栈（未发布）"));
        assertEquals(1, node.get("unmanaged").size());
        assertTrue(node.get("note").asText().contains("重建知识库"));
        verify(ragService, never()).addDocument(anyLong(), anyString(), anyString());
        verify(ragService, never()).deleteDocument(any());
        verify(ragService, never()).buildIndex(anyLong());
    }

    @Test
    @DisplayName("生命周期检查：ARCHIVED/OFFLINE 资源不进候选集，仍在索引时列入 stale")
    void inspectLifecycle_archivedAndOfflineExcluded() throws Exception {
        Resource archived = resource(31L, "归档讲义.pdf", "旧学期", Resource.MODERATION_NORMAL);
        archived.setLifecycleStatus(Resource.LIFECYCLE_ARCHIVED);
        Resource offline = resource(32L, "下线讲义.pdf", "已下线", Resource.MODERATION_NORMAL);
        offline.setLifecycleStatus(Resource.LIFECYCLE_OFFLINE);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                resource(33L, "现行讲义.pdf", "现行", Resource.MODERATION_NORMAL), archived, offline));
        when(ragService.listDocuments(1L)).thenReturn("{\"documents\":["
                + "{\"id\":91,\"documentName\":\"[资源] 归档讲义.pdf\"},"
                + "{\"id\":92,\"documentName\":\"[资源] 下线讲义.pdf\"}]}");

        JsonNode node = read(service(true).inspectLifecycle(1L));

        assertEquals(2, node.get("totalCandidates").asInt(), "课程简介 + 1 篇 PUBLISHED 资源");
        assertEquals(2, node.get("stale").size());
        assertTrue(node.get("note").asText().contains("重建知识库"));
    }

    @Test
    @DisplayName("生命周期检查：课程级教材正文单列 courseLevelDocuments，不混进 stale/unmanaged")
    void inspectLifecycle_listsCourseLevelDocumentsSeparately() throws Exception {
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(ragService.listDocuments(1L)).thenReturn("{\"documents\":["
                + "{\"id\":41,\"documentName\":\"计算机网络（第8版）第1章 概述\",\"content\":\""
                + "x".repeat(1200) + "\"},"
                + "{\"id\":166,\"documentName\":\"[章节] 第1章 概述\",\"content\":\"第1章 概述概述\"}]}");

        JsonNode node = read(service(true).inspectLifecycle(1L));

        assertEquals(1, node.get("courseLevelDocuments").size());
        assertEquals("计算机网络（第8版）第1章 概述",
                node.get("courseLevelDocuments").get(0).get("name").asText());
        assertEquals(1, node.get("stale").size(), "结构派生名但不在候选集 → 判 stale（重建时清理）");
        assertEquals("[章节] 第1章 概述", node.get("stale").get(0).get("name").asText());
        assertEquals(0, node.get("unmanaged").size(), "课程级正文已单列，不应再算 unmanaged");
    }

    @Test
    @DisplayName("生命周期检查：引擎不可用返回 UNAVAILABLE/503，不猜测索引状态")
    void inspectLifecycle_engineUnavailable() throws Exception {
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(ragService.listDocuments(1L)).thenReturn(null);

        JsonNode node = read(service(true).inspectLifecycle(1L));

        assertEquals("UNAVAILABLE", node.get("mode").asText());
        assertEquals(503, node.get("code").asInt());
        assertTrue(node.get("note").asText().contains("无法判断"));
    }

    // ---------- 夹具 ----------

    @Test
    @DisplayName("学生可召回文档：班级级资源只保留本班与未限定班级的资源")
    void studentVisibleNames_filterByTeachingClass() {
        com.aicourse.enrollment.model.CourseEnrollment enrollment = new com.aicourse.enrollment.model.CourseEnrollment();
        enrollment.setStudentId(7L);
        enrollment.setCourseId(1L);
        enrollment.setTeachingClassId(5L);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(enrollmentService.getOne(any(LambdaQueryWrapper.class))).thenReturn(enrollment);
        Resource common = resource(21L, "公共讲义.pdf", "全体", Resource.MODERATION_NORMAL);
        Resource own = resource(22L, "本班讲义.pdf", "本班", Resource.MODERATION_NORMAL);
        own.setTeachingClassId(5L);
        Resource other = resource(23L, "他班讲义.pdf", "他班", Resource.MODERATION_NORMAL);
        other.setTeachingClassId(6L);
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(common, own, other));

        var names = service(false).studentVisibleDocumentNames(1L, 7L);

        assertTrue(names.contains("[课程简介] 数据结构"));
        assertTrue(names.contains("[资源] 公共讲义.pdf"));
        assertTrue(names.contains("[资源] 本班讲义.pdf"));
        assertFalse(names.contains("[资源] 他班讲义.pdf"));
    }

    @Test
    @DisplayName("学生可召回文档：课程级知识库正文（教材）可见，占位文档与班级级资源名不进白名单")
    void studentVisibleNames_includeCourseLevelKnowledgeBaseDocs() {
        com.aicourse.enrollment.model.CourseEnrollment enrollment = new com.aicourse.enrollment.model.CourseEnrollment();
        enrollment.setStudentId(7L);
        enrollment.setCourseId(1L);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(enrollmentService.getOne(any(LambdaQueryWrapper.class))).thenReturn(enrollment);
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        // 引擎里同时存在：教材正文（长）、章节占位（短）、他班资源说明（长但属班级级）
        when(ragService.listDocuments(1L)).thenReturn("{\"documents\":["
                + "{\"id\":41,\"documentName\":\"计算机网络（第8版）第1章 概述\",\"content\":\""
                + "x".repeat(1200) + "\"},"
                + "{\"id\":166,\"documentName\":\"[章节] 第1章 概述\",\"content\":\"第1章 概述概述\"},"
                + "{\"id\":200,\"documentName\":\"[资源] 他班讲义.pdf\",\"content\":\""
                + "y".repeat(300) + "\"}]}");

        var names = service(false).studentVisibleDocumentNames(1L, 7L);

        assertTrue(names.contains("计算机网络（第8版）第1章 概述"), "教材正文必须可召回");
        assertFalse(names.contains("[章节] 第1章 概述"), "占位短文档不进白名单");
        assertFalse(names.contains("[资源] 他班讲义.pdf"), "班级级资源边界不得被放宽");
    }

    @Test
    @DisplayName("学生可召回文档：引擎不可用时退回结构候选集，不放行未知文档")
    void studentVisibleNames_engineUnavailableFallsBackToStructural() {
        com.aicourse.enrollment.model.CourseEnrollment enrollment = new com.aicourse.enrollment.model.CourseEnrollment();
        enrollment.setStudentId(7L);
        enrollment.setCourseId(1L);
        when(courseService.getById(1L)).thenReturn(course());
        when(courseChapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(enrollmentService.getOne(any(LambdaQueryWrapper.class))).thenReturn(enrollment);
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(ragService.listDocuments(1L)).thenReturn("{\"code\":503,\"mode\":\"UNAVAILABLE\"}");

        var names = service(false).studentVisibleDocumentNames(1L, 7L);

        assertTrue(names.contains("[课程简介] 数据结构"));
        assertEquals(1, names.size());
    }

    @Test
    @DisplayName("学生可召回文档：无有效选课返回空集合，不因课程存在而放行")
    void studentVisibleNames_noEnrollmentIsEmpty() {
        when(courseService.getById(1L)).thenReturn(course());
        when(enrollmentService.getOne(any(LambdaQueryWrapper.class))).thenReturn(null);

        assertTrue(service(false).studentVisibleDocumentNames(1L, 7L).isEmpty());
    }

    private void stubCourseWithChapterAndResource() {
        when(courseChapterService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(chapter(11L, "第一章 线性表", "顺序表与链表的实现", 1)));
        when(resourceService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(resource(21L, "讲义.pdf", "第一章讲义", Resource.MODERATION_NORMAL)));
    }

    private Course course() {
        Course c = new Course();
        c.setId(1L);
        c.setName("数据结构");
        c.setDescription("本课程讲授线性表、树与图");
        return c;
    }

    private CourseChapter chapter(Long id, String title, String content, Integer orderIndex) {
        return chapter(id, title, content, orderIndex, true);
    }

    private CourseChapter chapter(Long id, String title, String content, Integer orderIndex, boolean published) {
        CourseChapter chapter = new CourseChapter();
        chapter.setId(id);
        chapter.setCourseId(1L);
        chapter.setTitle(title);
        chapter.setContent(content);
        chapter.setOrderIndex(orderIndex);
        chapter.setIsPublished(published);
        return chapter;
    }

    private Resource resource(Long id, String fileName, String description, String moderationStatus) {
        Resource resource = new Resource();
        resource.setId(id);
        resource.setCourseId(1L);
        resource.setFileName(fileName);
        resource.setDescription(description);
        resource.setModerationStatus(moderationStatus);
        resource.setLifecycleStatus(Resource.LIFECYCLE_PUBLISHED);
        resource.setVisibleToAll(true);
        return resource;
    }

    private JsonNode read(String raw) throws Exception {
        return OM.readTree(raw);
    }
}
