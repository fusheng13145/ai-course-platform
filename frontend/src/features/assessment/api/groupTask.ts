import request from '../../../shared/api/request'
import type { ApiData, ApiEnvelope } from '@/shared/utils/response'

export interface GroupTask {
  id: number
  courseId: number
  title: string
  description?: string
  dueAt?: string | null
  maxScore: number
  status: 'DRAFT' | 'PUBLISHED' | 'CLOSED'
  groupCount: number
  submittedCount: number
  gradedCount: number
  createdAt?: string
}

export interface GroupTaskGroupRow {
  groupId: number
  groupName: string
  memberCount: number
  submissionId?: number | null
  status?: 'DRAFT' | 'SUBMITTED' | 'GRADED' | null
  content?: string | null
  submittedBy?: number | null
  submittedByName?: string | null
  submittedAt?: string | null
  score?: number | null
  feedback?: string | null
  gradedAt?: string | null
}

export interface GroupTaskBoard {
  task: GroupTask
  groups: GroupTaskGroupRow[]
}

export interface StudentGroupTask {
  id: number
  courseId: number
  title: string
  description?: string
  dueAt?: string | null
  maxScore: number
  status: 'PUBLISHED' | 'CLOSED'
  groupId?: number | null
  groupName?: string | null
  memberCount?: number
  submissionId?: number | null
  submissionStatus?: 'DRAFT' | 'SUBMITTED' | 'GRADED' | null
  content?: string | null
  submittedAt?: string | null
  score?: number | null
  feedback?: string | null
  gradedAt?: string | null
  canEdit?: boolean
  canSubmit?: boolean
}

export const getManageGroupTasks = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/courses/${courseId}/group-tasks/manage`) as Promise<ApiEnvelope<ApiData>>

export const createGroupTask = (
  courseId: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/courses/${courseId}/group-tasks`, data) as Promise<ApiEnvelope<ApiData>>

export const updateGroupTask = (
  courseId: number | string,
  taskId: number,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/courses/${courseId}/group-tasks/${taskId}`, data) as Promise<ApiEnvelope<ApiData>>

export const deleteGroupTask = (
  courseId: number | string,
  taskId: number,
): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/courses/${courseId}/group-tasks/${taskId}`) as Promise<ApiEnvelope<ApiData>>

export const publishGroupTask = (
  courseId: number | string,
  taskId: number,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/courses/${courseId}/group-tasks/${taskId}/publish`) as Promise<
    ApiEnvelope<ApiData>
  >

export const closeGroupTask = (
  courseId: number | string,
  taskId: number,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/courses/${courseId}/group-tasks/${taskId}/close`) as Promise<ApiEnvelope<ApiData>>

export const getGroupTaskBoard = (
  courseId: number | string,
  taskId: number,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/courses/${courseId}/group-tasks/${taskId}/board`) as Promise<ApiEnvelope<ApiData>>

export const gradeGroupTaskSubmission = (
  courseId: number | string,
  taskId: number,
  submissionId: number,
  score: number,
  feedback: string,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/courses/${courseId}/group-tasks/${taskId}/submissions/${submissionId}/grade`, {
    score,
    feedback,
  }) as Promise<ApiEnvelope<ApiData>>

export const getStudentGroupTasks = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/courses/${courseId}/group-tasks`) as Promise<ApiEnvelope<ApiData>>

export const getStudentGroupTask = (
  courseId: number | string,
  taskId: number,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/courses/${courseId}/group-tasks/${taskId}`) as Promise<ApiEnvelope<ApiData>>

export const saveGroupTaskDraft = (
  courseId: number | string,
  taskId: number,
  content: string,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/courses/${courseId}/group-tasks/${taskId}/submission/draft`, {
    content,
  }) as Promise<ApiEnvelope<ApiData>>

export const submitGroupTask = (
  courseId: number | string,
  taskId: number,
  content: string,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/courses/${courseId}/group-tasks/${taskId}/submission`, {
    content,
  }) as Promise<ApiEnvelope<ApiData>>
