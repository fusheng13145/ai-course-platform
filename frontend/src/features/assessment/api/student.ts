import request from '@/shared/api/request'
import type { ApiEnvelope, ApiData } from '@/shared/utils/response'

// 学生端作业、错题与成绩接口（按测评域切片）
// 学生端 - 作业管理
export const getPendingAssignments = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/assignments/pending') as Promise<ApiEnvelope<ApiData>>
export const getCompletedAssignments = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/assignments/completed') as Promise<ApiEnvelope<ApiData>>
export const getAssignmentDetail = (assignmentId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/student/assignments/${assignmentId}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 submitAssignment：发起请求/调用
 */
export const submitAssignment = (
  assignmentId: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/student/assignments/${assignmentId}/submit`, data) as Promise<ApiEnvelope<ApiData>>
export const getAssignmentResult = (assignmentId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/student/assignments/${assignmentId}/result`) as Promise<ApiEnvelope<ApiData>>

// 学生端 - 错题本
export const getWrongQuestions = (
  params: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/wrong-questions', { params }) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 addWrongQuestion：创建/新增数据
 */
export const addWrongQuestion = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/student/wrong-questions', data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 markMastered：业务逻辑处理
 */
export const markMastered = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/student/wrong-questions/${id}/mastered`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 removeWrongQuestion：删除数据
 */
export const removeWrongQuestion = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/student/wrong-questions/${id}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 generatePractice：业务逻辑处理
 */
export const generatePractice = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/student/wrong-questions/practice', data) as Promise<ApiEnvelope<ApiData>>

// 学生成绩总览（按课程聚合作业/考试/总评）
export const getGrades = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/grades') as Promise<ApiEnvelope<ApiData>>

export default {
  getPendingAssignments,
  getCompletedAssignments,
  getAssignmentDetail,
  submitAssignment,
  getAssignmentResult,
  getWrongQuestions,
  addWrongQuestion,
  markMastered,
  removeWrongQuestion,
  generatePractice,
  getGrades,
}
