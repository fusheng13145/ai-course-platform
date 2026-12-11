import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * 题目引用反查与版本（L1-07）真栈取证：教师从题库行打开「引用与版本」，
 * 引用面与版本列表都直接对照接口读数，不以出现弹窗自证。
 *
 * 本用例只读：不造题、不改题、不还原，课程 4178 的演示数据保持原样。
 */

const COURSE_ID = 4178

test.describe('题目引用与版本', () => {
  test('教师打开弹窗：引用分解与版本列表都是真读数', async ({ page }) => {
    await loginAs(page, 'TEACHER')
    await page.goto(`/teacher/courses/${COURSE_ID}/bank`)

    const firstRow = page.locator('tbody tr').first()
    await expect(firstRow).toBeVisible({ timeout: 15000 })

    const usageResponse = page.waitForResponse(
      (res) =>
        /^\/api\/questions\/\d+\/usages$/.test(new URL(res.url()).pathname) &&
        res.request().method() === 'GET',
      { timeout: 15000 },
    )
    const versionResponse = page.waitForResponse(
      (res) =>
        /^\/api\/questions\/\d+\/versions$/.test(new URL(res.url()).pathname) &&
        res.request().method() === 'GET',
      { timeout: 15000 },
    )

    await firstRow.getByRole('button', { name: '引用', exact: true }).click()
    const dialog = page.getByRole('dialog', { name: '引用与版本' })
    await expect(dialog).toBeVisible({ timeout: 15000 })

    const usageRes = await usageResponse
    expect(usageRes.status()).toBe(200)
    const usages = (await usageRes.json()) as {
      data: {
        total: number
        taskCount: number
        chapterQuizCount: number
        examPaperCount: number
        items: Array<{ sourceType: string; sourceTitle: string }>
      }
    }

    if (usages.data.total > 0) {
      await expect(dialog).toContainText(`共 ${usages.data.total} 处引用`)
      await expect(dialog).toContainText(`作业 ${usages.data.taskCount}`)
      await expect(dialog).toContainText(`试卷 ${usages.data.examPaperCount}`)
      // 每条引用的标题都要真实出现在弹窗里
      for (const item of usages.data.items.slice(0, 3)) {
        await expect(dialog).toContainText(item.sourceTitle)
      }
    } else {
      await expect(dialog).toContainText('该题还没有被作业、章节测验或试卷引用')
    }

    const versionRes = await versionResponse
    expect(versionRes.status()).toBe(200)
    const versions = (await versionRes.json()) as {
      data: Array<{ versionNo: number; content: string; latest: boolean }>
    }

    await dialog.getByRole('tab', { name: /^版本/ }).click()
    if (versions.data.length > 0) {
      const rows = dialog.locator('.trace-row.version')
      await expect(rows).toHaveCount(versions.data.length)
      await expect(rows.first()).toContainText(`v${versions.data[0].versionNo}`)
      await expect(rows.first()).toContainText('当前')
    } else {
      await expect(dialog).toContainText('还没有历史版本')
    }
  })
})
