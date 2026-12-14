/**
 * 文本引文定位（章节图文标注用）。
 *
 * 标注只存「原文 + 前文片段 + 后文片段」，不存 DOM 路径——教师改了正文后路径必然失效，
 * 而引文在正文小改后仍能找回。查找时把空白折叠成单个空格再比对（浏览器渲染本来就是折叠的，
 * 划线取到的选区文本也是折叠的），并用前文 / 后文给多个命中处打分取最优。
 */

export interface QuoteAnchor {
  quote: string
  prefix?: string | null
  suffix?: string | null
}

const SKIP_TAGS = new Set(['SCRIPT', 'STYLE', 'NOSCRIPT', 'MARK'])

/** 折叠连续空白为单个空格；返回文本与「折叠后第 i 个字符 → 原文下标」映射。 */
export function collapseWhitespace(raw: string): { text: string; offsets: number[] } {
  let text = ''
  const offsets: number[] = []
  // 挂起的那段空白在原文里的起点；-1 表示没有挂起的空白
  let spaceStart = -1
  for (let i = 0; i < raw.length; i += 1) {
    if (/\s/.test(raw[i])) {
      if (text.length > 0 && spaceStart < 0) spaceStart = i
      continue
    }
    if (spaceStart >= 0) {
      text += ' '
      offsets.push(spaceStart)
      spaceStart = -1
    }
    text += raw[i]
    offsets.push(i)
  }
  return { text, offsets }
}

/**
 * 容器里参与定位的文本节点（树序，跳过空节点）。
 * 已有的标注高亮（MARK）不参与，重画时不会被自己干扰。
 */
function collectTextNodes(root: Node, out: Text[]) {
  root.childNodes.forEach((node) => {
    if (node.nodeType === Node.TEXT_NODE) {
      // nodeType 是数字，收窄不了联合类型，和下面 Element 一样显式断言
      const text = node as Text
      if (text.data) out.push(text)
      return
    }
    if (node.nodeType === Node.ELEMENT_NODE && !SKIP_TAGS.has((node as Element).tagName)) {
      collectTextNodes(node, out)
    }
  })
}

/**
 * 把「原样拼接文本里的下标」换算成具体文本节点与节点内下标。
 * 下标正好落在两个节点的交界处时：起点归后一个节点，终点归前一个节点——
 * 中间被跳过的节点（已有的高亮）不会被划进选区。
 */
function toPoint(
  nodes: Text[],
  starts: number[],
  rawIndex: number,
  edge: 'start' | 'end',
): { node: Text; offset: number } {
  let low = 0
  let high = nodes.length - 1
  let found = 0
  while (low <= high) {
    const middle = (low + high) >> 1
    if (starts[middle] <= rawIndex) {
      found = middle
      low = middle + 1
    } else {
      high = middle - 1
    }
  }
  if (edge === 'end' && found > 0 && rawIndex === starts[found]) found -= 1
  return { node: nodes[found], offset: rawIndex - starts[found] }
}

/**
 * 在 root 内定位引文；找不到返回 null。
 *
 * 全文与引文都按「原样拼接所有文本节点 → 折叠空白」取文本，与 Range#toString 的拼接规则一致：
 * 行内标签两侧不补空格。中文正文没有词间空格，补了空格跨 <strong> 等标签的划线就永远对不上。
 */
export function findQuoteRange(root: Node, anchor: QuoteAnchor): Range | null {
  if (typeof document === 'undefined' || !root) return null
  const quote = collapseWhitespace(anchor.quote || '').text.trim()
  if (!quote) return null
  const nodes: Text[] = []
  collectTextNodes(root, nodes)
  if (!nodes.length) return null

  const starts: number[] = []
  let raw = ''
  nodes.forEach((node) => {
    starts.push(raw.length)
    raw += node.data || ''
  })
  const full = collapseWhitespace(raw)
  if (!full.text) return null

  // 折叠会吃掉片段首尾的空白：比对时把全文对应一侧的空白也去掉，否则紧挨空格的划片永远配不上
  const prefix = collapseWhitespace(anchor.prefix || '').text.trimEnd()
  const suffix = collapseWhitespace(anchor.suffix || '').text.trimStart()
  let best = -1
  let bestScore = -1
  let from = full.text.indexOf(quote)
  while (from !== -1) {
    const before = full.text.slice(0, from)
    const after = full.text.slice(from + quote.length)
    const score =
      (prefix && before.trimEnd().endsWith(prefix) ? 2 : 0) +
      (suffix && after.trimStart().startsWith(suffix) ? 1 : 0)
    if (score > bestScore) {
      best = from
      bestScore = score
    }
    from = full.text.indexOf(quote, from + 1)
  }
  if (best < 0) return null

  const toRaw = (collapsedIndex: number) =>
    full.offsets[Math.min(Math.max(collapsedIndex, 0), full.offsets.length - 1)]
  try {
    const range = document.createRange()
    const start = toPoint(nodes, starts, toRaw(best), 'start')
    // 结尾停在引文最后一个字符之后，不把后面的空白划进高亮
    const end = toPoint(nodes, starts, toRaw(best + quote.length - 1) + 1, 'end')
    range.setStart(start.node, start.offset)
    range.setEnd(end.node, end.offset)
    return range
  } catch {
    return null
  }
}

/** 选区前后的上下文片段（各取最多 `size` 个字符，空白已折叠）。 */
export function selectionContext(container: Node, range: Range, size = 40) {
  const textBefore = document.createRange()
  textBefore.selectNodeContents(container)
  textBefore.setEnd(range.startContainer, range.startOffset)
  const textAfter = document.createRange()
  textAfter.selectNodeContents(container)
  textAfter.setStart(range.endContainer, range.endOffset)
  return {
    quote: collapseWhitespace(range.toString()).text,
    prefix: collapseWhitespace(textBefore.toString()).text.slice(-size).trimEnd(),
    suffix: collapseWhitespace(textAfter.toString()).text.slice(0, size).trimStart(),
  }
}

export const ANNOTATION_COLORS: Array<{ value: string; label: string }> = [
  { value: 'yellow', label: '黄色' },
  { value: 'green', label: '绿色' },
  { value: 'blue', label: '蓝色' },
  { value: 'pink', label: '粉色' },
]

export const ANNOTATION_MARK_CLASS = 'learn-annotation-mark'

/** 选区里的非空文本节点（树序）。findQuoteRange 保证选区两端都落在文本节点里。 */
function textNodesWithin(range: Range): Text[] {
  const startNode = range.startContainer
  const endNode = range.endContainer
  const out: Text[] = []
  if (startNode.nodeType === Node.TEXT_NODE && startNode === endNode) return [startNode as Text]
  let inside = false
  const visit = (node: Node) => {
    if (node === startNode) inside = true
    if (node.nodeType === Node.TEXT_NODE) {
      const text = node as Text
      if (inside && text.data) out.push(text)
      return
    }
    node.childNodes.forEach(visit)
    if (node === endNode) inside = false
  }
  visit(range.commonAncestorContainer)
  return out
}

/**
 * 把选区里的文字逐段包进 mark：每个被选中的文本节点各自拆出选中部分再包裹。
 * 不用 extractContents——那样会切开并搬动行内元素，清除高亮后留下空标签，重画几次就累积一层。
 */
function wrapRange(range: Range, makeMark: () => HTMLElement): void {
  textNodesWithin(range).forEach((node) => {
    const start = node === range.startContainer ? range.startOffset : 0
    const end = node === range.endContainer ? range.endOffset : node.data.length
    if (end <= start) return
    // 先切右再切左，左边的下标才不会被第一次切分挪动
    let target: Text = node
    if (end < node.data.length) target.splitText(end)
    if (start > 0) target = target.splitText(start)
    const mark = makeMark()
    node.parentNode?.insertBefore(mark, target)
    mark.appendChild(target)
  })
}

/** 清掉容器里已有的标注高亮（把 mark 拆回纯文本节点）。 */
export function clearAnnotationMarks(container: Element) {
  container.querySelectorAll(`mark.${ANNOTATION_MARK_CLASS}`).forEach((mark) => {
    const parent = mark.parentNode
    if (!parent) return
    while (mark.firstChild) parent.insertBefore(mark.firstChild, mark)
    parent.removeChild(mark)
  })
  container.normalize()
}

/**
 * 给容器里能定位到的标注加高亮；返回成功定位的标注 ID。
 * 跨行内标签的一条标注会得到多个 mark（每个文本节点一个），`data-annotation-id` 相同。
 */
export function applyAnnotationMarks(
  container: Element,
  annotations: Array<{ id: number | string; color?: string | null } & QuoteAnchor>,
): Set<string> {
  const located = new Set<string>()
  annotations.forEach((annotation) => {
    const range = findQuoteRange(container, annotation)
    if (!range) return
    // 选区若跨过一条已有高亮（定位时跳过了它的文字），这条标注放弃，不制造嵌套
    const crossesMark = textNodesWithin(range).some((node) =>
      node.parentElement?.closest(`mark.${ANNOTATION_MARK_CLASS}`),
    )
    if (crossesMark) return
    try {
      wrapRange(range, () => {
        const mark = document.createElement('mark')
        mark.className = ANNOTATION_MARK_CLASS
        mark.dataset.annotationId = String(annotation.id)
        mark.dataset.color = annotation.color || 'yellow'
        return mark
      })
      located.add(String(annotation.id))
    } catch {
      // 放弃这一条高亮，不影响其余标注
    }
  })
  return located
}
