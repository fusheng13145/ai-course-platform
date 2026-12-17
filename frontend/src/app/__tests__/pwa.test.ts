import { describe, expect, it, vi } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { registerServiceWorker } from '../bootstrap/pwa'

const PUBLIC_DIR = join(__dirname, '../../../public')
const readPublic = (file: string) => readFileSync(join(PUBLIC_DIR, file), 'utf8')
const SPACE_CSS = readFileSync(join(__dirname, '../../design/styles/space.css'), 'utf8')

describe('D-05 移动端 H5/PWA', () => {
  it('Service Worker 只缓存静态资源，不缓存 API 与作答数据', () => {
    const sw = readPublic('sw.js')
    expect(sw).toContain("url.pathname.startsWith('/api/')")
    expect(sw).toContain("url.pathname.startsWith('/uploads/')")
    expect(sw).toContain("request.method !== 'GET'")
    expect(sw).toContain('/offline.html')
    expect(sw).toContain("caches.match('/index.html')")
  })

  it('安装清单包含快捷入口与独立窗口配置', () => {
    const manifest = JSON.parse(readPublic('manifest.webmanifest'))
    expect(manifest.display).toBe('standalone')
    expect(manifest.shortcuts.map((x: { url: string }) => x.url)).toContain('/student/exams')
    expect(manifest.icons.length).toBeGreaterThanOrEqual(3)
  })

  it('离线兜底页不包含脚本', () => {
    const offline = readPublic('offline.html')
    expect(offline).not.toContain('<script')
    expect(offline).toContain('当前离线')
  })

  it('仅显式启用且环境支持时注册 Service Worker', () => {
    const register = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'serviceWorker', { value: { register }, configurable: true })
    expect(registerServiceWorker({ enabled: true })).toBe(true)
    expect(register).toHaveBeenCalledWith('/sw.js')
    expect(registerServiceWorker({ enabled: false })).toBe(false)
  })

  it('360/390 手机端具备安全区、触控高度与表格横向滚动规则', () => {
    expect(SPACE_CSS).toContain('safe-area-inset-bottom')
    expect(SPACE_CSS).toContain('min-height: 44px')
    expect(SPACE_CSS).toContain('@media (max-width: 430px)')
    expect(SPACE_CSS).toContain('overflow-x: auto')
  })
})