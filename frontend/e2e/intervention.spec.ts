import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * 学情干预闭环（L1-11）真栈取证：
 * 教师分析页从风险名单发起加练 → 学生「老师关注」看到同一条 → 进入指定加练 →
 * 教师填写结论关闭。用两个浏览器上下文隔离师生会话。
 */
test.describe('学情干预闭环', () => {
  test('教师发起加练、学生跟进、教师关闭', async ({ browser }) => {
    const teacherContext = await browser.newContext()
    const studentContext = await browser.newContext()
    const teacherPage = await teacherContext.newPage()
    const studentPage = await studentContext.newPage()

    try {
      await loginAs(teacherPage, 'TEACHER')

      const riskResponse = await teacherPage.request.get(
        '/api/analytics/courses/4178/risk-prediction',
      )
      expect(riskResponse.status()).toBe(200)
      const riskBody = (await riskResponse.json()) as {
        data?: { students?: Array<{ studentId: number; riskTier: string }> }
      }
      const target = riskBody.data?.students?.find((row) => row.studentId === 4)
      expect(target, '演示学生 4 应在 4178 的学生风险名单内').toBeTruthy()

      const note = `E2E 加练 ${Date.now()}`
      await teacherPage.goto('/teacher/courses/4178/analytics')
      await teacherPage.getByRole('button', { name: '发起干预' }).click()
      const createDialog = teacherPage.getByRole('dialog', { name: '发起学情干预' })
      await createDialog.locator('select').nth(0).selectOption('4')
      await createDialog.locator('select').nth(1).selectOption('PRACTICE')
      await createDialog.locator('textarea').fill(note)

      const createResponse = teacherPage.waitForResponse(
        (res) =>
          new URL(res.url()).pathname === '/api/interventions' && res.request().method() === 'POST',
        { timeout: 20000 },
      )
      await createDialog.getByRole('button', { name: '发起', exact: true }).click()
      const created = await createResponse
      expect(created.status()).toBe(200)
      const createdBody = (await created.json()) as { data: { id: number } }
      const recordId = createdBody.data.id
      expect(recordId).toBeGreaterThan(0)

      const row = teacherPage.locator('.intervention-row', { hasText: note })
      await expect(row).toContainText('王志远')
      await expect(row).toContainText('加练')

      await loginAs(studentPage, 'STUDENT')
      const myResponse = studentPage.waitForResponse(
        (res) =>
          new URL(res.url()).pathname === '/api/interventions/my' &&
          new URL(res.url()).searchParams.get('courseId') === '4178',
        { timeout: 20000 },
      )
      await studentPage.goto('/student/courses/4178/records')
      expect((await myResponse).status()).toBe(200)
      await expect(studentPage.getByText('老师关注')).toBeVisible()
      await expect(studentPage.getByText(note)).toBeVisible()

      const practiceResponse = studentPage.waitForResponse(
        (res) => new URL(res.url()).pathname === `/api/interventions/${recordId}/practice`,
        { timeout: 20000 },
      )
      await studentPage.getByRole('button', { name: '去完成加练' }).click()
      await expect(studentPage).toHaveURL(new RegExp(`intervention=${recordId}`))
      const practice = await practiceResponse
      expect(practice.status()).toBe(200)
      const practiceBody = (await practice.json()) as {
        data: Array<Record<string, unknown>>
      }
      expect(practiceBody.data.length).toBeGreaterThanOrEqual(3)
      expect(practiceBody.data.length).toBeLessThanOrEqual(5)
      expect(practiceBody.data[0]).not.toHaveProperty('correctAnswers')
      expect(practiceBody.data[0]).not.toHaveProperty('explanation')
      await expect(studentPage.getByText('老师安排的加练')).toBeVisible()

      await teacherPage.goto('/teacher/courses/4178/analytics')
      const openRow = teacherPage.locator('.intervention-row', { hasText: note })
      await expect(openRow).toBeVisible()
      await openRow.getByRole('button', { name: '填写结论并关闭' }).click()
      const closeDialog = teacherPage.getByRole('dialog', { name: '关闭干预' })
      await closeDialog.locator('textarea').fill('E2E 复核：已完成加练')
      const closeResponse = teacherPage.waitForResponse(
        (res) =>
          new URL(res.url()).pathname === `/api/interventions/${recordId}/close` &&
          res.request().method() === 'PATCH',
        { timeout: 20000 },
      )
      await closeDialog.getByRole('button', { name: '确认关闭' }).click()
      expect((await closeResponse).status()).toBe(200)
      await expect(teacherPage.getByText('干预已关闭')).toBeVisible()

      await teacherPage
        .getByRole('region', { name: '学情干预' })
        .locator('select')
        .first()
        .selectOption('CLOSED')
      const closedRow = teacherPage.locator('.intervention-row', { hasText: note })
      await expect(closedRow).toContainText('结论：E2E 复核：已完成加练')
    } finally {
      await teacherContext.close()
      await studentContext.close()
    }
  })
})
