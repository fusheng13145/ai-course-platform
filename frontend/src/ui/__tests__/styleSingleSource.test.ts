import { describe, expect, it } from 'vitest'
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { join } from 'node:path'

/**
 * 样式单源守卫（2026-12-06）。
 *
 * 背景：按钮家族曾同时在 theme / app / buttons / redesign / foundation / workbench / space
 * 七个层里各写一份基础块，最后生效者是加载顺序最靠后的 space.css。结果是「读哪一层都猜不出
 * 最终值」，修改时只能靠人工逐属性推算层叠——这是本仓库付过学费的劣构（DR-96 同类）。
 *
 * 本守卫把收敛结果钉住：每个基础按钮类的盒模型**只允许在一处**声明。
 * 若后续再往别的层里加一份「看起来一样」的定义，这里会直接红。
 */
const STYLES_DIR = join(__dirname, '../styles')

function cssFiles(dir: string, acc: string[] = []): string[] {
  for (const name of readdirSync(dir)) {
    const full = join(dir, name)
    if (statSync(full).isDirectory()) {
      if (name === 'components') cssFiles(full, acc)
      continue
    }
    if (name.endsWith('.css')) acc.push(full)
  }
  return acc
}

const FILES = cssFiles(STYLES_DIR).sort()

/** 基础按钮类 -> 唯一允许承载它的文件（相对 styles 目录）。 */
const OWNER: Record<string, string> = {
  btn: 'space.css',
  'btn-sm': 'space.css',
  'btn-primary': 'space.css',
  'btn-ghost': 'space.css',
  'btn-secondary': 'components/buttons.css',
  'btn-danger': 'components/buttons.css',
  'btn-block': 'components/buttons.css',
  'text-btn': 'space.css',
  'icon-btn': 'space.css',
  chip: 'space.css',
  'chip-ok': 'space.css',
  'chip-warn': 'space.css',
  'chip-danger': 'space.css',
  'chip-info': 'space.css',
  'chip-mute': 'space.css',
  'chip-accent': 'space.css',
  'chip-hot': 'space.css',
  card: 'space.css',
  stat: 'space.css',
  tabs: 'space.css',
  input: 'space.css',
  textarea: 'space.css',
  select: 'space.css',
  // 2026-12-06 导航骨架批
  shell: 'space.css',
  sidenav: 'space.css',
  'nav-scroll': 'space.css',
  'side-collapse': 'space.css',
  'nav-item': 'space.css',
  'nav-group': 'space.css',
  'nav-group-label': 'space.css',
  'nav-badge': 'space.css',
  topbar: 'space.css',
  'topbar-actions': 'space.css',
  'topbar-brand': 'space.css',
  'topbar-brand-word': 'space.css',
  'topbar-brand-divider': 'space.css',
  'topbar-context': 'space.css',
  'search-trigger': 'space.css',
  'user-avatar': 'space.css',
  'user-chip': 'space.css',
  main: 'space.css',
  'main-inner': 'space.css',
  icon: 'space.css',
  palette: 'space.css',
  'notif-dot': 'space.css',
  'notif-drawer': 'space.css',
  'nav-rail-head': 'space.css',
  'rail-tabs-head': 'space.css',
  'rail-tab': 'space.css',
  'rail-tab-group': 'space.css',
  'rail-tab-group-label': 'space.css',
  'rail-course': 'space.css',
  'rail-course-mark': 'space.css',
  'rail-course-name': 'space.css',
  'rail-back': 'space.css',
  'context-page': 'space.css',
  'context-sep': 'space.css',
  'context-group': 'space.css',
  // 2026-12-06 课程头与工作台批
  'card-head': 'space.css',
  'course-head': 'space.css',
  'course-head-meta': 'space.css',
  'course-head-main': 'space.css',
  'course-body': 'space.css',
  'course-title-line': 'space.css',
  'course-back': 'space.css',
  'course-continue': 'space.css',
  'course-progress-row': 'space.css',
  'course-hero': 'space.css',
  'course-hero-top': 'space.css',
  'course-workspace': 'space.css',
  'row-actions': 'space.css',
  'stat-grid': 'space.css',
  'stat-label': 'space.css',
  'stat-value': 'space.css',
  'stat-icon': 'space.css',
  'courses-toolbar': 'space.css',
  'empty-state': 'space.css',
  callout: 'space.css',
  'ai-trigger': 'space.css',
  'topbar-search': 'space.css',
  hv: 'space.css',
  'hv-stats': 'space.css',
  'hv-stat': 'space.css',
  'hv-stat-note': 'space.css',
  'hv-grid': 'space.css',
  'hv-course-grid': 'space.css',
  'hv-course': 'space.css',
  'hv-course-name': 'space.css',
  'hv-course-meta': 'space.css',
  'hv-course-pct': 'space.css',
  'hv-course-bar': 'space.css',
  'hv-task': 'space.css',
  cf: 'space.css',
  'sh-course': 'space.css',
  'sh-card': 'space.css',
  // 2026-12-06 表格与分页批
  'table-wrap': 'space.css',
  'table-card': 'space.css',
  'table-tools': 'space.css',
  'page-head': 'space.css',
  'page-head-main': 'space.css',
  'page-head-actions': 'space.css',
  'page-tabs': 'space.css',
  'filter-row': 'space.css',
  'cell-sub': 'space.css',
  'search-label': 'space.css',
  pager: 'space.css',
  module: 'space.css',
  auth: 'space.css',
  'av-card': 'space.css',
  'av-foot': 'space.css',
  'av-control': 'space.css',
  'av-submit': 'space.css',
}

/**
 * 收集「顶层基础规则」：行首无缩进、选择器以 `body[data-app='ui'] .<类名>` 开头、
 * 且不是逗号分隔的多选择器（后者多为上下文规则，另行处理）。
 * media query 内的规则有缩进，天然被排除——响应式覆盖是合法的。
 */
function collectBaseRules(
  source: string,
  file = '',
): { file: string; selector: string; line: number }[] {
  const out: { file: string; selector: string; line: number }[] = []
  const lines = source.split(/\r?\n/)
  lines.forEach((raw, idx) => {
    if (raw !== raw.trimStart()) return
    // 上一行以逗号结尾说明本行是多选择器组的成员（如 motion.css 的 `.chip, .text-btn`），
    // 组内规则通常只写共享的过渡，不算基础块。
    if (idx > 0 && lines[idx - 1].trimEnd().endsWith(',')) return
    // 类名之后允许伪类；出现空格 + 类名说明是上下文限定规则（.page-head-actions .btn）。
    const m = /^body\[data-app='ui'\]\s+\.([a-z][a-z0-9-]*)((?::[^{\s]*)?)\s*\{$/.exec(raw.trim())
    if (!m) return
    const [, cls, pseudo] = m
    // 只钉裸基础块。状态层（:hover / :active / :focus-visible / :disabled 及其 :not() 变体）
    // 允许按上下文分层；跨层合并状态会改变与 .is-active 等状态块的层叠顺序，风险高于收益。
    if (pseudo === '') out.push({ file, selector: cls, line: idx + 1 })
  })
  return out
}

describe('样式单源：按钮基础块不得跨层重复', () => {
  it('每个基础按钮类只在一处声明盒模型', () => {
    const all = FILES.flatMap((full) =>
      collectBaseRules(
        readFileSync(full, 'utf8'),
        full.slice(STYLES_DIR.length + 1).replace(/\\/g, '/'),
      ),
    )
    for (const [cls, owner] of Object.entries(OWNER)) {
      const hits = all.filter((r) => r.selector === cls)
      // 同一文件内允许拆成多条（例如位移一条、配色一条），但跨文件即视为重新散开。
      const files = [...new Set(hits.map((h) => h.file))]
      const where = hits.map((h) => `${h.file}:${h.line}`).join(', ') || '（无）'
      expect(files.length, `.${cls} 只允许出现在一个文件，实际：${where}`).toBeLessThanOrEqual(1)
      if (files.length === 1) {
        expect(files[0], `.${cls} 应在 ${owner}，实际在 ${files[0]}`).toBe(owner)
      }
      expect(
        all.some((r) => r.selector === cls && r.file === owner),
        `.${cls} 的盒模型必须在 ${owner} 声明`,
      ).toBe(true)
    }
  })

  it('阴性对照：人造的重复声明能被检出', () => {
    const fixture = [
      "body[data-app='ui'] .btn {",
      '  min-height: 34px;',
      '}',
      "body[data-app='ui'] .btn:hover:not(:disabled) {",
      '  color: red;',
      '}',
      "body[data-app='ui'] .btn:hover {",
      '  color: blue;',
      '}',
      "body[data-app='ui'] .btn-sm {",
      '  padding: 0 14px;',
      '}',
    ].join('\n')
    const got = collectBaseRules(fixture, 'fixture.css').map((r) => r.selector)
    // 状态块（含裸 hover）不进入基础块集合：状态层允许分层。
    expect(got).toEqual(['btn', 'btn-sm'])
  })

  it('阴性对照：带上下文的规则与 media 内的覆盖不算重复', () => {
    const fixture = [
      "body[data-app='ui'] .page-head-actions .btn {",
      '  height: 32px;',
      '}',
      '@media (max-width: 720px) {',
      "  body[data-app='ui'] .btn {",
      '    height: 32px;',
      '  }',
      '}',
    ].join('\n')
    expect(collectBaseRules(fixture, 'fixture.css')).toEqual([])
  })
})
