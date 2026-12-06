import { describe, expect, it } from 'vitest'
import {
  buildChapterOptions,
  buildKnowledgeHierarchy,
  buildStableGraphLayout,
  buildVisibleGraph,
  FORCE_LAYOUT_NODE_LIMIT,
  limitCoreKnowledgeGraph,
  relationKindOf,
  shouldPrecomputeGraphLayout,
  type KnowledgeGraphLink,
  type KnowledgeGraphNode,
} from '../composables/knowledgeGraphView'

const nodes: KnowledgeGraphNode[] = [
  { id: 'root', name: '计算机网络', category: 'CHAPTER' },
  { id: 'c1', name: '第1章 概述', category: 'CHAPTER', importance: 10 },
  { id: 'c2', name: '第2章 物理层', category: 'CHAPTER', importance: 10 },
  { id: 'n1', name: '分层结构', category: 'CONCEPT', importance: 9 },
  { id: 'n2', name: '协议', category: 'CONCEPT', importance: 3 },
  { id: 'n3', name: '信道', category: 'CONCEPT', importance: 7 },
  { id: 'n4', name: '码元', category: 'CONCEPT', importance: 2 },
]

const links: KnowledgeGraphLink[] = [
  { source: 'c1', target: 'root', relationType: '包含章节' },
  { source: 'c2', target: 'root', relationType: '包含章节' },
  { source: 'n1', target: 'c1', relationType: '属于' },
  { source: 'n2', target: 'c1', relationType: '属于' },
  { source: 'n3', target: 'c2', relationType: '属于' },
  { source: 'n4', target: 'c2', relationType: '属于' },
  { source: 'n2', target: 'n1', relationType: '前置知识' },
  { source: 'n3', target: 'n1', relationType: '相关' },
]

function visibleIds(options: Parameters<typeof buildVisibleGraph>[0]) {
  return buildVisibleGraph(options).nodes.map((node) => String(node.id))
}

describe('知识图谱展示筛选', () => {
  it('没有章节数据时，核心层自动退化为全部，避免普通课程出现空图', () => {
    const graph = buildVisibleGraph({
      nodes: [
        { id: 1, name: '绪论', category: 'CONCEPT' },
        { id: 2, name: '协议分层', category: 'CONCEPT' },
      ],
      links: [{ source: 1, target: 2, relationType: '前置知识' }],
      displayLevel: 'core',
      relationFilter: 'all',
    })
    expect(graph.effectiveLevel).toBe('all')
    expect(graph.nodes.map((node) => node.id)).toEqual([1, 2])
    expect(graph.links).toHaveLength(1)
  })

  it('核心层保留章节与高重要性实体，并为没有核心实体的章节补一个代表点', () => {
    expect(
      visibleIds({
        nodes,
        links,
        displayLevel: 'core',
        relationFilter: 'all',
      }),
    ).toEqual(['root', 'c1', 'c2', 'n1', 'n3'])
  })

  it('章节层只保留章节骨架，全部层恢复所有节点', () => {
    expect(
      visibleIds({
        nodes,
        links,
        displayLevel: 'chapter',
        relationFilter: 'all',
      }),
    ).toEqual(['root', 'c1', 'c2'])

    expect(
      visibleIds({
        nodes,
        links,
        displayLevel: 'all',
        relationFilter: 'all',
      }),
    ).toEqual(nodes.map((node) => String(node.id)))
  })

  it('章节层默认隐藏教材节级子章节，聚焦父章时仍保留子层', () => {
    const nestedNodes: KnowledgeGraphNode[] = [
      { id: 'course', name: '计算机网络', category: 'CHAPTER' },
      { id: 'chapter4', name: '第4章 网络层', category: 'CHAPTER' },
      { id: 'route', name: '路由算法与协议', category: 'CHAPTER' },
      { id: 'route-point', name: 'OSPF', category: 'CONCEPT', importance: 9 },
    ]
    const nestedLinks: KnowledgeGraphLink[] = [
      { source: 'chapter4', target: 'course', relationType: '包含章节' },
      { source: 'route', target: 'chapter4', relationType: '包含章节' },
      { source: 'route-point', target: 'route', relationType: '属于' },
    ]

    expect(
      visibleIds({
        nodes: nestedNodes,
        links: nestedLinks,
        displayLevel: 'chapter',
        relationFilter: 'all',
      }),
    ).toEqual(['course', 'chapter4'])

    const coreOverview = visibleIds({
      nodes: nestedNodes,
      links: nestedLinks,
      displayLevel: 'core',
      relationFilter: 'all',
    })
    expect(coreOverview).not.toContain('route')
    expect(coreOverview).not.toContain('route-point')

    const focused = visibleIds({
      nodes: nestedNodes,
      links: nestedLinks,
      displayLevel: 'chapter',
      relationFilter: 'all',
      focusedChapterId: 'chapter4',
    })
    expect(focused).toContain('route')
    expect(focused).toContain('route-point')
  })

  it('章节聚焦只保留目标章、子章节、直接实体与必要的祖先章节', () => {
    const graph = buildVisibleGraph({
      nodes,
      links,
      displayLevel: 'all',
      relationFilter: 'all',
      focusedChapterId: 'c1',
    })
    expect(graph.nodes.map((node) => String(node.id))).toEqual(['root', 'c1', 'n1', 'n2'])
    expect(
      graph.links.every(
        (link) =>
          graph.nodes.some((node) => String(node.id) === String(link.source)) &&
          graph.nodes.some((node) => String(node.id) === String(link.target)),
      ),
    ).toBe(true)
  })

  it('关系筛选只保留对应语义边，并裁剪返回边的两端', () => {
    const prerequisite = buildVisibleGraph({
      nodes,
      links,
      displayLevel: 'all',
      relationFilter: 'prerequisite',
    })
    expect(prerequisite.links.map((link) => relationKindOf(link))).toEqual(['prerequisite'])
    expect(prerequisite.links[0].source).toBe('n2')
    expect(prerequisite.links[0].target).toBe('n1')

    const structure = buildVisibleGraph({
      nodes,
      links,
      displayLevel: 'all',
      relationFilter: 'structure',
    })
    expect(structure.links).toHaveLength(6)
    expect(structure.links.every((link) => relationKindOf(link) === 'structure')).toBe(true)
  })

  it('搜索命中后显示命中点、直接邻居和章节位置', () => {
    const graph = buildVisibleGraph({
      nodes,
      links,
      displayLevel: 'core',
      relationFilter: 'all',
      query: '信道',
    })
    expect(graph.nodes.map((node) => String(node.id))).toEqual(['root', 'c1', 'c2', 'n1', 'n3'])
    expect(graph.links.every((link) => link.source !== 'n4' && link.target !== 'n4')).toBe(true)
  })

  it('选中知识点的视图只保留该点、直接邻居和必要章节', () => {
    const graph = buildVisibleGraph({
      nodes,
      links,
      displayLevel: 'core',
      relationFilter: 'all',
      selectedId: 'n2',
    })
    expect(graph.nodes.map((node) => String(node.id))).toEqual(['root', 'c1', 'n1', 'n2'])
    expect(graph.links).toEqual([
      { source: 'n2', target: 'c1', relationType: '属于' },
      { source: 'n2', target: 'n1', relationType: '前置知识' },
    ])
  })

  it('全景图谱按重要性和连接度选出前 N 个核心点，并保留章节骨架', () => {
    const selection = limitCoreKnowledgeGraph({ nodes, links, limit: 2 })

    expect(selection.nodes.map((node) => String(node.id))).toEqual([
      'root',
      'c1',
      'c2',
      'n1',
      'n3',
    ])
    expect(selection.links.map((link) => `${link.source}->${link.target}`)).toEqual([
      'c1->root',
      'c2->root',
      'n1->c1',
      'n3->c2',
      'n3->n1',
    ])
    expect(selection.chapterCount).toBe(3)
    expect(selection.selectedCoreCount).toBe(2)
    expect(selection.totalCoreCount).toBe(4)
  })

  it('全景图谱选择全部时恢复所有知识点，重复计算结果稳定', () => {
    const first = limitCoreKnowledgeGraph({ nodes, links, limit: 'all' })
    const second = limitCoreKnowledgeGraph({ nodes, links, limit: 'all' })

    expect(first.nodes).toEqual(nodes)
    expect(first.links).toEqual(links)
    expect(second.nodes.map((node) => node.id)).toEqual(first.nodes.map((node) => node.id))
    expect(second.links.map((link) => `${link.source}->${link.target}`)).toEqual(
      first.links.map((link) => `${link.source}->${link.target}`),
    )
  })
})

describe('稳定图谱布局', () => {
  it('按节点 ID 生成确定坐标，重复计算不会改变位置', () => {
    const first = buildStableGraphLayout({ nodes, links, width: 1000, height: 720 })
    const second = buildStableGraphLayout({ nodes, links, width: 1000, height: 720 })

    expect(new Set(first.keys())).toEqual(new Set(nodes.map((node) => String(node.id))))
    for (const [id, point] of first) {
      expect(second.get(id)).toEqual(point)
      expect(Number.isFinite(point[0])).toBe(true)
      expect(Number.isFinite(point[1])).toBe(true)
    }
  })

  it('大图使用预计算模式，所有节点仍在画布边界内', () => {
    const largeNodes: KnowledgeGraphNode[] = Array.from({ length: 476 }, (_, index) => ({
      id: `point-${index}`,
      name: `知识点 ${index}`,
      category: index < 10 ? 'CHAPTER' : 'CONCEPT',
    }))
    const largeLinks: KnowledgeGraphLink[] = largeNodes.slice(10).map((node, index) => ({
      source: node.id,
      target: `point-${index % 10}`,
      relationType: '属于',
    }))
    const positions = buildStableGraphLayout({
      nodes: largeNodes,
      links: largeLinks,
      width: 1200,
      height: 800,
      padding: 40,
    })

    expect(shouldPrecomputeGraphLayout(FORCE_LAYOUT_NODE_LIMIT)).toBe(false)
    expect(shouldPrecomputeGraphLayout(largeNodes.length)).toBe(true)
    expect(positions.size).toBe(largeNodes.length)
    for (const [x, y] of positions.values()) {
      expect(x).toBeGreaterThanOrEqual(40)
      expect(x).toBeLessThanOrEqual(1160)
      expect(y).toBeGreaterThanOrEqual(40)
      expect(y).toBeLessThanOrEqual(760)
    }
    const points = [...positions.values()]
    let closest = Number.POSITIVE_INFINITY
    for (let left = 0; left < points.length; left += 1) {
      for (let right = left + 1; right < points.length; right += 1) {
        closest = Math.min(
          closest,
          Math.hypot(points[left][0] - points[right][0], points[left][1] - points[right][1]),
        )
      }
    }
    expect(closest).toBeGreaterThanOrEqual(18)
  })
})

describe('层次知识树', () => {
  it('按章节骨架和属于关系生成可展开分支，知识点作为章节叶子节点', () => {
    const hierarchy = buildKnowledgeHierarchy({ nodes, links })

    expect(hierarchy).not.toBeNull()
    expect(hierarchy?.chapterCount).toBe(2)
    expect(hierarchy?.sectionCount).toBe(0)
    expect(hierarchy?.attachedPointCount).toBe(4)
    expect(hierarchy?.unassignedPointCount).toBe(0)

    const courseChapter = hierarchy?.root.children?.[0]
    expect(courseChapter?.name).toBe('计算机网络')
    expect(courseChapter?.children?.map((node) => node.name)).toEqual([
      '第1章 概述',
      '第2章 物理层',
    ])
    expect(courseChapter?.children?.[0].children?.map((node) => node.name)).toEqual([
      '分层结构',
      '协议',
    ])
  })

  it('未挂接章节的知识点单独计数，不伪造章节归属', () => {
    const hierarchy = buildKnowledgeHierarchy({
      nodes: [...nodes, { id: 'loose', name: '孤立知识点', category: 'CONCEPT' }],
      links,
    })

    expect(hierarchy?.attachedPointCount).toBe(4)
    expect(hierarchy?.unassignedPointCount).toBe(1)
    expect(JSON.stringify(hierarchy)).not.toContain('孤立知识点')
  })

  it('节节点和同名模块不额外长成一支，统一折叠到父章', () => {
    const nestedNodes: KnowledgeGraphNode[] = [
      { id: 'chapter4', name: '第4章 网络层', category: 'CHAPTER' },
      { id: 'route', name: '路由算法与协议', category: 'CHAPTER' },
      { id: 'route-module', name: '路由算法与协议', category: 'MODULE', importance: 10 },
      { id: 'section46', name: '4.6 互联网的路由选择协议', category: 'CONCEPT' },
      { id: 'section461', name: '4.6.1 路由选择的基本概念', category: 'CONCEPT' },
      { id: 'ospf', name: 'OSPF', category: 'CONCEPT', importance: 9 },
    ]
    const nestedLinks: KnowledgeGraphLink[] = [
      { source: 'route', target: 'chapter4', relationType: '包含章节' },
      { source: 'route-module', target: 'route', relationType: '属于' },
      { source: 'section46', target: 'route', relationType: '包含章节' },
      { source: 'section461', target: 'section46', relationType: '包含章节' },
      { source: 'ospf', target: 'section461', relationType: '属于' },
    ]
    const hierarchy = buildKnowledgeHierarchy({
      nodes: nestedNodes,
      links: nestedLinks,
    })

    expect(hierarchy).not.toBeNull()
    expect(hierarchy?.root.children?.map((node) => node.name)).toEqual(['第4章 网络层'])
    expect(hierarchy?.root.children?.[0].children?.map((node) => node.name)).toEqual([
      '4.6 互联网的路由选择协议',
    ])

    const options = buildChapterOptions(
      hierarchy!.root,
      new Map([
        ['chapter4', 0],
        ['section46', 0],
        ['section461', 1],
      ]),
    )
    const chapter4 = options.find((option) => option.id === 'chapter4')
    const section46 = options.find((option) => option.id === 'section46')
    const section461 = options.find((option) => option.id === 'section461')

    expect(chapter4).toMatchObject({ depth: 1, name: '第4章 网络层' })
    expect(section46).toMatchObject({
      depth: 2,
      parentId: 'chapter4',
      parentName: '第4章 网络层',
    })
    expect(section46?.label).toContain('4.6 互联网的路由选择协议')
    expect(section46?.label).toContain('第4章 网络层')
    expect(section461).toMatchObject({
      depth: 3,
      parentId: 'section46',
      parentName: '4.6 互联网的路由选择协议',
    })
    expect(options.some((option) => option.id === 'route')).toBe(false)
    expect(JSON.stringify(hierarchy)).not.toContain('"route-module"')
    expect(options.indexOf(section46!)).toBeGreaterThan(options.indexOf(chapter4!))
    expect(options.indexOf(section461!)).toBeGreaterThan(options.indexOf(section46!))
  })

  it('章和节的编号按数字段自然排序，不把 4.10 排在 4.2 前面', () => {
    const numberedNodes: KnowledgeGraphNode[] = [
      { id: 'course', name: '计算机网络', category: 'CHAPTER' },
      { id: 'chapter10', name: '第10章 无线网络和移动网络', category: 'CHAPTER' },
      { id: 'chapter4', name: '第4章 网络层', category: 'CHAPTER' },
      { id: 'section410', name: '4.10 IPv6', category: 'CHAPTER' },
      { id: 'section42', name: '4.2 网际协议', category: 'CHAPTER' },
      { id: 'section41', name: '4.1 网络层提供的两种服务', category: 'CHAPTER' },
      { id: 'section41010', name: '4.10.10 过渡策略', category: 'CHAPTER' },
      { id: 'section4102', name: '4.10.2 IPv6 地址', category: 'CHAPTER' },
      { id: 'section4101', name: '4.10.1 IPv6 数据报', category: 'CHAPTER' },
    ]
    const numberedLinks: KnowledgeGraphLink[] = [
      { source: 'chapter10', target: 'course', relationType: '包含章节' },
      { source: 'chapter4', target: 'course', relationType: '包含章节' },
      { source: 'section410', target: 'chapter4', relationType: '包含章节' },
      { source: 'section42', target: 'chapter4', relationType: '包含章节' },
      { source: 'section41', target: 'chapter4', relationType: '包含章节' },
      { source: 'section41010', target: 'section410', relationType: '包含章节' },
      { source: 'section4102', target: 'section410', relationType: '包含章节' },
      { source: 'section4101', target: 'section410', relationType: '包含章节' },
    ]
    const hierarchy = buildKnowledgeHierarchy({
      nodes: numberedNodes,
      links: numberedLinks,
    })

    const course = hierarchy?.root.children?.[0]
    const chapter4 = course?.children?.find((node) => node.id === 'chapter4')

    expect(course?.children?.map((node) => node.name)).toEqual([
      '第4章 网络层',
      '第10章 无线网络和移动网络',
    ])
    expect(chapter4?.children?.map((node) => node.name)).toEqual([
      '4.1 网络层提供的两种服务',
      '4.2 网际协议',
      '4.10 IPv6',
    ])
    expect(chapter4?.children?.[2].children?.map((node) => node.name)).toEqual([
      '4.10.1 IPv6 数据报',
      '4.10.2 IPv6 地址',
      '4.10.10 过渡策略',
    ])
  })
})
