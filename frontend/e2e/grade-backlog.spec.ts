import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * L1-02 成绩公示/冻结写链路浏览器 e2e。
 *
 * 真栈一次性临时课程（code=E2E-L102-*，由 globalTeardown 兜底清场）：
 * API 建课→管理员审批→成绩方案+两条维度分→教师成绩页 CapabilityPanel
 * 「成绩公示」发起真实 POST→「成绩冻结/解冻」真实 POST→学生读取快照 84 分且 FROZEN。
 */

type JsonBody = { code?: number; data?: Record<string, unknown> }
const dataOf = (body: JsonBody): Record<string, unknown> =>
  (body.data && typeof body.data === 'object' ? body.data : {}) as Record<string, unknown>

test('L1-02 成绩公示与冻结经成绩页按钮真实落库并可被学生读到', async ({ browser }) => {
  test.setTimeout(180000)
  const teacherCtx = await browser.newContext()
  const page = await teacherCtx.newPage()
  const adminCtx = await browser.newContext()
  const adminPage = await adminCtx.newPage()
  const studentCtx = await browser.newContext()
  const studentPage = await studentCtx.newPage()
  let courseId = 0
  let definitionId = 0
  try {
    await loginAs(page, 'TEACHER', 'teacher')
    await loginAs(adminPage, 'ADMIN', 'admin')
    const code = `E2E-L102-${Date.now()}`
    const createResp = await page.request.post('/api/courses', {
      data: { name: `E2E-L102 演练 ${code}`, code, credits: 1, collegeId: 1 },
    })
    expect(createResp.status(), await createResp.text()).toBe(200)
    const created = dataOf((await createResp.json()) as JsonBody)
    courseId = Number(created.id)
    definitionId = Number(created.definitionId || 0)
    const approve = await adminPage.request.post(`/api/courses/${courseId}/approve`)
    expect(approve.status()).toBe(200)

    const policyResp = await page.request.post('/api/grade/policy', {
      data: {
        courseId,
        name: 'L1-02 总评',
        components: [
          { key: 'homework', name: '作业', weight: 40 },
          { key: 'exam', name: '期末考试', weight: 60 },
        ],
        isDefault: true,
      },
    })
    expect(policyResp.status(), await policyResp.text()).toBe(200)
    const policyId = Number(dataOf((await policyResp.json()) as JsonBody).id)
    expect(policyId).toBeGreaterThan(0)
    for (const [componentKey, score] of [
      ['homework', 90],
      ['exam', 80],
    ] as const) {
      const itemResp = await page.request.post('/api/grade/item', {
        data: {
          policyId,
          studentId: 4,
          componentKey,
          score,
          rawScore: score,
        },
      })
      expect(itemResp.status(), await itemResp.text()).toBe(200)
    }

    await page.goto(`/teacher/courses/${courseId}/grades`, { waitUntil: 'domcontentloaded' })
    await expect(page.getByRole('heading', { name: '成绩发布与申诉处理' })).toBeVisible({
      timeout: 20000,
    })
    const publishCard = page.locator('article.capability-card', { hasText: '成绩公示' }).first()
    await expect(publishCard).toBeVisible({ timeout: 20000 })
    await expect(publishCard.getByRole('button')).toBeEnabled({ timeout: 15000 })

    const publishWait = page.waitForResponse(
      (res) =>
        new URL(res.url()).pathname === `/api/grade/publish/course/${courseId}` &&
        res.request().method() === 'POST',
      { timeout: 15000 },
    )
    await publishCard.getByRole('button').click()
    const publishRes = await publishWait
    expect(publishRes.status(), await publishRes.text()).toBe(200)
    const publishBody = dataOf((await publishRes.json()) as JsonBody)
    expect(publishBody.status).toBe('PUBLISHED')
    expect(Number(publishBody.snapshotCount)).toBe(1)
    await expect(publishCard.locator('.capability-result')).toContainText('PUBLISHED')

    const freezeCard = page.locator('article.capability-card', { hasText: '成绩冻结/解冻' }).first()
    await expect(freezeCard).toBeVisible()
    const freezeWait = page.waitForResponse(
      (res) =>
        new URL(res.url()).pathname === `/api/grade/freeze/course/${courseId}` &&
        res.request().method() === 'POST',
      { timeout: 15000 },
    )
    await freezeCard.getByRole('button').click()
    const freezeRes = await freezeWait
    expect(freezeRes.status(), await freezeRes.text()).toBe(200)
    expect(dataOf((await freezeRes.json()) as JsonBody).status).toBe('FROZEN')

    await loginAs(studentPage, 'STUDENT', 'student')
    const snapRes = await studentPage.request.get(`/api/grade/final/me/${courseId}/snapshot`)
    expect(snapRes.status(), await snapRes.text()).toBe(200)
    const snap = dataOf((await snapRes.json()) as JsonBody)
    expect(Number(snap.total)).toBe(84)
    expect(snap.frozen).toBe('FROZEN')
  } finally {
    if (courseId && adminPage) {
      if (!definitionId) {
        const detail = await adminPage.request.get(`/api/courses/${courseId}`)
        if (detail.status() === 200) {
          definitionId = Number(dataOf((await detail.json()) as JsonBody).definitionId || 0)
        }
      }
      await adminPage.request.delete(`/api/courses/${courseId}`).catch(() => {})
      if (definitionId) {
        await adminPage.request
          .post('/api/admin/batch/course-definitions/recycle', {
            data: { definitionIds: [definitionId] },
          })
          .catch(() => {})
      }
    }
    await studentCtx.close()
    await adminCtx.close()
    await teacherCtx.close()
  }
})
