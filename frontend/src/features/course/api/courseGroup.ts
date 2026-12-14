import request from '../../../shared/api/request'
import type { ApiData, ApiEnvelope } from '@/shared/utils/response'

export interface GroupMember {
  studentId: number
  name: string
  studentNo: string
  username?: string
}

export interface CourseGroup {
  id: number
  courseId: number
  name: string
  sortOrder: number
  memberCount: number
  members: GroupMember[]
  createdAt?: string
}

export interface GroupCandidate extends GroupMember {
  groupId?: number | null
}

export interface GroupBoard {
  groups: CourseGroup[]
  candidates: GroupCandidate[]
  ungroupedCount: number
}

/** 教师分组看板：分组、成员、未分组学生 */
export const getGroupBoard = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/courses/${courseId}/groups/board`) as Promise<ApiEnvelope<ApiData>>

/** 学生查看自己所在组；未分组返回 null */
export const getMyGroup = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/courses/${courseId}/groups/mine`) as Promise<ApiEnvelope<ApiData>>

/** 新建分组 */
export const createGroup = (
  courseId: number | string,
  name: string,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/courses/${courseId}/groups`, { name }) as Promise<ApiEnvelope<ApiData>>

/** 重命名分组 */
export const renameGroup = (
  courseId: number | string,
  groupId: number,
  name: string,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/courses/${courseId}/groups/${groupId}`, { name }) as Promise<ApiEnvelope<ApiData>>

/** 删除分组 */
export const deleteGroup = (
  courseId: number | string,
  groupId: number,
): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/courses/${courseId}/groups/${groupId}`) as Promise<ApiEnvelope<ApiData>>

/** 全量替换组员 */
export const setGroupMembers = (
  courseId: number | string,
  groupId: number,
  studentIds: number[],
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/courses/${courseId}/groups/${groupId}/members`, {
    studentIds,
  }) as Promise<ApiEnvelope<ApiData>>

/** 一键随机分组：只分配未分组学生 */
export const autoAssignGroups = (
  courseId: number | string,
  groupCount: number,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/courses/${courseId}/groups/auto`, { groupCount }) as Promise<ApiEnvelope<ApiData>>
