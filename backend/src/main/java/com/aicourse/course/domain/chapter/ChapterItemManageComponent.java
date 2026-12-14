package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.persistence.JsonUtils;
import com.aicourse.course.domain.chapter.ChapterItemRules;
import com.aicourse.course.model.command.ChapterItemReorderDTO;
import com.aicourse.course.model.command.ChapterItemSaveDTO;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.assessment.model.Question;
import com.aicourse.storage.model.Resource;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.course.domain.TaskService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 教师端章节任务点编排协作者：新增 / 修改 / 删除 / 排序。
 *
 * <p>写路径的职责边界：</p>
 * <ul>
 *   <li>载荷校验只在这里做一次：资料 / 作业 / 题目必须属于本章课程，题目必须可自动判分；</li>
 *   <li>引用型任务点（视频 / 文档 / 作业）写入时同步旧绑定列 {@code resources.chapter_id} /
 *       {@code tasks.chapter_id}，与对账规则互为镜像——移出章节即解除绑定，不会复活；</li>
 *   <li>由旧章节正文迁入的图文（{@code from_legacy_content}）编辑后回写旧正文，删除时清空旧正文，
 *       保证 AI 助教等仍读 {@code course_chapters.content} 的旧消费者不会拿到过期内容。</li>
 * </ul>
 */
@Component
public class ChapterItemManageComponent {

    private static final Set<String> TYPES = Set.of(ChapterItem.TYPE_PAGE, ChapterItem.TYPE_VIDEO,
            ChapterItem.TYPE_DOCUMENT, ChapterItem.TYPE_QUIZ, ChapterItem.TYPE_ASSIGNMENT);
    private static final BigDecimal MAX_QUESTION_SCORE = BigDecimal.valueOf(100);

    private final CourseChapterService chapterService;
    private final ChapterItemMapper itemMapper;
    private final ChapterItemReconcileComponent reconcile;
    private final ResourceService resourceService;
    private final TaskService taskService;
    private final QuestionService questionService;
    private final CourseAccessControl courseAccessControl;
    private final LegacyCompletionBackfillComponent legacyBackfill;

    public ChapterItemManageComponent(CourseChapterService chapterService,
                                      ChapterItemMapper itemMapper,
                                      ChapterItemReconcileComponent reconcile,
                                      ResourceService resourceService,
                                      TaskService taskService,
                                      QuestionService questionService,
                                      CourseAccessControl courseAccessControl,
                                      LegacyCompletionBackfillComponent legacyBackfill) {
        this.chapterService = chapterService;
        this.itemMapper = itemMapper;
        this.reconcile = reconcile;
        this.resourceService = resourceService;
        this.taskService = taskService;
        this.questionService = questionService;
        this.courseAccessControl = courseAccessControl;
        this.legacyBackfill = legacyBackfill;
    }

    /** 新增任务点；资料 / 作业已挂在别的章节时视为「移动到本章」。 */
    @Transactional(rollbackFor = Exception.class)
    public ChapterItem create(Long chapterId, ChapterItemSaveDTO dto, Authentication auth) {
        CourseChapter chapter = requireChapter(chapterId);
        courseAccessControl.assertCanManageCourseForWrite(chapter.getCourseId(), auth);

        ChapterItem item = new ChapterItem();
        item.setChapterId(chapterId);
        item.setCourseId(chapter.getCourseId());
        item.setCreatedBy(AccessSupport.principalId(auth));
        item.setFromLegacyContent(false);
        item.setOrderIndex(dto.getOrderIndex() != null ? dto.getOrderIndex() : reconcile.nextOrderIndex(chapterId));
        applyDto(item, dto, chapter.getCourseId());

        ChapterItem existing = itemReferencingSameTarget(item);
        if (existing != null) {
            return adoptExisting(existing, item, chapter);
        }
        try {
            itemMapper.insert(item);
        } catch (DuplicateKeyException e) {
            // 与对账并发：资源 / 作业的唯一键已先一步落库，改为接管那一行
            ChapterItem racing = itemReferencingSameTarget(item);
            if (racing == null) {
                throw e;
            }
            return adoptExisting(racing, item, chapter);
        }
        bindReferences(item);
        // V47：新建的是作业型任务点时，历史提交记录此刻才有了映射目标——
        // 把它搬进 chapter_item_progress，避免旧提交记录对应的完成态凭空消失。
        legacyBackfill.backfillForCourse(item.getCourseId());
        return item;
    }

    /** 把既有任务点搬到本章并以本次入参覆盖其编排字段（ID 不变，学生进度不丢）。 */
    private ChapterItem adoptExisting(ChapterItem existing, ChapterItem incoming, CourseChapter chapter) {
        existing.setItemType(incoming.getItemType());
        existing.setChapterId(chapter.getId());
        existing.setCourseId(chapter.getCourseId());
        existing.setOrderIndex(incoming.getOrderIndex());
        existing.setTitle(incoming.getTitle());
        existing.setMaxAttempts(0);
        existing.setTimeLimit(incoming.getTimeLimit() == null ? Integer.valueOf(0) : incoming.getTimeLimit());
        existing.setIsTaskPoint(incoming.getIsTaskPoint());
        existing.setRequiredValue(incoming.getRequiredValue());
        existing.setIsPublished(incoming.getIsPublished());
        itemMapper.updateById(existing);
        bindReferences(existing);
        return itemMapper.selectById(existing.getId());
    }

    /** 修改任务点；类型不可更改，其余字段整体覆盖（未传的可空字段会被清空）。 */
    @Transactional(rollbackFor = Exception.class)
    public ChapterItem update(Long itemId, ChapterItemSaveDTO dto, Authentication auth) {
        ChapterItem item = requireItem(itemId);
        CourseChapter chapter = requireChapter(item.getChapterId());
        courseAccessControl.assertCanManageCourseForWrite(chapter.getCourseId(), auth);
        String requestedType = normalizeType(dto.getItemType());
        if (requestedType == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "任务点类型不合法");
        }
        if (!requestedType.equals(item.getItemType())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "任务点类型不可更改；如需其他类型请新建");
        }
        Long previousResourceId = item.getResourceId();
        Long previousTaskId = item.getTaskId();
        int previousOrder = item.getOrderIndex() == null ? 0 : item.getOrderIndex();

        applyDto(item, dto, chapter.getCourseId());
        item.setOrderIndex(dto.getOrderIndex() != null ? dto.getOrderIndex() : previousOrder);

        ChapterItem conflict = itemReferencingSameTarget(item);
        if (conflict != null && !Objects.equals(conflict.getId(), item.getId())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "所选资料 / 作业已挂在其它章节，请直接编辑那一个任务点");
        }
        // 可空字段必须能被清空：updateById 会跳过 null，这里显式按列写入
        itemMapper.update(null, new LambdaUpdateWrapper<ChapterItem>()
                .eq(ChapterItem::getId, item.getId())
                .set(ChapterItem::getTitle, item.getTitle())
                .set(ChapterItem::getContent, item.getContent())
                .set(ChapterItem::getResourceId, item.getResourceId())
                .set(ChapterItem::getTaskId, item.getTaskId())
                .set(ChapterItem::getQuestionIds, item.getQuestionIds())
                .set(ChapterItem::getQuestionScores, item.getQuestionScores())
                .set(ChapterItem::getMaxAttempts, item.getMaxAttempts())
                .set(ChapterItem::getTimeLimit, item.getTimeLimit())
                .set(ChapterItem::getIsTaskPoint, item.getIsTaskPoint())
                .set(ChapterItem::getRequiredValue, item.getRequiredValue())
                .set(ChapterItem::getOrderIndex, item.getOrderIndex())
                .set(ChapterItem::getIsPublished, item.getIsPublished()));
        rebindReferences(item, previousResourceId, previousTaskId);
        if (ChapterItem.TYPE_PAGE.equals(item.getItemType()) && Boolean.TRUE.equals(item.getFromLegacyContent())) {
            mirrorLegacyContent(item.getChapterId(), item.getContent());
        }
        return itemMapper.selectById(item.getId());
    }

    /**
     * 删除任务点。引用型任务点同时解除资料 / 作业的章节绑定（否则对账会把它补回来）；
     * 旧正文迁入的图文被删除时清空旧正文，表示教师明确删除了这段内容。
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long itemId, Authentication auth) {
        ChapterItem item = requireItem(itemId);
        CourseChapter chapter = requireChapter(item.getChapterId());
        courseAccessControl.assertCanManageCourseForWrite(chapter.getCourseId(), auth);
        itemMapper.deleteById(itemId);
        unbindReferences(item);
        if (Boolean.TRUE.equals(item.getFromLegacyContent())) {
            mirrorLegacyContent(item.getChapterId(), null);
        }
    }

    /** 章节内任务点排序：只接受本章任务点，逐条写入新序号。 */
    @Transactional(rollbackFor = Exception.class)
    public void reorder(Long chapterId, ChapterItemReorderDTO dto, Authentication auth) {
        CourseChapter chapter = requireChapter(chapterId);
        courseAccessControl.assertCanManageCourseForWrite(chapter.getCourseId(), auth);
        for (ChapterItemReorderDTO.OrderItem order : dto.getOrderList()) {
            ChapterItem item = itemMapper.selectById(order.getId());
            if (item == null || !chapterId.equals(item.getChapterId())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "排序项包含不属于本章的任务点");
            }
        }
        for (ChapterItemReorderDTO.OrderItem order : dto.getOrderList()) {
            itemMapper.update(null, new LambdaUpdateWrapper<ChapterItem>()
                    .eq(ChapterItem::getId, order.getId())
                    .set(ChapterItem::getOrderIndex, order.getOrderIndex()));
        }
    }

    // ---------------------------------------------------------------- 载荷

    /** 按类型校验并写入载荷；每次都从干净载荷开始，避免改类型残留旧引用。 */
    private void applyDto(ChapterItem item, ChapterItemSaveDTO dto, Long courseId) {
        String type = normalizeType(dto.getItemType());
        if (type == null || !TYPES.contains(type)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "任务点类型不合法");
        }
        item.setItemType(type);
        item.setTitle(dto.getTitle() == null || dto.getTitle().isBlank() ? null : dto.getTitle().trim());
        item.setContent(null);
        item.setResourceId(null);
        item.setTaskId(null);
        item.setQuestionIds(null);
        item.setQuestionScores(null);
        item.setMaxAttempts(0);
        item.setTimeLimit(0);

        switch (type) {
            case ChapterItem.TYPE_PAGE -> item.setContent(dto.getContent() == null ? "" : dto.getContent());
            case ChapterItem.TYPE_VIDEO, ChapterItem.TYPE_DOCUMENT -> {
                if (dto.getResourceId() == null) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "请选择要加入章节的资料");
                }
                Resource resource = resourceService.getById(dto.getResourceId());
                if (resource == null || !courseId.equals(resource.getCourseId())) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "资料不存在或不属于本课程");
                }
                if (ChapterItem.TYPE_VIDEO.equals(type)
                        && !ChapterItemRules.isVideo(resource.getFileType(), resource.getFileName())) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "所选资料不是视频，请改用「文档」类型");
                }
                item.setResourceId(resource.getId());
                if (item.getTitle() == null) {
                    item.setTitle(resource.getFileName());
                }
            }
            case ChapterItem.TYPE_ASSIGNMENT -> {
                if (dto.getTaskId() == null) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "请选择要加入章节的作业");
                }
                Task task = taskService.getById(dto.getTaskId());
                if (task == null || !courseId.equals(task.getCourseId())) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "作业不存在或不属于本课程");
                }
                item.setTaskId(task.getId());
                if (item.getTitle() == null) {
                    item.setTitle(task.getTitle());
                }
            }
            case ChapterItem.TYPE_QUIZ -> applyQuiz(item, dto, courseId);
            default -> {
                throw new BusinessException(ApiCode.BAD_REQUEST, "任务点类型不合法");
            }
        }

        boolean taskPoint = ChapterItemRules.taskPointForced(type)
                || (dto.getIsTaskPoint() != null ? dto.getIsTaskPoint() : ChapterItemRules.defaultTaskPoint(type));
        item.setIsTaskPoint(taskPoint);
        item.setRequiredValue(ChapterItemRules.normalizeRequiredValue(type, dto.getRequiredValue()));
        item.setIsPublished(dto.getIsPublished() == null || dto.getIsPublished());
    }

    private void applyQuiz(ChapterItem item, ChapterItemSaveDTO dto, Long courseId) {
        List<Long> questionIds = dto.getQuestionIds() == null ? List.of()
                : dto.getQuestionIds().stream().filter(Objects::nonNull).distinct().toList();
        if (questionIds.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "章节测验至少选择一道题");
        }
        if (questionIds.size() > ChapterItemRules.MAX_QUIZ_QUESTIONS) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "章节测验最多 " + ChapterItemRules.MAX_QUIZ_QUESTIONS + " 题");
        }
        Map<Long, Question> questions = new LinkedHashMap<>();
        for (Question question : questionService.listByIds(questionIds)) {
            questions.put(question.getId(), question);
        }
        Map<Long, BigDecimal> scores = new LinkedHashMap<>();
        for (Long questionId : questionIds) {
            Question question = questions.get(questionId);
            if (question == null || !courseId.equals(question.getCourseId())
                    || !Boolean.TRUE.equals(question.getIsActive())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "题目不存在、已停用或不属于本课程");
            }
            if (ChapterItemRules.quizTypeOf(question.getType()) == null) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "章节测验只支持单选 / 多选 / 判断 / 填空，暂不支持主观题");
            }
            BigDecimal score = dto.getQuestionScores() == null ? null : dto.getQuestionScores().get(questionId);
            if (score == null) {
                score = question.getScore() != null ? question.getScore() : BigDecimal.valueOf(5);
            }
            if (score.signum() <= 0 || score.compareTo(MAX_QUESTION_SCORE) > 0) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "题目分值须在 0–100 之间");
            }
            scores.put(questionId, score.setScale(2, RoundingMode.HALF_UP));
        }
        item.setQuestionIds(JsonUtils.toJson(questionIds));
        item.setQuestionScores(JsonUtils.toJson(scores));
        item.setMaxAttempts(dto.getMaxAttempts() == null ? 0 : Math.max(0, dto.getMaxAttempts()));
        item.setTimeLimit(dto.getTimeLimit() == null ? 0 : Math.max(0, dto.getTimeLimit()));
        if (item.getTitle() == null) {
            item.setTitle("章节测验");
        }
    }

    // ---------------------------------------------------------------- 引用绑定

    /**
     * 与本任务点指向同一资料 / 作业的既有任务点（不存在返回 null）。
     * 一个资料 / 作业至多一个任务点：不按章节、类型过滤，否则同章再次添加会放行到 insert 撞唯一键，
     * 撞键后的兜底查找也会拿到同一个「无冲突」结论而把异常直接抛给调用方。
     */
    private ChapterItem itemReferencingSameTarget(ChapterItem item) {
        if (item.getResourceId() != null) {
            return itemMapper.selectOne(new LambdaQueryWrapper<ChapterItem>()
                    .eq(ChapterItem::getResourceId, item.getResourceId()).last("LIMIT 1"));
        }
        if (item.getTaskId() != null) {
            return itemMapper.selectOne(new LambdaQueryWrapper<ChapterItem>()
                    .eq(ChapterItem::getTaskId, item.getTaskId()).last("LIMIT 1"));
        }
        return null;
    }

    private void bindReferences(ChapterItem item) {
        if (item.getResourceId() != null) {
            Resource resource = resourceService.getById(item.getResourceId());
            if (resource != null && !Objects.equals(resource.getChapterId(), item.getChapterId())) {
                resource.setChapterId(item.getChapterId());
                resourceService.updateById(resource);
            }
        }
        if (item.getTaskId() != null) {
            Task task = taskService.getById(item.getTaskId());
            if (task != null && !Objects.equals(task.getChapterId(), item.getChapterId())) {
                task.setChapterId(item.getChapterId());
                taskService.updateById(task);
            }
        }
    }

    /** 引用变更后：旧引用解除章节绑定，新引用绑定到任务点所在章节。 */
    private void rebindReferences(ChapterItem item, Long previousResourceId, Long previousTaskId) {
        if (previousResourceId != null && !Objects.equals(previousResourceId, item.getResourceId())) {
            unbindResource(previousResourceId);
        }
        if (previousTaskId != null && !Objects.equals(previousTaskId, item.getTaskId())) {
            unbindTask(previousTaskId);
        }
        bindReferences(item);
    }

    private void unbindReferences(ChapterItem item) {
        if (item.getResourceId() != null) {
            unbindResource(item.getResourceId());
        }
        if (item.getTaskId() != null) {
            unbindTask(item.getTaskId());
        }
    }

    private void unbindResource(Long resourceId) {
        Resource resource = resourceId == null ? null : resourceService.getById(resourceId);
        if (resource != null) {
            resource.setChapterId(null);
            // updateById 跳过 null：解除绑定必须显式置空
            resourceService.update(new LambdaUpdateWrapper<Resource>()
                    .eq(Resource::getId, resourceId)
                    .set(Resource::getChapterId, null));
        }
    }

    private void unbindTask(Long taskId) {
        Task task = taskId == null ? null : taskService.getById(taskId);
        if (task != null) {
            taskService.update(new LambdaUpdateWrapper<Task>()
                    .eq(Task::getId, taskId)
                    .set(Task::getChapterId, null));
        }
    }

    private void mirrorLegacyContent(Long chapterId, String content) {
        chapterService.update(new LambdaUpdateWrapper<CourseChapter>()
                .eq(CourseChapter::getId, chapterId)
                .set(CourseChapter::getContent, content));
    }

    // ---------------------------------------------------------------- 读取

    /** 类型编码归一；缺失或空白返回 null（新增与修改同一口径）。 */
    private static String normalizeType(String raw) {
        return raw == null || raw.isBlank() ? null : raw.trim().toUpperCase(Locale.ROOT);
    }

    public CourseChapter requireChapter(Long chapterId) {
        CourseChapter chapter = chapterId == null ? null : chapterService.getById(chapterId);
        if (chapter == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "章节不存在");
        }
        return chapter;
    }

    public ChapterItem requireItem(Long itemId) {
        ChapterItem item = itemId == null ? null : itemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "任务点不存在");
        }
        return item;
    }
}
