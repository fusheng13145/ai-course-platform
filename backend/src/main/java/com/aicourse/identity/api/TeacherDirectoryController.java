package com.aicourse.identity.api;

import com.aicourse.identity.domain.UserService;
import com.aicourse.identity.model.User;
import com.aicourse.shared.security.RoleConstants;
import com.aicourse.shared.web.ApiResponse;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 教师目录端点（开课任务指派主讲、教学班指定主讲时使用）。 */
@RestController
@RequestMapping("/common")
@Tag(name = "教师目录")
public class TeacherDirectoryController {

    private final UserService userService;

    public TeacherDirectoryController(UserService userService) {
        this.userService = userService;
    }

    /** 教师目录，可按学院筛选；只返回在职教师。 */
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @GetMapping("/teachers")
    @Operation(summary = "教师目录", description = "可按学院筛选；只返回在职教师")
    public ApiResponse<List<Map<String, Object>>> teachers(
            @RequestParam(required = false) Long collegeId) {
        List<User> teachers = userService.list(new LambdaQueryWrapper<User>()
                .eq(User::getRole, RoleConstants.TEACHER)
                .eq(User::getIsActive, true)
                .eq(collegeId != null, User::getCollegeId, collegeId)
                .orderByAsc(User::getFullName));
        return ApiResponse.success(teachers.stream().map(user -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", user.getId());
            row.put("name", user.getFullName() == null ? user.getUsername() : user.getFullName());
            row.put("department", user.getDepartment());
            row.put("collegeId", user.getCollegeId());
            return row;
        }).toList());
    }
}
