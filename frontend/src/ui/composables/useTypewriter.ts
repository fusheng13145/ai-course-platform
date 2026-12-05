import { onBeforeUnmount, ref, watch } from 'vue'

/**
 * 打字机式文本：逐字浮现。
 *
 * 降级沿用全局动效档位（见 `useMotion.ts`）：只有档位为 full 时才逐字浮现，
 * off / lite 直接给完整文本——这两档下逐字既无信息量又晃眼。
 * 档位未写入（单测、SSR）时同样直接给完整文本，保证断言稳定。
 */
export function useTypewriter(source: () => string, speed = 42) {
  const typed = ref('')
  const done = ref(true)
  let timer: number | null = null

  function clear() {
    if (timer !== null) {
      window.clearTimeout(timer)
      timer = null
    }
  }

  function run(text: string) {
    clear()
    const value = text || ''
    if (!value) {
      typed.value = ''
      done.value = true
      return
    }
    const profile =
      typeof document !== 'undefined' ? document.documentElement.dataset.motion : undefined
    if (profile !== 'full') {
      typed.value = value
      done.value = true
      return
    }
    typed.value = ''
    done.value = false
    let index = 0
    const step = () => {
      index += 1
      typed.value = value.slice(0, index)
      if (index < value.length) {
        timer = window.setTimeout(step, speed)
      } else {
        timer = null
        done.value = true
      }
    }
    timer = window.setTimeout(step, speed)
  }

  watch(
    source,
    (value) => run(String(value || '')),
    { immediate: true },
  )
  onBeforeUnmount(clear)

  return { typed, done }
}
