import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { ref } from 'vue'

const routerPush = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({ useRouter: () => ({ push: routerPush }) }))

const api = vi.hoisted(() => ({
  getNotificationList: vi.fn(),
  getUnreadCount: vi.fn(),
  markAsRead: vi.fn(),
  markAllAsRead: vi.fn(),
}))

vi.mock('@/features/communication/api/notification', () => ({
  default: api,
  getUnreadCount: api.getUnreadCount,
  markAsRead: api.markAsRead,
  markAllAsRead: api.markAllAsRead,
}))

const toast = vi.hoisted(() => vi.fn())
const uiRole = ref('student')
const uiUnread = ref(0)
vi.mock('../../../design/composables/ui', () => ({
  useUi: () => ({ toast, role: uiRole, unread: uiUnread }),
}))

import MessagesBody from '../views/MessagesBody.vue'

const envelope = (data: unknown) => ({ code: 200, message: 'ok', data })
const listOf = (records: Record<string, unknown>[]) => envelope({ records })

const unreadRow = {
  id: 1,
  title: '期中成绩已发布',
  content: '计算机网络期中成绩已发布，请及时查看。',
  createdAt: '2026-10-20T10:00:00',
  type: '课程通知',
  isRead: false,
}

const readRow = {
  id: 2,
  title: '系统维护通知',
  content: '10 月 22 日 23:00 起进行系统维护。',
  createdAt: '2026-10-19T22:00:00',
  type: '系统',
  isRead: true,
}

async function mountBody() {
  const wrapper = mount(MessagesBody, { global: { stubs: { teleport: true } } })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  vi.clearAllMocks()
  uiRole.value = 'student'
  uiUnread.value = 0
  api.getNotificationList.mockResolvedValue(listOf([unreadRow, readRow]))
  api.getUnreadCount.mockResolvedValue(envelope(1))
  api.markAsRead.mockResolvedValue({ data: {} })
  api.markAllAsRead.mockResolvedValue({ data: {} })
})

describe('消息中心', () => {
  it('列表渲染接口数据：未读与已读分开展示，不再出现示例数据字样', async () => {
    const wrapper = await mountBody()
    const items = wrapper.findAll('.message-item')

    expect(items).toHaveLength(2)
    expect(items[0].classes()).toContain('is-unread')
    expect(items[1].classes()).not.toContain('is-unread')

    const text = wrapper.text()
    expect(text).toContain('期中成绩已发布')
    expect(text).toContain('计算机网络期中成绩已发布，请及时查看。')
    expect(text).toContain('2026-10-20 10:00')
    expect(text).toContain('1 条未读')
    expect(text).not.toContain('示例数据')
  })

  it('未读数采用服务端总数并与侧栏共享，当前页只展示部分消息也不漏算', async () => {
    api.getUnreadCount.mockResolvedValueOnce(envelope(9))
    const wrapper = await mountBody()
    await flushPromises()

    expect(api.getUnreadCount).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('9 条未读')
    expect(uiUnread.value).toBe(9)
  })

  it('单条已读：点击消息打开详情并置为已读', async () => {
    const wrapper = await mountBody()

    await wrapper.find('.message-item').trigger('click')
    await flushPromises()

    expect(api.markAsRead).toHaveBeenCalledTimes(1)
    expect(api.markAsRead).toHaveBeenCalledWith(1)
    expect(wrapper.findAll('.message-item')[0].classes()).not.toContain('is-unread')
    expect(wrapper.find('.message-detail').exists()).toBe(true)
    expect(wrapper.text()).toContain('计算机网络期中成绩已发布，请及时查看。')
    expect(uiUnread.value).toBe(0)
  })

  it('单条已读失败：danger toast，且该行保持未读', async () => {
    api.markAsRead.mockRejectedValueOnce(new Error('500'))
    const wrapper = await mountBody()

    await wrapper.find('.message-item').trigger('click')
    await flushPromises()

    expect(toast).toHaveBeenCalledWith('标记已读失败，请重试', 'danger')
    expect(wrapper.findAll('.message-item')[0].classes()).toContain('is-unread')
  })

  it('原始事件码只在详情里显示中文，不上屏英文枚举', async () => {
    api.getNotificationList.mockResolvedValueOnce(
      listOf([
        {
          ...unreadRow,
          type: 'DISCUSSION_REPLIED',
          category: 'DISCUSSION',
          title: '收到新的讨论回复',
        },
      ]),
    )
    const wrapper = await mountBody()

    expect(wrapper.text()).toContain('收到新的讨论回复')
    expect(wrapper.text()).not.toContain('DISCUSSION_REPLIED')
    await wrapper.find('.message-item').trigger('click')
    await flushPromises()
    expect(wrapper.find('.message-detail').text()).toContain('讨论回复')
  })

  it('关联业务通知：详情给出「前往处理」，教师账号把学生页签改写为教师页签（L1-09）', async () => {
    uiRole.value = 'teacher'
    api.getNotificationList.mockResolvedValueOnce(
      listOf([
        {
          ...unreadRow,
          title: '期末模拟测验即将开始',
          category: 'ANNOUNCEMENT',
          type: 'ANNOUNCEMENT',
          actionUrl: '/student/courses/4178/exams',
        },
      ]),
    )
    const wrapper = await mountBody()
    await wrapper.find('.message-item').trigger('click')
    await flushPromises()

    const go = wrapper.find('.message-detail button')
    expect(go.exists()).toBe(true)
    expect(go.text()).toBe('前往处理')
    await go.trigger('click')
    expect(routerPush).toHaveBeenCalledWith('/teacher/courses/4178/exams')
    uiRole.value = 'student'
  })

  it('普通系统消息（无业务跳转）不出现「前往处理」', async () => {
    const wrapper = await mountBody()
    await wrapper.find('.message-item').trigger('click')
    await flushPromises()
    expect(wrapper.find('.message-detail button').exists()).toBe(false)
  })

  it('全部已读：调用 markAllAsRead 后本地未读清零', async () => {
    const wrapper = await mountBody()

    await wrapper.find('.mark-all-btn').trigger('click')
    await flushPromises()

    expect(api.markAllAsRead).toHaveBeenCalledTimes(1)
    expect(wrapper.findAll('.message-item.is-unread')).toHaveLength(0)
    expect(uiUnread.value).toBe(0)
    expect(toast).toHaveBeenCalledWith('全部消息已标记为已读', 'ok')
  })

  it('全部已读失败：danger toast，且所有行保持未读', async () => {
    api.markAllAsRead.mockRejectedValueOnce(new Error('500'))
    const wrapper = await mountBody()

    await wrapper.find('.mark-all-btn').trigger('click')
    await flushPromises()

    expect(toast).toHaveBeenCalledWith('全部已读失败，请重试', 'danger')
    expect(wrapper.findAll('.message-item.is-unread')).toHaveLength(1)
  })

  it('失败态与空态可区分：失败可重试，重试成功后落到空态', async () => {
    api.getNotificationList.mockRejectedValueOnce(new Error('500'))
    const wrapper = await mountBody()

    expect(wrapper.find('.callout.danger').text()).toContain('消息加载失败，请重试')
    expect(wrapper.text()).not.toContain('暂无消息')

    api.getNotificationList.mockResolvedValueOnce(listOf([]))
    await wrapper.find('.callout.danger button').trigger('click')
    await flushPromises()

    expect(wrapper.find('.callout.danger').exists()).toBe(false)
    expect(wrapper.text()).toContain('暂无消息')
    expect(api.getNotificationList).toHaveBeenCalledTimes(2)
    expect(api.getNotificationList).toHaveBeenLastCalledWith({ page: 1, size: 20 })
  })

  it('接口成功但返回空列表时只渲染空态，不算失败', async () => {
    api.getNotificationList.mockResolvedValueOnce(listOf([]))
    api.getUnreadCount.mockResolvedValueOnce(envelope(0))
    const wrapper = await mountBody()

    expect(wrapper.find('.callout').exists()).toBe(false)
    expect(wrapper.text()).toContain('暂无消息')
    expect(api.getNotificationList).toHaveBeenCalledTimes(1)
  })
})
