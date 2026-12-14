import request from '@/shared/api/request'
import type { ApiEnvelope, ApiData } from '@/shared/utils/response'

// 学生端学习进度与学习首页接口（按学习域切片）
// 学生端 - 学习进度
export const getProgressOverview = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/progress/overview') as Promise<ApiEnvelope<ApiData>>
export const getProgressCalendar = (
  params: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/progress/calendar', { params }) as Promise<ApiEnvelope<ApiData>>
export const getProgressStatistics = (
  params: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/progress/statistics', { params }) as Promise<ApiEnvelope<ApiData>>

// 学生端 - 学习核心（对标超星学习通，聚合端点）
// 首页/学习空间驾驶舱
export const getStudentDashboard = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/dashboard') as Promise<ApiEnvelope<ApiData>>
// 学生待办统一聚合（L1-08）：未交作业 / 未完成任务点 / 待考 / 待签到，实时派生
export const getStudentTodos = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/todos') as Promise<ApiEnvelope<ApiData>>
// 学习通式旧任务点接口（learning-center / progress-summary / complete / video-state /
// video-heartbeat / quiz-submit）已于 2026-12-05 下线：完成态统一到 V46 的 chapter_item_progress，
// 对外口径统一走 api/chapter.ts 的 getStudentOutline / getChapterItems / reportItemProgress。

export default {
  getProgressOverview,
  getProgressCalendar,
  getProgressStatistics,
  getStudentDashboard,
  getStudentTodos,
}
