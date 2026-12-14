import { describe, expect, it, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'

const studentApi = vi.hoisted(() => ({ getAssignmentDetail: vi.fn() }))
vi.mock('@/features/assessment/api/student', () => ({ ...studentApi, default: studentApi }))

const submissionApi = vi.hoisted(() => ({
  submitTask: vi.fn(),
  getAllMySubmissions: vi.fn(),
  saveDraft: vi.fn(),
}))
vi.mock('@/features/assessment/api/submission', () => ({ default: submissionApi }))

const commonApi = vi.hoisted(() => ({ uploadFile: vi.fn() }))
vi.mock('@/shared/api/common', () => ({ default: commonApi }))

const taskApi = vi.hoisted(() => ({ getTaskQuestions: vi.fn() }))
vi.mock('@/features/assessment/api/task', () => ({ default: taskApi }))

const toast = vi.hoisted(() => vi.fn())
vi.mock('../../../design/composables/ui', () => ({ useUi: () => ({ toast }) }))

const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({
  useRoute: () => ({ params: { taskId: '9001' } }),
  useRouter: () => ({ push }),
}))

import AssignmentView from '../views/AssignmentView.vue'

function assignment(overrides: Record<string, unknown> = {}) {
  return {
    id: 9001,
    title: '实验一报告',
    description: '提交实验报告',
    requirements: '不少于 500 字',
    dueDate: '2099-01-01T00:00:00',
    maxScore: 100,
    isPublished: true,
    courseId: 4007,
    ...overrides,
  }
}

function detailResponse(submission: Record<string, unknown> | null, overrides = {}) {
  return { data: { assignment: assignment(overrides), submission } }
}

beforeEach(() => {
  vi.clearAllMocks()
  submissionApi.submitTask.mockResolvedValue({ data: {} })
  submissionApi.getAllMySubmissions.mockResolvedValue([])
  submissionApi.saveDraft.mockResolvedValue({ data: { id: 1, status: 'DRAFT' } })
  commonApi.uploadFile.mockResolvedValue({ data: { url: '/uploads/a.pdf' } })
  // 默认纯文本作业：取题返回空数组
  taskApi.getTaskQuestions.mockResolvedValue({ data: [] })
})

describe('沉浸式作业页', () => {
  it('加载详情：展示要求、得分与教师评语，并预填上次作答', async () => {
    studentApi.getAssignmentDetail.mockResolvedValue(
      detailResponse({
        id: 5600,
        status: 'GRADED',
        score: 88,
        maxScore: 100,
        feedback: '报告完整',
        content: '第一次作答',
        attemptNumber: 1,
        submittedAt: '2026-11-20T10:00:00',
      }),
    )

    const wrapper = mount(AssignmentView)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('实验一报告')
    expect(text).toContain('提交实验报告')
    expect(text).toContain('88')
    expect(text).toContain('报告完整')
    expect(text).toContain('已提交 1 次，可继续重新提交')
    const textarea = wrapper.find('textarea').element as HTMLTextAreaElement
    expect(textarea.value).toBe('第一次作答')
    expect(wrapper.findAll('button').some((b) => b.text().includes('重新提交作业'))).toBe(true)
    wrapper.unmount()
  })

  it('重新提交走真实接口：POST /submissions 的 { content, fileUrls }', async () => {
    studentApi.getAssignmentDetail.mockResolvedValue(detailResponse(null))

    const wrapper = mount(AssignmentView)
    await flushPromises()

    await wrapper.find('textarea').setValue('新的作答')
    const submitBtn = wrapper.findAll('button').find((b) => b.text().includes('提交作业'))
    expect(submitBtn).toBeTruthy()
    await submitBtn?.trigger('click')
    await flushPromises()

    expect(submissionApi.submitTask).toHaveBeenCalledWith(9001, {
      content: '新的作答',
      fileUrls: [],
    })
    expect(toast).toHaveBeenCalledWith('提交成功，等待教师批改', 'ok')
    wrapper.unmount()
  })

  it('未到开始时间时不渲染作答表单并提示开始时间', async () => {
    studentApi.getAssignmentDetail.mockResolvedValue(
      detailResponse(null, { startDate: '2099-01-01T00:00:00' }),
    )

    const wrapper = mount(AssignmentView)
    await flushPromises()

    expect(wrapper.text()).toContain('当前不可作答')
    expect(wrapper.find('textarea').exists()).toBe(false)
    wrapper.unmount()
  })

  it('题目化作业：草稿里的按题作答刷新后回填', async () => {
    taskApi.getTaskQuestions.mockResolvedValue({
      data: [
        {
          questionId: 101,
          type: 'SINGLE_CHOICE',
          content: 'TCP 属于哪一层',
          options: '["A. 应用层","B. 传输层"]',
          score: 10,
          subjective: false,
        },
      ],
    })
    studentApi.getAssignmentDetail.mockResolvedValue(detailResponse(null))
    submissionApi.getAllMySubmissions.mockResolvedValue([
      {
        id: 1,
        taskId: 9001,
        status: 'DRAFT',
        content: '',
        submissionData: JSON.stringify({ answers: { 101: 'B' } }),
      },
    ])

    const wrapper = mount(AssignmentView)
    await flushPromises()

    expect(wrapper.find('button.q-option.is-picked').text()).toContain('传输层')
    wrapper.unmount()
  })

  it('题目化作业：答题卡按已作答高亮并统计进度', async () => {
    taskApi.getTaskQuestions.mockResolvedValue({
      data: [
        {
          questionId: 101,
          type: 'SINGLE_CHOICE',
          content: 'TCP 属于哪一层',
          options: '["A. 应用层","B. 传输层"]',
          score: 10,
          subjective: false,
        },
        {
          questionId: 102,
          type: 'ESSAY',
          content: '简述三次握手',
          options: null,
          score: 20,
          subjective: true,
        },
      ],
    })
    studentApi.getAssignmentDetail.mockResolvedValue(detailResponse(null))

    const wrapper = mount(AssignmentView)
    await flushPromises()

    expect(wrapper.find('.q-card-head').text()).toContain('0 / 2')
    await wrapper.findAll('button.q-option')[1].trigger('click')
    expect(wrapper.find('.q-card-head').text()).toContain('1 / 2')
    expect(wrapper.findAll('.q-card-dot.is-done')).toHaveLength(1)
    wrapper.unmount()
  })

  it('达到 maxSubmissions 上限后不渲染表单并说明原因', async () => {
    studentApi.getAssignmentDetail.mockResolvedValue(
      detailResponse(
        { id: 5601, status: 'SUBMITTED', attemptNumber: 1, content: '已交' },
        { maxSubmissions: 1 },
      ),
    )

    const wrapper = mount(AssignmentView)
    await flushPromises()

    expect(wrapper.text()).toContain('已达到最大提交次数（1 次）')
    expect(wrapper.find('textarea').exists()).toBe(false)
    wrapper.unmount()
  })

  it('提交失败保留填写内容并提示重试', async () => {
    studentApi.getAssignmentDetail.mockResolvedValue(detailResponse(null))
    submissionApi.submitTask.mockRejectedValueOnce(new Error('502'))

    const wrapper = mount(AssignmentView)
    await flushPromises()

    await wrapper.find('textarea').setValue('别丢这段')
    await wrapper
      .findAll('button')
      .find((b) => b.text().includes('提交作业'))
      ?.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('提交失败')
    const textarea = wrapper.find('textarea').element as HTMLTextAreaElement
    expect(textarea.value).toBe('别丢这段')
    wrapper.unmount()
  })

  it('有草稿时回填内容并提示，但不算已提交', async () => {
    studentApi.getAssignmentDetail.mockResolvedValue(detailResponse(null))
    submissionApi.getAllMySubmissions.mockResolvedValue([
      { id: 1, taskId: 9001, status: 'DRAFT', content: '草稿内容' },
    ])

    const wrapper = mount(AssignmentView)
    await flushPromises()

    const textarea = wrapper.find('textarea').element as HTMLTextAreaElement
    expect(textarea.value).toBe('草稿内容')
    expect(wrapper.text()).toContain('已有草稿')
    // 草稿不是正式提交：按钮仍为「提交作业」，也不显示「已提交 N 次」
    expect(wrapper.findAll('button').some((b) => b.text().includes('提交作业'))).toBe(true)
    expect(wrapper.text()).not.toContain('已提交 1 次')
    wrapper.unmount()
  })

  it('已退回：展示自动打回的退回原因，并保留教师评语', async () => {
    studentApi.getAssignmentDetail.mockResolvedValue(
      detailResponse({
        id: 5601,
        status: 'RETURNED',
        score: 50,
        maxScore: 100,
        feedback: '思路还需补充',
        submissionData: JSON.stringify({
          returnReason: '未达到及格分 60，已自动退回重做',
          autoReturned: 'true',
        }),
        content: '第一次作答',
        attemptNumber: 1,
        submittedAt: '2026-12-07T10:00:00',
      }),
    )

    const wrapper = mount(AssignmentView)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('已退回')
    expect(text).toContain('未达到及格分 60，已自动退回重做')
    expect(text).toContain('思路还需补充')
    wrapper.unmount()
  })

  it('保存草稿走 /submissions/draft 并提示已保存', async () => {
    studentApi.getAssignmentDetail.mockResolvedValue(detailResponse(null))

    const wrapper = mount(AssignmentView)
    await flushPromises()

    await wrapper.find('textarea').setValue('写到一半')
    const draftBtn = wrapper.findAll('button').find((b) => b.text().includes('保存草稿'))
    expect(draftBtn).toBeTruthy()
    await draftBtn?.trigger('click')
    await flushPromises()

    expect(submissionApi.saveDraft).toHaveBeenCalledWith(9001, {
      content: '写到一半',
      fileUrls: [],
    })
    expect(toast).toHaveBeenCalledWith('草稿已保存', 'ok')
    wrapper.unmount()
  })

  it('题目化作业：按题作答并带 answers 提交，客观题即时判分回显', async () => {
    taskApi.getTaskQuestions.mockResolvedValue({
      data: [
        {
          questionId: 101,
          type: 'SINGLE_CHOICE',
          content: 'TCP 属于哪一层',
          options: '["A. 应用层","B. 传输层"]',
          score: 10,
          knowledgePoints: '["传输层"]',
          subjective: false,
        },
        {
          questionId: 102,
          type: 'ESSAY',
          content: '简述三次握手',
          options: null,
          score: 20,
          knowledgePoints: null,
          subjective: true,
        },
      ],
    })
    studentApi.getAssignmentDetail.mockResolvedValue(detailResponse(null))

    const wrapper = mount(AssignmentView)
    await flushPromises()

    expect(wrapper.text()).toContain('TCP 属于哪一层')
    // 单选：点选项即选中
    const optionButtons = wrapper.findAll('button.q-option')
    expect(optionButtons).toHaveLength(2)
    await optionButtons[1].trigger('click')
    // 简答：独立文本框
    await wrapper.find('textarea.q-essay').setValue('握手三次')

    const submitBtn = wrapper.findAll('button').find((b) => b.text().includes('提交作业'))
    await submitBtn?.trigger('click')
    await flushPromises()

    expect(submissionApi.submitTask).toHaveBeenCalledWith(9001, {
      content: '',
      fileUrls: [],
      answers: { 101: 'B', 102: '握手三次' },
    })
    wrapper.unmount()
  })

  it('题目化作业：已判分时展示对错、正确答案、解析与课程图谱入口', async () => {
    taskApi.getTaskQuestions.mockResolvedValue({
      data: [
        {
          questionId: 101,
          type: 'SINGLE_CHOICE',
          content: 'TCP 属于哪一层',
          options: '["A. 应用层","B. 传输层"]',
          score: 10,
          knowledgePoints: '["传输层"]',
          subjective: false,
        },
      ],
    })
    studentApi.getAssignmentDetail.mockResolvedValue(
      detailResponse({
        id: 5602,
        status: 'GRADED',
        score: 0,
        maxScore: 10,
        attemptNumber: 1,
        submissionData: JSON.stringify({
          answers: { 101: 'A' },
          questionGrade: {
            rows: [
              {
                questionId: 101,
                studentAnswer: 'A',
                subjective: false,
                graded: true,
                correct: false,
                score: 0,
                fullScore: 10,
                correctAnswer: 'B',
                explanation: 'TCP 是传输层协议',
                knowledgePoints: '["传输层"]',
              },
            ],
            objectiveScore: 0,
            fullScore: 10,
            correct: 0,
            objectiveCount: 1,
            autoFinalized: true,
          },
        }),
      }),
    )

    const wrapper = mount(AssignmentView)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('已自动判分')
    expect(text).toContain('✗ 答错')
    expect(text).toContain('正确答案')
    expect(text).toContain('TCP 是传输层协议')
    expect(text).toContain('传输层')
    expect(wrapper.find('a.q-graph-link').attributes('href')).toBe('/student/courses/4007/graph')
    wrapper.unmount()
  })

  it('逾期且教师未开放逾期提交时不渲染作答表单', async () => {
    studentApi.getAssignmentDetail.mockResolvedValue(
      detailResponse(null, { dueDate: '2020-01-01T00:00:00', allowLate: false }),
    )

    const wrapper = mount(AssignmentView)
    await flushPromises()

    expect(wrapper.text()).toContain('已过截止时间，且该作业未开放逾期提交')
    expect(wrapper.find('textarea').exists()).toBe(false)
    expect(wrapper.findAll('button').some((b) => b.text().includes('提交作业'))).toBe(false)
    wrapper.unmount()
  })

  it('提交格式要求 PDF 时纯文本提交被前端拦下，不发请求', async () => {
    studentApi.getAssignmentDetail.mockResolvedValue(
      detailResponse(null, { submissionFormat: 'PDF,DOCX' }),
    )

    const wrapper = mount(AssignmentView)
    await flushPromises()

    await wrapper.find('textarea').setValue('只有文字')
    await wrapper
      .findAll('button')
      .find((b) => b.text().includes('提交作业'))
      ?.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('提交格式不符合要求')
    expect(submissionApi.submitTask).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})
