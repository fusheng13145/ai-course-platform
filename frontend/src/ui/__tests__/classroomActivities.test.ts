import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const mocks = vi.hoisted(() => ({
  getStudentSignIns: vi.fn(),
  getStudentVotes: vi.fn(),
  getStudentRushes: vi.fn(),
  signIn: vi.fn(),
  castVote: vi.fn(),
  buzzRush: vi.fn(),
  getVoteResult: vi.fn(),
  toast: vi.fn(),
}))

vi.mock('@/api/interaction', () => ({
  default: {
    getStudentSignIns: mocks.getStudentSignIns,
    getStudentVotes: mocks.getStudentVotes,
    getStudentRushes: mocks.getStudentRushes,
    signIn: mocks.signIn,
    castVote: mocks.castVote,
    buzzRush: mocks.buzzRush,
    getVoteResult: mocks.getVoteResult,
  },
}))

vi.mock('@/ui/composables/ui', () => ({
  useUi: () => ({
    toast: mocks.toast,
    auth: { user: { id: 5 } },
  }),
}))

import ClassroomActivitiesTab from '../views/course/tabs/ClassroomActivitiesTab.vue'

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

beforeEach(() => {
  vi.clearAllMocks()
  mocks.getStudentSignIns.mockResolvedValue({ data: signIns })
  mocks.getStudentVotes.mockResolvedValue({ data: votes })
  mocks.getStudentRushes.mockResolvedValue({ data: rushes })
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
})
