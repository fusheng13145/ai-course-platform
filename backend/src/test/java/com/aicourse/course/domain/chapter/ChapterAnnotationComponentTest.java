package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.command.ChapterAnnotationSaveDTO;
import com.aicourse.course.model.ChapterAnnotation;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterAnnotationMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 章节图文标注（V46）：只有图文任务点可标注、标注归本人、缺省值与裁剪。
 */
@ExtendWith(MockitoExtension.class)
class ChapterAnnotationComponentTest {

    private static final Long STUDENT = 1L;
    private static final Long COURSE = 10L;
    private static final Long ITEM = 5L;

    @Mock private ChapterItemProgressComponent progressComponent;
    @Mock private ChapterAnnotationMapper annotationMapper;
    @InjectMocks private ChapterAnnotationComponent component;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                ChapterAnnotation.class);
    }

    private ChapterItem item(String type) {
        ChapterItem item = new ChapterItem();
        item.setId(ITEM);
        item.setChapterId(1L);
        item.setCourseId(COURSE);
        item.setItemType(type);
        when(progressComponent.requireStudentItem(STUDENT, COURSE, ITEM)).thenReturn(item);
        return item;
    }

    private ChapterAnnotationSaveDTO dto() {
        ChapterAnnotationSaveDTO dto = new ChapterAnnotationSaveDTO();
        dto.setQuote("  重点句子  ");
        return dto;
    }

    private ChapterAnnotation annotation(Long id, Long studentId) {
        ChapterAnnotation annotation = new ChapterAnnotation();
        annotation.setId(id);
        annotation.setStudentId(studentId);
        annotation.setItemId(ITEM);
        annotation.setChapterId(1L);
        annotation.setQuote("重点句子");
        annotation.setColor("yellow");
        if (id == 9L) {
            annotation.setCreatedAt(LocalDateTime.of(2026, 12, 5, 10, 0));
        }
        return annotation;
    }

    @Test
    @DisplayName("列表-只取本人本章标注，按创建时间与 ID 升序")
    void list() {
        when(annotationMapper.selectList(any())).thenReturn(List.of(annotation(9L, STUDENT), annotation(10L, STUDENT)));

        List<Map<String, Object>> rows = component.list(STUDENT, COURSE, 1L);

        assertEquals(2, rows.size());
        assertEquals("2026-12-05T10:00", rows.get(0).get("createdAt"));
        assertNull(rows.get(1).get("createdAt"));
        assertEquals(ITEM, rows.get(0).get("itemId"));
    }

    @Test
    @DisplayName("列表-未选课 403，不查标注表")
    void list_requiresEnrollment() {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "尚未加入该课程"))
                .when(progressComponent).assertApprovedStudent(STUDENT, COURSE);

        assertEquals(ApiCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> component.list(STUDENT, COURSE, 1L)).getCode());
        verify(annotationMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("新建-只有图文任务点支持标注")
    void add_rejectsNonPage() {
        item(ChapterItem.TYPE_VIDEO);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> component.add(STUDENT, COURSE, ITEM, dto()));

        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        verify(annotationMapper, never()).insert(any(ChapterAnnotation.class));
    }

    @Test
    @DisplayName("新建-原文裁剪，前后文 / 批注缺省为空，颜色缺省黄色")
    void add_defaults() {
        item(ChapterItem.TYPE_PAGE);

        Map<String, Object> saved = component.add(STUDENT, COURSE, ITEM, dto());

        ArgumentCaptor<ChapterAnnotation> captor = ArgumentCaptor.forClass(ChapterAnnotation.class);
        verify(annotationMapper).insert(captor.capture());
        ChapterAnnotation row = captor.getValue();
        assertEquals("重点句子", row.getQuote());
        assertNull(row.getPrefix());
        assertNull(row.getSuffix());
        assertNull(row.getNote());
        assertEquals("yellow", row.getColor());
        assertEquals(STUDENT, row.getStudentId());
        assertEquals(COURSE, row.getCourseId());
        assertEquals(1L, row.getChapterId());
        assertEquals("yellow", saved.get("color"));
        assertNull(saved.get("createdAt"));
    }

    @Test
    @DisplayName("新建-带前后文、批注与颜色时原样保留（裁剪空白）")
    void add_withContext() {
        item(ChapterItem.TYPE_PAGE);
        ChapterAnnotationSaveDTO dto = dto();
        dto.setPrefix(" 前文 ");
        dto.setSuffix(" 后文 ");
        dto.setNote("  批注内容 ");
        dto.setColor("green");

        Map<String, Object> saved = component.add(STUDENT, COURSE, ITEM, dto);

        assertEquals("前文", saved.get("prefix"));
        assertEquals("后文", saved.get("suffix"));
        assertEquals("批注内容", saved.get("note"));
        assertEquals("green", saved.get("color"));
    }

    @Test
    @DisplayName("删除-标注不存在或属于他人一律 404，不泄露是否存在")
    void delete_onlyOwn() {
        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.delete(STUDENT, null)).getCode());

        ChapterAnnotation own = annotation(9L, STUDENT);
        ChapterAnnotation others = annotation(10L, 2L);
        when(annotationMapper.selectById(9L)).thenReturn(own);
        when(annotationMapper.selectById(10L)).thenReturn(others);

        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.delete(STUDENT, 10L)).getCode());
        component.delete(STUDENT, 9L);
        verify(annotationMapper).deleteById(9L);
        verify(annotationMapper, never()).deleteById(10L);
    }
}
