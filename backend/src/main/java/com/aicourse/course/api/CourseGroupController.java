package com.aicourse.course.api;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.course.api.dto.CourseGroupAutoDTO;
import com.aicourse.course.api.dto.CourseGroupMembersDTO;
import com.aicourse.course.api.dto.CourseGroupSaveDTO;
import com.aicourse.course.domain.CourseGroupService;
import com.aicourse.course.model.CourseGroupVOs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 课程固定分组（V60）：PBL 基础能力。 */
@Tag(name = "课程分组")
@RestController
@RequestMapping("/courses/{courseId}/groups")
public class CourseGroupController {

    private final CourseGroupService courseGroupService;

    public CourseGroupController(CourseGroupService courseGroupService) {
        this.courseGroupService = courseGroupService;
    }

    @GetMapping("/board")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "教师分组看板", description = "返回分组、成员与未分组学生；教师仅限本人课程，管理员按学院作用域只读")
    public ApiResponse<CourseGroupVOs.BoardVO> board(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(courseGroupService.board(courseId, auth));
    }

    @GetMapping("/mine")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "我的分组", description = "学生查看自己在当前课程的分组；未分组返回 null")
    public ApiResponse<CourseGroupVOs.GroupVO> mine(@PathVariable Long courseId, Authentication auth) {
        Long studentId = auth != null && auth.getPrincipal() instanceof Long id ? id : null;
        return ApiResponse.success(courseGroupService.mine(courseId, studentId, auth));
    }

    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "新建分组")
    public ApiResponse<CourseGroupVOs.GroupVO> create(@PathVariable Long courseId,
                                                      @Valid @RequestBody CourseGroupSaveDTO body,
                                                      Authentication auth) {
        return ApiResponse.success("分组已创建", courseGroupService.create(courseId, body.getName(), auth));
    }

    @PutMapping("/{groupId}")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "重命名分组")
    public ApiResponse<CourseGroupVOs.GroupVO> rename(@PathVariable Long courseId,
                                                      @PathVariable Long groupId,
                                                      @Valid @RequestBody CourseGroupSaveDTO body,
                                                      Authentication auth) {
        return ApiResponse.success("分组已更新", courseGroupService.rename(courseId, groupId, body.getName(), auth));
    }

    @DeleteMapping("/{groupId}")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "删除分组", description = "同时移除该组成员关系，不影响学生选课")
    public ApiResponse<Void> delete(@PathVariable Long courseId, @PathVariable Long groupId,
                                    Authentication auth) {
        courseGroupService.delete(courseId, groupId, auth);
        return ApiResponse.success("分组已删除", null);
    }

    @PutMapping("/{groupId}/members")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "设置分组成员", description = "全量替换；学生从同课程其他组移入本组")
    public ApiResponse<CourseGroupVOs.GroupVO> setMembers(@PathVariable Long courseId,
                                                          @PathVariable Long groupId,
                                                          @Valid @RequestBody CourseGroupMembersDTO body,
                                                          Authentication auth) {
        return ApiResponse.success("成员已更新",
                courseGroupService.setMembers(courseId, groupId, body.getStudentIds(), auth));
    }

    @PostMapping("/auto")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "一键随机分组", description = "只分配未分组学生；已有分组保留，不足时补建")
    public ApiResponse<CourseGroupVOs.BoardVO> auto(@PathVariable Long courseId,
                                                    @Valid @RequestBody CourseGroupAutoDTO body,
                                                    Authentication auth) {
        return ApiResponse.success("分组完成",
                courseGroupService.autoAssign(courseId, body.getGroupCount(), auth));
    }
}
