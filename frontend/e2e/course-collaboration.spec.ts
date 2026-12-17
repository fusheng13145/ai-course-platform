import { expect, test, type Browser, type BrowserContext } from '@playwright/test'
import { SITE_BASE, loginAs } from './test-helpers'

/**
 * SC-09 课程协作与负责人移交 UI 接线（真栈）：
 * 用一次性临时课程（ts02 创建、admin 审批）跑通：
 * - 设置页「协作者与移交」用教师下拉（而非手填数字 ID）添加/移除协作者，读数来自真实接口；
 * - 移交负责人提交后真实变更 course.teacher_id 与移交流水，原负责人立即失去治理接口权限；
 * - 结束后删除临时课程并回收其课程定义，4178/4343 业务数据不动。
 */
type JsonBody = { code?: number; message?: string; data?: unknown }

async function loginContext(browser: Browser, username: string, role: 'TEACHER' | 'ADMIN') {
  const context = await browser.newContext({ baseURL: SITE_BASE })
  const page = await context.newPage()
  await loginAs(page, role, username)
  return { context, page }
}

function dataOf(body: JsonBody): Record<string, unknown> {
  return (body.data || {}) as Record<string, unknown>
}

test.describe('课程协作与负责人移交（真栈）', () => {
  test('设置页添加/移除协作者并移交负责人，接口读数与清理归零', async ({ browser }) => {
    test.setTimeout(120000)
    const stamp = Date.now()
    const courseName = `E2E-SC09-课程-${stamp}`
    const courseCode = `E2E-SC09-${stamp}`
    let ts02: BrowserContext | null = null
    let admin: BrowserContext | null = null
    let courseId = 0
    let definitionId = 0

    try {
      const ts02Login = await loginContext(browser, 'ts02', 'TEACHER')
      ts02 = ts02Login.context
      const page = ts02Login.page
      const adminLogin = await loginContext(browser, 'admin', 'ADMIN')
      admin = adminLogin.context

      const createResp = await ts02.request.post('/api/courses', {
        data: { name: courseName, code: courseCode, credits: 1, collegeId: 1 },
      })
      expect(createResp.status(), `创建临时课程失败：${await createResp.text()}`).toBe(200)
      const created = dataOf((await createResp.json()) as JsonBody)
      courseId = Number(created.id)
      definitionId = Number(created.definitionId || 0)
      expect(courseId).toBeGreaterThan(0)
      console.log(`[sc09] 临时课程 courseId=${courseId} definitionId=${definitionId}`)

      const approveResp = await admin.request.post(`/api/courses/${courseId}/approve`)
      expect(approveResp.status()).toBe(200)

      await page.goto(`/teacher/courses/${courseId}/settings`, { waitUntil: 'domcontentloaded' })
      await expect(page.getByRole('heading', { name: '协作者与移交' })).toBeVisible({
        timeout: 20000,
      })

      const card = page.locator('section', { hasText: '协作者与移交' }).first()
      const collabSelect = card.getByLabel('选择协作者')
      const handoverSelect = card.getByLabel('选择移交对象')

      // 当前负责人（1002）不应出现在可选协作者/移交对象里。
      await expect(collabSelect.locator('option[value="1002"]')).toHaveJSProperty('disabled', true)
      await expect(handoverSelect.locator('option[value="1002"]')).toHaveJSProperty(
        'disabled',
        true,
      )
      await expect(card.getByRole('button', { name: '添加' })).toBeDisabled()
      await expect(card.getByRole('button', { name: '移交负责人' })).toBeDisabled()

      // 添加协作者：下拉选择同院教师 teacher（id=2）→ 真实 POST → 名单回读出现。
      await collabSelect.selectOption('2')
      const addResp = page.waitForResponse(
        (res) =>
          new URL(res.url()).pathname === `/api/courses/${courseId}/collaborators` &&
          res.request().method() === 'POST',
        { timeout: 15000 },
      )
      await card.getByRole('button', { name: '添加' }).click()
      expect((await addResp).status()).toBe(200)
      await expect(card.locator('.roster-result')).toContainText('已添加协作者')
      const collabRow = card.locator('.section-row', { hasText: '#2' })
      await expect(collabRow).toBeVisible()
      await expect(collabRow.getByRole('button', { name: '移除' })).toBeVisible()
      await expect(collabSelect.locator('option[value="2"]')).toHaveJSProperty('disabled', true)

      // 移除协作者：真实 DELETE → 空态恢复，且该教师重新可选。
      const delResp = page.waitForResponse(
        (res) =>
          new URL(res.url()).pathname === `/api/courses/${courseId}/collaborators/2` &&
          res.request().method() === 'DELETE',
        { timeout: 15000 },
      )
      await collabRow.getByRole('button', { name: '移除' }).click()
      expect((await delResp).status()).toBe(200)
      await expect(card.getByText('暂无协作者')).toBeVisible()
      await expect(card.locator('.roster-result')).toContainText('已移除协作者')
      await expect(collabSelect.locator('option[value="2"]')).toHaveJSProperty('disabled', false)

      // 移交负责人：下拉选择 teacher（id=2）+ 必填原因 → 真实 POST → 回课程列表。
      await handoverSelect.selectOption('2')
      await card.getByLabel('移交原因').fill('SC-09 e2e 临时课程移交')
      const handoverResp = page.waitForResponse(
        (res) =>
          new URL(res.url()).pathname === `/api/courses/${courseId}/handover` &&
          res.request().method() === 'POST',
        { timeout: 15000 },
      )
      await card.getByRole('button', { name: '移交负责人' }).click()
      const handover = await handoverResp
      expect(handover.status()).toBe(200)
      const handoverBody = (await handover.json()) as JsonBody
      expect(handoverBody.code).toBe(200)
      expect(Number(dataOf(handoverBody).fromTeacherId)).toBe(1002)
      expect(Number(dataOf(handoverBody).toTeacherId)).toBe(2)
      expect(String(dataOf(handoverBody).reason)).toContain('SC-09 e2e')
      await expect(page).toHaveURL(/\/teacher\/courses\/?$/)

      // 原负责人立即失去治理接口权限；管理员接口读数显示课程负责人已变更且流水落库。
      const oldOwnerRead = await ts02.request.get(`/api/courses/${courseId}/collaborators`)
      expect(oldOwnerRead.status(), '原负责人移交后不应再能读取协作者治理接口').toBe(403)

      const courseRead = await admin!.request.get(`/api/courses/${courseId}`)
      expect(courseRead.status()).toBe(200)
      expect(Number(dataOf((await courseRead.json()) as JsonBody).teacherId)).toBe(2)

      const recordsRead = await admin!.request.get(`/api/courses/${courseId}/handover-records`)
      expect(recordsRead.status()).toBe(200)
      const recordsData = ((await recordsRead.json()) as JsonBody).data
      const list = Array.isArray(recordsData)
        ? (recordsData as unknown[])
        : (((recordsData || {}) as Record<string, unknown>).list as unknown[]) ||
          (((recordsData || {}) as Record<string, unknown>).records as unknown[]) ||
          []
      expect(list.length, '移交后应至少有一条移交流水').toBeGreaterThan(0)
      const matched = list.some(
        (item) => Number((item as Record<string, unknown>).toTeacherId) === 2,
      )
      expect(matched, '移交流水应包含新负责人 teacher（id=2）').toBeTruthy()
    } finally {
      if (admin && courseId) {
        const beforeDelete = await admin.request.get(`/api/courses/${courseId}`)
        if (!definitionId && beforeDelete.status() === 200) {
          definitionId = Number(dataOf((await beforeDelete.json()) as JsonBody).definitionId || 0)
        }
        const del = await admin.request.delete(`/api/courses/${courseId}`)
        console.log(`[sc09] 清理临时课程 ${courseId} → HTTP ${del.status()}`)
        if (definitionId) {
          const recycle = await admin.request.post('/api/admin/batch/course-definitions/recycle', {
            data: { definitionIds: [definitionId] },
          })
          console.log(
            `[sc09] 回收临时课程定义 ${definitionId} → HTTP ${recycle.status()} ${await recycle.text()}`,
          )
        }
      }
      await ts02?.close()
      await admin?.close()
    }
  })
})
