import { onBeforeUnmount, onMounted, ref, type Ref } from 'vue'

/**
 * 媒体查询的响应式封装：值随断点跨越自动更新。
 *
 * 为什么需要它：布局上有「同一份内容在宽屏是常驻栏、在窄屏是抽屉」这类
 * 按断点切换形态的诉求。纯 CSS 只能改样式，改不了行为（例如「窄屏才把
 * 互动栏拉成抽屉」要动状态）。这里给出一个最小可用的判定源，
 * 避免各页面各写一份 matchMedia 监听。
 *
 * 只在浏览器环境生效；jsdom 单测里 matchMedia 可能不存在，
 * 此时一律返回 false（等价于「按宽屏处理」），不抛错。
 */
export function useMediaQuery(query: string): Ref<boolean> {
  const matches = ref(false)
  let media: MediaQueryList | null = null

  function sync() {
    matches.value = Boolean(media?.matches)
  }

  onMounted(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return
    media = window.matchMedia(query)
    sync()
    media.addEventListener?.('change', sync)
  })

  onBeforeUnmount(() => {
    media?.removeEventListener?.('change', sync)
    media = null
  })

  return matches
}
