import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * 学生待办统一聚合（L1-08）真栈取证：首页 KPI 与「待办」列表都必须来自
 * `GET /api/student/todos` 的同一次读数，不以页面出现文字自证。
 *
 * 只读：不动任何学习数据。
 */

test.describe('学生待办聚合', () => {
  test('首页待办 KPI 与列表对照 /api/student/todos 读数', async ({ page }) => {
    await loginAs(page, 'STUDENT')

    const todosResponse = page.waitForResponse(
      (res) =>
        new URL(res.url()).pathname === '/api/student/todos' && res.request().method() === 'GET',
      { timeout: 20000 },
    )
    await page.goto('/student/home')

    const res = await todosResponse
    expect(res.status()).toBe(200)
    const body = (await res.json()) as {
      data: {
        total: number
        assignmentCount: number
        chapterItemCount: number
        examCount: number
        signInCount: number
        items: Array<{ type: string; title: string }>
      }
    }
    const data = body.data

    // 计数同源：四类之和必须等于总数
    expect(data.assignmentCount + data.chapterItemCount + data.examCount + data.signInCount).toBe(
      data.total,
    )

    const kpi = page.locator('.kpi', { hasText: '待办' })
    await expect(kpi.locator('.v')).toHaveText(`${data.total}项`, { timeout: 15000 })

    const rows = page.locator('.sh-task-list li')
    await expect(rows).toHaveCount(Math.min(data.total, 5))
    if (data.total > 0) {
      await expect(rows.first()).toContainText(data.items[0].title)
    } else {
      await expect(page.locator('.sh-tasks')).toContainText('没有待办')
    }
  })
})
