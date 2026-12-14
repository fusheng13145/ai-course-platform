import { describe, expect, it } from 'vitest'
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { join } from 'node:path'

/**
 * 界面文案纪律守卫（2026-11-17）。
 *
 * 设计法只有一句：**页面靠布局自解释，不靠解释性文字**。
 *  1. 一页 = 标题 + 动作 + 内容；没有 kicker、副标题、卡内提示段。
 *  2. 文案只承载动作标签、数据、以及改不了的事实（不可撤回/仅查询）。
 *  3. 空态一行，错误态一行 + 重试。
 *
 * 这里钉住的是「解释层」这一类实现：它们一被加回来，页面就会重新长出注释式段落，
 * 而这类段落只能靠人眼判断真假。数据字段（note/meta/warning）不在此列。
 */
const UI_DIR = join(__dirname, '../..')

/** 退役的「解释层」类名：渲染出来即违规 */
const RETIRED_CLASSES = [
  'page-kicker',
  'page-sub',
  'card-kicker',
  'card-sub',
  'card-hint',
  'ai-caveat',
  'eyebrow',
  'lede',
  'av-story',
  'av-feat',
  'av-motto',
  'av-note',
  'av-context',
  'practice-subtitle',
  'toc-note',
  'kg-guide',
  // 2026-12-05 四代样式清理：以下类名对应的旧代样式已整条删除（见
  // docs/前端样式清理清单-2026-12-05.md），渲染出来即说明旧壳层回流。
  'course-dock',
  'course-dock-head',
  'course-tab',
  'course-tab-group',
  'course-tab-rail',
  'course-filters',
  'course-filter',
  'course-grid',
  'course-row',
  'course-cover',
  'course-info',
  'course-meta',
  'course-bar',
  'course-progress',
  'course-list',
  'course-overview-grid',
  'course-toolbar-row',
  'course-mobile-tabs',
  'course-nav-card',
  'course-nav-pin',
  'course-nav-title',
  'course-head-side',
  'admin-course-head',
  'reader-panel',
  'reader-layout',
  'reader-pane',
  'reader-title',
  'reader-actions',
  'reader-meta',
  'chapter-item',
  'chapter-list',
  'chapter-rail',
  'chapter-row',
  'breadcrumb-line',
  'hv-panel',
  'hv-panel-head',
  'hv-panel-body',
  'hv-shortcut',
  'hv-shortcut-grid',
  'hv-shortcut-icon',
  'hv-weak',
  'hv-weak-list',
  'hv-chart',
  'hv-ai',
  'hv-meters',
  'hv-bar-track',
  'hv-meter-track',
  'brand-text',
  'role-switch',
  'nav-index',
  'caveat',
  'hero-actions',
  'module-grid',
  'module-head',
  'module-actions',
  'btn-tonal',
  'btn-text',
  'btn-lg',
  'stat-ok',
  'stat-warn',
  'exam-result',
  'exam-count',
  'exam-body',
  'grade-legend',
  'grade-table',
  'msg-avatar',
  'msg-bubble',
  'chat-form',
  'source-ico',
  'proctor-actions',
  'q-actions',
  'workflow-step',
  'peek-panel',
  'peek-head',
  'peek-actions',
  'simple-list',
  'mini-class',
  'queue-list',
  'queue-item',
  'queue-main',
  'queue-next',
  'feed-list',
  'feed-main',
  'feed-dot',
  'dash-grid',
  'graph-layout',
  'graph-node',
  'ai-layout',
  'sheet-btn',
  'side-card',
  'profile-stat-label',
  'modal-card',
  'empty-note',
  'cjs',
  'hv-course-mark',
  'sh-course-icon',
  'sh-ai-mark',
  'cf-cover',
  'cf-mark',
  'cf-body',
  'course-chips',
  'fact',
  'confirm-card',
  'modal-scrim',
  'palette-scrim',
  'notif-scrim',
  'pending-row',
  'list-row',
  'queue-row',
  'course-add-card',
  'course-panel',
  'course-title',
  'course-tab-more',
  'course-more-item',
  'rail-note',
  'context-home',
  'chip-hot',
  'course-hero-mark',
  'sh-stat',
  'sh-stat-main',
  'sh-stat-icon',
  'sh-stat-value',
  'kg-kpi-value',
  'tag-chip',
  'ca-focus',
  'ca-index',
  'ca-tools',
  'is-full',
]

/** 曾写死在侧栏的机构 / 学期假数据：任何源码文件都不得再出现 */
const FORBIDDEN_LITERALS = ['校级治理', '教师空间 · 2026 秋', '学生空间 · 2026 秋']

function walk(dir: string, allow: RegExp): string[] {
  const out: string[] = []
  for (const name of readdirSync(dir)) {
    const full = join(dir, name)
    if (statSync(full).isDirectory()) {
      out.push(...walk(full, allow))
      continue
    }
    if (allow.test(name) && !name.endsWith('.test.ts')) out.push(full)
  }
  return out
}

/** 只取模板段：script 里的注释与类型名不算「渲染」 */
function templateOf(vue: string): string {
  const cut = vue.indexOf('<script')
  return cut === -1 ? vue : vue.slice(0, cut)
}

/** 扫描解释层类名与假数据；阴性对照用同一函数 */
export function scanCopyLaw(files: Array<{ path: string; template: string }>): string[] {
  const hits: string[] = []
  for (const file of files) {
    for (const name of RETIRED_CLASSES) {
      // 类名边界：后一个字符不能是字母、数字或连字符。
      // 原用 \b 时，\b 把 '-' 当作非单词字符 → 'course-tab' 会误命中
      // 'course-tab-bar'、'course-tab-actions' 这类**仍在用**的活类名
      // （连字符类名在 CSS 里是同一个标识符的一部分，不是前缀关系）。
      const pattern = new RegExp(`class="[^"]*(?<![A-Za-z0-9_-])${name}(?![A-Za-z0-9_-])`)
      if (pattern.test(file.template)) hits.push(`${file.path}: ${name}`)
    }
    for (const literal of FORBIDDEN_LITERALS) {
      if (file.template.includes(literal)) hits.push(`${file.path}: ${literal}`)
    }
  }
  return hits
}

describe('界面文案纪律：布局自解释，不加解释层', () => {
  it('模板里不再出现 kicker / 副标题 / 卡内提示段等解释层类名', () => {
    const files = walk(UI_DIR, /\.vue$/).map((path) => ({
      path,
      template: templateOf(readFileSync(path, 'utf8')),
    }))
    expect(files.length, '未扫到任何 .vue 模板').toBeGreaterThan(20)
    const hits = scanCopyLaw(files)
    expect(hits, `解释层类名被重新引入：\n${hits.join('\n')}`).toEqual([])
  })

  it('阴性对照：塞回一个副标题或假机构名时，这条守卫必须判红', () => {
    const clean = [{ path: 'a.vue', template: '<h1>课程</h1>\n' }]
    expect(scanCopyLaw(clean)).toEqual([])
    expect(scanCopyLaw([{ path: 'b.vue', template: '<p class="page-sub">说明</p>' }])).toHaveLength(
      1,
    )
    expect(scanCopyLaw([{ path: 'c.vue', template: '<b>校级治理</b>' }])).toHaveLength(1)
  })

  it('阴性对照：四代清理掉的旧壳层类名被渲染出来时必须判红', () => {
    // 逐个抽查：这些类名对应的旧代样式已整条删除（docs/前端样式清理清单-2026-12-05.md），
    // 一旦被重新用上，说明旧壳层回流了。
    for (const name of ['course-dock', 'reader-panel', 'hv-shortcut', 'course-tab-group']) {
      const hits = scanCopyLaw([{ path: 'x.vue', template: `<div class="${name}">旧壳层</div>` }])
      expect(hits, `${name} 被渲染出来却没有判红`).toHaveLength(1)
    }
    // 反向：前缀相同的**活**类名不得误报
    // （'course-tab' 不该命中 'course-tab-bar'：连字符类名是同一个标识符的一部分）
    expect(
      scanCopyLaw([{ path: 'y.vue', template: '<div class="course-tab-bar">活类名</div>' }]),
      'course-tab 误报了仍在使用的 course-tab-bar',
    ).toEqual([])
    expect(
      scanCopyLaw([{ path: 'z.vue', template: '<div class="sh-course-grid">活类名</div>' }]),
      'course-grid 误报了仍在使用的 sh-course-grid',
    ).toEqual([])
  })

  it('PageHead 只有 title 一个输入，没有副标题 / kicker 参数', () => {
    const pageHead = readFileSync(join(UI_DIR, 'design', 'components', 'PageHead.vue'), 'utf8')
    const props = pageHead.match(/defineProps<[\s\S]*?>\(\)/)
    expect(props, 'PageHead 没有定义 props').toBeTruthy()
    expect(props?.[0]).toContain('title: string')
    expect(props?.[0], 'PageHead 又长出了副标题参数').not.toMatch(/subtitle|kicker|desc/)
  })

  it('页面定义不再携带从未渲染的描述字段', () => {
    const nav = readFileSync(join(UI_DIR, 'app', 'navigation', 'nav.ts'), 'utf8')
    expect(nav, 'PageDef 又加回了 desc').not.toMatch(/\bdesc\b/)
  })
})
