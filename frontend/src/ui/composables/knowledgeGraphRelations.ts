import {
  relationTypeOf,
  type KnowledgeGraphLink,
  type KnowledgeGraphNode,
} from './knowledgeGraphView'

interface ForceGraphLink {
  source: string
  target: string
  value: string
}

interface RelationsGraphView<Node extends KnowledgeGraphNode, Link extends KnowledgeGraphLink> {
  nodes: Node[]
  links: Link[]
}

/**
 * 全景图谱复刻独立项目的 ECharts 全局图谱：按连接度分级配色和节点大小，
 * 同向边去重，并保留邻接强调、拖拽与缩放手感。
 */
export function buildRelationsGraphOption<
  Node extends KnowledgeGraphNode,
  Link extends KnowledgeGraphLink,
>(
  view: RelationsGraphView<Node, Link>,
  nodeDisplayName: (node: Node) => string,
  nodeColor?: (node: Node) => string | null,
) {
  const palette = ['#68BDF6', '#6DCE9E', '#FFD86E', '#FF9800', '#E91E63']
  const degree = new Map(view.nodes.map((node) => [String(node.id), 0]))
  const seenEdges = new Set<string>()
  const dataLinks: ForceGraphLink[] = []
  for (const link of view.links) {
    const source = String(link.source)
    const target = String(link.target)
    if (!degree.has(source) || !degree.has(target)) continue
    const key = `${source}-${target}`
    if (seenEdges.has(key)) continue
    seenEdges.add(key)
    degree.set(source, (degree.get(source) ?? 0) + 1)
    degree.set(target, (degree.get(target) ?? 0) + 1)
    dataLinks.push({
      source,
      target,
      value: relationTypeOf(link) || '相关',
    })
  }

  const maxDegree = Math.max(1, ...degree.values())
  const minDegree = Math.min(...degree.values())
  const degreeRange = maxDegree - minDegree
  const data = view.nodes.map((node) => {
    const nodeDegree = degree.get(String(node.id)) ?? 0
    const category = Math.min(Math.floor((nodeDegree / maxDegree) * 5), 4)
    const studyColor = nodeColor?.(node) ?? null
    return {
      id: String(node.id),
      name: nodeDisplayName(node),
      category,
      symbolSize: degreeRange ? 15 + (35 * (nodeDegree - minDegree)) / degreeRange : 25,
      itemStyle: {
        color: studyColor ?? palette[category],
        borderColor: '#fff',
        borderWidth: studyColor ? 3 : 2,
        shadowBlur: 6,
        shadowColor: 'rgba(0,0,0,0.15)',
      },
      label: {
        show: true,
        position: 'right',
        fontSize: 12,
        color: '#444',
        fontWeight: 'bold',
      },
      degree: nodeDegree,
    }
  })

  return {
    backgroundColor: '#ffffff',
    tooltip: {
      trigger: 'item',
      backgroundColor: '#fff',
      borderColor: '#e0e0e0',
      borderWidth: 1,
      textStyle: { color: '#444', fontSize: 13 },
      padding: [8, 12],
      extraCssText: 'box-shadow:0 4px 12px rgba(0,0,0,.08);border-radius:8px;',
      formatter: (params: {
        dataType?: string
        name?: string
        data?: { degree?: number; value?: string }
      }) =>
        params.dataType === 'node'
          ? `<b>${params.name ?? ''}</b><br/>关联数量: ${params.data?.degree ?? 0}`
          : String(params.data?.value ?? params.name ?? '关系'),
    },
    series: [
      {
        type: 'graph',
        layout: 'force',
        force: {
          repulsion: 500,
          edgeLength: [150, 300],
          gravity: 0.1,
          friction: 0.1,
          layoutAnimation: true,
        },
        roam: true,
        draggable: true,
        data,
        links: dataLinks,
        categories: [
          { name: '核心概念', itemStyle: { color: palette[0] } },
          { name: '重要概念', itemStyle: { color: palette[1] } },
          { name: '一般概念', itemStyle: { color: palette[2] } },
          { name: '次要概念', itemStyle: { color: palette[3] } },
          { name: '细节概念', itemStyle: { color: palette[4] } },
        ],
        focusNodeAdjacency: true,
        edgeSymbol: ['none', 'arrow'],
        edgeSymbolSize: [0, 10],
        edgeLabel: {
          show: true,
          formatter: '{c}',
          fontSize: 10,
          color: '#666',
          backgroundColor: 'rgba(255,255,255,0.8)',
          padding: [2, 6],
          borderRadius: 4,
          borderColor: '#e0e0e0',
          borderWidth: 1,
        },
        lineStyle: {
          color: '#A5ABB6',
          width: 1.5,
          opacity: 0.7,
          curveness: 0.1,
        },
        label: {
          show: true,
          position: 'right',
          fontSize: 12,
          color: '#444',
          fontWeight: 'bold',
        },
        emphasis: {
          focus: 'adjacency',
          lineStyle: { width: 3, opacity: 1 },
        },
        animation: true,
        animationDuration: 1000,
        animationEasing: 'cubicOut',
      },
    ],
  }
}
