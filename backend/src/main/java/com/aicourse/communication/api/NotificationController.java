package com.aicourse.communication.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.swagger.v3.oas.annotations.tags.Tag;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.web.PagedResponse;
import com.aicourse.communication.model.NotificationVO;
import com.aicourse.communication.model.NotificationPreferenceVO;
import com.aicourse.communication.model.NotificationCursorVO;
import com.aicourse.communication.model.Notification;
import com.aicourse.communication.domain.NotificationService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.communication.api.dto.NotificationSendDTO;
import jakarta.validation.Valid;

import java.util.Map;

/**
 * 消息通知接口控制器
 * 提供通知列表查询、未读数量、已读标记、删除及手动发送等API
 */
@Tag(name = "通知管理", description = "通知列表、未读计数、发送通知")
@RestController
@RequestMapping("/notifications")
public class NotificationController {

    private static final Logger log = LoggerFactory.getLogger(NotificationController.class);

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /**
     * 分页获取通知列表（支持分类和已读状态筛选）
     * @param auth 认证信息
     * @param category 消息分类（可选）
     * @param isRead 是否已读（可选）
     * @param page 页码（从1开始）
     * @param size 每页大小
     * @return 分页通知列表
     */
    @GetMapping("")
    public ApiResponse<PagedResponse<NotificationVO>> getUserNotifications(
            Authentication auth,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Boolean isRead,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        Long userId = (Long) auth.getPrincipal();
        Page<Notification> result = notificationService.getUserNotifications(userId, category, isRead, page, size);
        return ApiResponse.success(PagedResponse.of(result.convert(NotificationVO::from)));
    }

    /**
     * 获取当前用户在指定课程下的通知（课程页「通知」数据源）。
     * @param courseId 课程ID
     * @param auth 认证信息
     * @param page 页码（从1开始）
     * @param size 每页大小
     * @return 课程维度通知分页
     */
    @GetMapping("/course/{courseId}")
    public ApiResponse<PagedResponse<NotificationVO>> getCourseNotifications(
            @PathVariable Long courseId,
            Authentication auth,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        Long userId = (Long) auth.getPrincipal();
        Page<Notification> result = notificationService.getCourseNotifications(userId, courseId, page, size);
        return ApiResponse.success(PagedResponse.of(result.convert(NotificationVO::from)));
    }

    /**
     * 离线补拉：按通知 id 游标增量返回，客户端重连后用于补齐断线期间的消息。
     */
    @GetMapping("/since")
    public ApiResponse<NotificationCursorVO> getSince(
            Authentication auth,
            @RequestParam(defaultValue = "0") Long lastId,
            @RequestParam(defaultValue = "50") Integer limit) {
        return ApiResponse.success(notificationService.getSince((Long) auth.getPrincipal(), lastId, limit));
    }

    /**
     * 获取当前用户未读通知数量
     * @param auth 认证信息
     * @return 未读数量
     */
    @GetMapping("/unread-count")
    public ApiResponse<Long> getUnreadCount(Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        Long count = notificationService.getUnreadCount(userId);
        return ApiResponse.success(count);
    }

    /**
     * 按分类获取当前用户未读数量（消息中心分类角标；阶段 2 暴露既有聚合能力）。
     */
    @GetMapping("/unread-grouped")
    public ApiResponse<Map<String, Long>> getUnreadGrouped(Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(notificationService.getUnreadGroupedByCategory(userId));
    }

    /** 读取通知分类免打扰偏好（课程/公告/作业）。 */
    @GetMapping("/preferences")    public ApiResponse<NotificationPreferenceVO> getPreferences(Authentication auth) {
        return ApiResponse.success(notificationService.getPreferences((Long) auth.getPrincipal()));
    }

    /** 更新通知分类免打扰偏好；只提交需要变更的字段。 */
    @PutMapping("/preferences")
    public ApiResponse<NotificationPreferenceVO> updatePreferences(
            @RequestBody PreferenceRequest request, Authentication auth) {
        NotificationPreferenceVO changes = new NotificationPreferenceVO();
        changes.setAssignmentEnabled(request.assignmentEnabled);
        changes.setCourseEnabled(request.courseEnabled);
        changes.setAnnouncementEnabled(request.announcementEnabled);
        return ApiResponse.success(notificationService.updatePreferences(
                (Long) auth.getPrincipal(), changes));
    }

    /** 免打扰偏好入参：null 表示保持原值。 */
    public static class PreferenceRequest {
        public Boolean assignmentEnabled;
        public Boolean courseEnabled;
        public Boolean announcementEnabled;
    }

    /**
     * 标记单条通知为已读
     * @param id 通知ID
     * @param auth 认证信息
     * @return 操作结果
     */
    @PatchMapping("/{id}/read")
    public ApiResponse<Void> markAsRead(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        notificationService.markAsRead(id, userId);
        return ApiResponse.success("标记已读成功");
    }

    /**
     * 将所有未读通知标记为已读
     * @param auth 认证信息
     * @return 操作结果
     */
    @PatchMapping("/read-all")
    public ApiResponse<Void> markAllAsRead(Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        notificationService.markAllAsRead(userId);
        return ApiResponse.success("全部标记已读成功");
    }

    /**
     * 删除单条通知
     * @param id 通知ID
     * @param auth 认证信息
     * @return 操作结果
     */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> deleteNotification(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        notificationService.deleteNotification(id, userId);
        return ApiResponse.success("删除成功");
    }

    /**
     * 手动发送通知（仅管理员）
     * @param dto 通知发送请求DTO
     * @return 发送结果
     */
    @PostMapping("/send")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> sendNotification(@Valid @RequestBody NotificationSendDTO dto) {
        if (dto.getTargetUserIds() == null || dto.getTargetUserIds().isEmpty()) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "接收用户列表不能为空");
        }
        if (dto.getTitle() == null || dto.getTitle().isEmpty()) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "通知标题不能为空");
        }
        if (dto.getContent() == null || dto.getContent().isEmpty()) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "通知内容不能为空");
        }

        notificationService.batchSendNotifications(dto.getTargetUserIds(), dto.getTitle(), dto.getContent(),
                dto.getCategory(),
                dto.getType() != null ? dto.getType() : "SYSTEM",
                dto.getPriority() != null ? dto.getPriority() : "MEDIUM",
                dto.getActionUrl(), dto.getData());
        return ApiResponse.success("发送成功");
    }
}

