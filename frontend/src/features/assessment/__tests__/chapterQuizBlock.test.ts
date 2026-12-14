import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const chapterApi = vi.hoisted(() => ({
  getChapterQuiz: vi.fn(),
  getChapterQuizAttempt: vi.fn(),
  submitChapterQuiz: vi.fn(),
}))
vi.mock('@/features/course/api/chapter', () => ({ default: chapterApi }))

const qaStream = vi.hoisted(() => vi.fn())
vi.mock('@/features/ai/api/ai', () => ({ qaStream }))

const toast = vi.hoisted(() => vi.fn())
vi.mock('../../../design/composables/ui', () => ({ useUi: () => ({ toast }) }))

import ChapterQuizBlock from '../../learning/views/ChapterQuizBlock.vue'

const item = {
  id: 5,
  chapterId: 1,
  courseId: 1,
  itemType: 'QUIZ',
  title: '章节测验',
  orderIndex: 0,
  isTaskPoint: true,
  isPublished: true,
  completed: false,
  requiredValue: null,
  maxAttempts: 0,
  timeLimit: 1,
  content: '',
  resourceId: null,
  fileName: null,
  fileType: null,
}

function quizPayload(overrides: Record<string, unknown> = {}) {
  return {
    data: {
      fullScore: 10,
      questions: [
        {
          id: 101,
          available: true,
          quizType: 'SINGLE',
          content: 'TCP 属于哪一层？',
          options: ['应用层', '传输层'],
          score: 10,
        },
      ],
      attempts: [],
      canRetake: true,
      timeLimit: 1,
      ...overrides,
    },
  }
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.useRealTimers()
  chapterApi.getChapterQuiz.mockResolvedValue(quizPayload())
  chapterApi.submitChapterQuiz.mockResolvedValue({ data: { attempt: { id: 1 } } })
})

describe('章节测验限时', () => {
  it('限时测验展示倒计时，到点自动交卷', async () => {
    vi.useFakeTimers()
    const wrapper = mount(ChapterQuizBlock, {
      props: { courseId: 1, item: item as never, role: 'student' },
    })
    await flushPromises()

    const start = wrapper.findAll('button').find((node) => node.text() === '开始作答')!
    await start.trigger('click')
    expect(wrapper.text()).toContain('剩余 01:00')

    await vi.advanceTimersByTimeAsync(60_000)
    await flushPromises()

    expect(chapterApi.submitChapterQuiz).toHaveBeenCalledWith(1, 5, {
      answers: {},
      timeSpent: 60,
    })
    expect(toast).toHaveBeenCalledWith('已到限时，自动交卷', 'ok')
    vi.useRealTimers()
    wrapper.unmount()
  })

  it('不限时（timeLimit=0）不显示倒计时', async () => {
    chapterApi.getChapterQuiz.mockResolvedValue(quizPayload({ timeLimit: 0 }))
    const wrapper = mount(ChapterQuizBlock, {
      props: { courseId: 1, item: item as never, role: 'student' },
    })
    await flushPromises()

    const start = wrapper.findAll('button').find((node) => node.text() === '开始作答')!
    await start.trigger('click')
    expect(wrapper.text()).not.toContain('剩余')
    wrapper.unmount()
  })
})
