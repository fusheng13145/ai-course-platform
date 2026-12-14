import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  getCourseById: vi.fn(),
  completeCourse: vi.fn(),
  reopenCourse: vi.fn(),
  updateCourse: vi.fn(),
  getTeachers: vi.fn(),
  getTeachingClasses: vi.fn(),
  getRosterCandidates: vi.fn(),
  getRosterSources: vi.fn(),
  importRoster: vi.fn(),
  publishCourseClasses: vi.fn(),
  assignLeadTeacher: vi.fn(),
  resyncRoster: vi.fn(),
}))
const toast = vi.hoisted(() => vi.fn())

vi.mock('@/features/course/api/course', () => ({
  getCourseById: api.getCourseById,
  completeCourse: api.completeCourse,
  reopenCourse: api.reopenCourse,
  default: { updateCourse: api.updateCourse },
}))
vi.mock('@/shared/api/common', () => ({ default: { getTeachers: api.getTeachers } }))
vi.mock('@/features/course/api/teachingClass', () => ({
  getTeachingClasses: api.getTeachingClasses,
  getRosterCandidates: api.getRosterCandidates,
  getRosterSources: api.getRosterSources,
  importRoster: api.importRoster,
  publishCourseClasses: api.publishCourseClasses,
  assignLeadTeacher: api.assignLeadTeacher,
  resyncRoster: api.resyncRoster,
}))
vi.mock('../../../design/composables/ui', () => ({ useUi: () => ({ toast }) }))

import SettingsTab from '../views/tabs/SettingsTab.vue'

const envelope = (data: unknown) => ({
  code: 200,
  message: 'ok',
  data: data as Record<string, unknown>,
})

async function mountTab() {
  const wrapper = mount(SettingsTab, {
    props: { role: 'teacher', courseId: 4178, course: { name: '计算机网络', code: 'CN202' } },
    global: { stubs: { teleport: true } },
  })
  await flushPromises()
  return wrapper
}

describe('课程设置 - 结课归档与撤销', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    api.getTeachers.mockResolvedValue(envelope([]))
    api.getTeachingClasses.mockResolvedValue(envelope([]))
  })

  it('未结课只给「结课」入口，不给「撤销结课」', async () => {
    api.getCourseById.mockResolvedValue(envelope({ id: 4178, completedAt: null }))

    const wrapper = await mountTab()
    expect(wrapper.text()).toContain('结课')
    expect(wrapper.text()).not.toContain('撤销结课')
  })

  it('归档后把入口换成「撤销结课」并按课程 id 调 reopen', async () => {
    api.getCourseById.mockResolvedValue(
      envelope({ id: 4178, completedAt: '2026-12-11T09:00:00', status: 'INACTIVE' }),
    )
    api.reopenCourse.mockResolvedValue(envelope({ id: 4178, completedAt: null, status: 'ACTIVE' }))

    const wrapper = await mountTab()
    const buttons = wrapper.findAll('button')
    expect(buttons.some((btn) => btn.text() === '结课')).toBe(false)
    const trigger = buttons.find((btn) => btn.text() === '撤销结课')
    expect(trigger).toBeTruthy()
    await trigger!.trigger('click')

    const confirm = wrapper.findAll('button').find((btn) => btn.text() === '确认撤销')
    expect(confirm).toBeTruthy()
    await confirm!.trigger('click')
    await flushPromises()

    expect(api.reopenCourse).toHaveBeenCalledWith(4178)
    expect(toast).toHaveBeenCalledWith('已撤销结课，课程恢复进行中', 'ok')
    expect(wrapper.emitted('updated')?.[0]?.[0]).toMatchObject({ completedAt: null })
  })
})
