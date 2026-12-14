import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  getStudentOutline: vi.fn(),
  getTimeline: vi.fn(),
  exportTimeline: vi.fn(),
}))
vi.mock('@/features/course/api/chapter', () => ({ default: { getStudentOutline: api.getStudentOutline } }))
vi.mock('@/features/learning/api/learningTimeline', () => ({
  getLearningTimeline: api.getTimeline,
  exportLearningTimeline: api.exportTimeline,
}))
const interventionApi = vi.hoisted(() => ({ getMy: vi.fn() }))
vi.mock('@/features/analytics/api/intervention', () => ({
  default: { getMyInterventions: interventionApi.getMy },
}))
const saveBlob = vi.hoisted(() => vi.fn())
vi.mock('@/features/resource/utils/resourceFiles', () => ({ saveBlobFile: saveBlob }))
const toast = vi.hoisted(() => vi.fn())
vi.mock('../../../design/composables/ui', () => ({ useUi: () => ({ toast }) }))
const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({ useRouter: () => ({ push }) }))

import LearningRecordsTab from '../../course/views/tabs/LearningRecordsTab.vue'

const envelope = (data: unknown) => ({ code: 200, message: 'ok', data })

const timeline = {
  courseId: 4178,
  date: '2026-12-11',
  total: 2,
  events: [
    {
      eventType: 'EXAM_SUBMIT',
      title: '期末模拟测验',
      detail: '交卷 · 得分 88',
      targetType: 'EXAM_PAPER',
      targetId: 7207001,
      occurredAt: '2026-12-11T14:00:00',
    },
    {
      eventType: 'ITEM_COMPLETE',
      title: 'TCP 三次握手',
      detail: '章节 · 传输层',
      targetType: 'CHAPTER_ITEM',
      targetId: 7204101,
      targetPath: '/learn/4178/7003001/7204101',
      occurredAt: '2026-12-11T09:00:00',
    },
  ],
}

beforeEach(() => {
  vi.clearAllMocks()
  api.getStudentOutline.mockRejectedValue(new Error('offline'))
  api.getTimeline.mockResolvedValue(envelope(timeline))
  api.exportTimeline.mockResolvedValue(new Blob(['x']))
  interventionApi.getMy.mockResolvedValue(envelope([]))
})

describe('学习轨迹页签（L1-10）', () => {
  it('按日期读取归并事件：类型中文化、时间倒序、详情可读', async () => {
    const wrapper = mount(LearningRecordsTab, { props: { courseId: 4178 } })
    await flushPromises()

    expect(api.getTimeline).toHaveBeenCalledWith({ courseId: 4178, date: expect.any(String) })
    const rows = wrapper.findAll('.records-row')
    expect(rows).toHaveLength(2)
    expect(rows[0].text()).toContain('考试交卷')
    expect(rows[0].text()).toContain('期末模拟测验')
    expect(rows[1].text()).toContain('任务点完成')
    expect(rows[1].text()).toContain('TCP 三次握手')
    expect(wrapper.text()).not.toContain('EXAM_SUBMIT')
  })

  it('切换日期重新读取；导出走 CSV 并提示成功', async () => {
    const wrapper = mount(LearningRecordsTab, { props: { courseId: 4178 } })
    await flushPromises()

    await wrapper.find('input[type="date"]').setValue('2026-12-10')
    await flushPromises()
    expect(api.getTimeline).toHaveBeenLastCalledWith({ courseId: 4178, date: '2026-12-10' })

    const exportButton = wrapper.findAll('button').find((button) => button.text() === '导出 CSV')
    await exportButton!.trigger('click')
    await flushPromises()

    expect(api.exportTimeline).toHaveBeenCalledWith({ courseId: 4178, date: '2026-12-10' })
    expect(saveBlob).toHaveBeenCalled()
    expect(toast).toHaveBeenCalledWith('学习轨迹已导出', 'ok')
  })

  it('空日显示空态而不是错误', async () => {
    api.getTimeline.mockResolvedValue(envelope({ total: 0, events: [] }))
    const wrapper = mount(LearningRecordsTab, { props: { courseId: 4178 } })
    await flushPromises()

    expect(wrapper.text()).toContain('这一天还没有学习行为')
    expect(wrapper.find('.callout.danger').exists()).toBe(false)
  })

  it('老师关注只在有 OPEN 干预时出现，并标出加练入口', async () => {
    interventionApi.getMy.mockResolvedValue(
      envelope([
        {
          id: 99,
          courseId: 4178,
          studentId: 4,
          riskLevel: 'HIGH',
          actionType: 'PRACTICE',
          status: 'OPEN',
          note: '先补任务点',
          followUpAt: '2026-12-18T23:59:59',
          practiceQuestionIds: [101, 102, 103],
        },
      ]),
    )
    const wrapper = mount(LearningRecordsTab, { props: { courseId: 4178 } })
    await flushPromises()

    expect(interventionApi.getMy).toHaveBeenCalledWith(4178)
    expect(wrapper.text()).toContain('老师关注')
    expect(wrapper.text()).toContain('高风险')
    expect(wrapper.text()).toContain('先补任务点')
    const practice = wrapper.findAll('button').find((button) => button.text() === '去完成加练')
    expect(practice).toBeTruthy()
    await practice!.trigger('click')
    expect(push).toHaveBeenCalledWith({
      path: '/student/courses/4178/practice',
      query: { intervention: '99' },
    })
  })
})
