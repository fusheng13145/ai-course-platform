import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const mocks = vi.hoisted(() => ({
  getStudentSignIns: vi.fn(),
  getStudentVotes: vi.fn(),
  getStudentRushes: vi.fn(),
  getStudentQuizzes: vi.fn(),
  submitQuiz: vi.fn(),
  signIn: vi.fn(),
  castVote: vi.fn(),
  buzzRush: vi.fn(),
  getVoteResult: vi.fn(),
  toast: vi.fn(),
}))

vi.mock('@/features/communication/api/interaction', () => ({
  default: {
    getStudentSignIns: mocks.getStudentSignIns,
    getStudentVotes: mocks.getStudentVotes,
    getStudentRushes: mocks.getStudentRushes,
    getStudentQuizzes: mocks.getStudentQuizzes,
    submitQuiz: mocks.submitQuiz,
    signIn: mocks.signIn,
    castVote: mocks.castVote,
    buzzRush: mocks.buzzRush,
    getVoteResult: mocks.getVoteResult,
  },
}))

vi.mock('@/design/composables/ui', () => ({
  useUi: () => ({
    toast: mocks.toast,
    auth: { user: { id: 5 } },
  }),
}))

import ClassroomActivitiesTab from '../views/tabs/ClassroomActivitiesTab.vue'

const signIns = [
  {
    id: 1,
    title: '第 3 章签到',
    type: 'NORMAL',
    status: 'ONGOING',
    signed: false,
    startedAt: '2026-12-06T10:00:00',
  },
]

const votes = [
  {
    id: 2,
    title: '随堂投票',
    voteMode: 'SINGLE_CHOICE',
    options: JSON.stringify([
      { id: 'a', text: '选项 A' },
      { id: 'b', text: '选项 B' },
    ]),
    status: 'ONGOING',
  },
  {
    id: 3,
    title: '已结束投票',
    voteMode: 'SINGLE_CHOICE',
    options: JSON.stringify([{ id: 'a', text: '甲' }]),
    status: 'CLOSED',
  },
]

const rushes = [
  {
    id: 4,
    question: 'TCP 第二次握手的标志位？',
    status: 'OPEN',
    winnerId: null,
    createdAt: '2026-12-06T10:10:00',
  },
]

const quizzes = [
  {
    id: 5,
    courseId: 9,
    title: '第 4 章随堂练习',
    status: 'OPEN',
    questionCount: 1,
    timeLimitSeconds: 300,
    startedAt: '2026-12-12T10:00:00',
    submitted: false,
    accepting: true,
    questions: [
      {
        id: 101,
        type: 'SINGLE_CHOICE',
        content: 'TCP 第二次握手的标志位？',
        options: ['A. SYN', 'B. SYN+ACK'],
        score: 5,
      },
    ],
  },
]

beforeEach(() => {
  vi.clearAllMocks()
  mocks.getStudentSignIns.mockResolvedValue({ data: signIns })
  mocks.getStudentVotes.mockResolvedValue({ data: votes })
  mocks.getStudentRushes.mockResolvedValue({ data: rushes })
  mocks.getStudentQuizzes.mockResolvedValue({ data: quizzes })
  mocks.submitQuiz.mockResolvedValue({ data: { score: 5, percentage: 100 } })
  mocks.signIn.mockResolvedValue({ data: {} })
  mocks.castVote.mockResolvedValue({ data: {} })
  mocks.buzzRush.mockResolvedValue({ data: { winnerId: 5, winnerName: '张三' } })
  mocks.getVoteResult.mockResolvedValue({ data: { total: 2, counts: { a: 2 } } })
})

describe('ClassroomActivitiesTab', () => {
  it('展示进行中签到并可一键签到', async () => {
    const wrapper = mount(ClassroomActivitiesTab, { props: { courseId: 9 } })
    await flushPromises()

    expect(wrapper.text()).toContain('第 3 章签到')
    expect(wrapper.text()).toContain('进行中')

    const signButton = wrapper.findAll('button').find((node) => node.text() === '签到')
    expect(signButton).toBeTruthy()
    await signButton!.trigger('click')
    await flushPromises()

    expect(mocks.signIn).toHaveBeenCalledWith(1, {})
    expect(mocks.toast).toHaveBeenCalledWith('签到成功', 'ok')
  })

  it('选择选项后提交单选投票', async () => {
    const wrapper = mount(ClassroomActivitiesTab, { props: { courseId: 9 } })
    await flushPromises()

    const radio = wrapper.findAll('input[type="radio"]')[1]
    await radio.setValue()
    const voteButton = wrapper.findAll('button').find((node) => node.text() === '投票')
    await voteButton!.trigger('click')
    await flushPromises()

    expect(mocks.castVote).toHaveBeenCalledWith(2, { choice: 'b' })
    expect(mocks.toast).toHaveBeenCalledWith('投票成功', 'ok')
  })

  it('已结束投票展示结果条', async () => {
    const wrapper = mount(ClassroomActivitiesTab, { props: { courseId: 9 } })
    await flushPromises()

    expect(mocks.getVoteResult).toHaveBeenCalledWith(3)
    expect(wrapper.text()).toContain('共 2 票')
  })

  it('抢答成功后提示本人抢到', async () => {
    const wrapper = mount(ClassroomActivitiesTab, { props: { courseId: 9 } })
    await flushPromises()

    expect(wrapper.text()).toContain('TCP 第二次握手的标志位？')
    const buzzButton = wrapper.findAll('button').find((node) => node.text() === '抢答')
    await buzzButton!.trigger('click')
    await flushPromises()

    expect(mocks.buzzRush).toHaveBeenCalledWith(4)
    expect(mocks.toast).toHaveBeenCalledWith('抢答成功', 'ok')
  })

  it('随堂练习展示题面并可交卷', async () => {
    const wrapper = mount(ClassroomActivitiesTab, { props: { courseId: 9 } })
    await flushPromises()

    expect(wrapper.text()).toContain('第 4 章随堂练习')
    expect(wrapper.text()).toContain('限时 5 分钟')
    const option = wrapper.find('.quiz-question input[value="B"]')
    expect(option.exists()).toBe(true)
    await option.setValue()

    const submit = wrapper.findAll('button').find((node) => node.text() === '交卷')
    await submit!.trigger('click')
    await flushPromises()

    expect(mocks.submitQuiz).toHaveBeenCalledWith(
      5,
      expect.objectContaining({ answers: { 101: 'B' } }),
    )
    expect(mocks.toast).toHaveBeenCalledWith('已交卷：5 分', 'ok')
  })

  it('已提交随堂练习展示得分与正确答案', async () => {
    mocks.getStudentQuizzes.mockResolvedValue({
      data: [
        {
          ...quizzes[0],
          status: 'CLOSED',
          submitted: true,
          accepting: false,
          myScore: 5,
          myFullScore: 10,
          questions: [
            {
              ...quizzes[0].questions[0],
              studentAnswer: 'A',
              correct: false,
              correctAnswer: 'B',
            },
          ],
        },
      ],
    })
    const wrapper = mount(ClassroomActivitiesTab, { props: { courseId: 9 } })
    await flushPromises()

    expect(wrapper.text()).toContain('5/10 分')
    expect(wrapper.text()).toContain('正确答案 B')
  })
})
