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
    // 只钉两类会跨层重复的选择器：裸基础块，与直接 hover（含 :not(:disabled)）。
    // :active / :focus-visible / :disabled 属状态层，本就允许各自存在。
    if (pseudo === '') out.push({ file, selector: cls, line: idx + 1 })
    else if (/^:hover(:not\([^)]*\))?$/.test(pseudo))
      out.push({ file, selector: `${cls}:hover`, line: idx + 1 })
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
      for (const sel of [cls, `${cls}:hover`]) {
        const hits = all.filter((r) => r.selector === sel)
        // 同一文件内允许拆成多条（例如位移一条、配色一条），但跨文件即视为重新散开。
        const files = [...new Set(hits.map((h) => h.file))]
        const where = hits.map((h) => `${h.file}:${h.line}`).join(', ') || '（无）'
        expect(files.length, `.${sel} 只允许出现在一个文件，实际：${where}`).toBeLessThanOrEqual(1)
        if (files.length === 1) {
          expect(files[0], `.${sel} 应在 ${owner}，实际在 ${files[0]}`).toBe(owner)
        }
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
      "body[data-app='ui'] .btn-sm {",
      '  padding: 0 14px;',
      '}',
    ].join('\n')
    const got = collectBaseRules(fixture, 'fixture.css').map((r) => r.selector)
    expect(got).toEqual(['btn', 'btn:hover', 'btn-sm'])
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
