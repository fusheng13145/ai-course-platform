/**
 * 章节任务点大纲的展示模型（V46）。
 *
 * 后端三处出参（学生大纲 / 教师大纲 / 章节学习页）共用一套字段，这里统一整理成页面直接可用的形状，
 * 目录页、任务页、学习页右栏不再各自解析一遍。纯函数、无副作用，便于单测钉住口径。
 */

export interface OutlineItem {
  id: number
  chapterId: number
  itemType: string
  title: string
  orderIndex: number
  isTaskPoint: boolean
  isPublished: boolean
  completed: boolean
  requiredValue: number | null
  maxAttempts: number
  /** QUIZ 限时（分钟）；0 表示不限时 */
  timeLimit: number
  content: string
  resourceId: number | null
  fileName: string | null
  fileType: string | null
  resourceMissing: boolean
  taskId: number | null
  taskTitle: string | null
  dueDate: string | null
  taskPublished: boolean
  maxScore: number | null
  questionCount: number
  fullScore: number | null
  /** 详情载荷才带（教师编排回显用）；取题接口与作答结果才涉及答案 */
  questionIds: number[]
  questionScores: Record<string, number>
  /** 教师编排用：这一项是从章节旧正文一次性迁入的图文（编辑会回写旧正文，删除会清空） */
  fromLegacyContent: boolean
  watchedSeconds: number
  lastPosition: number
  totalDuration: number
  dwellSeconds: number
  completedAt: string | null
  submitted: boolean
  submissionStatus: string | null
  submissionScore: number | null
  attemptCount: number
  bestScore: number | null
  lastScore: number | null
  canRetake: boolean
  completedCount: number
  completionRate: number
}

export interface OutlineChapter {
  id: number
  title: string
  orderIndex: number
  isPublished: boolean
  /** 顺序解锁下本章是否免锁（教师配置） */
  unlockExempt: boolean
  /** 顺序解锁未开启时恒为 false */
  locked: boolean
  lockReason: string | null
  items: OutlineItem[]
  children: OutlineChapter[]
  taskPointTotal: number
  taskPointDone: number
  allDone: boolean
}

export interface ChapterOutline {
  courseId: number
  sequentialUnlock: boolean
  taskPointTotal: number
  taskPointDone: number
  completionPercent: number
  studentCount: number
  chapters: OutlineChapter[]
}

export interface ChapterItemsPayload {
  chapter: OutlineChapter
  items: OutlineItem[]
  prevChapterId: number | null
  nextChapterId: number | null
  studentCount: number
}

export const ITEM_TYPE_LABEL: Record<string, string> = {
  PAGE: '图文',
  VIDEO: '视频',
  DOCUMENT: '文档',
  QUIZ: '章节测验',
  ASSIGNMENT: '作业',
}

export const ITEM_TYPE_ICON: Record<string, string> = {
  PAGE: 'file',
  VIDEO: 'play',
  DOCUMENT: 'file',
  QUIZ: 'check',
  ASSIGNMENT: 'check',
}

function num(value: unknown, fallback = 0): number {
  const parsed = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(parsed) ? parsed : fallback
}

function nullableNum(value: unknown): number | null {
  if (value == null || value === '') return null
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed : null
}

function text(value: unknown): string {
  return value == null ? '' : String(value)
}

function flag(value: unknown): boolean {
  return value === true || value === 1 || value === '1'
}

function list(value: unknown): unknown[] {
  return Array.isArray(value) ? value : []
}

function asRecord(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' ? (value as Record<string, unknown>) : {}
}

/** 单个任务点出参 → 展示模型；教师统计字段与学生进度字段缺省为 0 / 未完成。 */
export function normalizeItem(raw: unknown): OutlineItem {
  const row = asRecord(raw)
  const itemType = text(row.itemType).toUpperCase()
  return {
    id: num(row.id),
    chapterId: num(row.chapterId),
    itemType,
    title: text(row.title) || ITEM_TYPE_LABEL[itemType] || '任务点',
    orderIndex: num(row.orderIndex),
    isTaskPoint: flag(row.isTaskPoint),
    isPublished: row.isPublished == null ? true : flag(row.isPublished),
    completed: flag(row.completed),
    requiredValue: nullableNum(row.requiredValue),
    maxAttempts: num(row.maxAttempts),
    timeLimit: num(row.timeLimit),
    content: text(row.content),
    resourceId: nullableNum(row.resourceId),
    fileName: row.fileName == null ? null : text(row.fileName),
    fileType: row.fileType == null ? null : text(row.fileType),
    resourceMissing: flag(row.resourceMissing),
    taskId: nullableNum(row.taskId),
    taskTitle: row.taskTitle == null ? null : text(row.taskTitle),
    dueDate: row.dueDate == null ? null : text(row.dueDate),
    taskPublished: flag(row.taskPublished),
    maxScore: nullableNum(row.maxScore),
    questionCount: num(row.questionCount),
    fullScore: nullableNum(row.fullScore),
    questionIds: list(row.questionIds).map((id) => num(id)),
    questionScores: Object.fromEntries(
      Object.entries(asRecord(row.questionScores)).map(([key, value]) => [key, num(value)]),
    ),
    fromLegacyContent: flag(row.fromLegacyContent),
    watchedSeconds: num(row.watchedSeconds),
    lastPosition: num(row.lastPosition),
    totalDuration: num(row.totalDuration),
    dwellSeconds: num(row.dwellSeconds),
    completedAt: row.completedAt == null ? null : text(row.completedAt),
    submitted: flag(row.submitted),
    submissionStatus: row.submissionStatus == null ? null : text(row.submissionStatus),
    submissionScore: nullableNum(row.submissionScore),
    attemptCount: num(row.attemptCount),
    bestScore: nullableNum(row.bestScore),
    lastScore: nullableNum(row.lastScore),
    canRetake: row.canRetake == null ? true : flag(row.canRetake),
    completedCount: num(row.completedCount),
    completionRate: num(row.completionRate),
  }
}

function normalizeChapter(raw: unknown): OutlineChapter {
  const row = asRecord(raw)
  return {
    id: num(row.id),
    title: text(row.title) || '未命名章节',
    orderIndex: num(row.orderIndex),
    isPublished: row.isPublished == null ? true : flag(row.isPublished),
    unlockExempt: flag(row.unlockExempt),
    locked: flag(row.locked),
    lockReason: row.lockReason == null ? null : text(row.lockReason),
    items: list(row.items).map(normalizeItem),
    children: list(row.children).map(normalizeChapter),
    taskPointTotal: num(row.taskPointTotal),
    taskPointDone: num(row.taskPointDone),
    allDone: flag(row.allDone),
  }
}

/** 课程大纲出参（GET /chapters/course/{id}/outline、/student/courses/{id}/outline）。 */
export function normalizeOutline(payload: unknown): ChapterOutline {
  const body = asRecord(payload)
  const chapters = list(body.chapters).map(normalizeChapter)
  const total = num(body.taskPointTotal)
  const done = num(body.taskPointDone)
  return {
    courseId: num(body.courseId),
    sequentialUnlock: flag(body.sequentialUnlock),
    taskPointTotal: total,
    taskPointDone: done,
    completionPercent:
      body.completionPercent == null && total > 0
        ? Math.round((done * 100) / total)
        : num(body.completionPercent),
    studentCount: num(body.studentCount),
    chapters,
  }
}

/** 章节学习页出参（GET /chapters/{chapterId}/items）。 */
export function normalizeChapterItems(payload: unknown): ChapterItemsPayload {
  const body = asRecord(payload)
  const chapter = normalizeChapter(body.chapter)
  return {
    chapter: { ...chapter, items: list(body.items).map(normalizeItem) },
    items: list(body.items).map(normalizeItem),
    prevChapterId: nullableNum(body.prevChapterId),
    nextChapterId: nullableNum(body.nextChapterId),
    studentCount: num(body.studentCount),
  }
}

/** 章节编号：根章节按出现顺序编号，子章节挂在父编号下（1、1.1、2 …）。 */
export function numberChapters(chapters: OutlineChapter[]): Map<number, string> {
  const numbers = new Map<number, string>()
  chapters.forEach((chapter, index) => {
    const base = String(index + 1)
    numbers.set(chapter.id, base)
    chapter.children.forEach((child, childIndex) => {
      numbers.set(child.id, `${base}.${childIndex + 1}`)
    })
  })
  return numbers
}

/** 目录按关键词过滤：章节标题或任一任务点标题命中即保留该章（任务点只留命中的）。 */
export function filterOutline(chapters: OutlineChapter[], keyword: string): OutlineChapter[] {
  const needle = keyword.trim().toLowerCase()
  if (!needle) return chapters
  const match = (title: string) => title.toLowerCase().includes(needle)
  return chapters
    .map((chapter) => {
      const titleHit = match(chapter.title)
      const items = titleHit ? chapter.items : chapter.items.filter((item) => match(item.title))
      const children = filterOutline(chapter.children, needle)
      return titleHit || items.length || children.length ? { ...chapter, items, children } : null
    })
    .filter((chapter): chapter is OutlineChapter => chapter !== null)
}

/** 全课程任务点平铺（只数计入任务点的项），供「任务」页签与学习页右栏使用。 */
export function flattenTaskPoints(
  chapters: OutlineChapter[],
  numbers: Map<number, string>,
): Array<{ chapter: OutlineChapter; item: OutlineItem; number: string }> {
  const rows: Array<{ chapter: OutlineChapter; item: OutlineItem; number: string }> = []
  const walk = (list: OutlineChapter[]) => {
    list.forEach((chapter) => {
      chapter.items
        .filter((item) => item.isTaskPoint)
        .forEach((item) => rows.push({ chapter, item, number: numbers.get(chapter.id) || '' }))
      walk(chapter.children)
    })
  }
  walk(chapters)
  return rows
}

function findPending(chapters: OutlineChapter[]): { chapterId: number; itemId: number } | null {
  for (const chapter of chapters) {
    const pending = chapter.items.find((item) => item.isTaskPoint && !item.completed)
    if (pending) return { chapterId: chapter.id, itemId: pending.id }
    const nested = findPending(chapter.children)
    if (nested) return nested
  }
  return null
}

function firstItemOf(chapters: OutlineChapter[]): { chapterId: number; itemId: number } | null {
  for (const chapter of chapters) {
    if (chapter.items.length) return { chapterId: chapter.id, itemId: chapter.items[0].id }
    const nested = firstItemOf(chapter.children)
    if (nested) return nested
  }
  return null
}

/**
 * 继续学习的落点：第一个未完成的任务点；全部完成则回到全课程第一个任务点。
 * 「回到第一章」只在整份大纲都找过之后才兜底——递归进子章节时不能提前兜底，
 * 否则前一章子章节里一个已完成项会压过后一章真正待完成的任务点。
 */
export function firstPending(
  chapters: OutlineChapter[],
): { chapterId: number; itemId: number } | null {
  return findPending(chapters) || firstItemOf(chapters)
}

/** 完成条件文案：视频按百分比，图文 / 文档按停留秒数，测验与作业以提交为准。 */
export function completionCondition(item: Pick<OutlineItem, 'itemType' | 'requiredValue'>): string {
  if (item.itemType === 'VIDEO') {
    return `观看 ${Math.min(100, Math.max(50, item.requiredValue ?? 90))}%`
  }
  if (item.itemType === 'PAGE' || item.itemType === 'DOCUMENT') {
    return `停留 ${item.requiredValue ?? 60} 秒`
  }
  return '提交后完成'
}

export function isVideoItem(
  item: Pick<OutlineItem, 'itemType' | 'fileType' | 'fileName'>,
): boolean {
  if (item.itemType !== 'VIDEO') return false
  const type = String(item.fileType || '').toLowerCase()
  if (type.startsWith('video/')) return true
  return /\.(mp4|webm|mov|m4v)(\?|$)/i.test(String(item.fileName || ''))
}

/** 站内资源预览地址（同源 Cookie 鉴权，PDF / 视频可直接作为 iframe / video 的 src）。 */
export function resourcePreviewUrl(resourceId: number | string | null | undefined): string {
  return resourceId == null || resourceId === '' ? '' : `/api/resources/${resourceId}/preview`
}

/** 章节学习页路由。 */
export function chapterLearnPath(
  courseId: number | string,
  chapterId: number | string,
  itemId?: number | string | null,
): string {
  return itemId == null
    ? `/learn/${courseId}/${chapterId}`
    : `/learn/${courseId}/${chapterId}/${itemId}`
}
