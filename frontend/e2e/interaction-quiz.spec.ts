import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * 随堂练习（L1-05 / L0-01，真栈）：教师发起 → 学生端作答交卷 → 即时判分
 * → 教师关闭 → 分布统计；全部自清理。
 *
 * 只动本次创建的活动（标题带唯一前缀），删除活动会级联删除作答。
 * 课程 4178 的现有成绩方案不含「随堂练习」，因此这里只验证活动闭环，
 * 不把未配置维度伪造成 0 分。
 */

const COURSE_ID = 4178
const STAMP = `E2E-QUIZ-${Date.now()}`
const QUESTION_IDS = [7006400, 7006401]

test.describe('随堂练习（真栈）', () => {
  test('教师发起 → 学生作答交卷 → 教师关闭看分布，自清理', async ({ browser }) => {
    test.setTimeout(120000)
    const teacherCtx = await browser.newContext()
    const studentCtx = await browser.newContext()
    const teacherPage = await teacherCtx.newPage()
    const studentPage = await studentCtx.newPage()
    await loginAs(teacherPage, 'TEACHER')
    await loginAs(studentPage, 'STUDENT')

    let activityId: number | undefined
    try {
      // ① 教师通过接口发起，学生端能从活动页看到同一活动
      const createResp = await teacherCtx.request.post('/api/interaction/quiz', {
        data: {
          courseId: COURSE_ID,
          title: STAMP,
          questionIds: QUESTION_IDS,
          timeLimitSeconds: 300,
        },
      })
      expect(createResp.status()).toBe(200)
      const createBody = await createResp.json()
      activityId = Number(createBody?.data?.id)
      expect(activityId, '发起后必须拿到活动 id').toBeGreaterThan(0)

      await studentPage.goto(`/student/courses/${COURSE_ID}/activities`, {
        waitUntil: 'domcontentloaded',
      })
      const row = studentPage.locator('.quiz-row').filter({ hasText: STAMP })
      await expect(row).toBeVisible({ timeout: 20000 })
      await expect(row).toContainText('进行中')
      await expect(row.locator('.quiz-question')).toHaveCount(2)

      // ② 学生作答（两题都选对），交卷后服务端即时判分
      await row.locator('.quiz-option', { hasText: '5ms' }).click()
      await row.locator('.quiz-option', { hasText: '48 位' }).click()
      await row.getByRole('button', { name: '交卷' }).click()
      await expect(row.locator('.quiz-result')).toContainText('得分 20/20', { timeout: 20000 })
      await expect(row.locator('.quiz-result .chip-ok')).toHaveCount(2)

      // ③ 教师关闭活动，分布里应有 1 人已交、平均百分比 100
      const closeResp = await teacherCtx.request.post(`/api/interaction/quiz/${activityId}/close`)
      expect(closeResp.status()).toBe(200)
      const distResp = await teacherCtx.request.get(
        `/api/interaction/quiz/${activityId}/distribution`,
      )
      expect(distResp.status()).toBe(200)
      const dist = (await distResp.json())?.data
      expect(dist?.status).toBe('CLOSED')
      expect(dist?.submittedCount).toBe(1)
      expect(dist?.averagePercentage).toBe(100)
      expect(dist?.questions?.length).toBe(2)
      expect(dist?.questions?.every((q: { correctRate?: number }) => q.correctRate === 100)).toBe(
        true,
      )
    } finally {
      if (activityId) {
        // ④ 自清理：删除已结束活动（服务端级联作答）。清理失败不遮盖主断言。
        await teacherCtx.request.delete(`/api/interaction/quiz/${activityId}`)
      }
      await teacherCtx.close()
      await studentCtx.close()
    }
  })
})
