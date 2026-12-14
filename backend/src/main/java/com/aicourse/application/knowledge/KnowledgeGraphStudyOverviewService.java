package com.aicourse.application.knowledge;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.knowledge.model.ChapterKnowledgePoint;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.knowledge.domain.ChapterKnowledgePointService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.course.domain.chapter.ChapterOutlineComponent;
import com.aicourse.learning.domain.KnowledgeMasteryComponent;
import com.aicourse.knowledge.api.vo.KnowledgeGraphStudyOverviewVO;
import com.aicourse.learning.model.MasteryVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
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
import java.util.stream.Collectors;

/**
 * 课程图谱学情总览（P0-2）。
 *
 * <p>图谱页面原来只能按单个节点逐次读取掌握度，无法给整张图上色。本服务把
 * “课程全部知识点 + 一次批量掌握度 + 章节任务点完成率”聚合为一个只读接口：
 * 学生只能读自己；教师/管理员可以指定一个已选课学生，也可以不指定学生取班级聚合。
 * 班级聚合只在用户主动打开统计面板时调用，避免拖慢默认图谱加载。</p>
 */
@Service
public class KnowledgeGraphStudyOverviewService {

    /** 班级章节完成率逐人调用大纲，人数过多时跳过，避免一次请求打爆数据库。 */
    private static final int MAX_CLASS_COMPLETION_STUDENTS = 80;

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final KnowledgePointService knowledgePointService;
    private final KnowledgeMasteryComponent masteryComponent;
    private final ChapterOutlineComponent chapterOutlineComponent;
    private final CourseChapterService chapterService;
    private final ChapterKnowledgePointService chapterKnowledgePointService;
    private final CourseEnrollmentService enrollmentService;
    private final UserService userService;
    private final CourseAccessControl courseAccessControl;

    public KnowledgeGraphStudyOverviewService(KnowledgePointService knowledgePointService,
                                              KnowledgeMasteryComponent masteryComponent,
                                              ChapterOutlineComponent chapterOutlineComponent,
                                              CourseChapterService chapterService,
                                              ChapterKnowledgePointService chapterKnowledgePointService,
                                              CourseEnrollmentService enrollmentService,
                                              UserService userService,
                                              CourseAccessControl courseAccessControl) {
        this.knowledgePointService = knowledgePointService;
        this.masteryComponent = masteryComponent;
        this.chapterOutlineComponent = chapterOutlineComponent;
        this.chapterService = chapterService;
        this.chapterKnowledgePointService = chapterKnowledgePointService;
        this.enrollmentService = enrollmentService;
        this.userService = userService;
        this.courseAccessControl = courseAccessControl;
    }

    @Transactional(readOnly = true)
    public KnowledgeGraphStudyOverviewVO build(Long courseId, Long requestedStudentId,
                                               Authentication auth) {
        courseAccessControl.assertCanReadCourse(courseId, auth);
        Long principalId = AccessSupport.requirePrincipalId(auth);
        boolean student = courseAccessControl.isStudent(auth);
        if (student && requestedStudentId != null && !requestedStudentId.equals(principalId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "学生只能查看自己的图谱学情");
        }
        if (!student && requestedStudentId != null
                && !enrollmentService.hasApprovedEnrollment(requestedStudentId, courseId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "该学生不在此课程，无法读取学情");
        }

        List<KnowledgePoint> points = knowledgePointService.list(
                new LambdaQueryWrapper<KnowledgePoint>()
                        .eq(KnowledgePoint::getCourseId, courseId)
                        .orderByAsc(KnowledgePoint::getOrderIndex)
                        .orderByAsc(KnowledgePoint::getId));
        if (points.isEmpty()) {
            return empty(courseId, student ? principalId : requestedStudentId,
                    student ? "student" : requestedStudentId == null ? "class" : "student");
        }

        List<CourseChapter> chapters = chapterService.list(
                new LambdaQueryWrapper<CourseChapter>()
                        .eq(CourseChapter::getCourseId, courseId)
                        .orderByAsc(CourseChapter::getOrderIndex)
                        .orderByAsc(CourseChapter::getId));
        Map<Long, KnowledgePoint> pointById = points.stream()
                .collect(Collectors.toMap(KnowledgePoint::getId, point -> point, (a, b) -> a));
        Map<Long, CourseChapter> chapterById = chapters.stream()
                .collect(Collectors.toMap(CourseChapter::getId, chapter -> chapter, (a, b) -> a));
        Map<Long, Long> pointToChapter = resolvePointChapters(points, chapters, pointById);

        if (student) {
            return buildStudent(courseId, principalId, points, pointToChapter, chapterById);
        }
        if (requestedStudentId != null) {
            return buildStudent(courseId, requestedStudentId, points, pointToChapter, chapterById);
        }
        return buildClass(courseId, points, pointToChapter, chapterById);
    }

    // ==================== 单学生 ====================

    private KnowledgeGraphStudyOverviewVO buildStudent(Long courseId, Long studentId,
                                                       List<KnowledgePoint> points,
                                                       Map<Long, Long> pointToChapter,
                                                       Map<Long, CourseChapter> chapterById) {
        Map<Long, MasteryVO> mastery = masteryComponent.evaluate(points, studentId);
        Map<Long, ChapterCompletion> completion =
                loadChapterCompletion(studentId, courseId, chapterById);

        List<KnowledgeGraphStudyOverviewVO.PointStudyVO> rows = new ArrayList<>();
        for (KnowledgePoint point : points) {
            ChapterCompletion chapter = completionFor(point.getId(), pointToChapter,
                    completion, chapterById);
            rows.add(toPointStudy(point, mastery.get(point.getId()), chapter));
        }

        KnowledgeGraphStudyOverviewVO vo = base(courseId, "student", studentId, points, rows);
        User user = userService.getById(studentId);
        if (user != null) {
            vo.setStudentName(displayName(user));
        }
        return vo;
    }

    private KnowledgeGraphStudyOverviewVO.PointStudyVO toPointStudy(KnowledgePoint point,
                                                                   MasteryVO mastery,
                                                                   ChapterCompletion chapter) {
        KnowledgeGraphStudyOverviewVO.PointStudyVO row =
                new KnowledgeGraphStudyOverviewVO.PointStudyVO();
        row.setPointId(point.getId());
        row.setPointName(point.getName());
        row.setPointType(point.getPointType());
        if (mastery != null) {
            row.setMasteryScore(mastery.getScore());
            row.setMasteryLevel(mastery.getLevel());
            row.setAnswered(mastery.isAnswered());
            row.setTotalQuestions(mastery.getTotalQuestions());
            row.setAnsweredQuestions(mastery.getAnsweredQuestions());
            row.setCorrectQuestions(mastery.getCorrectQuestions());
            row.setWrongQuestions(mastery.getWrongQuestions());
            row.setPracticeCompletionRate(rate(mastery.getAnsweredQuestions(),
                    mastery.getTotalQuestions()));
            row.setNote(mastery.getNote());
        } else {
            row.setMasteryLevel("未评估");
            row.setNote("该知识点暂无学情数据");
        }
        if (chapter != null) {
            row.setChapterId(chapter.chapterId());
            row.setChapterTitle(chapter.chapterTitle());
            row.setChapterTaskDone(chapter.done());
            row.setChapterTaskTotal(chapter.total());
            row.setChapterCompletionRate(chapter.rate());
        }
        return row;
    }

    // ==================== 班级 ====================

    private KnowledgeGraphStudyOverviewVO buildClass(Long courseId,
                                                     List<KnowledgePoint> points,
                                                     Map<Long, Long> pointToChapter,
                                                     Map<Long, CourseChapter> chapterById) {
        List<CourseEnrollment> enrollments = enrollmentService.list(
                new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getCourseId, courseId)
                        .eq(CourseEnrollment::getIsActive, true)
                        .eq(CourseEnrollment::getApprovalStatus, "APPROVED"));
        List<Long> studentIds = enrollments.stream()
                .map(CourseEnrollment::getStudentId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
        Map<Long, User> users = studentIds.isEmpty() ? Collections.emptyMap()
                : userService.listByIds(studentIds).stream()
                .collect(Collectors.toMap(User::getId, user -> user, (a, b) -> a));
        boolean collectCompletion = studentIds.size() <= MAX_CLASS_COMPLETION_STUDENTS;
        Map<Long, Map<Long, ChapterOutlineComponent.ChapterTaskPointProgress>> classTaskPoints =
                collectCompletion
                        ? chapterOutlineComponent.taskPointCompletionForStudents(courseId, studentIds)
                        : Collections.emptyMap();

        Map<Long, PointAccumulator> accumulators = new LinkedHashMap<>();
        for (KnowledgePoint point : points) {
            accumulators.put(point.getId(), new PointAccumulator());
        }
        List<KnowledgeGraphStudyOverviewVO.StudentStudyVO> students = new ArrayList<>();
        Map<Long, Map<Long, MasteryVO>> masteryByStudent = studentIds.isEmpty()
                ? Collections.emptyMap()
                : masteryComponent.evaluateForStudents(points, studentIds);

        for (Long studentId : studentIds) {
            Map<Long, MasteryVO> mastery = masteryByStudent.getOrDefault(studentId,
                    Collections.emptyMap());
            Map<Long, ChapterCompletion> completion = collectCompletion
                    ? completionFromTaskPoints(classTaskPoints.getOrDefault(studentId,
                            Collections.emptyMap()), chapterById)
                    : Collections.emptyMap();
            List<BigDecimal> studentMastery = new ArrayList<>();
            List<BigDecimal> studentPractice = new ArrayList<>();
            List<BigDecimal> studentChapter = new ArrayList<>();
            int weak = 0;
            for (KnowledgePoint point : points) {
                MasteryVO m = mastery.get(point.getId());
                ChapterCompletion c = completionFor(point.getId(), pointToChapter,
                        completion, chapterById);
                PointAccumulator acc = accumulators.get(point.getId());
                if (acc != null) {
                    acc.add(m, c);
                }
                if (m != null && m.isAnswered() && m.getScore() != null) {
                    studentMastery.add(m.getScore());
                    if (m.getScore().compareTo(new BigDecimal("60")) < 0) {
                        weak++;
                    }
                }
                BigDecimal practice = m == null ? null
                        : rate(m.getAnsweredQuestions(), m.getTotalQuestions());
                if (practice != null) {
                    studentPractice.add(practice);
                }
                if (c != null && c.rate() != null) {
                    studentChapter.add(c.rate());
                }
            }
            KnowledgeGraphStudyOverviewVO.StudentStudyVO summary =
                    new KnowledgeGraphStudyOverviewVO.StudentStudyVO();
            summary.setStudentId(studentId);
            User user = users.get(studentId);
            if (user != null) {
                summary.setStudentName(displayName(user));
                summary.setStudentNo(user.getStudentId());
            }
            summary.setAverageMastery(average(studentMastery));
            summary.setAveragePracticeCompletion(average(studentPractice));
            summary.setAverageChapterCompletion(average(studentChapter));
            summary.setAssessedPointCount(studentMastery.size());
            summary.setWeakPointCount(weak);
            students.add(summary);
        }
        students.sort(Comparator
                .comparing(KnowledgeGraphStudyOverviewVO.StudentStudyVO::getAverageMastery,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(KnowledgeGraphStudyOverviewVO.StudentStudyVO::getStudentId));

        List<KnowledgeGraphStudyOverviewVO.PointStudyVO> rows = new ArrayList<>();
        for (KnowledgePoint point : points) {
            rows.add(accumulators.get(point.getId()).toVO(point));
        }
        KnowledgeGraphStudyOverviewVO vo = base(courseId, "class", null, points, rows);
        vo.setStudents(students);
        vo.getSummary().setStudentCount(studentIds.size());
        return vo;
    }

    private KnowledgeGraphStudyOverviewVO base(Long courseId, String scope, Long studentId,
                                               List<KnowledgePoint> points,
                                               List<KnowledgeGraphStudyOverviewVO.PointStudyVO> rows) {
        KnowledgeGraphStudyOverviewVO vo = new KnowledgeGraphStudyOverviewVO();
        vo.setCourseId(courseId);
        vo.setScope(scope);
        vo.setStudentId(studentId);
        vo.setGeneratedAt(LocalDateTime.now());
        vo.setPoints(rows);
        KnowledgeGraphStudyOverviewVO.Summary summary =
                new KnowledgeGraphStudyOverviewVO.Summary();
        summary.setPointCount(points.size());
        summary.setAssessedPointCount((int) rows.stream()
                .filter(row -> row.getMasteryScore() != null).count());
        summary.setAverageMastery(average(rows.stream()
                .map(KnowledgeGraphStudyOverviewVO.PointStudyVO::getMasteryScore).toList()));
        summary.setAveragePracticeCompletion(average(rows.stream()
                .map(KnowledgeGraphStudyOverviewVO.PointStudyVO::getPracticeCompletionRate).toList()));
        summary.setAverageChapterCompletion(average(rows.stream()
                .map(KnowledgeGraphStudyOverviewVO.PointStudyVO::getChapterCompletionRate).toList()));
        vo.setSummary(summary);
        return vo;
    }

    private KnowledgeGraphStudyOverviewVO empty(Long courseId, Long studentId, String scope) {
        KnowledgeGraphStudyOverviewVO vo = new KnowledgeGraphStudyOverviewVO();
        vo.setCourseId(courseId);
        vo.setScope(scope);
        vo.setStudentId(studentId);
        vo.setGeneratedAt(LocalDateTime.now());
        vo.setPoints(List.of());
        KnowledgeGraphStudyOverviewVO.Summary summary =
                new KnowledgeGraphStudyOverviewVO.Summary();
        vo.setSummary(summary);
        return vo;
    }

    // ==================== 章节完成率 ====================

    /**
     * 学生章节任务点完成率。直接复用学生大纲的唯一完成态口径
     * （{@code chapter_item_progress}），不在这里另造一套“完成”定义。
     *
     * <p>4178 这类课程会同时存在“教材章节目录”和“带任务点的学习章节目录”两套章节树：
     * 图谱点通过 {@code chapter_knowledge_points} 挂在前者，任务点却挂在后者。若只按
     * 章节 ID 精确匹配，整门课的完成率会全部为空。这里按<b>章节根节点的 order_index</b>
     * 做桥接，只用于把同一章的任务完成率显示到该章知识点上，不改变知识点归属。</p>
     */
    private Map<Long, ChapterCompletion> loadChapterCompletion(Long studentId, Long courseId,
                                                               Map<Long, CourseChapter> chapterById) {
        Map<String, Object> outline = chapterOutlineComponent.studentOutline(studentId, courseId);
        Map<Long, ChapterCompletion> result = new HashMap<>();
        Object raw = outline == null ? null : outline.get("chapters");
        if (!(raw instanceof List<?> list)) {
            return result;
        }
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                flattenChapter(map, result, chapterById);
            }
        }
        if (result.isEmpty()) {
            return loadChapterCompletionFromTaskPoints(studentId, courseId, chapterById);
        }
        return result;
    }

    /**
     * 学生大纲只收“已发布章节”。真实课程里存在任务点挂在未发布章节副本、而学生进度
     * 已经落库的双轨数据（4178 的 7003079–7003086 即此类）；此时大纲会返回 0 个任务点。
     * 图谱学情不能因此把整门课的完成率判空，改从章节任务点协作者按章统计，口径仍是
     * “已完成任务点 / 已发布任务点”，不另造完成定义。
     */
    private Map<Long, ChapterCompletion> loadChapterCompletionFromTaskPoints(
            Long studentId, Long courseId, Map<Long, CourseChapter> chapterById) {
        Map<Long, ChapterOutlineComponent.ChapterTaskPointProgress> taskPoints =
                chapterOutlineComponent.taskPointCompletion(studentId, courseId);
        return completionFromTaskPoints(taskPoints, chapterById);
    }

    private Map<Long, ChapterCompletion> completionFromTaskPoints(
            Map<Long, ChapterOutlineComponent.ChapterTaskPointProgress> taskPoints,
            Map<Long, CourseChapter> chapterById) {
        Map<Long, ChapterCompletion> result = new HashMap<>();
        taskPoints.forEach((chapterId, progress) -> {
            CourseChapter chapter = chapterById.get(chapterId);
            result.put(chapterId, new ChapterCompletion(chapterId,
                    chapter == null ? null : chapter.getTitle(), progress.done(), progress.total(),
                    rate(progress.done(), progress.total()), rootOrder(chapterId, chapterById)));
        });
        return result;
    }

    private void flattenChapter(Map<?, ?> map, Map<Long, ChapterCompletion> result,
                                Map<Long, CourseChapter> chapterById) {
        Object idValue = map.get("id");
        if (idValue instanceof Number number) {
            Long chapterId = number.longValue();
            int total = intValue(map.get("taskPointTotal"));
            int done = intValue(map.get("taskPointDone"));
            if (total > 0) {
                result.put(chapterId, new ChapterCompletion(chapterId,
                        stringValue(map.get("title")), done, total,
                        rate(done, total), rootOrder(chapterId, chapterById)));
            }
        }
        Object children = map.get("children");
        if (children instanceof List<?> list) {
            for (Object child : list) {
                if (child instanceof Map<?, ?> childMap) {
                    flattenChapter(childMap, result, chapterById);
                }
            }
        }
    }

    /**
     * 先按显式章节 ID 取完成率；取不到时按章节根节点的 order_index 桥接到带任务点的
     * 同一章。同一根序号有多个候选时取任务点更多的那个，避免子章节/空壳章节抢先命中。
     */
    private ChapterCompletion completionFor(Long pointId, Map<Long, Long> pointToChapter,
                                            Map<Long, ChapterCompletion> completion,
                                            Map<Long, CourseChapter> chapterById) {
        Long mappedChapterId = pointToChapter.get(pointId);
        if (mappedChapterId == null) {
            return null;
        }
        ChapterCompletion exact = completion.get(mappedChapterId);
        if (exact != null) {
            return exact;
        }
        Integer mappedOrder = rootOrder(mappedChapterId, chapterById);
        if (mappedOrder == null) {
            return null;
        }
        return completion.values().stream()
                .filter(item -> mappedOrder.equals(item.rootOrder()))
                .max(Comparator.comparingInt(ChapterCompletion::total)
                        .thenComparing(ChapterCompletion::chapterId))
                .orElse(null);
    }

    /** 章节根节点的 order_index；父链断裂或环时回退当前节点。 */
    private static Integer rootOrder(Long chapterId, Map<Long, CourseChapter> chapterById) {
        CourseChapter current = chapterById.get(chapterId);
        if (current == null) {
            return null;
        }
        Set<Long> visited = new HashSet<>();
        while (current.getParentId() != null && visited.add(current.getId())) {
            CourseChapter parent = chapterById.get(current.getParentId());
            if (parent == null) {
                break;
            }
            current = parent;
        }
        return current.getOrderIndex();
    }

    /**
     * 知识点 → 平台章节：先认 {@code chapter_knowledge_points} 显式映射；没有映射时沿
     * 父链找到教材 CHAPTER 节点，再按归一化标题匹配平台章。只决定“这个点该显示哪一章的
     * 任务完成率”，不参与题库或资源归属判断。
     */
    private Map<Long, Long> resolvePointChapters(List<KnowledgePoint> points,
                                                 List<CourseChapter> chapters,
                                                 Map<Long, KnowledgePoint> pointById) {
        Map<Long, Long> result = new HashMap<>();
        if (chapters.isEmpty()) {
            return result;
        }
        List<Long> chapterIds = chapters.stream().map(CourseChapter::getId).toList();
        Map<Long, Long> explicit = new HashMap<>();
        for (ChapterKnowledgePoint mapping : chapterKnowledgePointService.list(
                new LambdaQueryWrapper<ChapterKnowledgePoint>()
                        .in(ChapterKnowledgePoint::getChapterId, chapterIds))) {
            if (mapping.getChapterId() != null && mapping.getKnowledgePointId() != null) {
                explicit.putIfAbsent(mapping.getKnowledgePointId(), mapping.getChapterId());
            }
        }
        Map<String, Long> chapterByTitle = new HashMap<>();
        for (CourseChapter chapter : chapters) {
            chapterByTitle.putIfAbsent(normalize(chapter.getTitle()), chapter.getId());
        }
        for (KnowledgePoint point : points) {
            Long chapterId = explicit.get(point.getId());
            if (chapterId == null) {
                KnowledgePoint cursor = point;
                Set<Long> visited = new HashSet<>();
                while (cursor != null && visited.add(cursor.getId())) {
                    if ("CHAPTER".equalsIgnoreCase(cursor.getPointType())) {
                        chapterId = chapterByTitle.get(normalize(cursor.getName()));
                        break;
                    }
                    cursor = cursor.getParentId() == null ? null : pointById.get(cursor.getParentId());
                }
            }
            if (chapterId != null) {
                result.put(point.getId(), chapterId);
            }
        }
        return result;
    }

    private static int intValue(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static BigDecimal rate(int numerator, int denominator) {
        if (denominator <= 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator)
                .multiply(HUNDRED)
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal average(List<BigDecimal> values) {
        List<BigDecimal> valid = values.stream().filter(Objects::nonNull).toList();
        if (valid.isEmpty()) {
            return null;
        }
        BigDecimal sum = valid.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(valid.size()), 2, RoundingMode.HALF_UP);
    }

    private static String displayName(User user) {
        if (user.getFullName() != null && !user.getFullName().isBlank()) {
            return user.getFullName();
        }
        return user.getUsername();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").toLowerCase();
    }

    private record ChapterCompletion(Long chapterId, String chapterTitle,
                                     int done, int total, BigDecimal rate,
                                     Integer rootOrder) {
    }

    private static final class PointAccumulator {
        private final List<BigDecimal> masteries = new ArrayList<>();
        private final List<BigDecimal> practices = new ArrayList<>();
        private final List<BigDecimal> chapters = new ArrayList<>();
        private int answeredStudents;
        private int weakStudents;
        private int totalQuestions;
        private String note;

        void add(MasteryVO mastery, ChapterCompletion completion) {
            if (mastery != null && mastery.isAnswered() && mastery.getScore() != null) {
                masteries.add(mastery.getScore());
                answeredStudents++;
                totalQuestions = Math.max(totalQuestions, mastery.getTotalQuestions());
                if (mastery.getScore().compareTo(new BigDecimal("60")) < 0) {
                    weakStudents++;
                }
                note = mastery.getNote();
            }
            if (mastery != null) {
                BigDecimal practice = rate(mastery.getAnsweredQuestions(), mastery.getTotalQuestions());
                if (practice != null) {
                    practices.add(practice);
                }
            }
            if (completion != null && completion.rate() != null) {
                chapters.add(completion.rate());
            }
        }

        KnowledgeGraphStudyOverviewVO.PointStudyVO toVO(KnowledgePoint point) {
            KnowledgeGraphStudyOverviewVO.PointStudyVO row =
                    new KnowledgeGraphStudyOverviewVO.PointStudyVO();
            row.setPointId(point.getId());
            row.setPointName(point.getName());
            row.setPointType(point.getPointType());
            row.setMasteryScore(average(masteries));
            row.setMasteryLevel(levelOf(row.getMasteryScore()));
            row.setAnswered(answeredStudents > 0);
            row.setTotalQuestions(totalQuestions);
            row.setAnsweredStudentCount(answeredStudents);
            row.setWeakStudentCount(weakStudents);
            row.setPracticeCompletionRate(average(practices));
            row.setChapterCompletionRate(average(chapters));
            row.setNote(answeredStudents == 0
                    ? "班级暂无作答记录" : "班级 " + answeredStudents + " 人有作答记录");
            return row;
        }

        private static String levelOf(BigDecimal score) {
            if (score == null) {
                return "未评估";
            }
            if (score.compareTo(new BigDecimal("85")) >= 0) {
                return "优秀";
            }
            if (score.compareTo(new BigDecimal("70")) >= 0) {
                return "良好";
            }
            if (score.compareTo(new BigDecimal("60")) >= 0) {
                return "合格";
            }
            return "待巩固";
        }
    }
}
