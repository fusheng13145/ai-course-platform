/**
 * AI 对话轻量 Markdown 解析（无 HTML 拼接）。
 *
 * 只覆盖大模型回答里稳定出现的结构：段落、标题、列表、引用、代码块、加粗/斜体/行内代码。
 * 输出结构化 token 交给组件插值渲染，不生成 HTML，因此不引入 v-html 与 XSS 面。
 * 流式输出中未闭合的代码围栏按代码块渲染，避免用户看到半截 ```。
 */

export interface AiInlineToken {
  type: 'text' | 'strong' | 'em' | 'code'
  text: string
}

export type AiBlock =
  | { type: 'paragraph'; tokens: AiInlineToken[] }
  | { type: 'heading'; level: number; tokens: AiInlineToken[] }
  | { type: 'list'; ordered: boolean; items: AiInlineToken[][] }
  | { type: 'quote'; tokens: AiInlineToken[] }
  | { type: 'code'; language: string; content: string }

const HEADING = /^(#{1,4})\s+(.*)$/
const LIST_ITEM = /^(\s*)([-*+]|\d+[.)])\s+(.*)$/
const QUOTE = /^>\s?(.*)$/
const FENCE = /^```([\w+#.-]*)\s*$/

export function parseAiMarkdown(source: string): AiBlock[] {
  const lines = String(source ?? '')
    .replace(/\r\n?/g, '\n')
    .split('\n')
  const blocks: AiBlock[] = []
  let index = 0

  while (index < lines.length) {
    const line = lines[index]
    if (!line.trim()) {
      index += 1
      continue
    }

    const fence = line.match(FENCE)
    if (fence) {
      const language = fence[1] || ''
      const content: string[] = []
      index += 1
      while (index < lines.length && !FENCE.test(lines[index])) {
        content.push(lines[index])
        index += 1
      }
      if (index < lines.length) index += 1
      blocks.push({ type: 'code', language, content: content.join('\n') })
      continue
    }

    const heading = line.match(HEADING)
    if (heading) {
      blocks.push({
        type: 'heading',
        level: Math.min(3, heading[1].length),
        tokens: parseAiInline(heading[2]),
      })
      index += 1
      continue
    }

    const firstItem = line.match(LIST_ITEM)
    if (firstItem) {
      const ordered = /\d/.test(firstItem[2])
      const items: AiInlineToken[][] = []
      while (index < lines.length) {
        const item = lines[index].match(LIST_ITEM)
        if (!item) break
        items.push(parseAiInline(item[3]))
        index += 1
      }
      blocks.push({ type: 'list', ordered, items })
      continue
    }

    const quote = line.match(QUOTE)
    if (quote) {
      const parts: string[] = [quote[1]]
      index += 1
      while (index < lines.length) {
        const next = lines[index].match(QUOTE)
        if (!next) break
        parts.push(next[1])
        index += 1
      }
      blocks.push({ type: 'quote', tokens: parseAiInline(parts.join(' ')) })
      continue
    }

    const paragraph: string[] = [line.trim()]
    index += 1
    while (index < lines.length) {
      const next = lines[index]
      if (
        !next.trim() ||
        FENCE.test(next) ||
        HEADING.test(next) ||
        LIST_ITEM.test(next) ||
        QUOTE.test(next)
      ) {
        break
      }
      paragraph.push(next.trim())
      index += 1
    }
    blocks.push({ type: 'paragraph', tokens: parseAiInline(paragraph.join(' ')) })
  }

  return blocks
}

/**
 * 行内解析：**加粗**、*斜体*、`代码`。
 * 未闭合标记按普通文本保留，流式输出中途不会吞字。
 */
export function parseAiInline(source: string): AiInlineToken[] {
  const text = String(source ?? '')
  const tokens: AiInlineToken[] = []
  let index = 0
  let plain = ''

  const flushPlain = () => {
    if (plain) {
      tokens.push({ type: 'text', text: plain })
      plain = ''
    }
  }

  while (index < text.length) {
    if (text.startsWith('**', index)) {
      const end = text.indexOf('**', index + 2)
      if (end > index + 2) {
        flushPlain()
        tokens.push({ type: 'strong', text: text.slice(index + 2, end) })
        index = end + 2
        continue
      }
    }
    if (text[index] === '`') {
      const end = text.indexOf('`', index + 1)
      if (end > index + 1) {
        flushPlain()
        tokens.push({ type: 'code', text: text.slice(index + 1, end) })
        index = end + 1
        continue
      }
    }
    if (text[index] === '*') {
      const end = text.indexOf('*', index + 1)
      if (end > index + 1) {
        flushPlain()
        tokens.push({ type: 'em', text: text.slice(index + 1, end) })
        index = end + 1
        continue
      }
    }
    plain += text[index]
    index += 1
  }
  flushPlain()
  return tokens
}
