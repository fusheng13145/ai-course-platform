package com.aicourse.course.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.course.model.CourseGroup;
import com.aicourse.course.model.CourseGroupMember;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.course.infrastructure.CourseGroupMapper;
import com.aicourse.course.infrastructure.CourseGroupMemberMapper;
import com.aicourse.identity.infrastructure.UserMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.CourseGroupService;
import com.aicourse.course.model.CourseGroupVOs;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 课程固定分组实现（V60）。 */
@Service
public class CourseGroupServiceImpl implements CourseGroupService {

    private static final String APPROVED = "APPROVED";
    private static final int MAX_GROUPS = 50;
    private static final int MAX_GROUP_MEMBERS = 500;

    private final CourseGroupMapper groupMapper;
    private final CourseGroupMemberMapper memberMapper;
    private final CourseEnrollmentMapper enrollmentMapper;
    private final UserMapper userMapper;
    private final CourseAccessControl courseAccessControl;

    public CourseGroupServiceImpl(CourseGroupMapper groupMapper,
                                  CourseGroupMemberMapper memberMapper,
                                  CourseEnrollmentMapper enrollmentMapper,
                                  UserMapper userMapper,
                                  CourseAccessControl courseAccessControl) {
        this.groupMapper = groupMapper;
        this.memberMapper = memberMapper;
        this.enrollmentMapper = enrollmentMapper;
        this.userMapper = userMapper;
        this.courseAccessControl = courseAccessControl;
    }

    @Override
    public CourseGroupVOs.BoardVO board(Long courseId, Authentication auth) {
        courseAccessControl.assertCanManageCourse(courseId, auth);
        return buildBoard(courseId);
    }

    @Override
    public CourseGroupVOs.GroupVO mine(Long courseId, Long studentId, Authentication auth) {
        if (studentId == null) {
            throw new BusinessException(ApiCode.UNAUTHORIZED, "未登录");
        }
        courseAccessControl.assertCanReadCourse(courseId, auth);
        CourseGroupMember membership = memberMapper.selectOne(new LambdaQueryWrapper<CourseGroupMember>()
                .eq(CourseGroupMember::getCourseId, courseId)
                .eq(CourseGroupMember::getStudentId, studentId)
                .last("LIMIT 1"));
        if (membership == null) {
            return null;
        }
        CourseGroup group = groupMapper.selectById(membership.getGroupId());
        if (group == null || !Objects.equals(group.getCourseId(), courseId)) {
            return null;
        }
        return buildGroups(List.of(group)).get(0);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CourseGroupVOs.GroupVO create(Long courseId, String name, Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        String normalized = normalizeName(name);
        long count = groupMapper.selectCount(new LambdaQueryWrapper<CourseGroup>()
                .eq(CourseGroup::getCourseId, courseId));
        if (count >= MAX_GROUPS) {
            throw new BusinessException("单课程最多 " + MAX_GROUPS + " 个分组");
        }
        ensureNameFree(courseId, normalized, null);
        CourseGroup group = new CourseGroup();
        group.setCourseId(courseId);
        group.setName(normalized);
        group.setSortOrder(nextSortOrder(courseId));
        group.setCreatedBy(currentUserId(auth));
        groupMapper.insert(group);
        return buildGroups(List.of(group)).get(0);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CourseGroupVOs.GroupVO rename(Long courseId, Long groupId, String name, Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        CourseGroup group = requireGroup(courseId, groupId);
        String normalized = normalizeName(name);
        ensureNameFree(courseId, normalized, groupId);
        group.setName(normalized);
        groupMapper.updateById(group);
        return buildGroups(List.of(group)).get(0);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long courseId, Long groupId, Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        requireGroup(courseId, groupId);
        memberMapper.delete(new LambdaQueryWrapper<CourseGroupMember>()
                .eq(CourseGroupMember::getGroupId, groupId));
        groupMapper.deleteById(groupId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CourseGroupVOs.GroupVO setMembers(Long courseId, Long groupId, List<Long> studentIds,
                                             Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        requireGroup(courseId, groupId);
        List<Long> ids = distinctIds(studentIds);
        if (ids.size() > MAX_GROUP_MEMBERS) {
            throw new BusinessException("单组学生不能超过 " + MAX_GROUP_MEMBERS + " 人");
        }
        Set<Long> approved = approvedStudentIds(courseId);
        if (!approved.containsAll(ids)) {
            throw new BusinessException("只能选择本课程已通过选课的学生");
        }
        // 全量替换：先清空本组，再把这些人从同课程其他组移出
        memberMapper.delete(new LambdaQueryWrapper<CourseGroupMember>()
                .eq(CourseGroupMember::getGroupId, groupId));
        if (!ids.isEmpty()) {
            memberMapper.delete(new LambdaQueryWrapper<CourseGroupMember>()
                    .eq(CourseGroupMember::getCourseId, courseId)
                    .in(CourseGroupMember::getStudentId, ids));
            for (Long studentId : ids) {
                insertMember(courseId, groupId, studentId);
            }
        }
        CourseGroup group = requireGroup(courseId, groupId);
        return buildGroups(List.of(group)).get(0);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CourseGroupVOs.BoardVO autoAssign(Long courseId, int groupCount, Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        if (groupCount < 1 || groupCount > MAX_GROUPS) {
            throw new BusinessException("分组数量需在 1 到 " + MAX_GROUPS + " 之间");
        }
        Set<Long> approved = approvedStudentIds(courseId);
        if (approved.isEmpty()) {
            throw new BusinessException("课程暂无在读学生，无法分组");
        }
        List<CourseGroup> groups = listGroups(courseId);
        int target = Math.min(groupCount, approved.size());
        Set<String> usedNames = new HashSet<>();
        for (CourseGroup group : groups) {
            usedNames.add(group.getName());
        }
        int nextSort = groups.stream()
                .map(CourseGroup::getSortOrder)
                .filter(Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0);
        for (int i = groups.size(); i < target; i++) {
            CourseGroup group = new CourseGroup();
            group.setCourseId(courseId);
            group.setName(uniqueGroupName(i + 1, usedNames));
            group.setSortOrder(++nextSort);
            group.setCreatedBy(currentUserId(auth));
            groupMapper.insert(group);
            groups.add(group);
        }
        if ((long) groups.size() * MAX_GROUP_MEMBERS < approved.size()) {
            throw new BusinessException("分组数量不足，单组最多 " + MAX_GROUP_MEMBERS + " 人");
        }
        Set<Long> alreadyGrouped = memberMapper.selectList(new LambdaQueryWrapper<CourseGroupMember>()
                        .eq(CourseGroupMember::getCourseId, courseId))
                .stream()
                .map(CourseGroupMember::getStudentId)
                .filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        List<Long> ungrouped = new ArrayList<>(approved);
        ungrouped.removeAll(alreadyGrouped);
        Collections.shuffle(ungrouped);
        for (Long studentId : ungrouped) {
            CourseGroup smallest = groups.stream()
                    .filter(group -> memberCountOf(group) < MAX_GROUP_MEMBERS)
                    .min(Comparator.comparingInt(this::memberCountOf))
                    .orElseThrow(() -> new BusinessException(
                            "分组容量不足，单组最多 " + MAX_GROUP_MEMBERS + " 人"));
            insertMember(courseId, smallest.getId(), studentId);
        }
        return buildBoard(courseId);
    }

    private CourseGroupVOs.BoardVO buildBoard(Long courseId) {
        List<CourseGroup> groups = listGroups(courseId);
        List<CourseGroupVOs.GroupVO> groupVOs = buildGroups(groups);
        Map<Long, Long> groupOfStudent = new HashMap<>();
        for (CourseGroupVOs.GroupVO group : groupVOs) {
            for (CourseGroupVOs.MemberVO member : group.getMembers()) {
                groupOfStudent.put(member.getStudentId(), group.getId());
            }
        }
        List<CourseGroupVOs.CandidateVO> candidates = new ArrayList<>();
        for (Map.Entry<Long, User> entry : approvedUsers(courseId).entrySet()) {
            CourseGroupVOs.CandidateVO candidate = new CourseGroupVOs.CandidateVO();
            candidate.setStudentId(entry.getKey());
            fillMember(candidate, entry.getValue());
            candidate.setGroupId(groupOfStudent.get(entry.getKey()));
            candidates.add(candidate);
        }
        candidates.sort(Comparator.comparing(CourseGroupVOs.CandidateVO::getStudentNo,
                Comparator.nullsLast(String::compareTo)));
        CourseGroupVOs.BoardVO board = new CourseGroupVOs.BoardVO();
        board.setGroups(groupVOs);
        board.setCandidates(candidates);
        board.setUngroupedCount((int) candidates.stream().filter(c -> c.getGroupId() == null).count());
        return board;
    }

    private List<CourseGroupVOs.GroupVO> buildGroups(List<CourseGroup> groups) {
        if (groups == null || groups.isEmpty()) {
            return List.of();
        }
        List<Long> groupIds = groups.stream().map(CourseGroup::getId).filter(Objects::nonNull).toList();
        List<CourseGroupMember> members = memberMapper.selectList(new LambdaQueryWrapper<CourseGroupMember>()
                .in(CourseGroupMember::getGroupId, groupIds));
        Set<Long> studentIds = new HashSet<>();
        for (CourseGroupMember member : members) {
            if (member.getStudentId() != null) {
                studentIds.add(member.getStudentId());
            }
        }
        Map<Long, User> users = studentIds.isEmpty() ? Map.of() : userMapper.selectBatchIds(studentIds).stream()
                .collect(java.util.stream.Collectors.toMap(User::getId, u -> u, (a, b) -> a));
        Map<Long, List<CourseGroupMember>> byGroup = new HashMap<>();
        for (CourseGroupMember member : members) {
            byGroup.computeIfAbsent(member.getGroupId(), k -> new ArrayList<>()).add(member);
        }
        List<CourseGroupVOs.GroupVO> result = new ArrayList<>();
        for (CourseGroup group : groups) {
            CourseGroupVOs.GroupVO vo = new CourseGroupVOs.GroupVO();
            vo.setId(group.getId());
            vo.setCourseId(group.getCourseId());
            vo.setName(group.getName());
            vo.setSortOrder(group.getSortOrder());
            vo.setCreatedAt(group.getCreatedAt());
            List<CourseGroupVOs.MemberVO> memberVOs = new ArrayList<>();
            for (CourseGroupMember member : byGroup.getOrDefault(group.getId(), List.of())) {
                CourseGroupVOs.MemberVO memberVO = new CourseGroupVOs.MemberVO();
                memberVO.setStudentId(member.getStudentId());
                fillMember(memberVO, users.get(member.getStudentId()));
                memberVOs.add(memberVO);
            }
            memberVOs.sort(Comparator.comparing(CourseGroupVOs.MemberVO::getStudentNo,
                    Comparator.nullsLast(String::compareTo)));
            vo.setMembers(memberVOs);
            vo.setMemberCount(memberVOs.size());
            result.add(vo);
        }
        return result;
    }

    private void fillMember(CourseGroupVOs.MemberVO target, User user) {
        if (user == null) {
            target.setName("学生 #" + target.getStudentId());
            return;
        }
        target.setName(user.getFullName() == null || user.getFullName().isBlank()
                ? user.getUsername() : user.getFullName());
        target.setStudentNo(user.getStudentId() == null || user.getStudentId().isBlank()
                ? user.getUsername() : user.getStudentId());
        target.setUsername(user.getUsername());
    }

    private void fillMember(CourseGroupVOs.CandidateVO target, User user) {
        if (user == null) {
            target.setName("学生 #" + target.getStudentId());
            return;
        }
        target.setName(user.getFullName() == null || user.getFullName().isBlank()
                ? user.getUsername() : user.getFullName());
        target.setStudentNo(user.getStudentId() == null || user.getStudentId().isBlank()
                ? user.getUsername() : user.getStudentId());
        target.setUsername(user.getUsername());
    }

    private int nextSortOrder(Long courseId) {
        return listGroups(courseId).stream()
                .map(CourseGroup::getSortOrder)
                .filter(Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0) + 1;
    }

    private String uniqueGroupName(int index, Set<String> usedNames) {
        String base = "第" + index + "组";
        String candidate = base;
        int suffix = 2;
        while (usedNames.contains(candidate)) {
            candidate = base + "(" + suffix + ")";
            suffix++;
        }
        usedNames.add(candidate);
        return candidate;
    }

    private int memberCountOf(CourseGroup group) {
        return Math.toIntExact(memberMapper.selectCount(new LambdaQueryWrapper<CourseGroupMember>()
                .eq(CourseGroupMember::getGroupId, group.getId())));
    }

    private List<CourseGroup> listGroups(Long courseId) {
        return groupMapper.selectList(new LambdaQueryWrapper<CourseGroup>()
                .eq(CourseGroup::getCourseId, courseId)
                .orderByAsc(CourseGroup::getSortOrder)
                .orderByAsc(CourseGroup::getId));
    }

    private Set<Long> approvedStudentIds(Long courseId) {
        return new LinkedHashSet<>(approvedUsers(courseId).keySet());
    }

    private Map<Long, User> approvedUsers(Long courseId) {
        List<Long> ids = enrollmentMapper.selectList(new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getCourseId, courseId)
                        .eq(CourseEnrollment::getApprovalStatus, APPROVED)
                        .eq(CourseEnrollment::getIsActive, true))
                .stream()
                .map(CourseEnrollment::getStudentId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, User> users = new HashMap<>();
        for (User user : userMapper.selectBatchIds(ids)) {
            users.put(user.getId(), user);
        }
        return users;
    }

    private void insertMember(Long courseId, Long groupId, Long studentId) {
        CourseGroupMember member = new CourseGroupMember();
        member.setGroupId(groupId);
        member.setCourseId(courseId);
        member.setStudentId(studentId);
        memberMapper.insert(member);
    }

    private CourseGroup requireGroup(Long courseId, Long groupId) {
        CourseGroup group = groupId == null ? null : groupMapper.selectById(groupId);
        if (group == null || !Objects.equals(group.getCourseId(), courseId)) {
            throw new BusinessException(ApiCode.NOT_FOUND, "分组不存在");
        }
        return group;
    }

    private void ensureNameFree(Long courseId, String name, Long excludeId) {
        long count = groupMapper.selectCount(new LambdaQueryWrapper<CourseGroup>()
                .eq(CourseGroup::getCourseId, courseId)
                .eq(CourseGroup::getName, name)
                .ne(excludeId != null, CourseGroup::getId, excludeId));
        if (count > 0) {
            throw new BusinessException("同课程内已有同名分组");
        }
    }

    private String normalizeName(String name) {
        if (name == null || name.isBlank()) {
            throw new BusinessException("分组名称不能为空");
        }
        String trimmed = name.trim();
        if (trimmed.length() > 80) {
            throw new BusinessException("分组名称不能超过 80 个字符");
        }
        return trimmed;
    }

    private List<Long> distinctIds(List<Long> studentIds) {
        if (studentIds == null) {
            return List.of();
        }
        return new ArrayList<>(new LinkedHashSet<>(studentIds.stream().filter(Objects::nonNull).toList()));
    }

    private Long currentUserId(Authentication auth) {
        return auth != null && auth.getPrincipal() instanceof Long id ? id : null;
    }
}
