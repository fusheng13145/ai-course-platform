package com.aicourse.knowledge.api;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.knowledge.domain.SearchScope;
import com.aicourse.knowledge.domain.SearchService;
import com.aicourse.shared.security.CourseAccessControl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 全站搜索接口（D6）。
 * 登录后可用：/search?keyword=xx&types=knowledge,question,course,note&limit=10
 * note 类型仅检索当前用户本人的笔记。
 */
@RestController
@RequestMapping("/search")
@Tag(name = "全站搜索")
@PreAuthorize("isAuthenticated()")
public class SearchController {

    private final SearchService searchService;
    private final CourseAccessControl courseAccessControl;

    public SearchController(SearchService searchService, CourseAccessControl courseAccessControl) {
        this.searchService = searchService;
        this.courseAccessControl = courseAccessControl;
    }

    @Operation(summary = "全站聚合搜索（知识点/题目/课程/笔记）")
    @GetMapping
    public ApiResponse<List<Map<String, Object>>> search(
            @RequestParam String keyword,
            @RequestParam(required = false, defaultValue = "knowledge,question,course,note") String types,
            @RequestParam(required = false, defaultValue = "10") int limit,
            Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        List<String> typeList = Arrays.stream(types.split(","))
                .map(String::trim)
                .filter(t -> !t.isEmpty())
                .toList();
        int capped = Math.min(Math.max(limit, 1), 20);
        // 可见范围由课程轴决定：学生=已审批在籍课程，教师=自己负责/主讲的课程，
        // 管理员=全院范围（全范围管理员返回 null 表示不收窄）。题库对学生一律关闭。
        SearchScope scope = new SearchScope(
                courseAccessControl.readableCourseIds(auth),
                !courseAccessControl.isStudent(auth));
        return ApiResponse.success(searchService.search(keyword, typeList, userId, capped, scope));
    }
}
