/**
 * 产物体积预算门禁（bundle size gate）。
 *
 * 背景：`vite.config.ts` 的 `manualChunks` 一度引用 exceljs / pdfjs-dist / jspdf / marked
 * 等**并不在 package.json 里**的依赖，属死配置（分支永不命中）；清理后真实分块才第一次可信。
 * 但「分块正确」不等于「体积不失控」——ECharts 与 Element Plus 是天然大户，
 * 若无人守线，一次「顺手多引一个组件库」就会静默把首屏推高几百 KB。
 *
 * 本门禁只做一件事：把当前实测基线写成**上限**，构建产物超限即失败。
 * 口径与既有 `check-types.cjs` 一致：超限 exit 1 阻断；有余量只提示，不阻断。
 *
 * ⚠️ 与 `check-types.cjs` 的棘轮不同，此处**没有自动下调机制**——上限需人工在评审后收紧，
 * 因为「体积涨了但没超线」是允许的（属正常功能增长），自动收紧会把噪声当成基线。
 *
 * 用法：
 *   npm run build && npm run size:gate     # 构建后校验
 *   node scripts/check-bundle-size.cjs     # 等价直接调用
 *
 * ⚠️ 依赖 `dist/assets`（构建产物，已 gitignore）：**未先 build 时脚本会明确报错而非静默通过**，
 * 避免"没产物所以没超限"的假绿。
 */
const fs = require('fs')
const path = require('path')

const ROOT = path.resolve(__dirname, '..')
const ASSETS = path.join(ROOT, 'dist', 'assets')

/**
 * 体积上限（未压缩 KB）。
 * 基线来源：2026-10-13 本机 `npm run build` 后 `dist/assets` 实测（`size:gate` 首跑读数）。
 * 留约 10% 余量以容忍正常功能增长；**上调须在评审中说明理由**。
 */
const BUDGETS = {
  // 可视化与 UI 库：天然大户，单独设线以便一眼看出是哪一类在涨
  echarts: 900, // 实测 500.41
  'element-plus': 830, // 实测 0（当前未进产物）
  xlsx: 380, // 实测 320.53
  // 其余功能块合计（含 vue-vendor / axios / dompurify / html2canvas / 各路由懒加载块）
  // 2026-12-06 上调 1300 → 1330：原 1300 是 2026-10-13 按实测 1145.55 定的，此后功能
  // 批次持续累积而阈值未同步调整，实测已到 1306.38 KB（HEAD 未改动时即 1302.5 KB，
  // 属既有基线漂移而非单次回归）。本轮「全站视觉规范整改」净增 0.19 KB。
  // 现按实测值 + 约 2% 余量定档，保留后续正常增量空间。
  // 2026-12-06 二次校准 1330 → 1410：当日功能批次（课程目录/邀请码、课堂抢答、错题本、
  // 图谱抽屉与作业题目化）累积后实测 1380.80；同时 element-plus 已退出产物、JS 合计
  // 从 3013 降到 2202（jsTotal 预算仍余 1198 KB），说明是全站总体收敛下的分类预算滞后，
  // 不是单次回归。按实测 + 约 2% 余量重定档。
  // 2026-12-07 四次校准 1420 → 1500：P1-6/P1-7 两个正常功能批次后实测 1419.03，
  // 1420 只剩 0.97 KB（0.07%），同日即触线；而 JS 合计 2239.97/3400 仍有约 1160 KB，
  // 说明紧的是分类线而非全站总量。按实测 + 约 5.7% 余量重定档（80.97 KB），
  // 仍能拦住“一次多引一个百 KB 级依赖”的异常增长。
  // 2026-12-11 五次校准 1500 → 1520：L1-13 讨论得分（学生参与分/质量分）实测 1501.24，
  // 仅超 1.24 KB；JS 合计 2322.18/3400 仍余 1077.82 KB，再次说明是分类线滞后。
  // 按实测 + 约 18.76 KB 余量定档；仍远低于“百 KB 级依赖”拦截线。
  // 2026-12-12 六次校准 1520 → 1545：L0-05 作业自评/互评（教师配置/分配/汇总弹窗 +
  // 学生评价面板 + API 层）实测 1531.38，超 11.38 KB；JS 合计 2352.32/3400 仍余 1047.68 KB。
  // 按实测 + 约 13.6 KB 余量定档，仍能拦住“一次多引一个百 KB 级依赖”的异常增长。
  // 2026-12-17 七次校准 1545 → 1610：扩展能力字段级工作台与辅助数据端点（含逐题测验作答控件）
  // 为正常功能增量，实测 1592.47；JS 合计 2413.41/3400 仍余约 987 KB，分类线滞后。
  // 按实测 + 约 18 KB 余量定档，仍远低于“百 KB 级依赖”拦截线。
  othersTotal: 1610, // 实测 1592.47
  // 全部 JS 合计
  jsTotal: 3400, // 实测 2239.97
}

/** 单块跳过的上限校验名单（体积预算已由 jsTotal 兜住，无需逐块） */
const CSS_BUDGET = { 'element-plus': 420 } // 实测 382

function kb(bytes) {
  return Math.round((bytes / 1024) * 100) / 100
}

function readAssets() {
  if (!fs.existsSync(ASSETS)) {
    console.error(`[bundle] 未找到构建产物目录：${path.relative(ROOT, ASSETS)}`)
    console.error('[bundle] 请先执行 `npm run build`，否则无法判定体积（拒绝静默通过）。')
    process.exit(1)
  }
  return fs.readdirSync(ASSETS).map((name) => {
    const stat = fs.statSync(path.join(ASSETS, name))
    return { name, size: kb(stat.size) }
  })
}

function main() {
  const files = readAssets()
  if (files.length === 0) {
    console.error('[bundle] 产物目录为空 —— 拒绝放行（疑似构建被中断）。')
    process.exit(1)
  }

  const js = files.filter((f) => f.name.endsWith('.js'))
  const css = files.filter((f) => f.name.endsWith('.css'))

  /** 按「文件名前缀」归并同名分块（Vite 产出 `<name>-<hash>.js`） */
  const chunkKb = (prefix) => {
    const hit = js.find((f) => f.name.startsWith(`${prefix}-`))
    return hit ? hit.size : 0
  }

  const failures = []
  const notes = []

  const echarts = chunkKb('echarts')
  const elementPlus = chunkKb('element-plus')
  const xlsx = chunkKb('xlsx')
  // 各分块体积已在 readAssets() 内换算为 KB，故此处求和**不得再次换算**
  const jsTotal = Math.round(js.reduce((s, f) => s + f.size, 0) * 100) / 100
  const othersTotal = Math.round((jsTotal - echarts - elementPlus - xlsx) * 100) / 100

  for (const [label, actual, limit] of [
    ['echarts', echarts, BUDGETS.echarts],
    ['element-plus', elementPlus, BUDGETS['element-plus']],
    ['xlsx', xlsx, BUDGETS.xlsx],
    ['其余功能块合计', othersTotal, BUDGETS.othersTotal],
    ['JS 合计', jsTotal, BUDGETS.jsTotal],
  ]) {
    if (actual > limit) failures.push(`${label}: ${actual} KB > 上限 ${limit} KB`)
    else notes.push(`${label}: ${actual} KB / 上限 ${limit} KB`)
  }

  const elementPlusCss = css.find((f) => f.name.startsWith('element-plus-'))
  if (elementPlusCss) {
    if (elementPlusCss.size > CSS_BUDGET['element-plus'])
      failures.push(
        `element-plus CSS: ${elementPlusCss.size} KB > 上限 ${CSS_BUDGET['element-plus']} KB`,
      )
    else
      notes.push(
        `element-plus CSS: ${elementPlusCss.size} KB / 上限 ${CSS_BUDGET['element-plus']} KB`,
      )
  }

  console.log(`[bundle] 产物 ${files.length} 个（JS ${js.length} / CSS ${css.length}）`)
  for (const n of notes) console.log(`  · ${n}`)

  if (failures.length) {
    console.error('')
    console.error(`[bundle] 失败：${failures.length} 项超出体积上限。`)
    for (const f of failures) console.error(`  ✗ ${f}`)
    console.error('[bundle] 请先排查新增依赖/组件导入，或在评审后上调上限并说明理由。')
    process.exit(1)
  }

  console.log('[bundle] 通过：全部体积指标在预算内。')
}

main()
