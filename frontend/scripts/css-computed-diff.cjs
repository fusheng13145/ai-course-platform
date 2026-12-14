/* 计算样式等价性取证：用真实 Chromium 载入九层 CSS，对代表性 DOM 取浏览器最终计算样式，
   与 HEAD（或 --ref 指定 ref）逐属性比对。用于「收敛后渲染零变化」的硬证据——
   css-layer-diff.cjs 只解析声明与层叠，无法覆盖选择器交集（如裸 select 与 .input 类同时命中）、
   简写重置、UA 默认值与 var() 求值，这一层只能交给浏览器。

   用法：
     node scripts/css-computed-diff.cjs                    # HEAD vs 工作树，浅色，全部场景
     node scripts/css-computed-diff.cjs --theme dark       # 深色
     node scripts/css-computed-diff.cjs --scenario shell    # 只跑一个场景
     node scripts/css-computed-diff.cjs --json             # 打印两边读数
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
const ONLY = argOf('--scenario', null)
const VIEWPORT = Number(argOf('--viewport', '1440'))
const JSON_OUT = argv.includes('--json')

const LAYERS = [
  'src/design/styles/theme.css',
  'src/design/styles/app.css',
  'src/design/styles/components/buttons.css',
  'src/design/styles/redesign.css',
  'src/design/styles/foundation.css',
  'src/design/styles/workbench.css',
  'src/design/styles/auth.css',
  'src/design/styles/space.css',
  'src/design/styles/motion.css',
]

const BOX = [
  'display',
  'position',
  'width',
  'height',
  'min-height',
  'max-height',
  'max-width',
  'margin-top',
  'margin-right',
  'margin-bottom',
  'margin-left',
  'padding-top',
  'padding-right',
  'padding-bottom',
  'padding-left',
  'gap',
  'flex-direction',
  'flex-wrap',
  'align-items',
  'justify-content',
  'grid-template-columns',
  'grid-template-rows',
  'grid-template-areas',
  'grid-area',
  'top',
  'right',
  'bottom',
  'left',
  'z-index',
  'overflow',
  'border-top-width',
  'border-top-style',
  'border-top-color',
  'border-top-left-radius',
  'background-color',
  'color',
  'font-family',
  'font-size',
  'font-weight',
  'line-height',
  'letter-spacing',
  'text-align',
  'box-shadow',
  'opacity',
  'cursor',
  'transform',
  'transition-property',
  'transition-duration',
  'outline-style',
  'outline-color',
]

const SIDENAV = `
<aside class="sidenav" aria-label="主导航">
  <div class="nav-rail-head"><span class="rail-label">课程</span><button class="side-collapse" type="button">折叠</button></div>
  <div class="nav-scroll">
    <button class="rail-back" type="button"><span>返回课程</span></button>
    <div class="rail-course is-active"><span class="rail-course-mark">CN</span><strong class="rail-course-name">计算机网络</strong></div>
    <nav class="rail-tabs" aria-label="课程功能">
      <div class="rail-tabs-head">课程功能</div>
      <div class="rail-tab-group">
        <div class="rail-tab-group-label">学习</div>
        <button class="rail-tab is-active" type="button"><span class="rail-tab-label">章节</span></button>
        <button class="rail-tab" type="button"><span class="rail-tab-label">作业</span></button>
      </div>
    </nav>
    <div class="nav-group">
      <div class="nav-group-label">本周</div>
      <a class="nav-item is-active" href="#"><i class="icon"></i><span class="nav-label">课程首页</span><span class="nav-badge">3</span></a>
      <a class="nav-item" href="#"><i class="icon"></i><span class="nav-label">作业</span></a>
    </div>
  </div>
</aside>`

const COURSE = `
<div class="page-head"><h1>课程</h1><div class="page-head-actions"><button class="btn btn-primary">新建</button></div></div>
<div class="course-head">
  <div class="course-head-main">
    <div class="course-title-line"><h2>计算机网络</h2><span class="chip chip-ok">进行中</span></div>
    <div class="course-head-meta"><span>4178</span><span>5 名学生</span><span class="chip chip-info">8 章</span></div>
    <div class="course-progress-row"><div class="course-continue">继续学习</div></div>
  </div>
  <button class="course-back">返回</button>
</div>
<div class="course-body">
  <div class="hv-stats">
    <div class="hv-stat"><span class="hv-stat-note">本周学习</span><b>42</b></div>
    <div class="hv-stat"><span class="hv-stat-note">完成率</span><b>78%</b></div>
  </div>
  <div class="stat-grid">
    <div class="stat"><div class="card-head"><span>知识点</span><i class="stat-icon"></i></div><div class="stat-value">59</div><div class="stat-label">覆盖</div></div>
  </div>
  <div class="hv-course-grid">
    <div class="hv-course"><span class="hv-course-name">TCP 三次握手</span><span class="hv-course-meta">第 3 章</span><div class="hv-course-bar"><i style="width:60%"></i></div></div>
    <div class="cf"><span>实验一</span></div>
  </div>
  <div class="callout">提示文本</div>
  <div class="empty-state"><b>暂无内容</b></div>
</div>`

const TABLE = `
<div class="page-head"><h1>学生</h1><div class="page-head-main"><div class="filter-row"><div class="table-search"><input placeholder="搜索"></div></div></div></div>
<div class="page-tabs"><button class="is-active">全部</button><button>待批</button></div>
<div class="table-card">
  <div class="table-tools"><span class="search-label">筛选</span></div>
  <div class="table-wrap">
    <table><thead><tr><th>姓名</th><th>状态</th></tr></thead>
    <tbody><tr><td>张三</td><td><span class="cell-sub">已提交</span></td></tr></tbody></table>
  </div>
  <div class="pager"><button>上一页</button><span>1 / 3</span><button>下一页</button></div>
</div>
<div class="module"><h3>模块</h3></div>`

const OVERLAY = `
<div class="notif-dot"></div>
<div class="palette"><input class="input" placeholder="搜索命令"></div>
<div class="notif-drawer"><div class="card"><div class="card-head"><span>通知</span></div></div></div>`

const SCENARIOS = {
  form: {
    body: [
      '<input class="input">',
      '<textarea class="textarea"></textarea>',
      '<select class="select"><option>a</option></select>',
      '<select><option>a</option></select>',
      '<select class="input"><option>a</option></select>',
      '<div class="field"><input></div>',
      '<div class="field"><select><option>a</option></select></div>',
      '<div class="field"><textarea></textarea></div>',
      '<div class="field"><input class="input"></div>',
      '<div class="field"><select class="select"><option>a</option></select></div>',
      '<div class="field"><textarea class="textarea"></textarea></div>',
      '<input class="input" disabled>',
      '<select disabled><option>a</option></select>',
      '<div class="table-search"><input></div>',
      '<div class="setting-form"><input></div>',
      '<div class="setting-form"><select><option>a</option></select></div>',
      '<div class="page-head-actions"><select><option>a</option></select></div>',
      '<div class="course-filter"><select><option>a</option></select></div>',
    ].join('\n'),
    targets: ['input', 'textarea', 'select'],
    perTarget: true,
  },
  shell: {
    body: `<div class="shell">
  <header class="topbar">
    <button class="topbar-brand" type="button"><span class="topbar-brand-word">泛知助教</span></button>
    <span class="topbar-brand-divider"></span>
    <div class="topbar-context"><span class="context-group">课程</span><span class="context-sep">/</span><strong class="context-page">计算机网络</strong></div>
    <div class="topbar-search"><button class="search-trigger" type="button"><span class="search-label">搜索课程</span></button></div>
    <div class="topbar-actions">
      <button class="icon-btn" type="button"><i class="icon"></i></button>
      <button class="ai-trigger" type="button">AI</button>
      <button class="icon-btn notif-btn" type="button"><span class="notif-dot"></span></button>
      <a class="user-chip" href="#"><span class="user-avatar">李</span></a>
    </div>
  </header>
  <div class="layout">
    ${SIDENAV}
    <main class="main" tabindex="-1"><div class="main-inner">内容</div></main>
  </div>
</div>`,
    targets: [
      'shell',
      'topbar',
      'topbar-brand',
      'topbar-context',
      'search-trigger',
      'topbar-search',
      'user-chip',
      'user-avatar',
      'topbar-actions',
      'ai-trigger',
      'side-collapse',
      'sidenav',
      'nav-rail-head',
      'rail-back',
      'rail-tabs-head',
      'nav-group',
      'nav-group-label',
      'nav-item',
      'nav-badge',
      'rail-tab',
      'rail-tab-group',
      'rail-tab-group-label',
      'rail-course',
      'main',
      'main-inner',
      'nav-scroll',
      'icon',
    ],
  },
  course: {
    body: `<div class="shell"><div class="layout"><main class="main" tabindex="-1"><div class="main-inner">${COURSE}</div></main></div></div>`,
    targets: [
      'page-head',
      'page-head-actions',
      'course-head',
      'course-head-main',
      'course-title-line',
      'course-head-meta',
      'course-progress-row',
      'course-continue',
      'course-back',
      'course-body',
      'hv-stats',
      'hv-stat',
      'hv-stat-note',
      'stat-grid',
      'stat',
      'card-head',
      'stat-icon',
      'stat-value',
      'stat-label',
      'hv-course-grid',
      'hv-course',
      'hv-course-name',
      'hv-course-meta',
      'hv-course-bar',
      'cf',
      'callout',
      'empty-state',
      'chip',
    ],
  },
  table: {
    body: `<div class="shell"><div class="layout"><main class="main" tabindex="-1"><div class="main-inner">${TABLE}</div></main></div></div>`,
    targets: [
      'page-head',
      'page-head-main',
      'filter-row',
      'table-search',
      'page-tabs',
      'table-card',
      'table-tools',
      'search-label',
      'table-wrap',
      'cell-sub',
      'pager',
      'module',
    ],
  },
  overlay: {
    body: `<div class="shell"><div class="layout"><main class="main" tabindex="-1"><div class="main-inner">${OVERLAY}</div></main></div></div>`,
    targets: ['notif-dot', 'palette', 'notif-drawer', 'card', 'card-head', 'input'],
  },
}

const readCss = (rel, fromWork) =>
  fromWork
    ? fs.readFileSync(path.join(ROOT, rel), 'utf8')
    : execSync(`git -C "${ROOT}" show ${REF}:frontend/${rel}`, {
        encoding: 'utf8',
        maxBuffer: 1 << 26,
      })

async function measure(browser, fromWork, name) {
  const sc = SCENARIOS[name]
  const page = await browser.newPage({ viewport: { width: VIEWPORT, height: 900 } })
  await page.setContent(`<!doctype html><html><head><meta charset="utf-8"></head>
<body data-app="ui">${sc.body}</body></html>`)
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
    ({ targets, props, perTarget }) => {
      const grab = (el) => {
        const cs = getComputedStyle(el)
        const o = {}
        for (const p of props) o[p] = cs.getPropertyValue(p)
        return o
      }
      const res = {}
      if (perTarget) {
        targets.forEach((sel, i) => {
          const el = document.querySelectorAll(sel)[0]
          if (!el) return
          res[`${sel}#0`] = grab(el)
          el.focus()
          res[`${sel}#0:focus`] = grab(el)
          el.blur()
          void i
        })
      } else {
        for (const cls of targets) {
          const el = document.querySelector(`.${cls}`)
          if (!el) {
            res[`${cls}:missing`] = {}
            continue
          }
          res[cls] = grab(el)
        }
      }
      return res
    },
    { targets: sc.targets, props: BOX, perTarget: !!sc.perTarget },
  )
  await page.close()
  return out
}

;(async () => {
  const names = ONLY ? [ONLY] : Object.keys(SCENARIOS)
  const browser = await chromium.launch()
  try {
    const diffs = []
    let samples = 0
    for (const name of names) {
      const before = await measure(browser, false, name)
      const after = await measure(browser, true, name)
      const keys = new Set([...Object.keys(before), ...Object.keys(after)])
      samples += [...keys].length
      for (const key of keys) {
        const a = before[key]
        const b = after[key]
        if (!a || !b) {
          diffs.push(`[${name}] ${key}：一侧缺失`)
          continue
        }
        if (Object.keys(a).length === 0 && Object.keys(b).length === 0) {
          diffs.push(`[${name}] ${key}：两侧均未找到元素`)
          continue
        }
        for (const prop of BOX) {
          if (a[prop] !== b[prop])
            diffs.push(`[${name}] ${key} ${prop}: "${a[prop]}" -> "${b[prop]}"`)
        }
      }
    }
    if (JSON_OUT) {
      console.log(JSON.stringify({ ref: REF, theme: THEME, scenarios: names, diffs }, null, 1))
      return
    }
    console.log(
      `采样 ${names.length} 个场景 / ${samples} 个元素 × ${BOX.length} 属性（${THEME}，视口 ${VIEWPORT}×900）`,
    )
    if (diffs.length === 0) {
      console.log('RESULT: 等价（浏览器计算样式逐属性一致）')
    } else {
      console.log(`RESULT: ${diffs.length} 处差异`)
      diffs.slice(0, 60).forEach((d) => console.log('  ' + d))
      process.exitCode = 1
    }
  } finally {
    await browser.close()
  }
})()
