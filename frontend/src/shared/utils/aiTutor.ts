/**
 * AI 助教学习上下文的展示模型与纯函数。
 *
 * <p>章节页、阅读页与图谱节点通过同一套 query 约定把「当前章节 / 当前知识点」
 * 带进 AI 助手；后端回传结构化上下文后，这里统一决定标题与跳转参数，避免
 * 各个入口各拼一份。</p>
 */

export interface AiTutorContextPayload {
  courseId?: number | null
  chapterId?: number | string | null
  chapterTitle?: string | null
  chapterPath?: string[]
  knowledgeChapterIds?: Array<number | string>
  knowledgePointId?: number | string | null
  knowledgePointName?: string | null
  knowledgePoints?: Array<{ id: number | string; name?: string }>
  resources?: Array<{ id: number | string; fileName?: string }>
  tasks?: Array<{ id: number | string; title?: string }>
  exams?: Array<{ id: number | string; title?: string }>
  prerequisites?: Array<{ id: number | string; name?: string }>
  successors?: Array<{ id: number | string; name?: string }>
}

export interface AiTutorTarget {
  chapterId?: number | string | null
  knowledgePointId?: number | string | null
  ask?: string
}

/** 课程 AI 页的 query 约定：chapter=平台章节ID，point=知识点ID，ask=进入后自动提问。 */
export function aiTutorQuery(target: AiTutorTarget): Record<string, string> {
  const query: Record<string, string> = {}
  if (target.chapterId != null && String(target.chapterId) !== '') {
    query.chapter = String(target.chapterId)
  }
  if (target.knowledgePointId != null && String(target.knowledgePointId) !== '') {
    query.point = String(target.knowledgePointId)
  }
  if (target.ask) {
    query.ask = target.ask
  }
  return query
}

export function aiTutorLocation(
  role: 'student' | 'teacher',
  courseId: number | string,
  target: AiTutorTarget,
): { path: string; query: Record<string, string> } {
  return {
    path: `/${role}/courses/${courseId}/ai`,
    query: aiTutorQuery(target),
  }
}

/**
 * 上下文标题：优先用后端解析出的章节路径与知识点名；接口尚未返回时用目标 ID 兜底，
 * 不猜测章节标题。
 */
export function aiTutorTitle(
  payload: AiTutorContextPayload | null | undefined,
  target: AiTutorTarget | null | undefined,
): string {
  if (!payload && !target) return ''
  const path = (payload?.chapterPath ?? []).filter(Boolean).join(' / ')
  const chapter = path || String(payload?.chapterTitle ?? '').trim()
  const point = String(payload?.knowledgePointName ?? '').trim()
  if (chapter && point) return `${chapter} · ${point}`
  if (chapter || point) return chapter || point
  if (target?.knowledgePointId != null && String(target.knowledgePointId) !== '') {
    return `知识点 #${target.knowledgePointId}`
  }
  if (target?.chapterId != null && String(target.chapterId) !== '') {
    return `章节 #${target.chapterId}`
  }
  return ''
}

/** 章节图谱深链所需的教材章节节点 ID；没有关联时不生成跳转。 */
export function aiTutorChapterGraphId(payload: AiTutorContextPayload | null | undefined): string {
  const first = payload?.knowledgeChapterIds?.[0]
  return first == null ? '' : String(first)
}
