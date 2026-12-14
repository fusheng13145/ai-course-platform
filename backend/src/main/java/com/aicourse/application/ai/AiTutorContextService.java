package com.aicourse.application.ai;

import com.aicourse.application.knowledge.CourseLearningMapService;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.learning.model.CourseLearningMapVO;
import com.aicourse.storage.model.ResourceVOs;
import com.aicourse.course.model.TaskVO;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI 助教的课程学习上下文解析。
 *
 * <p>学生在章节页、资料页或图谱节点上发问时，把「所在章节 / 当前知识点 / 本章资料 /
 * 本章作业 / 先修后继」整理成一段可直接拼进提示词的上下文，并回传结构化 payload
 * 供前端展示与跳转。这样 AI 助手不再脱离课程空间单独存在，问答与章节、图谱、资源
 * 使用同一份学习地图口径。</p>
 *
 * <p>权限沿用 {@link CourseLearningMapService}：课程可读性、任务与试卷的教学班范围
 * 都在同一处校验，本服务不另写一套可见性规则。</p>
 */
@Service
public class AiTutorContextService {

    private static final int MAX_POINTS = 8;
    private static final int MAX_RESOURCES = 8;
    private static final int MAX_TASKS = 5;
    private static final int MAX_EXAMS = 3;
    private static final int MAX_RELATIONS = 3;
    private static final int MAX_NAME_LEN = 60;
    private static final int MAX_DESCRIPTION_LEN = 120;

    private final CourseLearningMapService learningMapService;
    private final CourseChapterService chapterService;
    private final KnowledgePointService knowledgePointService;

    public AiTutorContextService(CourseLearningMapService learningMapService,
                                 CourseChapterService chapterService,
                                 KnowledgePointService knowledgePointService) {
        this.learningMapService = learningMapService;
        this.chapterService = chapterService;
        this.knowledgePointService = knowledgePointService;
    }

    /**
     * 解析本次提问的学习上下文；未指定章节/知识点时返回 null，调用方保持原有问答行为。
     *
     * @throws BusinessException 章节/知识点不存在、跨课程或课程不可读
     */
    public ResolvedContext resolve(Long courseId, Long chapterId, Long knowledgePointId,
                                   Authentication auth) {
        if (chapterId == null && knowledgePointId == null) {
            return null;
        }
        CourseChapter chapter = chapterId == null ? null : chapterService.getById(chapterId);
        if (chapterId != null && chapter == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "章节不存在");
        }
        KnowledgePoint point = knowledgePointId == null
                ? null : knowledgePointService.getById(knowledgePointId);
        if (knowledgePointId != null && point == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "知识点不存在");
        }

        Long resolvedCourseId = courseId != null ? courseId
                : chapter != null ? chapter.getCourseId() : point.getCourseId();
        if (resolvedCourseId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "无法确定学习上下文所属课程");
        }
        if (chapter != null && chapter.getCourseId() != null
                && !resolvedCourseId.equals(chapter.getCourseId())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "章节不属于该课程");
        }
        if (point != null && point.getCourseId() != null
                && !resolvedCourseId.equals(point.getCourseId())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "知识点不属于该课程");
        }

        // 学习地图同时完成课程 ACL、任务/试卷可见性过滤；上下文与章节页读数因此同源
        CourseLearningMapVO map = learningMapService.build(resolvedCourseId, auth);
        List<CourseLearningMapVO.ChapterLearning> chapters = map.getChapters() == null
                ? List.of() : map.getChapters();
        Map<Long, KnowledgePoint> pointById = loadCoursePoints(resolvedCourseId);

        CourseLearningMapVO.ChapterLearning focusChapter = chapter == null
                ? null
                : chapters.stream().filter(item -> chapter.getId().equals(item.getId()))
                .findFirst().orElse(null);
        if (focusChapter == null && point != null) {
            focusChapter = deepestChapterOfPoint(chapters, point, pointById);
        }

        Set<Long> chapterScope = focusChapter == null
                ? Set.of()
                : chapterScope(chapters, focusChapter.getId());

        List<KnowledgePoint> chapterPoints = loadChapterPoints(chapters, chapterScope, pointById);
        List<KnowledgePoint> prerequisites = point == null
                ? List.of() : safePoints(knowledgePointService.getPrerequisites(point.getId()));
        List<KnowledgePoint> successors = point == null
                ? List.of() : safePoints(knowledgePointService.getSubsequentPoints(point.getId()));

        List<ResourceVOs.ResourceVO> resources = chapterScope.isEmpty()
                ? List.of()
                : safeResources(map.getResources()).stream()
                .filter(item -> item.getChapterId() != null && chapterScope.contains(item.getChapterId()))
                .toList();
        List<TaskVO> tasks = chapterScope.isEmpty()
                ? List.of()
                : safeTasks(map.getTasks()).stream()
                .filter(item -> item.getChapterId() != null && chapterScope.contains(item.getChapterId()))
                .toList();
        List<CourseLearningMapVO.ExamBrief> exams = map.getExams() == null ? List.of() : map.getExams();

        List<String> chapterPath = chapterPath(chapters, focusChapter);
        Map<String, Object> payload = buildPayload(resolvedCourseId, focusChapter, chapterPath, point,
                chapterPoints, resources, tasks, exams, prerequisites, successors);
        String promptText = buildPrompt(chapterPath, point, chapterPoints, resources, tasks, exams,
                prerequisites, successors);
        return new ResolvedContext(resolvedCourseId, payload, promptText);
    }

    /** 本次问答采用的学习上下文。 */
    public record ResolvedContext(Long courseId, Map<String, Object> payload, String promptText) {
    }

    private Map<Long, KnowledgePoint> loadCoursePoints(Long courseId) {
        Map<Long, KnowledgePoint> result = new HashMap<>();
        for (KnowledgePoint item : knowledgePointService.listByCourse(courseId)) {
            if (item != null && item.getId() != null) {
                result.put(item.getId(), item);
            }
        }
        return result;
    }

    /**
     * 知识点 → 平台章节：章节显式挂载了该知识点，或它向上归属的章节节点被章节关联。
     * 命中多个时取层级最深的一个，避免把知识点落到整门课的顶层章节。
     */
    private CourseLearningMapVO.ChapterLearning deepestChapterOfPoint(
            List<CourseLearningMapVO.ChapterLearning> chapters,
            KnowledgePoint point,
            Map<Long, KnowledgePoint> pointById) {
        Set<Long> family = ancestorPointIds(point, pointById);
        List<CourseLearningMapVO.ChapterLearning> matches = chapters.stream()
                .filter(item -> intersects(item.getKnowledgePointIds(), family)
                        || intersects(item.getKnowledgeChapterIds(), family))
                .toList();
        if (matches.isEmpty()) {
            return null;
        }
        Map<Long, Integer> depth = chapterDepth(chapters);
        return matches.stream()
                .max(Comparator.comparingInt(item -> depth.getOrDefault(item.getId(), 0)))
                .orElse(null);
    }

    private Set<Long> ancestorPointIds(KnowledgePoint point, Map<Long, KnowledgePoint> pointById) {
        Set<Long> result = new LinkedHashSet<>();
        KnowledgePoint current = point;
        int guard = 0;
        while (current != null && current.getId() != null && guard++ < 20) {
            if (!result.add(current.getId())) {
                break;
            }
            Long parentId = current.getParentId();
            current = parentId == null || parentId == 0L ? null : pointById.get(parentId);
        }
        return result;
    }

    private boolean intersects(List<Long> ids, Set<Long> wanted) {
        if (ids == null || ids.isEmpty()) {
            return false;
        }
        for (Long id : ids) {
            if (wanted.contains(id)) {
                return true;
            }
        }
        return false;
    }

    private Map<Long, Integer> chapterDepth(List<CourseLearningMapVO.ChapterLearning> chapters) {
        Map<Long, Long> parentOf = new HashMap<>();
        for (CourseLearningMapVO.ChapterLearning chapter : chapters) {
            parentOf.put(chapter.getId(), chapter.getParentId());
        }
        Map<Long, Integer> depth = new HashMap<>();
        for (CourseLearningMapVO.ChapterLearning chapter : chapters) {
            depth.put(chapter.getId(), depthOf(chapter.getId(), parentOf, depth, new HashSet<>()));
        }
        return depth;
    }

    private int depthOf(Long id, Map<Long, Long> parentOf, Map<Long, Integer> cache, Set<Long> seen) {
        if (id == null) {
            return 0;
        }
        Integer cached = cache.get(id);
        if (cached != null) {
            return cached;
        }
        if (!seen.add(id)) {
            return 0;
        }
        Long parent = parentOf.get(id);
        int value = parent == null || parent == 0L || !parentOf.containsKey(parent)
                ? 0 : depthOf(parent, parentOf, cache, seen) + 1;
        cache.put(id, value);
        return value;
    }

    private Set<Long> chapterScope(List<CourseLearningMapVO.ChapterLearning> chapters, Long chapterId) {
        Set<Long> scope = new LinkedHashSet<>();
        if (chapterId == null) {
            return scope;
        }
        Map<Long, List<Long>> childrenOf = new HashMap<>();
        for (CourseLearningMapVO.ChapterLearning chapter : chapters) {
            Long parent = chapter.getParentId();
            if (parent != null && parent != 0L) {
                childrenOf.computeIfAbsent(parent, key -> new ArrayList<>()).add(chapter.getId());
            }
        }
        List<Long> stack = new ArrayList<>();
        stack.add(chapterId);
        while (!stack.isEmpty()) {
            Long current = stack.remove(stack.size() - 1);
            if (!scope.add(current)) {
                continue;
            }
            stack.addAll(childrenOf.getOrDefault(current, List.of()));
        }
        return scope;
    }

    private List<KnowledgePoint> loadChapterPoints(List<CourseLearningMapVO.ChapterLearning> chapters,
                                                   Set<Long> chapterScope,
                                                   Map<Long, KnowledgePoint> pointById) {
        Set<Long> ids = new LinkedHashSet<>();
        Set<Long> chapterNodeIds = new LinkedHashSet<>();
        for (CourseLearningMapVO.ChapterLearning chapter : chapters) {
            if (!chapterScope.contains(chapter.getId())) {
                continue;
            }
            if (chapter.getKnowledgePointIds() != null) {
                ids.addAll(chapter.getKnowledgePointIds());
            }
            if (chapter.getKnowledgeChapterIds() != null) {
                chapterNodeIds.addAll(chapter.getKnowledgeChapterIds());
            }
        }
        // 章节只按标题对齐了教材章节节点时，用该节点的后代补齐「本章知识点」
        if (ids.isEmpty() && !chapterNodeIds.isEmpty()) {
            for (KnowledgePoint item : pointById.values()) {
                if (belongsToAny(item, chapterNodeIds, pointById)) {
                    ids.add(item.getId());
                }
            }
        }
        List<KnowledgePoint> result = new ArrayList<>();
        for (Long id : ids) {
            KnowledgePoint item = pointById.get(id);
            if (item != null && !"CHAPTER".equalsIgnoreCase(item.getPointType())) {
                result.add(item);
            }
        }
        return result;
    }

    private boolean belongsToAny(KnowledgePoint point, Set<Long> roots,
                                 Map<Long, KnowledgePoint> pointById) {
        KnowledgePoint current = point;
        Set<Long> seen = new HashSet<>();
        while (current != null && current.getId() != null && seen.add(current.getId())) {
            if (roots.contains(current.getId())) {
                return true;
            }
            Long parentId = current.getParentId();
            current = parentId == null || parentId == 0L ? null : pointById.get(parentId);
        }
        return false;
    }

    private List<String> chapterPath(List<CourseLearningMapVO.ChapterLearning> chapters,
                                     CourseLearningMapVO.ChapterLearning focus) {
        if (focus == null) {
            return List.of();
        }
        Map<Long, CourseLearningMapVO.ChapterLearning> byId = new HashMap<>();
        for (CourseLearningMapVO.ChapterLearning chapter : chapters) {
            byId.put(chapter.getId(), chapter);
        }
        List<String> path = new ArrayList<>();
        CourseLearningMapVO.ChapterLearning current = focus;
        Set<Long> seen = new HashSet<>();
        while (current != null && current.getId() != null && seen.add(current.getId())) {
            if (current.getTitle() != null && !current.getTitle().isBlank()) {
                path.add(0, current.getTitle().trim());
            }
            Long parent = current.getParentId();
            current = parent == null || parent == 0L ? null : byId.get(parent);
        }
        return path;
    }

    private List<KnowledgePoint> safePoints(List<KnowledgePoint> points) {
        return points == null ? List.of() : points;
    }

    private List<ResourceVOs.ResourceVO> safeResources(List<ResourceVOs.ResourceVO> resources) {
        return resources == null ? List.of() : resources;
    }

    private List<TaskVO> safeTasks(List<TaskVO> tasks) {
        return tasks == null ? List.of() : tasks;
    }

    private Map<String, Object> buildPayload(Long courseId,
                                             CourseLearningMapVO.ChapterLearning chapter,
                                             List<String> chapterPath,
                                             KnowledgePoint point,
                                             List<KnowledgePoint> chapterPoints,
                                             List<ResourceVOs.ResourceVO> resources,
                                             List<TaskVO> tasks,
                                             List<CourseLearningMapVO.ExamBrief> exams,
                                             List<KnowledgePoint> prerequisites,
                                             List<KnowledgePoint> successors) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("courseId", courseId);
        payload.put("chapterId", chapter == null ? null : chapter.getId());
        payload.put("chapterTitle", chapter == null ? null : chapter.getTitle());
        payload.put("chapterPath", chapterPath);
        payload.put("knowledgeChapterIds",
                chapter == null || chapter.getKnowledgeChapterIds() == null
                        ? List.of() : chapter.getKnowledgeChapterIds());
        payload.put("knowledgePointId", point == null ? null : point.getId());
        payload.put("knowledgePointName", point == null ? null : point.getName());
        payload.put("knowledgePoints", pointRefs(chapterPoints, MAX_POINTS));
        payload.put("resources", resourceRefs(resources));
        payload.put("tasks", taskRefs(tasks));
        payload.put("exams", examRefs(exams));
        payload.put("prerequisites", pointRefs(prerequisites, MAX_RELATIONS));
        payload.put("successors", pointRefs(successors, MAX_RELATIONS));
        return payload;
    }

    private String buildPrompt(List<String> chapterPath,
                               KnowledgePoint point,
                               List<KnowledgePoint> chapterPoints,
                               List<ResourceVOs.ResourceVO> resources,
                               List<TaskVO> tasks,
                               List<CourseLearningMapVO.ExamBrief> exams,
                               List<KnowledgePoint> prerequisites,
                               List<KnowledgePoint> successors) {
        StringBuilder prompt = new StringBuilder("【课程学习上下文】\n");
        if (!chapterPath.isEmpty()) {
            prompt.append("当前章节：").append(String.join(" > ", chapterPath)).append('\n');
        }
        String pointNames = joinPointNames(chapterPoints, MAX_POINTS);
        if (!pointNames.isBlank()) {
            prompt.append("本章知识点：").append(pointNames).append('\n');
        }
        String resourceNames = joinResourceNames(resources);
        if (!resourceNames.isBlank()) {
            prompt.append("本章资料：").append(resourceNames).append('\n');
        }
        String taskNames = joinTaskTitles(tasks);
        if (!taskNames.isBlank()) {
            prompt.append("本章作业：").append(taskNames).append('\n');
        }
        String examNames = joinExamTitles(exams);
        if (!examNames.isBlank()) {
            prompt.append("课程考试：").append(examNames).append('\n');
        }
        if (point != null) {
            prompt.append("当前知识点：").append(truncate(point.getName(), MAX_NAME_LEN));
            String description = cleanDescription(point.getDescription());
            if (!description.isBlank()) {
                prompt.append("（").append(description).append("）");
            }
            prompt.append('\n');
            String prereqNames = joinPointNames(prerequisites, MAX_RELATIONS);
            if (!prereqNames.isBlank()) {
                prompt.append("先修知识点：").append(prereqNames).append('\n');
            }
            String successorNames = joinPointNames(successors, MAX_RELATIONS);
            if (!successorNames.isBlank()) {
                prompt.append("后继知识点：").append(successorNames).append('\n');
            }
        }
        prompt.append("回答请优先依据上述课程上下文与知识库资料，并结合知识图谱说明知识点之间的联系；")
                .append("上下文未覆盖或无法确认时，必须如实说明“")
                .append("无法基于课程知识库回答").append("”，不得编造。");
        return prompt.toString();
    }

    private List<Map<String, Object>> pointRefs(List<KnowledgePoint> points, int limit) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (KnowledgePoint item : points) {
            if (result.size() >= limit) {
                break;
            }
            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("id", item.getId());
            ref.put("name", item.getName());
            result.add(ref);
        }
        return result;
    }

    private List<Map<String, Object>> resourceRefs(List<ResourceVOs.ResourceVO> resources) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (ResourceVOs.ResourceVO item : resources) {
            if (result.size() >= MAX_RESOURCES) {
                break;
            }
            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("id", item.getId());
            ref.put("fileName", item.getFileName());
            result.add(ref);
        }
        return result;
    }

    private List<Map<String, Object>> taskRefs(List<TaskVO> tasks) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (TaskVO item : tasks) {
            if (result.size() >= MAX_TASKS) {
                break;
            }
            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("id", item.getId());
            ref.put("title", item.getTitle());
            result.add(ref);
        }
        return result;
    }

    private List<Map<String, Object>> examRefs(List<CourseLearningMapVO.ExamBrief> exams) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (CourseLearningMapVO.ExamBrief item : exams) {
            if (result.size() >= MAX_EXAMS) {
                break;
            }
            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("id", item.getId());
            ref.put("title", item.getTitle());
            result.add(ref);
        }
        return result;
    }

    private String joinPointNames(List<KnowledgePoint> points, int limit) {
        List<String> names = new ArrayList<>();
        for (KnowledgePoint item : points) {
            if (names.size() >= limit) {
                break;
            }
            String name = truncate(item.getName(), MAX_NAME_LEN);
            if (!name.isBlank()) {
                names.add(name);
            }
        }
        return String.join("、", names);
    }

    private String joinResourceNames(List<ResourceVOs.ResourceVO> resources) {
        List<String> names = new ArrayList<>();
        for (ResourceVOs.ResourceVO item : resources) {
            if (names.size() >= MAX_RESOURCES) {
                break;
            }
            String name = truncate(item.getFileName(), MAX_NAME_LEN);
            if (!name.isBlank()) {
                names.add(name);
            }
        }
        return String.join("、", names);
    }

    private String joinTaskTitles(List<TaskVO> tasks) {
        List<String> titles = new ArrayList<>();
        for (TaskVO item : tasks) {
            if (titles.size() >= MAX_TASKS) {
                break;
            }
            String title = truncate(item.getTitle(), MAX_NAME_LEN);
            if (!title.isBlank()) {
                titles.add(title);
            }
        }
        return String.join("、", titles);
    }

    private String joinExamTitles(List<CourseLearningMapVO.ExamBrief> exams) {
        List<String> titles = new ArrayList<>();
        for (CourseLearningMapVO.ExamBrief item : exams) {
            if (titles.size() >= MAX_EXAMS) {
                break;
            }
            String title = truncate(item.getTitle(), MAX_NAME_LEN);
            if (!title.isBlank()) {
                titles.add(title);
            }
        }
        return String.join("、", titles);
    }

    private String cleanDescription(String description) {
        if (description == null) {
            return "";
        }
        String normalized = description.replaceAll("\\s+", " ").trim();
        return truncate(normalized, MAX_DESCRIPTION_LEN);
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max) + "…";
    }
}
