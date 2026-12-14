import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import {
  applyMotionProfile,
  readMotionEnv,
  resolveMotionProfile,
  type MotionEnv,
} from '../composables/useMotion'

/**
 * 动效纪律守卫（2026-12-04）。
 *
 * 这一层是新加的，所以必须同时钉住「允许什么」与「禁止什么」：
 * 1. 设备/偏好判定：reduce 优先，其次才是性能降级；
 * 2. 页级入场必须用 backwards，不能把卡片 hover 的 transform 永久压住；
 * 3. 全站只允许骨架屏这一处无限循环；
 * 4. 样式规范链收敛在 main.ts 单点注入，motion.css 位于 space.css 之后。
 */

const MOTION = readFileSync(join(__dirname, '../styles/motion.css'), 'utf8')
const MAIN = readFileSync(join(__dirname, '../../app/main.ts'), 'utf8')
const SCROLL_TOP = readFileSync(join(__dirname, '../components/ScrollTop.vue'), 'utf8')

export function auditMotionCss(css: string): string[] {
  const issues: string[] = []
  if (!css.includes('@media (prefers-reduced-motion: reduce)')) {
    issues.push('缺少 prefers-reduced-motion 降级块')
  }
  if (!css.includes("html[data-motion='off']")) issues.push('缺少 data-motion=off 降级')
  if (!/animation:\s*page-enter[^;]*\bbackwards\b/.test(css)) {
    issues.push('page-enter 必须用 backwards 释放 transform')
  }
  if (/animation:\s*page-enter[^;]*\bboth\b/.test(css)) {
    issues.push('page-enter 用了 both，会压住 hover 位移')
  }
  const infiniteLines = css.split('\n').filter((line) => line.includes('infinite'))
  if (infiniteLines.length > 1) issues.push('出现多处无限循环动画')
  if (infiniteLines.length === 1 && !infiniteLines[0].includes('sk-sweep')) {
    issues.push('无限循环只允许骨架屏扫光')
  }
  return issues
}

describe('动效档位判定', () => {
  it.each<[string, MotionEnv, string]>([
    ['系统减少动效优先于一切', { reducedMotion: true, hardwareConcurrency: 16 }, 'off'],
    ['省流量模式降为 lite', { reducedMotion: false, saveData: true }, 'lite'],
    ['低内存设备降为 lite', { reducedMotion: false, deviceMemory: 4 }, 'lite'],
    ['少核心设备降为 lite', { reducedMotion: false, hardwareConcurrency: 4 }, 'lite'],
    [
      '常规设备使用 full',
      { reducedMotion: false, deviceMemory: 8, hardwareConcurrency: 12 },
      'full',
    ],
  ])('%s', (_name, env, expected) => {
    expect(resolveMotionProfile(env)).toBe(expected)
  })

  it('写入 <html data-motion>，并在 jsdom 缺字段时不误判', () => {
    expect(applyMotionProfile({ reducedMotion: true })).toBe('off')
    expect(document.documentElement.dataset.motion).toBe('off')
    expect(applyMotionProfile({ reducedMotion: false })).toBe('full')
    expect(document.documentElement.dataset.motion).toBe('full')
    expect(readMotionEnv().reducedMotion).toBe(false)
  })
})

describe('动效层纪律', () => {
  it('motion.css 通过审计，且对缺失降级的样本保持阴性', () => {
    expect(auditMotionCss(MOTION)).toEqual([])
    expect(auditMotionCss('.x { animation: page-enter 1s both; }')).toEqual(
      expect.arrayContaining([
        '缺少 prefers-reduced-motion 降级块',
        '缺少 data-motion=off 降级',
        'page-enter 必须用 backwards 释放 transform',
        'page-enter 用了 both，会压住 hover 位移',
      ]),
    )
    expect(auditMotionCss('@media (prefers-reduced-motion: reduce) {}')).toContain(
      'page-enter 必须用 backwards 释放 transform',
    )
  })

  it('规范链在 main.ts 单点注入，motion.css 位于 space.css 之后', () => {
    expect(MAIN.indexOf('styles/motion.css')).toBeGreaterThan(MAIN.indexOf('styles/space.css'))
  })

  it('回到顶部在减弱动效时不强推平滑滚动', () => {
    expect(SCROLL_TOP).toContain('prefersReducedMotion')
    expect(SCROLL_TOP).toContain("behavior: prefersReducedMotion() ? 'auto' : 'smooth'")
  })
})
