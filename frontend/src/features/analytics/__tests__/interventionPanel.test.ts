import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const interventionApi = vi.hoisted(() => ({
  list: vi.fn(),
  create: vi.fn(),
  close: vi.fn(),
  retest: vi.fn(),
}))
const analyticsApi = vi.hoisted(() => ({ risk: vi.fn() }))
const toast = vi.hoisted(() => vi.fn())

vi.mock('@/features/analytics/api/intervention', () => ({
  default: {
    getInterventions: interventionApi.list,
    createIntervention: interventionApi.create,
    closeIntervention: interventionApi.close,
    getInterventionRetest: interventionApi.retest,
  },
}))
vi.mock('@/features/analytics/api/analytics', () => ({
  default: { getCourseRiskPrediction: analyticsApi.risk },
}))
vi.mock('../../../design/composables/ui', () => ({ useUi: () => ({ toast }) }))

import InterventionPanel from '../../course/views/tabs/InterventionPanel.vue'

const envelope = (data: unknown) => ({ code: 200, message: 'ok', data })

const record = {
  id: 99,
  courseId: 4178,
  studentId: 4,
  studentName: '王志远',
  riskLevel: 'HIGH',
  riskScore: 82,
  actionType: 'NOTICE',
  note: '先补齐第三章任务点',
  status: 'OPEN',
  followUpAt: '2026-12-18T23:59:59',
  practiceQuestionIds: [],
  overdue: false,
}

beforeEach(() => {
  vi.clearAllMocks()
  interventionApi.list.mockResolvedValue(envelope([record]))
  interventionApi.create.mockResolvedValue(envelope({ ...record, id: 100 }))
  interventionApi.close.mockResolvedValue(envelope({ ...record, status: 'CLOSED' }))
  interventionApi.retest.mockResolvedValue(
    envelope({
      interventionId: 99,
      studentId: 4,
      courseId: 4178,
      practiceCount: 3,
      correctCount: 2,
      knowledgePointIds: [7100045],
      lastPracticedAt: '2026-12-18T10:00:00',
      hasEvidence: true,
    }),
  )
  analyticsApi.risk.mockResolvedValue(
    envelope({
      highCount: 1,
      midCount: 1,
      students: [
        {
          studentId: 4,
          studentName: '王志远',
          studentNo: '242210709228',
          riskScore: 82,
          riskTier: 'HIGH',
        },
        {
          studentId: 5,
          studentName: '李四',
          studentNo: '242210709229',
          riskScore: 48,
          riskTier: 'MID',
        },
      ],
    }),
  )
})

describe('学情干预面板（L1-11）', () => {
  it('加载干预记录与风险学生，展示等级/说明/复核日期', async () => {
    const wrapper = mount(InterventionPanel, {
      props: { courseId: 4178 },
      global: { stubs: { teleport: true } },
    })
    await flushPromises()

    expect(interventionApi.list).toHaveBeenCalledWith({
      courseId: 4178,
      status: 'OPEN',
      dueOnly: undefined,
    })
    expect(analyticsApi.risk).toHaveBeenCalledWith(4178)
    expect(wrapper.text()).toContain('王志远')
    expect(wrapper.text()).toContain('高风险')
    expect(wrapper.text()).toContain('先补齐第三章任务点')
    expect(wrapper.text()).toContain('复核 2026-12-18')
  })

  it('发起加练：默认选第一个风险学生，提交 courseId/action/复核时间', async () => {
    const wrapper = mount(InterventionPanel, {
      props: { courseId: 4178 },
      global: { stubs: { teleport: true } },
    })
    await flushPromises()

    const createButton = wrapper.findAll('button').find((button) => button.text() === '发起干预')
    await createButton!.trigger('click')
    const selects = wrapper.findAll('select')
    await selects[2].setValue('PRACTICE')
    await wrapper.find('textarea').setValue('先做 3 道加练')
    const submit = wrapper.findAll('button').find((button) => button.text() === '发起')
    await submit!.trigger('click')
    await flushPromises()

    expect(interventionApi.create).toHaveBeenCalledWith(
      expect.objectContaining({
        courseId: 4178,
        studentId: 4,
        actionType: 'PRACTICE',
        note: '先做 3 道加练',
        followUpAt: expect.stringMatching(/T23:59:59$/),
      }),
    )
    expect(toast).toHaveBeenCalledWith('干预已发起，学生已收到通知', 'ok')
  })

  it('关闭必须填结论；填写后调用 close 并刷新', async () => {
    const wrapper = mount(InterventionPanel, {
      props: { courseId: 4178 },
      global: { stubs: { teleport: true } },
    })
    await flushPromises()

    const openClose = wrapper.findAll('button').find((button) => button.text() === '填写结论并关闭')
    await openClose!.trigger('click')
    await flushPromises()
    expect(interventionApi.retest).toHaveBeenCalledWith(99)
    expect(wrapper.text()).toContain('再测证据：干预后练习 3 次、答对 2 次')
    const confirm = wrapper.findAll('button').find((button) => button.text() === '确认关闭')
    await confirm!.trigger('click')
    await flushPromises()
    expect(toast).toHaveBeenCalledWith('请填写复核结论', 'danger')
    expect(interventionApi.close).not.toHaveBeenCalled()

    await wrapper.find('textarea').setValue('已完成面谈，任务点补齐')
    await confirm!.trigger('click')
    await flushPromises()

    expect(interventionApi.close).toHaveBeenCalledWith(99, '已完成面谈，任务点补齐')
    expect(interventionApi.list).toHaveBeenCalledTimes(2)
  })
})
