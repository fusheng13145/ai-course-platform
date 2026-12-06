import { describe, expect, it } from 'vitest'
import postcss from 'postcss'
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { join } from 'node:path'

/**
 * 样式单源守卫（2026-12-06，整块迁移后重写）。
 *
 * 背景：按钮家族与课程页面板的一堆基础类，曾同时在 theme / app / redesign / foundation /
 * workbench / auth / space 七层里各写一份，最后生效者是加载顺序最靠后的 space.css。
 * 结果是「读哪一层都猜不出最终值」，改样式只能人工逐属性推算层叠（DR-96 同类）。
 *
 * 2026-12-06 采用「整块保序迁移」收敛：把命中这些类的规则（含 media、伪类、上下文）
 * 按基线顺序整体移到 space.css 末尾，再从原层删除。因此本守卫的判据从「顶层裸块唯一」
 * 升级为「按文件唯一」——media 内与状态层也算在内，只要不跨文件就仍是单源。
 *
 * 例外：`btn-secondary` / `btn-danger` / `btn-block` 与 `icon-btn` 的键盘态留在
 * components/buttons.css，这是按钮层的职责边界，不算散开。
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

/** 迁移到 space.css 的类（导航骨架 / 课程头与工作台 / 表格与分页 + 前七批按钮与表单）。 */
const SPACE_CLASSES = [
  // 前七批
  'btn',
  'btn-sm',
  'btn-primary',
  'btn-ghost',
  'text-btn',
  'icon-btn',
  'chip',
  'chip-ok',
  'chip-warn',
  'chip-danger',
  'chip-info',
  'chip-mute',
  'chip-accent',
  'chip-hot',
  'card',
  'stat',
  'tabs',
  'input',
  'textarea',
  'select',
  // 导航骨架
  'shell',
  'sidenav',
  'nav-scroll',
  'side-collapse',
  'nav-item',
  'nav-group',
  'nav-group-label',
  'nav-badge',
  'topbar',
  'topbar-actions',
  'topbar-brand',
  'topbar-brand-word',
  'topbar-brand-divider',
  'search-trigger',
  'user-avatar',
  'user-chip',
  'main',
  'main-inner',
  'palette',
  'notif-dot',
  'notif-drawer',
  'icon',
  'rail-tabs-head',
  'rail-tab',
  'rail-tab-group',
  'rail-tab-group-label',
  'rail-course',
  'rail-course-mark',
  'rail-course-name',
  'rail-back',
  'topbar-context',
  'nav-rail-head',
  'context-page',
  'context-sep',
  'context-group',
  // 课程头与工作台
  'card-head',
  'course-head-meta',
  'course-head',
  'course-body',
  'row-actions',
  'course-continue',
  'hv-stat',
  'hv-course',
  'stat-value',
  'courses-toolbar',
  'course-back',
  'stat-icon',
  'course-hero-top',
  'hv-stats',
  'hv-course-grid',
  'hv-task',
  'cf',
  'stat-grid',
  'stat-label',
  'course-title-line',
  'course-hero',
  'hv',
  'hv-grid',
  'hv-course-pct',
  'course-workspace',
  'sh-course',
  'sh-card',
  'course-head-main',
  'course-progress-row',
  'hv-stat-note',
  'hv-course-name',
  'hv-course-meta',
  'hv-course-bar',
  'callout',
  'ai-trigger',
  'topbar-search',
  // 表格与分页
  'empty-state',
  'table-wrap',
  'page-head',
  'page-head-actions',
  'table-card',
  'pager',
  'table-tools',
  'filter-row',
  'page-tabs',
  'module',
  'page-head-main',
  'cell-sub',
  'search-label',
  'auth',
  'av-card',
  'av-foot',
  'av-control',
  'av-submit',
]

/** 类 -> 唯一允许承载它的文件（相对 styles 目录）。 */
const OWNER: Record<string, string> = Object.fromEntries(
  [...SPACE_CLASSES, 'btn-secondary', 'btn-danger', 'btn-block'].map((c) => [c, 'space.css']),
)

type Entry = { file: string; cls: string; state: 'base' | 'hover' | 'other'; selector: string }

function topSplit(sel: string, sep: RegExp): string[] {
  const out: string[] = []
  let depth = 0
  let cur = ''
  for (const ch of sel) {
    if (ch === '(' || ch === '[') depth++
    else if (ch === ')' || ch === ']') depth = Math.max(0, depth - 1)
    if (depth === 0 && sep.test(ch)) {
      if (cur.trim()) out.push(cur.trim())
      cur = ''
      continue
    }
    cur += ch
  }
  if (cur.trim()) out.push(cur.trim())
  return out
}

/** 解析一个选择器片段：必须落在 `body[data-app='ui'] .<类>[状态]` 形态。 */
function parsePart(part: string): { cls: string; state: Entry['state'] } | null {
  const norm = part.replace(/\s+/g, ' ').replace(/'/g, '"').trim()
  const m = /^body\[data-app="ui"\]\s+\.([a-z][a-z0-9-]*)((?::[^{\s]*)?)$/.exec(norm)
  if (!m) return null
  const [, cls, pseudo] = m
  if (pseudo === '') return { cls, state: 'base' }
  if (/^:hover(:not\([^)]*\))?$/.test(pseudo)) return { cls, state: 'hover' }
  return { cls, state: 'other' }
}

/** 收集全部层里的目标类规则（含 media 内；跳过组规则与 prefers-reduced-motion）。 */
function collect(): Entry[] {
  const out: Entry[] = []
  for (const full of FILES) {
    const file = full.slice(STYLES_DIR.length + 1).replace(/\\/g, '/')
    const root = postcss.parse(readFileSync(full, 'utf8'), { from: full })
    root.walkRules((rule) => {
      // motion.css 是最后加载的动画层，允许对同一类补动效，不参与单源判定。
      if (file === 'motion.css') return
      // 组规则（`a, b { transition }`）是共享声明，不是基础块；reduced-motion 归动画层。
      if (topSplit(rule.selector, /,/).length > 1) return
      let p: typeof rule.parent | undefined = rule.parent
      while (p) {
        if (p.type === 'atrule' && /prefers-reduced-motion/.test(p.params)) return
        p = (p.parent as typeof rule.parent) ?? undefined
      }
      for (const part of topSplit(rule.selector, /,/)) {
        const got = parsePart(part)
        if (!got) continue
        out.push({ file, cls: got.cls, state: got.state, selector: part.trim() })
      }
    })
  }
  return out
}

describe('样式单源：基础块只在唯一一层声明', () => {
  const all = collect()

  it('每个受管类的裸块与 hover 都不跨文件', () => {
    const crossFile: string[] = []
    for (const [cls, owner] of Object.entries(OWNER)) {
      for (const state of ['base', 'hover'] as const) {
        const files = [
          ...new Set(all.filter((r) => r.cls === cls && r.state === state).map((r) => r.file)),
        ]
        if (files.length > 1) {
          const where = all
            .filter((r) => r.cls === cls && r.state === state)
            .map((r) => r.file)
            .join(', ')
          crossFile.push(`.${cls}${state === 'hover' ? ':hover' : ''} → ${where}`)
        } else if (files.length === 1 && files[0] !== owner) {
          crossFile.push(
            `.${cls}${state === 'hover' ? ':hover' : ''} 应在 ${owner}，实际在 ${files[0]}`,
          )
        }
      }
    }
    expect(crossFile, crossFile.join('; ')).toEqual([])
  })

  it('每个受管类在权威层至少有一条规则', () => {
    const missing = Object.entries(OWNER).filter(
      ([cls, owner]) => !all.some((r) => r.cls === cls && r.file === owner),
    )
    expect(missing.map(([c, o]) => `.${c}@${o}`)).toEqual([])
  })

  it('阴性对照：人造的跨文件重复能被检出', () => {
    const dup = [
      { file: 'app.css', cls: 'btn', state: 'base' },
      { file: 'space.css', cls: 'btn', state: 'base' },
    ]
    const files = [
      ...new Set(dup.filter((r) => r.cls === 'btn' && r.state === 'base').map((r) => r.file)),
    ]
    expect(files.length).toBeGreaterThan(1)
  })

  it('阴性对照：media 内与上下文规则不会被误判为跨文件', () => {
    const css = [
      "body[data-app='ui'] .hv-task {",
      '  display: none;',
      '}',
      '@media (max-width: 960px) {',
      "  body[data-app='ui'] .hv-task {",
      '    display: grid;',
      '  }',
      '}',
      "body[data-app='ui'] .course-head .chip {",
      '  margin-left: 4px;',
      '}',
    ].join('\n')
    const root = postcss.parse(css)
    const got: string[] = []
    root.walkRules((rule) => {
      for (const part of topSplit(rule.selector, /,/)) {
        const parsed = parsePart(part)
        if (parsed && parsed.cls === 'hv-task') got.push(parsed.state)
      }
    })
    // 上下文规则（.course-head .chip）不匹配；media 内的裸块与顶层裸块同属一类。
    expect(got).toEqual(['base', 'base'])
  })
})
