package com.aicourse.shared.security;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.assessment.model.Question;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.course.domain.TaskService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 教师端归属校验唯一实现。
 *
 * <p>Controller 拆分后，课程/作业/题目/章节/学生归属判定必须共用本组件，
 * 不得在多个控制器里各写一套；拒绝语义仍为：不存在 → 404，越权 → 403。</p>
 *
 * <p>V80 / SC-09 起分两档：{@code assert*Owner} 是<b>负责人专属</b>（治理、成绩、学情）；
 * {@code assert*ContentManage} 是<b>内容编辑面</b>（负责人或课程协作者）——
 * 章节、题库、作业的教师侧写路径走后者。</p>
 */
@Component
public class TeacherAccessGuard {

    private final CourseService courseService;
    private final TaskService taskService;
    private final QuestionService questionService;
    private final CourseChapterService chapterService;
    private final CourseEnrollmentService enrollmentService;
    private final CourseAccessControl courseAccessControl;

    public TeacherAccessGuard(CourseService courseService,
                              TaskService taskService,
                              QuestionService questionService,
                              CourseChapterService chapterService,
                              CourseEnrollmentService enrollmentService,
                              CourseAccessControl courseAccessControl) {
        this.courseService = courseService;
        this.taskService = taskService;
        this.questionService = questionService;
        this.chapterService = chapterService;
        this.enrollmentService = enrollmentService;
        this.courseAccessControl = courseAccessControl;
    }

    /** 教师须为课程授课教师，管理员放行。 */
    public void assertCourseOwner(Long courseId, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        if (isAdmin(auth)) {
            return;
        }
        Course course = courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
        }
        if (!userId.equals(course.getTeacherId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权操作该课程");
        }
    }

    /** 作业必须存在且其课程归当前教师。 */
    public void assertTaskOwner(Long taskId, Authentication auth) {
        Task task = taskService.getById(taskId);
        if (task == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "作业不存在");
        }
        assertCourseOwner(task.getCourseId(), auth);
    }

    /** 题目有课程归属时校验课程；历史无课程的题目按原行为放行。 */
    public void assertQuestionOwner(Long questionId, Authentication auth) {
        Question question = questionService.getById(questionId);
        if (question == null) {
            throw new BusinessException("题目不存在");
        }
        if (question.getCourseId() != null) {
            assertCourseOwner(question.getCourseId(), auth);
        }
    }

    /**
     * 课程<b>内容编辑面</b>校验（V80 / SC-09）：课程负责人、课程协作者或管理员放行。
     * 仅用于章节 / 题库 / 作业等内容写路径；移交、归档、名单、成绩、学情与统计仍走
     * {@link #assertCourseOwner}（负责人专属）。
     */
    public void assertCourseContentManage(Long courseId, Authentication auth) {
        if (isAdmin(auth)) {
            return;
        }
        Course course = courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
        }
        Long userId = (Long) auth.getPrincipal();
        if (!userId.equals(course.getTeacherId())
                && !courseAccessControl.isCollaborator(course.getId(), userId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权操作该课程");
        }
    }

    /** 作业内容编辑面：作业存在，且当前用户可编辑其课程内容（负责人 / 协作者 / 管理员）。 */
    public void assertTaskContentManage(Long taskId, Authentication auth) {
        Task task = taskService.getById(taskId);
        if (task == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "作业不存在");
        }
        assertCourseContentManage(task.getCourseId(), auth);
    }

    /** 题目内容编辑面：题目存在，有课程归属时校验课程内容编辑权（无课程的历史题按原行为放行）。 */
    public void assertQuestionContentManage(Long questionId, Authentication auth) {
        Question question = questionService.getById(questionId);
        if (question == null) {
            throw new BusinessException("题目不存在");
        }
        if (question.getCourseId() != null) {
            assertCourseContentManage(question.getCourseId(), auth);
        }
    }

    /**
     * 当前教师可编辑内容的课程ID集合：负责人课程 ∪ 课程协作者课程（V80 / SC-09）。
     * 用于「不指定课程」的列表收敛（如教师题库），避免协作者看不见自己参与建设的课程。
     */
    public List<Long> contentEditableCourseIds(Long userId) {
        List<Long> ids = new ArrayList<>(courseService.list(new LambdaQueryWrapper<Course>()
                        .eq(Course::getTeacherId, userId))
                .stream()
                .map(Course::getId)
                .filter(Objects::nonNull)
                .toList());
        ids.addAll(courseAccessControl.collaboratedCourseIds(userId));
        return ids.stream().distinct().toList();
    }

    /** chapterId 必须真实属于 courseId（防「自己的课程 ID + 他人的章节 ID」）。 */
    public void assertChapterBelongsToCourse(Long courseId, Long chapterId) {
        CourseChapter chapter = chapterService.getById(chapterId);
        if (chapter == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "章节不存在");
        }
        if (!courseId.equals(chapter.getCourseId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权操作该章节");
        }
    }

    /** 当前教师须为该学生的在读授课教师，管理员放行。 */
    public void assertTeacherOwnsStudent(Long studentId, Authentication auth) {
        if (isAdmin(auth)) {
            return;
        }
        Long teacherId = (Long) auth.getPrincipal();
        if (!enrollmentService.hasApprovedEnrollmentWithTeacher(studentId, teacherId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权查看该学生学情");
        }
    }

    /** 是否管理员角色：课程归属类校验对管理员放行。 */
    public boolean isAdmin(Authentication auth) {
        return AccessSupport.isAdmin(auth);
    }
}
