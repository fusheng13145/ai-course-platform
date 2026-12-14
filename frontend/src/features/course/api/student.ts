import request from '@/shared/api/request'
import { fetchAllPages, type ApiEnvelope, type ApiData } from '@/shared/utils/response'

// 学生端课程与选课接口（按课程域切片）
// 学生端 - 学习中心
export const getMyCourses = (params: Record<string, unknown> = {}): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/courses', { params }) as Promise<ApiEnvelope<ApiData>>
/** 获取全部已选课程，避免侧边栏课程目录被后端默认 10 条分页截断。 */
export const getAllMyCourses = (): Promise<ApiData[]> =>
  fetchAllPages((page: number, size: number) => getMyCourses({ page, size })) as Promise<ApiData[]>
export const getCourseDetail = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/student/courses/${courseId}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 enrollCourse：业务逻辑处理
 */
export const enrollCourse = (
  courseId: number | string,
  teachingClassId?: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  teachingClassId
    ? (request.post(`/student/courses/${courseId}/enroll`, null, {
        params: { teachingClassId },
      }) as Promise<ApiEnvelope<ApiData>>)
    : (request.post(`/student/courses/${courseId}/enroll`) as Promise<ApiEnvelope<ApiData>>)
/** 加入课程前可选的教学班 */
export const getAvailableTeachingClasses = (
  courseId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/student/courses/${courseId}/teaching-classes`) as Promise<ApiEnvelope<ApiData>>
/** 服务端判定的可加入课程（已过审、启用、未结课、有班、未满、未加入） */
export const getJoinableCourses = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/courses/joinable') as Promise<ApiEnvelope<ApiData>>
/** 待审核选课申请 */
export const getPendingEnrollments = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/courses/pending') as Promise<ApiEnvelope<ApiData>>
/** 按教学班邀请码加入 */
export const enrollByInviteCode = (code: string): Promise<ApiEnvelope<ApiData>> =>
  request.post('/student/courses/join-by-code', { code }) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 unenrollCourse：业务逻辑处理
 */
export const unenrollCourse = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/student/courses/${courseId}/enroll`) as Promise<ApiEnvelope<ApiData>>

export default {
  getMyCourses,
  getAllMyCourses,
  getCourseDetail,
  enrollCourse,
  getAvailableTeachingClasses,
  getJoinableCourses,
  getPendingEnrollments,
  enrollByInviteCode,
  unenrollCourse,
}
