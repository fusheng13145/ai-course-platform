import { describe, expect, it } from 'vitest'
import {
  ANNOTATION_COLORS,
  ANNOTATION_MARK_CLASS,
  applyAnnotationMarks,
  clearAnnotationMarks,
  collapseWhitespace,
  findQuoteRange,
  selectionContext,
  type QuoteAnchor,
} from '../textQuote'

/**
 * 文本引文定位（章节图文标注）：标注只存「原文 + 前后文」，不存 DOM 路径。
 * 这里钉住两件事：① 跨行内标签的中文划线能找回；② 找回的选区与用户当初划的是同一段文字。
 */

function container(html: string): HTMLElement {
  const el = document.createElement('div')
  el.innerHTML = html
  return el
}

/** 按「原样拼接文本」的下标截一段选区，等价于用户从 from 拖到 to。 */
function selectRaw(el: HTMLElement, from: number, to: number): Range {
  const nodes: Text[] = []
  const walk = (node: Node) => {
    node.childNodes.forEach((child) => {
      if (child.nodeType === Node.TEXT_NODE) nodes.push(child as Text)
      else walk(child)
    })
  }
  walk(el)
  const point = (index: number): [Node, number] => {
    let cursor = 0
    for (const node of nodes) {
      const length = node.data.length
      if (index <= cursor + length) return [node, index - cursor]
      cursor += length
    }
    const last = nodes[nodes.length - 1]
    return [last, last.data.length]
  }
  const [startNode, startOffset] = point(from)
  const [endNode, endOffset] = point(to)
  const range = document.createRange()
  range.setStart(startNode, startOffset)
  range.setEnd(endNode, endOffset)
  return range
}

describe('collapseWhitespace · 空白折叠', () => {
  it('去掉首尾空白，中间连续空白折成一个空格，并保留「折叠后下标 → 原下标」映射', () => {
    const raw = '  a \n\t b  '
    const { text, offsets } = collapseWhitespace(raw)
    expect(text).toBe('a b')
    // 折叠出来的那个空格映射到空白段的起点，前后两个字符映射到各自的原文下标
    expect(offsets).toEqual([2, 3, 7])
    expect(raw[offsets[0]]).toBe('a')
    expect(raw[offsets[1]]).toBe(' ')
    expect(raw[offsets[2]]).toBe('b')
  })

  it('空串与纯空白都得到空文本', () => {
    expect(collapseWhitespace('')).toEqual({ text: '', offsets: [] })
    expect(collapseWhitespace(' \n\t ')).toEqual({ text: '', offsets: [] })
  })
})

describe('findQuoteRange · 引文定位', () => {
  it('单个文本节点里的引文能定位，选区文字与引文逐字相同', () => {
    const el = container('<p>三次握手用于同步双方的初始序号</p>')
    const range = findQuoteRange(el, { quote: '同步双方的初始序号' })
    expect(range).not.toBeNull()
    expect(range!.toString()).toBe('同步双方的初始序号')
  })

  it('跨行内标签的中文划线能定位（标签两侧不补空格）', () => {
    const el = container('<p>传输层提供<strong>可靠传输</strong>与<em>流量控制</em>两种机制</p>')
    const range = findQuoteRange(el, { quote: '可靠传输与流量控制' })
    expect(range, '跨标签引文没找到').not.toBeNull()
    expect(range!.toString()).toBe('可靠传输与流量控制')
  })

  it('只划到标签内一部分时，选区不吞掉标签外的字', () => {
    const el = container('<p>传输层提供<strong>可靠传输</strong>与流量控制</p>')
    expect(findQuoteRange(el, { quote: '靠传' })!.toString()).toBe('靠传')
    expect(findQuoteRange(el, { quote: '层提供可靠' })!.toString()).toBe('层提供可靠')
  })

  it('块之间的换行缩进与选区文本按同一规则折叠，跨段划线能找回', () => {
    const el = container('<div><p>first</p>\n    <p>second</p></div>')
    const selection = selectRaw(el, 0, 17)
    expect(selection.toString()).toBe('first\n    second')
    const range = findQuoteRange(el, { quote: 'first second' })
    expect(range, '跨段引文没找到').not.toBeNull()
    expect(range!.toString()).toBe('first\n    second')
  })

  it('引文带首尾空白时按去空白后的内容定位', () => {
    const el = container('<p>hello world</p>')
    expect(findQuoteRange(el, { quote: '  hello ' })!.toString()).toBe('hello')
  })

  it('多处命中时用前文 / 后文挑出用户划的那一处', () => {
    const offsetIn = (el: HTMLElement, anchor: QuoteAnchor) => {
      const range = findQuoteRange(el, anchor)
      expect(range, JSON.stringify(anchor)).not.toBeNull()
      return range!.startOffset
    }
    const el = container('<p>A B A C A</p>')
    // 没有上下文：取第一处
    expect(offsetIn(el, { quote: 'A' })).toBe(0)
    // 前文是 "B"：第二处
    expect(offsetIn(el, { quote: 'A', prefix: 'B ' })).toBe(4)
    // 后文是 " C"：第二处
    expect(offsetIn(el, { quote: 'A', suffix: ' C' })).toBe(4)
    // 前文是 "C"：第三处
    expect(offsetIn(el, { quote: 'A', prefix: 'C ' })).toBe(8)

    // 两处前文都命中时，后文只命中一处 → 选后文也命中的那处，而不是更靠前的
    const twin = container('<p>X A X A Y</p>')
    expect(offsetIn(twin, { quote: 'A', prefix: 'X' })).toBe(2)
    expect(offsetIn(twin, { quote: 'A', prefix: 'X', suffix: ' Y' })).toBe(6)
  })

  it('选区从空白处起拖时前文以空白结尾，仍能靠前文挑对位置', () => {
    // 原样文本 "aa bar" + "bb " + "bar"：第二处 bar 前面是 "bb "，第一处前面是 "aa "
    const el = container('<p>aa bar</p><p>bb </p><p>bar</p>')
    const anchor = selectionContext(el, selectRaw(el, 9, 12))
    expect(anchor.quote).toBe('bar')
    expect(anchor.prefix).toBe('aa barbb')
    const found = findQuoteRange(el, anchor)!
    expect(found.toString()).toBe('bar')
    expect(found.startContainer).toBe(el.lastElementChild!.firstChild)
    expect(found.startOffset).toBe(0)
  })

  it('找不到、引文为空、容器无文字、容器为空值时都返回 null', () => {
    const el = container('<p>只有这几个字</p>')
    expect(findQuoteRange(el, { quote: '不存在的引文' })).toBeNull()
    expect(findQuoteRange(el, { quote: '' })).toBeNull()
    expect(findQuoteRange(el, { quote: '   ' })).toBeNull()
    expect(findQuoteRange(container('<p></p><span></span>'), { quote: 'x' })).toBeNull()
    expect(findQuoteRange(null as unknown as Node, { quote: 'x' })).toBeNull()
  })

  it('已有的标注高亮不参与定位：与之重叠的引文找不到，其后的文字照常找到', () => {
    const el = container(
      `<p>ab<mark class="${ANNOTATION_MARK_CLASS}" data-annotation-id="1">cd</mark>ef</p>`,
    )
    expect(findQuoteRange(el, { quote: 'cdef' })).toBeNull()
    expect(findQuoteRange(el, { quote: 'ef' })!.toString()).toBe('ef')
  })
})

describe('selectionContext ↔ findQuoteRange · 往返一致', () => {
  const SAMPLES = [
    '<p>计算机网络是<b>自治</b>计算机的互连集合，<i>协议</i>是通信的规则。</p>',
    '<h2>第一章 概述</h2>\n<p>  报文交换 与 <strong>分组交换</strong>的区别。  </p>\n<p>END</p>',
    '<p>abc</p>',
    '<ul><li>带宽</li><li>时延</li><li>抖动</li></ul>',
  ]

  it('任意一段真实选区取到的引文，都能定位回同一段文字', () => {
    for (const html of SAMPLES) {
      const el = container(html)
      const length = el.textContent!.length
      for (let from = 0; from < Math.min(length, 14); from += 1) {
        for (let to = from + 1; to <= Math.min(length, from + 9); to += 1) {
          const selection = selectRaw(el, from, to)
          const picked = selection.toString()
          if (!picked.trim()) continue
          const anchor = selectionContext(el, selection)
          const found = findQuoteRange(el, anchor)
          // 选区首尾落在被折叠的空白上时，引文首尾的空白被去掉，找回的是其间的非空白文字
          expect(found, `${html} 选区 [${from},${to}) 没找回`).not.toBeNull()
          expect(found!.toString(), `${html} 选区 [${from},${to})`).toBe(picked.trim())
        }
      }
    }
  })

  it('前后文各取最多 size 个字符', () => {
    const el = container('<p>零一二三四五 六七八九十</p>')
    const anchor = selectionContext(el, selectRaw(el, 7, 8), 2)
    expect(anchor.quote).toBe('六')
    expect(anchor.prefix).toBe('四五')
    expect(anchor.suffix).toBe('七八')
    expect(selectionContext(el, selectRaw(el, 7, 8)).prefix).toBe('零一二三四五')
  })
})

describe('applyAnnotationMarks / clearAnnotationMarks · 高亮绘制', () => {
  const HTML = '<p>传输层提供<strong>可靠传输</strong>与流量控制两种机制</p>'

  it('能定位的标注都画上高亮，带 id 与颜色；跨行内标签的标注拆成多段，正文文字一字不差', () => {
    const el = container(HTML)
    const located = applyAnnotationMarks(el, [
      { id: 1, quote: '可靠传输与流量控制', color: 'green' },
      { id: '2', quote: '传输层提供' },
      { id: 3, quote: '正文里没有的引文' },
    ])
    expect(Array.from(located).sort()).toEqual(['1', '2'])
    const segments = (id: string) =>
      Array.from(el.querySelectorAll<HTMLElement>(`mark[data-annotation-id="${id}"]`))
    const textOf = (id: string) =>
      segments(id)
        .map((mark) => mark.textContent)
        .join('')
    // 标注 1 跨过 <strong> 边界：标签内、外各一段，拼起来才是完整引文
    expect(segments('1')).toHaveLength(2)
    expect(textOf('1')).toBe('可靠传输与流量控制')
    expect(textOf('2')).toBe('传输层提供')
    // 同一条标注的每一段都带同样的颜色；没给颜色时用默认色
    expect(segments('1').every((mark) => mark.dataset.color === 'green')).toBe(true)
    expect(segments('2')[0].dataset.color).toBe('yellow')
    expect(el.textContent).toBe(container(HTML).textContent)
    // 行内标签没有被切开或搬动：加粗仍然只包着原来那四个字
    expect(el.querySelectorAll('strong')).toHaveLength(1)
    expect(el.querySelector('strong')!.textContent).toBe('可靠传输')
  })

  it('清掉高亮后没有 mark，DOM 逐字节复原——重画多少次都不累积空标签', () => {
    const el = container(HTML)
    for (let round = 0; round < 3; round += 1) {
      applyAnnotationMarks(el, [
        { id: 1, quote: '可靠传输与流量控制' },
        { id: 2, quote: '传输层提供' },
      ])
      expect(el.querySelectorAll('mark').length).toBeGreaterThan(0)
      clearAnnotationMarks(el)
      expect(el.querySelectorAll('mark').length).toBe(0)
    }
    expect(el.innerHTML).toBe(HTML)
  })

  it('选区跨过一条已有高亮时放弃这条标注，不制造嵌套', () => {
    const el = container(
      `<p>ab<mark class="${ANNOTATION_MARK_CLASS}" data-annotation-id="9">cd</mark>ef</p>`,
    )
    // 定位时跳过了已有 mark 的文字："abef" 拼得出来，但画高亮的选区会跨过中间的 mark
    expect(applyAnnotationMarks(el, [{ id: 10, quote: 'abef' }]).size).toBe(0)
    expect(el.querySelectorAll('mark')).toHaveLength(1)
    expect(el.querySelectorAll('mark')[0].dataset.annotationId).toBe('9')
  })

  it('空容器或空标注列表返回空集合，不抛错', () => {
    expect(applyAnnotationMarks(container('<p></p>'), [{ id: 1, quote: 'x' }]).size).toBe(0)
    expect(applyAnnotationMarks(container(HTML), []).size).toBe(0)
    clearAnnotationMarks(container('<p>plain</p>'))
    expect(container('<p>plain</p>').querySelectorAll('mark').length).toBe(0)
  })
})

describe('ANNOTATION_COLORS / ANNOTATION_MARK_CLASS', () => {
  it('四种颜色取值互不相同；mark 类名是学习页划词与点击共用的那一个', () => {
    expect(ANNOTATION_COLORS).toHaveLength(4)
    expect(new Set(ANNOTATION_COLORS.map((color) => color.value)).size).toBe(4)
    for (const color of ANNOTATION_COLORS) expect(color.label).toBeTruthy()
    expect(ANNOTATION_MARK_CLASS).toBe('learn-annotation-mark')
  })
})
