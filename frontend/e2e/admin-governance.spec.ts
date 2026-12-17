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

    const topicsResp = await ctx.request.get('/api/discussion/topic/course/4178?page=1&size=1')
    expect(topicsResp.ok()).toBeTruthy()
    const topics = (await topicsResp.json()).data as {
      records?: Array<{ id: number }>
    }
    const topicId = topics.records?.[0]?.id
    expect(topicId, '课程 4178 应有可举报的讨论话题').toBeTruthy()
    const detailResp = await ctx.request.get(`/api/discussion/topic/${topicId}`)
    expect(detailResp.ok()).toBeTruthy()
    const detail = (await detailResp.json()).data as {
      posts?: Array<{ id: number }>
    }
    const postId = detail.posts?.[0]?.id
    expect(postId, '讨论话题应有可举报的回复').toBeTruthy()
    const reportReason = `E2E 审核举报 ${Date.now()}`
    const reportResp = await ctx.request.post(`/api/discussion/post/${postId}/report`, {
      data: { reason: reportReason },
    })
    expect(reportResp.ok()).toBeTruthy()

    let reportId: number | undefined
    try {
      const reportsResp = await ctx.request.get('/api/admin/moderation/reports?page=1&size=5')
      expect(reportsResp.ok()).toBeTruthy()
      const reports = (await reportsResp.json()).data as {
        list?: Array<{ id: number; reason?: string }>
      }
      const report = reports.list?.find((row) => row.reason === reportReason)
      reportId = report?.id
      expect(report, '刚提交的举报应进入管理员待审队列').toBeTruthy()

      await page.goto('/admin/moderation', { waitUntil: 'domcontentloaded' })
      await expect(page.locator('tbody tr').first()).toBeVisible({ timeout: 20000 })
      await expect(page.locator('body')).toContainText(reportReason.slice(0, 8))
    } finally {
      if (reportId) {
        await ctx.request.post(`/api/admin/moderation/reports/${reportId}/action`, {
          data: { action: 'DISMISS', reason: 'E2E 自清理' },
        })
      }
    }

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
