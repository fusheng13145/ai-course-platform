package com.aicourse.course.domain;

import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.course.domain.CourseCorpusChangedEvent;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.CourseChapterMapper;
import com.aicourse.course.domain.CourseService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.Serializable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * CourseChapterServiceImpl 单元测试（纯 Mockito）。
 * <p>覆盖课程管理权限校验（管理员放行 / 授课教师放行 / 无权抛异常）与章节增改删主路径。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CourseChapterServiceImplTest {

    @Mock
    private CourseService courseService;

    @Mock
    private CourseChapterMapper courseChapterMapper;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private CourseCollaborationService collaborationService;

    private CourseChapterServiceImpl service;

    private Course course;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Course.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), CourseChapter.class);
        service = new CourseChapterServiceImpl(courseService, eventPublisher, collaborationService);
        ReflectionTestUtils.setField(service, "baseMapper", courseChapterMapper);
        when(courseChapterMapper.updateById(any(CourseChapter.class))).thenReturn(1);

        course = new Course();
        course.setId(10L);
        course.setTeacherId(99L);
    }

    // ===================== createChapter =====================
    @Test
    @DisplayName("createChapter 管理员直接放行")
    void createChapter_admin() {
        CourseChapter chapter = new CourseChapter();
        chapter.setCourseId(10L);
        chapter.setTitle("第一章");
        CourseChapter result = service.createChapter(chapter, 1L, true);
        assertSame(chapter, result);
        verify(courseChapterMapper).insert(chapter);
    }

    @Test
    @DisplayName("createChapter 授课教师放行")
    void createChapter_teacher() {
        when(courseService.getById(10L)).thenReturn(course);
        CourseChapter chapter = new CourseChapter();
        chapter.setCourseId(10L);
        service.createChapter(chapter, 99L, false);
        verify(courseChapterMapper).insert(chapter);
    }

    @Test
    @DisplayName("createChapter 课程不存在抛无权管理")
    void createChapter_courseMissing() {
        when(courseService.getById(10L)).thenReturn(null);
        CourseChapter chapter = new CourseChapter();
        chapter.setCourseId(10L);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createChapter(chapter, 99L, false));
        assertEquals("无权管理该课程", ex.getMessage());
        verify(courseChapterMapper, never()).insert(any(CourseChapter.class));
    }

    @Test
    @DisplayName("createChapter 非授课教师抛无权管理")
    void createChapter_notTeacher() {
        when(courseService.getById(10L)).thenReturn(course);
        CourseChapter chapter = new CourseChapter();
        chapter.setCourseId(10L);
        assertThrows(BusinessException.class, () -> service.createChapter(chapter, 88L, false));
        verify(courseChapterMapper, never()).insert(any(CourseChapter.class));
    }

    @Test
    @DisplayName("createChapter 已发布章节触发语料变更事件")
    void createChapter_published_publishesCorpusEvent() {
        CourseChapter chapter = new CourseChapter();
        chapter.setCourseId(10L);
        chapter.setTitle("已发布章节");
        chapter.setIsPublished(true);
        service.createChapter(chapter, 1L, true);
        verify(eventPublisher).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    @Test
    @DisplayName("createChapter 草稿章节不触发语料重建")
    void createChapter_draft_skipsCorpusEvent() {
        CourseChapter chapter = new CourseChapter();
        chapter.setCourseId(10L);
        chapter.setTitle("草稿章节");
        chapter.setIsPublished(false);
        service.createChapter(chapter, 1L, true);
        verify(eventPublisher, never()).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    // ===================== updateChapter =====================
    @Test
    @DisplayName("updateChapter 章节不存在抛异常")
    void updateChapter_missing() {
        when(courseChapterMapper.selectById(1L)).thenReturn(null);
        assertThrows(BusinessException.class,
                () -> service.updateChapter(1L, new CourseChapter(), 99L, false));
    }

    @Test
    @DisplayName("updateChapter 权限校验通过则更新并返回最新章节")
    void updateChapter_ok() {
        CourseChapter existing = new CourseChapter();
        existing.setId(1L);
        existing.setCourseId(10L);
        when(courseChapterMapper.selectById(1L)).thenReturn(existing);
        when(courseService.getById(10L)).thenReturn(course);

        CourseChapter update = new CourseChapter();
        update.setTitle("新标题");
        CourseChapter result = service.updateChapter(1L, update, 99L, false);
        assertEquals(1L, update.getId());
        assertEquals(1L, result.getId());
        verify(courseChapterMapper).updateById(update);
    }

    @Test
    @DisplayName("updateChapter 发布状态变化后触发语料变更事件")
    void updateChapter_publishStateChanged_publishesCorpusEvent() {
        CourseChapter existing = new CourseChapter();
        existing.setId(1L);
        existing.setCourseId(10L);
        existing.setTitle("第一章");
        existing.setIsPublished(true);
        CourseChapter updated = new CourseChapter();
        updated.setId(1L);
        updated.setCourseId(10L);
        updated.setTitle("第一章");
        updated.setIsPublished(false);
        when(courseChapterMapper.selectById(1L)).thenReturn(existing, updated);
        when(courseService.getById(10L)).thenReturn(course);

        CourseChapter patch = new CourseChapter();
        patch.setIsPublished(false);
        service.updateChapter(1L, patch, 99L, false);

        verify(eventPublisher).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    @Test
    @DisplayName("updateChapter 更新落库失败抛 500，不返回伪成功")
    void updateChapter_updateFails() {
        CourseChapter existing = new CourseChapter();
        existing.setId(1L);
        existing.setCourseId(10L);
        when(courseChapterMapper.selectById(1L)).thenReturn(existing);
        when(courseService.getById(10L)).thenReturn(course);
        when(courseChapterMapper.updateById(any(CourseChapter.class))).thenReturn(0);

        CourseChapter patch = new CourseChapter();
        patch.setTitle("新标题");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateChapter(1L, patch, 99L, false));
        assertEquals("章节更新失败", ex.getMessage());
    }

    @Test
    @DisplayName("updateChapter 更新后读取为空仍保守触发语料重建")
    void updateChapter_resultMissing_publishesCorpusEvent() {
        CourseChapter existing = new CourseChapter();
        existing.setId(1L);
        existing.setCourseId(10L);
        existing.setTitle("第一章");
        when(courseChapterMapper.selectById(1L)).thenReturn(existing).thenReturn(null);
        when(courseService.getById(10L)).thenReturn(course);

        CourseChapter patch = new CourseChapter();
        patch.setTitle("新标题");
        CourseChapter result = service.updateChapter(1L, patch, 99L, false);

        assertNull(result);
        verify(eventPublisher).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    @Test
    @DisplayName("updateChapter 标题变化触发语料变更事件")
    void updateChapter_titleChanged_publishesCorpusEvent() {
        CourseChapter existing = new CourseChapter();
        existing.setId(1L);
        existing.setCourseId(10L);
        existing.setTitle("旧标题");
        existing.setContent("正文");
        existing.setIsPublished(true);
        CourseChapter updated = new CourseChapter();
        updated.setId(1L);
        updated.setCourseId(10L);
        updated.setTitle("新标题");
        updated.setContent("正文");
        updated.setIsPublished(true);
        when(courseChapterMapper.selectById(1L)).thenReturn(existing, updated);
        when(courseService.getById(10L)).thenReturn(course);

        CourseChapter patch = new CourseChapter();
        patch.setTitle("新标题");
        service.updateChapter(1L, patch, 99L, false);

        verify(eventPublisher).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    @Test
    @DisplayName("updateChapter 正文变化触发语料变更事件")
    void updateChapter_contentChanged_publishesCorpusEvent() {
        CourseChapter existing = new CourseChapter();
        existing.setId(1L);
        existing.setCourseId(10L);
        existing.setTitle("第一章");
        existing.setContent("旧正文");
        existing.setIsPublished(true);
        CourseChapter updated = new CourseChapter();
        updated.setId(1L);
        updated.setCourseId(10L);
        updated.setTitle("第一章");
        updated.setContent("新正文");
        updated.setIsPublished(true);
        when(courseChapterMapper.selectById(1L)).thenReturn(existing, updated);
        when(courseService.getById(10L)).thenReturn(course);

        CourseChapter patch = new CourseChapter();
        patch.setContent("新正文");
        service.updateChapter(1L, patch, 99L, false);

        verify(eventPublisher).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    @Test
    @DisplayName("updateChapter 父章节变化触发语料变更事件")
    void updateChapter_parentChanged_publishesCorpusEvent() {
        CourseChapter existing = new CourseChapter();
        existing.setId(1L);
        existing.setCourseId(10L);
        existing.setTitle("1.1 顺序表");
        existing.setContent("正文");
        existing.setParentId(2L);
        existing.setIsPublished(true);
        CourseChapter updated = new CourseChapter();
        updated.setId(1L);
        updated.setCourseId(10L);
        updated.setTitle("1.1 顺序表");
        updated.setContent("正文");
        updated.setParentId(3L);
        updated.setIsPublished(true);
        when(courseChapterMapper.selectById(1L)).thenReturn(existing, updated);
        when(courseService.getById(10L)).thenReturn(course);

        CourseChapter patch = new CourseChapter();
        patch.setParentId(3L);
        service.updateChapter(1L, patch, 99L, false);

        verify(eventPublisher).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    @Test
    @DisplayName("updateChapter 仅改排序不触发语料重建")
    void updateChapter_orderOnly_skipsCorpusEvent() {
        CourseChapter existing = new CourseChapter();
        existing.setId(1L);
        existing.setCourseId(10L);
        existing.setTitle("第一章");
        existing.setOrderIndex(1);
        when(courseChapterMapper.selectById(1L)).thenReturn(existing);
        when(courseService.getById(10L)).thenReturn(course);

        CourseChapter patch = new CourseChapter();
        patch.setOrderIndex(2);
        service.updateChapter(1L, patch, 99L, false);

        verify(eventPublisher, never()).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    // ===================== deleteChapter =====================
    @Test
    @DisplayName("deleteChapter 章节不存在抛异常")
    void deleteChapter_missing() {
        when(courseChapterMapper.selectById(1L)).thenReturn(null);
        assertThrows(BusinessException.class,
                () -> service.deleteChapter(1L, 99L, false));
    }

    @Test
    @DisplayName("deleteChapter 权限校验通过则删除")
    void deleteChapter_ok() {
        CourseChapter existing = new CourseChapter();
        existing.setId(1L);
        existing.setCourseId(10L);
        when(courseChapterMapper.selectById(1L)).thenReturn(existing);
        when(courseService.getById(10L)).thenReturn(course);

        service.deleteChapter(1L, 99L, false);
        verify(courseChapterMapper).deleteById(1L);
        verify(eventPublisher).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    @Test
    @DisplayName("deleteChapter 非授课教师无权删除")
    void deleteChapter_forbidden() {
        CourseChapter existing = new CourseChapter();
        existing.setId(1L);
        existing.setCourseId(10L);
        when(courseChapterMapper.selectById(1L)).thenReturn(existing);
        when(courseService.getById(10L)).thenReturn(course);

        assertThrows(BusinessException.class, () -> service.deleteChapter(1L, 88L, false));
        verify(courseChapterMapper, never()).deleteById(any(Serializable.class));
    }
}
