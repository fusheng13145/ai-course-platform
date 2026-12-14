package com.aicourse.application.knowledge;

import com.aicourse.knowledge.model.ChapterKnowledgePoint;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamPaperStatus;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.storage.model.Resource;
import com.aicourse.course.model.Task;
import com.aicourse.shared.security.ActivityVisibilityGuard;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.knowledge.domain.ChapterKnowledgePointService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.learning.model.CourseLearningMapVO;
import com.aicourse.storage.model.ResourceVOs;
import com.aicourse.course.model.TaskVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 课程学习地图应用服务。
 *
 * <p>把章节、知识点、资料、作业、考试按「课程 → 章节」一次聚合，避免前端为了
 * 一个融合视图分别打四五个接口再自行对齐。数据权限沿用既有守卫：
 * 课程可读性走 {@link CourseAccessControl}，任务与试卷的教学班范围分别交给
 * {@link ActivityVisibilityGuard}，学生额外只收已发布任务/已发布试卷。</p>
 */
@Service
public class CourseLearningMapService {

    private final CourseChapterService chapterService;
    private final ChapterKnowledgePointService chapterKnowledgePointService;
    private final KnowledgePointService knowledgePointService;
    private final ResourceService resourceService;
    private final TaskService taskService;
    private final ExamPaperService examPaperService;
    private final CourseAccessControl courseAccessControl;
    private final ActivityVisibilityGuard activityVisibilityGuard;

    public CourseLearningMapService(CourseChapterService chapterService,
                                    ChapterKnowledgePointService chapterKnowledgePointService,
                                    KnowledgePointService knowledgePointService,
                                    ResourceService resourceService,
                                    TaskService taskService,
                                    ExamPaperService examPaperService,
                                    CourseAccessControl courseAccessControl,
                                    ActivityVisibilityGuard activityVisibilityGuard) {
        this.chapterService = chapterService;
        this.chapterKnowledgePointService = chapterKnowledgePointService;
        this.knowledgePointService = knowledgePointService;
        this.resourceService = resourceService;
        this.taskService = taskService;
        this.examPaperService = examPaperService;
        this.courseAccessControl = courseAccessControl;
        this.activityVisibilityGuard = activityVisibilityGuard;
    }

    public CourseLearningMapVO build(Long courseId, Authentication auth) {
        courseAccessControl.assertCanReadCourse(courseId, auth);

        List<CourseChapter> chapters = chapterService.list(
                new LambdaQueryWrapper<CourseChapter>()
                        .eq(CourseChapter::getCourseId, courseId)
                        .orderByAsc(CourseChapter::getOrderIndex)
                        .orderByAsc(CourseChapter::getId));

        List<Resource> resources = resourceService.list(
                new LambdaQueryWrapper<Resource>().eq(Resource::getCourseId, courseId));

        List<Task> tasks = loadTasks(courseId, auth);
        List<ExamPaper> exams = loadExams(courseId, auth);

        Map<Long, List<Long>> pointIdsByChapter = loadChapterPointMappings(chapters);
        Map<Long, KnowledgePoint> pointById = loadCoursePoints(courseId);
        Map<String, List<Long>> knowledgeChapterIdsByTitle = chapterNodesByName(pointById.values());

        Map<Long, Integer> resourceCounts = countByChapter(resources.stream()
                .map(Resource::getChapterId).filter(Objects::nonNull).toList());
        Map<Long, Integer> taskCounts = countByChapter(tasks.stream()
                .map(Task::getChapterId).filter(Objects::nonNull).toList());

        List<CourseLearningMapVO.ChapterLearning> chapterViews = new ArrayList<>();
        for (CourseChapter chapter : chapters) {
            CourseLearningMapVO.ChapterLearning view = new CourseLearningMapVO.ChapterLearning();
            view.setId(chapter.getId());
            view.setTitle(chapter.getTitle());
            view.setParentId(chapter.getParentId());
            view.setOrderIndex(chapter.getOrderIndex());
            view.setIsPublished(chapter.getIsPublished());
            List<Long> pointIds = pointIdsByChapter.getOrDefault(chapter.getId(), List.of());
            view.setKnowledgePointIds(pointIds);
            view.setKnowledgeChapterIds(resolveKnowledgeChapterIds(
                    chapter, pointIds, pointById, knowledgeChapterIdsByTitle));
            view.setResourceCount(resourceCounts.getOrDefault(chapter.getId(), 0));
            view.setTaskCount(taskCounts.getOrDefault(chapter.getId(), 0));
            chapterViews.add(view);
        }

        CourseLearningMapVO map = new CourseLearningMapVO();
        map.setCourseId(courseId);
        map.setChapters(chapterViews);
        map.setResources(ResourceVOs.ResourceVO.from(resources));
        map.setTasks(TaskVO.from(tasks));
        map.setExams(exams.stream().map(CourseLearningMapService::toExamBrief).toList());
        return map;
    }

    private List<Task> loadTasks(Long courseId, Authentication auth) {
        LambdaQueryWrapper<Task> wrapper = new LambdaQueryWrapper<Task>()
                .eq(Task::getCourseId, courseId)
                .eq(courseAccessControl.isStudent(auth), Task::getStatus, "PUBLISHED");
        activityVisibilityGuard.applyTaskScope(wrapper, auth, null);
        return taskService.list(wrapper);
    }

    private List<ExamPaper> loadExams(Long courseId, Authentication auth) {
        LambdaQueryWrapper<ExamPaper> wrapper = new LambdaQueryWrapper<ExamPaper>()
                .eq(ExamPaper::getCourseId, courseId)
                .eq(courseAccessControl.isStudent(auth), ExamPaper::getStatus,
                        ExamPaperStatus.PUBLISHED.name());
        activityVisibilityGuard.applyExamPaperScope(wrapper, auth, null);
        return examPaperService.list(wrapper);
    }

    private Map<Long, List<Long>> loadChapterPointMappings(List<CourseChapter> chapters) {
        if (chapters.isEmpty()) {
            return Map.of();
        }
        List<Long> chapterIds = chapters.stream().map(CourseChapter::getId).toList();
        List<ChapterKnowledgePoint> mappings = chapterKnowledgePointService.list(
                new LambdaQueryWrapper<ChapterKnowledgePoint>()
                        .in(ChapterKnowledgePoint::getChapterId, chapterIds));
        Map<Long, List<Long>> result = new HashMap<>();
        for (ChapterKnowledgePoint mapping : mappings) {
            result.computeIfAbsent(mapping.getChapterId(), key -> new ArrayList<>())
                    .add(mapping.getKnowledgePointId());
        }
        return result;
    }

    private Map<Long, KnowledgePoint> loadCoursePoints(Long courseId) {
        return knowledgePointService.list(
                        new LambdaQueryWrapper<KnowledgePoint>()
                                .eq(KnowledgePoint::getCourseId, courseId))
                .stream()
                .collect(Collectors.toMap(KnowledgePoint::getId, point -> point, (a, b) -> a));
    }

    /**
     * 章节没有显式映射时按标题兜底对齐教材章节节点，仅用于「跳到本章图谱」的聚焦，
     * 不参与资料/作业归属判断，避免用名称猜内容。
     */
    private Map<String, List<Long>> chapterNodesByName(Iterable<KnowledgePoint> points) {
        Map<String, List<Long>> result = new HashMap<>();
        for (KnowledgePoint point : points) {
            if (!"CHAPTER".equalsIgnoreCase(point.getPointType())) {
                continue;
            }
            result.computeIfAbsent(normalizeName(point.getName()), key -> new ArrayList<>())
                    .add(point.getId());
        }
        return result;
    }

    private List<Long> resolveKnowledgeChapterIds(CourseChapter chapter, List<Long> pointIds,
                                                  Map<Long, KnowledgePoint> pointById,
                                                  Map<String, List<Long>> chapterNodesByTitle) {
        Set<Long> resolved = new HashSet<>();
        for (Long pointId : pointIds) {
            KnowledgePoint point = pointById.get(pointId);
            while (point != null && !"CHAPTER".equalsIgnoreCase(point.getPointType())) {
                point = point.getParentId() == null ? null : pointById.get(point.getParentId());
            }
            if (point != null) {
                resolved.add(point.getId());
            }
        }
        if (resolved.isEmpty()) {
            resolved.addAll(chapterNodesByTitle.getOrDefault(normalizeName(chapter.getTitle()), List.of()));
        }
        return new ArrayList<>(resolved);
    }

    private static Map<Long, Integer> countByChapter(List<Long> chapterIds) {
        Map<Long, Integer> counts = new HashMap<>();
        for (Long chapterId : chapterIds) {
            counts.merge(chapterId, 1, Integer::sum);
        }
        return counts;
    }

    private static String normalizeName(String name) {
        return name == null ? "" : name.replaceAll("\\s+", "").toLowerCase();
    }

    private static CourseLearningMapVO.ExamBrief toExamBrief(ExamPaper paper) {
        CourseLearningMapVO.ExamBrief brief = new CourseLearningMapVO.ExamBrief();
        brief.setId(paper.getId());
        brief.setTitle(paper.getTitle());
        brief.setStatus(paper.getStatus());
        brief.setStartTime(paper.getStartTime());
        brief.setEndTime(paper.getEndTime());
        brief.setTotalScore(paper.getTotalScore());
        brief.setDuration(paper.getDuration());
        brief.setQuestionCount(paper.getQuestionCount());
        return brief;
    }
}
