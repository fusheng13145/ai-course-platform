import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import AuthAside from '../views/auth/AuthAside.vue'

describe('认证左侧：模块索引与曲线节点联动', () => {
  it('四个模块常驻，悬停/点击会点亮对应节点', async () => {
    const wrapper = mount(AuthAside, { global: { stubs: { TickerBar: true } } })
    expect(wrapper.findAll('.av-mod')).toHaveLength(4)
    expect(wrapper.findAll('.av-points li')).toHaveLength(3)
    expect(wrapper.find('.av-node-a').classes()).toContain('is-lit')

    await wrapper.findAll('.av-mod')[2].trigger('click')
    expect(wrapper.find('.av-node-b').classes()).toContain('is-lit')
    expect(wrapper.find('.av-node-a').classes()).not.toContain('is-lit')
    wrapper.unmount()
  })

  it('时钟以 HH:MM:SS 形式给出平台时间', () => {
    const wrapper = mount(AuthAside, { global: { stubs: { TickerBar: true } } })
    expect(wrapper.find('.av-console-clock').text()).toMatch(/^\d{2}:\d{2}:\d{2}$/)
    wrapper.unmount()
  })
})
