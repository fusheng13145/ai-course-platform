import { beforeEach, describe, expect, it, vi } from 'vitest'

const requestMock = vi.hoisted(() => ({ get: vi.fn() }))
vi.mock('@/shared/api/request', () => ({ default: requestMock }))

import learningTimelineApi, {
  exportLearningTimeline,
  getLearningTimeline,
} from '@/features/learning/api/learningTimeline'

beforeEach(() => {
  vi.clearAllMocks()
})

describe('学习轨迹 API 契约（L1-10）', () => {
  it('时间线 → GET /learning/events/timeline，课程与日期透传', async () => {
    requestMock.get.mockResolvedValue({ code: 200, data: { total: 0, events: [] } })
    await getLearningTimeline({ courseId: 4178, date: '2026-12-11' })
    expect(requestMock.get).toHaveBeenCalledWith('/learning/events/timeline', {
      params: { courseId: 4178, date: '2026-12-11' },
    })
  })

  it('导出 → 同路径 /export，要求 blob', async () => {
    requestMock.get.mockResolvedValue(new Blob(['x']))
    await exportLearningTimeline({ courseId: 4178, date: '2026-12-11' })
    expect(requestMock.get).toHaveBeenCalledWith('/learning/events/timeline/export', {
      params: { courseId: 4178, date: '2026-12-11' },
      responseType: 'blob',
    })
  })

  it('默认导出与具名导出一致', () => {
    expect(learningTimelineApi.getLearningTimeline).toBe(getLearningTimeline)
    expect(learningTimelineApi.exportLearningTimeline).toBe(exportLearningTimeline)
  })
})
