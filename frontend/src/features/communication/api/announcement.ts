import request from '../../../shared/api/request'
import type { ApiEnvelope, ApiData } from '@/shared/utils/response'

/**
 * 课程公告/通知（2026-11-07 P2 批次：课程内「通知」页签的数据面）。
 *
 * 复用 WP8 公告链路：教师发布课程公告 → 后端按受众（选课学生 ∪ 主讲）扇出站内通知；
 * 学生端列表来自 GET /announcements（当前用户三维度并集），本页按课程 ID 前端过滤。
 * 契约见 AnnouncementController（V16 迁移）；非受众 403、课程未选 403 由后端把守。
 */

/** 当前用户可见的公告分页（三维度并集；页内按课程过滤在调用方完成）。 */
export const listMyAnnouncements = (
  params: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.get('/announcements', { params }) as Promise<ApiEnvelope<ApiData>>

/** 公告附件：先经 /common/upload 上传，再随公告发布/编辑提交。 */
export interface AnnouncementAttachment {
  id?: number | string
  fileName?: string
  fileUrl?: string
  fileSize?: number
  sortOrder?: number
}

/** 公告详情（受众/发布人/管理员可读；其余 403）。 */
export interface AnnouncementDetail {
  id?: number | string
  courseId?: number | string | null
  teachingClassId?: number | string | null
  adminClassId?: number | string | null
  title?: string
  content?: string
  publisherId?: number | string | null
  publisherRole?: string
  /** 关联业务（L1-09）：TASK / EXAM，仅课程公告可绑定。 */
  relatedType?: 'TASK' | 'EXAM' | string | null
  relatedId?: number | string | null
  status?: 'PUBLISHED' | 'SCHEDULED' | 'WITHDRAWN' | string
  pinned?: boolean
  publishAt?: string
  updatedBy?: number | string | null
  withdrawnAt?: string
  withdrawnBy?: number | string | null
  createdAt?: string
  updatedAt?: string
  read?: boolean
  attachments?: AnnouncementAttachment[]
}

export const getAnnouncementDetail = (
  id: number | string,
): Promise<ApiEnvelope<AnnouncementDetail>> =>
  request.get(`/announcements/${id}`) as Promise<ApiEnvelope<AnnouncementDetail>>

/** 管理端按课程读取公告（管理员课程页「通知公告」页签的数据源）。 */
export const listCourseAnnouncementsForAdmin = (
  courseId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.get('/announcements/admin/all', {
    params: { page: 1, size: 100, courseId },
  }) as Promise<ApiEnvelope<ApiData>>

/** 教师向课程发布公告（扇出为站内通知；权限：课程管理.assertCanManageCourse）。 */
export const publishCourseAnnouncement = (
  courseId: number | string,
  data: {
    title: string
    content: string
    publishAt?: string
    pinned?: boolean
    attachments?: AnnouncementAttachment[]
    relatedType?: 'TASK' | 'EXAM' | null
    relatedId?: number | string | null
  },
): Promise<ApiEnvelope<ApiData>> =>
  request.post('/announcements', { courseId, ...data }) as Promise<ApiEnvelope<ApiData>>

/** 编辑公告标题/正文（发布人或管理员）。 */
export const updateAnnouncement = (
  id: number | string,
  data: {
    title: string
    content: string
    attachments?: AnnouncementAttachment[]
    relatedType?: 'TASK' | 'EXAM' | null
    relatedId?: number | string | null
  },
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/announcements/${id}`, data) as Promise<ApiEnvelope<ApiData>>

/** 置顶 / 取消置顶。 */
export const setAnnouncementPinned = (
  id: number | string,
  pinned: boolean,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/announcements/${id}/pin`, { pinned }) as Promise<ApiEnvelope<ApiData>>

/** 撤回公告；受众列表与详情立即不可见。 */
export const withdrawAnnouncement = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/announcements/${id}/withdraw`) as Promise<ApiEnvelope<ApiData>>

/** 标记公告已读（独立于站内通知已读）。 */
export const markAnnouncementRead = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/announcements/${id}/read`) as Promise<ApiEnvelope<ApiData>>

/** 已读回执中的单个读者。 */
export interface AnnouncementReader {
  userId?: number | string
  name?: string
  readAt?: string | null
}

/**
 * 公告已读回执统计（发布人/管理员）。
 *
 * 应读 = 公告受众 ∪ 发布人（与发布扇出同一口径）；已读只算受众内的标记；
 * 未读 = 应读 − 已读，名单供发布人判断是否需要二次提醒。
 */
export interface AnnouncementReadStats {
  announcementId?: number | string
  audienceCount?: number
  readCount?: number
  unreadCount?: number
  readUsers?: AnnouncementReader[]
  unreadUsers?: AnnouncementReader[]
}

export const getAnnouncementReadStats = (
  id: number | string,
): Promise<ApiEnvelope<AnnouncementReadStats>> =>
  request.get(`/announcements/${id}/read-stats`) as Promise<ApiEnvelope<AnnouncementReadStats>>

/** 一键提醒未读结果（每公告每天至多一批，重复调用幂等）。 */
export interface AnnouncementRemindResult {
  announcementId?: number | string
  unreadCount?: number
  notifiedCount?: number
  alreadyReminded?: boolean
  dedupeKey?: string
}

export const remindAnnouncementUnread = (
  id: number | string,
): Promise<ApiEnvelope<AnnouncementRemindResult>> =>
  request.post(`/announcements/${id}/remind-unread`) as Promise<
    ApiEnvelope<AnnouncementRemindResult>
  >

export default {
  listMyAnnouncements,
  getAnnouncementDetail,
  listCourseAnnouncementsForAdmin,
  publishCourseAnnouncement,
  updateAnnouncement,
  setAnnouncementPinned,
  withdrawAnnouncement,
  markAnnouncementRead,
  getAnnouncementReadStats,
  remindAnnouncementUnread,
}
