import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  listMyAnnouncements: vi.fn(),
  listCourseAnnouncementsForAdmin: vi.fn(),
  publishCourseAnnouncement: vi.fn(),
  markAnnouncementRead: vi.fn(),
  getAnnouncementReadStats: vi.fn(),
  remindAnnouncementUnread: vi.fn(),
  setAnnouncementPinned: vi.fn(),
  updateAnnouncement: vi.fn(),
  withdrawAnnouncement: vi.fn(),
  markAsRead: vi.fn(),
  loadCourseNotifications: vi.fn(),
}))

vi.mock('@/features/communication/api/announcement', () => ({
  listMyAnnouncements: api.listMyAnnouncements,
  listCourseAnnouncementsForAdmin: api.listCourseAnnouncementsForAdmin,
  publishCourseAnnouncement: api.publishCourseAnnouncement,
  markAnnouncementRead: api.markAnnouncementRead,
  getAnnouncementReadStats: api.getAnnouncementReadStats,
  remindAnnouncementUnread: api.remindAnnouncementUnread,
  setAnnouncementPinned: api.setAnnouncementPinned,
  updateAnnouncement: api.updateAnnouncement,
  withdrawAnnouncement: api.withdrawAnnouncement,
}))
vi.mock('@/features/communication/api/notification', () => ({ markAsRead: api.markAsRead }))
const relatedApi = vi.hoisted(() => ({
  listTasks: vi.fn(),
  listExams: vi.fn(),
}))
vi.mock('@/features/assessment/api/task', () => ({ default: { listByCourse: relatedApi.listTasks } }))
vi.mock('@/features/assessment/api/exam', () => ({ default: { listByCourse: relatedApi.listExams } }))
const toast = vi.hoisted(() => vi.fn())
vi.mock('../../../design/composables/ui', () => ({ useUi: () => ({ toast }) }))
vi.mock('../api/index', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api/index')>()
  return { ...actual, loadCourseNotifications: api.loadCourseNotifications }
})

import CourseNoticesTab from '../views/tabs/CourseNoticesTab.vue'

const envelope = (records: Record<string, unknown>[]) => ({
  code: 200,
  message: 'ok',
  data: { records },
})

const notice = {
  id: 1,
  title: '第三章测验安排',
  content: '本周五随堂测验，范围第三章。',
  time: '2026-11-17T09:00:00',
  unread: true,
  kind: '讨论回复',
  type: 'DISCUSSION_REPLIED',
  category: 'DISCUSSION',
  actionUrl: '',
}

const announcement = {
  id: 7,
  courseId: 4178,
  title: '期中考试说明',
  content: '闭卷，覆盖前五章。',
  createdAt: '2026-11-16T08:00:00',
}

async function mountBody(role: 'teacher' | 'student' | 'admin' = 'student') {
  const wrapper = mount(CourseNoticesTab, {
    props: { courseId: 4178, role },
    global: { stubs: { teleport: true } },
  })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  vi.clearAllMocks()
  api.listMyAnnouncements.mockResolvedValue(envelope([announcement]))
  api.listCourseAnnouncementsForAdmin.mockResolvedValue(envelope([announcement]))
  api.loadCourseNotifications.mockResolvedValue([])
  api.markAsRead.mockResolvedValue({ data: {} })
  api.markAnnouncementRead.mockResolvedValue({ data: {} })
  relatedApi.listTasks.mockResolvedValue(envelope([{ id: 55, title: '第三章作业' }]))
  relatedApi.listExams.mockResolvedValue(envelope([{ id: 66, title: '期末模拟测验' }]))
})

describe('课程通知公告', () => {
  it('合并公告与通知，点击打开详情且不展示原始事件码', async () => {
    api.loadCourseNotifications.mockResolvedValue([notice])
    const wrapper = await mountBody()

    expect(wrapper.text()).toContain('第三章测验安排')
    expect(wrapper.text()).toContain('期中考试说明')
    expect(wrapper.text()).not.toContain('DISCUSSION_REPLIED')

    await wrapper.find('.notice-item').trigger('click')
    await flushPromises()

    expect(api.markAsRead).toHaveBeenCalledWith(1)
    expect(wrapper.find('.notice-detail').exists()).toBe(true)
    expect(wrapper.find('.notice-detail').text()).toContain('讨论回复')
    expect(wrapper.find('.notice-detail').text()).toContain('本周五随堂测验，范围第三章。')
  })

  it('教师查看公告回执：展示已读/应读与未读名单', async () => {
    api.getAnnouncementReadStats.mockResolvedValue({
      code: 200,
      message: 'ok',
      data: {
        announcementId: 7,
        audienceCount: 4,
        readCount: 1,
        unreadCount: 3,
        unreadUsers: [
          { userId: 2, name: '李四' },
          { userId: 3, name: '王老师' },
          { userId: 9, name: '赵老师' },
        ],
      },
    })
    const wrapper = await mountBody('teacher')

    const statsButton = wrapper.findAll('.text-btn').find((button) => button.text() === '回执')
    expect(statsButton).toBeTruthy()
    await statsButton!.trigger('click')
    await flushPromises()

    expect(api.getAnnouncementReadStats).toHaveBeenCalledWith(7)
    expect(wrapper.text()).toContain('已读 1 / 4')
    expect(wrapper.text()).toContain('未读 3')
    expect(wrapper.text()).toContain('李四')
    expect(wrapper.text()).toContain('赵老师')
  })

  it('回执弹窗一键提醒未读：调用接口并提示已提醒人数（L1-09）', async () => {
    api.getAnnouncementReadStats.mockResolvedValue({
      code: 200,
      message: 'ok',
      data: { announcementId: 7, audienceCount: 4, readCount: 1, unreadCount: 3 },
    })
    api.remindAnnouncementUnread.mockResolvedValue({
      code: 200,
      message: '提醒已发送',
      data: { announcementId: 7, unreadCount: 3, notifiedCount: 2, alreadyReminded: false },
    })
    const wrapper = await mountBody('teacher')
    const statsButton = wrapper.findAll('.text-btn').find((button) => button.text() === '回执')
    await statsButton!.trigger('click')
    await flushPromises()

    const remind = wrapper.findAll('button').find((button) => button.text() === '一键提醒未读')
    expect(remind).toBeTruthy()
    await remind!.trigger('click')
    await flushPromises()

    expect(api.remindAnnouncementUnread).toHaveBeenCalledWith(7)
    expect(toast).toHaveBeenCalledWith('已提醒 2 位未读成员', 'ok')
  })

  it('发布关联考试：下拉选项来自课程试卷，提交 relatedType/relatedId', async () => {
    api.publishCourseAnnouncement.mockResolvedValue({ code: 200, message: 'ok', data: { id: 9 } })
    const wrapper = await mountBody('teacher')
    await wrapper
      .findAll('button')
      .find((button) => button.text() === '发布通知')!
      .trigger('click')
    await flushPromises()

    const inputs = wrapper.findAll('.composer input.input')
    await inputs[0].setValue('期末安排')
    await wrapper.find('.composer textarea').setValue('见考试页')
    const select = wrapper.find('.composer select')
    expect(select.text()).toContain('期末模拟测验')
    await select.setValue('EXAM:66')
    await wrapper
      .findAll('.composer button')
      .find((button) => button.text() === '发布')!
      .trigger('click')
    await flushPromises()

    const body = api.publishCourseAnnouncement.mock.calls[0][1] as Record<string, unknown>
    expect(body.relatedType).toBe('EXAM')
    expect(body.relatedId).toBe(66)
  })

  it('管理员课程页读取课程公告，不依赖个人通知', async () => {
    api.loadCourseNotifications.mockResolvedValue([])
    const wrapper = await mountBody('admin')

    expect(api.listCourseAnnouncementsForAdmin).toHaveBeenCalledWith(4178)
    expect(api.listMyAnnouncements).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('期中考试说明')
    expect(wrapper.find('.notice-item').exists()).toBe(true)
  })

  it('通知与公告重复时按公告 id 去重，保留带已读状态的通知行', async () => {
    api.loadCourseNotifications.mockResolvedValue([
      {
        ...notice,
        id: 2,
        title: announcement.title,
        content: announcement.content,
        createdAt: announcement.createdAt,
        type: 'ANNOUNCEMENT',
        category: 'ANNOUNCEMENT',
        announcementId: 7,
      },
    ])
    const wrapper = await mountBody()

    expect(wrapper.findAll('.notice-item')).toHaveLength(1)
  })

  it('重复通知行以公告最新内容与附件为准，打开详情标记公告已读', async () => {
    api.listMyAnnouncements.mockResolvedValue(
      envelope([
        {
          ...announcement,
          title: '期中考试说明（更新）',
          content: '闭卷，覆盖前五章；可带一张 A4 笔记。',
          read: false,
          attachments: [
            { fileName: '考试范围.pdf', fileUrl: '/uploads/scope.pdf', fileSize: 2048 },
          ],
        },
      ]),
    )
    api.loadCourseNotifications.mockResolvedValue([
      {
        ...notice,
        id: 2,
        title: '旧标题',
        content: announcement.content,
        time: announcement.createdAt,
        type: 'ANNOUNCEMENT',
        category: 'ANNOUNCEMENT',
        announcementId: 7,
        unread: true,
      },
    ])
    const wrapper = await mountBody()

    expect(wrapper.findAll('.notice-item')).toHaveLength(1)
    expect(wrapper.text()).toContain('期中考试说明（更新）')
    expect(wrapper.text()).not.toContain('旧标题')

    await wrapper.find('.notice-item').trigger('click')
    await flushPromises()

    expect(api.markAnnouncementRead).toHaveBeenCalledWith(7)
    expect(wrapper.find('.notice-detail').text()).toContain('可带一张 A4 笔记')
    expect(wrapper.find('.notice-detail').text()).toContain('考试范围.pdf')
  })
})
