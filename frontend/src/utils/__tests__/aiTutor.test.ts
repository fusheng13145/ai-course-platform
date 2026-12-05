import { describe, expect, it } from 'vitest'
import { aiTutorChapterGraphId, aiTutorLocation, aiTutorQuery, aiTutorTitle } from '../aiTutor'

describe('aiTutorQuery', () => {
  it('把章节、知识点与自动提问写入 query，空值不落 URL', () => {
    expect(aiTutorQuery({ chapterId: 10, knowledgePointId: 101, ask: '请讲解' })).toEqual({
      chapter: '10',
      point: '101',
      ask: '请讲解',
    })
    expect(aiTutorQuery({ chapterId: null, knowledgePointId: undefined })).toEqual({})
    expect(aiTutorQuery({ chapterId: '', knowledgePointId: '', ask: '' })).toEqual({})
  })

  it('按角色与课程生成 AI 页址', () => {
    expect(aiTutorLocation('student', 4178, { chapterId: 10 })).toEqual({
      path: '/student/courses/4178/ai',
      query: { chapter: '10' },
    })
  })
})

describe('aiTutorTitle', () => {
  it('优先使用后端解析的章节路径与知识点名', () => {
    expect(
      aiTutorTitle(
        {
          chapterPath: ['第3章 传输层', '3.2 拥塞控制'],
          chapterTitle: '3.2 拥塞控制',
          knowledgePointName: 'TCP 拥塞控制',
        },
        { chapterId: 10 },
      ),
    ).toBe('第3章 传输层 / 3.2 拥塞控制 · TCP 拥塞控制')
  })

  it('只有章节或只有知识点时不拼接空段', () => {
    expect(aiTutorTitle({ chapterTitle: '第3章 传输层' }, { chapterId: 10 })).toBe('第3章 传输层')
    expect(aiTutorTitle({ knowledgePointName: 'TCP 拥塞控制' }, { knowledgePointId: 101 })).toBe(
      'TCP 拥塞控制',
    )
  })

  it('接口尚未返回时用目标 ID 兜底，不猜测标题', () => {
    expect(aiTutorTitle(null, { chapterId: 10 })).toBe('章节 #10')
    expect(aiTutorTitle(null, { knowledgePointId: 101 })).toBe('知识点 #101')
    expect(aiTutorTitle(null, null)).toBe('')
  })
})

describe('aiTutorChapterGraphId', () => {
  it('取第一个教材章节节点 ID；没有关联时返回空串', () => {
    expect(aiTutorChapterGraphId({ knowledgeChapterIds: [100, 101] })).toBe('100')
    expect(aiTutorChapterGraphId({ knowledgeChapterIds: [] })).toBe('')
    expect(aiTutorChapterGraphId(null)).toBe('')
  })
})
