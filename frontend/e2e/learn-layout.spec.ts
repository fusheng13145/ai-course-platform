import { test, expect, type Page } from '@playwright/test'
import { loginAs, dismissOnboarding } from './test-helpers'

/**
 * 沉浸式章节学习页 · 布局护栏。
 *
 * 这里钉的不是像素，而是**会真的把人卡住的几条结构约束**（2026-12-05 实测产出）：
 * ① 360px 下不得出现横向溢出（作业卡的长文本会把右侧按钮挤出视口）；
 * ② 移动端右栏收成底部抽屉后，收起态必须**完全出屏**——桌面态的 sticky top
 *    残留到 fixed 上时，抽屉只 translateY 自身高度，会露出约 197px 压住正文；
 * ③ 抽屉打开时必须有全屏遮罩，且浮动按钮让位，不再压住抽屉内容；
 * ④ 顶栏在窄屏不得折行、不得裁掉右侧操作；
 * ⑤ 进度信息在移动端不得消失（改成顶栏底边细线也算通过）。
 */

const LEARN = '/learn/4178/7003079'

async function box(page: Page, selector: string) {
  return page.evaluate((sel) => {
    const el = document.querySelector(sel)
    if (!el) return null
    const r = el.getBoundingClientRect()
    return {
      x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height),
      right: Math.round(r.right), bottom: Math.round(r.bottom),
      display: getComputedStyle(el).display,
    }
  }, selector)
}

test.describe('章节学习页 · 布局护栏', () => {
  test.beforeEach(async ({ page }) => {
    await loginAs(page, 'STUDENT')
    await dismissOnboarding(page)
  })

  test('桌面：右栏在正文右侧、两栏不重叠、进度条可见', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto(LEARN, { waitUntil: 'networkidle' })
    await page.waitForTimeout(1200)

    const main = await box(page, '.learn-main')
    const rail = await box(page, '.learn-rail')
    expect(main).not.toBeNull()
    expect(rail).not.toBeNull()
    // 右栏在正文右侧，且两块不重叠
    expect(rail!.x).toBeGreaterThanOrEqual(main!.right - 1)
    expect(rail!.display).toBe('flex')
    // 进度条可见（移动端才改成顶栏细线）
    const bar = await box(page, '.learn-progress-bar')
    expect(bar!.display).not.toBe('none')
    expect(bar!.w).toBeGreaterThan(0)
  })

  test('窄桌面（1024）：右栏收窄，把宽度让回正文', async ({ page }) => {
    await page.setViewportSize({ width: 1024, height: 768 })
    await page.goto(LEARN, { waitUntil: 'networkidle' })
    await page.waitForTimeout(1200)

    const main = await box(page, '.learn-main')
    const rail = await box(page, '.learn-rail')
    expect(rail!.w).toBeLessThanOrEqual(280)
    expect(main!.w).toBeGreaterThanOrEqual(640)
  })

  test('移动端（390/360）：无横向溢出、抽屉收起时完全出屏、顶栏不折行', async ({ page }) => {
    for (const width of [390, 360]) {
      await page.setViewportSize({ width, height: 780 })
      await page.goto(LEARN, { waitUntil: 'networkidle' })
      await page.waitForTimeout(1200)

      // ① 不得有横向溢出
      const overflow = await page.evaluate(
        () => document.documentElement.scrollWidth > window.innerWidth + 1,
      )
      expect(overflow, width + 'px 出现横向溢出').toBe(false)

      // ② 抽屉收起时必须完全在视口之外
      const rail = await box(page, '.learn-rail')
      expect(rail!.display).toBe('flex')
      expect(rail!.y, width + 'px 抽屉未完全收起').toBeGreaterThanOrEqual(760)

      // ④ 顶栏单行：返回按钮不折行、右侧操作不被裁
      const back = await box(page, '.learn-back')
      expect(back!.h).toBeGreaterThanOrEqual(36)
      const topbar = await box(page, '.learn-topbar')
      expect(topbar!.h).toBeLessThanOrEqual(56)

      // ⑤ 进度信息不得消失
      const bar = await box(page, '.learn-progress-bar')
      expect(bar!.display).not.toBe('none')
    }
  })

  test('移动端：抽屉打开时有全屏遮罩，浮动按钮让位', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 })
    await page.goto(LEARN, { waitUntil: 'networkidle' })
    await page.waitForTimeout(1200)

    const toggle = page.locator('.learn-rail-toggle')
    await expect(toggle).toBeVisible()
    await toggle.click()
    await page.waitForTimeout(500)

    const scrim = await box(page, '.learn-rail-scrim')
    expect(scrim).not.toBeNull()
    expect(scrim!.display).toBe('block')
    expect(scrim!.h).toBeGreaterThanOrEqual(800)

    // 抽屉贴在底部
    const rail = await box(page, '.learn-rail')
    expect(rail!.bottom).toBeGreaterThanOrEqual(830)

    // 浮动按钮在抽屉打开时隐藏，不再压住抽屉内容
    await expect(toggle).toBeHidden()
  })
})
