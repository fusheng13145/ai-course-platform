import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * M-11 管理端治理页接真核验（只读）：
 * 公告、内容审核、教学监督、成绩与预警四页的页面读数必须与真实接口一致，
 * 不用写死数字，避免演示数据变化导致假红。
 */
test.describe('管理端治理页接真', () => {
  test('四页均为真实接口读数且页面与 API 一致', async ({ browser }) => {
    test.setTimeout(120000)
    const ctx = await browser.newContext()
    const page = await ctx.newPage()
    await loginAs(page, 'ADMIN')

    const announcementsResp = await ctx.request.get('/api/announcements/admin/all?page=1&size=5')
    expect(announcementsResp.ok()).toBeTruthy()
    const announcements = (await announcementsResp.json()).data as {
      records?: Array<{ title?: string }>
    }
    const firstNotice = announcements.records?.[0]?.title
    expect(firstNotice).toBeTruthy()

    await page.goto('/admin/notices', { waitUntil: 'domcontentloaded' })
    await expect(page.locator('tbody tr').first()).toBeVisible({ timeout: 20000 })
    await expect(page.locator('body')).toContainText(String(firstNotice))

    const reportsResp = await ctx.request.get('/api/admin/moderation/reports?page=1&size=5')
    expect(reportsResp.ok()).toBeTruthy()
    const reports = (await reportsResp.json()).data as {
      list?: Array<{ reason?: string }>
    }
    const firstReason = reports.list?.[0]?.reason
    expect(firstReason).toBeTruthy()

    await page.goto('/admin/moderation', { waitUntil: 'domcontentloaded' })
    await expect(page.locator('tbody tr').first()).toBeVisible({ timeout: 20000 })
    await expect(page.locator('body')).toContainText(String(firstReason).slice(0, 8))

    const summaryResp = await ctx.request.get('/api/analytics/teaching-summary')
    expect(summaryResp.ok()).toBeTruthy()
    const summary = (await summaryResp.json()).data as Array<{
      courseName?: string
      pendingGrading?: number
    }>
    const firstCourse = summary[0]
    expect(firstCourse?.courseName).toBeTruthy()

    await page.goto('/admin/supervision', { waitUntil: 'domcontentloaded' })
    await expect(page.locator('tbody tr').first()).toBeVisible({ timeout: 20000 })
    await expect(page.locator('body')).toContainText(String(firstCourse.courseName))

    const riskResp = await ctx.request.get('/api/analytics/at-risk/students?groupBy=course')
    expect(riskResp.ok()).toBeTruthy()
    const risk = (await riskResp.json()).data as { atRiskCount?: number }
    expect(risk.atRiskCount).toBeGreaterThanOrEqual(0)

    await page.goto('/admin/grades', { waitUntil: 'domcontentloaded' })
    const riskMetric = page.locator('.stat').filter({ hasText: '预警人数' }).first()
    await expect(riskMetric).toBeVisible({ timeout: 20000 })
    await expect(riskMetric.locator('.stat-value')).toContainText(`${risk.atRiskCount}人`)
    await expect(page.locator('tbody tr').first()).toBeVisible()
    await expect(page.locator('body')).toContainText(String(firstCourse.courseName))
  })
})
