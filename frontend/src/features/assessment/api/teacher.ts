import request from '@/shared/api/request'
import type { ApiEnvelope, ApiData } from '@/shared/utils/response'

// 教师端作业与题库接口（按测评域切片）
// ---------- 作业管理 ----------
export const createAssignment = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/teacher/assignments', data) as Promise<ApiEnvelope<ApiData>>
export const getAssignments = (
  params: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.get('/teacher/assignments', { params }) as Promise<ApiEnvelope<ApiData>>
export const getAssignmentDetail = (assignmentId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/teacher/assignments/${assignmentId}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 updateAssignment：更新数据
 */
export const updateAssignment = (
  assignmentId: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/teacher/assignments/${assignmentId}`, data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 deleteAssignment：删除数据
 */
export const deleteAssignment = (assignmentId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/teacher/assignments/${assignmentId}`) as Promise<ApiEnvelope<ApiData>>
export const getSubmissions = (
  assignmentId: number | string,
  params: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/teacher/assignments/${assignmentId}/submissions`, { params }) as Promise<
    ApiEnvelope<ApiData>
  >
/**
 * 导出函数 gradeSubmission：业务逻辑处理
 */
export const gradeSubmission = (
  assignmentId: number | string,
  submissionId: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/teacher/assignments/${assignmentId}/submissions/${submissionId}`, data) as Promise<
    ApiEnvelope<ApiData>
  >
/**
 * 导出函数 publishAssignment：业务逻辑处理
 */
export const publishAssignment = (assignmentId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/teacher/assignments/${assignmentId}/publish`) as Promise<ApiEnvelope<ApiData>>

// ---------- 题库管理 ----------
export const createQuestion = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/teacher/questions', data) as Promise<ApiEnvelope<ApiData>>
export const getQuestions = (params: Record<string, unknown> = {}): Promise<ApiEnvelope<ApiData>> =>
  request.get('/teacher/questions', { params }) as Promise<ApiEnvelope<ApiData>>
export const getQuestionDetail = (questionId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/teacher/questions/${questionId}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 updateQuestion：更新数据
 */
export const updateQuestion = (
  questionId: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/teacher/questions/${questionId}`, data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 deleteQuestion：删除数据
 */
export const deleteQuestion = (questionId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/teacher/questions/${questionId}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 importQuestions：业务逻辑处理
 */
export const importQuestions = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/teacher/questions/import', data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 exportQuestions：业务逻辑处理
 */
export const exportQuestions = (
  params: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.get('/teacher/questions/export', { params }) as Promise<ApiEnvelope<ApiData>>

export default {
  createAssignment,
  getAssignments,
  getAssignmentDetail,
  updateAssignment,
  deleteAssignment,
  getSubmissions,
  gradeSubmission,
  publishAssignment,
  createQuestion,
  getQuestions,
  getQuestionDetail,
  updateQuestion,
  deleteQuestion,
  importQuestions,
  exportQuestions,
}
