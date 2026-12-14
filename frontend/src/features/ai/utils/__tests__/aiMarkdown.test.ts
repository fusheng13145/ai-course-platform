import { describe, expect, it } from 'vitest'
import { parseAiInline, parseAiMarkdown } from '@/features/ai/utils/aiMarkdown'

describe('AI Markdown 解析', () => {
  it('段落与加粗/斜体/行内代码输出结构化 token', () => {
    const blocks = parseAiMarkdown('先看 **分层** 与 *协议*，再执行 `ping`。')
    expect(blocks).toEqual([
      {
        type: 'paragraph',
        tokens: [
          { type: 'text', text: '先看 ' },
          { type: 'strong', text: '分层' },
          { type: 'text', text: ' 与 ' },
          { type: 'em', text: '协议' },
          { type: 'text', text: '，再执行 ' },
          { type: 'code', text: 'ping' },
          { type: 'text', text: '。' },
        ],
      },
    ])
  })

  it('代码块保留语言与内容；流式未闭合围栏也按代码渲染', () => {
    const closed = parseAiMarkdown('```java\nint a = 1;\n```')
    expect(closed).toEqual([{ type: 'code', language: 'java', content: 'int a = 1;' }])

    const streaming = parseAiMarkdown('```js\nconst a =')
    expect(streaming).toEqual([{ type: 'code', language: 'js', content: 'const a =' }])
  })

  it('标题、列表与引用按块解析', () => {
    const blocks = parseAiMarkdown('## 复习顺序\n- 先看概念\n- 再做例题\n\n> 不确定就说不确定')
    expect(blocks.map((block) => block.type)).toEqual(['heading', 'list', 'quote'])
    expect(blocks[0]).toMatchObject({ type: 'heading', level: 2 })
    expect(blocks[1]).toMatchObject({ type: 'list', ordered: false })
    expect(blocks[2]).toMatchObject({ type: 'quote' })
  })

  it('未闭合的行内标记按普通文本保留，不吞掉后续内容', () => {
    expect(parseAiInline('**还没写完')).toEqual([{ type: 'text', text: '**还没写完' }])
    expect(parseAiInline('`未闭合')).toEqual([{ type: 'text', text: '`未闭合' }])
  })
})
