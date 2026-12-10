import {
  test,
  expect,
  request,
  type APIRequestContext,
  type Browser,
  type BrowserContext,
} from '@playwright/test'
import { SITE_BASE, DEMO_PASS } from './test-helpers'

/**
 * 核心链路真栈巡检（L-02 的 M-04／M-11 段 + M-02 的开考/续考段）。
 *
 * 前置：本机起过后端（2026-11-09 起 V4 批并行端口方案：8081 + VITE_PROXY_TARGET），
 * 演示账号 admin/teacher/student 可用（V18 演示种子清除后的正式库口径；锚点课程＝课程 1）。
 * 口径：断言真实 API 读数与真实状态迁移，不打桩；不交卷（避免留下不可撤销的判分记录）。
 * 说明：开考用的试卷每轮新建并发布，跑完在 afterAll 按 id 删除（发布态的删除端点实测存在
 * 且真删），不再往库里留取证卷；除这张卷外不做其它写操作。
 */

const BASE = SITE_BASE
const PASS = DEMO_PASS
const ACCOUNTS = {
  admin: process.env.PW_ADMIN_USER || 'admin',
  // V18 清除演示种子后，ts01/st001 已不存在；正式库的 teacher/student 与课程 1 的
  // 师生/选课关系齐备（teacher id=2 任课程 1，student id=4 对课程 1 为 APPROVED 在读）。
  teacher: process.env.PW_TEACHER_USER || 'teacher',
  student: process.env.PW_STUDENT_USER || 'student',
} as const
type Role = keyof typeof ACCOUNTS

const PAPER_PREFIX = 'E2E-开考续考-守护卷'
// V18 后锚点课程＝课程 1（Python 程序设计）：teacher 任教、student APPROVED 在读、题库 3 题
const EXAM_COURSE_ID = 4178

type StorageState = Awaited<ReturnType<BrowserContext['storageState']>>
let states: Record<Role, StorageState> | null = null
let paperTitle = ''
/** 本轮自己创建并发布的取证卷 id；afterAll 逐个归档/删除，绝不碰种子卷 */
let createdPaperIds: number[] = []

async function loginState(browser: Browser, role: Role) {
  const context = await browser.newContext({ baseURL: BASE })
  const page = await context.newPage()
  await page.goto('/login', { waitUntil: 'domcontentloaded' })
  await page.fill('input[name=username]', ACCOUNTS[role])
  await page.fill('input[name=password]', PASS)
  // 「记住我」决定 user/permissions 落 localStorage 还是 sessionStorage；
  // storageState 只带 localStorage，因此这里必须勾上，否则复用态等于未登录。
  await page.check('.av-check input[type=checkbox]')
  await page.click('button[type=submit]')
  // 登录限流时页面会给 av-error；重试一次，避免把限流记成产品缺陷
  await page.waitForTimeout(2500)
  if (await page.locator('.av-error').count()) {
    const message = (await page.locator('.av-error').innerText()).trim()
    if (/频繁|限流|稍后/.test(message)) {
      await page.waitForTimeout(15000)
      await page.fill('input[name=password]', PASS)
      await page.click('button[type=submit]')
      await page.waitForTimeout(2500)
    }
  }
  await expect(page, `${role} 未落到 首页`).toHaveURL(new RegExp(`/${role}/`))
  const state = await context.storageState()
  await context.close()
  return state
}

function unwrap<T = unknown>(body: unknown): T {
  const record = (body || {}) as Record<string, unknown>
  return (record.data ?? record) as T
}

function pickList(body: unknown): Array<Record<string, unknown>> {
  const data = unwrap<Record<string, unknown>>(body)
  if (Array.isArray(data)) return data as Array<Record<string, unknown>>
  const list = (data.list || data.records || data.rows) as unknown
  return Array.isArray(list) ? (list as Array<Record<string, unknown>>) : []
}

/**
 * 从考试列表行进入答题页。
 *
 * <p>2026-11-25 起「开始作答 / 再次考试」调用 {@code window.open} 打开独立的沉浸式答题页
 * （{@code /exam-room/{paperId}}），列表页保留。旧实现只等当前页出现 {@code .question}，
 * 在新标签页口径下必然超时。这里返回真正承载答题页的 {@link Page}，调用方后续断言都跑在它上面。</p>
 */
async function startFromRow(
  page: import('@playwright/test').Page,
  row: import('@playwright/test').Locator,
): Promise<import('@playwright/test').Page> {
  const popupPromise = page.waitForEvent('popup', { timeout: 15000 }).catch(() => null)
  await row.getByRole('button', { name: /开始作答|继续作答/ }).click()
  const room = (await popupPromise) ?? page
  if (room !== page) await room.waitForLoadState('domcontentloaded')

  // 兼容旧版同页确认层：出现 .modal-panel 才点确认；新标签页直达答题页时不会出现。
  const dialog = room.locator('.modal-panel')
  await dialog.waitFor({ state: 'visible', timeout: 500 }).catch(() => {})
  if (await dialog.count()) {
    await dialog
      .getByRole('button', { name: /确定|开始|继续|进入/ })
      .first()
      .click()
  }
  return room
}

async function ensureExamPaper(
  teacherApi: APIRequestContext,
  adminApi: APIRequestContext,
): Promise<string> {
  // 每次跑新建一张独立卷：旧卷被自动交卷后按钮会变成「已完成」，复用会假红。
  // 记下本轮自己的卷 id，跑完由 afterAll 按 id 删除，不留取证卷。
  // 身份分工按 WP6 裁定：管理员只读治理、不得直接发布教学活动（/publish 对 ADMIN 返回 403），
  // 所以建卷→写题→提交审核走课程授课教师，审核通过走管理员 PATCH /approve。
  const questions = await teacherApi.get(
    `/api/questions?courseId=${EXAM_COURSE_ID}&type=SINGLE_CHOICE&page=1&size=20`,
  )
  expect(questions.ok(), '题库接口不可用').toBeTruthy()
  // 题库里存在 type=SINGLE_CHOICE 但 options 为空的探针题（安全用例造的数据），
  // 这类题在答题页不渲染选项、也无法作答；只挑真正带选项的题，避免开考链被探针题卡死。
  const questionRows = pickList(await questions.json()).filter((row) => {
    if (Array.isArray(row.options)) return row.options.length > 0
    if (typeof row.options === 'string') {
      try {
        const parsed = JSON.parse(row.options)
        return Array.isArray(parsed) && parsed.length > 0
      } catch {
        return false
      }
    }
    return false
  })
  if (!questionRows.length) return ''

  const title = `${PAPER_PREFIX}-${EXAM_COURSE_ID}-${Date.now()}`
  const created = await teacherApi.post('/api/exam-papers', {
    data: {
      courseId: EXAM_COURSE_ID,
      title,
      description: '主链 e2e 自动取证卷；跑完按 id 自清理',
      duration: 30,
      totalScore: 100,
      // 试卷默认不公布分数（exam_papers.show_score 默认 0），学生端会显示「批阅中」；
      // 这条链路要验的是判分读数，所以显式让本卷公布分数与答案。
      showScore: true,
      showCorrectAnswer: true,
      allowReview: true,
    },
  })
  expect(created.ok(), '建卷失败').toBeTruthy()
  const paperId = Number(unwrap<Record<string, unknown>>(await created.json()).id)
  expect(paperId, '建卷未返回 id').toBeGreaterThan(0)
  createdPaperIds.push(paperId)

  const payload = {
    questions: questionRows.slice(0, 2).map((row, index) => ({
      questionId: Number(row.id),
      points: 50,
      orderIndex: index,
    })),
  }
  const saved = await teacherApi.post(`/api/exam-papers/${paperId}/questions`, { data: payload })
  expect(saved.ok(), '写题失败').toBeTruthy()
  const submitted = await teacherApi.post(`/api/exam-papers/${paperId}/publish`)
  expect(submitted.ok(), '提交审核失败').toBeTruthy()
  const approved = await adminApi.patch(`/api/exam-papers/${paperId}/approve`)
  expect(approved.ok(), '审核通过失败').toBeTruthy()
  return title
}

test.describe.serial('核心链路（真栈）', () => {
  test.beforeAll(async ({ browser }) => {
    states = {
      admin: await loginState(browser, 'admin'),
      teacher: await loginState(browser, 'teacher'),
      student: await loginState(browser, 'student'),
    }
  })

  test.afterAll(async () => {
    // 只清理本轮 ensureExamPaper 自己造的卷：删前按 id 读回、标题前缀复核后才动手，
    // 绝不碰种子卷与他人历史卷（删除对题目行／考试会话／监考事件是级联语义）。
    if (!createdPaperIds.length || !states) return
    const ids = [...createdPaperIds]
    createdPaperIds = []
    const api = await request.newContext({ baseURL: BASE, storageState: states.admin })
    // 注意不能用 unwrap：data 为 null 时它会回落成整个响应体，「已删干净」会被读成「仍在库」
    const dataOf = async (res: Awaited<ReturnType<APIRequestContext['get']>>) =>
      ((await res.json().catch(() => ({}))) as Record<string, unknown>).data ?? null
    for (const paperId of ids) {
      const before = await api.get(`/api/exam-papers/${paperId}`)
      const title = String(((await dataOf(before)) as Record<string, unknown> | null)?.title ?? '')
      if (!title.startsWith(PAPER_PREFIX)) {
        console.log(`[core] 跳过清理：卷 ${paperId} 的标题「${title}」不带本轮取证卷前缀`)
        continue
      }
      const removed = await api.delete(`/api/exam-papers/${paperId}`)
      // 2026-11-01 项目主裁定（B-13 ⑳）：已产生 exam_sessions 的试卷**不得物理删除**，后端返回 409，
      // 避免 fk 级联销毁题目行／考试会话／监考事件；409 文案指定的出路是「改为归档」。
      // 本用例必然开考（就是那条 30 秒自动保存链），所以 409 是**设计内的预期结果**，不是缺陷。
      // 归档同样能把卷撤出学生可见面（学生列表只筛 status=PUBLISHED），故按裁定走归档收口。
      let archived = false
      if (!removed.ok()) {
        expect(
          removed.status(),
          `删除取证卷失败且不是裁定允许的 409：HTTP ${removed.status()}`,
        ).toBe(409)
        // 409 的文案指向归档；归档是专用端点（PUT /{id} 因 A-02 #5 明确剔除 status，
        // 不能再靠请求体把 PUBLISHED 改成 ARCHIVED）。归档只改状态，保留题目与考试记录。
        const archive = await api.post(`/api/exam-papers/${paperId}/archive`)
        expect(archive.ok(), `归档取证卷失败：HTTP ${archive.status()}`).toBeTruthy()
        archived = true
      }
      const gone = await api.get(`/api/exam-papers/${paperId}`)
      const residual = (await dataOf(gone)) as Record<string, unknown> | null
      console.log(
        `[core] 取证卷 ${paperId} 自清理：DELETE → HTTP ${removed.status()}` +
          (archived ? '（已产生考试记录，按裁定改归档）' : '') +
          `；读回 HTTP ${gone.status()} data=${archived ? `status=${String(residual?.status)}` : residual ? '仍在库' : 'null（已删干净）'}`,
      )
      if (archived) {
        expect(String(residual?.status), `归档后 ${paperId} 的状态应为 ARCHIVED`).toBe('ARCHIVED')
      } else {
        expect(residual, `删除后 ${paperId} 仍能读到试卷，自清理未生效`).toBeNull()
      }
    }
    await api.dispose()
  })

  test('管理员用户治理页是真实读数，不戴示例数据章', async ({ browser }) => {
    const context = await browser.newContext({ baseURL: BASE, storageState: states!.admin })
    const page = await context.newPage()
    await page.goto('/admin/users', { waitUntil: 'domcontentloaded' })
    await expect(page.locator('.users-body')).toBeVisible()
    await expect(page.locator('.page-kicker')).toHaveCount(0)
    await expect(page.locator('.users-body tbody tr').first()).toBeVisible()
    expect(await page.locator('.users-body tbody tr').count()).toBeGreaterThan(0)
    await expect(page.locator('body')).not.toContainText('示例数据')
    await context.close()
  })

  test('教师收件箱三块真读数，题库有导入导出入口', async ({ browser }) => {
    const context = await browser.newContext({ baseURL: BASE, storageState: states!.teacher })
    const page = await context.newPage()
    await page.goto('/teacher/inbox', { waitUntil: 'domcontentloaded' })
    await expect(page.locator('.inbox-body')).toBeVisible()
    await expect(page.locator('[data-block]')).toHaveCount(3)
    await expect(page.locator('.page-kicker')).toHaveCount(0)

    // 题库已归入课程页签；旧 /teacher/bank 会重定向到课程列表
    await page.goto(`/teacher/courses/${EXAM_COURSE_ID}/bank`, { waitUntil: 'domcontentloaded' })
    await expect(page.getByRole('button', { name: '导入', exact: true })).toBeVisible()
    await expect(page.getByRole('button', { name: '导出', exact: true })).toBeVisible()
    await expect(page.locator('body')).not.toContainText('示例数据')
    await context.close()
  })

  test('学生任务与消息是真实读数，不戴示例数据章', async ({ browser }) => {
    const context = await browser.newContext({ baseURL: BASE, storageState: states!.student })
    const page = await context.newPage()
    // 任务已归入课程页签；旧 /student/tasks 会重定向到课程列表
    await page.goto(`/student/courses/${EXAM_COURSE_ID}/tasks`, { waitUntil: 'domcontentloaded' })
    await expect(page.locator('.tasks')).toBeVisible()
    await expect(page.locator('.page-kicker')).toHaveCount(0)

    await page.goto('/student/messages', { waitUntil: 'domcontentloaded' })
    await expect(page.locator('.messages-body')).toBeVisible()
    await expect(page.locator('body')).not.toContainText('示例数据')
    await context.close()
  })

  test('其余核心页可打开并读到真数据（上传会话／AI 用量／考试／成绩管理）', async ({ browser }) => {
    const admin = await browser.newContext({ baseURL: BASE, storageState: states!.admin })
    const adminPage = await admin.newPage()
    await adminPage.goto('/admin/uploads', { waitUntil: 'domcontentloaded' })
    await expect(adminPage.getByText(/上传会话/).first()).toBeVisible()
    await expect(adminPage.locator('body')).not.toContainText('示例数据')

    // M-14：AI 用量页从「待扩展」空态转真后，必须真的走接口渲染，而不是又落回空态
    await adminPage.goto('/admin/ai-usage', { waitUntil: 'domcontentloaded' })
    await expect(adminPage.locator('.ai-usage-body')).toBeVisible()
    await expect(adminPage.locator('[data-testid="page-not-provided"]')).toHaveCount(0)
    // 真读数落在 KPI 网格里；不再用解释性文案当“不是空态”的判据
    await expect(adminPage.locator('.ai-usage-body .stat').first()).toBeVisible()
    await expect(adminPage.locator('body')).not.toContainText('示例数据')
    await admin.close()

    const teacher = await browser.newContext({ baseURL: BASE, storageState: states!.teacher })
    const teacherPage = await teacher.newPage()
    await teacherPage.goto(`/teacher/courses/${EXAM_COURSE_ID}/exams`, {
      waitUntil: 'domcontentloaded',
    })
    await expect(teacherPage.getByRole('heading', { name: '考试', exact: true })).toBeVisible()
    await teacherPage.goto(`/teacher/courses/${EXAM_COURSE_ID}/grades`, {
      waitUntil: 'domcontentloaded',
    })
    await expect(teacherPage.getByRole('heading', { name: '成绩管理', exact: true })).toBeVisible()
    await expect(teacherPage.locator('body')).not.toContainText('示例数据')
    await teacher.close()
  })

  test('学生开考→答题→刷新后续考（真实会话）', async ({ browser }) => {
    // 作答自动保存周期是 30 秒，这条用例必须等满一个周期
    test.setTimeout(120000)
    const teacherApi = await request.newContext({
      baseURL: BASE,
      storageState: states!.teacher,
    })
    const api = await request.newContext({ baseURL: BASE, storageState: states!.admin })
    paperTitle = await ensureExamPaper(teacherApi, api)
    await teacherApi.dispose()
    await api.dispose()
    test.skip(!paperTitle, '课程题库没有可用题目，无法造卷；本环境跳过开考链')

    const context = await browser.newContext({ baseURL: BASE, storageState: states!.student })
    const page = await context.newPage()
    await page.goto(`/student/courses/${EXAM_COURSE_ID}/exams`, { waitUntil: 'domcontentloaded' })
    await expect(page.locator('.exam-panel')).toBeVisible()

    const row = page.locator('.exam-row', { hasText: paperTitle })
    await expect(row, '学生考试列表里没有刚发布的卷子').toBeVisible()
    const room = await startFromRow(page, row)

    // 首帧要等 Vite 冷启动/路由懒加载把答题组件装载完；本机实测冷缓存下 >10s，
    // 10s 会把「慢」误判成「坏」。这里只放宽等待，不跳过任何业务断言。
    await expect(room.locator('.question')).toBeVisible({ timeout: 30000 })
    // 进入答题后首帧还会拉一次会话/题目，等它稳定再点，避免元素被重渲染打断
    await room.waitForTimeout(2000)
    const firstOption = room.locator('.q-options input[type=radio]').first()
    if (!(await firstOption.isChecked())) {
      await room.locator('.q-options label').first().click()
    }
    await expect(firstOption).toBeChecked()
    await expect(room.locator('.sheet-progress')).toContainText('已作答 1')
    // 作答按 30 秒周期自动保存；等一个周期再刷新，验的是服务端真的存下了
    await room.waitForTimeout(32000)

    // 刷新后仍在答题页：服务端会话仍在，选项应回填
    await room.reload({ waitUntil: 'domcontentloaded' })
    await expect(room.locator('.question')).toBeVisible({ timeout: 30000 })
    await expect(room.locator('.sheet-progress')).toContainText('已作答 1')
    await expect(room.locator('.q-options input[type=radio]').first()).toBeChecked()
    await context.close()
  })

  test('学生正式交卷，服务端判分并返回成绩', async ({ browser }) => {
    test.setTimeout(90000)
    const teacherApi = await request.newContext({
      baseURL: BASE,
      storageState: states!.teacher,
    })
    const adminApi = await request.newContext({ baseURL: BASE, storageState: states!.admin })
    const title = await ensureExamPaper(teacherApi, adminApi)
    await teacherApi.dispose()
    await adminApi.dispose()
    test.skip(!title, '课程题库没有可用题目，无法造卷；本环境跳过交卷链')
    const paperId = createdPaperIds[createdPaperIds.length - 1]

    const context = await browser.newContext({ baseURL: BASE, storageState: states!.student })
    const page = await context.newPage()
    await page.goto(`/student/courses/${EXAM_COURSE_ID}/exams`, { waitUntil: 'domcontentloaded' })
    const row = page.locator('.exam-row', { hasText: title })
    await expect(row, '学生考试列表里没有刚发布的卷子').toBeVisible()
    const room = await startFromRow(page, row)
    await expect(room.locator('.question')).toBeVisible({ timeout: 30000 })
    await room.waitForTimeout(1500)

    // 题型不定，能答就答一题；不答也允许交卷（未答题按 0 分），
    // 本用例验的是「正式交卷 → 服务端判分 → 结果页读数」整条链，而不是正确率。
    const firstRadio = room.locator('.q-options input[type=radio]').first()
    if (await firstRadio.count()) {
      await room.locator('.q-options label').first().click()
    }

    await room.getByRole('button', { name: '交卷', exact: true }).click()
    await room.getByRole('button', { name: '确认提交' }).click()
    // 答题页在独立标签页里，结果视图是房间页的 .result（不再挂在列表页 .exam-panel 下）
    await expect(room.locator('.result')).toBeVisible()
    const scoreLine = (await room.locator('.result .score b').innerText()).trim()
    expect(scoreLine, `结果页未显示判分读数：${scoreLine}`).toMatch(/\d+(\.\d+)?\s*分/)
    const uiScore = Number(scoreLine.replace(/[^\d.]/g, ''))

    // 与成绩报告交叉核对：UI 显示必须等于服务端 totalScore，防止前端本地伪造读数。
    const studentApi = await request.newContext({
      baseURL: BASE,
      storageState: states!.student,
    })
    const sessions = await studentApi.get('/api/exam-sessions/my')
    expect(sessions.ok(), '我的考试会话接口不可用').toBeTruthy()
    const session = pickList(await sessions.json()).find(
      (item) => Number(item.examPaperId) === paperId,
    )
    expect(session, `未找到试卷 ${paperId} 的考试会话`).toBeTruthy()
    const report = await studentApi.get(`/api/exam-sessions/${Number(session!.id)}/report`)
    expect(report.ok(), '成绩报告接口不可用').toBeTruthy()
    const reportData = unwrap<Record<string, unknown>>(await report.json())
    expect(Number(reportData.totalScore), '成绩报告 totalScore 与结果页不一致').toBe(uiScore)
    await studentApi.dispose()
    await context.close()
  })

  test('登录过期后清态并回登录页（真实 Cookie 失效）', async ({ browser }) => {
    // M-21 真栈冒烟：不复用 storageState 的 mock token，而是带着真实登录态进入页面后
    // 清掉 HttpOnly Cookie，再触发一次页面 API；请求应走 401 → 刷新失败 → 清态 → /login。
    const context = await browser.newContext({ baseURL: BASE, storageState: states!.student })
    const page = await context.newPage()
    await page.goto('/student/messages', { waitUntil: 'domcontentloaded' })
    await expect(page.locator('.messages-panel, .module')).toBeVisible()

    await context.clearCookies()
    await page.goto('/student/messages', { waitUntil: 'domcontentloaded' })
    await expect(page, 'Cookie 失效后未回到登录页').toHaveURL(/\/login/, { timeout: 15000 })
    await context.close()
  })
})
