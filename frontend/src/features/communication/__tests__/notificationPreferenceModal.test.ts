import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  getNotificationPreferences: vi.fn(),
  updateNotificationPreferences: vi.fn(),
}))
vi.mock('@/features/communication/api/notification', () => api)

import NotificationPreferenceModal from '../components/NotificationPreferenceModal.vue'

const ModalStub = {
  props: ['open', 'title', 'width'],
  template: '<div v-if="open" class="modal-stub"><slot /><slot name="footer" /></div>',
}

function mountModal() {
  return mount(NotificationPreferenceModal, {
    props: { open: true },
    global: { stubs: { Modal: ModalStub } },
  })
}

beforeEach(() => {
  vi.clearAllMocks()
  api.getNotificationPreferences.mockResolvedValue({
    data: { assignmentEnabled: true, courseEnabled: true, announcementEnabled: true },
  })
  api.updateNotificationPreferences.mockImplementation((payload) => ({
    data: payload,
  }))
})

describe('通知免打扰设置', () => {
  it('打开时读取三类偏好，保存时提交完整开关', async () => {
    const wrapper = mountModal()
    await flushPromises()

    expect(api.getNotificationPreferences).toHaveBeenCalledTimes(1)
    expect(wrapper.findAll('.pref-row')).toHaveLength(3)

    await wrapper.findAll('input[type="checkbox"]')[2].setValue(false)
    const save = wrapper.findAll('button').find((button) => button.text().includes('保存'))
    expect(save).toBeTruthy()
    await save!.trigger('click')
    await flushPromises()

    expect(api.updateNotificationPreferences).toHaveBeenCalledWith({
      assignmentEnabled: true,
      courseEnabled: true,
      announcementEnabled: false,
    })
    expect(wrapper.emitted('saved')).toHaveLength(1)
  })

  it('读取失败时按全部开启展示并提示，不阻断设置', async () => {
    api.getNotificationPreferences.mockRejectedValue(new Error('503'))
    const wrapper = mountModal()
    await flushPromises()

    expect(wrapper.text()).toContain('读取设置失败')
    const boxes = wrapper.findAll('input[type="checkbox"]')
    expect(boxes).toHaveLength(3)
    expect((boxes[0].element as HTMLInputElement).checked).toBe(true)
  })
})
