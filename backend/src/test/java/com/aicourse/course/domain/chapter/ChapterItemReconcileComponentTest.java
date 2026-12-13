package com.aicourse.course.domain.chapter;

import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.storage.model.Resource;
import com.aicourse.course.model.Task;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.course.domain.TaskService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;

/**
 * 章节任务点对账（V46）：旧章节正文 / 资料章节归属 / 作业章节归属 → 任务点表。
 * 用内存清单模拟 chapter_items：insert 入表、deleteBatchIds 出表，借以验证幂等与无差异零写入。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChapterItemReconcileComponentTest {

    private static final Long COURSE = 10L;

    @Mock private CourseService courseService;
    @Mock private CourseChapterService chapterService;
    @Mock private ChapterItemMapper itemMapper;
    @Mock private ResourceService resourceService;
    @Mock private TaskService taskService;
    @Mock private LegacyCompletionBackfillComponent legacyBackfill;
    @InjectMocks private ChapterItemReconcileComponent component;

    private final List<ChapterItem> store = new ArrayList<>();
    private long nextId = 100;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Course.class);
        TableInfoHelper.initTableInfo(assistant, CourseChapter.class);
        TableInfoHelper.initTableInfo(assistant, ChapterItem.class);
        TableInfoHelper.initTableInfo(assistant, Resource.class);
        TableInfoHelper.initTableInfo(assistant, Task.class);

        when(courseService.getOne(any())).thenReturn(new Course());
        doAnswer(invocation -> {
            ChapterItem item = invocation.getArgument(0);
            item.setId(nextId++);
            store.add(item);
            return 1;
        }).when(itemMapper).insert(any(ChapterItem.class));
        doAnswer(invocation -> {
            Collection<?> ids = invocation.getArgument(0);
            int before = store.size();
            store.removeIf(item -> ids.contains(item.getId()));
            return before - store.size();
        }).when(itemMapper).deleteBatchIds(any(Collection.class));
        when(itemMapper.selectList(any())).thenAnswer(invocation -> new ArrayList<>(store));
        when(resourceService.list(any(Wrapper.class))).thenReturn(List.of());
        when(taskService.list(any(Wrapper.class))).thenReturn(List.of());
    }

    private CourseChapter chapter(Long id, Long parentId, String content) {
        CourseChapter chapter = new CourseChapter();
        chapter.setId(id);
        chapter.setCourseId(COURSE);
        chapter.setParentId(parentId);
        chapter.setTitle("第" + id + "章");
        chapter.setContent(content);
        chapter.setIsPublished(true);
        return chapter;
    }

    private Resource resource(Long id, Long chapterId, String fileName, String fileType) {
        Resource resource = new Resource();
        resource.setId(id);
        resource.setCourseId(COURSE);
        resource.setChapterId(chapterId);
        resource.setFileName(fileName);
        resource.setFileType(fileType);
        return resource;
    }

    private Task task(Long id, Long chapterId) {
        Task task = new Task();
        task.setId(id);
        task.setCourseId(COURSE);
        task.setChapterId(chapterId);
        task.setTitle("作业" + id);
        return task;
    }

    @Test
    @DisplayName("旧章节正文-每章只迁入一次图文，空正文不迁")
    void migratesLegacyContentOnce() {
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(
                chapter(1L, null, "<p>概述</p>"), chapter(2L, null, "   ")));

        assertTrue(component.reconcileCourse(COURSE), "首次对账有写入");
        assertEquals(1, store.size());
        ChapterItem page = store.get(0);
        assertEquals(1L, page.getChapterId());
        assertEquals(ChapterItem.TYPE_PAGE, page.getItemType());
        assertEquals("<p>概述</p>", page.getContent());
        assertTrue(page.getFromLegacyContent(), "必须打上迁入标记，否则下次对账会重复建");
        assertFalse(page.getIsTaskPoint(), "旧正文默认不计任务点");
        assertTrue(page.getIsPublished());
        assertEquals(0, page.getOrderIndex(), "迁入的图文排在章首");

        assertFalse(component.reconcileCourse(COURSE), "无差异的二次对账不得再写入");
        assertEquals(1, store.size());
    }

    @Test
    @DisplayName("旧章节正文-教师已删除迁入图文并清空旧正文后，不会被对账复活")
    void legacyContentStaysDeleted() {
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(chapter(1L, null, null)));

        assertFalse(component.reconcileCourse(COURSE));
        assertTrue(store.isEmpty());
        verify(itemMapper, never()).insert(any(ChapterItem.class));
    }

    @Test
    @DisplayName("已绑章节的资料-视频 / 文档各建一个任务点，默认阈值不同；未绑章节的不建")
    void createsItemsForBoundResources() {
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(chapter(1L, null, null)));
        when(resourceService.list(any(Wrapper.class))).thenReturn(List.of(
                resource(11L, 1L, " Lecture.mp4", "video/mp4"),
                resource(12L, 1L, "讲义.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
                resource(13L, null, "未归类.pdf", "application/pdf")));

        assertTrue(component.reconcileCourse(COURSE));

        assertEquals(2, store.size());
        ChapterItem video = store.stream().filter(item -> item.getResourceId().equals(11L)).findFirst().orElseThrow();
        ChapterItem document = store.stream().filter(item -> item.getResourceId().equals(12L)).findFirst().orElseThrow();
        assertEquals(ChapterItem.TYPE_VIDEO, video.getItemType());
        assertTrue(video.getIsTaskPoint(), "视频默认计入任务点");
        assertEquals(90, video.getRequiredValue());
        assertEquals(" Lecture.mp4", video.getTitle(), "标题取文件名");
        assertEquals(ChapterItem.TYPE_DOCUMENT, document.getItemType());
        assertFalse(document.getIsTaskPoint(), "文档默认不计任务点");
        assertEquals(60, document.getRequiredValue());
        assertEquals(0, video.getOrderIndex());
        assertEquals(1, document.getOrderIndex(), "资料按出现顺序排在章内");
    }

    @Test
    @DisplayName("资料改绑章节-任务点跟着走（不重复建）")
    void movesItemWhenResourceRebound() {
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(chapter(1L, null, null), chapter(2L, null, null)));
        Resource lecture = resource(11L, 1L, "Lecture.mp4", "video/mp4");
        when(resourceService.list(any(Wrapper.class))).thenReturn(List.of(lecture));

        component.reconcileCourse(COURSE);
        lecture.setChapterId(2L);
        component.reconcileCourse(COURSE);

        assertEquals(1, store.size(), "改绑不新建任务点");
        assertEquals(2L, store.get(0).getChapterId());
        verify(itemMapper).updateById(any(ChapterItem.class));
    }

    @Test
    @DisplayName("资料解除章节归属或被删除-对应任务点成为孤儿后被清掉")
    void deletesOrphanWhenResourceUnbound() {
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(chapter(1L, null, null)));
        Resource lecture = resource(11L, 1L, "Lecture.mp4", "video/mp4");
        when(resourceService.list(any(Wrapper.class))).thenReturn(List.of(lecture));
        component.reconcileCourse(COURSE);
        assertEquals(1, store.size());

        when(resourceService.list(any(Wrapper.class))).thenReturn(List.of());
        assertTrue(component.reconcileCourse(COURSE), "清理孤儿属于一次写入");

        assertTrue(store.isEmpty());
    }

    @Test
    @DisplayName("已绑章节的作业-建作业任务点并恒计入任务点；解除归属后清掉")
    void createsAndRemovesAssignmentItems() {
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(chapter(1L, null, null)));
        when(taskService.list(any(Wrapper.class))).thenReturn(List.of(task(21L, 1L)));

        component.reconcileCourse(COURSE);

        assertEquals(1, store.size());
        ChapterItem assignment = store.get(0);
        assertEquals(ChapterItem.TYPE_ASSIGNMENT, assignment.getItemType());
        assertEquals(21L, assignment.getTaskId());
        assertTrue(assignment.getIsTaskPoint());
        assertEquals("作业21", assignment.getTitle());

        when(taskService.list(any(Wrapper.class))).thenReturn(List.of());
        component.reconcileCourse(COURSE);
        assertTrue(store.isEmpty());
    }

    @Test
    @DisplayName("课程不存在或没有章节-不触碰任务点表")
    void skipsWhenCourseOrChaptersMissing() {
        when(courseService.getOne(any())).thenReturn(null);

        assertFalse(component.reconcileCourse(COURSE));
        verify(itemMapper, never()).selectList(any());

        when(courseService.getOne(any())).thenReturn(new Course());
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of());
        assertFalse(component.reconcileCourse(COURSE));
        verify(itemMapper, never()).selectList(any());
        assertFalse(component.reconcileCourse(null));
    }

    @Test
    @DisplayName("下一排序号-空章从 0 起，有任务点时取最大值 +1")
    void nextOrderIndex() {
        when(itemMapper.selectList(any())).thenReturn(List.of());
        assertEquals(0, component.nextOrderIndex(1L));

        ChapterItem a = new ChapterItem();
        a.setOrderIndex(3);
        ChapterItem b = new ChapterItem();
        b.setOrderIndex(7);
        when(itemMapper.selectList(any())).thenReturn(List.of(a, b));
        assertEquals(8, component.nextOrderIndex(1L));
    }

    @Test
    @DisplayName("对账-资料 / 作业绑到了不属于本课程的章节、章节缺 ID 时都不建任务点")
    void skipsForeignBindingsAndIdlessChapter() {
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(
                chapter(1L, null, null), chapter(null, null, "<p>缺 ID 的章节</p>")));
        when(resourceService.list(any(Wrapper.class))).thenReturn(List.of(resource(11L, 77L, "x.mp4", "video/mp4")));
        when(taskService.list(any(Wrapper.class))).thenReturn(List.of(task(21L, 88L)));

        assertFalse(component.reconcileCourse(COURSE));
        assertTrue(store.isEmpty());
    }

    @Test
    @DisplayName("对账-与教师端并发撞唯一键时跳过那一条，不中断整轮对账")
    void skipsDuplicateKeyOnInsert() {
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(chapter(1L, null, "<p>正文</p>")));
        when(resourceService.list(any(Wrapper.class))).thenReturn(List.of(resource(11L, 1L, "Lecture.mp4", "video/mp4")));
        when(taskService.list(any(Wrapper.class))).thenReturn(List.of(task(21L, 1L)));
        doAnswer(invocation -> {
            ChapterItem item = invocation.getArgument(0);
            if (item.getResourceId() != null || item.getTaskId() != null) {
                throw new DuplicateKeyException("uk_chapter_items");
            }
            item.setId(nextId++);
            store.add(item);
            return 1;
        }).when(itemMapper).insert(any(ChapterItem.class));

        assertTrue(component.reconcileCourse(COURSE));
        assertEquals(1, store.size(), "只有旧正文迁入的图文落库");
        assertEquals(ChapterItem.TYPE_PAGE, store.get(0).getItemType());
    }

    @Test
    @DisplayName("对账-作业改绑章节后任务点跟着走")
    void movesAssignmentWhenTaskRebound() {
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(chapter(1L, null, null), chapter(2L, null, null)));
        Task homework = task(21L, 1L);
        when(taskService.list(any(Wrapper.class))).thenReturn(List.of(homework));

        component.reconcileCourse(COURSE);
        homework.setChapterId(2L);
        component.reconcileCourse(COURSE);

        assertEquals(1, store.size());
        assertEquals(2L, store.get(0).getChapterId());
        verify(itemMapper).updateById(any(ChapterItem.class));
    }

    @Test
    @DisplayName("查询-课程 / ID 列表为空时不查库；缺章节归属的任务点不进分组")
    void queryHelpers() {
        assertTrue(component.itemsOfCourse(null).isEmpty());
        assertTrue(component.itemsByResourceId(null).isEmpty());
        assertTrue(component.itemsByResourceId(List.of()).isEmpty());
        assertTrue(component.itemsByTaskId(List.of()).isEmpty());
        assertEquals(0, component.nextOrderIndex(null));
        verify(itemMapper, never()).selectList(any());

        ChapterItem orphan = new ChapterItem();
        orphan.setId(1L);
        orphan.setChapterId(null);
        orphan.setResourceId(11L);
        orphan.setTaskId(21L);
        ChapterItem kept = new ChapterItem();
        kept.setId(2L);
        kept.setChapterId(1L);
        when(itemMapper.selectList(any())).thenReturn(List.of(orphan, kept));

        assertEquals(2, component.itemsOfCourse(COURSE).size());
        Map<Long, List<ChapterItem>> grouped = component.itemsByChapter(COURSE);
        assertEquals(List.of(kept), grouped.get(1L));
        assertEquals(1, grouped.size(), "缺章节归属的任务点不进任何分组");
        assertEquals(orphan, component.itemsByResourceId(List.of(11L)).get(11L));
        assertEquals(orphan, component.itemsByTaskId(List.of(21L)).get(21L));
        assertEquals(0, component.nextOrderIndex(1L), "序号全缺按 0 起");
    }
}
