import request from '../../../shared/api/request'
import { type ApiEnvelope, type ApiData } from '@/shared/utils/response'
/**
 * 导出函数 getChapters：获取/查询数据
 */
export const getChapters = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/chapters/course/${courseId}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 getChapterById：获取/查询数据
 */
export const getChapterById = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/chapters/${id}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 createChapter：创建/新增数据
 */
export const createChapter = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/chapters', data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 updateChapter：更新数据
 */
export const updateChapter = (
  id: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/chapters/${id}`, data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 deleteChapter：删除数据
 */
export const deleteChapter = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/chapters/${id}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 batchReorder：业务逻辑处理
 */
export const batchReorder = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.put('/batch-reorder', data) as Promise<ApiEnvelope<ApiData>>
/**
 * Excel 批量导入章节（后端 TeacherController POST /teacher/chapters/import-excel）
 *
 * <p>父章节以标题引用（支持二级章节）；同课程同标题视为重复并跳过。</p>
 *
 * @param courseId 归属课程
 * @param file     .xlsx 文件对象
 */
export const importChaptersExcel = (
  courseId: number | string,
  file: Blob,
): Promise<ApiEnvelope<ApiData>> => {
  const formData = new FormData()
  formData.append('file', file)
  return request.post(`/teacher/chapters/import-excel?courseId=${courseId}`, formData) as Promise<
    ApiEnvelope<ApiData>
  >
}

// ---------------------------------------------------------------------------
// 章节任务点（V46，ChapterItemController / StudentChapterLearningController）
// 章节 → 任务点（PAGE 图文 / VIDEO 视频 / DOCUMENT 文档 / QUIZ 章节测验 / ASSIGNMENT 作业）
// ---------------------------------------------------------------------------

export interface ChapterItemSavePayload {
  itemType: 'PAGE' | 'VIDEO' | 'DOCUMENT' | 'QUIZ' | 'ASSIGNMENT' | string
  title?: string
  content?: string | null
  resourceId?: number | string | null
  taskId?: number | string | null
  questionIds?: Array<number | string>
  questionScores?: Record<string, number>
  maxAttempts?: number
  /** QUIZ 限时（分钟）；0 表示不限时 */
  timeLimit?: number
  isTaskPoint?: boolean
  /** 完成阈值：视频为百分比（50–100），图文 / 文档为停留秒数；测验与作业不传 */
  requiredValue?: number | null
  orderIndex?: number
  isPublished?: boolean
}

export interface ChapterItemProgressPayload {
  position?: number
  totalDuration?: number
  playbackSpeed?: number
  ended?: boolean
  dwellSeconds?: number
}

/** 教师 / 管理员：课程章节大纲（含任务点、各任务点完成人数与完成率） */
export const getTeacherOutline = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/chapters/course/${courseId}/outline`) as Promise<ApiEnvelope<ApiData>>
/** 章节学习页数据：本章任务点 + 上一节 / 下一节；学生附本人进度，教师附完成统计 */
export const getChapterItems = (chapterId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/chapters/${chapterId}/items`) as Promise<ApiEnvelope<ApiData>>
export const createChapterItem = (
  chapterId: number | string,
  data: ChapterItemSavePayload,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/chapters/${chapterId}/items`, data) as Promise<ApiEnvelope<ApiData>>
/** 修改会整条覆盖：前端必须回传完整任务点，未带的可空字段会被清空 */
export const updateChapterItem = (
  itemId: number | string,
  data: ChapterItemSavePayload,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/chapters/items/${itemId}`, data) as Promise<ApiEnvelope<ApiData>>
export const deleteChapterItem = (itemId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/chapters/items/${itemId}`) as Promise<ApiEnvelope<ApiData>>
export const reorderChapterItems = (
  chapterId: number | string,
  orderList: Array<{ id: number | string; orderIndex: number }>,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/chapters/${chapterId}/items/reorder`, { orderList }) as Promise<
    ApiEnvelope<ApiData>
  >

// ---- 教师任务点完成明细（L1-01，只读；归档后仍可查看与导出） ----

export type CompletionStatus = 'COMPLETED' | 'IN_PROGRESS' | 'NOT_STARTED'

/** 任务点完成明细：名单只含在读学生；status 只筛名单行，汇总仍是全班口径 */
export const getItemCompletionDetail = (
  itemId: number | string,
  status?: CompletionStatus | 'ALL',
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/chapter-items/${itemId}/completion-detail`, {
    params: status && status !== 'ALL' ? { status } : undefined,
  }) as Promise<ApiEnvelope<ApiData>>
/** 导出任务点完成明细 CSV（服务端生成，UTF-8 带 BOM；返回 Blob） */
export const exportItemCompletionDetail = (
  itemId: number | string,
  status?: CompletionStatus | 'ALL',
): Promise<Blob> =>
  request.get(`/chapter-items/${itemId}/completion-detail/export`, {
    params: status && status !== 'ALL' ? { status } : undefined,
    responseType: 'blob',
  }) as unknown as Promise<Blob>

// ---- 学生章节学习（/student 前缀，写端点要求已审批选课） ----

/** 课程章节大纲：已发布章节 + 可见任务点 + 本人完成态 + 已完成任务点 x/y */
export const getStudentOutline = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/student/courses/${courseId}/outline`) as Promise<ApiEnvelope<ApiData>>
/** 学习进度上报：视频心跳或图文 / 文档停留时长；完成判定只认服务端累计值 */
export const reportItemProgress = (
  courseId: number | string,
  itemId: number | string,
  data: ChapterItemProgressPayload,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/student/courses/${courseId}/items/${itemId}/progress`, data) as Promise<
    ApiEnvelope<ApiData>
  >
/** 章节测验取题：题面不带答案，答案只随提交结果返回 */
export const getChapterQuiz = (
  courseId: number | string,
  itemId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/student/courses/${courseId}/items/${itemId}/quiz`) as Promise<ApiEnvelope<ApiData>>
export const submitChapterQuiz = (
  courseId: number | string,
  itemId: number | string,
  data: { answers: Record<string, string>; timeSpent?: number },
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/student/courses/${courseId}/items/${itemId}/quiz-submit`, data) as Promise<
    ApiEnvelope<ApiData>
  >
export const getChapterQuizAttempt = (
  courseId: number | string,
  itemId: number | string,
  attemptId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/student/courses/${courseId}/items/${itemId}/quiz/attempts/${attemptId}`) as Promise<
    ApiEnvelope<ApiData>
  >
export const listChapterAnnotations = (
  courseId: number | string,
  chapterId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/student/courses/${courseId}/chapters/${chapterId}/annotations`) as Promise<
    ApiEnvelope<ApiData>
  >
export const addChapterAnnotation = (
  courseId: number | string,
  itemId: number | string,
  data: { quote: string; prefix?: string; suffix?: string; note?: string; color?: string },
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/student/courses/${courseId}/items/${itemId}/annotations`, data) as Promise<
    ApiEnvelope<ApiData>
  >
export const deleteChapterAnnotation = (
  courseId: number | string,
  annotationId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/student/courses/${courseId}/annotations/${annotationId}`) as Promise<
    ApiEnvelope<ApiData>
  >
/**
 * 默认导出对象：模块/组件配置与导出内容
 */
export default {
  getChapters,
  getChapterById,
  createChapter,
  updateChapter,
  deleteChapter,
  batchReorder,
  importChaptersExcel,
  getTeacherOutline,
  getChapterItems,
  createChapterItem,
  updateChapterItem,
  deleteChapterItem,
  reorderChapterItems,
  getItemCompletionDetail,
  exportItemCompletionDetail,
  getStudentOutline,
  reportItemProgress,
  getChapterQuiz,
  submitChapterQuiz,
  getChapterQuizAttempt,
  listChapterAnnotations,
  addChapterAnnotation,
  deleteChapterAnnotation,
}
