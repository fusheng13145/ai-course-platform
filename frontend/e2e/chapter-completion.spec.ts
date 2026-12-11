import { expect, test } from '@playwright/test'
import { readFile } from 'node:fs/promises'
import { loginAs } from './test-helpers'

/**
 * 任务点完成明细（L1-01）真栈取证：教师从章节行打开抽屉，名单来自在读学生，
 * 状态筛选走接口，导出的是服务端生成的 UTF-8 BOM CSV。
 *
 * 口径：断言取接口与下载文件的真实读数，不以「出现 toast」自证；课程 4178 为演示课，
 * 本用例只读，不造也不删数据。
 */

const COURSE_ID = 4178

test.describe('任务点完成明细', () => {
  test('教师打开抽屉：名单汇总、状态筛选与 CSV 导出都是真读数', async ({ page }) => {
    await loginAs(page, 'TEACHER')
    await page.goto(`/teacher/courses/${COURSE_ID}/chapters`)

    // 展开第一章，任务点清单才挂载
    const firstChapter = page.locator('.ct-row').first()
    await expect(firstChapter).toBeVisible({ timeout: 15000 })
    await firstChapter.click()

    const firstItem = page.locator('.cie-row').first()
    await expect(firstItem).toBeVisible({ timeout: 15000 })
    const detailButton = firstItem.getByRole('button', { name: '完成明细' })
    await expect(detailButton).toBeVisible()

    // 打开抽屉：明细请求与响应同批取证
    const detailResponse = page.waitForResponse(
      (res) =>
        /\/api\/chapter-items\/\d+\/completion-detail$/.test(new URL(res.url()).pathname) &&
        res.request().method() === 'GET',
      { timeout: 15000 },
    )
    await detailButton.click()
    const drawer = page.getByRole('dialog', { name: /完成明细/ })
    await expect(drawer).toBeVisible({ timeout: 15000 })
    const first = await detailResponse
    expect(first.status()).toBe(200)
    const payload = (await first.json()) as {
      data: { studentCount: number; completedCount: number; rows: unknown[] }
    }
    expect(payload.data.studentCount).toBeGreaterThan(0)
    expect(payload.data.completedCount).toBeGreaterThanOrEqual(0)
    expect(payload.data.rows.length).toBe(payload.data.studentCount)

    // 汇总与表格头都来自服务端读数
    await expect(drawer).toContainText(
      `${payload.data.completedCount} / ${payload.data.studentCount} 人完成`,
    )
    await expect(drawer.getByRole('columnheader', { name: '学号' })).toBeVisible()
    await expect(drawer.getByRole('columnheader', { name: '有效秒' })).toBeVisible()

    // 状态筛选：真的带 status 重新取数
    const filteredResponse = page.waitForResponse(
      (res) =>
        /\/api\/chapter-items\/\d+\/completion-detail\?status=COMPLETED$/.test(
          new URL(res.url()).pathname + new URL(res.url()).search,
        ),
      { timeout: 15000 },
    )
    await drawer.getByRole('button', { name: '已完成' }).click()
    const filtered = await filteredResponse
    expect(filtered.status()).toBe(200)
    const filteredPayload = (await filtered.json()) as {
      data: { studentCount: number; rows: unknown[] }
    }
    // 汇总不受筛选影响；行数不超过全班
    expect(filteredPayload.data.studentCount).toBe(payload.data.studentCount)
    expect(filteredPayload.data.rows.length).toBeLessThanOrEqual(payload.data.studentCount)

    // 导出：文件名带任务点标题，内容为带 BOM 的中文表头 CSV
    const downloadPromise = page.waitForEvent('download', { timeout: 20000 })
    await drawer.getByRole('button', { name: '导出 CSV' }).click()
    const download = await downloadPromise
    expect(download.suggestedFilename()).toContain('完成明细')
    const filePath = await download.path()
    expect(filePath).toBeTruthy()
    const csv = await readFile(filePath!, 'utf8')
    expect(csv.charCodeAt(0)).toBe(0xfeff)
    expect(csv).toContain('学号,姓名,状态,有效秒,最近学习时间,完成时间')
  })
})
