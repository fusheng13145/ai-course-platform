import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  archiveExamPaper: vi.fn(),
  copyExam: vi.fn(),
  createExamPaper: vi.fn(),
  deleteExamPaper: vi.fn(),
  getAllExamPapers: vi.fn(),
  getExamQuestions: vi.fn(),
  getExamKnowledgeAnalysis: vi.fn(),
  getExamStatistics: vi.fn(),
  publishExam: vi.fn(),
  updateExamPaper: vi.fn(),
}))

vi.mock('@/features/assessment/api/exam', () => api)

const courseApi = vi.hoisted(() => ({ getAllMyCourses: vi.fn() }))
vi.mock('@/features/course/api/course', () => courseApi)

const toast = vi.hoisted(() => vi.fn())
vi.mock('../../../design/composables/ui', () => ({
  useUi: () => ({ toast }),
}))

import TeacherExamsView from '../views/TeacherExamsView.vue'

const stubs = {
  PageHead: { template: '<div><slot /><slot name="actions" /></div>' },
  Stat: { template: '<div />' },
  Icon: { template: '<i />' },
  PaperStats: { template: '<div />' },
  ExamComposeModal: { template: '<div class="compose-stub" />' },
  Modal: {
    props: ['open'],
    template: '<div v-if="open" class="modal-stub"><slot /><slot name="footer" /></div>',
  },
}

const PUBLISHED = {
  id: 8,
  title: '已发布卷',
  status: 'PUBLISHED',
  courseId: 1,
  duration: 30,
  totalScore: 100,
  questionCount: 2,
}
const DRAFT = {
  id: 9,
  title: '草稿卷',
  status: 'DRAFT',
  courseId: 1,
  duration: 30,
  totalScore: 100,
  questionCount: 2,
}

beforeEach(() => {
  vi.clearAllMocks()
  courseApi.getAllMyCourses.mockResolvedValue([{ id: 1, name: '课程一' }])
  api.getAllExamPapers.mockResolvedValue([PUBLISHED, DRAFT])
  api.archiveExamPaper.mockResolvedValue({ code: 200, message: 'ok', data: null })
})

describe('教师试卷库归档入口', () => {
  it('课程内考试页把在线监考作为子页签，默认试卷，切换后挂载监考', async () => {
    const wrapper = mount(TeacherExamsView, {
      props: { courseId: 1 },
      global: {
        stubs: {
          ...stubs,
          ProctorTab: { template: '<div class="proctor-stub" />' },
        },
      },
    })
    await flushPromises()

    expect(wrapper.findAll('[role="tab"]').map((tab) => tab.text())).toEqual(['试卷', '在线监考'])
    expect(wrapper.find('.proctor-stub').exists()).toBe(false)

    await wrapper.findAll('[role="tab"]')[1].trigger('click')
    expect(wrapper.find('.proctor-stub').exists()).toBe(true)
    wrapper.unmount()
  })

  it('仅已发布试卷显示归档，确认后调用归档端点并刷新', async () => {
    const wrapper = mount(TeacherExamsView, { global: { stubs } })
    await flushPromises()

    const archiveButtons = wrapper.findAll('button').filter((button) => button.text() === '归档')
    expect(archiveButtons).toHaveLength(1)

    await archiveButtons[0].trigger('click')
    const modal = wrapper.find('.modal-stub')
    expect(modal.exists()).toBe(true)
    expect(modal.text()).toContain('历史作答、成绩与监考记录全部保留')
    await modal.findAll('button').at(-1)!.trigger('click')
    await flushPromises()

    expect(api.archiveExamPaper).toHaveBeenCalledWith(8)
    expect(toast).toHaveBeenCalledWith('试卷已归档', 'ok')
    expect(api.getAllExamPapers).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })

  it('新建试卷时把成绩与回顾三开关随请求下发', async () => {
    api.createExamPaper.mockResolvedValue({ code: 200, message: 'ok', data: { id: 20 } })
    const wrapper = mount(TeacherExamsView, { global: { stubs } })
    await flushPromises()

    await wrapper
      .findAll('button')
      .find((button) => button.text() === '新建试卷')!
      .trigger('click')
    const modal = wrapper.find('.modal-stub')
    expect(modal.exists()).toBe(true)

    await modal.find('select.input').setValue('1')
    await modal.find('input.input').setValue('期中卷')
    const toggles = modal.findAll('input[type="checkbox"]')
    expect(toggles).toHaveLength(3)
    // 默认：显示分数开、正确答案关、允许回顾关
    expect((toggles[0].element as HTMLInputElement).checked).toBe(true)
    expect((toggles[1].element as HTMLInputElement).checked).toBe(false)
    expect((toggles[2].element as HTMLInputElement).checked).toBe(false)

    await toggles[2].setValue(true)
    await modal.findAll('button').at(-1)!.trigger('click')
    await flushPromises()

    expect(api.createExamPaper).toHaveBeenCalledWith(
      expect.objectContaining({ showScore: true, showCorrectAnswer: false, allowReview: true }),
    )
    wrapper.unmount()
  })

  it('试卷统计弹窗同时展示知识点回流，薄弱点有明确标记', async () => {
    api.getExamStatistics.mockResolvedValue({
      code: 200,
      message: 'ok',
      data: { submittedCount: 3 },
    })
    api.getExamKnowledgeAnalysis.mockResolvedValue({
      code: 200,
      message: 'ok',
      data: {
        gradedSessionCount: 3,
        unmappedQuestionCount: 1,
        knowledgePoints: [
          {
            knowledgePoint: '路由算法',
            questionCount: 2,
            attemptCount: 6,
            scoreRate: 42.5,
            weak: true,
          },
        ],
      },
    })
    const wrapper = mount(TeacherExamsView, { global: { stubs } })
    await flushPromises()

    await wrapper
      .findAll('button')
      .find((button) => button.text() === '统计')!
      .trigger('click')
    await flushPromises()

    const modal = wrapper.findAll('.modal-stub').at(-1)!
    expect(modal.text()).toContain('知识点回流')
    expect(modal.text()).toContain('已阅卷 3 份')
    expect(modal.text()).toContain('路由算法')
    expect(modal.text()).toContain('42.5%')
    expect(modal.text()).toContain('薄弱')
    expect(modal.text()).toContain('1 道题未标注知识点')
    wrapper.unmount()
  })
})
