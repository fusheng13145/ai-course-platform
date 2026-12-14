import { beforeEach, describe, expect, it, vi } from 'vitest'

const request = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  patch: vi.fn(),
}))
vi.mock('../../../../shared/api/request', () => ({ default: request }))

import interventionApi from '../intervention'

beforeEach(() => {
  vi.clearAllMocks()
  request.get.mockResolvedValue({ code: 200, data: [] })
  request.post.mockResolvedValue({ code: 200, data: { id: 1 } })
  request.patch.mockResolvedValue({ code: 200, data: { id: 1 } })
})

describe('学情干预 API（L1-11）', () => {
  it('教师列表/发起/关闭命中同一 REST 资源', async () => {
    await interventionApi.getInterventions({ courseId: 4178, status: 'OPEN', dueOnly: true })
    expect(request.get).toHaveBeenCalledWith('/interventions', {
      params: { courseId: 4178, status: 'OPEN', dueOnly: true },
    })

    await interventionApi.createIntervention({
      courseId: 4178,
      studentId: 4,
      actionType: 'NOTICE',
      note: '关注',
    })
    expect(request.post).toHaveBeenCalledWith('/interventions', {
      courseId: 4178,
      studentId: 4,
      actionType: 'NOTICE',
      note: '关注',
    })

    await interventionApi.closeIntervention(99, '已复核')
    expect(request.patch).toHaveBeenCalledWith('/interventions/99/close', { conclusion: '已复核' })
  })

  it('学生只读本人记录与加练题', async () => {
    await interventionApi.getMyInterventions(4178)
    expect(request.get).toHaveBeenCalledWith('/interventions/my', { params: { courseId: 4178 } })

    await interventionApi.getInterventionPractice(99)
    expect(request.get).toHaveBeenCalledWith('/interventions/99/practice')
  })
})
