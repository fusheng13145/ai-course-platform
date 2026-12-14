package com.aicourse.assessment.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.command.GroupTaskGradeDTO;
import com.aicourse.assessment.model.command.GroupTaskSaveDTO;
import com.aicourse.assessment.model.command.GroupTaskSubmissionDTO;
import com.aicourse.course.model.CourseGroup;
import com.aicourse.course.model.CourseGroupMember;
import com.aicourse.assessment.model.GroupTask;
import com.aicourse.assessment.model.GroupTaskSubmission;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.CourseGroupMapper;
import com.aicourse.course.infrastructure.CourseGroupMemberMapper;
import com.aicourse.assessment.infrastructure.GroupTaskMapper;
import com.aicourse.assessment.infrastructure.GroupTaskSubmissionMapper;
import com.aicourse.identity.infrastructure.UserMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.assessment.domain.GroupTaskService;
import com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent;
import com.aicourse.learning.domain.ClassroomActivityNotifier;
import com.aicourse.assessment.model.GroupTaskVOs;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aicourse.course.model.TaskVO;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 分组任务实现（V61）：以固定分组为提交与评分单元。 */
@Service
public class GroupTaskServiceImpl implements GroupTaskService {

    private static final String TASK_DRAFT = "DRAFT";
    private static final String TASK_PUBLISHED = "PUBLISHED";
    private static final String TASK_CLOSED = "CLOSED";

    private static final String SUB_DRAFT = "DRAFT";
    private static final String SUB_SUBMITTED = "SUBMITTED";
    private static final String SUB_GRADED = "GRADED";

    private static final BigDecimal DEFAULT_MAX_SCORE = new BigDecimal("100.00");

    private final GroupTaskMapper taskMapper;
    private final GroupTaskSubmissionMapper submissionMapper;
    private final CourseGroupMapper groupMapper;
    private final CourseGroupMemberMapper groupMemberMapper;
    private final UserMapper userMapper;
    private final CourseAccessControl courseAccessControl;
    private final ClassroomActivityNotifier activityNotifier;
    private final GradeAutoRecalcComponent gradeAutoRecalc;

    public GroupTaskServiceImpl(GroupTaskMapper taskMapper,
                                GroupTaskSubmissionMapper submissionMapper,
                                CourseGroupMapper groupMapper,
                                CourseGroupMemberMapper groupMemberMapper,
                                UserMapper userMapper,
                                CourseAccessControl courseAccessControl,
                                ClassroomActivityNotifier activityNotifier,
                                GradeAutoRecalcComponent gradeAutoRecalc) {
        this.taskMapper = taskMapper;
        this.submissionMapper = submissionMapper;
        this.groupMapper = groupMapper;
        this.groupMemberMapper = groupMemberMapper;
        this.userMapper = userMapper;
        this.courseAccessControl = courseAccessControl;
        this.activityNotifier = activityNotifier;
        this.gradeAutoRecalc = gradeAutoRecalc;
    }

    @Override
    public List<GroupTaskVOs.TaskVO> listForTeacher(Long courseId, Authentication auth) {
        courseAccessControl.assertCanManageCourse(courseId, auth);
        List<GroupTask> tasks = taskMapper.selectList(new LambdaQueryWrapper<GroupTask>()
                .eq(GroupTask::getCourseId, courseId)
                .orderByDesc(GroupTask::getCreatedAt)
                .orderByDesc(GroupTask::getId));
        if (tasks.isEmpty()) {
            return List.of();
        }
        int groupCount = groupCount(courseId);
        Map<Long, List<GroupTaskSubmission>> byTask = submissionsByTask(courseId);
        List<GroupTaskVOs.TaskVO> result = new ArrayList<>();
        for (GroupTask task : tasks) {
            result.add(toTaskVO(task, groupCount, byTask.getOrDefault(task.getId(), List.of())));
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GroupTaskVOs.TaskVO create(Long courseId, GroupTaskSaveDTO body, Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        GroupTask task = new GroupTask();
        task.setCourseId(courseId);
        task.setStatus(TASK_DRAFT);
        task.setCreatedBy(currentUserId(auth));
        applySave(task, body);
        taskMapper.insert(task);
        return toTaskVO(task, groupCount(courseId), List.of());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GroupTaskVOs.TaskVO update(Long courseId, Long taskId, GroupTaskSaveDTO body, Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        GroupTask task = requireTask(courseId, taskId);
        if (!TASK_DRAFT.equals(task.getStatus())) {
            throw new BusinessException("只有草稿状态的分组任务可以修改");
        }
        applySave(task, body);
        taskMapper.updateById(task);
        return toTaskVO(task, groupCount(courseId),
                submissionMapper.selectList(new LambdaQueryWrapper<GroupTaskSubmission>()
                        .eq(GroupTaskSubmission::getTaskId, taskId)));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long courseId, Long taskId, Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        GroupTask task = requireTask(courseId, taskId);
        if (!TASK_DRAFT.equals(task.getStatus())) {
            throw new BusinessException("只有草稿状态的分组任务可以删除");
        }
        long submissions = submissionMapper.selectCount(new LambdaQueryWrapper<GroupTaskSubmission>()
                .eq(GroupTaskSubmission::getTaskId, taskId));
        if (submissions > 0) {
            throw new BusinessException("该任务已有分组提交，不能删除");
        }
        taskMapper.deleteById(taskId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GroupTaskVOs.TaskVO publish(Long courseId, Long taskId, Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        GroupTask task = requireTask(courseId, taskId);
        if (!TASK_DRAFT.equals(task.getStatus())) {
            throw new BusinessException("只有草稿状态的分组任务可以发布");
        }
        if (task.getDueAt() != null && !task.getDueAt().isAfter(LocalDateTime.now())) {
            throw new BusinessException("截止时间必须晚于当前时间");
        }
        task.setStatus(TASK_PUBLISHED);
        taskMapper.updateById(task);
        activityNotifier.notifyPublished(courseId, "GROUP_TASK", taskId, "分组任务",
                task.getTitle(), "/student/courses/" + courseId + "/groupTasks",
                "GROUP_TASK", "GROUP_TASK");
        return toTaskVO(task, groupCount(courseId), List.of());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GroupTaskVOs.TaskVO close(Long courseId, Long taskId, Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        GroupTask task = requireTask(courseId, taskId);
        if (TASK_CLOSED.equals(task.getStatus())) {
            return toTaskVO(task, groupCount(courseId), List.of());
        }
        if (!TASK_PUBLISHED.equals(task.getStatus())) {
            throw new BusinessException("只有已发布的分组任务可以结束");
        }
        task.setStatus(TASK_CLOSED);
        taskMapper.updateById(task);
        return toTaskVO(task, groupCount(courseId), List.of());
    }

    @Override
    public GroupTaskVOs.BoardVO board(Long courseId, Long taskId, Authentication auth) {
        courseAccessControl.assertCanManageCourse(courseId, auth);
        GroupTask task = requireTask(courseId, taskId);
        List<CourseGroup> groups = groupMapper.selectList(new LambdaQueryWrapper<CourseGroup>()
                .eq(CourseGroup::getCourseId, courseId)
                .orderByAsc(CourseGroup::getSortOrder)
                .orderByAsc(CourseGroup::getId));
        List<CourseGroupMember> members = groupMemberMapper.selectList(new LambdaQueryWrapper<CourseGroupMember>()
                .eq(CourseGroupMember::getCourseId, courseId));
        Map<Long, Integer> memberCounts = new HashMap<>();
        for (CourseGroupMember member : members) {
            memberCounts.merge(member.getGroupId(), 1, Integer::sum);
        }
        List<GroupTaskSubmission> submissions = submissionMapper.selectList(
                new LambdaQueryWrapper<GroupTaskSubmission>()
                        .eq(GroupTaskSubmission::getTaskId, taskId));
        Map<Long, GroupTaskSubmission> byGroup = new HashMap<>();
        Set<Long> userIds = new HashSet<>();
        for (GroupTaskSubmission submission : submissions) {
            byGroup.put(submission.getGroupId(), submission);
            if (submission.getSubmittedBy() != null) {
                userIds.add(submission.getSubmittedBy());
            }
        }
        Map<Long, User> users = usersByIds(userIds);
        List<GroupTaskVOs.GroupSubmissionVO> rows = new ArrayList<>();
        for (CourseGroup group : groups) {
            rows.add(toGroupRow(group, memberCounts.getOrDefault(group.getId(), 0),
                    byGroup.get(group.getId()), users));
        }
        GroupTaskVOs.BoardVO board = new GroupTaskVOs.BoardVO();
        board.setTask(toTaskVO(task, groups.size(), submissions));
        board.setGroups(rows);
        return board;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GroupTaskVOs.GroupSubmissionVO grade(Long courseId, Long taskId, Long submissionId,
                                                GroupTaskGradeDTO body, Authentication auth) {
        courseAccessControl.assertCanManageCourse(courseId, auth);
        GroupTask task = requireTask(courseId, taskId);
        GroupTaskSubmission submission = submissionId == null ? null : submissionMapper.selectById(submissionId);
        if (submission == null || !Objects.equals(submission.getTaskId(), taskId)
                || !Objects.equals(submission.getCourseId(), courseId)) {
            throw new BusinessException(ApiCode.NOT_FOUND, "分组提交不存在");
        }
        if (!SUB_SUBMITTED.equals(submission.getStatus()) && !SUB_GRADED.equals(submission.getStatus())) {
            throw new BusinessException("小组尚未提交，不能评分");
        }
        BigDecimal max = task.getMaxScore() == null ? DEFAULT_MAX_SCORE : task.getMaxScore();
        if (body.getScore() == null || body.getScore().compareTo(BigDecimal.ZERO) < 0
                || body.getScore().compareTo(max) > 0) {
            throw new BusinessException("得分需在 0 到 " + max.stripTrailingZeros().toPlainString() + " 之间");
        }
        submission.setScore(body.getScore());
        submission.setFeedback(trimToNull(body.getFeedback()));
        submission.setStatus(SUB_GRADED);
        submission.setGradedBy(currentUserId(auth));
        submission.setGradedAt(LocalDateTime.now());
        submissionMapper.updateById(submission);
        CourseGroup group = groupMapper.selectById(submission.getGroupId());
        List<Long> memberIds = groupMemberMapper.selectList(new LambdaQueryWrapper<CourseGroupMember>()
                        .eq(CourseGroupMember::getGroupId, submission.getGroupId()))
                .stream()
                .map(CourseGroupMember::getStudentId)
                .filter(Objects::nonNull)
                .toList();
        gradeAutoRecalc.recalcStudentsAfterCommit(memberIds, courseId);
        Map<Long, User> users = usersByIds(submission.getSubmittedBy() == null
                ? Set.of() : Set.of(submission.getSubmittedBy()));
        return toGroupRow(group, group == null ? 0 : memberCount(group.getId()), submission, users);
    }

    @Override
    public List<GroupTaskVOs.StudentTaskVO> listForStudent(Long courseId, Long studentId, Authentication auth) {
        requireStudent(studentId);
        courseAccessControl.assertCanReadCourse(courseId, auth);
        List<GroupTask> tasks = taskMapper.selectList(new LambdaQueryWrapper<GroupTask>()
                .eq(GroupTask::getCourseId, courseId)
                .in(GroupTask::getStatus, TASK_PUBLISHED, TASK_CLOSED)
                .orderByDesc(GroupTask::getCreatedAt)
                .orderByDesc(GroupTask::getId));
        if (tasks.isEmpty()) {
            return List.of();
        }
        CourseGroup group = findGroup(courseId, studentId);
        Map<Long, GroupTaskSubmission> byTask = new HashMap<>();
        if (group != null) {
            for (GroupTaskSubmission submission : submissionMapper.selectList(
                    new LambdaQueryWrapper<GroupTaskSubmission>()
                            .eq(GroupTaskSubmission::getCourseId, courseId)
                            .eq(GroupTaskSubmission::getGroupId, group.getId()))) {
                byTask.put(submission.getTaskId(), submission);
            }
        }
        Integer memberCount = group == null ? 0 : memberCount(group.getId());
        List<GroupTaskVOs.StudentTaskVO> result = new ArrayList<>();
        for (GroupTask task : tasks) {
            result.add(toStudentVO(task, group, memberCount, byTask.get(task.getId())));
        }
        return result;
    }

    @Override
    public GroupTaskVOs.StudentTaskVO detailForStudent(Long courseId, Long taskId, Long studentId,
                                                       Authentication auth) {
        requireStudent(studentId);
        courseAccessControl.assertCanReadCourse(courseId, auth);
        GroupTask task = requireTask(courseId, taskId);
        if (TASK_DRAFT.equals(task.getStatus())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "分组任务尚未发布");
        }
        CourseGroup group = findGroup(courseId, studentId);
        GroupTaskSubmission submission = group == null ? null : findSubmission(taskId, group.getId());
        return toStudentVO(task, group, group == null ? 0 : memberCount(group.getId()), submission);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GroupTaskVOs.StudentTaskVO saveDraft(Long courseId, Long taskId, GroupTaskSubmissionDTO body,
                                                Long studentId, Authentication auth) {
        return save(courseId, taskId, body, studentId, auth, false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public GroupTaskVOs.StudentTaskVO submit(Long courseId, Long taskId, GroupTaskSubmissionDTO body,
                                             Long studentId, Authentication auth) {
        return save(courseId, taskId, body, studentId, auth, true);
    }

    private GroupTaskVOs.StudentTaskVO save(Long courseId, Long taskId, GroupTaskSubmissionDTO body,
                                            Long studentId, Authentication auth, boolean submit) {
        requireStudent(studentId);
        courseAccessControl.assertCanReadCourse(courseId, auth);
        GroupTask task = requireTask(courseId, taskId);
        if (!TASK_PUBLISHED.equals(task.getStatus())) {
            throw new BusinessException("分组任务未发布或已结束，不能提交");
        }
        if (task.getDueAt() != null && LocalDateTime.now().isAfter(task.getDueAt())) {
            throw new BusinessException("分组任务已过截止时间");
        }
        CourseGroup group = findGroup(courseId, studentId);
        if (group == null) {
            throw new BusinessException("你还没有分组，无法提交分组任务");
        }
        String content = body == null ? null : trimToNull(body.getContent());
        if (submit && content == null) {
            throw new BusinessException("提交内容不能为空");
        }
        GroupTaskSubmission submission = findSubmission(taskId, group.getId());
        if (submission != null && SUB_GRADED.equals(submission.getStatus())) {
            throw new BusinessException("该分组任务已评分，不能修改");
        }
        if (submission == null) {
            submission = new GroupTaskSubmission();
            submission.setTaskId(taskId);
            submission.setCourseId(courseId);
            submission.setGroupId(group.getId());
        }
        submission.setContent(content);
        if (submit) {
            submission.setStatus(SUB_SUBMITTED);
            submission.setSubmittedBy(studentId);
            submission.setSubmittedAt(LocalDateTime.now());
            if (submission.getId() == null) {
                submissionMapper.insert(submission);
            } else {
                submissionMapper.updateById(submission);
            }
        } else {
            submission.setStatus(SUB_DRAFT);
            submission.setSubmittedBy(null);
            submission.setSubmittedAt(null);
            if (submission.getId() == null) {
                submissionMapper.insert(submission);
            } else {
                submissionMapper.updateById(submission);
            }
        }
        return toStudentVO(task, group, memberCount(group.getId()), submission);
    }

    private void applySave(GroupTask task, GroupTaskSaveDTO body) {
        String title = body.getTitle() == null ? null : body.getTitle().trim();
        if (title == null || title.isBlank()) {
            throw new BusinessException("任务标题不能为空");
        }
        if (title.length() > 200) {
            throw new BusinessException("任务标题不能超过 200 个字符");
        }
        BigDecimal maxScore = body.getMaxScore() == null ? DEFAULT_MAX_SCORE : body.getMaxScore();
        if (maxScore.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("满分必须大于 0");
        }
        if (body.getDueAt() != null && body.getDueAt().isBefore(LocalDateTime.now())) {
            throw new BusinessException("截止时间必须晚于当前时间");
        }
        task.setTitle(title);
        task.setDescription(trimToNull(body.getDescription()));
        task.setDueAt(body.getDueAt());
        task.setMaxScore(maxScore);
    }

    private GroupTask requireTask(Long courseId, Long taskId) {
        GroupTask task = taskId == null ? null : taskMapper.selectById(taskId);
        if (task == null || !Objects.equals(task.getCourseId(), courseId)) {
            throw new BusinessException(ApiCode.NOT_FOUND, "分组任务不存在");
        }
        return task;
    }

    private CourseGroup findGroup(Long courseId, Long studentId) {
        CourseGroupMember membership = groupMemberMapper.selectOne(new LambdaQueryWrapper<CourseGroupMember>()
                .eq(CourseGroupMember::getCourseId, courseId)
                .eq(CourseGroupMember::getStudentId, studentId)
                .last("LIMIT 1"));
        if (membership == null) {
            return null;
        }
        CourseGroup group = groupMapper.selectById(membership.getGroupId());
        return group != null && Objects.equals(group.getCourseId(), courseId) ? group : null;
    }

    private GroupTaskSubmission findSubmission(Long taskId, Long groupId) {
        return submissionMapper.selectOne(new LambdaQueryWrapper<GroupTaskSubmission>()
                .eq(GroupTaskSubmission::getTaskId, taskId)
                .eq(GroupTaskSubmission::getGroupId, groupId)
                .last("LIMIT 1"));
    }

    private int groupCount(Long courseId) {
        return Math.toIntExact(groupMapper.selectCount(new LambdaQueryWrapper<CourseGroup>()
                .eq(CourseGroup::getCourseId, courseId)));
    }

    private int memberCount(Long groupId) {
        return Math.toIntExact(groupMemberMapper.selectCount(new LambdaQueryWrapper<CourseGroupMember>()
                .eq(CourseGroupMember::getGroupId, groupId)));
    }

    private Map<Long, List<GroupTaskSubmission>> submissionsByTask(Long courseId) {
        Map<Long, List<GroupTaskSubmission>> byTask = new HashMap<>();
        for (GroupTaskSubmission submission : submissionMapper.selectList(
                new LambdaQueryWrapper<GroupTaskSubmission>()
                        .eq(GroupTaskSubmission::getCourseId, courseId))) {
            byTask.computeIfAbsent(submission.getTaskId(), key -> new ArrayList<>()).add(submission);
        }
        return byTask;
    }

    private Map<Long, User> usersByIds(Set<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, User> users = new HashMap<>();
        for (User user : userMapper.selectBatchIds(ids)) {
            users.put(user.getId(), user);
        }
        return users;
    }

    private GroupTaskVOs.TaskVO toTaskVO(GroupTask task, int groupCount,
                                         List<GroupTaskSubmission> submissions) {
        GroupTaskVOs.TaskVO vo = new GroupTaskVOs.TaskVO();
        vo.setId(task.getId());
        vo.setCourseId(task.getCourseId());
        vo.setTitle(task.getTitle());
        vo.setDescription(task.getDescription());
        vo.setDueAt(task.getDueAt());
        vo.setMaxScore(task.getMaxScore());
        vo.setStatus(task.getStatus());
        vo.setGroupCount(groupCount);
        int submitted = 0;
        int graded = 0;
        for (GroupTaskSubmission submission : submissions) {
            if (SUB_SUBMITTED.equals(submission.getStatus()) || SUB_GRADED.equals(submission.getStatus())) {
                submitted++;
            }
            if (SUB_GRADED.equals(submission.getStatus())) {
                graded++;
            }
        }
        vo.setSubmittedCount(submitted);
        vo.setGradedCount(graded);
        vo.setCreatedAt(task.getCreatedAt());
        return vo;
    }

    private GroupTaskVOs.GroupSubmissionVO toGroupRow(CourseGroup group, int memberCount,
                                                      GroupTaskSubmission submission,
                                                      Map<Long, User> users) {
        GroupTaskVOs.GroupSubmissionVO vo = new GroupTaskVOs.GroupSubmissionVO();
        if (group != null) {
            vo.setGroupId(group.getId());
            vo.setGroupName(group.getName());
        }
        vo.setMemberCount(memberCount);
        if (submission != null) {
            vo.setSubmissionId(submission.getId());
            vo.setStatus(submission.getStatus());
            vo.setContent(submission.getContent());
            vo.setSubmittedBy(submission.getSubmittedBy());
            vo.setSubmittedAt(submission.getSubmittedAt());
            vo.setScore(submission.getScore());
            vo.setFeedback(submission.getFeedback());
            vo.setGradedAt(submission.getGradedAt());
            User user = submission.getSubmittedBy() == null ? null : users.get(submission.getSubmittedBy());
            vo.setSubmittedByName(displayName(user, submission.getSubmittedBy()));
        }
        return vo;
    }

    private GroupTaskVOs.StudentTaskVO toStudentVO(GroupTask task, CourseGroup group, int memberCount,
                                                   GroupTaskSubmission submission) {
        GroupTaskVOs.StudentTaskVO vo = new GroupTaskVOs.StudentTaskVO();
        vo.setId(task.getId());
        vo.setCourseId(task.getCourseId());
        vo.setTitle(task.getTitle());
        vo.setDescription(task.getDescription());
        vo.setDueAt(task.getDueAt());
        vo.setMaxScore(task.getMaxScore());
        vo.setStatus(task.getStatus());
        if (group != null) {
            vo.setGroupId(group.getId());
            vo.setGroupName(group.getName());
        }
        vo.setMemberCount(memberCount);
        if (submission != null) {
            vo.setSubmissionId(submission.getId());
            vo.setSubmissionStatus(submission.getStatus());
            vo.setContent(submission.getContent());
            vo.setSubmittedAt(submission.getSubmittedAt());
            vo.setScore(submission.getScore());
            vo.setFeedback(submission.getFeedback());
            vo.setGradedAt(submission.getGradedAt());
        }
        boolean editable = group != null
                && TASK_PUBLISHED.equals(task.getStatus())
                && (task.getDueAt() == null || !LocalDateTime.now().isAfter(task.getDueAt()))
                && (submission == null || !SUB_GRADED.equals(submission.getStatus()));
        vo.setCanEdit(editable);
        vo.setCanSubmit(editable);
        return vo;
    }

    private String displayName(User user, Long id) {
        if (user == null) {
            return id == null ? null : "学生 #" + id;
        }
        return user.getFullName() == null || user.getFullName().isBlank()
                ? user.getUsername() : user.getFullName();
    }

    private void requireStudent(Long studentId) {
        if (studentId == null) {
            throw new BusinessException(ApiCode.UNAUTHORIZED, "未登录");
        }
    }

    private Long currentUserId(Authentication auth) {
        return auth != null && auth.getPrincipal() instanceof Long id ? id : null;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
