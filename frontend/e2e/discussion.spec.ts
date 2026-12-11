import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * 讨论得分（L1-13，真栈）：学生发话题 + 两条回复 → 教师评分 → 学生端看到
 * 参与分/质量分与成绩方案状态 → 自清理。
 *
 * 只动本次造的话题：标题带唯一前缀，清理只删这一条（作者删除会级联回复）。
 * 课程 4178 的成绩方案当前未含讨论维度，因此同时断言「未计入成绩方案」，
 * 防止把未配置误显示成 0 分。
 */

const COURSE_ID = 4178
const STAMP = `E2E-DISC-${Date.now()}`

test.describe('课程讨论得分（真栈）', () => {
  test('学生参与/质量分可见，未计入成绩方案不冒充 0 分，自清理', async ({ browser }) => {
    test.setTimeout(120000)
    const teacherCtx = await browser.newContext()
    const studentCtx = await browser.newContext()
    const teacherPage = await teacherCtx.newPage()
    const studentPage = await studentCtx.newPage()
    await loginAs(teacherPage, 'TEACHER')
    await loginAs(studentPage, 'STUDENT')

    let topicId: number | undefined
    try {
      // ① 学生发话题 + 两条回复
      const topicResp = await studentCtx.request.post('/api/discussion/topic', {
        data: { courseId: COURSE_ID, title: STAMP, content: '端到端验证讨论得分' },
      })
      expect(topicResp.status()).toBe(200)
      const topicBody = await topicResp.json()
      topicId = Number(topicBody?.data?.id)
      expect(topicId, '创建话题后必须拿到 id').toBeGreaterThan(0)

      const replyIds: number[] = []
      for (const content of ['第一条回复', '第二条回复']) {
        const replyResp = await studentCtx.request.post(
          `/api/discussion/topic/${topicId}/reply`,
          { data: { content } },
        )
        expect(replyResp.status()).toBe(200)
        const replyBody = await replyResp.json()
        replyIds.push(Number(replyBody?.data?.id))
      }

      // ② 教师给两条回复评分 80 / 90
      for (const [index, score] of [80, 90].entries()) {
        const scoreResp = await teacherCtx.request.post(
          `/api/discussion/post/${replyIds[index]}/score`,
          { data: { score } },
        )
        expect(scoreResp.status()).toBe(200)
      }

      // ③ 学生本人接口：质量分 85、2 条已评分；参与分按课程话题基数计算
      const statsResp = await studentCtx.request.get(
        `/api/discussion/course/${COURSE_ID}/my-stats`,
      )
      expect(statsResp.status()).toBe(200)
      const stats = (await statsResp.json())?.data
      expect(stats?.qualityScore).toBe(85)
      expect(stats?.scoredPostCount).toBe(2)
      expect(stats?.postCount).toBeGreaterThanOrEqual(2)
      expect(stats?.participationScore).toBeGreaterThan(0)
      expect(stats?.gradeComponents).toEqual([])

      // ④ 学生端讨论页：两栏分数与「未计入成绩方案」都可见
      await studentPage.goto(`/student/courses/${COURSE_ID}/discussion`, {
        waitUntil: 'domcontentloaded',
      })
      const scoreBar = studentPage.locator('.topic-stats').first()
      await expect(scoreBar).toContainText('参与分', { timeout: 20000 })
      await expect(scoreBar).toContainText(String(stats.participationScore))
      await expect(scoreBar).toContainText('质量分 85')
      await expect(scoreBar).toContainText(`2/${stats.postCount} 条已评分`)
      await expect(scoreBar).toContainText('未计入成绩方案')
    } finally {
      // ⑤ 作者删除话题（级联回复），确认列表无唯一前缀残留
      if (topicId) {
        const del = await studentCtx.request.delete(`/api/discussion/${topicId}`)
        expect([200, 204]).toContain(del.status())
      }
      const list = await studentCtx.request.get(
        `/api/discussion/topic/course/${COURSE_ID}?keyword=${encodeURIComponent(STAMP)}`,
      )
      expect(list.status()).toBe(200)
      const records = (await list.json())?.data?.records ?? []
      expect(records.some((row: { title?: string }) => row.title === STAMP)).toBe(false)
      await teacherCtx.close()
      await studentCtx.close()
    }
  })
})
