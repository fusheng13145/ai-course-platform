import request from './request'
import type { ApiEnvelope, ApiData } from '@/utils/response'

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
  createdAt?: string
  updatedAt?: string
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
  data: { title: string; content: string },
): Promise<ApiEnvelope<ApiData>> =>
  request.post('/announcements', { courseId, ...data }) as Promise<ApiEnvelope<ApiData>>

export default {
  listMyAnnouncements,
  getAnnouncementDetail,
  listCourseAnnouncementsForAdmin,
  publishCourseAnnouncement,
}
