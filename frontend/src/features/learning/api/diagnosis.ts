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

/** 学生本人或教师/管理员按 studentId 读取图谱诊断结果。 */
export const getDiagnosis = (
  courseId: number | string,
  studentId?: number | string | null,
): Promise<ApiEnvelope<DiagnosisResult>> =>
  request.get('/learning/diagnosis', {
    params: studentId ? { courseId, studentId } : { courseId },
  }) as Promise<ApiEnvelope<DiagnosisResult>>

export default { getDiagnosis }