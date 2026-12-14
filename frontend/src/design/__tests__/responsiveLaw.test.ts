import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'

/**
 * 窄屏回归守卫（2026-11-19，P-10）。
 *
 * 真实浏览器探针在 360x740 抓到两处横向溢出：教师顶栏多一个 AI 图标、
 * 创建课程表单的 select 以 420px 固有宽度撑破容器。这里把修复钉在源码层，
 * 防止后续改顶栏或表单样式时把两条窄屏规则删回去；像素面仍由 p10 探针负责。
 *
 * 2026-12-06 整块迁移后，这些窄屏覆盖已按基线顺序移入 space.css 末尾，
 * 因此改为「在全部样式层里找媒体块」，只钉语义，不钉承载文件。
 */
const STYLES_DIR = join(__dirname, '../styles')
const FILES = ['app.css', 'space.css', 'workbench.css'].map((f) => join(STYLES_DIR, f))
const ALL = FILES.map((f) => readFileSync(f, 'utf8')).join('\n')

/** 取指定媒体查询的全部块（可能分散在多层），找不到返回空串。 */
function mediaBlocks(css: string, header: string): string {
  const out: string[] = []
  let from = 0
  for (;;) {
    const at = css.indexOf(header, from)
    if (at < 0) break
    const open = css.indexOf('{', at)
    if (open < 0) break
    let depth = 0
    let end = -1
    for (let i = open; i < css.length; i += 1) {
      if (css[i] === '{') depth += 1
      if (css[i] === '}') {
        depth -= 1
        if (depth === 0) {
          end = i + 1
          break
        }
      }
    }
    if (end < 0) break
    out.push(css.slice(open, end))
    from = end
  }
  return out.join('\n')
}

describe('P-10 窄屏回归守卫', () => {
  it('教师顶栏 AI 快捷入口在 620px 以下隐藏', () => {
    const block = mediaBlocks(ALL, '@media (max-width: 620px)')
    expect(block, '缺少 620px 媒体查询').not.toBe('')
    expect(block).toMatch(/\.ai-trigger\s*\{[^}]*display:\s*none/)
  })

  it('表单单列时切断控件固有宽度', () => {
    const block = mediaBlocks(ALL, '@media (max-width: 720px)')
    expect(block, '缺少 720px 媒体查询').not.toBe('')
    expect(block).toMatch(/\.form-grid\s+\.field\s*(?:,[^{]*)?\{[^}]*min-width:\s*0/)
    expect(block).toMatch(/\.form-grid\s+\.field\s*>\s*\.input[^}]*width:\s*100%/)
  })

  it('守卫对缺失规则的合成样本保持阴性', () => {
    const fake = '@media (max-width: 620px) { .topbar { padding: 0; } }'
    expect(mediaBlocks(fake, '@media (max-width: 620px')).not.toBe('')
    expect(mediaBlocks(fake, '@media (max-width: 620px')).not.toMatch(/\.ai-trigger/)
  })
})
