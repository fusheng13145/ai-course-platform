package com.aicourse.communication.api;

import com.aicourse.analytics.model.CourseStatsVO;
import com.aicourse.communication.model.DiscussionStudentStatsVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.validation.Valid;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.communication.model.DiscussionVOs;
import com.aicourse.communication.api.dto.DiscussionPostSaveDTO;
import com.aicourse.communication.api.dto.DiscussionReportDTO;
import com.aicourse.communication.api.dto.DiscussionScoreDTO;
import com.aicourse.communication.model.DiscussionPost;
import com.aicourse.communication.model.DiscussionTopic;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.communication.domain.DiscussionService;
import com.aicourse.communication.model.LikePostVO;
import com.aicourse.communication.model.TopicDetailVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import com.aicourse.shared.security.RoleConstants;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.aicourse.communication.api.dto.DiscussionTopicSaveDTO;

/**
 * 课程讨论接口（话题 / 回复 / 点赞 / 置顶 / 关闭）
 * 基础路径：/api/discussion
 */
@RestController
@RequestMapping("/discussion")
@Tag(name = "讨论区")
public class DiscussionController {

    private static final Logger log = LoggerFactory.getLogger(DiscussionController.class);

    private final DiscussionService discussionService;
    private final CourseAccessControl courseAccessControl;

    public DiscussionController(DiscussionService discussionService,
                                CourseAccessControl courseAccessControl) {
        this.discussionService = discussionService;
        this.courseAccessControl = courseAccessControl;
    }

    /**
     * 课程成员关系断言（2026-11-06 验收批，B-05 对象级 ACL）。
     * <p>
     * 讨论区的读、发帖、回复原先只有 URL 层「已登录」兜底：实测未选任何课程的学生
     * 可以读到别人课程的话题与正文。这里复用
     * {@link CourseAccessControl#assertCanReadCourse}（学生须有 APPROVED 选课、
     * 教师须是本课程、管理员放行），不再另写一份成员关系判定。
     */
    private void assertCourseMember(Long courseId, Authentication auth) {
        if (courseId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "缺少课程ID");
        }
        courseAccessControl.assertCanReadCourse(courseId, auth);
    }

    /**
     * 从认证信息中提取角色（ROLE_TEACHER -> TEACHER）。
     * <p>解析逻辑统一在 {@link AccessSupport#roleOf}；本处只保留**领域默认值**：
     * 讨论区把「无 ROLE_ 授权」视为学生（作者角色列不允许空串，否则前端展示为空白）。</p>
     */
    private String authorRoleOf(Authentication auth) {
        String role = AccessSupport.roleOf(auth);
        return role.isEmpty() ? RoleConstants.STUDENT : role;
    }

    /** 当前登录用户发布一个新的讨论话题 */
    @PostMapping("/topic")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    public ApiResponse<DiscussionVOs.TopicVO> createTopic(@Valid @RequestBody DiscussionTopicSaveDTO dto, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        assertCourseMember(dto.getCourseId(), auth);
        return ApiResponse.success("发布成功", DiscussionVOs.TopicVO.from(discussionService.createTopic(dto.toEntity(), userId, authorRoleOf(auth))));
    }

    /**
     * 分页查询某课程下的讨论话题列表。
     * 支持按章节、关键词、精华与范围（全部 / 我的话题 / 我参与 / 教师发起）筛选，
     * 排序取 LATEST（默认）/ HOT（最热）/ UNREPLIED（待回复）。
     */
    @GetMapping("/topic/course/{courseId}")
    public ApiResponse<Page<DiscussionVOs.TopicVO>> listTopics(@PathVariable Long courseId,
                                                         @RequestParam(required = false) Long chapterId,
                                                         @RequestParam(required = false) String keyword,
                                                         @RequestParam(required = false) Boolean essence,
                                                         @RequestParam(required = false) String scope,
                                                         @RequestParam(required = false) String sort,
                                                         @RequestParam(defaultValue = "1") long page,
                                                         @RequestParam(defaultValue = "20") long size,
                                                         Authentication auth) {
        assertCourseMember(courseId, auth);
        Long viewerId = auth != null && auth.getPrincipal() instanceof Long id ? id : null;
        Page<DiscussionTopic> data = discussionService.listTopics(
                new DiscussionService.TopicListQuery(courseId, chapterId, keyword, essence,
                        viewerId, scope, sort, page, size),
                auth);
        Page<DiscussionVOs.TopicVO> result = new Page<>(data.getCurrent(), data.getSize(), data.getTotal());
        result.setRecords(DiscussionVOs.TopicVO.from(data.getRecords()));
        return ApiResponse.success(result);
    }

    /** 获取单个话题的完整详情（含回复、作者姓名与当前用户点赞态）；非发起人打开时浏览数 +1 */
    @GetMapping("/topic/{id}")
    public ApiResponse<TopicDetailVO> getTopic(@PathVariable Long id, Authentication auth) {
        assertCourseMembershipOfTopic(id, auth);
        Long viewerId = auth != null && auth.getPrincipal() instanceof Long userId ? userId : null;
        return ApiResponse.success(discussionService.getTopicDetail(id, viewerId, auth));
    }

    /** 在指定话题下发表一条回复 */
    @PostMapping("/topic/{id}/reply")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    public ApiResponse<DiscussionVOs.PostVO> reply(@PathVariable Long id,
                                             @Valid @RequestBody DiscussionPostSaveDTO dto,
                                             Authentication auth) {
        // 入参收 DTO：作者/楼层/审核状态由服务端写入，客户端只能提交内容与 @提及
        DiscussionPost post = dto.toEntity();
        Long userId = (Long) auth.getPrincipal();
        assertCourseMembershipOfTopic(id, auth);
        return ApiResponse.success("回复成功", DiscussionVOs.PostVO.from(discussionService.reply(id, post, userId, authorRoleOf(auth))));
    }

    /**
     * 按话题归属课程判成员关系。话题不存在时**不在此处判**——留给服务层原有的
     * 「话题不存在」语义，避免把 404 类结果改写成 400。
     */
    private void assertCourseMembershipOfTopic(Long topicId, Authentication auth) {
        DiscussionTopic topic = discussionService.getById(topicId);
        if (topic != null) {
            assertCourseMember(topic.getCourseId(), auth);
        }
    }

    /**
     * 以 postId 为入口的操作（点赞）同口径：先取回复所属课程，再判成员关系。
     * 关系链缺失（回复或话题不存在）时不在此处判，交由服务层保持原有「不存在」语义。
     */
    private void assertCourseMembershipOfPost(Long postId, Authentication auth) {
        Long courseId = discussionService.courseIdOfPost(postId);
        if (courseId != null) {
            courseAccessControl.assertCanReadCourse(courseId, auth);
        }
    }

    /** 对指定回复点赞或取消点赞（切换式） */
    @PostMapping("/post/{postId}/like")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    public ApiResponse<LikePostVO> likePost(@PathVariable Long postId, Authentication auth) {
        assertCourseMembershipOfPost(postId, auth);
        LikePostVO result = discussionService.likePost(postId, (Long) auth.getPrincipal());
        return ApiResponse.success("操作成功", result);
    }

    /** 关闭某个话题（作者本人 / 本课程教师 / 管理员） */
    @PostMapping("/topic/{id}/close")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    public ApiResponse<DiscussionVOs.TopicVO> closeTopic(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success("已关闭", DiscussionVOs.TopicVO.from(discussionService.closeTopic(id, auth)));
    }

    /** 重新打开某个已关闭的话题（作者本人 / 本课程教师 / 管理员） */
    @PostMapping("/topic/{id}/reopen")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    public ApiResponse<DiscussionVOs.TopicVO> reopenTopic(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success("已重新打开", DiscussionVOs.TopicVO.from(discussionService.reopenTopic(id, auth)));
    }

    /** 置顶或取消置顶某个话题（作者本人 / 本课程教师 / 管理员） */
    @PostMapping("/topic/{id}/pin")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    public ApiResponse<DiscussionVOs.TopicVO> pinTopic(@PathVariable Long id,
                                                 @RequestParam boolean pinned,
                                                 Authentication auth) {
        return ApiResponse.success("已更新", DiscussionVOs.TopicVO.from(discussionService.pinTopic(id, pinned, auth)));
    }

    /** 标记或取消标记某个话题为精华（本课程教师 / 管理员） */
    @PostMapping("/topic/{id}/essence")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<DiscussionVOs.TopicVO> markEssence(@PathVariable Long id,
                                                    @RequestParam boolean essence,
                                                    Authentication auth) {
        return ApiResponse.success("已更新", DiscussionVOs.TopicVO.from(discussionService.markEssence(id, essence, auth)));
    }

    /** 举报某条回复（阶段 2-④）：仅课程成员可举报，进入管理员待审队列。 */
    @PostMapping("/post/{postId}/report")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    public ApiResponse<Void> reportPost(@PathVariable Long postId,
                                        @Valid @RequestBody(required = false) DiscussionReportDTO dto,
                                        Authentication auth) {
        assertCourseMembershipOfPost(postId, auth);
        discussionService.reportPost(postId, (Long) auth.getPrincipal(),
                dto == null ? null : dto.getReason());
        return ApiResponse.success("举报已提交，等待管理员处理");
    }

    /** 删除某条回复：作者本人、本课程教师或管理员 */
    /**
     * 教师给讨论回复评分（V51）：0-100，仅话题所属课程的教师/管理员。
     */
    @PostMapping("/post/{postId}/score")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<DiscussionVOs.PostVO> scorePost(@PathVariable Long postId,
                                                       @Valid @RequestBody DiscussionScoreDTO dto,
                                                       Authentication auth) {
        DiscussionPost post = discussionService.scorePost(postId, dto.getScore(), auth);
        return ApiResponse.success("评分成功", DiscussionVOs.PostVO.from(post));
    }

    /**
     * 学生本人讨论得分（L1-13）：参与分、质量分与成绩方案中的讨论构成项。
     * 只读当前登录者本人数据，课程范围以选课记录为准。
     */
    @GetMapping("/course/{courseId}/my-stats")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<com.aicourse.communication.model.DiscussionStudentStatsVO> myStats(@PathVariable Long courseId,
                                                                          Authentication auth) {
        assertCourseMember(courseId, auth);
        return ApiResponse.success(discussionService.studentStats(courseId, (Long) auth.getPrincipal()));
    }

    /**
     * 课程讨论统计（V51）：话题数、回复数、参与人数、未回复话题、评分覆盖与平均分。
     */
    @GetMapping("/course/{courseId}/stats")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<DiscussionVOs.CourseStatsVO> courseStats(@PathVariable Long courseId,
                                                                Authentication auth) {
        return ApiResponse.success(discussionService.courseStats(courseId, auth));
    }

    @DeleteMapping("/post/{postId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    public ApiResponse<Void> deletePost(@PathVariable Long postId, Authentication auth) {
        discussionService.deletePost(postId, auth);
        return ApiResponse.success("已删除");
    }

    /** 删除整个话题：作者本人、本课程教师或管理员，级联清理回复与点赞 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    public ApiResponse<Void> deleteTopic(@PathVariable Long id, Authentication auth) {
        discussionService.deleteTopic(id, auth);
        return ApiResponse.success("已删除");
    }
}

