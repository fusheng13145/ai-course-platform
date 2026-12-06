/* 计算样式等价性取证：用真实 Chromium 载入九层 CSS，对一组示例控件取浏览器最终计算样式，
   与 HEAD（或 --ref 指定 ref）逐属性比对。用于「收敛后渲染零变化」的硬证据——
   css-layer-diff.cjs 只解析声明与层叠，无法覆盖选择器交集（如裸 select 与 .input 类同时命中）、
   简写重置、UA 默认值与 var() 求值，这一层只能交给浏览器。

   用法：
     node scripts/css-computed-diff.cjs                 # HEAD vs 工作树，浅色
     node scripts/css-computed-diff.cjs --theme dark    # 深色
     node scripts/css-computed-diff.cjs --json          # 打印两边读数
   退出码：0 等价，1 有差异，2 解析/启动失败。 */
const { chromium } = require('playwright')
const { execSync } = require('node:child_process')
const fs = require('node:fs')
const path = require('node:path')

const ROOT = path.resolve(__dirname, '..')
const argv = process.argv.slice(2)
const argOf = (name, fallback) => {
  const i = argv.indexOf(name)
  return i >= 0 && argv[i + 1] ? argv[i + 1] : fallback
}
const REF = argOf('--ref', 'HEAD')
const THEME = argOf('--theme', 'light')
const JSON_OUT = argv.includes('--json')

const LAYERS = [
  'src/ui/styles/theme.css',
  'src/ui/styles/app.css',
  'src/ui/styles/components/buttons.css',
  'src/ui/styles/redesign.css',
  'src/ui/styles/foundation.css',
  'src/ui/styles/workbench.css',
  'src/ui/styles/auth.css',
  'src/ui/styles/space.css',
  'src/ui/styles/motion.css',
]

// 覆盖表单控件的全部分支：类控件 / 裸元素 / .field 内带类与不带类 / 禁用 / 上下文容器。
const SAMPLES = [
  ['e1', '<input class="input">'],
  ['e2', '<textarea class="textarea"></textarea>'],
  ['e3', '<select class="select"><option>a</option></select>'],
  ['e4', '<select><option>a</option></select>'],
  ['e5', '<select class="input"><option>a</option></select>'],
  ['e6', '<div class="field"><input></div>'],
  ['e7', '<div class="field"><select><option>a</option></select></div>'],
  ['e8', '<div class="field"><textarea></textarea></div>'],
  ['e9', '<div class="field"><input class="input"></div>'],
  ['e10', '<div class="field"><select class="select"><option>a</option></select></div>'],
  ['e11', '<div class="field"><textarea class="textarea"></textarea></div>'],
  ['e12', '<input class="input" disabled>'],
  ['e13', '<select disabled><option>a</option></select>'],
  ['e14', '<div class="table-search"><input></div>'],
  ['e15', '<div class="setting-form"><input></div>'],
  ['e16', '<div class="setting-form"><select><option>a</option></select></div>'],
  ['e17', '<div class="page-head-actions"><select><option>a</option></select></div>'],
  ['e18', '<div class="course-filter"><select><option>a</option></select></div>'],
]

const PROPS = [
  'border-top-width',
  'border-top-style',
  'border-top-color',
  'border-radius',
  'background-color',
  'color',
  'font-size',
  'min-height',
  'padding-top',
  'padding-left',
  'outline-style',
  'outline-color',
  'line-height',
  'box-shadow',
  'transition-property',
  'transition-duration',
]

const readCss = (rel, fromWork) =>
  fromWork
    ? fs.readFileSync(path.join(ROOT, rel), 'utf8')
    : execSync(`git -C "${ROOT}" show ${REF}:frontend/${rel}`, {
        encoding: 'utf8',
        maxBuffer: 1 << 26,
      })

async function measure(browser, fromWork) {
  const page = await browser.newPage()
  const body = SAMPLES.map(([id, html]) => {
    const tag = html.match(/^<(\w+)/)[1]
    return html.includes('id=') ? html : html.replace(`<${tag}`, `<${tag} id="${id}"`)
  }).join('\n')
  await page.setContent(`<!doctype html><html><head><meta charset="utf-8"></head>
<body data-app="ui">${body}</body></html>`)
  if (THEME === 'dark') {
    await page.evaluate(() => {
      document.documentElement.dataset.theme = 'dark'
    })
  }
  for (const rel of LAYERS) await page.addStyleTag({ content: readCss(rel, fromWork) })
  // 过渡会把中间插值读成「差异」，取样前统一关掉。
  await page.addStyleTag({
    content: '*, *::before, *::after { transition: none !important; animation: none !important; }',
  })
  const out = await page.evaluate(
    ({ ids, props }) => {
      const grab = (el) => {
        const cs = getComputedStyle(el)
        const o = {}
        for (const p of props) o[p] = cs.getPropertyValue(p)
        return o
      }
      const res = {}
      for (const id of ids) {
        const el = document.getElementById(id)
        res[`${id}:base`] = grab(el)
        el.focus()
        res[`${id}:focus`] = grab(el)
        el.blur()
      }
      return res
    },
    { ids: SAMPLES.map((s) => s[0]), props: PROPS },
  )
  await page.close()
  return out
}

;(async () => {
  const browser = await chromium.launch()
  try {
    const before = await measure(browser, false)
    const after = await measure(browser, true)
    if (JSON_OUT) {
      console.log(JSON.stringify({ [REF]: before, WORK: after }, null, 1))
      return
    }
    const diffs = []
    for (const key of new Set([...Object.keys(before), ...Object.keys(after)])) {
      const a = before[key]
      const b = after[key]
      if (!a || !b) {
        diffs.push(`${key}：一侧缺失`)
        continue
      }
      for (const prop of PROPS) {
        if (a[prop] !== b[prop])
          diffs.push(`${key} ${prop}: "${a[prop]}" -> "${b[prop]}"`)
      }
    }
    console.log(`采样 ${SAMPLES.length} 个控件 × base/focus × ${PROPS.length} 属性（${THEME}）`)
    if (diffs.length === 0) {
      console.log('RESULT: 等价（浏览器计算样式逐属性一致）')
    } else {
      console.log(`RESULT: ${diffs.length} 处差异`)
      diffs.forEach((d) => console.log('  ' + d))
      process.exitCode = 1
    }
  } finally {
    await browser.close()
  }
})()
