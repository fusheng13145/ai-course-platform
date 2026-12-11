import { expect, test } from '@playwright/test'
import { mkdtempSync, readFileSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { loginAs } from './test-helpers'

/**
 * 课程资源闭环（F3）：教师经 UI 上传 → 学生端课程空间看得到 → 下载拿到原文件 → 自清理。
 *
 * 为什么要有这一条：资源上传此前只有「管理端分片会话」那条后台链路的用例，
 * 课程级的「教师传、学生取」从未在真栈上跑通过；而学生端资源区是本批新加的界面
 * （此前学生侧只有章节正文，没有资源入口），必须有一条端到端证据证明它不是摆设。
 *
 * 口径：只动自己造的那一个文件——上传后用 **唯一前缀** 定位资源 ID，清理只删这一条；
 * 绝不碰种子资源。课程用 1（教师 ts01 任教、学生 st001 已选），与题库那条 spec 同源。
 */

const COURSE_ID = 4178
const STAMP = `E2E-RES-${Date.now()}`

test.describe('课程资源（真栈）', () => {
  test('教师上传 → 学生看到并可下载 → 自清理', async ({ browser }) => {
    test.setTimeout(120000)
    // 用真 PNG（1x1）：上传端按扩展名白名单拦 .txt，后端还要过 MIME 与魔数校验，
    // 随手写个假后缀的文件连第一道门都过不去。
    const fileName = `${STAMP}.png`
    const content = Buffer.from(
      'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==',
      'base64',
    )
    const dir = mkdtempSync(join(tmpdir(), 'e2e-res-'))
    const filePath = join(dir, fileName)
    writeFileSync(filePath, content)

    // ① 教师经 UI 上传
    const teacherCtx = await browser.newContext()
    const teacherPage = await teacherCtx.newPage()
    await loginAs(teacherPage, 'TEACHER')
    await teacherPage.goto(`/teacher/courses/${COURSE_ID}/chapters`, {
      waitUntil: 'domcontentloaded',
    })
    await expect(teacherPage.getByRole('button', { name: '上传资源' })).toBeVisible({
      timeout: 20000,
    })
    await teacherPage.getByRole('button', { name: '上传资源' }).click()
    await teacherPage.locator('input[type="file"]').setInputFiles(filePath)
    await expect(teacherPage.getByText(fileName)).toBeVisible({ timeout: 15000 })
    await teacherPage.getByRole('button', { name: '上传', exact: true }).click()
    await expect(teacherPage.locator('tbody')).toContainText(fileName, { timeout: 30000 })

    // 取本次造出来的那一条（按唯一前缀过滤，绝不按第一条猜）
    const listResp = await teacherCtx.request.get(`/api/resources/course/${COURSE_ID}`)
    expect(listResp.status()).toBe(200)
    const listBody = await listResp.json()
    const rows: Array<{ id: number; fileName: string }> = Array.isArray(listBody?.data)
      ? listBody.data
      : []
    const created = rows.find((row) => String(row.fileName || '').includes(STAMP))
    expect(created, `上传后在资源列表里找不到 ${fileName}`).toBeTruthy()
    const resourceId = created!.id

    try {
      // ② 学生端：课程空间的「课程资料」标签页能看到这条资源
      //    （章节页的 reader-resources 区块已随阅读器改版并入当前知识点上下文，不再单独承载课程资料）
      const studentCtx = await browser.newContext()
      const studentPage = await studentCtx.newPage()
      await loginAs(studentPage, 'STUDENT')
      await studentPage.goto(`/student/courses/${COURSE_ID}/resources`, {
        waitUntil: 'domcontentloaded',
      })
      const resourceSection = studentPage.locator('.course-resources')
      await expect(resourceSection).toBeVisible({ timeout: 20000 })
      await expect(resourceSection).toContainText(fileName, { timeout: 20000 })

      // ③ 下载：真拿到文件，文件名与内容都对得上
      const downloadPromise = studentPage.waitForEvent('download', { timeout: 30000 })
      await resourceSection
        .locator('tr', { hasText: fileName })
        .getByRole('button', { name: '下载' })
        .click()
      const download = await downloadPromise
      expect(download.suggestedFilename()).toBe(fileName)
      const savedPath = await download.path()
      expect(savedPath, '下载事件没有落到磁盘').toBeTruthy()
      expect(readFileSync(savedPath!).equals(content), '下载内容与上传内容不一致').toBe(true)

      await studentCtx.close()
    } finally {
      // ④ 自清理：只删本次造的那一条
      const del = await teacherCtx.request.delete(`/api/resources/${resourceId}`)
      expect([200, 204].includes(del.status()), `清理资源失败：HTTP ${del.status()}`).toBe(true)
      const after = await teacherCtx.request.get(`/api/resources/course/${COURSE_ID}`)
      const afterBody = await after.json()
      const remaining = (Array.isArray(afterBody?.data) ? afterBody.data : []).filter(
        (row: { fileName?: string }) => String(row.fileName || '').includes(STAMP),
      )
      expect(remaining, '清理后仍有本次前缀的资源残留').toHaveLength(0)
      await teacherCtx.close()
    }
  })

  test('访问统计按人天去重 → 设为必读 → 学生完成计入任务点 → 自清理', async ({ browser }) => {
    test.setTimeout(150000)
    const stamp = `E2E-READ-${Date.now()}`
    const fileName = `${stamp}.png`
    const content = Buffer.from(
      'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==',
      'base64',
    )
    const teacherCtx = await browser.newContext()
    const teacherPage = await teacherCtx.newPage()
    await loginAs(teacherPage, 'TEACHER')

    let resourceId = 0
    let itemId = 0
    try {
      const outlineResp = await teacherCtx.request.get(`/api/chapters/course/${COURSE_ID}/outline`)
      const chapterId = Number((await outlineResp.json())?.data?.chapters?.[0]?.id || 0)
      expect(chapterId, '课程没有可用章节').toBeGreaterThan(0)

      // ① 经接口造一条本次专属资源（不碰种子资源，便于精确清理）
      const uploadResp = await teacherCtx.request.post('/api/resources/upload', {
        multipart: {
          file: { name: fileName, mimeType: 'image/png', buffer: content },
          courseId: String(COURSE_ID),
          chapterId: String(chapterId),
          description: stamp,
        },
      })
      expect(uploadResp.status()).toBe(200)
      const uploadBody = await uploadResp.json()
      resourceId = Number(uploadBody?.data?.id || 0)
      expect(resourceId, '上传接口未返回资源 ID').toBeGreaterThan(0)

      // ② 学生同日两次预览：统计必须只计 1 人 1 次
      const studentCtx = await browser.newContext()
      const studentPage = await studentCtx.newPage()
      await loginAs(studentPage, 'STUDENT')
      for (let i = 0; i < 2; i += 1) {
        const preview = await studentCtx.request.get(`/api/resources/${resourceId}/preview`)
        expect(preview.status(), `第 ${i + 1} 次预览失败`).toBe(200)
      }
      const statsResp = await teacherCtx.request.get(`/api/resources/${resourceId}/access-stats`)
      expect(statsResp.status()).toBe(200)
      const stats = (await statsResp.json())?.data
      expect(stats.viewCount, '同日同人重复预览应只计 1 次').toBe(1)
      expect(stats.viewerCount).toBe(1)

      // ③ 资源中心 UI：访问弹窗读到同一去重读数
      await teacherPage.goto('/teacher/resources', { waitUntil: 'domcontentloaded' })
      const row = teacherPage.locator('.res-table tbody tr', { hasText: fileName })
      await expect(row).toBeVisible({ timeout: 30000 })
      await row.getByRole('button', { name: '访问' }).click()
      const accessSummary = teacherPage.locator('.access-summary')
      await expect(accessSummary).toContainText('去重预览 1', { timeout: 15000 })
      await teacherPage
        .locator('.modal-panel', { hasText: '资源访问' })
        .locator('.modal-foot .btn')
        .click()

      // ④ 设为必读：选章节 + 10 秒阈值，生成 DOCUMENT 任务点
      await row.getByRole('button', { name: '必读', exact: true }).click()
      const requiredModal = teacherPage.locator('.modal-panel', { hasText: '设为必读' })
      await expect(requiredModal).toBeVisible({ timeout: 15000 })
      await requiredModal.locator('input[type="number"]').fill('10')
      await requiredModal.getByRole('button', { name: '设为必读', exact: true }).click()
      await expect(requiredModal).toBeHidden({ timeout: 15000 })

      // ⑤ 教师大纲里确认新任务点（同资源、计入任务点）
      const createdOutlineResp = await teacherCtx.request.get(
        `/api/chapters/course/${COURSE_ID}/outline`,
      )
      const outline = (await createdOutlineResp.json())?.data
      const walk = (nodes: Array<Record<string, unknown>>): void => {
        for (const node of nodes || []) {
          const items = (node.items as Array<Record<string, unknown>>) || []
          for (const item of items) {
            if (Number(item.resourceId) === resourceId && item.isTaskPoint === true) {
              itemId = Number(item.id)
            }
          }
          walk((node.children as Array<Record<string, unknown>>) || [])
        }
      }
      walk((outline?.chapters as Array<Record<string, unknown>>) || [])
      expect(itemId, '设为必读后教师大纲里没有对应任务点').toBeGreaterThan(0)

      // ⑥ 学生首次上报 15 秒停留（服务端首报上限 15s）→ 完成态与完成人数都要变
      const progressResp = await studentCtx.request.post(
        `/api/student/courses/${COURSE_ID}/items/${itemId}/progress`,
        { data: { dwellSeconds: 15 } },
      )
      expect(progressResp.status()).toBe(200)
      const progress = (await progressResp.json())?.data
      expect(progress.completed, '学生停留达标后任务点未完成').toBe(true)

      const afterOutlineResp = await teacherCtx.request.get(
        `/api/chapters/course/${COURSE_ID}/outline`,
      )
      const afterOutline = (await afterOutlineResp.json())?.data
      let completedCount = 0
      const walkAfter = (nodes: Array<Record<string, unknown>>): void => {
        for (const node of nodes || []) {
          const items = (node.items as Array<Record<string, unknown>>) || []
          for (const item of items) {
            if (Number(item.id) === itemId) completedCount = Number(item.completedCount || 0)
          }
          walkAfter((node.children as Array<Record<string, unknown>>) || [])
        }
      }
      walkAfter((afterOutline?.chapters as Array<Record<string, unknown>>) || [])
      expect(completedCount, '必读任务点完成人数没有随学生完成增加').toBeGreaterThanOrEqual(1)

      await studentCtx.close()
    } finally {
      if (itemId) {
        const delItem = await teacherCtx.request.delete(`/api/chapters/items/${itemId}`)
        expect(
          [200, 204].includes(delItem.status()),
          `清理任务点失败：HTTP ${delItem.status()}`,
        ).toBe(true)
      }
      if (resourceId) {
        const del = await teacherCtx.request.delete(`/api/resources/${resourceId}`)
        expect([200, 204].includes(del.status()), `清理资源失败：HTTP ${del.status()}`).toBe(true)
        const after = await teacherCtx.request.get(`/api/resources/course/${COURSE_ID}`)
        const afterBody = await after.json()
        const remaining = (Array.isArray(afterBody?.data) ? afterBody.data : []).filter(
          (row: { fileName?: string }) => String(row.fileName || '').includes(stamp),
        )
        expect(remaining, '清理后仍有本次前缀的资源残留').toHaveLength(0)
      }
      await teacherCtx.close()
    }
  })
})
