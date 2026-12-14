import request from '../../../shared/api/request'
import { type ApiEnvelope, type ApiData } from '@/shared/utils/response'

// 课程讨论（DiscussionController，前缀 /discussion）

export interface DiscussionTopicQuery {
  keyword?: string
  chapterId?: number | string
  essence?: boolean | string
  /** ALL/MINE/PARTICIPATED/TEACHER；MINE=我发起，PARTICIPATED=我发起或回复过，TEACHER=教师与管理员发起 */
  scope?: 'ALL' | 'MINE' | 'PARTICIPATED' | 'TEACHER' | string
  /** LATEST=最新回复在前（缺省）；HOT=按回复数 / 浏览数 / 最后回复排序；UNREPLIED=只看无人回复 */
  sort?: 'LATEST' | 'HOT' | 'UNREPLIED' | string
  type?: string
  page?: number
  size?: number
}

export interface CreateDiscussionTopicPayload {
  courseId: number | string
  chapterId?: number | string
  /** NORMAL=讨论，QA=问答；缺省为讨论 */
  type?: 'NORMAL' | 'QA' | string
  title: string
  content: string
  /** 匿名发言：对课程教师 / 管理员以外的读者隐藏姓名 */
  anonymous?: boolean
}

export interface ReplyDiscussionTopicPayload {
  content: string
  parentId?: number | string | null
  mentionUserIds?: Array<number | string>
}

export interface DiscussionLikeResult {
  likeCount: number
  liked: boolean
}

function roleLabel(role?: string): string | null {
  switch (role?.toUpperCase()) {
    case 'TEACHER':
      return '教师'
    case 'STUDENT':
      return '同学'
    case 'ADMIN':
      return '管理员'
    default:
      return null
  }
}

/** 将后端实体字段映射为讨论组件共享的展示字段。 */
export function normalizeDiscussionTopic(topic: DiscussionTopic): DiscussionTopic {
  const anonymous = topic.anonymous === true
  const creatorName = String(topic.creatorName ?? '').trim()
  const legacyName = String(topic.authorName ?? '').trim()
  const viewCount = Number(topic.viewCount ?? 0)
  return {
    ...topic,
    anonymous,
    authorId: topic.authorId ?? topic.creatorId,
    // 匿名话题的姓名由服务端决定可见性：作者本人与课程教师拿到真名，其他读者拿到「匿名用户」
    authorName: anonymous
      ? creatorName || '匿名用户'
      : legacyName || creatorName || roleLabel(topic.creatorRole) || '匿名用户',
    // 非数字（NaN）不能流进模板：页面会画出一个 "NaN"
    viewCount: Number.isFinite(viewCount) ? viewCount : 0,
    pinned: topic.pinned ?? topic.isPinned ?? false,
    closed: topic.closed ?? topic.status === 'CLOSED',
    essence: topic.essence ?? topic.isEssence ?? false,
    postCount: topic.postCount ?? topic.replyCount ?? 0,
  }
}

/** 归一化回复点赞数与作者姓名（服务端已带 authorName；旧数据回退到角色名）。 */
export function normalizeDiscussionPost(post: DiscussionPost): DiscussionPost {
  return {
    ...post,
    authorName: post.authorName?.trim() || roleLabel(post.authorRole) || '匿名',
    likes: post.likes ?? post.likeCount ?? 0,
    likeCount: post.likeCount ?? post.likes ?? 0,
  }
}

// 发布话题 body: { courseId, chapterId?, title, content } → DiscussionTopic
export const createTopic = (data: CreateDiscussionTopicPayload): Promise<ApiEnvelope<ApiData>> =>
  request.post('/discussion/topic', data) as Promise<ApiEnvelope<ApiData>>
// 话题列表（含 chapterId/keyword 可选查询）
export const getTopics = (
  courseId: number | string,
  params: DiscussionTopicQuery = {},
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/discussion/topic/course/${courseId}`, { params }) as Promise<ApiEnvelope<ApiData>>
// 话题详情 → Map（getTopicDetail，含帖子列表）
export const getTopicDetail = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/discussion/topic/${id}`) as Promise<ApiEnvelope<ApiData>>
// 回复 body: DiscussionPost
export const replyTopic = (
  id: number | string,
  data: ReplyDiscussionTopicPayload,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/discussion/topic/${id}/reply`, data) as Promise<ApiEnvelope<ApiData>>
// 点赞帖子
export const likePost = (postId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/discussion/post/${postId}/like`) as Promise<ApiEnvelope<ApiData>>
// 关闭话题
export const closeTopic = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/discussion/topic/${id}/close`) as Promise<ApiEnvelope<ApiData>>
// 重新打开已关闭的话题（独立端点，不再借用关闭接口）
export const reopenTopic = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/discussion/topic/${id}/reopen`) as Promise<ApiEnvelope<ApiData>>
// 置顶/取消 body 放查询 ?pinned=true|false
export const pinTopic = (id: number | string, pinned: boolean): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/discussion/topic/${id}/pin`, null, { params: { pinned } }) as Promise<
    ApiEnvelope<ApiData>
  >
// 精华/取消精华：仅课程教师或管理员
export const markEssence = (id: number | string, essence: boolean): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/discussion/topic/${id}/essence`, null, { params: { essence } }) as Promise<
    ApiEnvelope<ApiData>
  >
// 删除整个话题（作者/课程教师/管理员）
export const deleteTopic = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/discussion/${id}`) as Promise<ApiEnvelope<ApiData>>
// 删除帖子
export const deletePost = (postId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/discussion/post/${postId}`) as Promise<ApiEnvelope<ApiData>>

// 举报回复：进入管理员待审队列
export const reportPost = (
  postId: number | string,
  reason?: string,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/discussion/post/${postId}/report`, { reason }) as Promise<ApiEnvelope<ApiData>>

/** 教师给讨论回复评分（0-100，仅课程教师/管理员）。 */
export const scorePost = (
  postId: number | string,
  score: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/discussion/post/${postId}/score`, { score }) as Promise<ApiEnvelope<ApiData>>

/** 课程讨论统计（教师/管理员）。 */
export interface CourseDiscussionStats {
  courseId?: number | string
  topicCount?: number
  postCount?: number
  participantCount?: number
  unrepliedTopicCount?: number
  scoredPostCount?: number
  averageScore?: number | string | null
}

export const getCourseStats = (
  courseId: number | string,
): Promise<ApiEnvelope<CourseDiscussionStats>> =>
  request.get(`/discussion/course/${courseId}/stats`) as Promise<ApiEnvelope<CourseDiscussionStats>>

/** 成绩方案里的讨论维度（只含 source=discussion_* 的构成项）。 */
export interface DiscussionGradeComponent {
  key?: string
  name?: string
  weight?: number
  score?: number | string | null
  contribution?: number | string
  graded?: boolean
  source?: string
}

/** 学生本人讨论得分：参与分/质量分与成绩方案构成。 */
export interface MyDiscussionStats {
  courseId?: number | string
  topicCount?: number
  participatedTopicCount?: number
  participationScore?: number | string | null
  postCount?: number
  scoredPostCount?: number
  qualityScore?: number | string | null
  gradeComponents?: DiscussionGradeComponent[] | null
}

export const getMyStats = (courseId: number | string): Promise<ApiEnvelope<MyDiscussionStats>> =>
  request.get(`/discussion/course/${courseId}/my-stats`) as Promise<ApiEnvelope<MyDiscussionStats>>

/**
 * 默认导出对象：模块/组件配置与导出内容
 */
export default {
  createTopic,
  getTopics,
  getTopicDetail,
  replyTopic,
  likePost,
  closeTopic,
  reopenTopic,
  pinTopic,
  markEssence,
  deleteTopic,
  deletePost,
  reportPost,
  scorePost,
  getCourseStats,
  getMyStats,
  // normalize 助手同为模块对外接口：默认导出须与具名导出保持一致
  // （passthrough.test.ts 的「默认导出完整性」用例钉住该口径）。
  normalizeDiscussionTopic,
  normalizeDiscussionPost,
}
