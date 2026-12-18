import request from '../../../shared/api/request'
import { type ApiEnvelope } from '@/shared/utils/response'

/** 干预发起后的再测证据摘要。 */
export interface InterventionRetest {
  interventionId: number
  studentId: number
  courseId: number
  practiceCount: number
  correctCount: number
  knowledgePointIds: number[]
  lastPracticedAt?: string | null
  hasEvidence: boolean
}

/** 学情干预记录（L1-11）。 */
export interface InterventionRecord {
  id: number
  courseId: number
  studentId: number
  studentName?: string
  studentNo?: string
  riskLevel: string
  riskScore?: number | null
  actionType: 'NOTICE' | 'MEETING' | 'PRACTICE' | string
  note?: string
  status: 'OPEN' | 'CLOSED' | string
  followUpAt?: string | null
  practiceQuestionIds?: number[]
  createdBy?: number
  closedAt?: string | null
  conclusion?: string
  createdAt?: string
  overdue?: boolean
  retest?: InterventionRetest | null
}

/** 干预加练题（学生端，不含答案）。 */
export interface InterventionPracticeQuestion {
  id: number
  type?: string
  content: string
  options?: string
  difficulty?: string
  score?: number | string | null
  knowledgePoints?: string
}

export interface CreateInterventionPayload {
  courseId: number | string
  studentId: number | string
  actionType: 'NOTICE' | 'MEETING' | 'PRACTICE'
  note?: string
  followUpAt?: string
}

/** 教师：课程干预列表。 */
export const getInterventions = (params: {
  courseId: number | string
  status?: string
  dueOnly?: boolean
}): Promise<ApiEnvelope<InterventionRecord[]>> =>
  request.get('/interventions', { params }) as Promise<ApiEnvelope<InterventionRecord[]>>

/** 教师：发起干预。 */
export const createIntervention = (
  payload: CreateInterventionPayload,
): Promise<ApiEnvelope<InterventionRecord>> =>
  request.post('/interventions', payload) as Promise<ApiEnvelope<InterventionRecord>>

/** 教师：关闭并填写复核结论。 */
export const closeIntervention = (
  id: number | string,
  conclusion: string,
): Promise<ApiEnvelope<InterventionRecord>> =>
  request.patch(`/interventions/${id}/close`, { conclusion }) as Promise<
    ApiEnvelope<InterventionRecord>
  >

/** 教师：读取干预发起后的学生再测证据摘要。 */
export const getInterventionRetest = (
  id: number | string,
): Promise<ApiEnvelope<InterventionRetest>> =>
  request.get(`/interventions/${id}/retest`) as Promise<ApiEnvelope<InterventionRetest>>

/** 学生：本人干预记录。 */
export const getMyInterventions = (
  courseId: number | string,
): Promise<ApiEnvelope<InterventionRecord[]>> =>
  request.get('/interventions/my', { params: { courseId } }) as Promise<
    ApiEnvelope<InterventionRecord[]>
  >

/** 学生：读取自己某条加练干预的题目。 */
export const getInterventionPractice = (
  id: number | string,
): Promise<ApiEnvelope<InterventionPracticeQuestion[]>> =>
  request.get(`/interventions/${id}/practice`) as Promise<
    ApiEnvelope<InterventionPracticeQuestion[]>
  >

export default {
  getInterventions,
  createIntervention,
  closeIntervention,
  getMyInterventions,
  getInterventionPractice,
  getInterventionRetest,
}
