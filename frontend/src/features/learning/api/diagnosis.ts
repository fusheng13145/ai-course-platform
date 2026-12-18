import request from '../../../shared/api/request'
import { type ApiEnvelope } from '@/shared/utils/response'

export interface DiagnosisEvidenceRef {
  type: string
  id?: number
  questionId?: number
  scoreRatio?: number | string | null
  wrongAnswer?: string
  recordedAt?: string | null
}

export interface DiagnosisErrorCause {
  code: string
  label: string
  source?: string
  confidence?: string
  evidenceRefs?: DiagnosisEvidenceRef[]
}

export interface DiagnosisPrerequisite {
  knowledgePointId: number
  name: string
  score?: number | string | null
  depth?: number
  relation?: string
  status?: string
}

export interface DiagnosisAction {
  action: string
  targetId?: number | null
  reason?: string
  estimatedMinutes?: number | null
}

export interface DiagnosisItem {
  knowledgePointId: number
  name: string
  pointType?: string
  importance?: number | null
  status: 'WEAK' | 'PROFICIENT' | 'UNASSESSED' | string
  confidence?: string
  mastery?: {
    score?: number | string | null
    level?: string
    answered?: boolean
    answeredQuestions?: number
    correctQuestions?: number
    wrongQuestions?: number
    note?: string
  }
  evidenceRefs?: DiagnosisEvidenceRef[]
  errorCauses?: DiagnosisErrorCause[]
  prerequisitePath?: DiagnosisPrerequisite[]
  recommendedActions?: DiagnosisAction[]
}

export interface DiagnosisResult {
  studentId: number
  courseId: number
  generatedAt?: string
  overallStatus: 'EVALUATED' | 'PARTIAL' | 'INSUFFICIENT_EVIDENCE' | string
  limitations?: string[]
  knowledgePoints?: DiagnosisItem[]
}

export interface NextBestAction {
  rank: number
  actionKey: string
  actionType: 'REVIEW_RESOURCE' | 'PRACTICE' | 'OVERDUE_TASK' | 'CONSOLIDATION' | string
  priorityBand: string
  targetId?: number | null
  targetName?: string
  knowledgePointId?: number | null
  reason?: string
  evidenceRefs?: DiagnosisEvidenceRef[]
  estimatedMinutes?: number | null
  completionRule?: string
}

export interface RecommendationSummary {
  courseId: number
  hasEvents: boolean
  viewCount: number
  clickCount: number
  completionCount: number
  completionRate?: number | string | null
  masteryBefore?: number | string | null
  masteryAfter?: number | string | null
  masteryDelta?: number | string | null
  note?: string
}

export const getNextBestActions = (
  courseId: number | string,
): Promise<ApiEnvelope<NextBestAction[]>> =>
  request.get('/learning/next-best-actions', {
    params: { courseId },
  }) as Promise<ApiEnvelope<NextBestAction[]>>

export const recordRecommendationEvent = (payload: {
  courseId: number | string
  actionKey: string
  actionType?: string
  targetId?: number | null
  eventType: 'VIEW' | 'CLICK' | 'COMPLETE'
}): Promise<ApiEnvelope<RecommendationSummary>> =>
  request.post('/learning/next-best-actions/events', payload) as Promise<
    ApiEnvelope<RecommendationSummary>
  >

export const getRecommendationSummary = (
  courseId: number | string,
): Promise<ApiEnvelope<RecommendationSummary>> =>
  request.get('/learning/next-best-actions/summary', {
    params: { courseId },
  }) as Promise<ApiEnvelope<RecommendationSummary>>

/** 学生本人或教师/管理员按 studentId 读取图谱诊断结果。 */
export const getDiagnosis = (
  courseId: number | string,
  studentId?: number | string | null,
): Promise<ApiEnvelope<DiagnosisResult>> =>
  request.get('/learning/diagnosis', {
    params: studentId ? { courseId, studentId } : { courseId },
  }) as Promise<ApiEnvelope<DiagnosisResult>>

export interface ClassWeakPoint {
  knowledgePointId: number
  name: string
  weakStudentCount: number
  weakRatio?: number | string | null
  avgMastery?: number | string | null
  commonCauses?: { label: string; count: number }[]
  sampleStudents?: { studentId: number; mastery?: number | string | null }[]
  suggestedIntervention?: string
}

export interface ClassWeakSummary {
  courseId: number
  approvedStudentCount: number
  evaluatedStudentCount: number
  weakPoints?: ClassWeakPoint[]
  limitations?: string[]
}

export const getClassWeakPoints = (
  courseId: number | string,
): Promise<ApiEnvelope<ClassWeakSummary>> =>
  request.get('/learning/next-best-actions/class', {
    params: { courseId },
  }) as Promise<ApiEnvelope<ClassWeakSummary>>

export default {
  getDiagnosis,
  getNextBestActions,
  recordRecommendationEvent,
  getRecommendationSummary,
  getClassWeakPoints,
}
