import request from '../../../shared/api/request'
import type { ApiEnvelope } from '@/shared/utils/response'

/** 自评/互评配置（默认关闭；权重合计 ≤100）。 */
export interface PeerReviewConfig {
  taskId: number
  enabled: boolean
  selfWeight: number
  peerWeight: number
  teacherWeight: number
  reviewerCount: number
  anonymous: boolean
}

export interface PeerReviewCriterion {
  name: string
  maxScore: number
  description?: string
}

export interface PeerReviewFlag {
  flagType: string
  detail?: string
}

export interface PeerReviewAssignment {
  id: number
  taskId: number
  submissionId: number
  isSelf: boolean
  status: 'PENDING' | 'SUBMITTED' | 'VOIDED'
  score?: number
  comment?: string
  timeSpentSeconds?: number
  submittedAt?: string
  content?: string
  fileUrls?: string[]
  maxScore?: number
  rubric?: PeerReviewCriterion[]
  flags?: PeerReviewFlag[]
  canSubmit?: boolean
  reviewerName?: string
  submitterName?: string
}

export interface PeerReviewSummaryItem {
  submissionId: number
  studentName?: string
  teacherScore?: number
  selfScore?: number
  peerScore?: number
  selfParticipation?: number
  peerParticipation?: number
  weightedScore?: number
  flagCount?: number
}

export interface PeerReviewSummary {
  taskId: number
  enabled: boolean
  selfWeight: number
  peerWeight: number
  teacherWeight: number
  totalAssignments: number
  submittedAssignments: number
  pendingAssignments: number
  voidedAssignments: number
  flaggedAssignments: number
  participationRate: number
  items: PeerReviewSummaryItem[]
}

const base = (taskId: number) => `/tasks/${taskId}/peer-review`

export const getPeerReviewConfig = (taskId: number): Promise<ApiEnvelope<PeerReviewConfig>> =>
  request.get(`${base(taskId)}/config`) as Promise<ApiEnvelope<PeerReviewConfig>>

export const savePeerReviewConfig = (
  taskId: number,
  payload: Pick<PeerReviewConfig, 'enabled' | 'selfWeight' | 'peerWeight' | 'reviewerCount'>,
): Promise<ApiEnvelope<PeerReviewConfig>> =>
  request.put(`${base(taskId)}/config`, payload) as Promise<ApiEnvelope<PeerReviewConfig>>

/** 截止后分配；返回本次新建的分派条数。 */
export const generatePeerReview = (taskId: number): Promise<ApiEnvelope<number>> =>
  request.post(`${base(taskId)}/generate`) as Promise<ApiEnvelope<number>>

/** 清空配置与全部分派；已有学生提交评价时后端拒绝。 */
export const clearPeerReview = (taskId: number): Promise<ApiEnvelope<number>> =>
  request.delete(base(taskId)) as Promise<ApiEnvelope<number>>

export const listPeerReviewAssignments = (
  taskId: number,
  status?: string,
): Promise<ApiEnvelope<PeerReviewAssignment[]>> =>
  request.get(`${base(taskId)}/assignments`, {
    params: status ? { status } : undefined,
  }) as Promise<ApiEnvelope<PeerReviewAssignment[]>>

export const listMyPeerReviews = (taskId: number): Promise<ApiEnvelope<PeerReviewAssignment[]>> =>
  request.get(`${base(taskId)}/my`) as Promise<ApiEnvelope<PeerReviewAssignment[]>>

export const submitPeerReview = (
  taskId: number,
  assignmentId: number,
  payload: { score: number; comment: string; timeSpentSeconds: number },
): Promise<ApiEnvelope<PeerReviewAssignment>> =>
  request.post(`${base(taskId)}/assignments/${assignmentId}/submit`, payload) as Promise<
    ApiEnvelope<PeerReviewAssignment>
  >

export const voidPeerReviewAssignment = (
  taskId: number,
  assignmentId: number,
  reason: string,
): Promise<ApiEnvelope<null>> =>
  request.post(`${base(taskId)}/assignments/${assignmentId}/void`, null, {
    params: { reason },
  }) as Promise<ApiEnvelope<null>>

export const getPeerReviewSummary = (taskId: number): Promise<ApiEnvelope<PeerReviewSummary>> =>
  request.get(`${base(taskId)}/summary`) as Promise<ApiEnvelope<PeerReviewSummary>>

export const listPeerReviewFlags = (taskId: number): Promise<ApiEnvelope<PeerReviewFlag[]>> =>
  request.get(`${base(taskId)}/flags`) as Promise<ApiEnvelope<PeerReviewFlag[]>>

export default {
  getPeerReviewConfig,
  savePeerReviewConfig,
  generatePeerReview,
  clearPeerReview,
  listPeerReviewAssignments,
  listMyPeerReviews,
  submitPeerReview,
  voidPeerReviewAssignment,
  getPeerReviewSummary,
  listPeerReviewFlags,
}
