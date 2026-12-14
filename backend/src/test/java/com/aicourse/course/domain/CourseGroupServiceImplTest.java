package com.aicourse.course.domain;

import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.course.model.CourseGroup;
import com.aicourse.course.model.CourseGroupMember;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.course.infrastructure.CourseGroupMemberMapper;
import com.aicourse.course.infrastructure.CourseGroupMapper;
import com.aicourse.identity.infrastructure.UserMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.model.CourseGroupVOs;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CourseGroupServiceImplTest {

    @Mock private CourseGroupMapper groupMapper;
    @Mock private CourseGroupMemberMapper memberMapper;
    @Mock private CourseEnrollmentMapper enrollmentMapper;
    @Mock private UserMapper userMapper;
    @Mock private CourseAccessControl courseAccessControl;

    private CourseGroupServiceImpl service;
    private final List<CourseGroup> groups = new ArrayList<>();
    private final List<CourseGroupMember> members = new ArrayList<>();
    private final AtomicLong groupId = new AtomicLong(0);

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), CourseGroup.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), CourseGroupMember.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), CourseEnrollment.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);
        service = new CourseGroupServiceImpl(groupMapper, memberMapper, enrollmentMapper, userMapper,
                courseAccessControl);
        groups.clear();
        members.clear();
        when(groupMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(groups));
        when(groupMapper.insert(any(CourseGroup.class))).thenAnswer(inv -> {
            CourseGroup group = inv.getArgument(0);
            group.setId(groupId.incrementAndGet());
            groups.add(group);
            return 1;
        });
        when(groupMapper.selectById(any())).thenAnswer(inv -> groups.stream()
                .filter(g -> g.getId().equals(inv.getArgument(0))).findFirst().orElse(null));
        when(memberMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(members));
        when(memberMapper.insert(any(CourseGroupMember.class))).thenAnswer(inv -> {
            members.add(inv.getArgument(0));
            return 1;
        });
        when(memberMapper.selectCount(any())).thenReturn(0L);
        when(memberMapper.selectOne(any())).thenAnswer(inv -> members.stream().findFirst().orElse(null));
        when(groupMapper.selectCount(any())).thenReturn(0L);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(2L, "张三", "2024001"),
                user(3L, "李四", "2024002"), user(4L, "王五", "2024003")));
        when(enrollmentMapper.selectList(any())).thenReturn(List.of(enroll(2L), enroll(3L), enroll(4L)));
    }

    @Test
    @DisplayName("新建分组：同课程重名拒绝")
    void create_duplicateRejected() {
        when(groupMapper.selectCount(any())).thenReturn(1L);
        assertThrows(BusinessException.class, () -> service.create(10L, "第1组", null));
    }

    @Test
    @DisplayName("新建分组：排序取当前最大值 + 1，删组后不撞号")
    void create_usesNextSortOrder() {
        groups.add(group(1L, 10L, "第1组", 5));
        CourseGroupVOs.GroupVO created = service.create(10L, "第2组", null);
        assertEquals(6, created.getSortOrder());
    }

    @Test
    @DisplayName("设置成员：非本课程已审批学生拒绝")
    void setMembers_rejectsUnapproved() {
        groups.add(group(1L, 10L, "第1组"));
        when(enrollmentMapper.selectList(any())).thenReturn(List.of(enroll(2L)));
        assertThrows(BusinessException.class, () -> service.setMembers(10L, 1L, List.of(2L, 99L), null));
    }

    @Test
    @DisplayName("一键分组：按组数建组，未分组学生全部落组")
    void autoAssign_createsGroupsAndAssigns() {
        CourseGroupVOs.BoardVO board = service.autoAssign(10L, 2, null);
        assertEquals(2, board.getGroups().size());
        assertEquals(3, board.getCandidates().size());
        assertEquals(3, members.size());
        assertTrue(board.getCandidates().stream().allMatch(c -> c.getGroupId() != null));
    }

    @Test
    @DisplayName("我的分组：学生只看到自己所在组")
    void mine_returnsOwnGroup() {
        groups.add(group(1L, 10L, "第1组"));
        CourseGroupMember member = new CourseGroupMember();
        member.setGroupId(1L);
        member.setCourseId(10L);
        member.setStudentId(2L);
        members.add(member);
        when(memberMapper.selectOne(any())).thenReturn(member);

        CourseGroupVOs.GroupVO vo = service.mine(10L, 2L, null);
        assertNotNull(vo);
        assertEquals("第1组", vo.getName());
        assertEquals(1, vo.getMemberCount());
    }

    @Test
    @DisplayName("一键分组：已有组名占位时补建不撞名")
    void autoAssign_createsUniqueNameWhenBaseNameTaken() {
        groups.add(group(1L, 10L, "第1组"));
        groups.add(group(2L, 10L, "第3组"));
        CourseGroupVOs.BoardVO board = service.autoAssign(10L, 3, null);
        assertEquals(3, board.getGroups().size());
        assertTrue(board.getGroups().stream().anyMatch(g -> "第3组(2)".equals(g.getName())));
    }

    private CourseGroup group(Long id, Long courseId, String name) {
        return group(id, courseId, name, 1);
    }

    private CourseGroup group(Long id, Long courseId, String name, int sortOrder) {
        CourseGroup group = new CourseGroup();
        group.setId(id);
        group.setCourseId(courseId);
        group.setName(name);
        group.setSortOrder(sortOrder);
        return group;
    }

    private CourseEnrollment enroll(Long studentId) {
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setCourseId(10L);
        enrollment.setStudentId(studentId);
        enrollment.setApprovalStatus("APPROVED");
        enrollment.setIsActive(true);
        return enrollment;
    }

    private User user(Long id, String name, String studentNo) {
        User user = new User();
        user.setId(id);
        user.setFullName(name);
        user.setStudentId(studentNo);
        user.setUsername("u" + id);
        return user;
    }
}
