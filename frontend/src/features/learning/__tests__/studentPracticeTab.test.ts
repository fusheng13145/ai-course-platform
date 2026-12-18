import { describe, expect, it, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'

const courseApi = vi.hoisted(() => ({ getCourseById: vi.fn() }))
const questionApi = vi.hoisted(() => ({
  getPracticeQuestions: vi.fn(),
  checkPracticeAnswer: vi.fn(),
}))

vi.mock('@/features/course/api/course', () => courseApi)
vi.mock('@/features/assessment/api/question', () => questionApi)

import StudentPracticeTab from '../../course/views/tabs/StudentPracticeTab.vue'

const COURSE_ID = 4007
const ARP_POINT_ID = 7100045

function mountTab(pointId?: number) {
  return mount(StudentPracticeTab, { props: { courseId: COURSE_ID, pointId } })
}

beforeEach(() => {
  vi.clearAllMocks()
  courseApi.getCourseById.mockResolvedValue({ code: 200, data: { questionPracticeEnabled: true } })
  questionApi.getPracticeQuestions.mockResolvedValue({
    code: 200,
    data: { list: [], total: 0 },
  })
})

describe('StudentPracticeTab', () => {
  it('教师未开放时显示空态且不请求题库', async () => {
    courseApi.getCourseById.mockResolvedValue({
      code: 200,
      data: { questionPracticeEnabled: false },
    })
    const wrapper = mountTab()
    await flushPromises()

    expect(wrapper.text()).toContain('教师尚未开放本课程题库刷题')
    expect(questionApi.getPracticeQuestions).not.toHaveBeenCalled()
  })

  it('开放后加载题目、不含答案，提交后才显示判分与解析', async () => {
    questionApi.getPracticeQuestions.mockResolvedValue({
      code: 200,
      data: {
        list: [
          {
            id: 1,
            courseId: COURSE_ID,
            type: 'SINGLE_CHOICE',
            content: 'TCP 属于哪一层？',
            options: ['应用层', '传输层'],
            knowledgePoints: ['TCP/IP'],
          },
        ],
        total: 1,
      },
    })
    questionApi.checkPracticeAnswer.mockResolvedValue({
      code: 200,
      data: { questionId: 1, correct: true, correctAnswer: 'B', explanation: 'TCP 是传输层协议。' },
    })

    const wrapper = mountTab()
    await flushPromises()

    expect(wrapper.text()).toContain('TCP 属于哪一层？')
    expect(wrapper.text()).not.toContain('正确答案')

    const options = wrapper.findAll('.practice-option')
    await options[1].trigger('click')
    const submit = wrapper.findAll('button').find((node) => node.text().includes('提交答案'))
    expect(submit).toBeTruthy()
    await submit!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('回答正确')
    expect(wrapper.text()).toContain('正确答案：B')
    expect(wrapper.text()).toContain('TCP 是传输层协议。')
  })

  it('知识点专项练习按 ARP 节点取题，提交判分后展示最新掌握度', async () => {
    questionApi.getPracticeQuestions.mockResolvedValue({
      code: 200,
      data: {
        list: [
          {
            id: 47180001,
            courseId: COURSE_ID,
            type: 'SINGLE_CHOICE',
            content: 'ARP 协议在同一局域网内的主要作用是什么？',
            options: ['把 IP 地址解析为 MAC 地址', '把域名解析为 IP 地址'],
            knowledgePoints: ['4.2.4 地址解析协议ARP'],
          },
        ],
        total: 1,
      },
    })
    questionApi.checkPracticeAnswer.mockResolvedValue({
      code: 200,
      data: {
        questionId: 47180001,
        correct: true,
        correctAnswer: 'A',
        explanation: 'ARP 负责解析局域网内的 IP 地址与 MAC 地址映射。',
        knowledgePointId: ARP_POINT_ID,
        mastery: {
          score: 67,
          level: '合格',
          answered: true,
          note: '基于 2 道作答',
        },
      },
    })

    const wrapper = mountTab(ARP_POINT_ID)
    await flushPromises()

    expect(wrapper.text()).toContain('知识点专项练习')
    expect(questionApi.getPracticeQuestions).toHaveBeenCalledWith({
      courseId: COURSE_ID,
      knowledgePointId: ARP_POINT_ID,
      page: 1,
      size: 10,
    })

    await wrapper.findAll('.practice-option')[0].trigger('click')
    const submit = wrapper.findAll('button').find((node) => node.text().includes('提交答案'))
    await submit!.trigger('click')
    await flushPromises()

    expect(questionApi.checkPracticeAnswer).toHaveBeenCalledWith({
      questionId: 47180001,
      answer: 'A',
      knowledgePointId: ARP_POINT_ID,
    })
    expect(wrapper.text()).toContain('本次作答后的掌握度：67 分 · 合格')
  })

  it('提交后展示再测前后掌握度变化：40 分 → 70 分提升 30 分', async () => {
    questionApi.getPracticeQuestions.mockResolvedValue({
      code: 200,
      data: {
        list: [
          {
            id: 47180001,
            courseId: COURSE_ID,
            type: 'SINGLE_CHOICE',
            content: 'ARP 的作用是什么？',
            options: ['解析 IP 与 MAC', '解析域名'],
            knowledgePoints: ['4.2.4 地址解析协议ARP'],
          },
        ],
        total: 1,
      },
    })
    questionApi.checkPracticeAnswer.mockResolvedValue({
      code: 200,
      data: {
        questionId: 47180001,
        correct: true,
        correctAnswer: 'A',
        knowledgePointId: ARP_POINT_ID,
        previousMastery: { score: 40, level: '待巩固', answered: true },
        mastery: { score: 70, level: '良好', answered: true },
        masteryDelta: 30,
        retestOutcome: 'IMPROVED',
      },
    })

    const wrapper = mountTab(ARP_POINT_ID)
    await flushPromises()
    await wrapper.findAll('.practice-option')[0].trigger('click')
    await wrapper
      .findAll('button')
      .find((node) => node.text().includes('提交答案'))!
      .trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('再测：40 分 → 70 分（提升 30 分）')
  })

  it('知识点没有匹配题目时显示专项空态，不误报整门课程无题', async () => {
    const wrapper = mountTab(ARP_POINT_ID)
    await flushPromises()

    expect(wrapper.text()).toContain('当前知识点暂无可练习题目')
    expect(wrapper.text()).not.toContain('本课程题库暂无启用题目')
  })

  it('切换知识点时从第 1 页重新请求并清空上一知识点的作答状态', async () => {
    questionApi.getPracticeQuestions.mockResolvedValue({
      code: 200,
      data: {
        list: [
          {
            id: 47180001,
            courseId: COURSE_ID,
            type: 'SINGLE_CHOICE',
            content: 'ARP 的作用是什么？',
            options: ['解析 IP 与 MAC', '解析域名'],
          },
        ],
        total: 1,
      },
    })
    const wrapper = mountTab(ARP_POINT_ID)
    await flushPromises()
    await wrapper.findAll('.practice-option')[0].trigger('click')

    await wrapper.setProps({ pointId: 7100046 })
    await flushPromises()

    expect(questionApi.getPracticeQuestions).toHaveBeenLastCalledWith({
      courseId: COURSE_ID,
      knowledgePointId: 7100046,
      page: 1,
      size: 10,
    })
    expect(wrapper.find('.practice-option.is-selected').exists()).toBe(false)
  })
})
