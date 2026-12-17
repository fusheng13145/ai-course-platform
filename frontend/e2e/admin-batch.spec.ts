import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * SC-06 管理员批处理 UI 接线（真栈）：
 * - 课程治理批处理面板必须出现在管理端课程中心，两个动作都能表单化提交；
 * - 「课程定义自动回收」用仍被课程引用的真实定义 129 走一次写请求：
 *   服务端必须拒绝回收并回显原因，不产生任何数据变更（真库变体由
 *   tools/ops/sc06-batch-admin-drill.py 覆盖）；
 * - 选课与名单页必须嵌入「名单自动退选」，未选课程前提交按钮禁用。
 */
test.describe('管理端批处理（真栈）', () => {
  test('课程治理批处理与名单自动退选面板可提交且回显真实读数', async ({ browser }) => {
    test.setTimeout(120000)
    const ctx = await browser.newContext()
    const page = await ctx.newPage()
    await loginAs(page, 'ADMIN')

    await page.goto('/admin/courses', { waitUntil: 'domcontentloaded' })
    await expect(page.getByRole('heading', { name: '课程治理批处理' })).toBeVisible({
      timeout: 20000,
    })

    const recycleCard = page.locator('article', { hasText: '课程定义自动回收' })
    await expect(recycleCard.getByRole('heading', { name: '课程定义自动回收' })).toBeVisible()
    const teacherCard = page.locator('article', { hasText: '批量调整课程教师' })
    await expect(teacherCard.getByRole('heading', { name: '批量调整课程教师' })).toBeVisible()
    await expect(
      teacherCard.getByRole('button', { name: '提交' }),
      '未选课程与教师前不允许提交跨教师批处理',
    ).toBeDisabled()

    await recycleCard.getByLabel('课程定义 ID（逗号分隔）').fill('129')
    const recycleResp = page.waitForResponse(
      (res) =>
        new URL(res.url()).pathname === '/api/admin/batch/course-definitions/recycle' &&
        res.request().method() === 'POST',
      { timeout: 20000 },
    )
    await recycleCard.getByRole('button', { name: '提交' }).click()
    const recycle = await recycleResp
    expect(recycle.status()).toBe(200)
    const recycleBody = (await recycle.json()) as {
      code: number
      data?: { recycled?: number; results?: Array<{ definitionId?: number; reason?: string }> }
    }
    expect(recycleBody.code).toBe(200)
    expect(recycleBody.data?.recycled).toBe(0)
    expect(recycleBody.data?.results?.[0]?.definitionId).toBe(129)
    expect(recycleBody.data?.results?.[0]?.reason).toContain('仍被')
    await expect(recycleCard.locator('.capability-result')).toContainText('仍被')

    await page.goto('/admin/enrollments', { waitUntil: 'domcontentloaded' })
    await expect(
      page.getByRole('heading', { name: '名单自动退选', level: 3 }),
      '选课与名单页应嵌入名单自动退选面板',
    ).toBeVisible({ timeout: 20000 })
    const withdrawCard = page.locator('article', { hasText: '名单自动退选' })
    await expect(withdrawCard.getByRole('button', { name: '提交' })).toBeDisabled()
    const withdrawCourseSelect = withdrawCard
      .locator('label', { hasText: '课程' })
      .locator('select')
    await expect(withdrawCourseSelect.locator('option').first()).toBeAttached({ timeout: 20000 })
    await withdrawCourseSelect.selectOption({ index: 1 })
    await expect(withdrawCard.getByRole('button', { name: '提交' })).toBeEnabled()
  })
})
