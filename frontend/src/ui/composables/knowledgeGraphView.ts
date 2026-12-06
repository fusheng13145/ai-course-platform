export type KnowledgeGraphDisplayLevel = 'chapter' | 'core' | 'all'

export type KnowledgeGraphRelationFilter =
  'all' | 'learning' | 'prerequisite' | 'related' | 'structure'

export type KnowledgeGraphRelationKind = 'structure' | 'prerequisite' | 'related' | 'other'

export interface KnowledgeGraphNode {
  id: number | string
  name?: string
  category?: string
  importance?: number | string
}

export interface KnowledgeGraphLink {
  source: number | string
  target: number | string
  relationType?: string
  type?: string
}

interface BuildVisibleGraphOptions<
  Node extends KnowledgeGraphNode,
  Link extends KnowledgeGraphLink,
> {
  nodes: Node[]
  links: Link[]
  displayLevel: KnowledgeGraphDisplayLevel
  relationFilter: KnowledgeGraphRelationFilter
  focusedChapterId?: string | null
  selectedId?: string | number | null
  query?: string
  pinnedIds?: Iterable<string | number>
}

export interface VisibleKnowledgeGraph<
  Node extends KnowledgeGraphNode,
  Link extends KnowledgeGraphLink,
> {
  nodes: Node[]
  links: Link[]
  totalNodes: number
  totalLinks: number
  effectiveLevel: KnowledgeGraphDisplayLevel
  hasChapterStructure: boolean
}

export interface KnowledgeHierarchyNode {
  id?: number | string
  name: string
  category: 'ROOT' | 'CHAPTER' | 'CONCEPT' | 'SKILL' | 'SUMMARY'
  memberCount: number
  children?: KnowledgeHierarchyNode[]
}

export interface KnowledgeHierarchy {
  root: KnowledgeHierarchyNode
  chapterCount: number
  sectionCount: number
  attachedPointCount: number
  unassignedPointCount: number
}

export interface KnowledgeChapterOption {
  id: number | string
  name: string
  label: string
  depth: number
  parentId?: number | string
  parentName?: string
  path: string
  members: number
}

export const CORE_IMPORTANCE = 8

export const DISPLAY_LEVEL_LABELS: Record<KnowledgeGraphDisplayLevel, string> = {
  chapter: '章节',
  core: '核心',
  all: '全部',
}

export const RELATION_FILTER_LABELS: Record<KnowledgeGraphRelationFilter, string> = {
  all: '全部关系',
  learning: '学习关系',
  prerequisite: '先修与后续',
  related: '相关关系',
  structure: '章节结构',
}

/**
 * 图谱接口为了兼容历史调用，会混用中文 graphLabel、领域 code 与少量旧别名。
 * 展示层只归一语义，不改写原始数据。
 */
export function relationTypeOf(link: KnowledgeGraphLink): string {
  return String(link.relationType ?? link.type ?? '').trim()
}

export function relationKindOf(link: KnowledgeGraphLink): KnowledgeGraphRelationKind {
  const normalized = relationTypeOf(link)
    .toUpperCase()
    .replace(/[-\s]+/g, '_')

  if (
    ['CONTAINS', 'CONTAINS_CHAPTER', 'BELONGS_TO', 'BELONG', 'BELONGS'].includes(normalized) ||
    ['包含', '包含章节', '属于', '归属'].includes(relationTypeOf(link))
  ) {
    return 'structure'
  }
  if (
    ['PREREQUISITE', 'PREREQ', 'PRE', 'FOLLOW_UP', 'FOLLOWUP', 'SUCCESSOR'].includes(normalized) ||
    ['前置', '前置知识', '后续', '后续知识'].includes(relationTypeOf(link))
  ) {
    return 'prerequisite'
  }
  if (
    ['RELATED', 'RELATION', 'RELATED_TO'].includes(normalized) ||
    relationTypeOf(link) === '相关'
  ) {
    return 'related'
  }
  return 'other'
}

export function relationMatchesFilter(
  link: KnowledgeGraphLink,
  filter: KnowledgeGraphRelationFilter,
): boolean {
  if (filter === 'all') return true
  const kind = relationKindOf(link)
  if (filter === 'learning') return kind === 'prerequisite' || kind === 'related'
  return kind === filter
}

function isChapter(node: KnowledgeGraphNode): boolean {
  return String(node.category ?? '').toUpperCase() === 'CHAPTER'
}

function importanceOf(node: KnowledgeGraphNode): number {
  const value = Number(node.importance)
  return Number.isFinite(value) ? value : 0
}

function categoryOf(node: KnowledgeGraphNode): KnowledgeHierarchyNode['category'] {
  const category = String(node.category ?? '').toUpperCase()
  if (category === 'CHAPTER') return 'CHAPTER'
  if (category === 'SKILL') return 'SKILL'
  if (category === 'SUMMARY') return 'SUMMARY'
  return 'CONCEPT'
}

function chapterOrder(name: string): number {
  const match = name.match(/第\s*(\d+)\s*章/)
  return match ? Number(match[1]) : Number.MAX_SAFE_INTEGER
}

const chapterNameCollator = new Intl.Collator('zh-Hans-CN', {
  numeric: true,
  sensitivity: 'base',
})

function isOutlineNode(name: string): boolean {
  return /^第\s*\d+\s*章/.test(name) || /^\d+(?:\.\d+)+(?:\s|$)/.test(name)
}

function normalizedName(name: string): string {
  return name.replace(/\s+/g, '').toLocaleLowerCase()
}

/**
 * 把“包含章节”和“属于”关系还原成可展开的章节树。
 * 章节树只承载已有章节归属的知识点；未挂接节点单独计数，供数据治理时暴露缺口，
 * 不塞进某个章节制造虚假归属。
 *
 * 后端历史数据中的“节”常被标为 CONCEPT，而不是 CHAPTER。只要节点作为
 * CONTAINS_CHAPTER 的源出现，就按结构节点处理；否则 4.6、4.6.1 会掉成普通
 * 知识点。无编号的章节型模块（例如“路由算法与协议”）是抽取过程产生的中间
 * 容器，展示时透明折叠到父章，避免和“第4章 网络层”并列或重复成一支。
 */
export function buildKnowledgeHierarchy<
  Node extends KnowledgeGraphNode,
  Link extends KnowledgeGraphLink,
>(options: { nodes: Node[]; links: Link[]; rootName?: string }): KnowledgeHierarchy | null {
  const { nodes, links } = options
  const nodeById = new Map(nodes.map((node) => [String(node.id), node]))
  const chapterIds = new Set(nodes.filter(isChapter).map((node) => String(node.id)))
  for (const link of links) {
    const type = relationTypeOf(link)
      .toUpperCase()
      .replace(/[-\s]+/g, '_')
    if (['CONTAINS_CHAPTER', '包含章节'].includes(type)) {
      chapterIds.add(String(link.source))
    }
  }
  if (!chapterIds.size) return null

  const parentOf = new Map<string, string>()
  const memberChapter = new Map<string, string>()
  for (const link of links) {
    const source = String(link.source)
    const target = String(link.target)
    const type = relationTypeOf(link)
    if (relationKindOf(link) !== 'structure') continue

    if (
      chapterIds.has(source) &&
      chapterIds.has(target) &&
      ['包含章节', 'CONTAINS_CHAPTER', 'CHAPTER'].includes(type.toUpperCase()) &&
      !parentOf.has(source)
    ) {
      parentOf.set(source, target)
      continue
    }
    if (
      chapterIds.has(target) &&
      ['属于', '归属', 'BELONGS_TO', 'BELONG', 'BELONGS'].includes(type.toUpperCase())
    ) {
      memberChapter.set(source, target)
      continue
    }
    if (
      chapterIds.has(source) &&
      ['包含', 'CONTAINS'].includes(type.toUpperCase()) &&
      !chapterIds.has(target)
    ) {
      memberChapter.set(target, source)
    }
  }

  const transparentChapterIds = new Set<string>()
  for (const id of parentOf.keys()) {
    const node = nodeById.get(id)
    const parentId = parentOf.get(id)
    if (
      isChapter(node ?? { id }) &&
      !isOutlineNode(String(node?.name ?? '')) &&
      parentId &&
      chapterIds.has(parentId)
    ) {
      transparentChapterIds.add(id)
    }
  }
  const transparentNames = new Set(
    [...transparentChapterIds].map((id) => normalizedName(String(nodeById.get(id)?.name ?? ''))),
  )
  const visibleParentOf = new Map<string, string>()
  for (const [child, parent] of parentOf) {
    if (transparentChapterIds.has(child)) continue
    let visibleParent = parent
    while (transparentChapterIds.has(visibleParent)) {
      const next = parentOf.get(visibleParent)
      if (!next || next === visibleParent) break
      visibleParent = next
    }
    if (!transparentChapterIds.has(visibleParent)) {
      visibleParentOf.set(child, visibleParent)
    }
  }

  const childChapters = new Map<string, string[]>()
  for (const [child, parent] of visibleParentOf) {
    if (!chapterIds.has(parent)) continue
    if (transparentChapterIds.has(child)) continue
    if (!childChapters.has(parent)) childChapters.set(parent, [])
    childChapters.get(parent)!.push(child)
  }
  const sortChapterIds = (ids: string[]) =>
    [...ids].sort((a, b) => {
      const nameA = String(nodeById.get(a)?.name ?? a)
      const nameB = String(nodeById.get(b)?.name ?? b)
      return chapterOrder(nameA) - chapterOrder(nameB) || chapterNameCollator.compare(nameA, nameB)
    })
  const sortMembers = (ids: string[]) =>
    [...ids].sort((a, b) => {
      const nodeA = nodeById.get(a)
      const nodeB = nodeById.get(b)
      return (
        importanceOf(nodeB ?? { id: b }) - importanceOf(nodeA ?? { id: a }) ||
        String(nodeA?.name ?? a).localeCompare(String(nodeB?.name ?? b), 'zh-Hans-CN')
      )
    })

  const membersByChapter = new Map<string, string[]>()
  for (const [memberId, chapterId] of memberChapter) {
    if (!nodeById.has(memberId) || chapterIds.has(memberId)) continue
    const memberName = normalizedName(String(nodeById.get(memberId)?.name ?? ''))
    if (transparentNames.has(memberName)) continue
    let visibleChapterId = chapterId
    while (transparentChapterIds.has(visibleChapterId)) {
      visibleChapterId = visibleParentOf.get(visibleChapterId) ?? chapterId
      if (visibleChapterId === chapterId) break
    }
    if (!membersByChapter.has(visibleChapterId)) membersByChapter.set(visibleChapterId, [])
    membersByChapter.get(visibleChapterId)!.push(memberId)
  }

  const visitedChapters = new Set<string>()
  const makeChapter = (id: string): KnowledgeHierarchyNode => {
    const node = nodeById.get(id)
    const childIds = sortChapterIds(childChapters.get(id) ?? [])
    const memberIds = sortMembers(membersByChapter.get(id) ?? [])
    const children: KnowledgeHierarchyNode[] = []
    if (!visitedChapters.has(id)) {
      visitedChapters.add(id)
      for (const childId of childIds) {
        if (!visitedChapters.has(childId)) children.push(makeChapter(childId))
      }
    }
    for (const memberId of memberIds) {
      const member = nodeById.get(memberId)
      if (!member) continue
      children.push({
        id: member.id,
        name: member.name || `知识点 #${member.id}`,
        category: categoryOf(member),
        memberCount: 0,
      })
    }
    return {
      id: node?.id ?? id,
      name: node?.name || `章节 #${id}`,
      category: 'CHAPTER',
      memberCount: memberIds.length,
      children: children.length ? children : undefined,
    }
  }

  const roots = sortChapterIds(
    [...chapterIds].filter((id) => {
      if (transparentChapterIds.has(id)) return false
      const parent = visibleParentOf.get(id)
      return !parent || !chapterIds.has(parent)
    }),
  )
  const chapterBranches = roots
    .filter((id) => !visitedChapters.has(id))
    .map((id) => makeChapter(id))
  const unassignedPointCount = nodes.filter(
    (node) => !chapterIds.has(String(node.id)) && !memberChapter.has(String(node.id)),
  ).length
  const visibleChapterNames = [...chapterIds]
    .filter((id) => !transparentChapterIds.has(id))
    .map((id) => String(nodeById.get(id)?.name ?? ''))

  return {
    root: {
      name: options.rootName || '教材章节层次',
      category: 'ROOT',
      memberCount: 0,
      children: chapterBranches,
    },
    chapterCount: visibleChapterNames.filter((name) => /^第\s*\d+\s*章/.test(name)).length,
    sectionCount: visibleChapterNames.filter((name) => /^\d+(?:\.\d+)+(?:\s|$)/.test(name)).length,
    attachedPointCount: [...membersByChapter.values()].reduce(
      (total, ids) => total + ids.length,
      0,
    ),
    unassignedPointCount,
  }
}

/**
 * 把层次树按前序展开成章节选择器选项。
 * 子章节必须保留父章上下文和深度，不能因为同属 CHAPTER 又退回成一级章。
 */
export function buildChapterOptions(
  hierarchy: KnowledgeHierarchyNode,
  memberCounts: ReadonlyMap<string, number>,
): KnowledgeChapterOption[] {
  const options: KnowledgeChapterOption[] = []

  const visit = (
    node: KnowledgeHierarchyNode,
    chapterParents: KnowledgeHierarchyNode[],
    pathParts: string[],
  ) => {
    let nextParents = chapterParents
    let nextPath = pathParts

    if (node.category === 'CHAPTER' && node.id !== undefined) {
      const parent = chapterParents.at(-1)
      const depth = chapterParents.length + 1
      const parentName = parent?.name
      options.push({
        id: node.id,
        name: node.name,
        label: parentName ? `${node.name}（${parentName}下）` : node.name,
        depth,
        parentId: parent?.id,
        parentName,
        path: [...pathParts, node.name].join(' / '),
        members: memberCounts.get(String(node.id)) ?? 0,
      })
      nextParents = [...chapterParents, node]
      nextPath = [...pathParts, node.name]
    }

    for (const child of node.children ?? []) {
      visit(child, nextParents, nextPath)
    }
  }

  visit(hierarchy, [], [])
  return options
}

/**
 * 纯展示筛选：尽量保持接口节点顺序，并确保所有返回边都以返回节点为端点。
 *
 * 规则优先级：
 * 1. 搜索命中后，展示命中点及其直接邻居；
 * 2. 选中知识点后，展示该点及其直接邻居；
 * 3. 章节聚焦后，只保留该章、子章节与直接挂靠实体；
 * 4. 否则应用章节/核心/全部显示层级。
 *
 * 无章节数据时“章节/核心”自动退化为全部，避免普通课程只剩空图。
 */
export function buildVisibleGraph<Node extends KnowledgeGraphNode, Link extends KnowledgeGraphLink>(
  options: BuildVisibleGraphOptions<Node, Link>,
): VisibleKnowledgeGraph<Node, Link> {
  const {
    nodes,
    links,
    displayLevel,
    relationFilter,
    focusedChapterId,
    selectedId,
    query,
    pinnedIds,
  } = options

  const nodeById = new Map(nodes.map((node) => [String(node.id), node]))
  const chapterIds = new Set(nodes.filter(isChapter).map((node) => String(node.id)))
  const hasChapterStructure = chapterIds.size > 0
  const effectiveLevel: KnowledgeGraphDisplayLevel = hasChapterStructure ? displayLevel : 'all'

  const parentOf = new Map<string, string>()
  const childrenOf = new Map<string, string[]>()
  const memberChapter = new Map<string, string>()

  for (const link of links) {
    const source = String(link.source)
    const target = String(link.target)
    const type = relationTypeOf(link)
    const kind = relationKindOf(link)
    if (
      kind === 'structure' &&
      chapterIds.has(source) &&
      chapterIds.has(target) &&
      ['包含章节', 'CONTAINS_CHAPTER', 'CHAPTER'].includes(type.toUpperCase()) &&
      !parentOf.has(source)
    ) {
      parentOf.set(source, target)
    } else if (kind === 'structure' && chapterIds.has(target)) {
      if (
        ['属于', '归属', 'BELONGS_TO', 'BELONG', 'BELONGS'].includes(type.toUpperCase()) ||
        ['属于', '归属'].includes(type)
      ) {
        memberChapter.set(source, target)
      }
    } else if (
      kind === 'structure' &&
      chapterIds.has(source) &&
      ['包含', 'CONTAINS'].includes(type.toUpperCase())
    ) {
      memberChapter.set(target, source)
    }
  }

  for (const [child, parent] of parentOf) {
    if (!childrenOf.has(parent)) childrenOf.set(parent, [])
    childrenOf.get(parent)!.push(child)
  }

  // 章节骨架默认只铺“课程根 → 顶层章”，避免教材节级子章节在径向图中
  // 贴着父章显示成一团。课程根通常不带“第 N 章”，其直接子章仍应作为顶层显示；
  // 子章节继续保留在层次树和章节聚焦视图中。
  const defaultChapterIds = new Set<string>()
  for (const chapterId of chapterIds) {
    const parentId = parentOf.get(chapterId)
    if (!parentId) {
      defaultChapterIds.add(chapterId)
      continue
    }
    const parentName = String(nodeById.get(parentId)?.name ?? '')
    if (!/^第\s*\d+\s*章/.test(parentName)) {
      defaultChapterIds.add(chapterId)
    }
  }

  const descendantsOf = (chapterId: string): Set<string> => {
    const out = new Set<string>()
    const stack = [...(childrenOf.get(chapterId) ?? [])]
    while (stack.length) {
      const id = stack.pop()!
      if (out.has(id)) continue
      out.add(id)
      stack.push(...(childrenOf.get(id) ?? []))
    }
    return out
  }

  const ancestorsOf = (chapterId: string): Set<string> => {
    const out = new Set<string>()
    let current = parentOf.get(chapterId)
    while (current && !out.has(current)) {
      out.add(current)
      current = parentOf.get(current)
    }
    return out
  }

  const addChapterContext = (target: Set<string>) => {
    for (const id of [...target]) {
      const chapterId = chapterIds.has(id) ? id : memberChapter.get(id)
      if (!chapterId) continue
      target.add(chapterId)
      for (const ancestor of ancestorsOf(chapterId)) target.add(ancestor)
    }
  }

  const addChapterMembers = (chapterId: string) => {
    const ids = new Set<string>()
    for (const [entityId, ownerId] of memberChapter) {
      if (ownerId === chapterId) ids.add(entityId)
    }
    return ids
  }

  const visibleIds = new Set<string>()
  const chapterFocusId =
    focusedChapterId && chapterIds.has(String(focusedChapterId)) ? String(focusedChapterId) : ''

  if (!chapterFocusId) {
    if (effectiveLevel === 'all') {
      for (const node of nodes) visibleIds.add(String(node.id))
    } else if (effectiveLevel === 'chapter') {
      for (const chapterId of defaultChapterIds) visibleIds.add(chapterId)
    } else {
      for (const chapterId of defaultChapterIds) visibleIds.add(chapterId)
      for (const node of nodes) {
        const id = String(node.id)
        const ownerId = memberChapter.get(id)
        if (
          !chapterIds.has(id) &&
          importanceOf(node) >= CORE_IMPORTANCE &&
          (!ownerId || defaultChapterIds.has(ownerId))
        ) {
          visibleIds.add(String(node.id))
        }
      }
      // 某些课程没有重要性评分：每章至少保留一个重要度最高的代表实体。
      const chaptersWithCoreMember = new Set(
        [...visibleIds]
          .map((id) => memberChapter.get(id))
          .filter((id): id is string => Boolean(id)),
      )
      for (const chapterId of defaultChapterIds) {
        if (chaptersWithCoreMember.has(chapterId)) continue
        const members = [...addChapterMembers(chapterId)]
          .map((id) => nodeById.get(id))
          .filter((node): node is Node => Boolean(node))
          .sort((a, b) => importanceOf(b) - importanceOf(a))
        if (members[0]) visibleIds.add(String(members[0].id))
      }
    }
  } else {
    visibleIds.add(chapterFocusId)
    const chapterScope = descendantsOf(chapterFocusId)
    for (const chapterId of chapterScope) visibleIds.add(chapterId)
    for (const entityId of addChapterMembers(chapterFocusId)) visibleIds.add(entityId)
    for (const chapterId of chapterScope) {
      for (const entityId of addChapterMembers(chapterId)) visibleIds.add(entityId)
    }
    addChapterContext(visibleIds)
  }

  const filteredLinks = links.filter((link) => relationMatchesFilter(link, relationFilter))

  if (pinnedIds) {
    for (const id of pinnedIds) {
      if (nodeById.has(String(id))) visibleIds.add(String(id))
    }
  }

  const normalizedQuery = String(query ?? '')
    .trim()
    .toLocaleLowerCase()
  let focusedByNode = false
  let focusedBySearch = false
  let anchorId: string | null = null

  if (normalizedQuery) {
    focusedBySearch = true
    visibleIds.clear()
    const matches = nodes.filter((node) =>
      String(node.name ?? '')
        .toLocaleLowerCase()
        .includes(normalizedQuery),
    )
    for (const match of matches) visibleIds.add(String(match.id))
    const matchIds = new Set(visibleIds)
    for (const link of filteredLinks) {
      const source = String(link.source)
      const target = String(link.target)
      if (matchIds.has(source) && nodeById.has(target)) visibleIds.add(target)
      if (matchIds.has(target) && nodeById.has(source)) visibleIds.add(source)
    }
    addChapterContext(visibleIds)
  } else if (selectedId !== null && selectedId !== undefined && nodeById.has(String(selectedId))) {
    focusedByNode = true
    anchorId = String(selectedId)
    visibleIds.clear()
    visibleIds.add(anchorId)
    for (const link of filteredLinks) {
      const source = String(link.source)
      const target = String(link.target)
      if (source === anchorId && nodeById.has(target)) visibleIds.add(target)
      if (target === anchorId && nodeById.has(source)) visibleIds.add(source)
    }
    addChapterContext(visibleIds)
  } else if (relationFilter !== 'all' && !focusedBySearch) {
    const connectedIds = new Set<string>()
    for (const link of filteredLinks) {
      connectedIds.add(String(link.source))
      connectedIds.add(String(link.target))
    }
    for (const id of [...visibleIds]) {
      if (!connectedIds.has(id)) visibleIds.delete(id)
    }
  }

  addChapterContext(visibleIds)

  const finalNodes = nodes.filter((node) => visibleIds.has(String(node.id)))
  const visibleIdSet = new Set(finalNodes.map((node) => String(node.id)))
  const finalLinks = filteredLinks.filter((link) => {
    const source = String(link.source)
    const target = String(link.target)
    if (!visibleIdSet.has(source) || !visibleIdSet.has(target)) return false
    if (focusedByNode && anchorId !== null) return source === anchorId || target === anchorId
    return true
  })

  return {
    nodes: finalNodes,
    links: finalLinks,
    totalNodes: nodes.length,
    totalLinks: links.length,
    effectiveLevel,
    hasChapterStructure,
  }
}
