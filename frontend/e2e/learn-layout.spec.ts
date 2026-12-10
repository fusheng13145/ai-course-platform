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

const COURSE_ID = 4178

/**
 * 学习页地址按「第一章节」现取，不钉章节 id。
 *
 * 原来写死 `/learn/4178/7003079`，2026-12-10 演示数据重建后章节 id 变成 7003001 起，
 * 旧 id 直接 404，五条布局护栏全挂在「元素不存在」上——那是数据漂移，不是布局回归。
 */
async function resolveLearnUrl(page: Page): Promise<string> {
  const resp = await page.request.get(`/api/courses/${COURSE_ID}/chapters`)
  expect(resp.status(), '读取课程章节失败').toBe(200)
  const body = (await resp.json()) as { data?: Array<Record<string, unknown>> }
  const flat: Array<Record<string, unknown>> = []
  const walk = (rows: Array<Record<string, unknown>>) => {
    for (const row of rows) {
      flat.push(row)
      const children = row.children
      if (Array.isArray(children)) walk(children as Array<Record<string, unknown>>)
    }
  }
  walk(body.data || [])
  const first = flat.find((row) => row && row.id != null)
  expect(first, '课程没有可用章节，学习页巡检无从谈起').toBeTruthy()
  return `/learn/${COURSE_ID}/${String(first!.id)}`
}

let learnUrl = ''

async function box(page: Page, selector: string) {
  return page.evaluate((sel) => {
    const el = document.querySelector(sel)
    if (!el) return null
    const r = el.getBoundingClientRect()
    return {
      x: Math.round(r.x),
      y: Math.round(r.y),
      w: Math.round(r.width),
      h: Math.round(r.height),
      right: Math.round(r.right),
      bottom: Math.round(r.bottom),
      display: getComputedStyle(el).display,
    }
  }, selector)
}

test.describe('章节学习页 · 布局护栏', () => {
  test.beforeEach(async ({ page }) => {
    await loginAs(page, 'STUDENT')
    await dismissOnboarding(page)
    learnUrl = await resolveLearnUrl(page)
  })

  test('桌面：三栏（目录 / 正文 / 互动）不重叠、进度条可见', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto(learnUrl, { waitUntil: 'networkidle' })
    await page.waitForTimeout(1200)

    const toc = await box(page, '.learn-toc')
    const main = await box(page, '.learn-main')
    const rail = await box(page, '.learn-rail')
    expect(toc).not.toBeNull()
    expect(main).not.toBeNull()
    expect(rail).not.toBeNull()
    // 三栏依次排开且互不重叠：目录 | 正文 | 互动
    expect(toc!.right).toBeLessThanOrEqual(main!.x + 1)
    expect(rail!.x).toBeGreaterThanOrEqual(main!.right - 1)
    expect(rail!.display).toBe('flex')
    // 目录在宽屏是常驻左栏（不是抽屉），且有真实内容
    expect(toc!.display).toBe('flex')
    expect(toc!.w).toBeGreaterThan(150)
    expect(await page.locator('.toc-row').count()).toBeGreaterThan(0)
    // 进度条可见（移动端才改成顶栏细线）
    const bar = await box(page, '.learn-progress-bar')
    expect(bar!.display).not.toBe('none')
    expect(bar!.w).toBeGreaterThan(0)
  })

  test('窄桌面（1024）：目录收成抽屉，右栏收窄把宽度让回正文', async ({ page }) => {
    await page.setViewportSize({ width: 1024, height: 768 })
    await page.goto(learnUrl, { waitUntil: 'networkidle' })
    await page.waitForTimeout(1200)

    const main = await box(page, '.learn-main')
    const rail = await box(page, '.learn-rail')
    const toc = await box(page, '.learn-toc')
    expect(rail!.w).toBeLessThanOrEqual(280)
    expect(main!.w).toBeGreaterThanOrEqual(640)
    // ≤1280 时目录收成左侧抽屉：不在文档流里、不占正文宽度
    expect(toc!.display).toBe('flex')
    expect(toc!.x + toc!.w).toBeLessThanOrEqual(1)
    // 抽屉入口按钮出现
    await expect(page.locator('.learn-toc-toggle')).toBeVisible()
  })

  test('移动端（390/360）：无横向溢出、抽屉收起时完全出屏、顶栏不折行', async ({ page }) => {
    for (const width of [390, 360]) {
      await page.setViewportSize({ width, height: 780 })
      await page.goto(learnUrl, { waitUntil: 'networkidle' })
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

  test('移动端：抽屉打开时有全屏遮罩，浮动按钮整组让位', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 })
    await page.goto(learnUrl, { waitUntil: 'networkidle' })
    await page.waitForTimeout(1200)

    // 目录与互动各一枚入口按钮
    await expect(page.locator('.learn-toc-toggle')).toBeVisible()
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

    // 浮动按钮整组在抽屉打开时隐藏，不再压住抽屉内容
    await expect(page.locator('.learn-floaters')).toBeHidden()
  })

  test('移动端：目录抽屉与互动抽屉互斥，不会同时打开', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 })
    await page.goto(learnUrl, { waitUntil: 'networkidle' })
    await page.waitForTimeout(1200)

    const isOpen = (selector: string) =>
      page.evaluate(
        (sel) => document.querySelector(sel)?.classList.contains('is-open') ?? false,
        selector,
      )

    // ① 开目录：互动抽屉必须保持关闭；抽屉打开期间浮动按钮整组隐藏（2026-12-05 交互），
    //    所以「切换抽屉」必须先关掉当前抽屉——互斥由隐藏浮动按钮这一层结构保证。
    await page.locator('.learn-toc-toggle').click()
    await page.waitForTimeout(400)
    expect(await isOpen('.learn-toc'), '目录抽屉未打开').toBe(true)
    expect(await isOpen('.learn-rail'), '目录打开时互动抽屉也开了').toBe(false)
    await expect(page.locator('.learn-floaters')).toBeHidden()

    // ② 关目录，再开互动：目录必须保持关闭
    await page.locator('.learn-toc-scrim').click()
    await page.waitForTimeout(300)
    await page.locator('.learn-rail-toggle').click()
    await page.waitForTimeout(400)
    expect(await isOpen('.learn-rail'), '互动抽屉未打开').toBe(true)
    expect(await isOpen('.learn-toc'), '互动打开时目录抽屉也开了').toBe(false)
    await expect(page.locator('.learn-rail-scrim')).toBeVisible()
  })
})
