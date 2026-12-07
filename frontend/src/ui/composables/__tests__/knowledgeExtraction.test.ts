import { describe, expect, it } from 'vitest'
import {
  buildExtractionApplyPayload,
  extractionRelationKey,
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
})
