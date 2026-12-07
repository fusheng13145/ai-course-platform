export interface ExtractionNode {
  name: string
  content?: string
  type?: string
  existing: boolean
  existingId?: number | string | null
}

export interface ExtractionRelation {
  source: string
  target: string
  relationType: string
  valid: boolean
  duplicate: boolean
  note?: string
}

export interface ExtractionPreview {
  courseId: number | string
  rawNodeCount: number
  rawRelationCount: number
  newNodeCount: number
  existingNodeCount: number
  validRelationCount: number
  invalidRelationCount: number
  nodes: ExtractionNode[]
  relations: ExtractionRelation[]
}

export interface ExtractionApplyPayload {
  courseId: number | string
  chapterId: number | string | null
  nodes: Array<{ name: string; content?: string; type?: string }>
  relations: Array<{ source: string; target: string; relationType: string }>
}

export function extractionRelationKey(relation: ExtractionRelation): string {
  return `${relation.source}\u0000${relation.target}\u0000${relation.relationType}`
}

/** 只把“新增节点 + 有效且不重复的关系”交给后端；已有节点由服务端按名称解析。 */
export function buildExtractionApplyPayload(
  preview: ExtractionPreview,
  selectedNodes: Iterable<string>,
  selectedRelations: Iterable<string>,
  chapterId: number | string | null,
): ExtractionApplyPayload {
  const nodeKeys = new Set(selectedNodes)
  const relationKeys = new Set(selectedRelations)
  return {
    courseId: preview.courseId,
    chapterId,
    nodes: preview.nodes
      .filter((node) => !node.existing && nodeKeys.has(node.name))
      .map((node) => ({ name: node.name, content: node.content, type: node.type })),
    relations: preview.relations
      .filter(
        (relation) =>
          relation.valid &&
          !relation.duplicate &&
          relationKeys.has(extractionRelationKey(relation)),
      )
      .map((relation) => ({
        source: relation.source,
        target: relation.target,
        relationType: relation.relationType,
      })),
  }
}
