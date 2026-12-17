/**
 * 死规则检测 / 清理器（前端样式层）
 *
 * 用途：样式层经历多代「后写一段覆盖旧样式」的迭代，留下大量已无人引用的规则。
 * 本脚本按「类名零引用」判死并整条删除，让样式层回到「每个类只有一处定义」。
 *
 * 判据（保守，宁可漏删不误删）：
 * - 只删「选择器里所有类名都未被代码引用」的规则块；
 * - 规则块里只要还有一个类在用 → 整块保留；
 * - @media / @supports 等 at-rule 本身保留，只删其中符合条件的规则块；
 *   内层全死时整个 at-rule 一并删除。
 *
 * 引用收集口径：模板 class="..."、:class 里的标识符、字符串字面量、对象键、
 * className="..."。刻意多收（宁可把死类判成"在用"），避免误删。
 *
 * 用法：
 *   node tools/ci/audit-dead-css.mjs          # 干跑：只报告，不写文件
 *   DRY=0 node tools/ci/audit-dead-css.mjs    # 实跑：写回样式层
 *   ONLY_FILE=app.css node tools/ci/audit-dead-css.mjs   # 只看某一层删了什么
 *
 * 实现注意（踩过的坑）：
 * - 不要用「注释占位符」再还原的写法：递归时内层拿不到外层的注释表，
 *   会把整个文件清成 NUL 字节。这里改为「解析出区间下标 → 按区间切片删除」，
 *   未删除的部分原样保留，注释与空行都不会被动。
 */
import { readFileSync, writeFileSync, readdirSync, statSync, existsSync } from 'node:fs'
import { join, relative, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
/** 前端源码根：仓库根下的 frontend/src（脚本放在仓库根 scripts/） */
const SRC = join(ROOT, 'frontend', 'src')
/** e2e 与 index.html 也要计入引用：仓库规定「类名在 src、e2e、index.html
 *  中全部零引用才可删」，漏掉这两处会误删被测试用到的类。 */
const EXTRA_SCAN = [join(ROOT, 'frontend', 'e2e'), join(ROOT, 'frontend', 'index.html')]
const DRY = process.env.DRY !== '0'

function walk(dir, out = []) {
  for (const name of readdirSync(dir)) {
    if (['node_modules', 'dist', '.git', 'test-results'].includes(name)) continue
    const p = join(dir, name)
    if (statSync(p).isDirectory()) walk(p, out)
    else out.push(p)
  }
  return out
}

/** 收集代码里真实引用到的类名 */
function collectUsed() {
  const used = new Set()
  for (const f of walk(SRC).filter((f) => /\.(vue|ts|js)$/.test(f))) {
    const src = readFileSync(f, 'utf8')
    for (const m of src.matchAll(/class="([^"]*)"/g))
      for (const c of m[1].split(/\s+/)) if (c) used.add(c)
    for (const m of src.matchAll(/className:\s*['"`]([^'"`]+)['"`]/g))
      for (const c of m[1].split(/\s+/)) if (c) used.add(c)
    for (const m of src.matchAll(/['"`]([a-zA-Z][A-Za-z0-9_-]*)['"`]/g)) used.add(m[1])
    for (const m of src.matchAll(/\b([a-z][a-z0-9-]{2,})\s*:/g)) used.add(m[1])
    for (const m of src.matchAll(/['"`]([a-zA-Z][A-Za-z0-9_ -]{2,})['"`]/g))
      for (const c of m[1].split(/\s+/)) if (/^[a-z][a-z0-9-]*$/.test(c)) used.add(c)
  }
  // e2e 目录与 index.html
  for (const target of EXTRA_SCAN) {
    if (!existsSync(target)) continue
    if (statSync(target).isDirectory()) {
      for (const f of walk(target)) {
        if (!/\.(vue|ts|js|html)$/.test(f)) continue
        const src = readFileSync(f, 'utf8')
        for (const m of src.matchAll(/class="([^"]*)"/g))
          for (const c of m[1].split(/\s+/)) if (c) used.add(c)
        for (const m of src.matchAll(/className:\s*['"`]([^'"`]+)['"`]/g))
          for (const c of m[1].split(/\s+/)) if (c) used.add(c)
        for (const m of src.matchAll(/['"`]([a-zA-Z][A-Za-z0-9_-]*)['"`]/g)) used.add(m[1])
        for (const m of src.matchAll(/\b([a-z][a-z0-9-]{2,})\s*:/g)) used.add(m[1])
      }
    } else {
      const src = readFileSync(target, 'utf8')
      for (const m of src.matchAll(/class="([^"]*)"/g))
        for (const c of m[1].split(/\s+/)) if (c) used.add(c)
      for (const m of src.matchAll(/['"`]([a-zA-Z][A-Za-z0-9_-]*)['"`]/g)) used.add(m[1])
    }
  }
  return used
}

const used = collectUsed()

/** 解析顶层规则块 */
function scan(css) {
  const blocks = []
  let i = 0
  const n = css.length
  while (i < n) {
    const brace = css.indexOf('{', i)
    if (brace < 0) break
    let selStart = i
    const selText = css.slice(i, brace)
    const noComment = selText.replace(/\/\*[\s\S]*?\*\//g, ' ')
    const lastCommentEnd = selText.lastIndexOf('*/')
    const afterComment = lastCommentEnd >= 0 ? selText.slice(lastCommentEnd + 2) : selText
    const selector = afterComment.trim()
    if (lastCommentEnd >= 0) {
      const cStart = selText.lastIndexOf('/*', lastCommentEnd)
      if (cStart >= 0) selStart = i + cStart
    }
    let depth = 1
    let j = brace + 1
    while (j < n && depth > 0) {
      if (css[j] === '{') depth++
      else if (css[j] === '}') depth--
      j++
    }
    const classes = [...noComment.matchAll(/\.([a-zA-Z][A-Za-z0-9_-]{2,})/g)].map((m) => m[1])
    blocks.push({
      selStart,
      braceStart: brace,
      end: j,
      isAt: selector.startsWith('@'),
      classes,
      selector,
      body: css.slice(brace + 1, j - 1),
    })
    i = j
  }
  return blocks
}

/** 递归找可删区间 */
function findDead(css, base, report) {
  const blocks = scan(css)
  const ranges = []
  for (const b of blocks) {
    if (b.isAt) {
      const inner = findDead(b.body, base, report)
      if (inner.ranges.length > 0) {
        for (const [s, e] of inner.ranges)
          ranges.push([base + b.braceStart + 1 + s, base + b.braceStart + 1 + e])
      } else if (inner.allDead) {
        ranges.push([base + b.selStart, base + b.end])
        report.push({ kind: 'at-rule', selector: b.selector })
      }
      continue
    }
    if (b.classes.length > 0 && b.classes.every((c) => !used.has(c))) {
      ranges.push([base + b.selStart, base + b.end])
      report.push({ kind: 'rule', selector: b.selector })
    }
  }
  let allDead = true
  for (const b of blocks) {
    if (b.isAt) continue
    if (b.classes.length === 0) {
      allDead = false
      continue
    }
    if (b.classes.some((c) => used.has(c))) allDead = false
  }
  return { ranges, allDead }
}

/** 按区间切片删除（未删部分原样保留） */
function applyKill(css, ranges) {
  const sorted = ranges.slice().sort((a, b) => a[0] - b[0])
  let out = ''
  let i = 0
  for (const [start, end] of sorted) {
    if (start < i) continue
    out += css.slice(i, start)
    i = end
  }
  out += css.slice(i)
  return out
}

const layerFiles = walk(join(SRC, 'ui', 'styles')).filter((f) => f.endsWith('.css'))
const allReport = []
for (const f of layerFiles) {
  const css = readFileSync(f, 'utf8')
  const report = []
  const { ranges } = findDead(css, 0, report)
  if (ranges.length === 0) continue
  const next = applyKill(css, ranges)
  const rel = relative(ROOT, f).replace(/\\/g, '/')
  console.log(rel + ' :: ' + css.length + ' → ' + next.length + ' bytes (-' + (css.length - next.length) + ')')
  if (!DRY) writeFileSync(f, next, 'utf8')
  for (const r of report) allReport.push(Object.assign({ file: rel }, r))
}
console.log('\n=== REMOVED ' + allReport.length + ' blocks ===')
if (process.env.ONLY_FILE) {
  for (const r of allReport)
    if (r.file.includes(process.env.ONLY_FILE))
      console.log('  ' + r.selector.replace(/\s+/g, ' ').slice(0, 110))
}
