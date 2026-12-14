package com.aicourse.communication.api;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.identity.model.AdminClass;
import com.aicourse.communication.model.NoticeVOs;
import com.aicourse.communication.model.Announcement;
import com.aicourse.communication.model.AnnouncementAttachment;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.security.AdminClassAccessControl;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.security.TeachingClassAccessControl;
import com.aicourse.communication.domain.AnnouncementService;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 公告接口（B-12／P-08 WP8，V16）。
 * <p>
 * 发布 ACL（验收 4）：课程 → {@code CourseAccessControl.assertCanManageCourse}（教师须本人课程）；
 * 教学班 → {@code TeachingClassAccessControl.assertTeachingClassLead}（主讲本人，管理员放行）；
 * 行政班 → 班主任本人（{@code admin_classes.advisor_teacher_id == 当前用户}）或校级管理员。
 * 收件箱复用既有 {@code /notifications}（扇出通道），这里提供公告自身的分页与详情。
 */
@Tag(name = "公告")
@RestController
@RequestMapping("/announcements")
public class AnnouncementController {

    private final AnnouncementService announcementService;
    private final CourseAccessControl courseAccessControl;
    private final TeachingClassAccessControl teachingClassAccessControl;
    private final AdminClassAccessControl adminClassAccessControl;

    public AnnouncementController(AnnouncementService announcementService,
                                  CourseAccessControl courseAccessControl,
                                  TeachingClassAccessControl teachingClassAccessControl,
                                  AdminClassAccessControl adminClassAccessControl) {
        this.announcementService = announcementService;
        this.courseAccessControl = courseAccessControl;
        this.teachingClassAccessControl = teachingClassAccessControl;
        this.adminClassAccessControl = adminClassAccessControl;
    }

    /** 发布请求体：三个目标互斥，由服务层兜底校验；ACL 在本控制器内逐目标判定。 */
    public static class PublishRequest {
        // Jackson 请求体绑定：字段由反序列化写入（SpotBugs 的 UWF 按本地写入判定，需显式豁免口径）
        @SuppressWarnings("UWF_UNWRITTEN_PUBLIC_OR_PROTECTED_FIELD")
        public Long courseId;
        @SuppressWarnings("UWF_UNWRITTEN_PUBLIC_OR_PROTECTED_FIELD")
        public Long teachingClassId;
        @SuppressWarnings("UWF_UNWRITTEN_PUBLIC_OR_PROTECTED_FIELD")
        public Long adminClassId;

        /** 关联业务类型（可选）：TASK / EXAM，仅课程公告可用。 */
        @SuppressWarnings("UWF_UNWRITTEN_PUBLIC_OR_PROTECTED_FIELD")
        public String relatedType;

        /** 关联业务ID（与 relatedType 同时提供或同时留空）。 */
        @SuppressWarnings("UWF_UNWRITTEN_PUBLIC_OR_PROTECTED_FIELD")
        public Long relatedId;

        @NotBlank(message = "标题不能为空")
        public String title;

        @NotBlank(message = "正文不能为空")
        public String content;

        /** 计划发布时间；未来时间进入 SCHEDULED，到点由调度器发布。 */
        public LocalDateTime publishAt;

        /** 是否置顶（默认 false）。 */
        public Boolean pinned;

        /** 附件元数据（先调用 /common/upload，最多 5 个）。 */
        public List<AttachmentInput> attachments;
    }

    /** 附件入参：仅接受本站上传地址。 */
    public static class AttachmentInput {
        public String fileName;
        public String fileUrl;
        public Long fileSize;
    }

    /** 编辑请求：只改标题与正文，目标受众不可变，避免已扇出通知与公告范围漂移。 */
    public static class UpdateRequest {
        @NotBlank(message = "标题不能为空")
        public String title;

        @NotBlank(message = "正文不能为空")
        public String content;

        /** null=保留原附件；[]=清空；非空=整体替换。 */
        public List<AttachmentInput> attachments;

        /** 关联业务（可选）：传 null 表示解除关联，传值则整体替换。 */
        @SuppressWarnings("UWF_UNWRITTEN_PUBLIC_OR_PROTECTED_FIELD")
        public String relatedType;

        @SuppressWarnings("UWF_UNWRITTEN_PUBLIC_OR_PROTECTED_FIELD")
        public Long relatedId;
    }

    /** 置顶请求。 */
    public static class PinRequest {
        public Boolean pinned;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<NoticeVOs.AnnouncementVO> publish(@Valid @RequestBody PublishRequest request, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        assertPublishAllowed(request, userId, auth);
        String role = AccessSupport.isAdmin(auth) ? Announcement.ROLE_ADMIN : guessRole(request, userId);
        List<AnnouncementAttachment> attachments = toAttachments(request.attachments);
        Announcement published = announcementService.publish(request.courseId, request.teachingClassId,
                request.adminClassId, request.title, request.content, userId, role,
                request.publishAt, Boolean.TRUE.equals(request.pinned), attachments,
                request.relatedType, request.relatedId);
        return ApiResponse.success("发布成功", toVO(published, userId, true, true));
    }

    /** 编辑公告标题/正文（发布人或管理员；已撤回不可编辑）。 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<NoticeVOs.AnnouncementVO> update(@PathVariable Long id,
                                                        @Valid @RequestBody UpdateRequest request,
                                                        Authentication auth) {
        assertCanManageAnnouncement(id, (Long) auth.getPrincipal(), auth);
        Long userId = (Long) auth.getPrincipal();
        Announcement updated = request.attachments == null
                ? announcementService.updateContent(id, request.title, request.content, userId, null,
                        request.relatedType, request.relatedId)
                : announcementService.updateContent(id, request.title, request.content, userId,
                        toAttachments(request.attachments), request.relatedType, request.relatedId);
        return ApiResponse.success("已保存", toVO(updated, userId, true, true));
    }

    /** 置顶/取消置顶（发布人或管理员）。 */
    @PostMapping("/{id}/pin")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<NoticeVOs.AnnouncementVO> pin(@PathVariable Long id,
                                                     @RequestBody PinRequest request,
                                                     Authentication auth) {
        assertCanManageAnnouncement(id, (Long) auth.getPrincipal(), auth);
        return ApiResponse.success("置顶状态已更新", toVO(
                announcementService.setPinned(id, Boolean.TRUE.equals(request.pinned),
                        (Long) auth.getPrincipal()), (Long) auth.getPrincipal(), true, true));
    }

    /** 撤回公告（发布人或管理员）：受众不可见，并清理已扇出的提醒。 */
    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<NoticeVOs.AnnouncementVO> withdraw(@PathVariable Long id, Authentication auth) {
        assertCanManageAnnouncement(id, (Long) auth.getPrincipal(), auth);
        return ApiResponse.success("公告已撤回", toVO(
                announcementService.withdraw(id, (Long) auth.getPrincipal()), (Long) auth.getPrincipal(),
                true, true));
    }

    /** 当前用户可见的公告分页（三维度并集，按发布时间倒序）。 */
    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<IPage<NoticeVOs.AnnouncementVO>> list(@RequestParam(defaultValue = "1") long page,
                                                 @RequestParam(defaultValue = "10") long size,
                                                 Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(toVOPage(announcementService.pageVisible(page, size, userId), userId, true));
    }

    /**
     * 管理端全量公告分页（2026-11-07 全量实现批）：通知公告管理页的数据源。
     * 与 {@link #list} 的区别：不受受众三维度过滤，管理员治理全平台公告；
     * 可按目标类型/关键词过滤，便于定位误发内容。
     */
    @GetMapping("/admin/all")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<IPage<NoticeVOs.AnnouncementVO>> listAll(@RequestParam(defaultValue = "1") long page,
                                                    @RequestParam(defaultValue = "10") long size,
                                                    @RequestParam(required = false) Long courseId,
                                                    @RequestParam(required = false) String targetType,
                                                    @RequestParam(required = false) String status,
                                                    @RequestParam(required = false) String keyword) {
        // targetType 过滤语义：course/teachingClass/adminClass 分别要求对应目标列非空（无 SCHOOL 全校目标，受众模型只有三型）
        com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Announcement> wrapper =
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Announcement>()
                        .eq(courseId != null, Announcement::getCourseId, courseId)
                        .isNotNull("course".equals(targetType), Announcement::getCourseId)
                        .isNotNull("teachingClass".equals(targetType), Announcement::getTeachingClassId)
                        .isNotNull("adminClass".equals(targetType), Announcement::getAdminClassId)
                        .eq(status != null && !status.isBlank(), Announcement::getStatus,
                                status == null ? null : status.trim().toUpperCase())
                        .and(keyword != null && !keyword.isBlank(),
                                w -> w.like(Announcement::getTitle, keyword).or().like(Announcement::getContent, keyword))
                        .orderByDesc(Announcement::getPinned)
                        .orderByDesc(Announcement::getCreatedAt);
        return ApiResponse.success(toVOPage(
                announcementService.page(new Page<>(page, size), wrapper), null, false));
    }

    /** 公告详情：受众 200，非受众 403（与「不存在 404」语义分开，拆包方案 WP8 验收 2）；管理员治理全量可读。 */
    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<NoticeVOs.AnnouncementVO> detail(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        if (AccessSupport.isAdmin(auth)) {
            Announcement announcement = announcementService.getById(id);
            if (announcement == null) {
                throw new BusinessException(ApiCode.NOT_FOUND, "公告不存在");
            }
            return ApiResponse.success(toVO(announcement, userId, true, true));
        }
        return ApiResponse.success(toVO(announcementService.getVisible(id, userId), userId, true, true));
    }

    /** 标记公告已读（独立于站内通知已读）；非受众 403、不存在/未发布 404。 */
    @PostMapping("/{id}/read")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<String> markRead(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        if (AccessSupport.isAdmin(auth)) {
            if (announcementService.getById(id) == null) {
                throw new BusinessException(ApiCode.NOT_FOUND, "公告不存在");
            }
        } else {
            announcementService.getVisible(id, userId);
        }
        announcementService.markRead(id, userId);
        return ApiResponse.success("已读");
    }

    /**
     * 公告已读回执统计（发布人或管理员）。
     *
     * <p>返回应读/已读/未读计数与已读、未读名单；口径与发布扇出一致（受众 ∪ 发布人），
     * 供发布人判断是否需要二次提醒。</p>
     */
    @GetMapping("/{id}/read-stats")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<NoticeVOs.AnnouncementReadStatsVO> readStats(@PathVariable Long id, Authentication auth) {
        assertCanManageAnnouncement(id, (Long) auth.getPrincipal(), auth);
        return ApiResponse.success(announcementService.readStats(id));
    }

    /**
     * 一键提醒未读（L1-09）：只对未读受众发站内通知，发布人/管理员可操作；
     * 同一公告同一自然日至多一批，重复点击幂等返回 0 新增。
     */
    @PostMapping("/{id}/remind-unread")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<NoticeVOs.AnnouncementRemindResultVO> remindUnread(@PathVariable Long id,
                                                                         Authentication auth) {
        assertCanManageAnnouncement(id, (Long) auth.getPrincipal(), auth);
        return ApiResponse.success("提醒已发送", announcementService.remindUnread(id));
    }

    /** 单条公告出参：按需补附件与当前用户已读态。 */
    private NoticeVOs.AnnouncementVO toVO(Announcement announcement, Long userId,
                                          boolean includeRead, boolean includeAttachments) {
        NoticeVOs.AnnouncementVO vo = NoticeVOs.AnnouncementVO.from(announcement);
        if (vo == null) {
            return null;
        }
        if (includeAttachments && announcement.getId() != null) {
            vo.setAttachments(NoticeVOs.AnnouncementAttachmentVO.from(
                    announcementService.listAttachments(announcement.getId())));
        }
        if (includeRead && announcement.getId() != null) {
            vo.setRead(announcementService.isRead(announcement.getId(), userId));
        }
        return vo;
    }

    /** 分页出参：批量补附件与已读态，避免逐行查询。 */
    private IPage<NoticeVOs.AnnouncementVO> toVOPage(IPage<Announcement> sourcePage, Long userId,
                                                     boolean includeRead) {
        if (sourcePage == null) {
            return null;
        }
        List<Announcement> records = sourcePage.getRecords();
        List<Long> ids = records == null ? List.of()
                : records.stream().map(Announcement::getId).filter(java.util.Objects::nonNull).toList();
        Map<Long, List<AnnouncementAttachment>> attachmentMap =
                announcementService.attachmentsByAnnouncementIds(ids);
        Set<Long> readSet = includeRead ? announcementService.readIds(userId, ids) : Set.of();
        return sourcePage.convert(announcement -> {
            NoticeVOs.AnnouncementVO vo = NoticeVOs.AnnouncementVO.from(announcement);
            if (vo == null) {
                return null;
            }
            List<AnnouncementAttachment> attachments = attachmentMap == null
                    ? List.of() : attachmentMap.getOrDefault(announcement.getId(), List.of());
            vo.setAttachments(NoticeVOs.AnnouncementAttachmentVO.from(attachments));
            vo.setRead(readSet.contains(announcement.getId()));
            return vo;
        });
    }

    /** 请求体附件转实体；地址合法性、数量与文件名长度由服务层统一校验。 */
    private List<AnnouncementAttachment> toAttachments(List<AttachmentInput> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            return List.of();
        }
        List<AnnouncementAttachment> attachments = new ArrayList<>();
        for (AttachmentInput input : inputs) {
            if (input == null) {
                continue;
            }
            AnnouncementAttachment attachment = new AnnouncementAttachment();
            attachment.setFileName(input.fileName);
            attachment.setFileUrl(input.fileUrl);
            attachment.setFileSize(input.fileSize);
            attachments.add(attachment);
        }
        return attachments;
    }

    /** 公告写操作 ACL：发布人本人或管理员；公告不存在 404。 */
    private void assertCanManageAnnouncement(Long id, Long userId, Authentication auth) {
        Announcement announcement = announcementService.getById(id);
        if (announcement == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "公告不存在");
        }
        if (AccessSupport.isAdmin(auth) || userId.equals(announcement.getPublisherId())) {
            return;
        }
        throw new BusinessException(ApiCode.FORBIDDEN, "只有发布人或管理员可以管理该公告");
    }

    private void assertPublishAllowed(PublishRequest request, Long userId, Authentication auth) {
        int targets = (request.courseId != null ? 1 : 0) + (request.teachingClassId != null ? 1 : 0)
                + (request.adminClassId != null ? 1 : 0);
        if (targets != 1) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "公告目标必须且只能指定课程/教学班/行政班之一");
        }
        if (request.courseId != null) {
            courseAccessControl.assertCanManageCourseForWrite(request.courseId, auth);
        } else if (request.teachingClassId != null) {
            if (!AccessSupport.isAdmin(auth)) {
                teachingClassAccessControl.assertTeachingClassLead(request.teachingClassId, userId);
            }
        } else if (!AccessSupport.isAdmin(auth)) {
            AdminClass adminClass = adminClassAccessControl.requireAdminClass(request.adminClassId);
            if (!userId.equals(adminClass.getAdvisorTeacherId())) {
                throw new BusinessException(ApiCode.FORBIDDEN, "只有本班班主任可以发布班级公告");
            }
        }
    }

    /** 发布人角色：行政班 → ADVISOR；其余（课程/教学班）→ TEACHER。 */
    private String guessRole(PublishRequest request, Long userId) {
        if (request.adminClassId != null) {
            AdminClass adminClass = adminClassAccessControl.requireAdminClass(request.adminClassId);
            if (userId.equals(adminClass.getAdvisorTeacherId())) {
                return Announcement.ROLE_ADVISOR;
            }
        }
        return Announcement.ROLE_TEACHER;
    }

}

