import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const mocks = vi.hoisted(() => ({
  push: vi.fn(),
  toast: vi.fn(),
  getPendingGradingSummary: vi.fn(),
}))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: mocks.push }),
}))

vi.mock('@/api/task', () => ({
  default: { getPendingGradingSummary: mocks.getPendingGradingSummary },
}))

vi.mock('../composables/ui', () => ({
  useUi: () => ({ toast: mocks.toast }),
}))

import PendingGradingView from '../views/teacher/PendingGradingView.vue'

const envelope = (data: unknown) => ({ code: 200, message: 'ok', data })

const rows = [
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
    dueDate: '2026-12-10T23:59:00',
    pendingCount: 3,
  },
  {
    courseId: 1,
    courseName: 'Python程序设计',
    taskId: 7010005,
    taskTitle: '第 4 周作业：列表与字典',
    taskType: '作业',
    dueDate: '2026-12-01T23:59:00',
    pendingCount: 1,
  },
]

async function mountView() {
  const wrapper = mount(PendingGradingView)
  await flushPromises()
  return wrapper
}

describe('待批阅汇总页', () => {
  beforeEach(() => {
    mocks.push.mockReset()
    mocks.toast.mockReset()
    mocks.getPendingGradingSummary.mockReset()
  })

  it('按课程分组，指标卡为待批份数、课程数、作业数', async () => {
    mocks.getPendingGradingSummary.mockResolvedValue(envelope(rows))
    const wrapper = await mountView()

    const groups = wrapper.findAll('.pending-group')
    expect(groups).toHaveLength(2)
    expect(groups[0].find('h2').text()).toBe('Python程序设计')
    expect(groups[0].findAll('.chip').at(-1)?.text()).toBe('3 份待批')
    expect(groups[0].findAll('.pending-row')).toHaveLength(2)
    expect(groups[1].find('h2').text()).toBe('机器学习基础')
    expect(groups[1].findAll('.pending-row')).toHaveLength(1)

    const values = wrapper.findAll('.stat-value').map((node) => node.text())
    expect(values).toEqual(['6份', '2门', '3个'])
  })

  it('点击作业行跳转到对应课程的批阅页并带上 taskId', async () => {
    mocks.getPendingGradingSummary.mockResolvedValue(envelope(rows))
    const wrapper = await mountView()

    await wrapper.findAll('.pending-row')[1].trigger('click')
    expect(mocks.push).toHaveBeenCalledWith({
      path: '/teacher/courses/1/grading',
      query: { taskId: '7010005' },
    })
  })

  it('接口失败时提示并落空态', async () => {
    mocks.getPendingGradingSummary.mockRejectedValue(new Error('500'))
    const wrapper = await mountView()

    expect(mocks.toast).toHaveBeenCalledWith('待批阅加载失败，请稍后重试', 'danger')
    expect(wrapper.findAll('.pending-group')).toHaveLength(0)
    expect(wrapper.text()).toContain('当前没有待批阅的提交')
  })

  it('返回空数组时不渲染分组', async () => {
    mocks.getPendingGradingSummary.mockResolvedValue(envelope([]))
    const wrapper = await mountView()

    expect(wrapper.findAll('.pending-group')).toHaveLength(0)
    expect(wrapper.text()).toContain('当前没有待批阅的提交')
  })
})
