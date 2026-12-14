import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const mocks = vi.hoisted(() => ({
  getAllExamPapers: vi.fn(),
  getMyExamSessions: vi.fn(),
  getExamReview: vi.fn(),
  push: vi.fn(),
}))

vi.mock('@/features/assessment/api/exam', () => ({
  default: {
    getAllExamPapers: mocks.getAllExamPapers,
    getMyExamSessions: mocks.getMyExamSessions,
    getExamReview: mocks.getExamReview,
  },
}))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: mocks.push }),
}))

vi.mock('@/shared/utils/logger', () => ({
  default: { error: vi.fn(), warn: vi.fn(), info: vi.fn() },
}))

import StudentExamsView from '../views/StudentExamsView.vue'

const DAY = 24 * 60 * 60 * 1000
const past = new Date(Date.now() - 3 * DAY).toISOString().slice(0, 19)
const pastEnd = new Date(Date.now() - 1 * DAY).toISOString().slice(0, 19)
const future = new Date(Date.now() + 7 * DAY).toISOString().slice(0, 19)
const futureEnd = new Date(Date.now() + 8 * DAY).toISOString().slice(0, 19)

const papers = [
  {
    id: 1,
    title: '计算机网络期中测验',
    courseId: 4178,
    courseName: '计算机网络',
    startTime: past,
    endTime: pastEnd,
    duration: 90,
    questionCount: 12,
    totalScore: 100,
    maxAttempts: 1,
  },
  {
    id: 2,
    title: '数据结构单元自测',
    courseId: 4001,
    courseName: '数据结构与算法',
    startTime: future,
    endTime: futureEnd,
    duration: 30,
    questionCount: 10,
    totalScore: 100,
    maxAttempts: 0,
  },
  {
    id: 3,
    title: '计算机网络实验测验',
    courseId: 4178,
    courseName: '计算机网络',
    startTime: past,
    endTime: futureEnd,
    duration: 60,
    questionCount: 8,
    totalScore: 50,
    maxAttempts: 2,
  },
]

const sessions = [
  {
    id: 11,
    examPaperId: 1,
    attemptNumber: 1,
    status: 'GRADED',
    totalScore: 85,
    percentage: 85,
    submitTime: past,
  },
  {
    id: 13,
    examPaperId: 3,
    attemptNumber: 1,
    status: 'STARTED',
    startTime: past,
  },
]

function kpiMap(wrapper: ReturnType<typeof mount>): Record<string, string> {
  const map: Record<string, string> = {}
  wrapper.findAll('.kpi').forEach((node) => {
    map[node.find('small').text()] = node.find('.v').text().replace(/\s+/g, '')
  })
  return map
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.getAllExamPapers.mockResolvedValue(papers)
  mocks.getMyExamSessions.mockResolvedValue({ code: 200, message: 'ok', data: sessions })
})

describe('学生考试中心', () => {
  it('按课程分组展示真实试卷与会话状态，KPI 由数据聚合', async () => {
    const wrapper = mount(StudentExamsView)
    await flushPromises()

    const kpis = kpiMap(wrapper)
    expect(kpis['待参加']).toBe('2场')
    expect(kpis['已完成']).toBe('1场')
    expect(kpis['平均得分率']).toBe('85%')
    expect(kpis['覆盖课程']).toBe('2门')

    const text = wrapper.text()
    expect(text).toContain('计算机网络')
    expect(text).toContain('数据结构与算法')
    expect(text).toContain('计算机网络期中测验')
    expect(text).toContain('85 分')
    expect(text).toContain('进行中')
    expect(text).toContain('未开始')
  })

  it('状态筛选与搜索只保留匹配行', async () => {
    const wrapper = mount(StudentExamsView)
    await flushPromises()

    const done = wrapper.findAll('.exams-filter').find((node) => node.text().startsWith('已完成'))!
    await done.trigger('click')
    expect(wrapper.findAll('.exams-row')).toHaveLength(1)
    expect(wrapper.text()).toContain('计算机网络期中测验')
    expect(wrapper.text()).not.toContain('数据结构单元自测')

    const pending = wrapper
      .findAll('.exams-filter')
      .find((node) => node.text().startsWith('待参加'))!
    await pending.trigger('click')
    expect(wrapper.findAll('.exams-row')).toHaveLength(2)

    await wrapper.find('input[type="search"]').setValue('数据结构')
    expect(wrapper.findAll('.exams-row')).toHaveLength(1)
    expect(wrapper.text()).toContain('数据结构单元自测')
  })

  it('进行中的考试进入沉浸式答题路由', async () => {
    const wrapper = mount(StudentExamsView)
    await flushPromises()

    const row = wrapper.findAll('.exams-row').find((node) => node.text().includes('实验测验'))!
    const action = row.find('button')
    expect(action.text()).toBe('继续作答')
    await action.trigger('click')
    expect(mocks.push).toHaveBeenCalledWith('/exam-room/3')
  })

  it('加载失败显示可重试错误态，而不是空态', async () => {
    mocks.getAllExamPapers.mockRejectedValue(new Error('500'))
    const wrapper = mount(StudentExamsView)
    await flushPromises()

    expect(wrapper.text()).toContain('考试列表加载失败')
    expect(wrapper.text()).not.toContain('当前没有考试安排')
  })

  it('教师关闭显示分数时分数列显示「待公布」而非 0 分', async () => {
    mocks.getMyExamSessions.mockResolvedValue({
      code: 200,
      message: 'ok',
      data: [
        {
          id: 11,
          examPaperId: 1,
          attemptNumber: 1,
          status: 'GRADED',
          totalScore: null,
          percentage: null,
          scoreVisible: false,
          reviewVisible: false,
          submitTime: past,
        },
      ],
    })
    const wrapper = mount(StudentExamsView)
    await flushPromises()

    const row = wrapper.findAll('.exams-row').find((node) => node.text().includes('期中测验'))!
    expect(row.find('.exams-score').text()).toBe('待公布')
    expect(wrapper.text()).not.toContain('85 分')
    // 未开放回顾时不出现「查看试卷」
    expect(row.text()).not.toContain('查看试卷')
  })

  it('教师开放回顾后可查看题目、本人作答与标准答案', async () => {
    mocks.getMyExamSessions.mockResolvedValue({
      code: 200,
      message: 'ok',
      data: [
        {
          id: 11,
          examPaperId: 1,
          attemptNumber: 1,
          status: 'GRADED',
          totalScore: 85,
          percentage: 85,
          scoreVisible: true,
          reviewVisible: true,
          submitTime: past,
        },
      ],
    })
    mocks.getExamReview.mockResolvedValue({
      code: 200,
      message: 'ok',
      data: [
        {
          questionId: 101,
          type: 'single',
          content: 'TCP 属于哪一层？',
          options: ['应用层', '传输层'],
          studentAnswer: 'A',
          correctAnswer: 'B',
          explanation: 'TCP 是传输层协议',
          score: 0,
          pendingReview: false,
        },
      ],
    })
    const wrapper = mount(StudentExamsView, { attachTo: document.body })
    await flushPromises()

    const row = wrapper.findAll('.exams-row').find((node) => node.text().includes('期中测验'))!
    const reviewBtn = row.findAll('button').find((node) => node.text() === '查看试卷')!
    await reviewBtn.trigger('click')
    await flushPromises()

    expect(mocks.getExamReview).toHaveBeenCalledWith(11)
    const modalText = document.body.textContent ?? ''
    expect(modalText).toContain('TCP 属于哪一层？')
    expect(modalText).toContain('我的答案：A')
    expect(modalText).toContain('正确答案：B')
    expect(modalText).toContain('解析：TCP 是传输层协议')
    wrapper.unmount()
    document.body.innerHTML = ''
  })
})
