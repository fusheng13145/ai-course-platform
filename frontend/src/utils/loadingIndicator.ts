/**
 * 全局加载进度（2026-12-04）：路由与 HTTP 请求共用同一计数。
 *
 * 页面加载状态不再改写浏览器标签图标（用户已明确否决 favicon 转圈）。
 * 现在只维护一个可订阅的挂起计数，由 RouteProgress 渲染顶部 2px 进度条：
 * - 计数归零后进度条补满并淡出，不留下「永远 90%」的假象；
 * - 并发请求按引用计数收敛，任何一条被取消也必须配对归还。
 */

import { readonly, ref } from 'vue'

const pending = ref(0)

/** 只读订阅口：组件取它做显隐判断，不允许外部直接改计数。 */
export const loadingPending = readonly(pending)

function showLoading(): void {
  pending.value += 1
}

function hideLoading(force = false): void {
  pending.value = force ? 0 : Math.max(0, pending.value - 1)
}

export { showLoading, hideLoading }
