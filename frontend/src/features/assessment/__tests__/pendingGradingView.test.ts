import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const mocks = vi.hoisted(() => ({
  toast: vi.fn(),
  getPendingGradingSummary: vi.fn(),
  getTaskQuestions: vi.fn(),
  getTaskRubric: vi.fn(),
  getAllTaskSubmissions: vi.fn(),
  gradeSubmission: vi.fn(),
  aiGrade: vi.fn(),
  polishFeedback: vi.fn(),
  returnSubmission: vi.fn(),
}))

vi.mock('@/features/assessment/api/task', () => ({
  default: {
    getPendingGradingSummary: mocks.getPendingGradingSummary,
    getTaskQuestions: mocks.getTaskQuestions,
    getTaskRubric: mocks.getTaskRubric,
  },
}))

vi.mock('@/features/assessment/api/submission', () => ({
  default: {
    getAllTaskSubmissions: mocks.getAllTaskSubmissions,
    gradeSubmission: mocks.gradeSubmission,
    aiGrade: mocks.aiGrade,
    polishFeedback: mocks.polishFeedback,
    returnSubmission: mocks.returnSubmission,
  },
}))

vi.mock('../../../design/composables/ui', () => ({
  useUi: () => ({ toast: mocks.toast }),
}))

import PendingGradingView from '../views/PendingGradingView.vue'

const envelope = (data: unknown) => ({ code: 200, message: 'ok', data })

const summary = [
  {
    courseId: 1,
    courseName: 'Python程序设计',
    taskId: 7010009,
    taskTitle: '第 5 周作业：函数与模块化编程',
    taskType: '作业',
    dueDate: '2026-12-08T23:59:00',
    pendingCount: 2,
  },
  {
    courseId: 3,
    courseName: '机器学习基础',
    taskId: 7020001,
    taskTitle: '实验一',
    taskType: '作业',
    dueDate: '2026-11-01T23:59:00',
    pendingCount: 1,
  },
  {
    courseId: 1,
    courseName: 'Python程序设计',
    taskId: 7010010,
    taskTitle: '已批完的作业',
    taskType: '作业',
    dueDate: '2026-12-01T23:59:00',
    pendingCount: 0,
  },
]

const submissions: Record<number, unknown[]> = {
  7010009: [
    {
      id: 1,
      taskId: 7010009,
      studentId: 11,
      studentName: '张三',
      studentNo: '202401',
      status: 'SUBMITTED',
      submittedAt: '2026-12-01T10:00:00',
      content: '张三的作答',
      attemptNumber: 1,
    },
    {
      id: 2,
      taskId: 7010009,
      studentId: 12,
      studentName: '李四',
      studentNo: '202402',
      status: 'RESUBMITTED',
      submittedAt: '2026-12-02T10:00:00',
      content: '李四的作答',
      attemptNumber: 2,
    },
  ],
  7020001: [
    {
      id: 3,
      taskId: 7020001,
      studentId: 13,
      studentName: '王五',
      studentNo: '202403',
      status: 'SUBMITTED',
      submittedAt: '2026-11-15T10:00:00',
      content: '王五的作答',
      attemptNumber: 1,
    },
    {
      id: 4,
      taskId: 7020001,
      studentId: 14,
      studentName: '已批同学',
      studentNo: '202404',
      status: 'GRADED',
      submittedAt: '2026-11-10T10:00:00',
    },
  ],
}

async function mountView() {
  const wrapper = mount(PendingGradingView, {
    global: { stubs: { Icon: true, Modal: true } },
  })
  await flushPromises()
  return wrapper
}

describe('待批阅工作台', () => {
  beforeEach(() => {
    mocks.toast.mockReset()
    mocks.getPendingGradingSummary.mockReset()
    mocks.getAllTaskSubmissions.mockReset().mockImplementation((taskId: number) => {
      return Promise.resolve(submissions[taskId] || [])
    })
    mocks.getTaskQuestions.mockReset().mockResolvedValue(envelope([]))
    mocks.getTaskRubric.mockReset().mockResolvedValue(envelope([]))
    mocks.polishFeedback.mockReset().mockResolvedValue(envelope({ result: '润色后的评语' }))
  })

  it('按课程分组队列，自动选中第一份待批提交并渲染答卷与评分', async () => {
    mocks.getPendingGradingSummary.mockResolvedValue(envelope(summary))
    const wrapper = await mountView()

    const groups = wrapper.findAll('.pending-group')
    expect(groups).toHaveLength(2)
    expect(groups[0].find('.pending-group-label').text()).toContain('Python程序设计')
    expect(groups[0].findAll('.pending-item')).toHaveLength(2)
    // pendingCount=0 的任务不取提交，已批改的提交也被过滤
    expect(wrapper.findAll('.pending-item')).toHaveLength(3)
    expect(mocks.getAllTaskSubmissions).toHaveBeenCalledTimes(2)

    const detail = wrapper.find('.pending-detail')
    expect(detail.text()).toContain('张三')
    expect(detail.text()).toContain('第 5 周作业')
    expect(detail.find('.pending-doc').text()).toContain('张三的作答')
    expect(wrapper.text()).toContain('全部 3')
    expect(wrapper.text()).toContain('逾期 1')
  })

  it('切换队列项时右侧详情跟随更新', async () => {
    mocks.getPendingGradingSummary.mockResolvedValue(envelope(summary))
    const wrapper = await mountView()

    await wrapper.findAll('.pending-item')[1].trigger('click')
    expect(wrapper.find('.pending-detail').text()).toContain('李四')
    expect(wrapper.find('.pending-doc').text()).toContain('李四的作答')
  })

  it('按逾期筛选只保留晚于截止时间的提交', async () => {
    mocks.getPendingGradingSummary.mockResolvedValue(envelope(summary))
    const wrapper = await mountView()

    const lateFilter = wrapper
      .findAll('.pending-filter')
      .find((node) => node.text().includes('逾期'))
    expect(lateFilter).toBeTruthy()
    await lateFilter!.trigger('click')
    expect(wrapper.findAll('.pending-item')).toHaveLength(1)
    expect(wrapper.find('.pending-item').text()).toContain('王五')
  })

  it('接口失败时显示错误条并落空态', async () => {
    mocks.getPendingGradingSummary.mockRejectedValue(new Error('500'))
    const wrapper = await mountView()

    expect(wrapper.find('.callout').text()).toContain('待批阅加载失败')
    expect(wrapper.findAll('.pending-group')).toHaveLength(0)
    expect(wrapper.text()).toContain('当前没有待批阅的提交')
  })

  it('汇总为空时不渲染分组与详情', async () => {
    mocks.getPendingGradingSummary.mockResolvedValue(envelope([]))
    const wrapper = await mountView()

    expect(wrapper.findAll('.pending-group')).toHaveLength(0)
    expect(wrapper.find('.pending-detail').exists()).toBe(true)
    expect(wrapper.find('.pending-empty').exists()).toBe(true)
    expect(mocks.getAllTaskSubmissions).not.toHaveBeenCalled()
  })

  it('提交自带 AI 建议时开窗即展示参考分数与点评，AI 润色回填评语', async () => {
    mocks.getPendingGradingSummary.mockResolvedValue(envelope(summary))
    mocks.getAllTaskSubmissions.mockImplementation((taskId: number) => {
      if (taskId !== 7010009) return Promise.resolve(submissions[taskId] || [])
      return Promise.resolve([
        {
          id: 1,
          taskId: 7010009,
          studentId: 11,
          studentName: '张三',
          status: 'SUBMITTED',
          submittedAt: '2026-12-01T10:00:00',
          content: '张三的作答',
          attemptNumber: 1,
          aiFeedback: '论证完整，缺少边界讨论。',
          submissionData: JSON.stringify({ aiSuggestedScore: 82, aiSuggestions: '补充边界条件' }),
        },
      ])
    })
    const wrapper = await mountView()

    // 无需先点「AI 预批」：自动生成的建议直接展示
    const ai = wrapper.find('.pending-ai')
    expect(ai.text()).toContain('参考分数 82 分')
    expect(ai.text()).toContain('论证完整，缺少边界讨论。')
    expect(ai.text()).toContain('补充边界条件')

    const textarea = wrapper.find('.pending-feedback textarea')
    await textarea.setValue('写得还行吧，就是有点问题')
    const polishBtn = wrapper.findAll('button').find((node) => node.text().includes('AI 润色'))
    expect(polishBtn).toBeTruthy()
    await polishBtn!.trigger('click')
    await flushPromises()

    expect(mocks.polishFeedback).toHaveBeenCalledWith('写得还行吧，就是有点问题')
    expect((wrapper.find('.pending-feedback textarea').element as HTMLTextAreaElement).value).toBe(
      '润色后的评语',
    )
  })
})
