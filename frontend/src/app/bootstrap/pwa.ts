/**
 * PWA Service Worker 注册（D-05）。
 * 仅生产构建注册；开发模式保持热更新行为。
 */
export function registerServiceWorker(options: { enabled?: boolean } = {}): boolean {
  const enabled = options.enabled ?? Boolean(import.meta.env.PROD)
  if (!enabled) return false
  if (typeof navigator === 'undefined' || !('serviceWorker' in navigator)) return false
  void navigator.serviceWorker.register('/sw.js').catch(() => {
    // 注册失败不影响主流程，浏览器仍可正常在线使用
  })
  return true
}