/**
 * 登录后跳转目标的安全校验（防开放重定向 Open Redirect）。
 *
 * 背景（P0-6）：`Login.vue` / `Register.vue` 此前直接
 * `router.push(route.query.redirect)`，而 `redirect` 来自 URL 查询参数、完全由攻击者控制。
 * 若不做校验，`/login?redirect=//evil.example` 或 `?redirect=https://evil.example`
 * 会把用户在登录成功的那一刻送去外部站点（配合仿冒页面即可窃取凭据）。
 *
 * 判定口径：只接受**站内绝对路径**。
 * - `/student/dashboard` ✅
 * - `/student/course/1?tab=exam` ✅（保留 query/hash）
 * - `//evil.example` ❌ 协议相对 URL，浏览器会补上当前协议后跳出站点
 * - `https://evil.example` ❌ 绝对 URL
 * - `javascript:alert(1)` ❌ 伪协议
 * - `/\evil.example` ❌ 反斜杠会被部分浏览器归一化为 `/`，等价于协议相对
 */

/**
 * 控制字符与换行可用于绕过前缀检查（如 `/\r\n//evil`），一律拒绝。
 * 用码位判断而非正则：匹配 \x00-\x1f 的字面量会被 eslint no-control-regex 拦下。
 */
function hasControlChar(value: string) {
  for (let i = 0; i < value.length; i++) {
    const code = value.charCodeAt(i)
    if (code <= 31 || code === 127) return true
  }
  return false
}

/**
 * 判断给定字符串是否为安全的站内跳转目标。
 * @param {unknown} target 待校验的跳转目标（通常来自 route.query.redirect）
 * @returns {boolean} true 表示可作为 router.push 的目标
 */
export function isSafeInternalRedirect(target: unknown) {
  if (typeof target !== 'string' || target.length === 0) return false
  // 必须以单个 '/' 开头；'//' 为协议相对 URL，直接跳出站点
  if (target.charCodeAt(0) !== 47 /* '/' */) return false
  if (target.charCodeAt(1) === 47 /* '/' */) return false
  // 反斜杠归一化风险 + 伪协议（含 ':' 即视为带协议，如 'javascript:'）
  if (target.includes('\\')) return false
  if (target.includes(':')) return false
  if (hasControlChar(target)) return false
  return true
}

/**
 * 解析登录/注册成功后的最终跳转路径。
 *
 * @param {unknown} redirectQuery URL 上的 redirect 查询参数
 * @param {string} fallback 参数缺失或非法时的兜底（一般是 auth.getDefaultRoute()）
 * @returns {string} 保证为站内路径
 */
export function resolvePostAuthRedirect(redirectQuery: unknown, fallback: string): string {
  return isSafeInternalRedirect(redirectQuery) ? (redirectQuery as string) : fallback
}

/**
 * 剥掉跳转目标里已有的 `redirect` 查询参数。
 *
 * 背景（2026-12-05）：会话失效的收尾会把「当前地址」原样塞进 `redirect`，
 * 而当前地址本身可能已经是 `/login?redirect=…` —— 于是每跳一次就多嵌一层，
 * 跳转链无限增长（/login?redirect=/login?redirect=…）。这里统一把目标里
 * 已有的 `redirect` 参数去掉，保证 `redirect` 永远只承载「一个站内路径」。
 */
export function stripNestedRedirect(target: string): string {
  if (typeof target !== 'string' || target.length === 0) return ''
  const hashIndex = target.indexOf('#')
  const hash = hashIndex >= 0 ? target.slice(hashIndex) : ''
  const withoutHash = hashIndex >= 0 ? target.slice(0, hashIndex) : target
  const queryIndex = withoutHash.indexOf('?')
  if (queryIndex < 0) return target
  const path = withoutHash.slice(0, queryIndex)
  const query = withoutHash.slice(queryIndex + 1)
  const kept = query
    .split('&')
    .filter((pair) => pair.length > 0 && pair.split('=')[0].trim().toLowerCase() !== 'redirect')
  return path + (kept.length ? `?${kept.join('&')}` : '') + hash
}

/**
 * 登录后回跳目标：站内绝对路径 + 剥掉嵌套 redirect + 不指向登录/注册页自身。
 * 三者缺一不可——指向自身或带嵌套 redirect 都会形成自指向跳转链。
 */
export function safeRedirectTarget(value: unknown): string {
  if (!isSafeInternalRedirect(value)) return ''
  const raw = stripNestedRedirect(value as string)
  if (!raw) return ''
  const path = raw.split('?')[0].split('#')[0]
  if (path.startsWith('/login') || path.startsWith('/register')) return ''
  return raw
}
