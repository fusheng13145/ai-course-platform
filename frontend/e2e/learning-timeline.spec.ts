import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * 学习轨迹时间线（L1-10）真栈取证：
 * 切到 2026-12-09（库内有 3 个任务点完成 + 1 次视频/资料/测验），
 * 页面行数与 `/api/learning/events/timeline` 的 total 一致，并验证 CSV 可下载。
 */
test.describe('学习轨迹时间线', () => {
  test('按日读取七类事件并与接口 total 对齐，导出 CSV 可下载', async ({ page }) => {
    await loginAs(page, 'STUDENT')
    const timeline = page.waitForResponse(
      (res) =>
        new URL(res.url()).pathname === '/api/learning/events/timeline' &&
        new URL(res.url()).searchParams.get('date') === '2026-12-09',
      { timeout: 20000 },
    )
    await page.goto('/student/courses/4178/records')
    await page.locator('input[type="date"]').fill('2026-12-09')

    const res = await timeline
    expect(res.status()).toBe(200)
    const body = (await res.json()) as {
      data: { total: number; events: Array<{ eventType: string }> }
    }
    expect(body.data.total).toBeGreaterThan(0)
    await expect(page.locator('.records-row')).toHaveCount(body.data.total)
    expect(body.data.events.map((event) => event.eventType)).toEqual(
      expect.arrayContaining(['ITEM_COMPLETE', 'VIDEO_WATCH', 'QUIZ_SUBMIT']),
    )
    await expect(page.locator('.records-row').first()).toContainText('20:00')

    const downloadPromise = page.waitForEvent('download')
    await page.getByRole('button', { name: '导出 CSV' }).click()
    const download = await downloadPromise
    expect(download.suggestedFilename()).toBe('学习轨迹-2026-12-09.csv')
  })
})
