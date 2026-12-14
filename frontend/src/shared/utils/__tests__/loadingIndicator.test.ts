import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 加载指示行为测试。
 * 用户明确否决了「标签页 favicon 变圆圈转」的旧交互：图标必须始终是项目 Logo，
 * showLoading / hideLoading 只保留接口兼容，任何时刻都不得改写 favicon。
 */

let showLoading: () => void
let hideLoading: (force?: boolean) => void
let link: HTMLLinkElement | null

const ORIGINAL = '/favicon-64.png'

function setupFavicon(href: string = ORIGINAL): HTMLLinkElement {
  const el = document.createElement('link')
  el.id = 'app-favicon'
  el.rel = 'icon'
  el.type = 'image/png'
  el.setAttribute('href', href)
  document.head.appendChild(el)
  return el
}

function currentHref(): string | null {
  return link?.getAttribute('href') ?? null
}

beforeEach(async () => {
  vi.useFakeTimers()
  document.head.innerHTML = ''
  document.body.innerHTML = ''
  link = setupFavicon()
  vi.resetModules()
  const mod = await import('@/shared/utils/loadingIndicator')
  showLoading = mod.showLoading
  hideLoading = mod.hideLoading
})

afterEach(() => {
  vi.restoreAllMocks()
  vi.useRealTimers()
})

describe('图标保持稳定', () => {
  it('加载开始与结束后都不会替换 favicon', async () => {
    showLoading()
    await vi.advanceTimersByTimeAsync(2000)
    expect(currentHref()).toBe(ORIGINAL)

    hideLoading()
    await vi.advanceTimersByTimeAsync(2000)
    expect(currentHref()).toBe(ORIGINAL)
  })

  it('并发 show / 多余 hide 不会改变图标', async () => {
    showLoading()
    showLoading()
    showLoading()
    hideLoading()
    hideLoading(true)
    await vi.advanceTimersByTimeAsync(5000)
    expect(currentHref()).toBe(ORIGINAL)
  })

  it('force 隐藏不会写回任何旧图标地址', async () => {
    showLoading()
    hideLoading(true)
    await vi.advanceTimersByTimeAsync(5000)
    expect(currentHref()).toBe(ORIGINAL)
  })
})

describe('容错', () => {
  it('页面没有 favicon 节点时调用不抛错', async () => {
    document.head.innerHTML = ''
    link = null
    expect(() => showLoading()).not.toThrow()
    await vi.advanceTimersByTimeAsync(500)
    expect(() => hideLoading()).not.toThrow()
    expect(() => hideLoading(true)).not.toThrow()
  })
})

describe('加载计数', () => {
  it('并发 show / hide 收敛到 0，force 直接归零且不出现负值', async () => {
    const mod = await import('@/shared/utils/loadingIndicator')
    expect(mod.loadingPending.value).toBe(0)
    mod.showLoading()
    mod.showLoading()
    expect(mod.loadingPending.value).toBe(2)
    mod.hideLoading()
    expect(mod.loadingPending.value).toBe(1)
    mod.hideLoading(true)
    expect(mod.loadingPending.value).toBe(0)
    mod.hideLoading()
    expect(mod.loadingPending.value).toBe(0)
  })
})
