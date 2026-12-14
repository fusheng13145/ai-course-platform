import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  getQuestionUsages: vi.fn(),
  getQuestionVersions: vi.fn(),
  restoreQuestionVersion: vi.fn(),
}))
const toast = vi.hoisted(() => vi.fn())

vi.mock('@/features/assessment/api/question', () => ({
  getQuestionUsages: api.getQuestionUsages,
  getQuestionVersions: api.getQuestionVersions,
  restoreQuestionVersion: api.restoreQuestionVersion,
}))
vi.mock('@/design/composables/ui', () => ({ useUi: () => ({ toast }) }))

import QuestionTraceModal from '../views/QuestionTraceModal.vue'

const envelope = (data: unknown) => ({ code: 200, message: 'ok', data })

const USAGES = {
  total: 2,
  taskCount: 1,
  chapterQuizCount: 1,
  examPaperCount: 0,
  items: [
    {
      sourceType: 'TASK',
      sourceId: 21,
      sourceTitle: '第一次作业',
      courseName: '计算机网络',
      detail: '已发布',
    },
    {
      sourceType: 'CHAPTER_QUIZ',
      sourceId: 501,
      sourceTitle: '第1章测验',
      courseName: '计算机网络',
      detail: '章节测验',
    },
  ],
}

const VERSIONS = [
  { versionNo: 2, createdAt: '2026-12-11T10:00:00', content: '改后题干', latest: true },
  { versionNo: 1, createdAt: '2026-12-10T09:00:00', content: '原题干', latest: false },
]

function mountModal() {
  return mount(QuestionTraceModal, {
    props: { open: true, questionId: 7, questionLabel: 'TCP 三次握手' },
    global: { stubs: { teleport: true } },
  })
}

describe('题目引用与版本弹窗（L1-07）', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    api.getQuestionUsages.mockResolvedValue(envelope(USAGES))
    api.getQuestionVersions.mockResolvedValue(envelope(VERSIONS))
    api.restoreQuestionVersion.mockResolvedValue(envelope({ id: 7 }))
  })

  it('打开即取引用与版本，默认展示引用分解', async () => {
    const wrapper = mountModal()
    await flushPromises()

    expect(api.getQuestionUsages).toHaveBeenCalledWith(7)
    expect(api.getQuestionVersions).toHaveBeenCalledWith(7)
    const text = wrapper.text()
    expect(text).toContain('共 2 处引用')
    expect(text).toContain('作业 1')
    expect(text).toContain('第一次作业')
    expect(text).toContain('第1章测验')
  })

  it('切到版本列出历史，当前版本不给恢复按钮', async () => {
    const wrapper = mountModal()
    await flushPromises()

    const tabs = wrapper.findAll('.tab')
    await tabs[1].trigger('click')

    const text = wrapper.text()
    expect(text).toContain('v2')
    expect(text).toContain('原题干')
    expect(text).toContain('当前')
    expect(text).not.toContain('还原到')
    expect(wrapper.findAll('.trace-row.version .text-btn')).toHaveLength(1)
  })

  it('恢复前需二次确认，确认后按版本号调用并通知父级刷新', async () => {
    const wrapper = mountModal()
    await flushPromises()
    await wrapper.findAll('.tab')[1].trigger('click')

    await wrapper.findAll('.trace-row.version .text-btn')[0].trigger('click')
    expect(wrapper.text()).toContain('还原到 v1')

    const confirm = wrapper.findAll('.restore-bar .btn-primary')[0]
    await confirm.trigger('click')
    await flushPromises()

    expect(api.restoreQuestionVersion).toHaveBeenCalledWith(7, 1)
    expect(toast).toHaveBeenCalledWith('已还原到 v1', 'ok')
    expect(wrapper.emitted('restored')).toHaveLength(1)
    expect(api.getQuestionVersions).toHaveBeenCalledTimes(2)
  })

  it('无引用与无版本时的空态各说各的', async () => {
    api.getQuestionUsages.mockResolvedValue(
      envelope({ total: 0, taskCount: 0, chapterQuizCount: 0, examPaperCount: 0, items: [] }),
    )
    api.getQuestionVersions.mockResolvedValue(envelope([]))
    const wrapper = mountModal()
    await flushPromises()

    expect(wrapper.text()).toContain('该题还没有被作业、章节测验或试卷引用')

    await wrapper.findAll('.tab')[1].trigger('click')
    expect(wrapper.text()).toContain('还没有历史版本')
  })

  it('引用读取失败时显示后端消息而不是空白', async () => {
    api.getQuestionUsages.mockRejectedValue({ response: { data: { message: '无权查看该课程' } } })
    const wrapper = mountModal()
    await flushPromises()

    expect(wrapper.text()).toContain('无权查看该课程')
  })
})
