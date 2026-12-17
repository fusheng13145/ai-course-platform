import { expect, test, type Page, type Route } from '@playwright/test'
import { setLocalStorageAuth } from './test-helpers'

test.use({
  trace: 'off',
  video: 'off',
  launchOptions: {
    executablePath: process.env.PW_CHROMIUM_EXECUTABLE || undefined,
  },
})

const COURSE_ID = 1

const graph = {
  nodes: [
    { id: 101, name: '第1章 引论', category: 'CHAPTER', importance: 10 },
    { id: 102, name: '1.1 计算模型', category: 'CHAPTER', importance: 8 },
    { id: 103, name: '1.2 复杂度', category: 'CHAPTER', importance: 8 },
    { id: 501, name: '图灵机', category: 'CONCEPT', importance: 9 },
    { id: 502, name: '时间复杂度', category: 'CONCEPT', importance: 9 },
    { id: 505, name: '   ', category: 'CONCEPT', importance: 8 },
    { id: 201, name: '第2章 算法', category: 'CHAPTER', importance: 10 },
    { id: 202, name: '2.1 排序', category: 'CHAPTER', importance: 8 },
    { id: 503, name: '快速排序', category: 'CONCEPT', importance: 9 },
    { id: 504, name: '归并排序', category: 'CONCEPT', importance: 8 },
    { id: 301, name: '第3章 空章节', category: 'CHAPTER', importance: 5 },
  ],
  links: [
    { source: 102, target: 101, relationType: '包含章节' },
    { source: 103, target: 101, relationType: '包含章节' },
    { source: 501, target: 102, relationType: '属于' },
    { source: 502, target: 103, relationType: '属于' },
    { source: 505, target: 101, relationType: '属于' },
    { source: 202, target: 201, relationType: '包含章节' },
    { source: 503, target: 202, relationType: '属于' },
    { source: 504, target: 202, relationType: '属于' },
    { source: 501, target: 503, relationType: '前置知识' },
  ],
}

async function fulfill(route: Route, data: unknown) {
  await route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ code: 200, message: 'success', data }),
  })
}

async function mockCourseGraph(page: Page, graphData: typeof graph = graph) {
  // 未专门准备的辅助端点返回空成功响应，避免测试因布局壳的次要请求断开。
  await page.route(
    (url) => url.pathname.startsWith('/api/'),
    (route) => fulfill(route, {}),
  )
  await setLocalStorageAuth(page, 'STUDENT')
  await page.route('**/api/student/courses/1', (route) =>
    fulfill(route, {
      id: COURSE_ID,
      name: '计算机网络',
      code: 'CS-NET',
      teacherName: '张老师',
      semester: '2026 秋',
      credits: 3,
      approvalStatus: 'APPROVED',
    }),
  )
  await page.route('**/api/knowledge/overview**', (route) =>
    fulfill(route, {
      totalPoints: 10,
      totalRelations: 7,
      corePoints: 4,
      coverageRate: 100,
    }),
  )
  await page.route('**/api/knowledge/relations/graph/1', (route) => fulfill(route, graphData))
}

async function clickEchartsGraphNode(
  page: Page,
  nodeName: string,
  viewClass: 'is-chapter' | 'is-relations' = 'is-chapter',
) {
  const chartHost = page.locator(`.kg-echarts.${viewClass}`)
  await chartHost.scrollIntoViewIfNeeded()
  const readPoint = () =>
    chartHost.evaluate((element, name) => {
      const chart = (
        element as HTMLElement & {
          __knowledgeGraphChart?: {
            getModel: () => {
              getSeriesByIndex: (index: number) => {
                getData?: () => {
                  count: () => number
                  getName: (index: number) => string
                  getItemLayout: (index: number) => number[] | null | undefined
                }
                coordinateSystem?: {
                  dataToPoint: (point: number[]) => number[]
                }
              }
            }
          }
        }
      ).__knowledgeGraphChart
      const series = chart?.getModel().getSeriesByIndex(0)
      const data = series?.getData?.()
      if (!data) return null
      for (let index = 0; index < data.count(); index += 1) {
        if (data.getName(index) !== name) continue
        const layout = data.getItemLayout(index)
        if (!layout) return null
        const point = series?.coordinateSystem?.dataToPoint(layout) ?? layout
        return { x: point[0], y: point[1] }
      }
      return null
    }, nodeName)

  await expect.poll(async () => Boolean(await readPoint())).toBe(true)
  // 力导向还在收敛时坐标会漂，读到的点和点击时的点不是同一处 —— 连续两次读数一致再点
  await expect
    .poll(async () => {
      const first = await readPoint()
      await page.waitForTimeout(120)
      const second = await readPoint()
      if (!first || !second) return false
      return Math.abs(first.x - second.x) < 0.5 && Math.abs(first.y - second.y) < 0.5
    })
    .toBe(true)
  const point = await readPoint()
  const box = await chartHost.locator('canvas').boundingBox()
  expect(point).toBeTruthy()
  expect(box).toBeTruthy()
  await page.mouse.click(box!.x + point!.x, box!.y + point!.y)
}

async function dragEchartsGraphNode(
  page: Page,
  nodeName: string,
  viewClass: 'is-chapter' | 'is-relations',
  deltaX: number,
  deltaY: number,
) {
  const chartHost = page.locator(`.kg-echarts.${viewClass}`)
  await chartHost.scrollIntoViewIfNeeded()
  const point = await chartHost.evaluate((element, name) => {
    const chart = (
      element as HTMLElement & {
        __knowledgeGraphChart?: {
          getModel: () => {
            getSeriesByIndex: (index: number) => {
              getData?: () => {
                count: () => number
                getName: (index: number) => string
                getItemLayout: (index: number) => number[] | null | undefined
              }
              coordinateSystem?: {
                dataToPoint: (point: number[]) => number[]
              }
            }
          }
        }
      }
    ).__knowledgeGraphChart
    const series = chart?.getModel().getSeriesByIndex(0)
    const data = series?.getData?.()
    if (!data) return null
    for (let index = 0; index < data.count(); index += 1) {
      if (data.getName(index) !== name) continue
      const layout = data.getItemLayout(index)
      if (!layout) return null
      const canvasPoint = series?.coordinateSystem?.dataToPoint(layout) ?? layout
      return { x: canvasPoint[0], y: canvasPoint[1] }
    }
    return null
  }, nodeName)
  const box = await chartHost.locator('canvas').boundingBox()
  expect(point).toBeTruthy()
  expect(box).toBeTruthy()
  await page.mouse.move(box!.x + point!.x, box!.y + point!.y)
  await page.mouse.down()
  await page.mouse.move(box!.x + point!.x + deltaX, box!.y + point!.y + deltaY, { steps: 8 })
  await page.mouse.up()
}

test('层次树：默认收起、全部展开/收起与固定根节点互控', async ({ page }, testInfo) => {
  page.on('console', (message) => {
    if (message.type() === 'error') console.error(`[browser] ${message.text()}`)
  })
  page.on('pageerror', (error) => console.error(`[pageerror] ${error.message}`))
  await mockCourseGraph(page)
  await page.goto(`/student/courses/${COURSE_ID}/graph`, { waitUntil: 'domcontentloaded' })

  await page.getByRole('button', { name: '层次树' }).click()
  const treeCanvas = page.locator('.kg-echarts.is-tree canvas')
  await expect(treeCanvas).toBeVisible({ timeout: 15000 })

  const chapterOne = page
    .locator('.kg-chapter-index-main')
    .filter({ hasText: '第1章 引论' })
    .first()
  const chapterTwo = page
    .locator('.kg-chapter-index-main')
    .filter({ hasText: '第2章 算法' })
    .first()
  const collapseAll = page.getByRole('button', { name: '全部收起' })
  const expandAll = page.getByRole('button', { name: '全部展开' })

  // 章节目录收在「图例与目录」抽屉里；抽屉又会压住右上角的全部展开/收起，
  // 所以按「开抽屉看状态 → 关抽屉点按钮」的节奏走，截图时把抽屉遮掉。
  const drawer = page.locator('#kg-side-panel')
  const openDrawer = async () => {
    if (!(await drawer.evaluate((el) => el.classList.contains('is-open')))) {
      await page.getByRole('button', { name: '图例与目录' }).click()
    }
    await expect(drawer).toHaveClass(/is-open/)
  }
  const closeDrawer = async () => {
    if (await drawer.evaluate((el) => el.classList.contains('is-open'))) {
      await page.locator('#kg-side-panel .kg-side-close').click()
    }
    await expect(drawer).not.toHaveClass(/is-open/)
  }
  const shotTree = () => treeCanvas.screenshot({ mask: [drawer] })

  await openDrawer()
  await expect(chapterOne).toHaveAttribute('aria-expanded', 'false')
  await expect(chapterTwo).toHaveAttribute('aria-expanded', 'false')
  await closeDrawer()

  await expect(collapseAll).toBeDisabled()
  await expect(expandAll).toBeEnabled()
  const collapsedCanvas = await shotTree()
  await expandAll.click()
  await expect(collapseAll).toBeEnabled()
  await expect(expandAll).toBeDisabled()
  await expect.poll(async () => (await shotTree()).equals(collapsedCanvas)).toBe(false)
  const expandedCanvas = await shotTree()

  await openDrawer()
  await expect(chapterOne).toHaveAttribute('aria-expanded', 'true')
  await expect(chapterTwo).toHaveAttribute('aria-expanded', 'true')
  await closeDrawer()

  await collapseAll.click()
  await expect.poll(async () => (await shotTree()).equals(expandedCanvas)).toBe(false)

  await openDrawer()
  await expect(chapterOne).toHaveAttribute('aria-expanded', 'false')
  await expect(chapterTwo).toHaveAttribute('aria-expanded', 'false')

  await chapterOne.click()
  await expect(chapterOne).toHaveAttribute('aria-expanded', 'true')
  await chapterTwo.click()
  await expect(chapterTwo).toHaveAttribute('aria-expanded', 'true')
  await closeDrawer()

  await collapseAll.click()
  await openDrawer()
  await expect(chapterOne).toHaveAttribute('aria-expanded', 'false')
  await expect(chapterTwo).toHaveAttribute('aria-expanded', 'false')
  await page.screenshot({
    path: testInfo.outputPath('knowledge-graph-tree.png'),
    fullPage: true,
  })
})

test('全景：节点等大、标签完整，并可逐层返回', async ({ page }) => {
  await mockCourseGraph(page)
  await page.goto(`/student/courses/${COURSE_ID}/graph`, { waitUntil: 'domcontentloaded' })

  const graph = page.locator('.kg-svg')
  const nodes = graph.locator('.kg-node')
  await expect(nodes.first()).toBeVisible()
  await expect(nodes.locator('text')).toHaveCount(await nodes.count())
  const initialLabels = await nodes.locator('text').allTextContents()
  expect(initialLabels.every((label) => label.trim().length > 0)).toBe(true)
  await expect(nodes.locator('text', { hasText: '未命名知识点 #505' })).toBeVisible()

  const viewport = graph.locator('.kg-panorama-viewport')
  const resetZoom = page.getByRole('button', { name: '重置全景缩放' })
  await expect(viewport).toHaveAttribute('transform', 'translate(0 0) scale(1)')
  await expect(resetZoom).toBeDisabled()
  await graph.hover()
  // 2026-12-06 起滚轮默认归还页面滚动，只有按住 Ctrl 才缩放
  await page.keyboard.down('Control')
  await page.mouse.wheel(0, -420)
  await page.keyboard.up('Control')
  await expect
    .poll(async () => viewport.getAttribute('transform'))
    .not.toBe('translate(0 0) scale(1)')
  await expect(resetZoom).toBeEnabled()
  await resetZoom.click()
  await expect(viewport).toHaveAttribute('transform', 'translate(0 0) scale(1)')
  await expect(resetZoom).toBeDisabled()

  const graphBox = await graph.boundingBox()
  expect(graphBox).toBeTruthy()
  const dragStartX = graphBox!.x + graphBox!.width / 2
  const dragStartY = graphBox!.y + graphBox!.height / 2
  await page.mouse.move(dragStartX, dragStartY)
  await page.mouse.down()
  await page.mouse.move(dragStartX + 90, dragStartY + 45, { steps: 6 })
  await page.mouse.up()
  await expect
    .poll(async () => viewport.getAttribute('transform'))
    .not.toBe('translate(0 0) scale(1)')
  await expect(resetZoom).toBeEnabled()
  await resetZoom.click()
  await expect(viewport).toHaveAttribute('transform', 'translate(0 0) scale(1)')

  await page.locator('.kg-segmented').getByRole('button', { name: '全部', exact: true }).click()

  const labelCollisions = await graph.evaluate((root) => {
    const labels = Array.from(root.querySelectorAll('.kg-node text')).map((element) => {
      const box = (element as SVGGraphicsElement).getBBox()
      return {
        name: element.closest('.kg-node')?.querySelector('title')?.textContent ?? '',
        left: box.x - 2,
        right: box.x + box.width + 2,
        top: box.y - 2,
        bottom: box.y + box.height + 2,
      }
    })
    const circles = Array.from(root.querySelectorAll('.kg-node circle')).map((element) => {
      const box = (element as SVGGraphicsElement).getBBox()
      return {
        name: element.closest('.kg-node')?.querySelector('title')?.textContent ?? '',
        left: box.x - 2,
        right: box.x + box.width + 2,
        top: box.y - 2,
        bottom: box.y + box.height + 2,
      }
    })
    const overlaps = (a: (typeof labels)[number], b: (typeof labels)[number]) =>
      a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top
    const textText: string[] = []
    for (let i = 0; i < labels.length; i += 1) {
      for (let j = i + 1; j < labels.length; j += 1) {
        if (overlaps(labels[i], labels[j])) textText.push(`${labels[i].name} / ${labels[j].name}`)
      }
    }
    const textNode = labels.flatMap((label) =>
      circles
        .filter((circle) => overlaps(label, circle))
        .map((circle) => `${label.name} / ${circle.name}`),
    )
    return { textText, textNode }
  })
  expect(labelCollisions).toEqual({ textText: [], textNode: [] })

  const prerequisiteLine = graph.locator('line.is-prerequisite').first()
  const chapterFrameLine = graph.locator('line.is-chapter-frame').first()
  await expect(prerequisiteLine).toBeVisible()
  await expect(chapterFrameLine).toBeVisible()
  await expect(prerequisiteLine).toHaveAttribute('marker-end', /kg-prerequisite-arrow/)
  await expect(chapterFrameLine).not.toHaveAttribute('marker-end', /kg-prerequisite-arrow/)

  const relationStyles = await Promise.all(
    [prerequisiteLine, chapterFrameLine].map((line) =>
      line.evaluate((element) => {
        const style = getComputedStyle(element)
        return { stroke: style.stroke, dash: style.strokeDasharray }
      }),
    ),
  )
  expect(relationStyles[0].stroke).not.toBe(relationStyles[1].stroke)
  expect(relationStyles[0].dash).not.toBe(relationStyles[1].dash)

  const radii = await graph
    .locator('.kg-node circle')
    .evaluateAll((circles) => circles.map((circle) => circle.getAttribute('r')))
  expect(new Set(radii)).toEqual(new Set(['8']))

  // 章节筛选 2026-12 起换成 ChapterTreeSelect：触发器是按钮，不再是原生 combobox
  const focusPicker = page.getByRole('button', { name: '聚焦章节' })
  const firstChapter = graph
    .locator('.kg-node--chapter')
    .filter({ has: page.locator('text', { hasText: '第1章 引论' }) })
    .first()

  // 点章节节点只做选中，真正的「逐层」入口是选中后出现的「聚焦本章」
  await firstChapter.locator('circle').click({ force: true })
  await page.getByRole('button', { name: '聚焦本章' }).click()
  await expect(focusPicker).toContainText('第1章 引论')
  await expect(page.getByRole('button', { name: '返回全景' })).toBeVisible()

  await expect(nodes.locator('text')).toHaveCount(await nodes.count())
  const focusedLabels = await nodes.locator('text').allTextContents()
  expect(focusedLabels.every((label) => label.trim().length > 0)).toBe(true)
  const focusedRadii = await graph
    .locator('.kg-node circle')
    .evaluateAll((circles) => circles.map((circle) => circle.getAttribute('r')))
  expect(new Set(focusedRadii)).toEqual(new Set(['8']))

  // 再往下钻一层：章节目录在「图例与目录」抽屉里（选中节点时抽屉会自动展开）
  const drawer = page.locator('#kg-side-panel')
  if (!(await drawer.evaluate((el) => el.classList.contains('is-open')))) {
    await page.getByRole('button', { name: '图例与目录' }).click()
  }
  await expect(drawer).toHaveClass(/is-open/)
  const expandChapterOne = page.getByRole('button', { name: '展开第1章 引论的小章节' })
  await expect(expandChapterOne).toBeVisible()
  await expandChapterOne.click()
  const sectionOne = page.locator('.kg-chapter-index-main').filter({ hasText: '1.1 计算模型' })
  await expect(sectionOne).toBeVisible()
  await sectionOne.click()
  await expect(focusPicker).toContainText('1.1 计算模型')
  await expect(page.getByRole('button', { name: '返回全景' })).toBeVisible()

  // 逐层回退：102 → 101 → 全图
  // 说明：选中节点会拉起右侧详情抽屉，抽屉压住这一行右侧的入口（z-index 6），
  // 用 pointer 点击会被抽屉吃掉；这里直接在按钮上派发 DOM click，只验证状态机。
  const goBack = page.getByRole('button', { name: '← 返回上一页' })
  await goBack.evaluate((el) => (el as HTMLButtonElement).click())
  await expect(focusPicker).toContainText('第1章 引论')

  await goBack.evaluate((el) => (el as HTMLButtonElement).click())
  await expect(focusPicker).toContainText('全部章节')

  // 「返回全景」直接清空回退栈，回退入口随之消失
  await page
    .getByRole('button', { name: '返回全景' })
    .evaluate((el) => (el as HTMLButtonElement).click())
  await expect(focusPicker).toContainText('全部章节')
  await expect(goBack).toHaveCount(0)
})
test('全景：标签可点击，悬停聚焦邻居并平滑进入节点', async ({ page }) => {
  await mockCourseGraph(page)
  await page.goto(`/student/courses/${COURSE_ID}/graph`, { waitUntil: 'domcontentloaded' })

  const graph = page.locator('.kg-svg')
  const viewport = graph.locator('.kg-panorama-viewport')
  const concept = graph.locator('.kg-node').filter({ hasText: '图灵机' }).first()
  const neighbor = graph.locator('.kg-node').filter({ hasText: '快速排序' }).first()
  const unrelated = graph.locator('.kg-node').filter({ hasText: '归并排序' }).first()
  const label = concept.locator('text')

  await page.locator('.kg-segmented').getByRole('button', { name: '全部', exact: true }).click()
  await expect(label).toBeVisible()
  await label.hover()
  await expect(concept).toHaveClass(/is-hovered/)
  await expect(neighbor).toHaveClass(/is-neighbor/)
  await expect(unrelated).toHaveClass(/is-hover-dim/)
  await expect(graph.locator('line.is-hover-link')).toHaveCount(2)
  await expect
    .poll(() => concept.locator('circle').evaluate((circle) => getComputedStyle(circle).transform))
    .not.toBe('none')

  const originalTransform = await viewport.getAttribute('transform')
  await label.click()
  await expect(concept).toHaveClass(/is-selected/)
  await expect.poll(async () => viewport.getAttribute('transform')).not.toBe(originalTransform)
})

test('层次树：路由模块透明折叠，4.6 等节直接挂在第4章下', async ({ page }, testInfo) => {
  const nestedGraph = {
    nodes: [
      { id: 401, name: '第4章 网络层', category: 'CHAPTER', importance: 10 },
      { id: 402, name: '路由算法与协议', category: 'CHAPTER', importance: 8 },
      { id: 404, name: '路由算法与协议', category: 'MODULE', importance: 10 },
      { id: 403, name: '4.6 互联网的路由选择协议', category: 'CONCEPT', importance: 8 },
      { id: 601, name: 'OSPF', category: 'CONCEPT', importance: 9 },
    ],
    links: [
      { source: 402, target: 401, relationType: '包含章节' },
      { source: 404, target: 402, relationType: '属于' },
      { source: 403, target: 402, relationType: '包含章节' },
      { source: 601, target: 403, relationType: '属于' },
    ],
  }
  await mockCourseGraph(page, nestedGraph)
  await page.goto(`/student/courses/${COURSE_ID}/graph`, { waitUntil: 'domcontentloaded' })
  await page.getByRole('button', { name: '层次树' }).click()
  await expect(page.locator('.kg-echarts.is-tree canvas')).toBeVisible({ timeout: 15000 })

  const chapter4 = page.locator('.kg-chapter-index button').filter({ hasText: '第4章 网络层' })
  const section46 = page
    .locator('.kg-chapter-index button')
    .filter({ hasText: '4.6 互联网的路由选择协议' })
  await expect(chapter4).toHaveAttribute('data-depth', '1')
  await expect(section46).toHaveAttribute('data-depth', '2')
  await expect(section46).toHaveAttribute('title', '第4章 网络层 / 4.6 互联网的路由选择协议')
  await expect(
    page.locator('.kg-chapter-index button').filter({ hasText: '路由算法与协议' }),
  ).toHaveCount(0)

  // 章节筛选 2026-12 界面统一后换成 ChapterTreeSelect（按钮 + 树面板），不再是原生 select：
  // 「4.6 挂在第4章下」现在体现在 option 的 title 路径上，而不是拼成「第4章 网络层下」的 label。
  await page.getByRole('button', { name: '聚焦章节' }).click()
  const section46Option = page
    .locator('.chapter-panel .chapter-pick')
    .filter({ hasText: '4.6 互联网的路由选择协议' })
  await expect(section46Option).toHaveCount(1)
  await expect(section46Option).toHaveAttribute('title', '第4章 网络层 / 4.6 互联网的路由选择协议')
  await page.keyboard.press('Escape')

  await page.screenshot({
    path: testInfo.outputPath('knowledge-graph-tree-nested-module.png'),
    fullPage: true,
  })
})

test('全景与层次树：共用全屏入口可进入并退出', async ({ page }, testInfo) => {
  await mockCourseGraph(page)
  await page.goto(`/student/courses/${COURSE_ID}/graph`, { waitUntil: 'domcontentloaded' })

  const enterFullscreen = page.getByRole('button', { name: '全屏观看关系图' })
  const exitFullscreen = page.getByRole('button', { name: '退出关系图全屏' })
  const cardIsFullscreen = () =>
    page.evaluate(() => document.fullscreenElement?.classList.contains('kg-graph-card') ?? false)

  await expect(page.locator('.kg-svg')).toBeVisible()
  await expect(enterFullscreen).toBeVisible()
  await enterFullscreen.click()
  await expect.poll(cardIsFullscreen).toBe(true)
  await expect(exitFullscreen).toBeVisible()
  await expect(exitFullscreen).toHaveAttribute('aria-pressed', 'true')
  await exitFullscreen.click()
  await expect.poll(cardIsFullscreen).toBe(false)
  await expect(enterFullscreen).toBeVisible()

  await page.getByRole('button', { name: '层次树' }).click()
  const treeCanvas = page.locator('.kg-echarts.is-tree canvas')
  await expect(treeCanvas).toBeVisible({ timeout: 15000 })
  await page.getByRole('button', { name: '全部展开' }).click()
  await expect(page.getByRole('button', { name: '全部收起' })).toBeEnabled()
  await enterFullscreen.click()
  await expect.poll(cardIsFullscreen).toBe(true)
  await expect(exitFullscreen).toBeVisible()
  await expect(page.locator('.kg-graph-card')).toHaveClass(/is-tree-fullscreen/)
  await expect(page.locator('.kg-controls')).toBeHidden()
  await expect(page.locator('.kg-scope-row')).toBeHidden()
  await expect
    .poll(async () => {
      const box = await page.locator('.kg-echarts.is-tree').boundingBox()
      return box?.height ?? 0
    })
    .toBeGreaterThan(540)
  await page.screenshot({
    path: testInfo.outputPath('knowledge-graph-tree-fullscreen.png'),
  })
  await exitFullscreen.click()
  await expect.poll(cardIsFullscreen).toBe(false)
  await expect(enterFullscreen).toBeVisible()
})

test('章节图谱：下钻后保持当前视图并可返回上一层', async ({ page }) => {
  await mockCourseGraph(page)
  await page.goto(`/student/courses/${COURSE_ID}/graph`, { waitUntil: 'domcontentloaded' })

  await page.getByRole('button', { name: '章节图谱' }).click()
  const chapterCanvas = page.locator('.kg-echarts.is-chapter canvas')
  await expect(chapterCanvas).toBeVisible({ timeout: 15000 })

  // 章节图谱用的是「选择章节图谱」这个 ChapterTreeSelect（按钮 + 树面板），
  // 与全景筛选行的「聚焦章节」不是同一个控件——两者都叫 ChapterTreeSelect，但驱动的是不同状态。
  const chapterPicker = page.getByRole('button', { name: '选择章节图谱' })
  const panel = page.locator('.chapter-panel')
  const pickChapter = async (name: string) => {
    await chapterPicker.click()
    await panel.locator('.chapter-pick').filter({ hasText: name }).first().click()
    await expect(chapterPicker).toContainText(name)
  }
  // 章节图谱进入时已有默认聚焦（模拟图默认停在 2.1 排序），这里只记录初值，回退时用它收尾
  const initialPickerText = (await chapterPicker.innerText()).trim()
  expect(initialPickerText.length).toBeGreaterThan(0)

  await pickChapter('第1章 引论')

  await clickEchartsGraphNode(page, '1.1 计算模型')
  await expect(chapterPicker).toContainText('1.1 计算模型')
  await expect(page.locator('.kg-scope-row')).toContainText('1.1 计算模型')

  const back = page.getByRole('button', { name: '← 返回上一层' })
  await expect(back).toBeEnabled()
  await back.click()
  await expect(chapterPicker).toContainText('第1章 引论')

  // 再换一个根章节：面板里根节点默认可见，挑一个不是第1章的
  await chapterPicker.click()
  const rootNames = await panel.locator('.chapter-tree-row').evaluateAll((rows) =>
    rows
      .filter((row) => (row as HTMLElement).style.paddingLeft === '6px')
      .map((row) => {
        const pick = row.querySelector('.chapter-pick') as HTMLElement | null
        return (pick?.innerText ?? '').split('\n')[0].trim()
      }),
  )
  const nextChapterName = rootNames.find((name) => name && name !== '第1章 引论')
  expect(nextChapterName, '模拟图里没有第二个章节可选').toBeTruthy()
  await panel.locator('.chapter-pick').filter({ hasText: nextChapterName! }).first().click()
  await expect(chapterPicker).toContainText(nextChapterName!)
  await expect(chapterCanvas).toBeVisible()
  await expect(back).toBeEnabled()

  await back.click()
  await expect(chapterPicker).toContainText('第1章 引论')

  await back.click()
  await expect(chapterPicker).toContainText(initialPickerText)

  await back.click()
})

test('全景图谱：持续力导向网络可缩放、拖拽、筛选并返回原入口', async ({ page }) => {
  await mockCourseGraph(page)
  await page.goto(`/student/courses/${COURSE_ID}/graph`, { waitUntil: 'domcontentloaded' })

  const panorama = page.getByRole('button', { name: '全景', exact: true })
  const relations = page.getByRole('button', { name: '全景图谱', exact: true })
  await expect(panorama).toHaveClass(/is-active/)
  await expect(page.locator('.kg-svg')).toBeVisible()
  await expect(relations).toBeVisible()

  await relations.click()
  const relationHost = page.locator('.kg-echarts.is-relations')
  const relationCanvas = relationHost.locator('canvas')
  await expect(relationCanvas).toBeVisible({ timeout: 15000 })
  await expect(relations).toHaveClass(/is-active/)
  await expect(page.locator('.kg')).toContainText('11/11 节点 · 9/9 边')
  await expect(page.locator('.kg-scope-row')).toContainText('核心知识点前 5 个')
  await expect(page.locator('.kg-scope-row')).toContainText('6 个章节')

  const coreLimit = page.getByRole('combobox', { name: '知识点数量' })
  await expect(coreLimit).toHaveValue('100')
  await expect(coreLimit.locator('option')).toHaveCount(5)
  await coreLimit.selectOption('30')
  await expect(coreLimit).toHaveValue('30')
  await expect(relationCanvas).toBeVisible()

  const readChartState = () =>
    relationHost.evaluate((element) => {
      const chart = (
        element as HTMLElement & {
          __knowledgeGraphChart?: {
            getOption: () => {
              series?: Array<{
                zoom?: number
                center?: number[]
                layout?: string
                roam?: boolean
                draggable?: boolean
                focusNodeAdjacency?: boolean
                force?: {
                  repulsion?: number
                  edgeLength?: number | number[]
                  gravity?: number
                  friction?: number
                  layoutAnimation?: boolean
                }
              }>
            }
            getModel: () => {
              getSeriesByIndex: (index: number) => {
                getData?: () => {
                  count: () => number
                  getId: (dataIndex: number) => string
                  getItemLayout: (dataIndex: number) => number[] | null | undefined
                }
                coordinateSystem?: {
                  getZoom: () => number
                  getCenter: () => number[]
                  getRoamTransform: () => number[]
                }
              }
            }
          }
        }
      ).__knowledgeGraphChart
      const series = chart?.getOption().series?.[0]
      const seriesModel = chart?.getModel().getSeriesByIndex(0)
      const coordinateSystem = seriesModel?.coordinateSystem
      const data = seriesModel?.getData?.()
      const positions: Record<string, number[]> = {}
      if (data) {
        for (let index = 0; index < data.count(); index += 1) {
          const point = data.getItemLayout(index)
          if (point) positions[data.getId(index)] = [...point]
        }
      }
      return {
        zoom: coordinateSystem?.getZoom() ?? series?.zoom ?? 1,
        center: coordinateSystem?.getCenter() ?? series?.center ?? [],
        transform: coordinateSystem?.getRoamTransform() ?? [],
        positions,
        config: {
          layout: series?.layout,
          roam: series?.roam,
          draggable: series?.draggable,
          focusNodeAdjacency: series?.focusNodeAdjacency,
          force: series?.force,
        },
      }
    })

  await expect
    .poll(async () => (await readChartState()).config)
    .toMatchObject({
      layout: 'force',
      roam: true,
      draggable: true,
      focusNodeAdjacency: true,
      force: {
        repulsion: 500,
        edgeLength: [150, 300],
        gravity: 0.1,
        friction: 0.1,
        layoutAnimation: true,
      },
    })
  expect(Object.keys((await readChartState()).positions)).toHaveLength(11)

  await clickEchartsGraphNode(page, '图灵机', 'is-relations')
  await expect(page.locator('.kg-detail-name')).toHaveText('图灵机')
  await expect(page.locator('.kg-scope-row')).toContainText('已选中「图灵机」')
  await expect(relations).toHaveClass(/is-active/)
  await expect(page.locator('.kg-echarts.is-relations')).toBeVisible()

  // 选中节点会拉起右侧详情抽屉，抽屉压住上方筛选行右端；先收起抽屉再操作筛选
  const drawer = page.locator('#kg-side-panel')
  if (await drawer.evaluate((el) => el.classList.contains('is-open'))) {
    await page.locator('#kg-side-panel .kg-side-close').click()
  }
  await expect(drawer).not.toHaveClass(/is-open/)

  // 章节筛选已是 ChapterTreeSelect（按钮 + 树面板），不再有原生 select
  const focusPicker = page.getByRole('button', { name: '聚焦章节' })
  const chapterPanel = page.locator('.chapter-panel')
  await focusPicker.click()
  await chapterPanel.locator('.chapter-pick').filter({ hasText: '第1章 引论' }).first().click()
  await expect(focusPicker).toContainText('第1章 引论')
  await expect(relations).toHaveClass(/is-active/)
  await expect(page.locator('.kg-echarts.is-relations')).toBeVisible()
  await focusPicker.click()
  await chapterPanel.locator('.chapter-all').click()
  await expect(page.locator('.kg-scope-row')).toContainText('核心知识点前 5 个')
  await expect(page.locator('.kg-echarts.is-relations')).toBeVisible()

  await dragEchartsGraphNode(page, '图灵机', 'is-relations', 55, 35)
  await expect(page.locator('.kg-echarts.is-relations canvas')).toBeVisible()

  await relationCanvas.scrollIntoViewIfNeeded()
  const beforeRoam = await readChartState()
  const canvasBox = await relationCanvas.boundingBox()
  expect(canvasBox).toBeTruthy()
  // 非 Ctrl 滚轮在捕获阶段被交还页面滚动，缩放要按住 Ctrl。
  // 用力导向布局在 wheel 瞬间仍可能重排，单次滚轮偶发不生效（2026-12-11 全量第 7 轮实测 1 例抖动）；
  // 这里最多重试 3 次，断言仍是「zoom 必须变化」，不放宽。
  let zoomed = false
  for (let attempt = 0; attempt < 3 && !zoomed; attempt++) {
    await page.mouse.move(
      canvasBox!.x + canvasBox!.width * 0.7,
      canvasBox!.y + canvasBox!.height * 0.55,
    )
    await page.keyboard.down('Control')
    await page.mouse.wheel(0, -420)
    await page.keyboard.up('Control')
    zoomed = await expect
      .poll(async () => (await readChartState()).zoom, { timeout: 2500 })
      .not.toBe(beforeRoam.zoom)
      .then(() => true)
      .catch(() => false)
  }
  expect(zoomed).toBe(true)

  // 章节视图的「下钻 / 逐层返回」在另一条用例里已覆盖，这里只验证视图往返不丢状态
  await page.getByRole('button', { name: '章节图谱', exact: true }).click()
  await expect(page.locator('.kg-echarts.is-chapter canvas')).toBeVisible({ timeout: 15000 })
  await relations.click()
  await expect(relations).toHaveClass(/is-active/)
  await expect(page.locator('.kg-echarts.is-relations canvas')).toBeVisible()
})
