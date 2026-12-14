package com.aicourse.application.knowledge;

import com.aicourse.knowledge.api.dto.KnowledgeExtractionApplyDTO;
import com.aicourse.knowledge.model.ChapterKnowledgePoint;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.knowledge.model.KnowledgePointRelation;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.knowledge.domain.ChapterKnowledgePointService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.knowledge.domain.KnowledgePointRelationService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.knowledge.api.vo.KnowledgeExtractionPreviewVO;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeExtractionApplicationServiceTest {

    private static final Long COURSE = 4178L;

    @Mock private KnowledgePointService knowledgePointService;
    @Mock private KnowledgePointRelationService relationService;
    @Mock private ChapterKnowledgePointService chapterKnowledgePointService;
    @Mock private CourseChapterService courseChapterService;

    private KnowledgeExtractionApplicationService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeExtractionApplicationService(knowledgePointService, relationService,
                chapterKnowledgePointService, courseChapterService);
    }

    @Test
    @DisplayName("预览只读：标记既有节点/无效关系/重复关系，不调用任何写方法")
    void previewMarksCandidatesWithoutWriting() {
        KnowledgePoint existing = point(1L, "网络协议");
        KnowledgePoint existingTarget = point(2L, "分层模型");
        when(knowledgePointService.list(any(Wrapper.class)))
                .thenReturn(List.of(existing, existingTarget));
        KnowledgePointRelation duplicate = new KnowledgePointRelation();
        duplicate.setSourceId(1L);
        duplicate.setTargetId(2L);
        duplicate.setRelationType("PREREQUISITE");
        when(relationService.list(any(Wrapper.class))).thenReturn(List.of(duplicate));

        String json = """
                {"nodes":[
                  {"name":"网络协议","content":"旧说明","type":"CONCEPT"},
                  {"name":"封装","content":"新说明","type":"CONCEPT"},
                  {"name":"封装","content":"重复候选","type":"CONCEPT"}
                ],"relations":[
                  {"source":"网络协议","target":"封装","relationType":"PREREQUISITE"},
                  {"source":"网络协议","target":"网络协议","relationType":"RELATED"},
                  {"source":"网络协议","target":"不存在","relationType":"RELATED"},
                  {"source":"网络协议","target":"封装","relationType":"INCLUDES"},
                  {"source":"网络协议","target":"分层模型","relationType":"PREREQUISITE"}
                ]}""";

        KnowledgeExtractionPreviewVO preview = service.preview(COURSE, json);

        assertEquals(3, preview.getRawNodeCount());
        assertEquals(2, preview.getNodes().size());
        assertEquals(1, preview.getNewNodeCount());
        assertEquals(1, preview.getExistingNodeCount());
        assertTrue(preview.getNodes().get(0).isExisting());
        assertEquals("旧说明", preview.getNodes().get(0).getContent());
        assertFalse(preview.getNodes().get(1).isExisting());

        assertEquals(5, preview.getRelations().size());
        assertTrue(preview.getRelations().get(0).isValid());
        assertFalse(preview.getRelations().get(0).isDuplicate());
        assertFalse(preview.getRelations().get(1).isValid());
        assertFalse(preview.getRelations().get(2).isValid());
        assertEquals("CONTAINS", preview.getRelations().get(3).getRelationType());
        assertTrue(preview.getRelations().get(4).isDuplicate());
        assertTrue(preview.getRelations().get(4).isValid());
        assertEquals(2, preview.getValidRelationCount());
        assertEquals(3, preview.getInvalidRelationCount());
    }

    @Test
    @DisplayName("确认落库：只创建选中新节点与关系，并把选中节点挂到指定章节")
    void applyCreatesSelectedCandidatesAndChapterBindings() {
        KnowledgePoint existing = point(1L, "网络协议");
        when(knowledgePointService.list(any(Wrapper.class))).thenReturn(List.of(existing));
        when(knowledgePointService.save(any(KnowledgePoint.class))).thenAnswer(invocation -> {
            KnowledgePoint point = invocation.getArgument(0);
            point.setId(2L);
            return true;
        });
        KnowledgePointRelation relation = new KnowledgePointRelation();
        relation.setId(10L);
        when(relationService.createRelation(eq(1L), eq(2L), eq("CONTAINS"), any(), any()))
                .thenReturn(relation);
        CourseChapter chapter = new CourseChapter();
        chapter.setId(99L);
        chapter.setCourseId(COURSE);
        when(courseChapterService.getById(99L)).thenReturn(chapter);
        when(chapterKnowledgePointService.count(any(Wrapper.class))).thenReturn(0L);
        when(chapterKnowledgePointService.save(any(ChapterKnowledgePoint.class))).thenReturn(true);

        KnowledgeExtractionApplyDTO dto = new KnowledgeExtractionApplyDTO();
        dto.setCourseId(COURSE);
        dto.setChapterId(99L);
        dto.setNodes(List.of(node("网络协议", "旧说明"), node("分层模型", "模型说明")));
        dto.setRelations(List.of(relation("网络协议", "分层模型", "INCLUDES")));

        Map<String, Object> result = service.apply(dto);

        assertEquals(1, result.get("createdNodes"));
        assertEquals(1, result.get("existingNodes"));
        assertEquals(1, result.get("createdRelations"));
        assertEquals(2, result.get("chapterBindings"));
        verify(relationService).createRelation(1L, 2L, "CONTAINS", null, null);
    }

    @Test
    @DisplayName("确认落库：章节不属于当前课程时整单回滚")
    void applyRejectsChapterFromAnotherCourse() {
        when(knowledgePointService.list(any(Wrapper.class)))
                .thenReturn(List.of(point(1L, "网络协议")));
        CourseChapter chapter = new CourseChapter();
        chapter.setId(99L);
        chapter.setCourseId(1L);
        when(courseChapterService.getById(99L)).thenReturn(chapter);

        KnowledgeExtractionApplyDTO dto = new KnowledgeExtractionApplyDTO();
        dto.setCourseId(COURSE);
        dto.setChapterId(99L);
        dto.setNodes(List.of(node("网络协议", "旧说明")));
        dto.setRelations(List.of());

        assertThrows(BusinessException.class, () -> service.apply(dto));
    }

    private static KnowledgePoint point(Long id, String name) {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(id);
        point.setCourseId(COURSE);
        point.setName(name);
        point.setPointType("CONCEPT");
        point.setDescription("旧说明");
        return point;
    }

    private static KnowledgeExtractionApplyDTO.Node node(String name, String content) {
        KnowledgeExtractionApplyDTO.Node node = new KnowledgeExtractionApplyDTO.Node();
        node.setName(name);
        node.setContent(content);
        node.setType("CONCEPT");
        return node;
    }

    private static KnowledgeExtractionApplyDTO.Relation relation(String source, String target, String type) {
        KnowledgeExtractionApplyDTO.Relation relation = new KnowledgeExtractionApplyDTO.Relation();
        relation.setSource(source);
        relation.setTarget(target);
        relation.setRelationType(type);
        return relation;
    }
}
