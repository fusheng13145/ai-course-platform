import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * 综合测验组卷与学情回流（L0-04，真栈）：
 * - 课程考试页提供统一「智能组卷」入口，弹窗可选整门课程 / 按章节知识点；
 * - CHAPTER 组卷由服务端解析章节知识点，标题与描述回填章节；
 * - 组卷结果可查知识点回流（无已阅卷会话时也要返回结构而不是报错）；
 * - 清理本次创建的草稿卷。
 */

const COURSE_ID = 4178
const CHAPTER_ID = 7003004
const CHAPTER_TITLE = '第4章 网络层'

test.describe('综合测验组卷与学情回流（真栈）', () => {
  test('章节组卷后按知识点回流，且考试页有统一入口', async ({ browser }) => {
    test.setTimeout(120000)
    const teacherCtx = await browser.newContext()
    const teacherPage = await teacherCtx.newPage()
    await loginAs(teacherPage, 'TEACHER')
    let paperId: number | null = null

    try {
      await teacherPage.goto(`/teacher/courses/${COURSE_ID}/exams`, {
        waitUntil: 'domcontentloaded',
      })
      const composeButton = teacherPage.getByRole('button', { name: '智能组卷' }).first()
      await expect(composeButton).toBeVisible({ timeout: 20000 })
      await composeButton.click()
      const dialog = teacherPage.getByRole('dialog', { name: '智能组卷' })
      await expect(dialog).toBeVisible()
      await expect(dialog.locator('select').first()).toContainText('按章节知识点')
      await teacherPage.keyboard.press('Escape')

      const composeResp = await teacherCtx.request.post('/api/exam-papers/auto-compose', {
        data: {
          courseId: COURSE_ID,
          scope: 'CHAPTER',
          chapterId: CHAPTER_ID,
          duration: 30,
          status: 'DRAFT',
          typeRules: { SINGLE_CHOICE: 2 },
        },
      })
      expect(composeResp.status()).toBe(200)
      const composed = await composeResp.json()
      paperId = Number(composed?.data?.id)
      expect(paperId).toBeGreaterThan(0)
      expect(composed?.data?.title).toContain(CHAPTER_TITLE)
      expect(String(composed?.data?.description)).toContain(CHAPTER_TITLE)
      expect(Number(composed?.data?.questionCount)).toBeGreaterThan(0)

      const analysisResp = await teacherCtx.request.get(
        `/api/exam-papers/${paperId}/knowledge-analysis`,
      )
      expect(analysisResp.status()).toBe(200)
      const analysis = await analysisResp.json()
      expect(Number(analysis?.data?.paperId)).toBe(paperId)
      expect(Number(analysis?.data?.questionCount)).toBe(Number(composed?.data?.questionCount))
      expect(Array.isArray(analysis?.data?.knowledgePoints)).toBe(true)
      expect(Number(analysis?.data?.gradedSessionCount)).toBeGreaterThanOrEqual(0)
    } finally {
      if (paperId) {
        await teacherCtx.request.delete(`/api/exam-papers/${paperId}`).catch(() => undefined)
      }
      await teacherCtx.close()
    }
  })
})
