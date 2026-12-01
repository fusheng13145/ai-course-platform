import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'

const CSS = readFileSync(join(__dirname, '../styles/app.css'), 'utf8')
const DESIGN_LAYER = CSS.split('/* 冻结区：')[0].split('coursera 层（v3 目标视觉系统')[1]
const AUTH_SHELL = readFileSync(join(__dirname, '../views/auth/AuthShell.vue'), 'utf8')
const AUTH_ASIDE = readFileSync(join(__dirname, '../views/auth/AuthAside.vue'), 'utf8')

// 2026-12-01 全局 UI 批：设计层换成「冷调浅蓝灰 + 语义浅底」色板（PRD 第二部分）。
// 色板仍是白名单制：新增色值必须先落这张表，再进 app.css。
const ALLOWED_HEX = new Set([
  '#f3f6fb',
  '#ffffff',
  '#eef2f9',
  '#e6ecf6',
  '#eaf0f9',
  '#dfe6f0',
  '#ccd7e6',
  '#1b2330',
  '#5a6579',
  '#6b7689',
  '#1a6ad8',
  '#155fc6',
  '#1a5fc4',
  '#5b45c4',
  '#4d38b5',
  '#14724a',
  '#a9430a',
  '#e8f0fe',
  '#efeafd',
  '#fdf0e4',
  '#e6f5ee',
  '#fdece9',
  '#f2f6fc',
  '#e9f1fd',
  // 2026-12-01 U-03：侧栏比页面底再亮一档（PRD 第二部分「侧边栏」）
  '#f8fafd',
])

export function unauthorizedHex(css: string): string[] {
  const values = css.match(/#[0-9a-fA-F]{6}\b/g) ?? []
  return [...new Set(values.filter((value) => !ALLOWED_HEX.has(value.toLowerCase())))]
}

describe('Coursera 视觉规范', () => {
  it('设计层只使用批准的色板，并保留阴性对照', () => {
    expect(DESIGN_LAYER.length, '未读到 Coursera 设计层').toBeGreaterThan(1000)
    expect(unauthorizedHex(DESIGN_LAYER)).toEqual([])
    expect(unauthorizedHex('.x { color: #123456; }')).toEqual(['#123456'])
  })

  it('核心令牌精确落在指定色值、圆角与字族', () => {
    for (const token of [
      '--bg: #f3f6fb',
      '--surface: #ffffff',
      '--ink: #1b2330',
      '--ink-3: #5a6579',
      '--line: #dfe6f0',
      '--accent: #1a6ad8',
      '--violet: #5b45c4',
      '--ok: #14724a',
      '--warn: #a9430a',
      '--r-ctl: 8px',
      '--r-card: 10px',
      "--font-body: 'Inter'",
    ]) {
      expect(CSS).toContain(token)
    }
  })

  it('卡片阴影使用分层读数，装饰无渐变与模糊', () => {
    expect(CSS).toContain('0 1px 2px rgba(22, 32, 52, 0.04)')
    expect(CSS).toContain('0 2px 8px rgba(22, 32, 52, 0.04)')
    expect(CSS).toContain('0 10px 24px rgba(22, 32, 52, 0.08)')
    expect(DESIGN_LAYER).not.toMatch(/(?:linear|radial)-gradient/)
    expect(DESIGN_LAYER).not.toMatch(/backdrop-filter:(?!\s*none[;\s])/)
  })

  it('课程卡片冻结令牌与原色系保持隔离', () => {
    const frozen = CSS.slice(
      CSS.indexOf('/* 冻结区：'),
      CSS.indexOf("body[data-app='ui'] .page-title"),
    ).replace(/\s+/g, ' ')
    expect(frozen).toContain("body[data-style='record'][data-theme='light'] .cf {")
    expect(frozen).toContain('--accent: #4f46e5')
    expect(frozen).toContain('--r-card: 8px')
    expect(frozen).toContain('--tone-1: #dbeafe')
    expect(frozen).toContain("--font-body: 'Geist'")
  })

  it('高密度布局收敛卡片内边距，并让工作台左右列纵向互补', () => {
    expect(CSS).toContain("body[data-app='ui'] .card {\n  padding: 16px;\n}")
    expect(CSS).toContain("body[data-app='ui'] .stat-grid {\n  margin-bottom: 16px;\n}")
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
    // 反例背景（2026-11-20）：从 /admin/courses 退出登录时，coursera.css 先于 auth.css 注入，
    // 同权重的 .av-card 被 auth.css 的 420px/纵向 stretch 反压，登录卡片拉成 1600px 高。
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
    // 阴性对照：上面的正则确实能抓住旧形态，而不是恒假。
    expect(/\n\.av-main\s*\{/.test('\n.av-main {')).toBe(true)
    expect(/\n\.av-card\s*\{/.test('\n.av-card {')).toBe(true)
  })
})
