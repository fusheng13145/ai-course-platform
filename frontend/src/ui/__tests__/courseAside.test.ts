import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import CourseAside from '../components/CourseAside.vue'
import type { CourseCard } from '../data/api'
import type { Role } from '../nav'

function card(
  id: number,
  name: string,
  progress: number,
  extra: Partial<CourseCard> = {},
): CourseCard {
  return {
    id,
    name,
    code: `CS${id}`,
    teacher: '陈老师',
    semester: '2026 秋',
    progress,
    students: 40,
    pending: 0,
    status: 'ACTIVE',
    short: name.slice(0, 2),
    tone: 1,
    ...extra,
  }
}

const courses = [
  card(1, '计算机网络', 78, { pending: 6 }),
  card(2, '数据结构', 100, { students: 36 }),
  card(3, '操作系统', 34),
]

describe('课程速览栏', () => {
  it('优先展示未完成且进度最高的课程，并显示汇总读数', () => {
    const wrapper = mount(CourseAside, { props: { courses, role: 'student' as Role } })
    expect(wrapper.find('.ca-focus-copy h2').text()).toBe('计算机网络')
    expect(wrapper.find('.ca-head em').text()).toBe('78%')
    expect(wrapper.findAll('.ca-row')).toHaveLength(3)
    expect(wrapper.find('.ca-tool-grid').findAll('.ca-tool')).toHaveLength(4)
    wrapper.unmount()
  })

  it('课程索引悬停回传 spotlight，点击回传 open，快捷入口回传 openTab', async () => {
    const wrapper = mount(CourseAside, { props: { courses, role: 'student' as Role } })
    await wrapper.findAll('.ca-row')[2].trigger('mouseenter')
    expect(wrapper.emitted('spotlight')?.at(-1)).toEqual([2])
    await wrapper.findAll('.ca-row')[2].trigger('click')
    expect(wrapper.emitted('open')?.at(-1)).toEqual([2])
    await wrapper.find('.ca-open').trigger('click')
    expect(wrapper.emitted('open')?.at(-1)).toEqual([1])
    await wrapper.find('.ca-tool-grid .ca-tool').trigger('click')
    expect(wrapper.emitted('openTab')?.at(-1)).toEqual([1, 'chapters'])
    wrapper.unmount()
  })

  it('教师快捷入口指向批阅，管理员不带批阅入口', () => {
    const teacher = mount(CourseAside, { props: { courses, role: 'teacher' as Role } })
    expect(teacher.find('.ca-tool').text()).toContain('批阅')
    teacher.unmount()
    const admin = mount(CourseAside, { props: { courses, role: 'admin' as Role } })
    expect(admin.find('.ca-tool').text()).toContain('概览')
    admin.unmount()
  })
})
