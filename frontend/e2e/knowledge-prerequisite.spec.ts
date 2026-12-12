import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * 图谱先修约束（L0-03，真栈）：
 * - 课程默认 WARN：学生选中带直接 PREREQUISITE 的知识点时看到提醒，学习入口仍可用；
 * - 教师切到 LOCK：同一节点显示已锁定，学习入口禁用，接口 guard.blocked=true。
 * 测试结束恢复 WARN，避免污染课程设置。
 */

const COURSE_ID = 4178
const STUDENT_ID = 4
const TARGET_POINT = 20050
const TARGET_NAME = 'CSMA/CD 与交换机'
const PREREQUISITE_NAME = '分层模型与封装'

async function setMode(
  request: import('@playwright/test').APIRequestContext,
  mode: 'WARN' | 'LOCK',
) {
  const resp = await request.put(`/api/courses/${COURSE_ID}`, {
    data: { prerequisiteMode: mode },
  })
  expect(resp.status()).toBe(200)
  const body = await resp.json()
  expect(body?.data?.prerequisiteMode).toBe(mode)
}

test.describe('图谱先修约束（真栈）', () => {
  test('默认只提示不硬锁，LOCK 后学习入口禁用', async ({ browser }) => {
    test.setTimeout(120000)
    const teacherCtx = await browser.newContext()
    const studentCtx = await browser.newContext()
    const teacherPage = await teacherCtx.newPage()
    const studentPage = await studentCtx.newPage()
    await loginAs(teacherPage, 'TEACHER')
    await loginAs(studentPage, 'STUDENT')

    try {
      await setMode(teacherCtx.request, 'WARN')
      await studentPage.goto(`/student/courses/${COURSE_ID}/graph`, {
        waitUntil: 'domcontentloaded',
      })
      const search = studentPage.locator('.kg-search-input')
      await expect(search).toBeVisible({ timeout: 20000 })
      await search.fill(TARGET_NAME)
      await studentPage
        .locator('.kg-search-results button')
        .filter({ hasText: TARGET_NAME })
        .first()
        .click()

      const guard = studentPage.locator('.kg-prereq-guard')
      await expect(guard).toBeVisible({ timeout: 20000 })
      await expect(guard).toContainText('先修提醒')
      await expect(guard).toContainText(PREREQUISITE_NAME)
      await expect(studentPage.getByRole('button', { name: '读教材' })).toBeEnabled()

      const warnResp = await studentCtx.request.get(
        `/api/knowledge/points/${TARGET_POINT}/prerequisite-guard?userId=${STUDENT_ID}`,
      )
      expect(warnResp.status()).toBe(200)
      const warnBody = await warnResp.json()
      expect(warnBody?.data?.mode).toBe('WARN')
      expect(warnBody?.data?.blocked).toBe(false)

      await setMode(teacherCtx.request, 'LOCK')
      await studentPage.reload({ waitUntil: 'domcontentloaded' })
      await expect(search).toBeVisible({ timeout: 20000 })
      await search.fill(TARGET_NAME)
      await studentPage
        .locator('.kg-search-results button')
        .filter({ hasText: TARGET_NAME })
        .first()
        .click()
      await expect(guard).toBeVisible({ timeout: 20000 })
      await expect(guard).toContainText('学习入口已锁定')
      await expect(studentPage.getByRole('button', { name: '读教材' })).toBeDisabled()

      const lockResp = await studentCtx.request.get(
        `/api/knowledge/points/${TARGET_POINT}/prerequisite-guard?userId=${STUDENT_ID}`,
      )
      expect(lockResp.status()).toBe(200)
      const lockBody = await lockResp.json()
      expect(lockBody?.data?.mode).toBe('LOCK')
      expect(lockBody?.data?.blocked).toBe(true)
    } finally {
      await setMode(teacherCtx.request, 'WARN').catch(() => undefined)
      await teacherCtx.close()
      await studentCtx.close()
    }
  })
})
