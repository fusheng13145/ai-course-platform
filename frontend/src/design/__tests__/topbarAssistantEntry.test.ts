import { describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'

const ui = vi.hoisted(() => ({
  role: null as unknown as { value: string },
  menuOpen: null as unknown as { value: boolean },
}))

vi.mock('../composables/ui', async () => {
  const { ref } = await import('vue')
  ui.role = ref('student')
  ui.menuOpen = ref(false)
  return {
    useUi: () => ({
      role: ui.role,
      userMenuOpen: ui.menuOpen,
      roleLabel: ref('学生'),
      displayName: ref('演示学生'),
      avatar: ref('学'),
      theme: ref('light'),
      toggleTheme: vi.fn(),
      sidebarCollapsed: ref(false),
      mobileNavOpen: ref(false),
      paletteOpen: ref(false),
      notifOpen: ref(false),
      unread: ref(0),
      courseContext: {
        id: null,
        name: '',
        code: '',
        semester: '',
        credits: null,
        teacher: '',
        status: '',
      },
      toast: vi.fn(),
    }),
  }
})
vi.mock('vue-router', () => ({
  useRoute: () => ({ meta: {}, params: {} }),
  useRouter: () => ({ push: vi.fn() }),
}))

import Topbar from '../components/Topbar.vue'

function mountTopbar() {
  return mount(Topbar, { attachTo: document.body, global: { stubs: { Icon: true } } })
}

describe('topbar AI entry', () => {
  it('左上角使用项目真实 Logo，而不是文字占位块', () => {
    ui.role.value = 'student'
    const wrapper = mountTopbar()
    const brand = wrapper.find('.topbar-brand')
    expect(brand.exists()).toBe(true)
    expect(brand.text()).toContain('云枢')
    expect(brand.find('img').attributes('src')).toContain('brand-mark')
    wrapper.unmount()
  })

  it('教师顶栏只显示当前位置，不重复侧栏主导航', () => {
    ui.role.value = 'teacher'
    const wrapper = mountTopbar()
    expect(wrapper.find('.topbar-nav').exists()).toBe(false)
    expect(wrapper.find('.topbar-context').exists()).toBe(true)
    wrapper.unmount()
  })

  it('学生不显示已判下线的全局 AI 助手入口', () => {
    ui.role.value = 'student'
    const wrapper = mountTopbar()
    expect(wrapper.find('button[aria-label="AI 助手"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('教师仍保留课程内 AI 助手入口', () => {
    ui.role.value = 'teacher'
    const wrapper = mountTopbar()
    expect(wrapper.find('button[aria-label="AI 助手"]').exists()).toBe(true)
    wrapper.unmount()
  })

  it('账号菜单可用键盘打开、上下移动并 Esc 返回触发按钮', async () => {
    ui.role.value = 'student'
    ui.menuOpen.value = false
    const wrapper = mountTopbar()
    const chip = wrapper.find('.user-chip')
    await chip.trigger('keydown', { key: 'ArrowDown' })
    await nextTick()
    await nextTick()
    const items = wrapper.findAll('[role="menuitem"]')
    expect(items.length).toBe(2)
    expect(document.activeElement).toBe(items[0].element)

    await wrapper.find('.user-dropdown').trigger('keydown', { key: 'ArrowDown' })
    expect(document.activeElement).toBe(items[1].element)

    await wrapper.find('.user-dropdown').trigger('keydown', { key: 'Escape' })
    await nextTick()
    expect(ui.menuOpen.value).toBe(false)
    expect(document.activeElement).toBe(chip.element)
    wrapper.unmount()
  })
})
