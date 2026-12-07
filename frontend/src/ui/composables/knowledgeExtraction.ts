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

export interface ExtractionDraft {
  version: 1
  courseId: string
  sourceText: string
  preview: ExtractionPreview | null
  selectedNodes: string[]
  selectedRelations: string[]
  chapterId: string
}

/** 本机草稿：只接受同一课程、形状可用的数据，损坏时当作没有草稿。 */
export function parseExtractionDraft(
  raw: string | null,
  courseId: number | string,
): ExtractionDraft | null {
  if (!raw) return null
  try {
    const value = JSON.parse(raw) as Partial<ExtractionDraft> | null
    if (
      !value ||
      value.version !== 1 ||
      String(value.courseId) !== String(courseId) ||
      typeof value.sourceText !== 'string' ||
      typeof value.chapterId !== 'string' ||
      !Array.isArray(value.selectedNodes) ||
      !Array.isArray(value.selectedRelations)
    ) {
      return null
    }
    const preview = value.preview ?? null
    if (preview !== null && (!Array.isArray(preview.nodes) || !Array.isArray(preview.relations))) {
      return null
    }
    return {
      version: 1,
      courseId: String(courseId),
      sourceText: value.sourceText,
      preview,
      selectedNodes: value.selectedNodes.filter((item): item is string => typeof item === 'string'),
      selectedRelations: value.selectedRelations.filter(
        (item): item is string => typeof item === 'string',
      ),
      chapterId: value.chapterId,
    }
  } catch {
    return null
  }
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
