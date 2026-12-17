import { expect, test, type Browser, type Page } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * SC-10 第二门课《数据结构》DS202（courseId=4343）逐页真栈巡检。
 *
 * 覆盖：ts02（4343 负责人）教师端全部课程页签、student（已选 4343）学生端全部课程页签；
 * 判据：① 点侧栏轨道页签后地址落在 /<role>/courses/4343/<tab>；② 主容器有真实正文或空态；
 * ③ 无兜底/错误文案；④ 页面无未捕获异常、/api 无 5xx/401/403；⑤ 图谱 172 节点 / 434 边、
 * 章节与作业/试卷标题为 DS202 自己的数据（不是 4178 残留）。
 */

const COURSE_ID = 4343
const FORBIDDEN_TEXT = ['该页尚未迁入新版', '页面不存在', '服务连接失败']

async function waitForPathChange(page: Page, from: string, timeout = 20000) {
  const deadline = Date.now() + timeout
  while (Date.now() < deadline) {
    if (new URL(page.url()).pathname !== from) return
    await page.waitForTimeout(100)
  }
  throw new Error(`点了没换页：${timeout}ms 内仍停在 ${from}`)
}

async function expandAllGroups(page: Page) {
  const labels = page.locator('.rail-tab-group-label')
  const count = await labels.count()
  for (let i = 0; i < count; i += 1) {
    const label = labels.nth(i)
    if ((await label.getAttribute('aria-expanded')) === 'false') await label.click()
  }
}

async function sweepTabs(
  browser: Browser,
  username: string,
  role: 'TEACHER' | 'STUDENT',
): Promise<void> {
  const context = await browser.newContext()
  const page = await context.newPage()
  const pageErrors: string[] = []
  const apiErrors: string[] = []
  page.on('pageerror', (error) => pageErrors.push(`${page.url()} :: ${error.message}`))
  page.on('response', (res) => {
    const path = new URL(res.url()).pathname
    if (!path.startsWith('/api/')) return
    const status = res.status()
    if (status >= 500 || status === 401 || status === 403) {
      apiErrors.push(`${res.request().method()} ${path} → HTTP ${status}`)
    }
  })

  try {
    await loginAs(page, role, username)
    const prefix = `/${role.toLowerCase()}/courses/${COURSE_ID}`
    await page.goto(`${prefix}/overview`, { waitUntil: 'domcontentloaded' })
    await expect(page.locator('header.course-hero')).toContainText('数据结构', {
      timeout: 20000,
    })
    await expandAllGroups(page)

    const titles = await page
      .locator('.rail-tab')
      .evaluateAll((els) =>
        els.map((el) => (el.getAttribute('title') || el.textContent || '').trim()).filter(Boolean),
      )
    expect(titles.length, `${role} 课程页签数量不足`).toBeGreaterThanOrEqual(17)

    const landed: string[] = []
    const paths: string[] = []
    for (const title of titles) {
      const from = new URL(page.url()).pathname
      const escapedTitle = title.replace(/\\/g, '\\\\').replace(/"/g, '\\"')
      const button = page.locator(`.rail-tab[title="${escapedTitle}"]`).first()
      const group = button.locator('xpath=ancestor::section[contains(@class,"rail-tab-group")]')
      const groupLabel = group.locator('.rail-tab-group-label')
      if (
        (await groupLabel.count()) > 0 &&
        (await groupLabel.getAttribute('aria-expanded')) === 'false'
      ) {
        await groupLabel.click()
      }
      await button.click()
      if (new URL(page.url()).pathname === from) {
        await page.waitForTimeout(350)
      } else {
        await waitForPathChange(page, from).catch((error: Error) => {
          throw new Error(`${role}「${title}」${error.message}`)
        })
      }
      const path = new URL(page.url()).pathname
      expect(path, `${role}「${title}」落点跑出了本课程 ${prefix}`).toContain(prefix)
      await expect(page.locator('main.main'), `${role}「${title}」没有渲染主容器`).toBeVisible({
        timeout: 15000,
      })
      const bodyText = await page.locator('main.main').innerText()
      for (const forbidden of FORBIDDEN_TEXT) {
        expect(bodyText, `${role}「${title}」出现兜底文案：${forbidden}`).not.toContain(forbidden)
      }
      await expect
        .poll(
          async () => {
            const text = (await page.locator('main.main').innerText()).trim()
            const hasEmptyState = await page
              .locator('main.main .empty-state')
              .first()
              .isVisible()
              .catch(() => false)
            return text.length > 20 || hasEmptyState
          },
          { timeout: 20000, message: `${role}「${title}」正文 20s 内仍是空白` },
        )
        .toBeTruthy()
      landed.push(`${title}→${path.replace(prefix, '') || '/overview'}`)
      paths.push(path)
    }

    const uniquePaths = new Set(paths)
    expect(uniquePaths.size, `${role} 有页签落到了同一路径：${landed.join(' | ')}`).toBe(
      paths.length,
    )

    console.log(`[ds202][${role}] ${landed.length} 个页签：${landed.join(' | ')}`)
    expect(pageErrors, `${role} 巡检期间出现未捕获异常`).toEqual([])
    expect(apiErrors, `${role} 巡检期间出现接口权限/服务错误`).toEqual([])
  } finally {
    await context.close()
  }
}

test('DS202 教师端全部页签可打开且读到第二门课真实数据', async ({ browser }) => {
  test.setTimeout(300000)
  await sweepTabs(browser, 'ts02', 'TEACHER')

  const context = await browser.newContext()
  const page = await context.newPage()
  try {
    await loginAs(page, 'TEACHER', 'ts02')
    const graphResp = await page.request.get(`/api/knowledge/relations/graph/${COURSE_ID}`)
    expect(graphResp.status()).toBe(200)
    const graph = (
      (await graphResp.json()) as {
        data: { nodes?: unknown[]; links?: unknown[] }
      }
    ).data
    expect(graph.nodes?.length, 'DS202 图谱节点数应保持 172').toBe(172)
    expect(graph.links?.length, 'DS202 图谱关系数应保持 434').toBe(434)

    await page.goto(`/teacher/courses/${COURSE_ID}/graph`, { waitUntil: 'domcontentloaded' })
    const kg = page.locator('.kg')
    await expect(kg).toBeVisible({ timeout: 25000 })
    await expect(kg).toContainText('/172 节点', { timeout: 25000 })
    await expect(kg).toContainText('/434 边', { timeout: 25000 })

    // D-04 UI 入口：图谱页「校验一致性」对齐 MySQL/引擎图谱计数与语料生命周期
    await kg.getByRole('button', { name: '校验一致性' }).click()
    const consistency = page.getByTestId('kg-consistency')
    await expect(consistency).toContainText('图谱与语料一致', { timeout: 25000 })
    await expect(consistency).toContainText('172 点 / 434 边')
    await expect(consistency).toContainText('已索引 40/40 篇')

    await page.goto(`/teacher/courses/${COURSE_ID}/chapters`, { waitUntil: 'domcontentloaded' })
    await expect(page.locator('main.main')).toContainText('第1章 绪论', { timeout: 20000 })
    await expect(page.locator('main.main')).toContainText('第2章 线性表')
  } finally {
    await context.close()
  }
})

test('DS202 学生端全部页签可打开且作业/试卷为第二门课数据', async ({ browser }) => {
  test.setTimeout(300000)
  await sweepTabs(browser, 'student', 'STUDENT')

  const context = await browser.newContext()
  const page = await context.newPage()
  try {
    await loginAs(page, 'STUDENT', 'student')
    await page.goto(`/student/courses/${COURSE_ID}/tasks`, { waitUntil: 'domcontentloaded' })
    await expect(page.locator('main.main')).toContainText('数据结构第一次作业', {
      timeout: 20000,
    })

    await page.goto(`/student/courses/${COURSE_ID}/exams`, { waitUntil: 'domcontentloaded' })
    await expect(page.locator('main.main')).toContainText('数据结构第一次阶段测验', {
      timeout: 20000,
    })
  } finally {
    await context.close()
  }
})
