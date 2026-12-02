import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'

const CSS = readFileSync(join(__dirname, '../styles/app.css'), 'utf8')
const THEME = readFileSync(join(__dirname, '../styles/theme.css'), 'utf8')
const DESIGN_LAYER = CSS.split('统一视觉层 —')[1]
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

describe('Coursera 视觉规范', () => {
  it('设计层只使用批准的色板，并保留阴性对照', () => {
    expect(DESIGN_LAYER.length, '未读到设计层').toBeGreaterThan(1000)
    expect(unauthorizedHex(DESIGN_LAYER)).toEqual([])
    expect(unauthorizedHex('.x { color: #123456; }')).toEqual(['#123456'])
  })

  it('核心令牌精确落在指定色值、圆角与字族', () => {
    for (const token of [
      '--bg: #f7f8fa',
      '--surface: #ffffff',
      '--ink: #1c2128',
      '--ink-3: #6a7380',
      '--line: #dfe3e8',
      '--accent: #2e5c9a',
      '--ok: #2f6b55',
      '--warn: #8a5d24',
      '--r-ctl: 6px',
      '--r-card: 8px',
      "--font-body: 'Segoe UI'",
    ]) {
      expect(THEME).toContain(token)
    }
  })

  it('非课程卡片阴影使用指定读数，装饰无渐变与模糊', () => {
    expect(THEME).toContain('--sh-card-hover: 0 2px 8px rgba(28, 33, 40, 0.06)')
    expect(THEME).toContain('--sh-pop: 0 16px 48px rgba(20, 26, 34, 0.16)')
    expect(DESIGN_LAYER).not.toMatch(/(?:linear|radial)-gradient/)
    expect(DESIGN_LAYER).not.toMatch(/backdrop-filter:(?!\s*none[;\s])/)
  })

  it('全站只有一套主题令牌，课程卡不再覆写色板', () => {
    expect(THEME.match(/--accent:/g)?.length).toBeGreaterThanOrEqual(2)
    expect(THEME).toContain('--tone-1: var(--accent-soft)')
    expect(CSS).not.toContain('--accent: #4f46e5')
    expect(CSS).not.toContain("--font-body: 'Geist'")
    expect(CSS).not.toContain('--violet')
    expect(CSS).not.toMatch(/--tone-2:/)
  })

  it('高密度布局收敛卡片内边距，并让工作台左右列纵向互补', () => {
    expect(CSS).toContain("body[data-app='ui'] .card")
    expect(CSS).toContain('padding: var(--space-4)')
    expect(CSS).toContain('margin-bottom: var(--space-4)')
    expect(CSS).toContain("body[data-app='ui'] .course-head-meta")
    expect(CSS).toMatch(/\.card-courses\s*\{\s*grid-column: 1 \/ span 7;\s*grid-row: 1 \/ span 2;/)
    expect(CSS).toMatch(/\.card-chart\s*\{\s*grid-column: 8 \/ -1;\s*grid-row: 2;/)
  })

  it('认证页用表单 + 平台结构双栏填满容器，并在窄屏收回单列', () => {
    expect(AUTH_SHELL).toContain("import AuthAside from './AuthAside.vue'")
    expect(AUTH_SHELL).toContain('<AuthAside />')
    expect(AUTH_ASIDE).toContain('NumberBadge')
    expect(AUTH_ASIDE.match(/title: '/g)).toHaveLength(4)
    expect(AUTH_ASIDE.match(/name: '/g)).toHaveLength(3)
    expect(CSS).toContain('grid-template-columns: minmax(0, 520px) minmax(0, 1fr);')
    expect(CSS).toContain('grid-template-columns: minmax(0, 640px) minmax(0, 1fr);')
    expect(CSS).toMatch(
      /@media \(max-width: 980px\)[\s\S]*max-width: 560px;[\s\S]*max-width: 620px;/,
    )
    expect(CSS).not.toContain('av-context')
  })

  it('认证页布局覆盖带 .auth 作用域，不看 CSS 注入顺序', () => {
    for (const selector of [
      '.auth .av-main {',
      '.auth .av-card,',
      '.auth .av-card-wide {',
      '.auth .av-panel {',
      '.auth .av-form {',
      '.auth .av-submit {',
    ]) {
      expect(CSS, `${selector} 缺少 .auth 作用域`).toContain(selector)
    }
    expect(CSS, '仍存在未加 .auth 的 .av-main 规则').not.toMatch(/\n\.av-main\s*\{/)
    expect(CSS, '仍存在未加 .auth 的 .av-card 规则').not.toMatch(/\n\.av-card\s*\{/)
    expect(CSS, '仍存在未加 .auth 的 .av-panel 规则').not.toMatch(/\n\.av-panel\s*\{/)
    expect(/\n\.av-main\s*\{/.test('\n.av-main {')).toBe(true)
    expect(/\n\.av-card\s*\{/.test('\n.av-card {')).toBe(true)
  })
})

