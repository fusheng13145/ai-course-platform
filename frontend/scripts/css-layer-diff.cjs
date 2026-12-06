#!/usr/bin/env node
/**
 * css-layer-diff.cjs · 样式层收敛的等价性自证工具（2026-12-06）
 *
 * 用途：当我们把某个组件在多层样式里重复的声明收敛到唯一一处时，用它证明
 * 「收敛前后浏览器最终采用的声明完全一致」，把「看起来没变」变成可复放的读数。
 *
 * 做法：按 main.ts 的 import 顺序读入各层，收集所有 `body[data-app='ui'] .<组件>`
 * 形态的规则，按 (特异性, 出现顺序) 解析每个属性的最终值，再与 git ref 的版本逐属性对比。
 *
 * 局限（有意为之）：不做真实 DOM 匹配，把目标元素近似成「同时命中所有变体与伪类」，
 * 因此只能用于同一组件在多状态下的**集合级**比对；它证明的是「最终值表没变」，
 * 不替代像素基线。
 *
 * 用法：
 *   node scripts/css-layer-diff.cjs                      # 与 HEAD 比较 .btn 家族
 *   node scripts/css-layer-diff.cjs --ref origin/main
 *   node scripts/css-layer-diff.cjs --class btn --dump   # 打印两端解析结果
 */
const { execSync } = require('node:child_process')
const fs = require('node:fs')
const path = require('node:path')
const postcss = require('postcss')

const FRONTEND = path.resolve(__dirname, '..')
const ROOT = path.resolve(FRONTEND, '..')

const LAYERS = [
  'frontend/src/ui/styles/theme.css',
  'frontend/src/ui/styles/app.css',
  'frontend/src/ui/styles/components/buttons.css',
  'frontend/src/ui/styles/redesign.css',
  'frontend/src/ui/styles/foundation.css',
  'frontend/src/ui/styles/workbench.css',
  'frontend/src/ui/styles/auth.css',
  'frontend/src/ui/styles/space.css',
  'frontend/src/ui/styles/motion.css',
]

const argv = process.argv.slice(2)
const argOf = (name, fallback) => {
  const i = argv.indexOf(name)
  return i >= 0 && argv[i + 1] ? argv[i + 1] : fallback
}
const REF = argOf('--ref', 'HEAD')
const CLASS = argOf('--class', 'btn')
const SELECTOR = argOf('--selector', null)
const DUMP = argv.includes('--dump')

const norm = (s) => s.replace(/\s+/g, ' ').replace(/'/g, '"').trim()
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

// 精确类名 + 伪类；`(?![-\w])` 防止 `.card` 匹配到 `.card-head`、`.btn` 匹配到 `.btn-sm`。
// 变体（btn-primary 等）用 --class 单独跑。
// --selector 用于后代/状态选择器（如 ".tabs button"、".tabs button.is-active"），
// 只做字面量精确匹配，不做通配。
//
// --class 还需覆盖 `.chip.chip-info` 这类无空格的复合选择器（历史上用来提权覆盖变体）。
// 判定规则：取最后一个复合段，段内必须含目标类、且不含裸元素（含裸元素说明是子元素规则，
// 如 `.course-head-meta span.course-status.chip-ok`）；目标类必须是段内最具体的变体标识，
// 否则 `.chip` 会把 `.chip-info` / `.chip-hot` 一并吞掉。
const TARGET = SELECTOR
  ? new RegExp(`^body\\[data-app="ui"\\] ${esc(norm(SELECTOR))}$`)
  : null
const CLASS_RX = new RegExp(`\\.${esc(CLASS)}(?![-\\w])`)

function lastCompound(sel) {
  const rest = sel.replace(/^body\[data-app="ui"\]\s*/, '')
  return rest.split(/\s+/).filter(Boolean).pop() || ''
}

function hit(sel) {
  if (TARGET) return TARGET.test(sel)
  if (!sel.startsWith('body[data-app="ui"]')) return false
  const seg = lastCompound(sel)
  if (!seg || !CLASS_RX.test(seg)) return false
  const bare = seg
    .replace(/\.[\w-]+/g, '')
    .replace(/\[[^\]]*\]/g, '')
    .replace(/::?[a-z-]+(?:\([^)]*\))?/gi, '')
    .replace(/[>~+]/g, '')
  if (/[a-z]/i.test(bare)) return false
  const classes = (seg.match(/\.[\w-]+/g) || []).map((s) => s.slice(1))
  return !classes.some((c) => c !== CLASS && c.startsWith(`${CLASS}-`))
}

function specificity(sel) {
  const ids = (sel.match(/#[\w-]+/g) || []).length
  const cls =
    (sel.match(/\.[\w-]+/g) || []).length +
    (sel.match(/\[[^\]]+\]/g) || []).length +
    (sel.match(/(?:::?)[\w-]+(?!\()/g) || []).length
  const elems = (sel.match(/(^|[\s>+~])[a-z][\w-]*/g) || []).length
  return ids * 10000 + cls * 100 + elems
}

// 简写属性会重置其长写子属性（CSS 层叠规则）。不处理会得出「border-color 丢失」之类的假差异。
const SHORTHAND = {
  border: [
    'border-top',
    'border-right',
    'border-bottom',
    'border-left',
    'border-color',
    'border-width',
    'border-style',
  ],
  background: [
    'background-color',
    'background-image',
    'background-position',
    'background-repeat',
    'background-size',
    'background-attachment',
    'background-clip',
    'background-origin',
  ],
  'border-radius': [],
  margin: ['margin-top', 'margin-right', 'margin-bottom', 'margin-left'],
  padding: ['padding-top', 'padding-right', 'padding-bottom', 'padding-left'],
}

function resolve(sources) {
  const rows = []
  let order = 0
  for (const { file, css } of sources) {
    let root
    try {
      root = postcss.parse(css, { from: file })
    } catch (e) {
      console.error(`PARSE FAIL ${file}: ${e.reason} @line ${e.line}`)
      process.exitCode = 2
      continue
    }
    root.walkRules((rule) => {
      order += 1
      const decls = {}
      rule.walkDecls((d) => {
        const value = d.value.replace(/\s+/g, ' ').trim()
        decls[d.prop] = value
        const subs = SHORTHAND[d.prop]
        if (subs) for (const sub of subs) decls[sub] = `(由 ${d.prop} 简写重置)`
      })
      if (!Object.keys(decls).length) return
      // 一条规则可能写成 `A, B, C { … }`，拆分后逐个判断命中，声明对各分支共享。
      for (const part of rule.selector.split(',')) {
        const sel = norm(part)
        if (!hit(sel)) continue
        rows.push({ sel, spec: specificity(sel), order, decls, file })
      }
    })
  }
  // 同名选择器出现在不同文件时各自按自己的 order 参与层叠，不能合并，
  // 否则会把前一层的声明“提权”到后一层的位置，产生假阳性。
  const final_ = new Map()
  for (const r of rows) {
    for (const [prop, value] of Object.entries(r.decls)) {
      const cur = final_.get(prop)
      if (!cur || r.spec > cur.spec || (r.spec === cur.spec && r.order >= cur.order)) {
        final_.set(prop, { value, spec: r.spec, order: r.order, sel: r.sel, file: r.file })
      }
    }
  }
  return final_
}

const fromRef = (ref) =>
  LAYERS.map((rel) => ({
    file: `${ref}:${path.basename(rel)}`,
    css: execSync(`git -C "${ROOT}" show ${ref}:${rel}`, { encoding: 'utf8', maxBuffer: 1 << 26 }),
  }))

const fromWork = () =>
  LAYERS.map((rel) => ({
    file: path.basename(rel),
    css: fs.readFileSync(path.join(ROOT, rel), 'utf8'),
  }))

const a = resolve(fromRef(REF))
const b = resolve(fromWork())

if (DUMP) {
  for (const [tag, m] of [
    [REF, a],
    ['WORK', b],
  ]) {
    console.log(`==== ${tag} ====`)
    for (const [prop, v] of [...m.entries()].sort()) {
      console.log(`  ${prop} = ${v.value}  [spec ${v.spec} order ${v.order} ${v.sel} @ ${v.file}]`)
    }
  }
  process.exit(0)
}

const diffs = []
for (const prop of [...new Set([...a.keys(), ...b.keys()])].sort()) {
  const va = a.get(prop)
  const vb = b.get(prop)
  if (!va && vb) diffs.push(`+ ${prop}: ${vb.value}   (新增，来自 ${vb.sel} @ ${vb.file})`)
  else if (va && !vb) diffs.push(`- ${prop}: ${va.value}   (丢失，原来自 ${va.sel} @ ${va.file})`)
  else if (va.value !== vb.value)
    diffs.push(`~ ${prop}: "${va.value}" -> "${vb.value}"   (${va.file} -> ${vb.file})`)
}

console.log(`${REF} 属性数 = ${a.size}，当前属性数 = ${b.size}`)
if (diffs.length === 0) {
  console.log('RESULT: 等价（最终生效声明逐属性一致）')
} else {
  console.log(`RESULT: ${diffs.length} 处差异`)
  diffs.forEach((d) => console.log('  ' + d))
  process.exit(1)
}
