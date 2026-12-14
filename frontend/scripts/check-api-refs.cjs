/**
 * 全仓 API 方法引用一致性检查（2026-12-14 适配四层结构）。
 *
 * <p><b>为什么重写：</b>原实现写死 `src/api/` 单目录与 `@/api/xxx` 导入前缀。B4-J1/F4
 * 把 API 拆到 `features/<域>/api` 与 `shared/api` 之后，脚本第一行 `readdirSync(src/api)`
 * 直接 ENOENT——这条门禁在结构迁移后**静默失效**（命令红了，但不是断言红）。现在按导入
 * 路径动态解析模块，不再假设单一目录。</p>
 *
 * 口径：
 * - 扫描 `src` 全量 `.ts/.js/.vue`（排除 `__tests__` 与 api 模块自身）；
 * - 只处理 `@/...` 别名导入，且路径里含 `api` 段（`features/<域>/api/*`、`shared/api/*`、历史 `api/*`）；
 * - 校验具名导入是否真实导出；default/命名空间别名再逐个方法比对；
 * - 扫描面地板：≥100 源文件 / ≥50 条 API 导入，低于地板视为脚本哑掉，拒绝放行。
 */
const fs = require('fs')
const path = require('path')

const ROOT = path.resolve(__dirname, '..', 'src')

function walk(dir, exts, out = []) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    if (e.name === '__tests__' || e.name === 'node_modules') continue
    const p = path.join(dir, e.name)
    if (e.isDirectory()) walk(p, exts, out)
    else if (exts.some((x) => e.name.endsWith(x))) out.push(p)
  }
  return out
}

/** 从对象字面量正文里取「行首键名/简写属性」，作为该对象的成员名集合 */
function objectKeys(block) {
  const keys = new Set()
  const STOP = new Set([
    'if',
    'for',
    'while',
    'switch',
    'return',
    'const',
    'let',
    'var',
    'function',
    'else',
    'try',
    'catch',
    'throw',
    'await',
  ])
  for (const m of block.matchAll(/^\s*(\w+)\s*[:,(}]/gm)) {
    if (!STOP.has(m[1])) keys.add(m[1])
  }
  return keys
}

/**
 * 提取 api 模块对外可见的名字集合：
 * 具名导出（`export const/function/{...}`）+ 默认导出对象的成员（模块普遍以 default 对象对外提供方法表）。
 */
function apiExports(file) {
  const src = fs.readFileSync(file, 'utf8')
  const names = new Set()

  for (const m of src.matchAll(/^export\s+(?:const|let|var)\s+(\w+)\s*(?::[^=]+)?=\s*\{/gm)) {
    names.add(m[1])
    const block = src.slice(m.index)
    const body = block.match(/=\s*\{([\s\S]*?)\n\}/)
    if (body) for (const k of objectKeys(body[1])) names.add(k)
  }
  for (const m of src.matchAll(/^export\s+(?:const|let|var)\s+(\w+)\s*(?::[^=\n]+)?=\s*(?!\{)/gm))
    names.add(m[1])
  for (const m of src.matchAll(/^export\s+(?:async\s+)?function\s+(\w+)/gm)) names.add(m[1])
  for (const m of src.matchAll(
    /^export\s+(?:declare\s+)?(?:interface|type|enum|(?:abstract\s+)?class)\s+(\w+)/gm,
  ))
    names.add(m[1])
  for (const m of src.matchAll(/^export\s*\{([^}]*)\}/gm)) {
    for (const part of m[1].split(',')) {
      const seg = part.trim()
      if (!seg || seg === 'default') continue
      const asMatch = seg.match(/\bas\s+(\w+)$/)
      names.add(asMatch ? asMatch[1] : seg)
    }
  }
  const dm = src.match(/^export\s+default\s*\{([\s\S]*?)\n\}/m)
  if (dm) for (const k of objectKeys(dm[1])) names.add(k)
  return names
}

/** `@/a/b` → 真实文件；找不到返回 null。只接受含 `api` 段的路径。 */
function resolveAlias(spec) {
  if (!spec.startsWith('@/')) return null
  const rel = spec.slice(2)
  if (!rel.split('/').includes('api')) return null
  const base = path.join(ROOT, rel)
  for (const ext of ['.ts', '.js', '.tsx', '.vue']) {
    if (fs.existsSync(base + ext)) return base + ext
  }
  for (const idx of ['index.ts', 'index.js']) {
    const p = path.join(base, idx)
    if (fs.existsSync(p)) return p
  }
  return null
}

/** 解析 import 子句：default 别名、命名空间别名、具名导入（含 as 重命名） */
function parseImportClause(clause) {
  const out = { defaultAlias: null, namespaceAlias: null, named: [] }
  let rest = clause
  const ns = rest.match(/\*\s+as\s+(\w+)/)
  if (ns) {
    out.namespaceAlias = ns[1]
    rest = rest.replace(ns[0], '')
  }
  const braces = rest.match(/\{([^}]*)\}/)
  if (braces) {
    for (const part of braces[1].split(',')) {
      const seg = part.trim().replace(/^type\s+/, '')
      if (!seg) continue
      const asMatch = seg.match(/^(\w+)\s+as\s+(\w+)$/)
      out.named.push(
        asMatch ? { exported: asMatch[1], local: asMatch[2] } : { exported: seg, local: seg },
      )
    }
    rest = rest.replace(braces[0], '')
  }
  const def = rest.replace(/,/g, ' ').trim().split(/\s+/).filter(Boolean)[0]
  if (def && /^\w+$/.test(def)) out.defaultAlias = def
  return out
}

const targets = walk(ROOT, ['.ts', '.js', '.vue'])
const issues = []
let scannedImports = 0
const apiModules = new Map()

for (const file of targets) {
  const src = fs.readFileSync(file, 'utf8')
  for (const m of src.matchAll(/import\s+(?:type\s+)?([^;'"]*?)\s+from\s+['"]([^'"]+)['"]/g)) {
    const spec = m[2]
    const resolved = resolveAlias(spec)
    if (!resolved) {
      if (spec.startsWith('@/') && spec.split('/').includes('api')) {
        issues.push(`${file}: import 的 api 模块 '${spec}' 无法解析为文件`)
      }
      continue
    }
    scannedImports++
    if (!apiModules.has(resolved)) apiModules.set(resolved, apiExports(resolved))
    const modExports = apiModules.get(resolved)
    const { defaultAlias, namespaceAlias, named } = parseImportClause(m[1])

    for (const { exported, local } of named) {
      if (exported === 'default') continue
      if (!modExports.has(exported)) {
        issues.push(
          `${file}: import { ${exported}${local !== exported ? ' as ' + local : ''} } from '${spec}' ` +
            `—— 该模块无此导出 [实际导出: ${Array.from(modExports).join(', ')}]`,
        )
      }
    }

    for (const alias of [defaultAlias, namespaceAlias]) {
      if (!alias || alias === 'request') continue
      for (const call of src.matchAll(new RegExp(alias + '\\.(\\w+)(\\?)?\\.?\\s*\\(', 'g'))) {
        const method = call[1]
        if (method === 'default' || modExports.has(method)) continue
        const suffix =
          call[2] === '?' ? '（可选链调用：运行时不报错，但这段逻辑永远静默不执行）' : ''
        issues.push(
          `${file}: ${alias}.${method}${suffix} —— ${spec} 无此导出 ` +
            `[实际导出: ${Array.from(modExports).join(', ')}]`,
        )
      }
    }
  }
}

if (issues.length) {
  console.log(`发现 ${issues.length} 处 API 方法引用不一致：`)
  issues.forEach((i) => console.log('  ' + i))
  process.exit(1)
}
if (targets.length < 100 || scannedImports < 50) {
  console.error(
    `[lint:api-refs] 异常：仅扫到 ${targets.length} 个源文件 / ${scannedImports} 条 API 导入，` +
      '低于既有口径（≥100 文件 / ≥50 导入），扫描器可能已失效，拒绝放行',
  )
  process.exit(1)
}
console.log(
  `✅ 全部 API 方法引用一致（${targets.length} 个源文件 / ${scannedImports} 条 API 导入 / ${apiModules.size} 个模块，含 default、具名与命名空间导入）`,
)