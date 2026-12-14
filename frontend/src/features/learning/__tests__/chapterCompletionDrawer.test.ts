import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  getItemCompletionDetail: vi.fn(),
  exportItemCompletionDetail: vi.fn(),
}))
const saveBlobFile = vi.hoisted(() => vi.fn())
const toast = vi.hoisted(() => vi.fn())

vi.mock('@/features/course/api/chapter', () => ({
  default: {
    getItemCompletionDetail: api.getItemCompletionDetail,
    exportItemCompletionDetail: api.exportItemCompletionDetail,
  },
}))
vi.mock('@/features/resource/utils/resourceFiles', () => ({ saveBlobFile }))
vi.mock('@/design/composables/ui', () => ({ useUi: () => ({ toast }) }))

import ChapterCompletionDrawer from '../../course/views/tabs/ChapterCompletionDrawer.vue'

const envelope = (data: unknown) => ({
  code: 200,
  message: 'ok',
  data: data as Record<string, unknown>,
})

const DETAIL = {
  studentCount: 2,
  completedCount: 1,
  inProgressCount: 0,
  rows: [
    {
      studentId: 1,
      studentNo: '2422107001',
      name: '张三',
      status: 'COMPLETED',
      effectiveSeconds: 620,
      lastActiveAt: '2026-12-10T09:30:00',
      completedAt: '2026-12-10T09:30:00',
    },
    {
      studentId: 2,
      studentNo: '2422107002',
      name: '李四',
      status: 'NOT_STARTED',
      effectiveSeconds: 0,
      lastActiveAt: null,
      completedAt: null,
    },
  ],
}

function mountDrawer() {
  return mount(ChapterCompletionDrawer, {
    props: { open: true, itemId: 501, itemTitle: '1.1 视频' },
  })
}

describe('任务点完成明细抽屉（L1-01）', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    api.getItemCompletionDetail.mockResolvedValue(envelope(DETAIL))
    api.exportItemCompletionDetail.mockResolvedValue(new Blob(['csv']))
  })

  it('打开即按全部状态取名单，汇总与每行状态/有效秒照实显示', async () => {
    const wrapper = mountDrawer()
    await flushPromises()

    expect(api.getItemCompletionDetail).toHaveBeenCalledWith(501, 'ALL')
    expect(wrapper.text()).toContain('1 / 2 人完成')
    expect(wrapper.text()).toContain('2422107001')
    expect(wrapper.text()).toContain('620')
    expect(wrapper.text()).toContain('未开始')
    expect(wrapper.text()).toContain('—')
  })

  it('切到「已完成」按状态重新取数；该状态下无行时区分「还没有人完成」', async () => {
    const wrapper = mountDrawer()
    await flushPromises()

    api.getItemCompletionDetail.mockResolvedValue(
      envelope({ ...DETAIL, inProgressCount: 0, rows: [] }),
    )
    const completedChip = wrapper
      .findAll('button.chip')
      .find((button) => button.text() === '已完成')
    expect(completedChip).toBeTruthy()
    await completedChip!.trigger('click')
    await flushPromises()

    expect(api.getItemCompletionDetail).toHaveBeenLastCalledWith(501, 'COMPLETED')
    expect(wrapper.text()).toContain('还没有人完成')
  })

  it('搜索只筛当前名单，不发新请求', async () => {
    const wrapper = mountDrawer()
    await flushPromises()

    await wrapper.find('input[type="search"]').setValue('李四')
    expect(wrapper.text()).toContain('2422107002')
    expect(wrapper.text()).not.toContain('2422107001')
    expect(api.getItemCompletionDetail).toHaveBeenCalledTimes(1)
  })

  it('课程没有在读学生时给专属空态，不冒充「无人完成」', async () => {
    api.getItemCompletionDetail.mockResolvedValue(
      envelope({ studentCount: 0, completedCount: 0, inProgressCount: 0, rows: [] }),
    )
    const wrapper = mountDrawer()
    await flushPromises()

    expect(wrapper.text()).toContain('本课程还没有在读学生')
    expect(wrapper.text()).not.toContain('还没有人完成')
  })

  it('导出把当前状态带上，文件名带任务点标题', async () => {
    const wrapper = mountDrawer()
    await flushPromises()

    const exportButton = wrapper.findAll('button').find((button) => button.text().includes('导出'))
    await exportButton!.trigger('click')
    await flushPromises()

    expect(api.exportItemCompletionDetail).toHaveBeenCalledWith(501, 'ALL')
    expect(saveBlobFile).toHaveBeenCalledTimes(1)
    expect(String(saveBlobFile.mock.calls[0][1])).toBe('1.1 视频-完成明细.csv')
    expect(toast).toHaveBeenCalledWith('完成明细已导出', 'ok')
  })
})
