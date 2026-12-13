package com.aicourse.course.domain.chapter;

import com.aicourse.course.domain.chapter.ChapterItemRules;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.storage.model.Resource;
import com.aicourse.course.model.Task;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.course.domain.TaskService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 章节任务点对账协作者：把旧的章节绑定（{@code course_chapters.content} / {@code resources.chapter_id} /
 * {@code tasks.chapter_id}）对齐到 {@code chapter_items}。
 *
 * <p><b>为什么需要对账</b>：V46 之前「章节里有什么」散在三个地方，新模型只有任务点表这一个真相。
 * 资料库、作业页、Excel 导入、课程克隆仍然只写旧绑定列；与其在每个写入口各补一段同步逻辑
 * （漏一处就是「教师绑了章节、学生看不到」），不如在读章节大纲前按<b>同一份规则</b>补齐差异。
 * 规则幂等，无差异时零写入。</p>
 *
 * <p><b>并发安全</b>：对账以课程行锁（{@code SELECT ... FOR UPDATE}）串行化——「旧正文迁入」的图文
 * 没有业务唯一键，两次并发对账会重复补建；资源 / 作业型任务点另有唯一键兜底。</p>
 */
@Component
public class ChapterItemReconcileComponent {

    private static final Logger log = LoggerFactory.getLogger(ChapterItemReconcileComponent.class);

    private final CourseService courseService;
    private final CourseChapterService chapterService;
    private final ChapterItemMapper itemMapper;
    private final ResourceService resourceService;
    private final TaskService taskService;
    private final LegacyCompletionBackfillComponent legacyBackfill;

    public ChapterItemReconcileComponent(CourseService courseService,
                                         CourseChapterService chapterService,
                                         ChapterItemMapper itemMapper,
                                         ResourceService resourceService,
                                         TaskService taskService,
                                         LegacyCompletionBackfillComponent legacyBackfill) {
        this.courseService = courseService;
        this.chapterService = chapterService;
        this.itemMapper = itemMapper;
        this.resourceService = resourceService;
        this.taskService = taskService;
        this.legacyBackfill = legacyBackfill;
    }

    /**
     * 对齐一门课程的任务点。
     *
     * @return 是否发生了写入（供调用方决定是否失效缓存 / 记日志）
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public boolean reconcileCourse(Long courseId) {
        if (courseId == null) {
            return false;
        }
        Course course = courseService.getOne(new LambdaQueryWrapper<Course>()
                .eq(Course::getId, courseId)
                .last("FOR UPDATE"));
        if (course == null) {
            return false;
        }
        List<CourseChapter> chapters = chapterService.list(new LambdaQueryWrapper<CourseChapter>()
                .eq(CourseChapter::getCourseId, courseId));
        if (chapters.isEmpty()) {
            return false;
        }
        List<Long> chapterIds = chapters.stream().map(CourseChapter::getId).filter(Objects::nonNull).toList();
        List<ChapterItem> items = itemMapper.selectList(new LambdaQueryWrapper<ChapterItem>()
                .in(ChapterItem::getChapterId, chapterIds));
        Map<Long, List<ChapterItem>> itemsByChapter = items.stream()
                .filter(item -> item.getChapterId() != null)
                .collect(Collectors.groupingBy(ChapterItem::getChapterId));
        Map<Long, Integer> nextOrder = new HashMap<>();
        itemsByChapter.forEach((chapterId, list) -> nextOrder.put(chapterId,
                list.stream().mapToInt(item -> item.getOrderIndex() == null ? 0 : item.getOrderIndex()).max().orElse(-1) + 1));

        boolean changed = false;

        // (a) 旧章节正文：每章只迁入一次（以 from_legacy_content 为准，教师删掉后不会复活）
        Set<Long> legacyMigrated = items.stream()
                .filter(item -> Boolean.TRUE.equals(item.getFromLegacyContent()))
                .map(ChapterItem::getChapterId)
                .collect(Collectors.toSet());
        for (CourseChapter chapter : chapters) {
            if (chapter.getId() == null || chapter.getContent() == null || chapter.getContent().isBlank()) {
                continue;
            }
            if (legacyMigrated.contains(chapter.getId())) {
                continue;
            }
            ChapterItem page = new ChapterItem();
            page.setChapterId(chapter.getId());
            page.setCourseId(courseId);
            page.setItemType(ChapterItem.TYPE_PAGE);
            page.setTitle("图文");
            page.setContent(chapter.getContent());
            page.setIsTaskPoint(false);
            page.setIsPublished(true);
            page.setFromLegacyContent(true);
            page.setMaxAttempts(0);
            page.setOrderIndex(nextOrder.getOrDefault(chapter.getId(), 0));
            itemMapper.insert(page);
            nextOrder.put(chapter.getId(), page.getOrderIndex() + 1);
            changed = true;
        }

        // (b) 已绑章节的资料：一个资源最多一个任务点；资料改绑章节时任务点跟着走
        List<Resource> boundResources = resourceService.list(new LambdaQueryWrapper<Resource>()
                .eq(Resource::getCourseId, courseId)
                .isNotNull(Resource::getChapterId));
        Map<Long, ChapterItem> byResource = new HashMap<>();
        Set<Long> boundResourceIds = new HashSet<>();
        for (ChapterItem item : items) {
            if (item.getResourceId() != null) {
                byResource.put(item.getResourceId(), item);
            }
        }
        for (Resource resource : boundResources) {
            boundResourceIds.add(resource.getId());
            ChapterItem item = byResource.get(resource.getId());
            boolean video = ChapterItemRules.isVideo(resource.getFileType(), resource.getFileName());
            if (item == null) {
                if (!chapterIds.contains(resource.getChapterId())) {
                    continue;
                }
                ChapterItem created = new ChapterItem();
                created.setChapterId(resource.getChapterId());
                created.setCourseId(courseId);
                created.setItemType(video ? ChapterItem.TYPE_VIDEO : ChapterItem.TYPE_DOCUMENT);
                created.setTitle(resource.getFileName());
                created.setResourceId(resource.getId());
                created.setIsTaskPoint(video);
                created.setRequiredValue(ChapterItemRules.normalizeRequiredValue(
                        video ? ChapterItem.TYPE_VIDEO : ChapterItem.TYPE_DOCUMENT, null));
                created.setMaxAttempts(0);
                created.setIsPublished(true);
                created.setFromLegacyContent(false);
                created.setOrderIndex(nextOrder.getOrDefault(resource.getChapterId(), 0));
                try {
                    itemMapper.insert(created);
                } catch (DuplicateKeyException e) {
                    // 教师端恰好同时把该资源加进了章节：以已存在的那条为准
                    log.debug("任务点对账跳过并发插入的资源: resourceId={}", resource.getId());
                    continue;
                }
                nextOrder.put(resource.getChapterId(), created.getOrderIndex() + 1);
                changed = true;
            } else if (!Objects.equals(item.getChapterId(), resource.getChapterId())
                    && chapterIds.contains(resource.getChapterId())) {
                item.setChapterId(resource.getChapterId());
                item.setCourseId(courseId);
                item.setOrderIndex(nextOrder.getOrDefault(resource.getChapterId(), 0));
                itemMapper.updateById(item);
                nextOrder.put(resource.getChapterId(), item.getOrderIndex() + 1);
                changed = true;
            }
        }

        // (c) 已绑章节的作业：同一份作业最多一个任务点
        List<Task> boundTasks = taskService.list(new LambdaQueryWrapper<Task>()
                .eq(Task::getCourseId, courseId)
                .isNotNull(Task::getChapterId));
        Map<Long, ChapterItem> byTask = new HashMap<>();
        Set<Long> boundTaskIds = new HashSet<>();
        for (ChapterItem item : items) {
            if (item.getTaskId() != null) {
                byTask.put(item.getTaskId(), item);
            }
        }
        for (Task task : boundTasks) {
            boundTaskIds.add(task.getId());
            ChapterItem item = byTask.get(task.getId());
            if (item == null) {
                if (!chapterIds.contains(task.getChapterId())) {
                    continue;
                }
                ChapterItem created = new ChapterItem();
                created.setChapterId(task.getChapterId());
                created.setCourseId(courseId);
                created.setItemType(ChapterItem.TYPE_ASSIGNMENT);
                created.setTitle(task.getTitle());
                created.setTaskId(task.getId());
                created.setIsTaskPoint(true);
                created.setMaxAttempts(0);
                created.setIsPublished(true);
                created.setFromLegacyContent(false);
                created.setOrderIndex(nextOrder.getOrDefault(task.getChapterId(), 0));
                try {
                    itemMapper.insert(created);
                } catch (DuplicateKeyException e) {
                    log.debug("任务点对账跳过并发插入的作业: taskId={}", task.getId());
                    continue;
                }
                nextOrder.put(task.getChapterId(), created.getOrderIndex() + 1);
                changed = true;
            } else if (!Objects.equals(item.getChapterId(), task.getChapterId())
                    && chapterIds.contains(task.getChapterId())) {
                item.setChapterId(task.getChapterId());
                item.setCourseId(courseId);
                item.setOrderIndex(nextOrder.getOrDefault(task.getChapterId(), 0));
                itemMapper.updateById(item);
                nextOrder.put(task.getChapterId(), item.getOrderIndex() + 1);
                changed = true;
            }
        }

        // (d) 引用已失效的任务点：资料 / 作业被删除或被解除章节归属
        List<Long> orphanIds = items.stream()
                .filter(item -> (item.getResourceId() != null && !boundResourceIds.contains(item.getResourceId()))
                        || (item.getTaskId() != null && !boundTaskIds.contains(item.getTaskId())))
                .map(ChapterItem::getId)
                .toList();
        if (!orphanIds.isEmpty()) {
            itemMapper.deleteBatchIds(orphanIds);
            changed = true;
        }

        if (changed) {
            log.info("章节任务点对账已补齐差异: courseId={}", courseId);
            // V47：任务点刚补出来，历史完成态才有映射目标——此时把旧表的完成记录一并搬进
            // chapter_item_progress（V47 迁移只搬了「迁移那一刻已有任务点」的课程）。
            legacyBackfill.backfillForCourse(courseId);
        }
        return changed;
    }

    /** 课程下全部任务点（按章节、排序取）。 */
    public List<ChapterItem> itemsOfCourse(Long courseId) {
        if (courseId == null) {
            return Collections.emptyList();
        }
        return itemMapper.selectList(new LambdaQueryWrapper<ChapterItem>()
                .eq(ChapterItem::getCourseId, courseId)
                .orderByAsc(ChapterItem::getOrderIndex)
                .orderByAsc(ChapterItem::getId));
    }

    /** 课程下全部任务点，按章节分组（保持章节内顺序）。 */
    public Map<Long, List<ChapterItem>> itemsByChapter(Long courseId) {
        Map<Long, List<ChapterItem>> grouped = new HashMap<>();
        for (ChapterItem item : itemsOfCourse(courseId)) {
            if (item.getChapterId() != null) {
                grouped.computeIfAbsent(item.getChapterId(), key -> new ArrayList<>()).add(item);
            }
        }
        return grouped;
    }

    /** 章节内下一个可用排序号。 */
    public int nextOrderIndex(Long chapterId) {
        if (chapterId == null) {
            return 0;
        }
        Integer max = itemMapper.selectList(new LambdaQueryWrapper<ChapterItem>()
                        .select(ChapterItem::getOrderIndex)
                        .eq(ChapterItem::getChapterId, chapterId))
                .stream()
                .map(ChapterItem::getOrderIndex)
                .filter(Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(null);
        return max == null ? 0 : max + 1;
    }

    /** 资源 ID → 任务点（用于判断某资源是否已挂在章节上）。 */
    public Map<Long, ChapterItem> itemsByResourceId(List<Long> resourceIds) {
        if (resourceIds == null || resourceIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, ChapterItem> indexed = new HashMap<>();
        for (ChapterItem item : itemMapper.selectList(new LambdaQueryWrapper<ChapterItem>()
                .in(ChapterItem::getResourceId, resourceIds))) {
            indexed.put(item.getResourceId(), item);
        }
        return indexed;
    }

    /** 作业 ID → 任务点。 */
    public Map<Long, ChapterItem> itemsByTaskId(List<Long> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, ChapterItem> indexed = new HashMap<>();
        for (ChapterItem item : itemMapper.selectList(new LambdaQueryWrapper<ChapterItem>()
                .in(ChapterItem::getTaskId, taskIds))) {
            indexed.put(item.getTaskId(), item);
        }
        return indexed;
    }
}
