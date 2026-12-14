package com.aicourse.identity.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.web.PagedResponse;
import com.aicourse.shared.security.RoleConstants;
import com.aicourse.identity.api.dto.AdminCreateUserDTO;
import com.aicourse.identity.api.dto.AdminUpdateUserDTO;
import com.aicourse.identity.api.dto.UserUpdateDTO;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.AdminScopeGuard;
import com.aicourse.identity.domain.UserService;
import com.aicourse.identity.model.UserStatsVO;
import com.aicourse.identity.model.UserSummaryVO;
import com.aicourse.identity.model.UserVO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 用户管理接口控制器
 * 提供用户CRUD、资料管理、班级同学、统计、搜索等RESTful API
 */
@RestController
@RequestMapping("/users")
@Tag(name = "用户管理")
public class UserController {

    private static final Logger log = LoggerFactory.getLogger(UserController.class);

    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final AdminScopeGuard adminScopeGuard;

    public UserController(UserService userService, PasswordEncoder passwordEncoder,
                          AdminScopeGuard adminScopeGuard) {
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
        this.adminScopeGuard = adminScopeGuard;
    }

    /**
     * 分页查询用户列表（支持角色、关键词筛选）
     * @param page 当前页码
     * @param size 每页条数
     * @param role 用户角色（可选）
     * @param keyword 关键词（用户名/姓名/邮箱）
     * @return 分页用户数据（密码已脱敏）
     */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "分页查询用户列表")
    public ApiResponse<PagedResponse<UserVO>> list(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String keyword) {
        Page<User> userPage = searchScoped(keyword, role, (int) page, (int) size);
        // 出参走 UserVO，不再直返实体（阶段 3 · Q-05）
        return ApiResponse.success(PagedResponse.of(
                userPage.getRecords().stream().map(UserVO::from).toList(),
                userPage.getTotal(), userPage.getCurrent(), userPage.getSize()));
    }

    /**
     * 根据ID查询用户详情（密码不出参；非本人访问时邮箱/手机号脱敏）
     * <p>
     * 【B-06 脱敏核查，2026-11-07】原实现只置空密码，注释声明的「非本人时脱敏邮箱和手机号」
     * 并未执行，与 {@link #getProfile} 的同语义脱敏不一致（管理员经 /users/{id} 看原文、
     * 经 /users/{id}/profile 却是掩码）。本修复对齐两者：非本人路径先过作用域门禁，
     * 再套用同一 {@link #maskSensitive}。管理员在用户列表（GET /users）仍取原文——
     * 管理台运营需要完整联系方式，该取舍记录于 docs/脱敏核查-2026-11-07.md。
     *
     * @param id 用户ID
     * @return 用户信息（敏感字段脱敏）
     */
    @GetMapping("/{id}")
    @PreAuthorize("#id == authentication.principal or hasRole('ADMIN')")
    @Operation(summary = "根据ID查询用户详情")
    public ApiResponse<UserVO> getById(@PathVariable Long id, Authentication auth) {
        User user = userService.getById(id);
        if (user != null) {
            if (!id.equals((Long) auth.getPrincipal())) {
                adminScopeGuard.assertUserAccess(user);
                maskSensitive(user);
            }
        }
        return ApiResponse.success(UserVO.from(user));
    }

    /**
     * 获取用户详细资料（含关联查询）
     * 仅允许本人或管理员访问；管理员查看他人资料时邮箱/手机号脱敏
     * @param id 用户ID
     * @param auth 认证信息
     * @return 用户完整信息
     */
    @GetMapping("/{id}/profile")
    @PreAuthorize("#id == authentication.principal or hasRole('ADMIN')")
    @Operation(summary = "获取用户详细资料")
    public ApiResponse<UserVO> getProfile(@PathVariable Long id, Authentication auth) {
        User user = userService.getUserProfile(id);
        if (!id.equals((Long) auth.getPrincipal())) {
            adminScopeGuard.assertUserAccess(user);
            maskSensitive(user);
        }
        return ApiResponse.success(UserVO.from(user));
    }

    /**
     * 获取同班同学列表
     * 仅允许本人或管理员访问
     *
     * <p>出参为脱敏模型 {@link UserSummaryVO}：同学列表不携带 email/phone/studentId。
     * 原实现直接返回 {@code List<User>}，等于把全班联系方式与学号一次性下发给任意同学。
     *
     * @param id 用户ID
     * @return 同班同学列表（脱敏）
     */
    @GetMapping("/{id}/classmates")
    @PreAuthorize("#id == authentication.principal or hasRole('ADMIN')")
    @Operation(summary = "获取同班同学列表")
    public ApiResponse<List<UserSummaryVO>> getClassmates(@PathVariable Long id, Authentication auth) {
        if (!id.equals((Long) auth.getPrincipal())) {
            adminScopeGuard.assertUserAccess(userService.getById(id));
        }
        List<User> classmates = userService.getClassmates(id);
        return ApiResponse.success(classmates.stream().map(UserSummaryVO::from).toList());
    }

    /**
     * 获取教师的学生列表
     * 仅允许教师或管理员访问
     *
     * <p>出参为脱敏模型 {@link UserSummaryVO}，理由同 {@code /{id}/classmates}。
     *
     * @param auth 认证信息
     * @return 学生列表（脱敏）
     */
    @GetMapping("/teacher/students")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "获取教师的学生列表")
    public ApiResponse<List<UserSummaryVO>> getTeacherStudents(Authentication auth) {
        Long teacherId = (Long) auth.getPrincipal();
        List<User> students = userService.getTeacherStudents(teacherId);
        return ApiResponse.success(students.stream().map(UserSummaryVO::from).toList());
    }

    /**
     * 获取用户统计数据
     * 仅允许本人或管理员访问；管理员查看他人数据时邮箱脱敏
     * @param id 用户ID
     * @param auth 认证信息
     * @return 统计信息
     */
    @GetMapping("/{id}/stats")
    @PreAuthorize("#id == authentication.principal or hasRole('ADMIN')")
    @Operation(summary = "获取用户统计数据")
    public ApiResponse<UserStatsVO> getUserStats(@PathVariable Long id, Authentication auth) {
        if (!id.equals((Long) auth.getPrincipal())) {
            adminScopeGuard.assertUserAccess(userService.getById(id));
        }
        UserStatsVO stats = userService.getUserStats(id);
        if (!id.equals((Long) auth.getPrincipal()) && stats.getEmail() != null) {
            stats.setEmail(maskEmail(stats.getEmail()));
        }
        return ApiResponse.success(stats);
    }

    /**
     * 敏感字段脱敏：邮箱打码（保留首字符与域名）、手机号中间四位打码
     */
    private void maskSensitive(User user) {
        if (user == null) {
            return;
        }
        user.setEmail(maskEmail(user.getEmail()));
        if (user.getPhone() != null && user.getPhone().length() == 11) {
            user.setPhone(user.getPhone().substring(0, 3) + "****" + user.getPhone().substring(7));
        }
    }

    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return email;
        }
        String[] parts = email.split("@", 2);
        String name = parts[0];
        if (name.length() <= 1) {
            return "*@" + parts[1];
        }
        return name.charAt(0) + "***@" + parts[1];
    }

    /**
     * 搜索用户
     * @param keyword 关键词
     * @param role 角色筛选（可选）
     * @param page 页码
     * @param size 每页大小
     * @return 分页搜索结果
     */
    @GetMapping("/search")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "搜索用户")
    public ApiResponse<PagedResponse<UserVO>> search(
            @RequestParam String keyword,
            @RequestParam(required = false) String role,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        Page<User> result = searchScoped(keyword, role, page, size);
        return ApiResponse.success(PagedResponse.of(
                result.getRecords().stream().map(UserVO::from).toList(),
                result.getTotal(), result.getCurrent(), result.getSize()));
    }

    /** 校级走原查询；院系管理员强制追加本学院过滤。 */
    private Page<User> searchScoped(String keyword, String role, int page, int size) {
        Long collegeFilter = adminScopeGuard.currentCollegeFilter();
        return collegeFilter == null
                ? userService.searchUsers(keyword, role, page, size)
                : userService.searchUsersInCollege(keyword, role, page, size, collegeFilter);
    }

    /**
     * 新增用户（仅管理员）
     * <p>安全：使用白名单 {@link AdminCreateUserDTO} 接收参数，绝不直接绑定整个 User 实体，
     * 防止通过 JSON 注入 id / is_deleted / created_by 等任意列，或写入明文密码。</p>
     * @param dto 用户信息（强类型校验）
     * @return 新增用户（密码已脱敏）
     */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "新增用户")
    public ApiResponse<UserVO> create(@Valid @RequestBody AdminCreateUserDTO dto) {
        User user = new User();
        user.setUsername(dto.getUsername());
        user.setFullName(dto.getFullName());
        user.setPhone(dto.getPhone());
        user.setEmail(dto.getEmail());
        user.setRole(dto.getRole());
        user.setPassword(passwordEncoder.encode(dto.getPassword()));
        user.setIsActive(dto.getIsActive() != null ? dto.getIsActive() : Boolean.TRUE);
        if (adminScopeGuard.isCollegeAdmin()) {
            if (RoleConstants.ADMIN.equals(dto.getRole())) {
                throw new BusinessException(ApiCode.FORBIDDEN, "院系管理员不能创建管理员账号");
            }
            Long ownCollegeId = adminScopeGuard.currentCollegeId();
            if (dto.getCollegeId() != null && !ownCollegeId.equals(dto.getCollegeId())) {
                throw new BusinessException(ApiCode.FORBIDDEN, "只能创建本学院用户");
            }
            user.setCollegeId(ownCollegeId);
        } else if (dto.getCollegeId() != null) {
            user.setCollegeId(dto.getCollegeId());
        }
        if (dto.getAdminClassId() != null) {
            user.setAdminClassId(dto.getAdminClassId() == 0L ? null : dto.getAdminClassId());
        }
        userService.save(user);
        return ApiResponse.success("创建成功", UserVO.from(user));
    }

    /**
     * 修改用户信息（仅管理员）
     * <p>安全：使用白名单 {@link AdminUpdateUserDTO}（不含 password / id），
     * 仅将允许变更的字段从 DTO 拷贝到已存在的实体后更新，杜绝越权赋值与明文改密。</p>
     * @param id 用户ID（主键以 URL 路径为准）
     * @param dto 待更新数据
     * @return 更新后用户（密码已脱敏）
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "修改用户信息")
    public ApiResponse<UserVO> update(@PathVariable Long id, @Valid @RequestBody AdminUpdateUserDTO dto) {
        User existing = userService.getById(id);
        if (existing == null) {
            throw new BusinessException("用户不存在");
        }
        adminScopeGuard.assertUserManageable(existing);
        if (adminScopeGuard.isCollegeAdmin()) {
            if (RoleConstants.ADMIN.equals(dto.getRole())) {
                throw new BusinessException(ApiCode.FORBIDDEN, "院系管理员不能把用户改为管理员");
            }
            if (dto.getCollegeId() != null
                    && !adminScopeGuard.currentCollegeId().equals(dto.getCollegeId())) {
                throw new BusinessException(ApiCode.FORBIDDEN, "不能把用户移出本学院");
            }
        }
        if (dto.getUsername() != null) {
            existing.setUsername(dto.getUsername());
        }
        if (dto.getFullName() != null) {
            existing.setFullName(dto.getFullName());
        }
        if (dto.getPhone() != null) {
            existing.setPhone(dto.getPhone());
        }
        if (dto.getEmail() != null) {
            existing.setEmail(dto.getEmail());
        }
        if (dto.getRole() != null) {
            existing.setRole(dto.getRole());
        }
        if (dto.getIsActive() != null) {
            existing.setIsActive(dto.getIsActive());
        }
        if (dto.getAvatarUrl() != null) {
            existing.setAvatarUrl(dto.getAvatarUrl());
        }
        if (dto.getBio() != null) {
            existing.setBio(dto.getBio());
        }
        if (dto.getCollegeId() != null) {
            existing.setCollegeId(dto.getCollegeId());
        }
        if (dto.getAdminClassId() != null) {
            existing.setAdminClassId(dto.getAdminClassId() == 0L ? null : dto.getAdminClassId());
        }
        // 注意：始终以 URL 路径 id 为准，且绝不从此处写入 password 字段
        existing.setId(id);
        userService.updateById(existing);
        if (dto.getAdminClassId() != null && dto.getAdminClassId() == 0L) {
            // 默认更新策略忽略 null，移出行政班需显式写 null。
            userService.update(new LambdaUpdateWrapper<User>()
                    .eq(User::getId, id)
                    .set(User::getAdminClassId, null));
        }
        User updatedUser = userService.getById(id);
        return ApiResponse.success("更新成功", UserVO.from(updatedUser));
    }

    /**
     * 删除用户（仅管理员）
     * @param id 用户ID
     * @return 操作结果
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "删除用户")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        User existing = userService.getById(id);
        if (existing != null) {
            adminScopeGuard.assertUserManageable(existing);
        }
        userService.removeById(id);
        return ApiResponse.success("删除成功", null);
    }

    /**
     * 切换用户启用/禁用状态（仅管理员）
     * @param id 用户ID
     * @param body 状态参数
     * @return 操作结果
     */
    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "切换用户启用/禁用状态")
    public ApiResponse<Void> toggleStatus(@PathVariable Long id, @Valid @RequestBody Map<String, Boolean> body) {
        User user = userService.getById(id);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        adminScopeGuard.assertUserManageable(user);
        // 注意：不能用 getOrDefault(key, !user.getIsActive())——默认值参数会被急切求值，
        // 当 isActive 为 null 时即使客户端显式传了 status 也会 NPE。此处惰性求值并对 null 安全取反。
        Boolean requested = body.get("status");
        boolean newStatus = (requested != null) ? requested : !Boolean.TRUE.equals(user.getIsActive());
        user.setIsActive(newStatus);
        userService.updateById(user);
        return ApiResponse.success("状态已更新", null);
    }

    /**
     * 查询当前登录用户个人信息
     * @param auth 认证信息
     * @return 用户信息（密码已脱敏）
     */
    @GetMapping("/profile")
    @Operation(summary = "查询当前登录用户个人信息")
    public ApiResponse<UserVO> profile(Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        User user = userService.getUserProfile(userId);
        return ApiResponse.success(UserVO.from(user));
    }

    /**
     * 修改当前登录用户个人信息
     * <p>安全：使用白名单 {@link UserUpdateDTO}（不含 role/password/id 等敏感字段），
     * 仅将允许的字段拷贝到实体后更新，杜绝越权赋值。</p>
     * @param auth 认证信息
     * @param updates 更新字段（强类型校验）
     * @return 更新后用户信息（密码已脱敏）
     */
    @PutMapping("/profile")
    @Operation(summary = "修改当前登录用户个人信息")
    public ApiResponse<UserVO> updateProfile(Authentication auth, @Valid @RequestBody UserUpdateDTO updates) {
        Long userId = (Long) auth.getPrincipal();
        User user = new User();
        if (updates.getFullName() != null) {
            user.setFullName(updates.getFullName());
        }
        if (updates.getPhone() != null) {
            user.setPhone(updates.getPhone());
        }
        if (updates.getEmail() != null) {
            user.setEmail(updates.getEmail());
        }
        if (updates.getGender() != null) {
            user.setGender(updates.getGender());
        }
        if (updates.getAvatarUrl() != null) {
            user.setAvatarUrl(updates.getAvatarUrl());
        }
        if (updates.getBio() != null) {
            user.setBio(updates.getBio());
        }
        userService.updateProfile(userId, user);
        User updatedUser = userService.getUserProfile(userId);
        return ApiResponse.success("更新成功", UserVO.from(updatedUser));
    }
}
