import request from '../../../shared/api/request'
import { type ApiEnvelope, type ApiData } from '@/shared/utils/response'
/**
 * 导出函数 getNotificationList：获取/查询数据
 */
export const getNotificationList = (
  params: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.get('/notifications', { params }) as Promise<ApiEnvelope<ApiData>>
/**
 * 获取某门课程下与当前用户相关的通知（课程页「通知」数据源）。
 */
export const getCourseNotificationList = (
  courseId: number | string,
  params: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/notifications/course/${courseId}`, {
    params,
  }) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 getUnreadCount：获取/查询数据
 */
export const getUnreadCount = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/notifications/unread-count') as Promise<ApiEnvelope<ApiData>>
/** 按分类聚合未读数（ANNOUNCEMENT/DISCUSSION/ASSIGNMENT…）。 */
export const getUnreadGrouped = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/notifications/unread-grouped') as Promise<ApiEnvelope<ApiData>>

/** 通知分类免打扰偏好（课程/公告/作业）。 */
export interface NotificationPreferences {
  assignmentEnabled: boolean
  courseEnabled: boolean
  announcementEnabled: boolean
  updatedAt?: string
}

export const getNotificationPreferences = (): Promise<ApiEnvelope<NotificationPreferences>> =>
  request.get('/notifications/preferences') as Promise<ApiEnvelope<NotificationPreferences>>

export const updateNotificationPreferences = (
  data: Partial<NotificationPreferences>,
): Promise<ApiEnvelope<NotificationPreferences>> =>
  request.put('/notifications/preferences', data) as Promise<ApiEnvelope<NotificationPreferences>>

/** 离线补拉：id > lastId 的通知，按 id 升序；latestId 作为下次游标。 */
export interface NotificationCursor {
  notifications: ApiData[]
  latestId: number
  hasMore: boolean
}

export const getNotificationsSince = (
  lastId = 0,
  limit = 50,
): Promise<ApiEnvelope<NotificationCursor>> =>
  request.get('/notifications/since', { params: { lastId, limit } }) as Promise<
    ApiEnvelope<NotificationCursor>
  >
/**
 * 导出函数 markAsRead：业务逻辑处理
 */
export const markAsRead = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.patch(`/notifications/${id}/read`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 markAllAsRead：业务逻辑处理
 */
export const markAllAsRead = (): Promise<ApiEnvelope<ApiData>> =>
  request.patch('/notifications/read-all') as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 deleteNotification：删除数据
 */
export const deleteNotification = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/notifications/${id}`) as Promise<ApiEnvelope<ApiData>>
// 以下导出由原 notificationEnhanced.js 合并而来
export const sendNotification = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/notifications/send', data) as Promise<ApiEnvelope<ApiData>>
/**
 * 默认导出对象：模块/组件配置与导出内容
 */
export default {
  getNotificationList,
  getCourseNotificationList,
  getUnreadCount,
  getUnreadGrouped,
  getNotificationPreferences,
  updateNotificationPreferences,
  getNotificationsSince,
  markAsRead,
  markAllAsRead,
  deleteNotification,
  sendNotification,
}
