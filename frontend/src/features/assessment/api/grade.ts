import request from '../../../shared/api/request'
import { type ApiEnvelope, type ApiData } from '@/shared/utils/response'

// 过程性成绩（GradeController，前缀 /grade）

// 保存成绩方案 body: GradePolicy { courseId, name, components:[{key,name,weight,source}] }
export const saveGradePolicy = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/grade/policy', data) as Promise<ApiEnvelope<ApiData>>
// 获取成绩方案
export const getGradePolicy = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/grade/policy/course/${courseId}`) as Promise<ApiEnvelope<ApiData>>
// 录入/更新成绩项 body: GradeItem { policyId, studentId, componentKey, score, rawScore?, sourceId?, remark? }
export const saveGradeItem = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/grade/item', data) as Promise<ApiEnvelope<ApiData>>
// 计算总评 Map（computeFinal）
export const computeFinal = (
  policyId: number | string,
  studentId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/grade/final/${policyId}/student/${studentId}`) as Promise<ApiEnvelope<ApiData>>
// 课程成绩报告 List<Map>（courseReport）
export const getCourseReport = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/grade/report/course/${courseId}`) as Promise<ApiEnvelope<ApiData>>
// 学生查看自己在某课程的总评构成（按成绩方案加权，GET /grade/final/me/{courseId}）
export const getMyFinalGrade = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/grade/final/me/${courseId}`) as Promise<ApiEnvelope<ApiData>>
// 教师重算某课程全班的过程性成绩（POST /grade/sync/course/{courseId}）
export const syncCourseGrades = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/grade/sync/course/${courseId}`) as Promise<ApiEnvelope<ApiData>>
// 教师重算某学生某课程的过程性成绩（POST /grade/sync/course/{courseId}/student/{studentId}）
export const syncStudentGrades = (
  courseId: number | string,
  studentId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/grade/sync/course/${courseId}/student/${studentId}`) as Promise<
    ApiEnvelope<ApiData>
  >

/** 某课程最近的手动改分记录（GET /grade/changes/course/{courseId}） */
export const getCourseAdjustments = (
  courseId: number | string,
  limit = 50,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/grade/changes/course/${courseId}`, { params: { limit } }) as Promise<
    ApiEnvelope<ApiData>
  >

/** 导出某课程成绩报表为 CSV（UTF-8 BOM，服务端生成；返回 Blob） */
export const exportCourseReport = (courseId: number | string): Promise<Blob> =>
  request.get(`/grade/report/course/${courseId}/export`, {
    responseType: 'blob',
  }) as unknown as Promise<Blob>

/**
 * 默认导出对象：模块/组件配置与导出内容
 */
export default {
  saveGradePolicy,
  getGradePolicy,
  saveGradeItem,
  computeFinal,
  getCourseReport,
  getMyFinalGrade,
  syncCourseGrades,
  syncStudentGrades,
  getCourseAdjustments,
  exportCourseReport,
}
