package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.learning.model.ChapterQuizAttempt;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.Submission;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.course.infrastructure.ChapterUnlockStateMapper;
import com.aicourse.learning.infrastructure.ChapterQuizAttemptMapper;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.chapter.ChapterItemViewComponent.Resolved;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 章节学习大纲协作者：章节树 + 任务点 + 完成度，教师视角与学生视角共用一套组装。
 *
 * <p>「已完成任务点 x / y」只数<b>计入任务点</b>且对学生可见的任务点；章节 / 任务点的可见性规则在
 * {@link ChapterItemViewComponent#visibleToStudents}。<b>完成态只有 {@code chapter_item_progress} 一个真相源</b>
 * （V47 起）：旧表 {@code task_completions} / {@code learning_records} 已降级为只读历史，其历史完成态
 * 由 V47 迁移与对账时的回填搬进本表，不再被直接读取；作业型任务点的提交记录只用于展示
 * （提交状态 / 得分），不再参与完成判定。</p>
 */
@Component
public class ChapterOutlineComponent {

    private static final Comparator<CourseChapter> CHAPTER_ORDER = Comparator
            .comparing((CourseChapter chapter) -> chapter.getOrderIndex() == null
                    ? Integer.valueOf(Integer.MAX_VALUE) : chapter.getOrderIndex())
            .thenComparing(chapter -> chapter.getId() == null ? Long.valueOf(Long.MAX_VALUE) : chapter.getId());

    private final CourseChapterService chapterService;
    private final ChapterItemReconcileComponent reconcileComponent;
    private final ChapterItemViewComponent view;
    private final ChapterItemProgressMapper progressMapper;
    private final ChapterQuizAttemptMapper attemptMapper;
    private final SubmissionService submissionService;
    private final CourseEnrollmentService enrollmentService;
    private final CourseService courseService;
    private final ChapterUnlockStateMapper unlockStateMapper;

    public ChapterOutlineComponent(CourseChapterService chapterService,
                                   ChapterItemReconcileComponent reconcileComponent,
                                   ChapterItemViewComponent view,
                                   ChapterItemProgressMapper progressMapper,
                                   ChapterQuizAttemptMapper attemptMapper,
                                   SubmissionService submissionService,
                                   CourseEnrollmentService enrollmentService,
                                   CourseService courseService,
                                   ChapterUnlockStateMapper unlockStateMapper) {
        this.chapterService = chapterService;
        this.reconcileComponent = reconcileComponent;
        this.view = view;
        this.progressMapper = progressMapper;
        this.attemptMapper = attemptMapper;
        this.submissionService = submissionService;
        this.enrollmentService = enrollmentService;
        this.courseService = courseService;
        this.unlockStateMapper = unlockStateMapper;
    }

    /** 教师 / 管理员视角：全部章节（含未发布）与全部任务点，附班级完成人数。 */
    @Transactional(readOnly = true)
    public Map<String, Object> teacherOutline(Long courseId) {
        List<CourseChapter> chapters = chaptersOf(courseId);
        Map<Long, List<ChapterItem>> itemsByChapter = reconcileComponent.itemsByChapter(courseId);
        List<ChapterItem> items = itemsByChapter.values().stream().flatMap(List::stream).toList();
        Resolved resolved = view.resolve(items, false);
        Map<Long, Long> completedByItem = completedCountByItem(items);
        long studentCount = approvedStudentCount(courseId);

        int taskPointTotal = 0;
        List<Map<String, Object>> tree = new ArrayList<>();
        for (CourseChapter chapter : chapters) {
            List<Map<String, Object>> itemMaps = new ArrayList<>();
            for (ChapterItem item : itemsByChapter.getOrDefault(chapter.getId(), Collections.emptyList())) {
                Map<String, Object> itemMap = view.toMap(item, resolved, false);
                // 完成人数只认 chapter_item_progress（V47 起唯一完成态真相源）
                long done = completedByItem.getOrDefault(item.getId(), 0L);
                itemMap.put("completedCount", done);
                itemMap.put("completionRate", studentCount > 0 ? round(done * 100.0 / studentCount) : 0);
                itemMaps.add(itemMap);
            }
            long chapterTaskPoints = itemMaps.stream().filter(map -> Boolean.TRUE.equals(map.get("isTaskPoint"))).count();
            taskPointTotal += (int) chapterTaskPoints;
            Map<String, Object> node = chapterNode(chapter);
            node.put("items", itemMaps);
            node.put("taskPointTotal", chapterTaskPoints);
            tree.add(node);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("courseId", courseId);
        result.put("studentCount", studentCount);
        result.put("taskPointTotal", taskPointTotal);
        result.put("chapters", buildTree(tree));
        return result;
    }

    /**
     * 学生可读：已审批选课，或课程仍开放可见（ACTIVE 且未停用）——与 {@code GET /chapters/course/{id}} 同口径，
     * 不另写一份成员关系规则。未选课的访问者能看大纲，但没有完成态。
     */
    public void assertStudentReadable(Long userId, Long courseId) {
        Course course = courseId == null ? null : courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
        }
        boolean enrolled = enrollmentService.hasApprovedEnrollment(userId, courseId);
        boolean open = "ACTIVE".equals(course.getStatus()) && Boolean.TRUE.equals(course.getIsActive());
        if (!enrolled && !open) {
            throw new BusinessException(ApiCode.FORBIDDEN, "尚未加入该课程，无权查看课程章节");
        }
    }

    /**
     * 学生按章节的任务点完成数/总数。
     *
     * <p>与 {@link #studentOutline} 的区别：这里不按“章节是否发布”过滤，因为真实课程存在
     * 知识点挂在教材章节、任务点挂在未发布副本章节的双轨数据；图谱学情需要按任务点真实
     * 记录显示完成率，不能因目录发布状态把整门课判成 0。分母仍只数已发布且计入任务点的条目。</p>
     */
    @Transactional(readOnly = true)
    public Map<Long, ChapterTaskPointProgress> taskPointCompletion(Long userId, Long courseId) {
        if (courseId == null) {
            return Collections.emptyMap();
        }
        Map<Long, List<ChapterItem>> taskPointsByChapter = new HashMap<>();
        List<Long> itemIds = new ArrayList<>();
        for (Map.Entry<Long, List<ChapterItem>> entry
                : reconcileComponent.itemsByChapter(courseId).entrySet()) {
            for (ChapterItem item : entry.getValue()) {
                if (Boolean.TRUE.equals(item.getIsTaskPoint())
                        && Boolean.TRUE.equals(item.getIsPublished()) && item.getId() != null) {
                    taskPointsByChapter.computeIfAbsent(entry.getKey(), key -> new ArrayList<>()).add(item);
                    itemIds.add(item.getId());
                }
            }
        }
        Set<Long> completedItemIds = new HashSet<>();
        if (userId != null && !itemIds.isEmpty()) {
            for (ChapterItemProgress progress : progressMapper.selectList(
                    new LambdaQueryWrapper<ChapterItemProgress>()
                            .eq(ChapterItemProgress::getStudentId, userId)
                            .eq(ChapterItemProgress::getCourseId, courseId)
                            .eq(ChapterItemProgress::getCompleted, true)
                            .in(ChapterItemProgress::getItemId, itemIds))) {
                completedItemIds.add(progress.getItemId());
            }
        }
        Map<Long, ChapterTaskPointProgress> result = new HashMap<>();
        taskPointsByChapter.forEach((chapterId, items) -> result.put(chapterId,
                new ChapterTaskPointProgress(
                        (int) items.stream().filter(item -> completedItemIds.contains(item.getId())).count(),
                        items.size())));
        return result;
    }

    /** 章节任务点完成数/总数（图谱学情桥接用，不暴露给前端）。 */
    public record ChapterTaskPointProgress(int done, int total) {
    }

    /**
     * 班级维度批量取“已发布章节 + 学生可见任务点”的完成数/总数。
     *
     * <p>与 {@link #studentOutline} 的章节完成口径一致，但把章节树、可见性与任务点集合只算一次，
     * 完成记录按学生一次查出；班级 60 人时不再逐人重建整棵章节树。</p>
     */
    @Transactional(readOnly = true)
    public Map<Long, Map<Long, ChapterTaskPointProgress>> taskPointCompletionForStudents(
            Long courseId, java.util.Collection<Long> studentIds) {
        if (courseId == null || studentIds == null || studentIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> ids = studentIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        List<CourseChapter> chapters = chaptersOf(courseId).stream()
                .filter(chapter -> Boolean.TRUE.equals(chapter.getIsPublished()))
                .toList();
        Map<Long, List<ChapterItem>> itemsByChapter = reconcileComponent.itemsByChapter(courseId);
        List<ChapterItem> visible = chapters.stream()
                .flatMap(chapter -> itemsByChapter.getOrDefault(chapter.getId(),
                        Collections.emptyList()).stream())
                .toList();
        Resolved resolved = view.resolve(visible, false);

        Map<Long, List<ChapterItem>> taskPointsByChapter = new HashMap<>();
        List<Long> itemIds = new ArrayList<>();
        collectTaskPoints(chapters, itemsByChapter, resolved, taskPointsByChapter, itemIds);
        if (itemIds.isEmpty()) {
            // 与 studentOutline 的回退口径一致：教材章节未发布、任务点挂在副本章节时，
            // 改用全部章节中“已发布任务点”，不再按学生可见性过滤（与 taskPointCompletion 同口径）。
            chapters = chaptersOf(courseId);
            taskPointsByChapter.clear();
            for (CourseChapter chapter : chapters) {
                for (ChapterItem item : itemsByChapter.getOrDefault(chapter.getId(),
                        Collections.emptyList())) {
                    if (Boolean.TRUE.equals(item.getIsTaskPoint())
                            && Boolean.TRUE.equals(item.getIsPublished()) && item.getId() != null) {
                        taskPointsByChapter.computeIfAbsent(chapter.getId(),
                                key -> new ArrayList<>()).add(item);
                        itemIds.add(item.getId());
                    }
                }
            }
        }

        Map<Long, Set<Long>> completedByStudent = new HashMap<>();
        if (!itemIds.isEmpty()) {
            for (ChapterItemProgress progress : progressMapper.selectList(
                    new LambdaQueryWrapper<ChapterItemProgress>()
                            .in(ChapterItemProgress::getStudentId, ids)
                            .eq(ChapterItemProgress::getCourseId, courseId)
                            .eq(ChapterItemProgress::getCompleted, true)
                            .in(ChapterItemProgress::getItemId, itemIds))) {
                if (progress.getStudentId() != null && progress.getItemId() != null) {
                    completedByStudent.computeIfAbsent(progress.getStudentId(),
                            key -> new HashSet<>()).add(progress.getItemId());
                }
            }
        }

        Map<Long, Map<Long, ChapterTaskPointProgress>> result = new LinkedHashMap<>();
        for (Long studentId : ids) {
            Set<Long> completed = completedByStudent.getOrDefault(studentId, Collections.emptySet());
            Map<Long, ChapterTaskPointProgress> byChapter = new LinkedHashMap<>();
            taskPointsByChapter.forEach((chapterId, items) -> byChapter.put(chapterId,
                    new ChapterTaskPointProgress(
                            (int) items.stream().filter(item -> completed.contains(item.getId())).count(),
                            items.size())));
            result.put(studentId, byChapter);
        }
        return result;
    }

    private void collectTaskPoints(List<CourseChapter> chapters,
                                   Map<Long, List<ChapterItem>> itemsByChapter,
                                   Resolved resolved,
                                   Map<Long, List<ChapterItem>> taskPointsByChapter,
                                   List<Long> itemIds) {
        for (CourseChapter chapter : chapters) {
            for (ChapterItem item : itemsByChapter.getOrDefault(chapter.getId(),
                    Collections.emptyList())) {
                if (view.visibleToStudents(item, resolved)
                        && Boolean.TRUE.equals(item.getIsTaskPoint()) && item.getId() != null) {
                    taskPointsByChapter.computeIfAbsent(chapter.getId(), key -> new ArrayList<>())
                            .add(item);
                    itemIds.add(item.getId());
                }
            }
        }
    }

    /** 学生视角：已发布章节 + 可见任务点，附本人完成态与课程级完成度。 */
    @Transactional(readOnly = true)
    public Map<String, Object> studentOutline(Long userId, Long courseId) {
        List<CourseChapter> chapters = chaptersOf(courseId).stream()
                .filter(chapter -> Boolean.TRUE.equals(chapter.getIsPublished()))
                .toList();
        Map<Long, List<ChapterItem>> itemsByChapter = reconcileComponent.itemsByChapter(courseId);
        List<ChapterItem> visible = chapters.stream()
                .flatMap(chapter -> itemsByChapter.getOrDefault(chapter.getId(), Collections.emptyList()).stream())
                .toList();
        Resolved resolved = view.resolve(visible, false);
        Map<Long, Map<String, Object>> states = studentStates(userId, courseId,
                visible.stream().filter(item -> view.visibleToStudents(item, resolved)).toList(), resolved);

        int total = 0;
        int done = 0;
        List<Map<String, Object>> tree = new ArrayList<>();
        for (CourseChapter chapter : chapters) {
            List<Map<String, Object>> itemMaps = new ArrayList<>();
            int chapterTotal = 0;
            int chapterDone = 0;
            for (ChapterItem item : itemsByChapter.getOrDefault(chapter.getId(), Collections.emptyList())) {
                if (!view.visibleToStudents(item, resolved)) {
                    continue;
                }
                Map<String, Object> itemMap = view.toMap(item, resolved, false);
                itemMap.putAll(states.getOrDefault(item.getId(), Collections.emptyMap()));
                if (Boolean.TRUE.equals(itemMap.get("isTaskPoint"))) {
                    chapterTotal++;
                    if (Boolean.TRUE.equals(itemMap.get("completed"))) {
                        chapterDone++;
                    }
                }
                itemMaps.add(itemMap);
            }
            total += chapterTotal;
            done += chapterDone;
            Map<String, Object> node = chapterNode(chapter);
            node.put("items", itemMaps);
            node.put("taskPointTotal", chapterTotal);
            node.put("taskPointDone", chapterDone);
            node.put("allDone", chapterTotal > 0 && chapterDone == chapterTotal);
            tree.add(node);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("courseId", courseId);
        result.put("taskPointTotal", total);
        result.put("taskPointDone", done);
        result.put("completionPercent", total == 0 ? 0 : Math.round(done * 100.0 / total));
        Course course = courseService.getById(courseId);
        boolean sequentialUnlock = course != null && Boolean.TRUE.equals(course.getSequentialUnlock());
        List<Long> rawExemptions = userId == null ? null
                : unlockStateMapper.selectExemptChapterIds(courseId, userId);
        Set<Long> studentExemptions = rawExemptions == null ? Collections.emptySet() : new HashSet<>(rawExemptions);
        Double masteryAvg = userId == null ? null : unlockStateMapper.selectMasteryAverage(courseId, userId);
        List<Map<String, Object>> treeNodes = buildTree(tree);
        applyUnlockLocks(treeNodes, sequentialUnlock, chapters, studentExemptions, masteryAvg);
        result.put("sequentialUnlock", sequentialUnlock);
        result.put("masteryAverage", masteryAvg == null ? null : round(masteryAvg * 100));
        result.put("chapters", treeNodes);
        return result;
    }

    /**
     * 章节解锁状态平铺视图（L2-01 规则查询）。与 {@link #studentOutline}、{@link #assertChapterUnlocked}
     * 共用同一套解锁判定，保证「规则查询」与真实入口拦截不会各说各话。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> chapterAccess(Long userId, Long courseId) {
        Map<String, Object> outline = studentOutline(userId, courseId);
        List<Map<String, Object>> flat = new ArrayList<>();
        flattenChapterAccess(asChapterList(outline.get("chapters")), flat);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("courseId", courseId);
        out.put("chapters", flat);
        out.put("masteryAverage", outline.get("masteryAverage"));
        return out;
    }

    @SuppressWarnings("unchecked")
    private void flattenChapterAccess(List<Map<String, Object>> nodes, List<Map<String, Object>> out) {
        if (nodes == null) {
            return;
        }
        for (Map<String, Object> node : nodes) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", node.get("id"));
            row.put("title", node.get("title"));
            row.put("order_index", node.get("orderIndex"));
            row.put("unlock_mode", node.get("unlockModeConfigured"));
            row.put("unlock_threshold", node.get("unlockThreshold"));
            row.put("mode", node.get("unlockMode"));
            row.put("unlocked", !Boolean.TRUE.equals(node.get("locked")));
            row.put("exempt", Boolean.TRUE.equals(node.get("exempt")));
            out.add(row);
            flattenChapterAccess(asChapterList(node.get("children")), out);
        }
    }

    /**
     * 学生章节入口拦截（L0-03）：课程开启顺序解锁时，未解锁章节直接 403。
     * 教师/管理端不调用本方法；学生接口的章节内取题、提交、进度上报同样经此校验。
     */
    @Transactional(readOnly = true)
    public void assertChapterUnlocked(Long userId, Long courseId, Long chapterId) {
        if (courseId == null || chapterId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "课程或章节参数缺失");
        }
        Course course = courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
        }
        CourseChapter chapter = chapterService.getById(chapterId);
        if (chapter == null || !Objects.equals(chapter.getCourseId(), courseId)) {
            throw new BusinessException(ApiCode.NOT_FOUND, "章节不存在");
        }
        boolean courseSequential = Boolean.TRUE.equals(course.getSequentialUnlock());
        boolean explicitMode = chapter.getUnlockMode() != null && !chapter.getUnlockMode().isBlank();
        if (!courseSequential && !explicitMode) {
            return;
        }
        Map<String, Object> outline = studentOutline(userId, courseId);
        Map<String, Object> node = findChapterNode(asChapterList(outline.get("chapters")), chapterId);
        if (node != null && Boolean.TRUE.equals(node.get("locked"))) {
            Object reason = node.get("lockReason");
            throw new BusinessException(ApiCode.FORBIDDEN,
                    reason != null ? String.valueOf(reason) : "章节尚未解锁");
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> asChapterList(Object value) {
        return value instanceof List<?> list ? (List<Map<String, Object>>) list : Collections.emptyList();
    }

    private static Map<String, Object> findChapterNode(List<Map<String, Object>> nodes, Long chapterId) {
        if (nodes == null) {
            return null;
        }
        for (Map<String, Object> node : nodes) {
            Object id = node.get("id");
            if (id instanceof Number number && number.longValue() == chapterId) {
                return node;
            }
            Map<String, Object> nested = findChapterNode(asChapterList(node.get("children")), chapterId);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    /**
     * 章节解锁门禁（L0-03 + L2-01）：章节级 OPEN/SEQUENTIAL/MASTERY，缺省回退课程级顺序解锁；
     * 支持旧 {@code unlock_exempt} 与学生级豁免，MASTERY 用课程内学生知识点掌握度均值判断。
     * 父章节锁定时，其子章节一并锁定；免锁也只在所属层级内生效。
     */
    private void applyUnlockLocks(List<Map<String, Object>> siblings, boolean courseSequential,
                                  List<CourseChapter> chapters, Set<Long> studentExemptions,
                                  Double masteryAvg) {
        if (siblings == null || siblings.isEmpty()) {
            return;
        }
        Map<Long, CourseChapter> byId = chapters.stream()
                .filter(chapter -> chapter.getId() != null)
                .collect(Collectors.toMap(CourseChapter::getId, Function.identity(), (a, b) -> a));
        applyUnlockLocks(siblings, courseSequential, byId, studentExemptions, masteryAvg, true);
    }

    private void applyUnlockLocks(List<Map<String, Object>> siblings, boolean courseSequential,
                                  Map<Long, CourseChapter> chapterById, Set<Long> studentExemptions,
                                  Double masteryAvg, boolean parentUnlocked) {
        boolean previousDone = true;
        for (Map<String, Object> node : siblings) {
            Object rawId = node.get("id");
            Long id = rawId instanceof Number number ? number.longValue() : null;
            CourseChapter chapter = id == null ? null : chapterById.get(id);
            String mode = resolveUnlockMode(chapter, courseSequential);
            boolean legacyExempt = chapter != null && Boolean.TRUE.equals(chapter.getUnlockExempt())
                    && "SEQUENTIAL".equals(mode);
            boolean exempt = legacyExempt || (id != null && studentExemptions.contains(id));
            boolean unlocked;
            if (!parentUnlocked) {
                unlocked = false;
            } else if (exempt || "OPEN".equals(mode)) {
                unlocked = true;
            } else if ("SEQUENTIAL".equals(mode)) {
                unlocked = previousDone;
            } else if ("MASTERY".equals(mode)) {
                double threshold = chapter != null && chapter.getUnlockThreshold() != null
                        ? chapter.getUnlockThreshold().doubleValue() : 60.0;
                unlocked = masteryAvg != null && masteryAvg * 100 >= threshold;
            } else {
                unlocked = true;
            }
            node.put("locked", !unlocked);
            node.put("lockReason", unlocked ? null
                    : ("MASTERY".equals(mode)
                    ? "掌握度达到 " + formatThreshold(chapter) + "% 后解锁"
                    : "完成上一章节后解锁"));
            node.put("unlockModeConfigured", chapter != null ? chapter.getUnlockMode() : null);
            node.put("unlockMode", mode);
            node.put("unlockThreshold", chapter != null ? chapter.getUnlockThreshold() : null);
            node.put("exempt", exempt);
            boolean selfDone = Boolean.TRUE.equals(node.get("allDone"))
                    || ((Number) node.getOrDefault("taskPointTotal", 0)).intValue() == 0;
            applyUnlockLocks(asChapterList(node.get("children")), courseSequential, chapterById,
                    studentExemptions, masteryAvg, unlocked);
            previousDone = previousDone && selfDone;
        }
    }

    private static String resolveUnlockMode(CourseChapter chapter, boolean courseSequential) {
        String configured = chapter != null ? chapter.getUnlockMode() : null;
        if (configured != null && !configured.isBlank()) {
            return configured.trim().toUpperCase(java.util.Locale.ROOT);
        }
        return courseSequential ? "SEQUENTIAL" : "OPEN";
    }

    private static String formatThreshold(CourseChapter chapter) {
        BigDecimal threshold = chapter != null ? chapter.getUnlockThreshold() : null;
        if (threshold == null) {
            return "60";
        }
        return threshold.stripTrailingZeros().toPlainString();
    }

    /**
     * 章节学习页数据：本章任务点（教师取全量并附完成人数；学生取可见项并附本人进度）+ 上一节 / 下一节。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> chapterItems(Long chapterId, boolean studentView, Long userId) {
        CourseChapter chapter = chapterService.getById(chapterId);
        if (chapter == null) {
            return null;
        }
        List<ChapterItem> items = reconcileComponent.itemsByChapter(chapter.getCourseId())
                .getOrDefault(chapterId, Collections.emptyList());
        Resolved resolved = view.resolve(items, false);
        List<Map<String, Object>> itemMaps = new ArrayList<>();
        Map<String, Object> result = new LinkedHashMap<>();
        if (studentView) {
            List<ChapterItem> visible = items.stream().filter(item -> view.visibleToStudents(item, resolved)).toList();
            Map<Long, Map<String, Object>> states = studentStates(userId, chapter.getCourseId(), visible, resolved);
            for (ChapterItem item : visible) {
                Map<String, Object> itemMap = view.toMap(item, resolved, true);
                itemMap.putAll(states.getOrDefault(item.getId(), Collections.emptyMap()));
                itemMaps.add(itemMap);
            }
        } else {
            Map<Long, Long> completedByItem = completedCountByItem(items);
            long studentCount = approvedStudentCount(chapter.getCourseId());
            for (ChapterItem item : items) {
                Map<String, Object> itemMap = view.toMap(item, resolved, true);
                // 完成人数只认 chapter_item_progress（V47 起唯一完成态真相源）
                long done = completedByItem.getOrDefault(item.getId(), 0L);
                itemMap.put("completedCount", done);
                itemMap.put("completionRate", studentCount > 0 ? round(done * 100.0 / studentCount) : 0);
                itemMaps.add(itemMap);
            }
            result.put("studentCount", studentCount);
        }
        result.put("chapter", chapterNode(chapter));
        result.put("items", itemMaps);
        List<Long> sequence = chapterSequence(chapter.getCourseId(), studentView);
        int index = sequence.indexOf(chapterId);
        result.put("prevChapterId", index > 0 ? sequence.get(index - 1) : null);
        result.put("nextChapterId", index >= 0 && index < sequence.size() - 1 ? sequence.get(index + 1) : null);
        return result;
    }

    // ---------------------------------------------------------------- 学生完成态

    /** 每个任务点的学生态：完成标记、媒体进度、作业提交态、测验作答概况。 */
    public Map<Long, Map<String, Object>> studentStates(Long userId, Long courseId,
                                                        List<ChapterItem> items, Resolved resolved) {
        Map<Long, Map<String, Object>> states = new HashMap<>();
        if (userId == null || items == null || items.isEmpty()) {
            return states;
        }
        List<Long> itemIds = items.stream().map(ChapterItem::getId).filter(Objects::nonNull).toList();
        Map<Long, ChapterItemProgress> progress = new HashMap<>();
        if (!itemIds.isEmpty()) {
            for (ChapterItemProgress row : progressMapper.selectList(new LambdaQueryWrapper<ChapterItemProgress>()
                    .eq(ChapterItemProgress::getStudentId, userId)
                    .in(ChapterItemProgress::getItemId, itemIds))) {
                progress.put(row.getItemId(), row);
            }
        }

        // 作业：展示最近一次提交的状态与得分（完成态只认 chapter_item_progress，提交记录仅作展示）
        List<Long> taskIds = items.stream()
                .filter(item -> ChapterItem.TYPE_ASSIGNMENT.equals(item.getItemType()) && item.getTaskId() != null)
                .map(ChapterItem::getTaskId).distinct().toList();
        Map<Long, Submission> latestByTask = new HashMap<>();
        Set<Long> submittedTasks = new HashSet<>();
        if (!taskIds.isEmpty()) {
            for (Submission submission : submissionService.list(new LambdaQueryWrapper<Submission>()
                    .eq(Submission::getStudentId, userId)
                    .in(Submission::getTaskId, taskIds)
                    .ne(Submission::getStatus, SubmissionStatus.DRAFT))) {
                submittedTasks.add(submission.getTaskId());
                Submission current = latestByTask.get(submission.getTaskId());
                if (current == null || newer(submission, current)) {
                    latestByTask.put(submission.getTaskId(), submission);
                }
            }
        }

        // 章节测验：作答次数、最好成绩、最近一次成绩
        List<Long> quizItemIds = items.stream()
                .filter(item -> ChapterItem.TYPE_QUIZ.equals(item.getItemType()))
                .map(ChapterItem::getId).filter(Objects::nonNull).toList();
        Map<Long, List<ChapterQuizAttempt>> attemptsByItem = new HashMap<>();
        if (!quizItemIds.isEmpty()) {
            for (ChapterQuizAttempt attempt : attemptMapper.selectList(new LambdaQueryWrapper<ChapterQuizAttempt>()
                    .eq(ChapterQuizAttempt::getStudentId, userId)
                    .in(ChapterQuizAttempt::getItemId, quizItemIds)
                    .orderByAsc(ChapterQuizAttempt::getAttemptNo))) {
                attemptsByItem.computeIfAbsent(attempt.getItemId(), key -> new ArrayList<>()).add(attempt);
            }
        }

        for (ChapterItem item : items) {
            if (item.getId() == null) {
                continue;
            }
            ChapterItemProgress row = progress.get(item.getId());
            boolean completed = false;
            Map<String, Object> state = new LinkedHashMap<>();
            if (row != null) {
                completed = Boolean.TRUE.equals(row.getCompleted());
                state.put("completedAt", row.getCompletedAt() != null ? row.getCompletedAt().toString() : null);
                state.put("watchedSeconds", nz(row.getWatchedSeconds()));
                state.put("lastPosition", nz(row.getLastPosition()));
                state.put("totalDuration", nz(row.getTotalDuration()));
                state.put("dwellSeconds", nz(row.getDwellSeconds()));
            } else {
                state.put("completedAt", null);
                state.put("watchedSeconds", 0);
                state.put("lastPosition", 0);
                state.put("totalDuration", 0);
                state.put("dwellSeconds", 0);
            }
            if (ChapterItem.TYPE_ASSIGNMENT.equals(item.getItemType()) && item.getTaskId() != null) {
                // 完成态只认 chapter_item_progress：作业型任务点「提交即完成」的回写见
                // ChapterItemProgressComponent#markAssignmentSubmitted；历史完成态由 V47 迁移
                // 与对账回填搬入新表。提交记录在这里只用于展示提交状态与得分。
                boolean submitted = submittedTasks.contains(item.getTaskId());
                Submission latest = latestByTask.get(item.getTaskId());
                state.put("submitted", submitted);
                state.put("submissionStatus", latest != null ? latest.getStatus() : null);
                state.put("submissionScore", latest != null ? latest.getScore() : null);
            }
            if (ChapterItem.TYPE_QUIZ.equals(item.getItemType())) {
                List<ChapterQuizAttempt> attempts = attemptsByItem.getOrDefault(item.getId(), Collections.emptyList());
                BigDecimal best = null;
                BigDecimal last = null;
                for (ChapterQuizAttempt attempt : attempts) {
                    if (attempt.getTotalScore() != null && (best == null || attempt.getTotalScore().compareTo(best) > 0)) {
                        best = attempt.getTotalScore();
                    }
                    last = attempt.getTotalScore();
                }
                int maxAttempts = item.getMaxAttempts() == null ? 0 : item.getMaxAttempts();
                state.put("attemptCount", attempts.size());
                state.put("bestScore", best);
                state.put("lastScore", last);
                state.put("canRetake", maxAttempts == 0 || attempts.size() < maxAttempts);
            }
            state.put("completed", completed);
            states.put(item.getId(), state);
        }
        return states;
    }

    private boolean newer(Submission candidate, Submission current) {
        if (candidate.getAttemptNumber() != null || current.getAttemptNumber() != null) {
            int candidateAttempt = candidate.getAttemptNumber() == null ? 0 : candidate.getAttemptNumber();
            int currentAttempt = current.getAttemptNumber() == null ? 0 : current.getAttemptNumber();
            return candidateAttempt > currentAttempt;
        }
        return true;
    }

    // ---------------------------------------------------------------- 统计

    /** 每个任务点的完成人数（{@code chapter_item_progress.completed = 1}）。 */
    public Map<Long, Long> completedCountByItem(List<ChapterItem> items) {
        List<Long> itemIds = items.stream().map(ChapterItem::getId).filter(Objects::nonNull).toList();
        if (itemIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Long> counts = new HashMap<>();
        for (Map<String, Object> row : progressMapper.selectMaps(new QueryWrapper<ChapterItemProgress>()
                .select("item_id AS itemId", "COUNT(*) AS cnt")
                .in("item_id", itemIds)
                .eq("completed", 1)
                .groupBy("item_id"))) {
            counts.put(((Number) row.get("itemId")).longValue(), ((Number) row.get("cnt")).longValue());
        }
        return counts;
    }

    public long approvedStudentCount(Long courseId) {
        return enrollmentService.count(new LambdaQueryWrapper<CourseEnrollment>()
                .eq(CourseEnrollment::getCourseId, courseId)
                .eq(CourseEnrollment::getIsActive, true)
                .eq(CourseEnrollment::getApprovalStatus, "APPROVED"));
    }

    // ---------------------------------------------------------------- 树

    /** 已发布（或全部）章节的前序序列，供「上一节 / 下一节」。 */
    public List<Long> chapterSequence(Long courseId, boolean publishedOnly) {
        return chaptersOf(courseId).stream()
                .filter(chapter -> !publishedOnly || Boolean.TRUE.equals(chapter.getIsPublished()))
                .map(CourseChapter::getId).filter(Objects::nonNull).toList();
    }

    private List<CourseChapter> chaptersOf(Long courseId) {
        return chapterService.list(new LambdaQueryWrapper<CourseChapter>()
                        .eq(CourseChapter::getCourseId, courseId))
                .stream().sorted(CHAPTER_ORDER).toList();
    }

    private Map<String, Object> chapterNode(CourseChapter chapter) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", chapter.getId());
        node.put("title", chapter.getTitle());
        node.put("orderIndex", chapter.getOrderIndex() != null ? chapter.getOrderIndex() : Integer.valueOf(0));
        node.put("duration", chapter.getDuration());
        node.put("isPublished", Boolean.TRUE.equals(chapter.getIsPublished()));
        node.put("unlockExempt", Boolean.TRUE.equals(chapter.getUnlockExempt()));
        node.put("parentId", chapter.getParentId());
        node.put("hasLegacyContent", chapter.getContent() != null && !chapter.getContent().isBlank());
        return node;
    }

    /** 平铺节点 → 两级树；父章节缺失时提升为根，避免节点从树上消失。 */
    private List<Map<String, Object>> buildTree(List<Map<String, Object>> nodes) {
        Map<Long, Map<String, Object>> byId = nodes.stream()
                .filter(node -> node.get("id") != null)
                .collect(Collectors.toMap(node -> ((Number) node.get("id")).longValue(), Function.identity(), (a, b) -> a, LinkedHashMap::new));
        List<Map<String, Object>> roots = new ArrayList<>();
        for (Map<String, Object> node : nodes) {
            Object rawParent = node.get("parentId");
            Long parentId = rawParent instanceof Number number ? number.longValue() : null;
            Map<String, Object> parent = parentId != null && parentId > 0 ? byId.get(parentId) : null;
            if (parent != null && parent != node) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children = (List<Map<String, Object>>) parent.computeIfAbsent("children", key -> new ArrayList<Map<String, Object>>());
                children.add(node);
            } else {
                roots.add(node);
            }
        }
        for (Map<String, Object> node : byId.values()) {
            node.computeIfAbsent("children", key -> new ArrayList<Map<String, Object>>());
        }
        return roots;
    }

    private static int nz(Integer value) {
        return value == null ? 0 : value;
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
