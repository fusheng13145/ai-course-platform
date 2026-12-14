/**
 * 课程学习地图的展示模型与纯函数。
 *
 * 后端 `GET /knowledge/course/{id}/learning-map` 一次返回章节、知识点映射、
 * 资料、作业与考试；章节工作台、图谱节点详情、学生学习页都从这里取同一套
 * 口径，避免前端各写一份筛选逻辑再次分叉。
 */

export interface LearningResource {
  id: number | string
  chapterId?: number | string | null
  fileName?: string
  fileType?: string
  uploadTime?: string | null
  description?: string
}

export interface LearningTask {
  id: number | string
  chapterId?: number | string | null
  title?: string
  dueDate?: string | null
  startDate?: string | null
  status?: string
  taskType?: string
  maxScore?: number | string | null
  isPublished?: boolean
}

export interface LearningExam {
  id: number | string
  title?: string
  status?: string
  startTime?: string | null
  endTime?: string | null
  totalScore?: number | string | null
  duration?: number | null
  questionCount?: number | null
}

export interface LearningChapter {
  id: number | string
  title?: string
  parentId?: number | string | null
  orderIndex?: number | null
  isPublished?: boolean
  knowledgePointIds?: Array<number | string>
  knowledgeChapterIds?: Array<number | string>
  resourceCount?: number
  taskCount?: number
}

export interface LearningMap {
  courseId?: number
  chapters?: LearningChapter[]
  resources?: LearningResource[]
  tasks?: LearningTask[]
  exams?: LearningExam[]
}

export type ResourceKind = 'document' | 'video' | 'audio' | 'image' | 'other'

export const RESOURCE_KIND_LABEL: Record<ResourceKind, string> = {
  document: '文档',
  video: '视频',
  audio: '音频',
  image: '图片',
  other: '其他',
}

/** 由 MIME/扩展名判定资源类型；未知类型归入「其他」，不做猜测。 */
export function resourceKindOf(fileType?: string, fileName?: string): ResourceKind {
  const value = `${fileType || ''}`.toLowerCase()
  if (/video/.test(value) || /\.(mp4|webm|mov|m4v|avi)$/i.test(fileName || '')) return 'video'
  if (/audio/.test(value) || /\.(mp3|wav|ogg|m4a|aac)$/i.test(fileName || '')) return 'audio'
  if (/image/.test(value) || /\.(png|jpe?g|gif|bmp|webp|svg)$/i.test(fileName || '')) return 'image'
  if (
    /pdf|word|excel|sheet|document|text\/|msword|officedocument|\.(pdf|docx?|xlsx?|txt|md|csv|ppt|pptx)$/i.test(
      `${value} ${fileName || ''}`,
    )
  ) {
    return 'document'
  }
  return 'other'
}

export function chaptersOf(map: LearningMap | null | undefined): LearningChapter[] {
  return Array.isArray(map?.chapters) ? map.chapters : []
}

export function resourcesOf(map: LearningMap | null | undefined): LearningResource[] {
  return Array.isArray(map?.resources) ? map.resources : []
}

export function tasksOf(map: LearningMap | null | undefined): LearningTask[] {
  return Array.isArray(map?.tasks) ? map.tasks : []
}

export function examsOf(map: LearningMap | null | undefined): LearningExam[] {
  return Array.isArray(map?.exams) ? map.exams : []
}

export function chapterIdsOf(chapters: LearningChapter[]): string[] {
  return chapters.map((chapter) => String(chapter.id))
}

/** 子章节 id 集合（按 parentId 递归），用于把父章节的资料/作业一并展开。 */
export function descendantChapterIds(
  chapters: LearningChapter[],
  chapterId: number | string,
): string[] {
  const root = String(chapterId)
  const childrenByParent = new Map<string, string[]>()
  for (const chapter of chapters) {
    const parent = chapter.parentId == null ? '' : String(chapter.parentId)
    if (!parent) continue
    if (!childrenByParent.has(parent)) childrenByParent.set(parent, [])
    childrenByParent.get(parent)!.push(String(chapter.id))
  }
  const result: string[] = []
  const stack = [root]
  const seen = new Set<string>()
  while (stack.length) {
    const current = stack.pop()!
    if (seen.has(current)) continue
    seen.add(current)
    result.push(current)
    stack.push(...(childrenByParent.get(current) ?? []))
  }
  return result
}

/**
 * 选中知识点对应的平台章节。
 * 命中条件：章节直接挂载该知识点，或该知识点向上归到的章节节点被章节显式关联。
 * 额外的 memberIds 用于章节节点：把章节下的知识点也纳入匹配，避免只认骨架不认成员。
 */
export function chapterIdsForKnowledgeNode(
  map: LearningMap | null | undefined,
  nodeId: number | string,
  memberIds: Iterable<number | string> = [],
): string[] {
  const wanted = new Set<string>([String(nodeId)])
  for (const id of memberIds) wanted.add(String(id))
  return chaptersOf(map)
    .filter((chapter) =>
      [...(chapter.knowledgeChapterIds ?? []), ...(chapter.knowledgePointIds ?? [])].some((id) =>
        wanted.has(String(id)),
      ),
    )
    .map((chapter) => String(chapter.id))
}

export function resourcesInChapters(
  map: LearningMap | null | undefined,
  chapterIds: Iterable<string>,
): LearningResource[] {
  const scope = new Set([...chapterIds].map(String))
  return resourcesOf(map).filter(
    (resource) => resource.chapterId != null && scope.has(String(resource.chapterId)),
  )
}

export function tasksInChapters(
  map: LearningMap | null | undefined,
  chapterIds: Iterable<string>,
): LearningTask[] {
  const scope = new Set([...chapterIds].map(String))
  return tasksOf(map).filter((task) => task.chapterId != null && scope.has(String(task.chapterId)))
}

/** 未归章节的课程级资料，任何节点都拿不到归属时作为兜底展示。 */
export function unboundResources(map: LearningMap | null | undefined): LearningResource[] {
  return resourcesOf(map).filter((resource) => resource.chapterId == null)
}

export function unboundTasks(map: LearningMap | null | undefined): LearningTask[] {
  return tasksOf(map).filter((task) => task.chapterId == null)
}

export function formatDue(value?: string | null): string {
  if (!value) return '未设置截止'
  return String(value).replace('T', ' ').slice(0, 16)
}

export function taskStatusLabel(task: LearningTask): string {
  const status = String(task.status || '').toUpperCase()
  if (status === 'PUBLISHED') return '进行中'
  if (status === 'DRAFT') return '草稿'
  if (status === 'CLOSED' || status === 'ENDED') return '已结束'
  return status || '作业'
}
