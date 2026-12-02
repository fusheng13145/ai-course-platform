import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'

/**
 * 纯白工作台视觉规范守卫。
 *
 * 白色画布、深空蓝主操作、低饱和课程色；
 * 信息结构用分组索引、账本式指标与课程色脊支撑，不靠装饰和大字号。
 * 这里钉住令牌、设计层、认证双栏与课程上下文，防止改版回退成彩色铺底。
 */
const CSS = readFileSync(join(__dirname, '../styles/app.css'), 'utf8')
const THEME = readFileSync(join(__dirname, '../styles/theme.css'), 'utf8')
const V6 = readFileSync(join(__dirname, '../styles/v6.css'), 'utf8')
const V5 = readFileSync(join(__dirname, '../styles/v5.css'), 'utf8')
const AUTH_SHELL = readFileSync(join(__dirname, '../views/auth/AuthShell.vue'), 'utf8')
const AUTH_ASIDE = readFileSync(join(__dirname, '../views/auth/AuthAside.vue'), 'utf8')

const ALLOWED_HEX = new Set([
  '#f7f8fa',
  '#ffffff',
  '#0c0e11',
  '#1c2128',
  '#48505b',
  '#6a7380',
  '#8d95a0',
  '#dfe3e8',
  '#edf0f3',
  '#cbd2da',
  '#2e5c9a',
  '#244a7e',
  '#edf2f9',
  '#2f6b55',
  '#8a5d24',
  '#9c4146',
  '#3c6389',
])

export function unauthorizedHex(css: string): string[] {
  const values = css.match(/#[0-9a-fA-F]{6}\b/g) ?? []
  return [...new Set(values.filter((value) => !ALLOWED_HEX.has(value.toLowerCase())))]
}

describe('V6 视觉规范', () => {
  it('设计层旧色板保持收敛，并保留阴性对照', () => {
    const designLayer = CSS.split('统一视觉层 —')[1]
    expect(designLayer.length, '未读到设计层').toBeGreaterThan(1000)
    expect(unauthorizedHex(designLayer)).toEqual([])
    expect(unauthorizedHex('.x { color: #123456; }')).toEqual(['#123456'])
  })

  it('纯白工作台令牌：白色画布、深空蓝主操作与低饱和课程色', () => {
    for (const token of [
      '--bg: #ffffff',
      '--surface: #ffffff',
      '--surface-2: #f7f8fa',
      '--ink: #17181c',
      '--ink-2: #4a4f58',
      '--line: #e6e8ec',
      '--accent: #2f55d4',
      '--accent-2: #d96b55',
      '--tone-1: #edf1fe',
      '--tone-2: #fbeee9',
      '--r-ctl: 6px',
      '--r-card: 8px',
      '--nav-w: 232px',
      '--header-h: 58px',
      "--font-body: 'Segoe UI Variable Text'",
    ]) {
      expect(THEME).toContain(token)
    }
  })

  it('V6 设计层不含装饰渐变与模糊，入场动效尊重减弱设置', () => {
    expect(V6).not.toMatch(/(?:linear|radial)-gradient/)
    expect(V6).not.toMatch(/backdrop-filter:(?!\s*none[;\s])/)
    expect(V6).toContain('@media (prefers-reduced-motion: reduce)')
  })

  it('全站只有一套主题令牌，课程卡不再覆写色板', () => {
    expect(THEME.match(/--accent:/g)?.length).toBeGreaterThanOrEqual(2)
    expect(THEME).toContain('--tone-1: #edf1fe')
    expect(THEME).toContain('--tone-2: #fbeee9')
    expect(CSS).not.toContain('--accent: #4f46e5')
    expect(CSS).not.toContain("--font-body: 'Geist'")
    expect(CSS).not.toContain('--violet')
    expect(CSS).not.toMatch(/--tone-2:/)
  })

  it('工作台用分组索引、账本指标与课程上下文组织信息', () => {
    expect(V6).toContain("body[data-app='ui'] .main-inner")
    expect(V6).toContain('max-width: 1480px')
    expect(V6).toContain("body[data-app='ui'] .nav-group-label em")
    expect(V6).toContain("body[data-app='ui'] .hv-stats")
    expect(V6).toContain("body[data-app='ui'] .hv-stat")
    expect(V6).toContain("body[data-app='ui'] .hv-shortcut-grid")
    expect(V6).toContain("body[data-app='ui'] .course-dock")
    expect(V6).toContain("body[data-app='ui'] .course-add-card")
  })

  it('认证页用白色能力栏 + 表单填满容器，并保留课程—图谱—反馈曲线', () => {
    expect(AUTH_SHELL).toContain("import AuthAside from './AuthAside.vue'")
    expect(AUTH_SHELL).toContain('<AuthAside />')
    expect(AUTH_SHELL).toContain("import '../../styles/v6.css'")
    expect(AUTH_ASIDE).toContain('av-curve')
    expect(AUTH_ASIDE).toContain('av-node')
    expect(AUTH_ASIDE).toContain('av-points')
    expect(AUTH_ASIDE.match(/<li>/g)).toHaveLength(3)
    expect(AUTH_ASIDE).not.toContain('NumberBadge')
    expect(V6).toContain('grid-template-columns: minmax(0, 40%) minmax(0, 1fr);')
    expect(V6).toContain("body[data-app='ui'] .av-curve path")
    expect(V6).not.toContain('av-context')
    expect(V5).not.toContain('av-context')
  })

  it('认证页布局覆盖带 .auth 作用域，不看 CSS 注入顺序', () => {
    for (const selector of [
      '.auth .av-card {',
      '.auth .av-card-wide {',
      '.auth .av-form-head {',
    ]) {
      expect(V5, `${selector} 缺少 .auth 作用域`).toContain(selector)
    }
    expect(V5, '仍存在未加 .auth 的 .av-main 规则').not.toMatch(/\n\.av-main\s*\{/)
    expect(V5, '仍存在未加 .auth 的 .av-card 规则').not.toMatch(/\n\.av-card\s*\{/)
    expect(/\n\.av-main\s*\{/.test('\n.av-main {')).toBe(true)
    expect(/\n\.av-card\s*\{/.test('\n.av-card {')).toBe(true)
  })
})
