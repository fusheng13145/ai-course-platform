import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  getAnnouncementDetail: vi.fn(),
  markAnnouncementRead: vi.fn().mockResolvedValue({}),
}))
vi.mock('@/features/communication/api/announcement', () => api)

import AnnouncementDetailModal from '../components/AnnouncementDetailModal.vue'

const ModalStub = {
  props: ['open', 'title', 'width'],
  template: '<div v-if="open" class="modal-stub"><slot /></div>',
}

function mountModal(id: number | string | null = 9) {
  return mount(AnnouncementDetailModal, {
    props: { open: true, announcementId: id },
    global: { stubs: { Modal: ModalStub } },
  })
}

beforeEach(() => {
  vi.clearAllMocks()
})

describe('公告详情弹层：从通知点进来必须能读到公告全文', () => {
  it('加载成功展示标题、完整正文与受众', async () => {
    api.getAnnouncementDetail.mockResolvedValue({
      data: {
        id: 9,
        courseId: 4001,
        title: '期中考试安排',
        content: '第一行\n第二行 <b>原样文本</b>',
        publisherRole: 'TEACHER',
        publisherId: 2,
        createdAt: '2026-11-27T10:00:00',
      },
    })
    const wrapper = mountModal()
    await flushPromises()

    expect(api.getAnnouncementDetail).toHaveBeenCalledWith(9)
    expect(wrapper.text()).toContain('期中考试安排')
    expect(wrapper.text()).toContain('课程公告 #4001')
    expect(wrapper.text()).toContain('第一行')
    expect(wrapper.text()).toContain('<b>原样文本</b>')
    wrapper.unmount()
  })

  it('403/撤回后给出可重试的错误态，而不是空白详情', async () => {
    api.getAnnouncementDetail.mockRejectedValue(new Error('403'))
    const wrapper = mountModal()
    await flushPromises()

    expect(wrapper.text()).toContain('公告详情加载失败')
    expect(wrapper.find('button').text()).toContain('重试')
    wrapper.unmount()
  })
})
