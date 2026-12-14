/**
 * 动效偏好探测：把「设备能力 + 用户偏好」收敛成一个全局档位，挂在 <html data-motion>。
 *
 * - full：桌面常规设备，页面转场、进度与微交互全部启用
 * - lite：省流量 / 低内存 / 少核心设备，保留必要反馈，关掉装饰性位移与模糊
 * - off ：系统开启「减少动态效果」，一切位移与长动画瞬时化
 *
 * 只在浏览器环境写入；jsdom 单测直接调用纯函数，不依赖 matchMedia。
 */

export type MotionProfile = 'full' | 'lite' | 'off'

export interface MotionEnv {
  reducedMotion: boolean
  saveData?: boolean
  deviceMemory?: number
  hardwareConcurrency?: number
}

/** 判定顺序：无障碍偏好优先，其次才是性能降级。 */
export function resolveMotionProfile(env: MotionEnv): MotionProfile {
  if (env.reducedMotion) return 'off'
  if (env.saveData) return 'lite'
  if (typeof env.deviceMemory === 'number' && env.deviceMemory <= 4) return 'lite'
  if (typeof env.hardwareConcurrency === 'number' && env.hardwareConcurrency <= 4) return 'lite'
  return 'full'
}

/** 读取当前浏览器环境；缺失字段按「未知」处理，不主动降级。 */
export function readMotionEnv(): MotionEnv {
  if (typeof window === 'undefined' || typeof navigator === 'undefined') {
    return { reducedMotion: false }
  }
  const media = window.matchMedia?.('(prefers-reduced-motion: reduce)')
  const connection = (navigator as Navigator & { connection?: { saveData?: boolean } }).connection
  return {
    reducedMotion: Boolean(media?.matches),
    saveData: Boolean(connection?.saveData),
    deviceMemory: (navigator as Navigator & { deviceMemory?: number }).deviceMemory,
    hardwareConcurrency: navigator.hardwareConcurrency,
  }
}

/** 纯写入：返回判定结果，便于单测断言。 */
export function applyMotionProfile(env: MotionEnv = readMotionEnv()): MotionProfile {
  const profile = resolveMotionProfile(env)
  if (typeof document !== 'undefined') document.documentElement.dataset.motion = profile
  return profile
}

/**
 * 首屏前调用一次；系统偏好在会话中途变化时同步刷新档位。
 * 返回解绑函数，测试与热更新可显式回收。
 */
export function initMotionProfile(): () => void {
  applyMotionProfile()
  if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
    return () => undefined
  }
  const media = window.matchMedia('(prefers-reduced-motion: reduce)')
  const sync = () => applyMotionProfile()
  media.addEventListener?.('change', sync)
  return () => media.removeEventListener?.('change', sync)
}

/** 程序化滚动前取一次：off 档必须瞬时归位，不能强行 smooth。 */
export function prefersReducedMotion(): boolean {
  if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return false
  return window.matchMedia('(prefers-reduced-motion: reduce)').matches
}
