import request from '@/shared/api/request'
import type { ApiEnvelope, ApiData } from '@/shared/utils/response'

// 教师端课程、章节与教学班接口（按课程域切片）
// ---------- 课程管理（CRUD） ----------
export const createCourse = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/teacher/courses', data) as Promise<ApiEnvelope<ApiData>>
export const getMyCourses = (params: Record<string, unknown> = {}): Promise<ApiEnvelope<ApiData>> =>
  request.get('/teacher/courses', { params }) as Promise<ApiEnvelope<ApiData>>
export const getCourseDetail = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/teacher/courses/${courseId}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 updateCourse：更新数据
 */
export const updateCourse = (
  courseId: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/teacher/courses/${courseId}`, data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 deleteCourse：删除数据
 */
export const deleteCourse = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/teacher/courses/${courseId}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 addChapter：创建/新增数据
 */
export const addChapter = (
  courseId: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/teacher/courses/${courseId}/chapters`, data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 updateChapter：更新数据
 */
export const updateChapter = (
  courseId: number | string,
  chapterId: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/teacher/courses/${courseId}/chapters/${chapterId}`, data) as Promise<
    ApiEnvelope<ApiData>
  >
/**
 * 导出函数 deleteChapter：删除数据
 */
export const deleteChapter = (
  courseId: number | string,
  chapterId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/teacher/courses/${courseId}/chapters/${chapterId}`) as Promise<
    ApiEnvelope<ApiData>
  >
export const getMyCourseSummaries = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/teacher/courses/summaries') as Promise<ApiEnvelope<ApiData>>
// 单课程教学驾驶舱：overview/content/learning/grading/trend/atRiskStudents/chapterTree/aiInsight
export const getCourseDashboard = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/teacher/courses/${courseId}/dashboard`) as Promise<ApiEnvelope<ApiData>>
// 完整章节树（含任务点）：List<{ id,title,content,orderIndex,duration,isPublished,parentId,taskCount,submittedCount,completionRate,taskPoints[],children[] }>
export const getChapterTree = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/teacher/courses/${courseId}/chapters/tree`) as Promise<ApiEnvelope<ApiData>>
// AI 智能建课大纲：POST 查询 topic(必填),category,level,chapterCount(默认6) → { success, outline:{title,description,chapters[]}, applicableCourseCategory }
export const generateOutline = (
  params: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.post('/teacher/courses/ai/generate-outline', null, { params }) as Promise<
    ApiEnvelope<ApiData>
  >
// 克隆课程（结构+章节，状态置草稿）：POST ?newName= → { newCourseId,newCourseName,clonedChapters }
export const cloneCourse = (
  courseId: number | string,
  newName: unknown,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/teacher/courses/${courseId}/clone`, null, { params: { newName } }) as Promise<
    ApiEnvelope<ApiData>
  >

// 课程教学班：GET /teacher/courses/{courseId}/classes
// 后端按 teaching_classes 聚合有效 APPROVED 选课，返回
// [{key,name,code,students,pending,schedule,status}]；不再依赖已退役的 classrooms。
export const getCourseClasses = async (courseId: number | string): Promise<ApiData[]> => {
  const res = await request.get(`/teacher/courses/${courseId}/classes`)
  const list = Array.isArray(res?.data) ? res.data : []
  return list.map((c: ApiData) => ({
    key: String(c.key ?? c.id ?? ''),
    name: c.name,
    code: c.code,
    students: c.students || 0,
    pending: c.pending || 0,
    schedule: c.schedule || '',
    status: c.status,
  }))
}

export default {
  createCourse,
  getMyCourses,
  getCourseDetail,
  updateCourse,
  deleteCourse,
  addChapter,
  updateChapter,
  deleteChapter,
  getMyCourseSummaries,
  getCourseDashboard,
  getChapterTree,
  generateOutline,
  cloneCourse,
  getCourseClasses,
}
