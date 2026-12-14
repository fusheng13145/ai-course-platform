import { describe, expect, it } from 'vitest'
import { readFileSync, readdirSync } from 'node:fs'
import { join, relative } from 'node:path'

/**
 * 层级依赖守卫：shared 是向下基础设施层，不得反向 import app/features/design。
 *
 * 为什么钉这个：结构迁移最容易出现“文件搬完了，依赖方向没搬”——shared 里的一个工具
 * 顺手 import 了 feature 的 API 或 app 的 store，单测仍全绿，但 shared 已不再是可复用层。
 * 这里只扫生产文件（排除 `__tests__`），测试可以自由 mock 上层。
 */
const SRC = join(__dirname, '..', '..')
const SHARED = join(SRC, 'shared')
const UPWARD_IMPORT = /from\s+['"]@\/(?:app|features|design)\//

function sourceFiles(dir: string): string[] {
  const out: string[] = []
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const full = join(dir, entry.name)
    if (entry.isDirectory()) {
      if (entry.name === '__tests__') continue
      out.push(...sourceFiles(full))
    } else if (/\.(ts|vue)$/.test(entry.name)) {
      out.push(full)
    }
  }
  return out
}

function upwardImports(files: Array<{ path: string; source: string }>): string[] {
  return files
    .filter((f) => UPWARD_IMPORT.test(f.source))
    .map((f) => relative(SRC, f.path).replace(/\\/g, '/'))
}

describe('层级依赖：shared 不得反向依赖上层', () => {
  it('检测器能抓住人造的上层 import（阴性对照）', () => {
    const planted = [
      { path: join(SHARED, 'utils', 'planted.ts'), source: "import x from '@/features/course/api/course'" },
      { path: join(SHARED, 'api', 'planted.ts'), source: "import x from '@/app/stores/auth'" },
      { path: join(SHARED, 'utils', 'ok.ts'), source: "import x from '@/shared/utils/logger'" },
    ]
    expect(upwardImports(planted)).toHaveLength(2)
  })

  it('真实 shared 生产文件没有 @/app、@/features、@/design import', () => {
    const files = sourceFiles(SHARED).map((path) => ({ path, source: readFileSync(path, 'utf8') }))
    expect(files.length).toBeGreaterThan(10)
    expect(upwardImports(files)).toEqual([])
  })
})
