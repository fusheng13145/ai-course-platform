import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * 作业自评/互评（L0-05，真栈）：
 * - 教师启用配置并按截止后确定性分配；
 * - 学生匿名评价（排除本人），提交后教师汇总可见；
 * - 教师作废后汇总排除，最后清空配置与分派，保证不污染演示库。
 */
const COURSE_ID = 4178
const TASK_ID = 7010070
const TASK_TITLE = '第1-2章作业：网络体系结构与物理层'
const BASE = `/api/tasks/${TASK_ID}/peer-review`

test.describe('作业自评互评（真栈）', () => {
  test('配置→分配→学生匿名评价→教师汇总→作废→清空', async ({ browser }) => {
    test.setTimeout(180000)
    const teacherCtx = await browser.newContext()
    const teacherPage = await teacherCtx.newPage()
    await loginAs(teacherPage, 'TEACHER')

    try {
      // 先清理历史残留，保证断言从默认关闭开始
      await teacherCtx.request.delete(BASE)

      const configResp = await teacherCtx.request.put(`${BASE}/config`, {
        data: { enabled: true, selfWeight: 10, peerWeight: 10, reviewerCount: 2 },
      })
      expect(configResp.ok()).toBeTruthy()

      const generateResp = await teacherCtx.request.post(`${BASE}/generate`)
      expect(generateResp.ok()).toBeTruthy()
      const generated = (await generateResp.json()).data as number
      expect(generated).toBeGreaterThan(0)

      await teacherPage.goto(`/teacher/courses/${COURSE_ID}/tasks`, {
        waitUntil: 'domcontentloaded',
      })
      const teacherRow = teacherPage.locator('tr').filter({ hasText: TASK_TITLE }).first()
      await expect(teacherRow).toBeVisible({ timeout: 20000 })
      await teacherRow.getByRole('button', { name: '互评' }).click()
      const teacherDialog = teacherPage.getByRole('dialog', { name: new RegExp('自评 / 互评') })
      await expect(teacherDialog).toBeVisible()
      await expect(teacherDialog).toContainText('形成性汇总')
      await expect(teacherDialog).toContainText('分派明细')
      await expect(teacherDialog).toContainText('匿名互评')
      await teacherPage.keyboard.press('Escape')

      const studentCtx = await browser.newContext()
      const studentPage = await studentCtx.newPage()
      await loginAs(studentPage, 'STUDENT', 'student3')
      await studentPage.goto(`/student/courses/${COURSE_ID}/tasks`, {
        waitUntil: 'domcontentloaded',
      })
      const studentRow = studentPage.locator('tr').filter({ hasText: TASK_TITLE }).first()
      await expect(studentRow).toBeVisible({ timeout: 20000 })
      const [studentDetail] = await Promise.all([
        studentPage.waitForEvent('popup'),
        studentRow.getByRole('button', { name: '查看详情' }).click(),
      ])
      await studentDetail.waitForLoadState('domcontentloaded')
      const panel = studentDetail.locator('.peer-review-student')
      await expect(panel).toBeVisible({ timeout: 20000 })

      const peerCard = panel.locator('.pr-card').filter({ hasText: '同伴评价' }).first()
      const targetCard = (await peerCard.count()) ? peerCard : panel.locator('.pr-card').first()
      await targetCard.getByRole('button', { name: '去评价' }).click()
      await targetCard.locator('input[type="number"]').fill('88')
      await targetCard
        .locator('textarea')
        .fill('结构清楚，论证充分，建议补充一个反例并说明边界条件。')
      await targetCard.getByRole('button', { name: '提交评价' }).click()
      await expect(targetCard).toContainText('已提交', { timeout: 15000 })
      await expect(targetCard).toContainText('我的评分：88')

      const summaryResp = await teacherCtx.request.get(`${BASE}/summary`)
      expect(summaryResp.ok()).toBeTruthy()
      const summary = (await summaryResp.json()).data as {
        submittedAssignments: number
        items: Array<{ flagCount?: number }>
      }
      expect(summary.submittedAssignments).toBeGreaterThanOrEqual(1)

      const assignmentsResp = await teacherCtx.request.get(`${BASE}/assignments`)
      const assignments = (await assignmentsResp.json()).data as Array<{
        id: number
        status: string
      }>
      const submitted = assignments.find((item) => item.status === 'SUBMITTED')
      expect(submitted, '学生提交后教师端应能看到 SUBMITTED 分派').toBeTruthy()

      const voidResp = await teacherCtx.request.post(
        `${BASE}/assignments/${submitted!.id}/void?reason=${encodeURIComponent('e2e 作废')}`,
      )
      expect(voidResp.ok()).toBeTruthy()
      const afterVoid = await teacherCtx.request.get(`${BASE}/summary`)
      const afterVoidData = (await afterVoid.json()).data as {
        submittedAssignments: number
        voidedAssignments: number
      }
      expect(afterVoidData.submittedAssignments).toBe(0)
      expect(afterVoidData.voidedAssignments).toBe(1)

      const clearResp = await teacherCtx.request.delete(BASE)
      expect(clearResp.ok()).toBeTruthy()
      const afterClear = await teacherCtx.request.get(`${BASE}/assignments`)
      expect((await afterClear.json()).data).toEqual([])
      const configAfter = await teacherCtx.request.get(`${BASE}/config`)
      const configData = (await configAfter.json()).data as { enabled: boolean }
      expect(configData.enabled).toBe(false)

      await studentCtx.close()
      await teacherCtx.close()
    } finally {
      // 失败也尝试清理，避免把分派留在演示库
      await teacherCtx.request.delete(BASE).catch(() => {})
      await teacherCtx.close().catch(() => {})
    }
  })
})
