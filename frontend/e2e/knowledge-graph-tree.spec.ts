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
    .locator('.kg-chapter-index button')
    .filter({ hasText: '第1章 引论' })
    .first()
  const chapterTwo = page
    .locator('.kg-chapter-index button')
    .filter({ hasText: '第2章 算法' })
    .first()

  const collapseAll = page.getByRole('button', { name: '全部收起' })
  const expandAll = page.getByRole('button', { name: '全部展开' })
  await expect(chapterOne).toHaveAttribute('aria-expanded', 'false')
  await expect(chapterTwo).toHaveAttribute('aria-expanded', 'false')
  await expect(collapseAll).toBeDisabled()
  await expect(expandAll).toBeEnabled()

  const collapsedCanvas = await treeCanvas.screenshot()
  await expandAll.click()
  await expect(chapterOne).toHaveAttribute('aria-expanded', 'true')
  await expect(chapterTwo).toHaveAttribute('aria-expanded', 'true')
  await expect(collapseAll).toBeEnabled()
  await expect(expandAll).toBeDisabled()
  await expect.poll(async () => (await treeCanvas.screenshot()).equals(collapsedCanvas)).toBe(false)

  const expandedCanvas = await treeCanvas.screenshot()
  await collapseAll.click()
  await expect(chapterOne).toHaveAttribute('aria-expanded', 'false')
  await expect(chapterTwo).toHaveAttribute('aria-expanded', 'false')
  await expect.poll(async () => (await treeCanvas.screenshot()).equals(expandedCanvas)).toBe(false)

  await chapterOne.click()
  await expect(chapterOne).toHaveAttribute('aria-expanded', 'true')
  await chapterTwo.click()
  await expect(chapterTwo).toHaveAttribute('aria-expanded', 'true')

  await collapseAll.click()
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
  await page.mouse.wheel(0, -420)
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

  const focusSelect = page.getByRole('combobox', { name: '聚焦章节' })
  await graph.locator('.kg-node--chapter').first().locator('circle').click({ force: true })
  const goBack = page.getByRole('button', { name: '← 返回上一页' })
  await expect(goBack).toBeVisible()
  await expect(page.getByRole('button', { name: '返回全景' })).toBeVisible()
  await goBack.click()
  await expect(goBack).toHaveCount(0)
  await expect(focusSelect).toHaveValue('')

  const firstChapter = nodes
    .filter({ has: page.locator('text', { hasText: '第1章 引论' }) })
    .first()
  await firstChapter.locator('circle').click({ force: true })
  await expect(page.getByRole('button', { name: '聚焦本章' })).toBeVisible()
  await page.getByRole('button', { name: '聚焦本章' }).click()
  await expect(focusSelect).toHaveValue('101')

  await expect(nodes.locator('text')).toHaveCount(await nodes.count())
  const focusedLabels = await nodes.locator('text').allTextContents()
  expect(focusedLabels.every((label) => label.trim().length > 0)).toBe(true)
  const focusedRadii = await graph
    .locator('.kg-node circle')
    .evaluateAll((circles) => circles.map((circle) => circle.getAttribute('r')))
  expect(new Set(focusedRadii)).toEqual(new Set(['8']))

  const expandChapterOne = page.getByRole('button', { name: '展开第1章 引论的小章节' })
  await expect(expandChapterOne).toBeVisible()
  await expandChapterOne.click()
  await expect(
    page.locator('.kg-chapter-index-main').filter({ hasText: '1.1 计算模型' }),
  ).toBeVisible()
  await page.locator('.kg-chapter-index-main').filter({ hasText: '1.1 计算模型' }).click()
  await expect(focusSelect).toHaveValue('102')
  await expect(page.getByRole('button', { name: '返回全景' })).toBeVisible()

  await goBack.click()
  await expect(focusSelect).toHaveValue('101')
  await goBack.click()
  await expect(focusSelect).toHaveValue('')
  await goBack.click()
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

  const chapterSelect = page.locator('.kg-control-field select').filter({
    has: page.locator('option', { hasText: '全部章节' }),
  })
  await expect(chapterSelect.locator('option[value="403"]')).toContainText('第4章 网络层下')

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

  const chapterSelect = page.locator('.kg-chapter-select')
  const initialChapterId = await chapterSelect.inputValue()
  await chapterSelect.selectOption('101')
  await expect(chapterSelect).toHaveValue('101')

  await clickEchartsGraphNode(page, '1.1 计算模型')
  await expect(chapterSelect).toHaveValue('102')
  await expect(page.locator('.kg-scope-row')).toContainText('1.1 计算模型')

  const back = page.getByRole('button', { name: '← 返回上一层' })
  await expect(back).toBeEnabled()
  await back.click()
  await expect(chapterSelect).toHaveValue('101')
  await expect(back).toBeEnabled()

  const optionIds = await chapterSelect
    .locator('option')
    .evaluateAll((options) => options.map((option) => (option as HTMLOptionElement).value))
  const nextChapterId = optionIds.find((id) => !['101', '102'].includes(id))
  expect(nextChapterId).toBeTruthy()

  await chapterSelect.selectOption(nextChapterId!)

  await expect(chapterSelect).toHaveValue(nextChapterId!)
  await expect(chapterCanvas).toBeVisible()
  await expect(back).toBeEnabled()

  await back.click()
  await expect(chapterSelect).toHaveValue('101')
  await expect(back).toBeEnabled()

  await back.click()
  await expect(chapterSelect).toHaveValue(initialChapterId)

  await back.click()
  await expect(page.locator('.kg-chapter-picker')).toBeHidden()
  await expect(page.locator('.kg-svg')).toBeVisible()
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

  const coreLimit = page.getByRole('combobox', { name: '核心知识点数量' })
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

  const focusSelect = page.getByRole('combobox', { name: '聚焦章节' })
  await focusSelect.selectOption('101')
  await expect(relations).toHaveClass(/is-active/)
  await expect(page.locator('.kg-echarts.is-relations')).toBeVisible()
  await focusSelect.selectOption('')
  await expect(page.locator('.kg-scope-row')).toContainText('核心知识点前 5 个')
  await expect(page.locator('.kg-echarts.is-relations')).toBeVisible()

  await dragEchartsGraphNode(page, '图灵机', 'is-relations', 55, 35)
  await expect(page.locator('.kg-echarts.is-relations canvas')).toBeVisible()

  await relationCanvas.scrollIntoViewIfNeeded()
  const beforeRoam = await readChartState()
  const canvasBox = await relationCanvas.boundingBox()
  expect(canvasBox).toBeTruthy()
  await page.mouse.move(
    canvasBox!.x + canvasBox!.width * 0.7,
    canvasBox!.y + canvasBox!.height * 0.55,
  )
  await page.mouse.wheel(0, -420)
  await expect.poll(async () => (await readChartState()).zoom).not.toBe(beforeRoam.zoom)

  await page.getByRole('button', { name: '章节图谱', exact: true }).click()
  await expect(page.locator('.kg-echarts.is-chapter canvas')).toBeVisible({ timeout: 15000 })
  await page.getByRole('button', { name: '← 返回上一层' }).click()
  await expect(relations).toHaveClass(/is-active/)
  await expect(page.locator('.kg-echarts.is-relations canvas')).toBeVisible()
})
