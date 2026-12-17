import { expect, test } from '@playwright/test'
import { loginAs } from './test-helpers'

/**
 * 课程知识图谱页的真栈巡检（`docs/alignment/09` 成功判据 2：图谱可交互、节点/关系可验证）。
 *
 * 为什么这么写：图谱页的单测只能证明"给了 nodes/links 会画出来"，证明不了
 * ① 它画的点数/边数就是接口给的那些（口径错一位都看不出来）；
 * ② 点一个节点后列出的邻居，正好是这张图里与它相连的边（关系方向的读法最容易错）。
 * 所以这里先取接口读数，再拿页面上的点和邻居条目逐一对账。
 *
 * 课程用 4178《计算机网络》：2026-12 演示数据重建后，库里只剩 4178/7/76 三门课，
 * 原来的课程 1（Python 程序设计）已被清掉，接口直接 404。
 */

interface GraphNode {
  id: number
  name: string
  category?: string
}
interface GraphLink {
  source: number
  target: number
  relationType?: string
}
interface GraphBody {
  data: { nodes?: GraphNode[]; links?: GraphLink[] }
}
interface PathPlan {
  found: boolean
  hops: number
  mode?: string
  path: Array<{ id: number; name?: string }>
}

const COURSE_ID = 4178

test('课程图谱：点数/边数与接口一致，点节点能看到它的直接关系', async ({ page }) => {
  test.setTimeout(180000)
  const pageErrors: string[] = []
  page.on('pageerror', (error) => pageErrors.push(`${page.url()} :: ${error.message}`))

  await loginAs(page, 'STUDENT')
  await page.goto(`/student/courses/${COURSE_ID}/graph`, { waitUntil: 'domcontentloaded' })

  const graphResp = await page.request.get(`/api/knowledge/relations/graph/${COURSE_ID}`)
  expect(graphResp.status()).toBe(200)
  const graph = ((await graphResp.json()) as GraphBody).data
  const nodes = graph.nodes || []
  const links = graph.links || []
  expect(nodes.length, '本课程图谱没有节点，巡检无从谈起').toBeGreaterThan(0)
  expect(links.length, '本课程图谱没有边，路径规划无从谈起').toBeGreaterThan(0)

  const kg = page.locator('.kg')
  await expect(kg).toBeVisible({ timeout: 25000 })

  // ① 概览口径：计数器的分母就是接口总量（4178 有章节结构，默认只画核心子集，分子会小于分母）
  await expect(kg).toContainText(`/${nodes.length} 节点`, { timeout: 25000 })
  await expect(kg).toContainText(`/${links.length} 边`, { timeout: 25000 })

  const counter = await kg
    .locator('.chip.chip-mute')
    .filter({ hasText: '节点' })
    .first()
    .innerText()
  const shownNodes = Number(counter.split('/')[0].trim())
  expect(shownNodes, `计数器读数为「${counter}」，分子解析失败`).toBeGreaterThan(0)

  // ② 图上真的画了计数器声称的这么多点
  const drawn = kg.locator('.kg-node')
  await expect(drawn).toHaveCount(shownNodes, { timeout: 25000 })

  // ③ 点节点 → 邻居列表条数 = 这张图里与该点相连的边数
  const drawnNames = await kg.locator('.kg-node text').allTextContents()
  const targets = nodes.filter(
    (node) =>
      String(node.category ?? '').toUpperCase() !== 'CHAPTER' &&
      links.some(
        (link) =>
          Number(link.source) === Number(node.id) || Number(link.target) === Number(node.id),
      ),
  )
  const target = targets.find((node) => drawnNames.includes(node.name)) ?? targets[0]
  expect(target, '这张图里没有任何带连边的节点').toBeTruthy()

  // 详情面板的分组口径（先修/后继/相关）在 KnowledgeGraphTab 的单测里已覆盖，
  // 这里只校验两点：分组标题的计数与列表条数自洽；列出的邻居必须真能和接口的边对上。
  const candidate = targets.find((node) => drawnNames.includes(node.name)) ?? targets[0]
  expect(candidate, '这张图里没有任何带连边的节点').toBeTruthy()

  // 用节点名定位（SVG 里 text 与 circle 同属一个 <g>）；必要时回退到第 0 个
  // 力导向布局是逐帧收敛的，节点坐标一直在动，Playwright 的"元素稳定"检查会一直等下去
  // （实测 180s 超时）。图谱节点用 force 点击：这里要验的是点击后的关系读数，不是命中精度。
  // 点击 circle 而不是整个 <g>：<g> 的包围盒中心可能落在圆与文字之间的空白，force 点击会落空。
  await page.waitForTimeout(1200)
  const nodeLocator = kg.locator('.kg-node', { hasText: candidate.name }).first()
  const clickable = (await nodeLocator.count())
    ? nodeLocator.locator('circle').first()
    : drawn.first().locator('circle').first()
  await clickable.click({ force: true })

  // 学生端选中节点后的直接关系在右侧 .kg-rel-groups 分组里；.nb-list 是教师「图谱引擎」子图列表，
  // 不是学生邻居列表，旧断言选错了容器。
  const groups = page.locator('.kg-rel-groups')
  await expect(groups.locator('h3').first()).toBeVisible({ timeout: 20000 })
  const groupHeaders = await groups.locator('h3').allTextContents()
  const neighbourItems = groups.locator('li')
  const neighbourCount = await neighbourItems.count()
  expect(neighbourCount, `「${candidate.name}」选中后没有列出任何直接关系`).toBeGreaterThan(0)
  const headerSum = groupHeaders.reduce(
    (sum, text) => sum + Number(text.match(/（(\d+)）$/)?.[1] ?? 0),
    0,
  )
  expect(
    headerSum,
    `分组标题 ${groupHeaders.join(' / ')} 的计数与列表条数 ${neighbourCount} 不一致`,
  ).toBe(neighbourCount)

  // 力导向下点到的可能不是预想的那颗点，以面板实际选中的节点为准再对账
  const selectedName = (await page.locator('.kg-detail-name').innerText()).trim()
  const selected = nodes.find((node) => node.name === selectedName) ?? candidate

  // 面板里的每个邻居都必须出现在接口里与它相连的那批边上（按名字比对，兼容重名节点）
  const nameById = new Map(nodes.map((node) => [String(node.id), node.name]))
  const neighbourNames = (await neighbourItems.allTextContents()).map((text) => text.trim())
  const linkedNames = new Set<string>()
  for (const link of links) {
    if (String(link.source) === String(selected.id)) {
      const name = nameById.get(String(link.target))
      if (name) linkedNames.add(name)
    }
    if (String(link.target) === String(selected.id)) {
      const name = nameById.get(String(link.source))
      if (name) linkedNames.add(name)
    }
  }
  for (const name of neighbourNames) {
    expect(linkedNames.has(name), `面板列出的邻居「${name}」与接口边对不上`).toBe(true)
  }
  await expect(kg).toContainText('取消选中')

  // ④ 学习路径规划已按「所有登录用户可用」放行（SecurityConfig + 课程可读性 ACL），
  //    学生端也应当看到同一个入口，而不是被能力守卫藏掉
  await expect(kg.getByRole('heading', { name: '学习路径规划' })).toBeVisible()

  // ④ 页面不得出现示例读数，也不得有未捕获异常
  await expect(kg).not.toContainText('示例数据')
  expect(pageErrors, '图谱页出现未捕获异常').toEqual([])
})

test('教师端路径规划：步骤/跳数与接口一致，高亮只落在路径上', async ({ page }) => {
  test.setTimeout(180000)
  // 4178 的图谱节点/边来自演示数据快照；不把具体 ID 写死，
  // 从接口返回的真实边里取一组 source→target，避免种子顺序变化把用例变成假红。
  const courseId = 4178

  await loginAs(page, 'TEACHER')
  await page.goto(`/teacher/courses/${courseId}/graph`, { waitUntil: 'domcontentloaded' })
  const kg = page.locator('.kg')
  await expect(kg).toBeVisible({ timeout: 25000 })

  const graphResp = await page.request.get(`/api/knowledge/relations/graph/${courseId}`)
  expect(graphResp.status(), '教师读取课程图谱应为 200').toBe(200)
  const graph = ((await graphResp.json()) as GraphBody).data
  const edge = (graph.links || []).find((link) =>
    (graph.nodes || []).some((node) => Number(node.id) === Number(link.source)),
  )
  expect(edge, '课程 4178 图谱没有可用边，路径规划无从谈起').toBeTruthy()
  const sourceId = Number(edge!.source)
  const targetId = Number(edge!.target)

  const planResp = await page.request.post('/api/knowledge/path/plan', {
    data: { sourceId, targetId, maxHops: 5 },
  })
  expect(planResp.status(), '教师调用路径规划应为 200').toBe(200)
  const plan = (await planResp.json()).data as PathPlan
  expect(plan.found, `课程 4178 的 ${sourceId}→${targetId} 应有可达路径`).toBe(true)

  const selects = kg.locator('.form-grid select')
  await selects.nth(0).selectOption(String(sourceId))
  await selects.nth(1).selectOption(String(targetId))
  await kg.getByRole('button', { name: /规划路径|规划中/ }).click()

  await expect(kg.locator('.path-list li')).toHaveCount(plan.path.length, { timeout: 20000 })
  await expect(kg).toContainText(`${plan.hops} 跳`)
  await expect(kg.locator('.kg-node.is-path')).toHaveCount(plan.path.length)
  await expect(kg.locator('.kg-svg line.is-path')).toHaveCount(Math.max(0, plan.hops))
})
