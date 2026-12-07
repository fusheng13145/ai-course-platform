import { describe, expect, it } from 'vitest'
import {
  buildExtractionApplyPayload,
  extractionRelationKey,
  parseExtractionDraft,
  type ExtractionDraft,
  type ExtractionPreview,
} from '../knowledgeExtraction'

const preview: ExtractionPreview = {
  courseId: 4178,
  rawNodeCount: 3,
  rawRelationCount: 4,
  newNodeCount: 2,
  existingNodeCount: 1,
  validRelationCount: 1,
  invalidRelationCount: 3,
  nodes: [
    { name: '网络协议', existing: true, existingId: 1, type: 'CONCEPT' },
    { name: '分层模型', existing: false, content: '模型说明', type: 'CONCEPT' },
    { name: '封装', existing: false, content: '封装说明', type: 'METHOD' },
  ],
  relations: [
    {
      source: '网络协议',
      target: '分层模型',
      relationType: 'PREREQUISITE',
      valid: true,
      duplicate: false,
    },
    {
      source: '网络协议',
      target: '封装',
      relationType: 'CONTAINS',
      valid: false,
      duplicate: false,
      note: '端点不在候选或课程既有知识点中',
    },
    {
      source: '分层模型',
      target: '封装',
      relationType: 'RELATED',
      valid: true,
      duplicate: true,
      note: '课程中已有相同关系',
    },
    {
      source: '网络协议',
      target: '网络协议',
      relationType: 'RELATED',
      valid: false,
      duplicate: false,
    },
  ],
}

describe('AI 建图 payload', () => {
  it('只提交选中的新增节点，已有节点不重复创建', () => {
    const payload = buildExtractionApplyPayload(preview, ['网络协议', '分层模型', '封装'], [], null)
    expect(payload.nodes.map((node) => node.name)).toEqual(['分层模型', '封装'])
    expect(payload.relations).toEqual([])
  })

  it('只提交选中的有效且不重复关系', () => {
    const validKey = extractionRelationKey(preview.relations[0])
    const invalidKey = extractionRelationKey(preview.relations[1])
    const duplicateKey = extractionRelationKey(preview.relations[2])
    const payload = buildExtractionApplyPayload(
      preview,
      [],
      [validKey, invalidKey, duplicateKey],
      12,
    )
    expect(payload.chapterId).toBe(12)
    expect(payload.relations).toEqual([
      { source: '网络协议', target: '分层模型', relationType: 'PREREQUISITE' },
    ])
  })

  it('教师改过说明和类型后，payload 使用修改后的值', () => {
    const edited: ExtractionPreview = {
      ...preview,
      nodes: preview.nodes.map((node) =>
        node.name === '分层模型'
          ? { ...node, content: '教师修正后的说明', type: 'PRINCIPLE' }
          : node,
      ),
    }
    const payload = buildExtractionApplyPayload(edited, ['分层模型'], [], null)
    expect(payload.nodes).toEqual([
      { name: '分层模型', content: '教师修正后的说明', type: 'PRINCIPLE' },
    ])
  })
})

describe('AI 建图本地草稿', () => {
  const draft: ExtractionDraft = {
    version: 1,
    courseId: '4178',
    sourceText: '第三章 数据链路层',
    preview,
    selectedNodes: ['分层模型'],
    selectedRelations: [extractionRelationKey(preview.relations[0])],
    chapterId: '7100000',
  }

  it('同一课程的有效草稿可恢复', () => {
    expect(parseExtractionDraft(JSON.stringify(draft), 4178)).toEqual(draft)
  })

  it('课程不匹配、版本不符或 JSON 损坏时丢弃草稿', () => {
    expect(parseExtractionDraft(JSON.stringify(draft), 4179)).toBeNull()
    expect(parseExtractionDraft(JSON.stringify({ ...draft, version: 2 }), 4178)).toBeNull()
    expect(parseExtractionDraft('{broken', 4178)).toBeNull()
    expect(parseExtractionDraft(null, 4178)).toBeNull()
  })
})
