import request from '@/shared/api/request'
import type { ApiEnvelope, ApiData } from '@/shared/utils/response'

// 教师端学情分析与教学总览接口（按分析域切片）
// ---------- 学情分析 ----------
export const getClassAnalytics = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/teacher/analytics/class/${courseId}`) as Promise<ApiEnvelope<ApiData>>
export const getStudentAnalytics = (studentId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/teacher/analytics/students/${studentId}`) as Promise<ApiEnvelope<ApiData>>
export const getAssignmentAnalytics = (
  assignmentId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/teacher/analytics/assignments/${assignmentId}`) as Promise<ApiEnvelope<ApiData>>
export const getKnowledgePointAnalytics = (
  params: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.get('/teacher/analytics/knowledge-points', { params }) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 exportReport：业务逻辑处理
 */
export const exportReport = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/teacher/analytics/report/export?courseId=${courseId}`) as Promise<
    ApiEnvelope<ApiData>
  >

// ---------- 课程建设 / 学情驾驶舱（原 CourseTeachingController，已并入本模块） ----------
// 教师增强仪表盘 ：courseCount/studentCount/pendingGrading/avgScore + courseCards/atRiskStudents/taskPointOverview/platformComparison
// AI 教学总览已拆到独立端点 getTeacherDashboardAiOverview（异步补数，主聚合不再同步调 LLM）
export const getTeacherDashboard = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/teacher/dashboard/overview') as Promise<ApiEnvelope<ApiData>>
// 教师首页 AI 教学总览：{ summary ... }
export const getTeacherDashboardAiOverview = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/teacher/dashboard/ai-overview') as Promise<ApiEnvelope<ApiData>>
// 我的课程聚合指标卡片：List<{ courseId,name,code,coverImage,status,category,studentCount,avgProgress,completionRate,pendingGrading }>

export default {
  getClassAnalytics,
  getStudentAnalytics,
  getAssignmentAnalytics,
  getKnowledgePointAnalytics,
  exportReport,
  getTeacherDashboard,
  getTeacherDashboardAiOverview,
}
