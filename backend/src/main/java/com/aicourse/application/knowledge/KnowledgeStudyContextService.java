package com.aicourse.application.knowledge;

import com.aicourse.knowledge.domain.KnowledgePointNameUtils;
import com.aicourse.knowledge.model.ChapterKnowledgePoint;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.knowledge.model.KnowledgePointRelation;
import com.aicourse.assessment.model.Question;
import com.aicourse.storage.model.Resource;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.security.KnowledgeAccessSupport;
import com.aicourse.knowledge.domain.ChapterKnowledgePointService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.knowledge.domain.KnowledgePointRelationService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.knowledge.api.vo.KnowledgeStudyContextVO;
import com.aicourse.knowledge.api.vo.KnowledgeVOs;
import com.aicourse.learning.model.MasteryVO;
import com.aicourse.storage.model.ResourceVOs;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 单知识点学习闭环聚合服务。
 *
 * <p>ARP 试点从图谱节点进入阅读、资料、练习和 AI 问答。本服务只读现有业务表，
 * 不复制教材正文，也不把其他学生的学习数据混入当前用户视图。</p>
 */
@Service
public class KnowledgeStudyContextService {

    private static final String PREREQUISITE = "PREREQUISITE";

    private final KnowledgePointService knowledgePointService;
    private final KnowledgePointRelationService relationService;
    private final CourseChapterService chapterService;
    private final ChapterKnowledgePointService chapterKnowledgePointService;
    private final ResourceService resourceService;
    private final QuestionService questionService;
    private final CourseAccessControl courseAccessControl;
    private final KnowledgeAccessSupport knowledgeAccessSupport;
    private final KnowledgePointApplicationService knowledgePointApplicationService;

    public KnowledgeStudyContextService(KnowledgePointService knowledgePointService,
                                        KnowledgePointRelationService relationService,
                                        CourseChapterService chapterService,
                                        ChapterKnowledgePointService chapterKnowledgePointService,
                                        ResourceService resourceService,
                                        QuestionService questionService,
                                        CourseAccessControl courseAccessControl,
                                        KnowledgeAccessSupport knowledgeAccessSupport,
                                        KnowledgePointApplicationService knowledgePointApplicationService) {
        this.knowledgePointService = knowledgePointService;
        this.relationService = relationService;
        this.chapterService = chapterService;
        this.chapterKnowledgePointService = chapterKnowledgePointService;
        this.resourceService = resourceService;
        this.questionService = questionService;
        this.courseAccessControl = courseAccessControl;
        this.knowledgeAccessSupport = knowledgeAccessSupport;
        this.knowledgePointApplicationService = knowledgePointApplicationService;
    }

    public KnowledgeStudyContextVO build(Long pointId, Authentication auth) {
        KnowledgePoint point = knowledgeAccessSupport.requirePoint(pointId);
        Long courseId = point.getCourseId();
        courseAccessControl.assertCanReadCourse(courseId, auth);
        if (courseAccessControl.isStudent(auth)) {
            knowledgePointApplicationService.assertPrerequisitesSatisfied(
                    pointId, AccessSupport.requirePrincipalId(auth), auth);
        }

        List<CourseChapter> chapters = loadChapters(courseId);
        Map<Long, KnowledgePoint> pointById = loadCoursePoints(courseId);
        KnowledgePoint us = pointById.getOrDefault(pointId, point);
        ChapterResolution chapter = resolveChapter(us, chapters, pointById);
        List<Resource> resources = loadResources(courseId, chapters, chapter.chapter());
        int practiceCount = countPracticeQuestions(courseId, us);
        RelationGroups relations = loadRelations(us, pointById);
        MasteryVO mastery = calculateVisibleMastery(us, practiceCount, auth);

        KnowledgeStudyContextVO result = new KnowledgeStudyContextVO();
        result.setCourseId(courseId);
        result.setKnowledgePoint(KnowledgeVOs.PointVO.from(us));
        result.setTextbookEvidence(us.getDescription());
        if (chapter.chapter() != null) {
            result.setChapterId(chapter.chapter().getId());
            result.setChapterTitle(chapter.chapter().getTitle());
            result.setChapterPath(chapter.path());
        } else {
            result.setChapterPath(List.of());
        }
        result.setResources(ResourceVOs.ResourceVO.from(resources));
        result.setPracticeQuestionCount(practiceCount);
        result.setMastery(mastery);
        result.setPrerequisites(KnowledgeVOs.PointVO.from(relations.prerequisites()));
        result.setSuccessors(KnowledgeVOs.PointVO.from(relations.successors()));
        result.setActions(buildActions(chapter.chapter(), resources.size(), practiceCount));
        return result;
    }

    private List<CourseChapter> loadChapters(Long courseId) {
        return chapterService.list(new LambdaQueryWrapper<CourseChapter>()
                .eq(CourseChapter::getCourseId, courseId)
                .orderByAsc(CourseChapter::getOrderIndex)
                .orderByAsc(CourseChapter::getId));
    }

    private Map<Long, KnowledgePoint> loadCoursePoints(Long courseId) {
        return knowledgePointService.list(new LambdaQueryWrapper<KnowledgePoint>()
                        .eq(KnowledgePoint::getCourseId, courseId))
                .stream()
                .collect(Collectors.toMap(KnowledgePoint::getId, item -> item, (left, right) -> left));
    }

    /**
     * 优先使用 chapter_knowledge_points 显式映射；没有映射时沿父链找教材 CHAPTER 节点，
     * 再按归一化标题匹配平台教学章。该兜底只决定学习入口落在哪一章，不参与题库归属判断。
     */
    private ChapterResolution resolveChapter(KnowledgePoint point,
                                             List<CourseChapter> chapters,
                                             Map<Long, KnowledgePoint> pointById) {
        Map<Long, CourseChapter> chapterById = chapters.stream()
                .filter(item -> item.getId() != null)
                .collect(Collectors.toMap(CourseChapter::getId, item -> item, (left, right) -> left));
        Map<String, CourseChapter> chapterByTitle = new HashMap<>();
        for (CourseChapter chapter : chapters) {
            chapterByTitle.putIfAbsent(normalize(chapter.getTitle()), chapter);
        }

        KnowledgePoint cursor = point;
        Set<Long> visited = new HashSet<>();
        while (cursor != null && visited.add(cursor.getId())) {
            List<ChapterKnowledgePoint> mappings = chapterKnowledgePointService.list(
                    new LambdaQueryWrapper<ChapterKnowledgePoint>()
                            .eq(ChapterKnowledgePoint::getKnowledgePointId, cursor.getId()));
            for (ChapterKnowledgePoint mapping : mappings) {
                CourseChapter chapter = chapterById.get(mapping.getChapterId());
                if (chapter != null) {
                    return new ChapterResolution(chapter, buildChapterPath(chapter, chapterById));
                }
            }
            if ("CHAPTER".equalsIgnoreCase(cursor.getPointType())) {
                CourseChapter chapter = chapterByTitle.get(normalize(cursor.getName()));
                if (chapter != null) {
                    return new ChapterResolution(chapter, buildChapterPath(chapter, chapterById));
                }
            }
            cursor = cursor.getParentId() == null ? null : pointById.get(cursor.getParentId());
        }
        return new ChapterResolution(null, List.of());
    }

    private List<String> buildChapterPath(CourseChapter chapter, Map<Long, CourseChapter> chapterById) {
        Deque<String> path = new ArrayDeque<>();
        Set<Long> visited = new HashSet<>();
        CourseChapter cursor = chapter;
        while (cursor != null && visited.add(cursor.getId())) {
            path.addFirst(cursor.getTitle());
            Long parentId = cursor.getParentId();
            cursor = parentId == null || parentId == 0L ? null : chapterById.get(parentId);
        }
        return List.copyOf(path);
    }

    private List<Resource> loadResources(Long courseId, List<CourseChapter> chapters, CourseChapter chapter) {
        if (chapter == null) {
            return List.of();
        }
        Set<Long> chapterIds = new LinkedHashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        chapterIds.add(chapter.getId());
        queue.add(chapter.getId());
        Map<Long, List<Long>> childIds = new HashMap<>();
        for (CourseChapter item : chapters) {
            if (item.getParentId() != null) {
                childIds.computeIfAbsent(item.getParentId(), key -> new ArrayList<>()).add(item.getId());
            }
        }
        while (!queue.isEmpty()) {
            Long current = queue.removeFirst();
            for (Long child : childIds.getOrDefault(current, List.of())) {
                if (chapterIds.add(child)) {
                    queue.addLast(child);
                }
            }
        }
        return safeList(resourceService.list(new LambdaQueryWrapper<Resource>()
                .eq(Resource::getCourseId, courseId)
                .in(Resource::getChapterId, chapterIds)
                .ne(Resource::getModerationStatus, Resource.MODERATION_HIDDEN)
                .orderByDesc(Resource::getUploadTime)));
    }

    private int countPracticeQuestions(Long courseId, KnowledgePoint point) {
        if (point.getName() == null || point.getName().isBlank()) {
            return 0;
        }
        String expected = KnowledgePointNameUtils.normalize(point.getName());
        return (int) safeList(questionService.list(new LambdaQueryWrapper<Question>()
                        .eq(Question::getCourseId, courseId)
                        .eq(Question::getIsActive, true)))
                .stream()
                .filter(question -> Objects.equals(question.getCourseId(), courseId)
                        && Boolean.TRUE.equals(question.getIsActive()))
                .filter(question -> KnowledgePointNameUtils.split(question.getKnowledgePoints()).stream()
                        .map(KnowledgePointNameUtils::normalize)
                        .anyMatch(expected::equals))
                .count();
    }

    private RelationGroups loadRelations(KnowledgePoint point, Map<Long, KnowledgePoint> pointById) {
        List<KnowledgePointRelation> relations = safeList(relationService.list(
                new LambdaQueryWrapper<KnowledgePointRelation>()
                        .eq(KnowledgePointRelation::getRelationType, PREREQUISITE)
                        .eq(KnowledgePointRelation::getIsQuarantined, false)
                        .and(wrapper -> wrapper.eq(KnowledgePointRelation::getTargetId, point.getId())
                                .or()
                                .eq(KnowledgePointRelation::getSourceId, point.getId()))));

        Set<Long> prerequisiteIds = relations.stream()
                .filter(relation -> Objects.equals(relation.getTargetId(), point.getId()))
                .map(KnowledgePointRelation::getSourceId)
                .collect(Collectors.toSet());
        Set<Long> successorIds = relations.stream()
                .filter(relation -> Objects.equals(relation.getSourceId(), point.getId()))
                .map(KnowledgePointRelation::getTargetId)
                .collect(Collectors.toSet());
        return new RelationGroups(
                sortedPoints(prerequisiteIds, pointById),
                sortedPoints(successorIds, pointById));
    }

    private static List<KnowledgePoint> sortedPoints(Set<Long> ids, Map<Long, KnowledgePoint> pointById) {
        return ids.stream()
                .map(pointById::get)
                .filter(Objects::nonNull)
                .sorted(Comparator
                        .comparingInt((KnowledgePoint item) -> item.getOrderIndex() == null
                                ? Integer.MAX_VALUE : item.getOrderIndex())
                        .thenComparing(KnowledgePoint::getId))
                .toList();
    }

    private MasteryVO calculateVisibleMastery(KnowledgePoint point, int practiceCount, Authentication auth) {
        if (!courseAccessControl.isStudent(auth)) {
            return MasteryVO.unknown(practiceCount, "个人掌握度仅向已选课学生展示");
        }
        Long studentId = AccessSupport.requirePrincipalId(auth);
        return knowledgePointService.calculateMasteryDetail(point.getId(), studentId);
    }

    private static List<KnowledgeStudyContextVO.StudyActionVO> buildActions(
            CourseChapter chapter, int resourceCount, int practiceCount) {
        return List.of(
                new KnowledgeStudyContextVO.StudyActionVO(
                        "read_textbook", "读教材", chapter != null,
                        chapter == null ? "暂未匹配平台章节" : "打开 " + chapter.getTitle()),
                new KnowledgeStudyContextVO.StudyActionVO(
                        "view_resources", "看资料", resourceCount > 0,
                        resourceCount > 0 ? resourceCount + " 个章节资料" : "本章暂无资料"),
                new KnowledgeStudyContextVO.StudyActionVO(
                        "practice", "做练习", practiceCount > 0,
                        practiceCount > 0 ? practiceCount + " 道关联题目" : "当前知识点暂无题目"),
                new KnowledgeStudyContextVO.StudyActionVO(
                        "ask_ai", "问 AI", true, "携带当前知识点上下文提问"));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").toLowerCase();
    }

    private static <T> List<T> safeList(List<T> value) {
        return value == null ? List.of() : value;
    }

    private record ChapterResolution(CourseChapter chapter, List<String> path) {
    }

    private record RelationGroups(List<KnowledgePoint> prerequisites,
                                  List<KnowledgePoint> successors) {
    }
}
