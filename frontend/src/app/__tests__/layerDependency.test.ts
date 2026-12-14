import { describe, expect, it } from 'vitest'
import { readFileSync, readdirSync } from 'node:fs'
import { join, relative } from 'node:path'

/**
 * 层级依赖守卫：方向固定为 shared ← design ← features ← app。
 *
 * 为什么钉这个：结构迁移最容易出现“文件搬完了，依赖方向没搬”——下层的工具顺手
 * import 了上层的 store、宿主注入或业务 API，单测仍全绿，但分层已经失效。
 * 这里只扫生产文件（排除 `__tests__`），测试可以自由 mock 任意层。
 */
const SRC = join(__dirname, '..', '..')
const SHARED = join(SRC, 'shared')
const DESIGN = join(SRC, 'design')
const FEATURES = join(SRC, 'features')
const SHARED_UPWARD = /from\s+['"]@\/(?:app|features|design)\//
const DESIGN_UPWARD = /from\s+['"]@\/(?:app|features)\//
const FEATURES_UPWARD = /from\s+['"]@\/app\//

type SourceFile = { path: string; source: string }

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

function violations(files: SourceFile[], pattern: RegExp): string[] {
  return files
    .filter((file) => pattern.test(file.source))
    .map((file) => relative(SRC, file.path).replace(/\\/g, '/'))
}

function readTree(dir: string): SourceFile[] {
  return sourceFiles(dir).map((path) => ({ path, source: readFileSync(path, 'utf8') }))
}

describe('层级依赖：shared ← design ← features ← app', () => {
  it('shared 检测器能抓 app/features/design（阴性对照）', () => {
    const planted: SourceFile[] = [
      { path: join(SHARED, 'utils', 'planted-feature.ts'), source: "import x from '@/features/course/api/course'" },
      { path: join(SHARED, 'api', 'planted-app.ts'), source: "import x from '@/app/bootstrap/authReset'" },
      { path: join(SHARED, 'utils', 'ok.ts'), source: "import x from '@/shared/utils/logger'" },
    ]
    expect(violations(planted, SHARED_UPWARD)).toHaveLength(2)
  })

  it('design 检测器能抓 app/features（阴性对照）', () => {
    const planted: SourceFile[] = [
      { path: join(DESIGN, 'components', 'planted-app.vue'), source: "import x from '@/app/router'" },
      { path: join(DESIGN, 'composables', 'planted-feature.ts'), source: "import x from '@/features/course/api/course'" },
      { path: join(DESIGN, 'composables', 'ok.ts'), source: "import x from '@/shared/utils/logger'" },
    ]
    expect(violations(planted, DESIGN_UPWARD)).toHaveLength(2)
  })

  it('features 检测器能抓 app（阴性对照）', () => {
    const planted: SourceFile[] = [
      { path: join(FEATURES, 'course', 'views', 'planted.vue'), source: "import x from '@/app/router'" },
      { path: join(FEATURES, 'course', 'api', 'ok.ts'), source: "import x from '@/shared/api/request'" },
    ]
    expect(violations(planted, FEATURES_UPWARD)).toHaveLength(1)
  })

  it('真实 shared 生产文件没有上行 import', () => {
    const files = readTree(SHARED)
    expect(files.length).toBeGreaterThan(10)
    expect(violations(files, SHARED_UPWARD)).toEqual([])
  })

  it('真实 design 生产文件没有 app/features import', () => {
    const files = readTree(DESIGN)
    expect(files.length).toBeGreaterThan(10)
    expect(violations(files, DESIGN_UPWARD)).toEqual([])
  })

  it('真实 features 生产文件没有 app import', () => {
    const files = readTree(FEATURES)
    expect(files.length).toBeGreaterThan(50)
    expect(violations(files, FEATURES_UPWARD)).toEqual([])
  })
})
