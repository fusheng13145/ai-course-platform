import request from '../../../shared/api/request'
import { type ApiEnvelope, type ApiData } from '@/shared/utils/response'

// 课程笔记（NoteController，前缀 /notes；笔记只属于本人）

export interface NoteQuery {
  courseId?: number | string
  chapterId?: number | string
  /** 章节任务点（V46）：只看某个图文任务点下的笔记 */
  itemId?: number | string
  knowledgePointId?: number | string
  favorite?: boolean
  keyword?: string
}

export interface NotePayload {
  id?: number | string
  courseId?: number | string
  chapterId?: number | string
  itemId?: number | string
  knowledgePointId?: number | string
  title: string
  content: string
  favorite?: boolean
}

export const getNotes = (params: NoteQuery = {}): Promise<ApiEnvelope<ApiData>> =>
  request.get('/notes', { params }) as Promise<ApiEnvelope<ApiData>>
export const getNote = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/notes/${id}`) as Promise<ApiEnvelope<ApiData>>
export const createNote = (data: NotePayload): Promise<ApiEnvelope<ApiData>> =>
  request.post('/notes', data) as Promise<ApiEnvelope<ApiData>>
export const updateNote = (id: number | string, data: NotePayload): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/notes/${id}`, data) as Promise<ApiEnvelope<ApiData>>
export const deleteNote = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/notes/${id}`) as Promise<ApiEnvelope<ApiData>>
export const setNoteFavorite = (
  id: number | string,
  favorite: boolean,
): Promise<ApiEnvelope<ApiData>> =>
  request.patch(`/notes/${id}/favorite`, { favorite }) as Promise<ApiEnvelope<ApiData>>

/**
 * 默认导出对象：模块/组件配置与导出内容
 */
export default {
  getNotes,
  getNote,
  createNote,
  updateNote,
  deleteNote,
  setNoteFavorite,
}
