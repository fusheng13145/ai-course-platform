import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'

const mocks = vi.hoisted(() => ({ push: vi.fn() }))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: mocks.push }),
}))

import Stat from '../components/Stat.vue'

const metric = (extra: Record<string, unknown> = {}) => ({
  label: '待批阅任务',
  value: 2,
  unit: '项',
  icon: 'check',
  note: '近 7 天新增 1 项',
  ...extra,
})

describe('指标卡可点击跳转', () => {
  beforeEach(() => {
    mocks.push.mockReset()
  })

  it('带 to 的指标渲染为链接并保留读数', () => {
    const wrapper = mount(Stat, {
      props: { metric: metric({ to: '/teacher/pending' }), role: 'teacher' },
    })

    const link = wrapper.find('a.stat-link')
    expect(link.exists()).toBe(true)
    expect(link.attributes('href')).toBe('/teacher/pending')
    expect(link.attributes('aria-label')).toContain('待批阅任务')
    expect(wrapper.find('.stat-value').text()).toBe('2项')
    expect(wrapper.find('.stat-arrow').exists()).toBe(true)
  })

  it('主键点击走前端路由而不是整页跳转', async () => {
    const wrapper = mount(Stat, {
      props: { metric: metric({ to: '/teacher/pending' }), role: 'teacher' },
    })

    await wrapper.find('a.stat-link').trigger('click')
    expect(mocks.push).toHaveBeenCalledWith('/teacher/pending')
  })

  it('带修饰键的点击保留浏览器默认行为', async () => {
    const wrapper = mount(Stat, {
      props: { metric: metric({ to: '/teacher/pending' }), role: 'teacher' },
    })

    const link = wrapper.find('a.stat-link')
    const event = new MouseEvent('click', { ctrlKey: true, bubbles: true, cancelable: true })
    link.element.dispatchEvent(event)
    expect(event.defaultPrevented).toBe(false)
    expect(mocks.push).not.toHaveBeenCalled()
  })

  it('空格即可跳转', async () => {
    const wrapper = mount(Stat, {
      props: { metric: metric({ to: '/student/tasks' }), role: 'student' },
    })

    await wrapper.find('a.stat-link').trigger('keydown', { key: ' ' })
    expect(mocks.push).toHaveBeenCalledWith('/student/tasks')
  })

  it('不带 to 的指标仍是静态卡片，没有箭头', () => {
    const wrapper = mount(Stat, {
      props: { metric: metric(), role: 'teacher' },
    })

    expect(wrapper.find('a.stat-link').exists()).toBe(false)
    expect(wrapper.find('article.stat').exists()).toBe(true)
    expect(wrapper.find('.stat-arrow').exists()).toBe(false)
  })
})
