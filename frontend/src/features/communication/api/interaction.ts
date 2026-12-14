import request from '../../../shared/api/request'
import { type ApiEnvelope, type ApiData } from '@/shared/utils/response'

// 课堂互动：签到 / 投票（InteractionController，前缀 /interaction，需教师/管理员权限）

/* ===== 签到 ===== */
// 发起签到 body: { courseId, title, duration?, type?, locationLatitude?, locationLongitude?, locationRadiusMeters? } → SignIn
export const createSignIn = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/interaction/sign-in', data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 publishSignIn：业务逻辑处理
 */
export const publishSignIn = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/interaction/sign-in/${id}/publish`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 closeSignIn：业务逻辑处理
 */
export const closeSignIn = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/interaction/sign-in/${id}/close`) as Promise<ApiEnvelope<ApiData>>
// 课程签到列表（教师）
export const getSignInList = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/sign-in/course/${courseId}`) as Promise<ApiEnvelope<ApiData>>
// 课程签到列表（学生，含本人签到状态）
export const getStudentSignIns = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/sign-in/course/${courseId}/student`) as Promise<ApiEnvelope<ApiData>>
/**
 * 学生查看签到详情：只返回展示字段，不暴露签到码/手势。
 */
export const getStudentSignInDetail = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/sign-in/${id}/detail`) as Promise<ApiEnvelope<ApiData>>
/**
 * 学生提交签到。LOCATION 类型需传经纬度，QR/CODE 类型需传签到码。
 */
export const signIn = (
  id: number | string,
  data: Record<string, unknown> = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/interaction/sign-in/${id}/sign`, data) as Promise<ApiEnvelope<ApiData>>
/**
 * 查询当前学生在某次签到中的记录。
 */
export const getMySignIn = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/sign-in/${id}/my`) as Promise<ApiEnvelope<ApiData>>
// 签到记录
export const getSignInRecords = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/sign-in/${id}/records`) as Promise<ApiEnvelope<ApiData>>
// 手动标记 body: { studentId, status }
export const markSignIn = (
  id: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/interaction/sign-in/${id}/manual`, data) as Promise<ApiEnvelope<ApiData>>

/* ===== 投票 ===== */
// 发起投票 body: { courseId, title, options(JSON 字符串), voteMode } → Vote
export const createVote = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/interaction/vote', data) as Promise<ApiEnvelope<ApiData>>
/** 发布投票，开始接受学生投票 */
export const publishVote = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/interaction/vote/${id}/publish`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 closeVote：业务逻辑处理
 */
export const closeVote = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/interaction/vote/${id}/close`) as Promise<ApiEnvelope<ApiData>>
// 课程投票列表
export const getVoteList = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/vote/course/${courseId}`) as Promise<ApiEnvelope<ApiData>>
// 投票详情
export const getVoteDetail = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/vote/${id}`) as Promise<ApiEnvelope<ApiData>>
// 投票结果
export const getVoteResult = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/vote/${id}/result`) as Promise<ApiEnvelope<ApiData>>
// 课程投票列表（学生，含本人选择）
export const getStudentVotes = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/vote/course/${courseId}/student`) as Promise<ApiEnvelope<ApiData>>
// 学生投票 body: { choice, textAnswer? }
export const castVote = (
  id: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/interaction/vote/${id}/vote`, data) as Promise<ApiEnvelope<ApiData>>

/* ===== 抢答 / 随机选人 ===== */
// 教师发起抢答 body: { courseId, question } → Rush
export const createRush = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/interaction/rush', data) as Promise<ApiEnvelope<ApiData>>
// 教师查看课程抢答列表
export const getRushList = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/rush/course/${courseId}`) as Promise<ApiEnvelope<ApiData>>
// 学生查看课程抢答列表
export const getStudentRushes = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/rush/course/${courseId}/student`) as Promise<ApiEnvelope<ApiData>>
// 学生抢答
export const buzzRush = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/interaction/rush/${id}/buzz`) as Promise<ApiEnvelope<ApiData>>
// 教师结束抢答
export const closeRush = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/interaction/rush/${id}/close`) as Promise<ApiEnvelope<ApiData>>
// 教师随机选人
export const pickRandomStudent = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/interaction/random-student?courseId=${encodeURIComponent(courseId)}`) as Promise<
    ApiEnvelope<ApiData>
  >

/* ===== 随堂练习（L1-05） ===== */

export interface ClassroomQuizQuestion {
  id: number
  type: string
  content: string
  options: string[]
  score: number
  difficulty?: string
  studentAnswer?: string
  correct?: boolean
  correctAnswer?: string
  explanation?: string
}

export interface ClassroomQuizActivity {
  id: number
  courseId: number
  title: string
  status: 'OPEN' | 'CLOSED'
  questionCount: number
  timeLimitSeconds: number
  startedAt: string
  closedAt?: string
  submittedCount?: number
  totalCount?: number
  averageScore?: number
}

export interface StudentClassroomQuiz extends ClassroomQuizActivity {
  submitted: boolean
  accepting: boolean
  myScore?: number
  myFullScore?: number
  myCorrectCount?: number
  questions: ClassroomQuizQuestion[]
}

export interface ClassroomQuizResult {
  activityId: number
  score: number
  fullScore: number
  percentage: number
  correctCount: number
  questionCount: number
  questions: ClassroomQuizQuestion[]
}

export interface ClassroomQuizDistribution {
  activityId: number
  title: string
  status: string
  submittedCount: number
  totalCount: number
  notSubmittedCount: number
  averageScore?: number
  averagePercentage?: number
  buckets: Array<{ label: string; count: number }>
  questions: Array<{
    id: number
    content: string
    answeredCount: number
    correctCount: number
    correctRate: number
  }>
}

/** 教师发起随堂练习 body: { courseId, title, questionIds, timeLimitSeconds? } */
export const createQuiz = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/interaction/quiz', data) as Promise<ApiEnvelope<ApiData>>
/** 教师查看课程随堂练习列表 */
export const getQuizList = (
  courseId: number | string,
): Promise<ApiEnvelope<ClassroomQuizActivity[]>> =>
  request.get(`/interaction/quiz/course/${courseId}`) as Promise<
    ApiEnvelope<ClassroomQuizActivity[]>
  >
/** 教师结束随堂练习 */
export const closeQuiz = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/interaction/quiz/${id}/close`) as Promise<ApiEnvelope<ApiData>>
/** 教师查看关闭后的分布 */
export const getQuizDistribution = (
  id: number | string,
): Promise<ApiEnvelope<ClassroomQuizDistribution>> =>
  request.get(`/interaction/quiz/${id}/distribution`) as Promise<
    ApiEnvelope<ClassroomQuizDistribution>
  >
/** 学生查看本课程随堂练习 */
export const getStudentQuizzes = (
  courseId: number | string,
): Promise<ApiEnvelope<StudentClassroomQuiz[]>> =>
  request.get(`/interaction/quiz/course/${courseId}/student`) as Promise<
    ApiEnvelope<StudentClassroomQuiz[]>
  >
/** 学生提交答案 body: { answers: {questionId: answer}, timeSpent } */
export const submitQuiz = (
  id: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ClassroomQuizResult>> =>
  request.post(`/interaction/quiz/${id}/submit`, data) as Promise<ApiEnvelope<ClassroomQuizResult>>

/**
 * 默认导出对象：模块/组件配置与导出内容
 */
export default {
  createSignIn,
  publishSignIn,
  closeSignIn,
  getSignInList,
  getStudentSignIns,
  getStudentSignInDetail,
  signIn,
  getMySignIn,
  getSignInRecords,
  markSignIn,
  createVote,
  publishVote,
  closeVote,
  getVoteList,
  getVoteDetail,
  getVoteResult,
  getStudentVotes,
  castVote,
  createRush,
  getRushList,
  getStudentRushes,
  buzzRush,
  closeRush,
  pickRandomStudent,
  createQuiz,
  getQuizList,
  closeQuiz,
  getQuizDistribution,
  getStudentQuizzes,
  submitQuiz,
}
