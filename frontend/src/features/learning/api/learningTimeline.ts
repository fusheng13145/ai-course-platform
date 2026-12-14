import request from '../../../shared/api/request'
import { type ApiEnvelope } from '@/shared/utils/response'

/** 学习轨迹事件（L1-10）：七类事实源查询时归并。 */
export interface LearningTimelineEvent {
  eventType: string
  title?: string
  detail?: string
  targetType?: string
  targetId?: number | string | null
  targetPath?: string | null
  durationSeconds?: number | null
  occurredAt?: string
}

export interface LearningTimeline {
  courseId?: number | string
  date?: string
  total?: number
  counts?: Record<string, number>
  events?: LearningTimelineEvent[]
}

/** 按课程 + 自然日读取自己的学习轨迹。 */
export const getLearningTimeline = (params: {
  courseId: number | string
  date?: string
}): Promise<ApiEnvelope<LearningTimeline>> =>
  request.get('/learning/events/timeline', { params }) as Promise<ApiEnvelope<LearningTimeline>>

/** 导出同一天轨迹 CSV（UTF-8 BOM）。 */
export const exportLearningTimeline = (params: {
  courseId: number | string
  date?: string
}): Promise<Blob> =>
  request.get('/learning/events/timeline/export', {
    params,
    responseType: 'blob',
  }) as unknown as Promise<Blob>

export default { getLearningTimeline, exportLearningTimeline }
