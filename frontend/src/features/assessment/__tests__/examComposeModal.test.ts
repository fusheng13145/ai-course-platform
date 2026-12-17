import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const examApi = vi.hoisted(() => ({ autoComposeExamPaper: vi.fn() }))
vi.mock('@/features/assessment/api/exam', () => examApi)
const chapterApi = vi.hoisted(() => ({ getChapters: vi.fn() }))
vi.mock('@/features/course/api/chapter', () => chapterApi)
const toast = vi.hoisted(() => vi.fn())
vi.mock('../../../design/composables/ui', () => ({ useUi: () => ({ toast }) }))

import ExamComposeModal from '../views/ExamComposeModal.vue'

const stubs = {
  Modal: {
    props: ['open', 'title'],
    emits: ['update:open'],
    template: '<div v-if="open" class="modal-stub"><slot /><slot name="footer" /></div>',
  },
}

beforeEach(() => {
  vi.clearAllMocks()
  examApi.autoComposeExamPaper.mockResolvedValue({ code: 200, message: 'ok', data: { id: 30 } })
  chapterApi.getChapters.mockResolvedValue({
    code: 200,
    message: 'ok',
    data: [{ id: 7, title: '网络层' }],
  })
})

describe('智能组卷弹窗', () => {
  it('整门课程组卷下发题型规则与默认时长', async () => {
    const wrapper = mount(ExamComposeModal, {
      props: { open: true, courseId: 1 },
      global: { stubs },
    })
    await flushPromises()

    await wrapper.find('.modal-stub').findAll('button').at(-1)!.trigger('click')
    await flushPromises()

    expect(examApi.autoComposeExamPaper).toHaveBeenCalledWith(
      expect.objectContaining({
        courseId: 1,
        scope: 'COURSE',
        duration: 45,
        typeRules: { SINGLE_CHOICE: 10, MULTIPLE_CHOICE: 6, TRUE_FALSE: 4 },
      }),
    )
    expect(wrapper.emitted('created')).toBeTruthy()
  })

  it('按章节组卷必须选章节，选中后带 chapterId', async () => {
    const wrapper = mount(ExamComposeModal, {
      props: { open: true, courseId: 1 },
      global: { stubs },
    })
    await flushPromises()

    const selects = wrapper.findAll('select.input')
    await selects[0].setValue('CHAPTER')
    await flushPromises()

    await wrapper.find('.modal-stub').findAll('button').at(-1)!.trigger('click')
    expect(examApi.autoComposeExamPaper).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('选章节')

    await wrapper.findAll('select.input')[1].setValue('7')
    await wrapper.find('.modal-stub').findAll('button').at(-1)!.trigger('click')
    await flushPromises()

    expect(examApi.autoComposeExamPaper).toHaveBeenCalledWith(
      expect.objectContaining({ scope: 'CHAPTER', chapterId: 7 }),
    )
  })

  it('可选区分度阈值随组卷下发，越界拒绝提交', async () => {
    const wrapper = mount(ExamComposeModal, {
      props: { open: true, courseId: 1 },
      global: { stubs },
    })
    await flushPromises()

    const input = wrapper.find('input[inputmode="decimal"]')
    await input.setValue('0.3')
    await wrapper.find('.modal-stub').findAll('button').at(-1)!.trigger('click')
    await flushPromises()
    expect(examApi.autoComposeExamPaper).toHaveBeenCalledWith(
      expect.objectContaining({ minDiscrimination: 0.3 }),
    )

    examApi.autoComposeExamPaper.mockClear()
    const reopened = mount(ExamComposeModal, {
      props: { open: true, courseId: 1 },
      global: { stubs },
    })
    await flushPromises()
    await reopened.find('input[inputmode="decimal"]').setValue('2')
    await reopened.find('.modal-stub').findAll('button').at(-1)!.trigger('click')
    await flushPromises()
    expect(examApi.autoComposeExamPaper).not.toHaveBeenCalled()
    expect(reopened.text()).toContain('-1 到 1')
  })
})
