import { describe, expect, it } from 'vitest'
import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'

/**
 * 工作台视觉规范守卫。
 *
 * 白色画布、深空蓝主操作、低饱和课程色；
 * 信息结构用分组索引、账本式指标与课程色脊支撑，不靠装饰和大字号。
 * 这里钉住令牌、壳层/工作台分层、认证页专属样式与课程上下文，防止改版回退。
 */
const CSS = readFileSync(join(__dirname, '../styles/app.css'), 'utf8')
const THEME = readFileSync(join(__dirname, '../styles/theme.css'), 'utf8')
const FOUNDATION = readFileSync(join(__dirname, '../styles/foundation.css'), 'utf8')
const WORKBENCH = readFileSync(join(__dirname, '../styles/workbench.css'), 'utf8')
const AUTH_STYLE = readFileSync(join(__dirname, '../styles/auth.css'), 'utf8')
const REDESIGN = readFileSync(join(__dirname, '../styles/redesign.css'), 'utf8')
const SPACE = readFileSync(join(__dirname, '../styles/space.css'), 'utf8')
const MAIN = readFileSync(join(__dirname, '../../app/main.ts'), 'utf8')
const SHELL = readFileSync(join(__dirname, '../Shell.vue'), 'utf8')
const AUTH_SHELL = readFileSync(join(__dirname, '../../features/identity/views/AuthShell.vue'), 'utf8')
const AUTH_LOGIN = readFileSync(join(__dirname, '../../features/identity/views/LoginView.vue'), 'utf8')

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

describe('工作台视觉规范', () => {
  it('设计层旧色板保持收敛，并保留阴性对照', () => {
    const designLayer = CSS.split('统一视觉层 —')[1]
    expect(designLayer.length, '未读到设计层').toBeGreaterThan(1000)
    expect(unauthorizedHex(designLayer)).toEqual([])
    expect(unauthorizedHex('.x { color: #123456; }')).toEqual(['#123456'])
  })

  it('纯白工作台令牌：浅灰画布、白表面、深空蓝主操作与低饱和课程色', () => {
    for (const token of [
      '--bg: #f6f7f9',
      '--surface: #ffffff',
      '--surface: #ffffff',
      '--surface-2: #f7f8fa',
      '--ink: #17181c',
      '--ink-2: #4a4f58',
      '--line: #e6e8ec',
      '--accent: #2f55d4',
      '--accent-2: #d96b55',
      '--tone-1: #edf1fe',
      '--tone-2: #fbeee9',
      '--r-ctl: 8px',
      '--r-card: 10px',
      '--nav-w: 208px',
      '--header-h: 58px',
    ]) {
      expect(THEME).toContain(token)
    }
    expect(THEME).toMatch(/--font-body:\s*'Segoe UI Variable Text'/)
  })

  it('工作台层不含装饰渐变与模糊，入场动效尊重减弱设置', () => {
    expect(WORKBENCH).not.toMatch(/(?:linear|radial)-gradient/)
    expect(WORKBENCH).not.toMatch(/backdrop-filter:(?!\s*none[;\s])/)
    expect(WORKBENCH).toContain('@media (prefers-reduced-motion: reduce)')
  })

  it('雾面空间是唯一最终视觉层：令牌、注入顺序与壳层形状', () => {
    for (const token of [
      '--accent: #106f63',
      // 2026-12-06 学术化形状阶：圆角收窄、顶栏与侧栏压缩到工作区优先的尺寸
      '--r-card: 10px',
      '--r-tile: 6px',
      '--r-ctl: 6px',
      '--nav-w: 208px',
      '--header-h: 56px',
    ]) {
      expect(SPACE).toContain(token)
    }
    // 只作用于浅色主题；暗色令牌仍由 theme.css 单源提供
    expect(SPACE).toContain("body[data-app='ui']:not([data-theme='dark'])")
    expect(SPACE).toContain("body[data-app='ui'] .av-brandside")
    expect(SPACE).toContain('@media (prefers-reduced-motion: reduce)')
    // 注入顺序：样式层规范链收敛到 main.ts 单点（2026-12-04），层序在此钉死；
    // 组件再自带层导入会让晚到文件在 SPA 跳转下翻盘同优先级规则（登录页偶发不居中即此根因）
    expect(MAIN.indexOf('styles/theme.css')).toBeGreaterThan(MAIN.indexOf('bootstrap/apiHostEp'))
    expect(MAIN.indexOf('styles/app.css')).toBeGreaterThan(MAIN.indexOf('styles/theme.css'))
    expect(MAIN.indexOf('styles/components/buttons.css')).toBeGreaterThan(
      MAIN.indexOf('styles/app.css'),
    )
    expect(MAIN.indexOf('styles/redesign.css')).toBeGreaterThan(
      MAIN.indexOf('styles/components/buttons.css'),
    )
    expect(MAIN.indexOf('styles/foundation.css')).toBeGreaterThan(
      MAIN.indexOf('styles/redesign.css'),
    )
    expect(MAIN.indexOf('styles/workbench.css')).toBeGreaterThan(
      MAIN.indexOf('styles/foundation.css'),
    )
    expect(MAIN.indexOf('styles/auth.css')).toBeGreaterThan(MAIN.indexOf('styles/workbench.css'))
    expect(MAIN.indexOf('styles/space.css')).toBeGreaterThan(MAIN.indexOf('styles/auth.css'))
    expect(MAIN.indexOf('styles/motion.css')).toBeGreaterThan(MAIN.indexOf('styles/space.css'))
    expect(SHELL).not.toMatch(/styles\/[a-z/-]+\.css/)
    expect(AUTH_SHELL).not.toMatch(/styles\/[a-z/-]+\.css/)
  })

  it('历史样式层只减不增：新增页面级规则必须落到归属层或组件内', () => {
    // 冻结基线（2026-12-04 死规则清理后：app.css 6384→4539 行、redesign.css 1162→950 行）。
    // 只允许下调：清理后把数字改小，不要因为「这次只加一点」调大——
    // app.css / redesign.css 是历史兼容层，新增样式按 styles/README.md 的表落位。
    const blocks = (css: string) => (css.match(/\{/g) ?? []).length
    const classes = (css: string) =>
      new Set([...css.matchAll(/\.([a-zA-Z][A-Za-z0-9_-]{2,})/g)].map((m) => m[1])).size
    // 阴性对照：计数口径本身要能数出东西
    expect(blocks('.aaa {}\n.bbb {}\n.ccc {}')).toBe(3)
    expect(classes('.aaa {} .aaa {} .bbb {}')).toBe(2)
    expect(blocks(CSS)).toBeLessThanOrEqual(868)
    expect(classes(CSS)).toBeLessThanOrEqual(308)
    expect(blocks(REDESIGN)).toBeLessThanOrEqual(161)
    expect(classes(REDESIGN)).toBeLessThanOrEqual(85)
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
    // 2026-12-06 整块迁移：壳层与工作台的类规则已按基线顺序移到 space.css 末尾，
    // 判据改为「工作台语义层（workbench + space）」，不钉承载文件。
    const UI = `${WORKBENCH}\n${SPACE}`
    expect(UI).toContain("body[data-app='ui'] .main-inner")
    expect(UI).toContain('max-width: 1680px')
    expect(UI).toContain("body[data-app='ui'] .nav-rail-head")
    expect(UI).toContain("body[data-app='ui'] .nav-item.is-active::before")
    expect(UI).toMatch(/\.nav-item\.is-active::before\s*\{\s*content:\s*none/)
    expect(UI).toContain("body[data-app='ui'] .hv-stats")
    expect(UI).toContain("body[data-app='ui'] .hv-stat")
    // 课程卡：当前形态是 .cf（课程文件夹卡）
    expect(UI).toContain("body[data-app='ui'] .cf")
    // 旧代课程空间壳层与工作台快捷入口已随四代样式清理整条删除
    // （docs/前端样式清理清单-2026-12-05.md），不得回潮：
    for (const gone of [
      "body[data-app='ui'] .hv-shortcut-grid",
      "body[data-app='ui'] .course-dock",
      "body[data-app='ui'] .course-add-card",
    ]) {
      expect(UI, `旧代样式又回来了：${gone}`).not.toContain(gone)
    }
  })

  it('认证页是品牌面 + 单列表单：两栏骨架、带可见标签的表单与页脚', () => {
    expect(AUTH_SHELL).toContain('class="av-main"')
    expect(AUTH_SHELL).toContain('class="av-brandside"')
    expect(AUTH_SHELL).toContain('class="av-foot"')
    expect(AUTH_SHELL).not.toMatch(/AuthAside|AuthAtmosphere|AuthMotion|av-brief/)
    expect(AUTH_LOGIN).toMatch(/<label class="av-label" for="login-username">/)
    expect(AUTH_LOGIN).not.toContain('av-head-link')
  })

  it('认证页视觉与全站同一纪律：无渐变、无动画、无模糊，字号只有四档', () => {
    expect(AUTH_STYLE).not.toMatch(/(?:linear|radial)-gradient/)
    expect(AUTH_STYLE).not.toMatch(/animation:/)
    expect(AUTH_STYLE).not.toMatch(/backdrop-filter/)
    expect(AUTH_STYLE).not.toMatch(/translate[XY]?\(/)
    expect(AUTH_STYLE).toContain('@media (prefers-reduced-motion: reduce)')
    const sizes = [...AUTH_STYLE.matchAll(/font-size:\s*(\d+(?:\.\d+)?)px/g)].map((m) =>
      Number(m[1]),
    )
    expect(sizes.length, '未读到任何字号').toBeGreaterThan(0)
    expect(new Set(sizes)).toEqual(new Set([22, 14, 13, 12]))
    expect(/(?:linear|radial)-gradient/.test('background: linear-gradient(1px)')).toBe(true)
  })

  it('认证样式只在 auth.css，app.css / redesign.css 不再承载 .av-* 或 .auth 规则', () => {
    expect(CSS).not.toMatch(/\n\.av-|\n\.auth\s*\{/)
    expect(REDESIGN).not.toMatch(/\.av-|\.auth\b/)
    // .av-* 基础块已按基线顺序迁入 space.css；auth.css 只保留状态与动效降级。
    expect(SPACE).toMatch(/^body\[data-app='ui'\] \.av-card \{/m)
    expect(/\n\.av-main\s*\{/.test('\n.av-main {')).toBe(true)
  })

  it('认证页样式集中在 auth.css，壳层不再回流版本号文件', () => {
    expect(existsSync(join(__dirname, '../styles/v5.css'))).toBe(false)
    expect(existsSync(join(__dirname, '../styles/v6.css'))).toBe(false)
    expect(AUTH_SHELL).not.toContain('styles/v5.css')
    expect(AUTH_SHELL).not.toContain('styles/v6.css')
    expect(FOUNDATION).not.toMatch(/body\[data-app='ui'\] \.auth\b/)
    expect(WORKBENCH).not.toMatch(/body\[data-app='ui'\] \.av-/)
  })
})
