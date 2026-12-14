import { describe, expect, it, vi } from 'vitest'

const requestMocks = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  delete: vi.fn(),
}))

vi.mock('@/shared/api/request', () => ({ default: requestMocks }))

import discussionApi, {
  createTopic,
  deleteTopic,
  getCourseStats,
  getMyStats,
  getTopics,
  markEssence,
  normalizeDiscussionPost,
  normalizeDiscussionTopic,
  reopenTopic,
  replyTopic,
  scorePost,
} from '@/features/communication/api/discussion'

describe('discussion API response normalization', () => {
  it('maps backend topic fields to the shared discussion view model', () => {
    const topic = normalizeDiscussionTopic({
      id: 28,
      courseId: 4007,
      title: 'TCP 握手',
      content: '三次握手的作用是什么？',
      creatorId: 12,
      creatorRole: 'TEACHER',
      status: 'OPEN',
      isPinned: true,
      isEssence: true,
      replyCount: 4,
    })

    expect(topic).toMatchObject({
      authorId: 12,
      authorName: '教师',
      pinned: true,
      closed: false,
      postCount: 4,
      isEssence: true,
      essence: true,
    })
  })

  it('maps backend reply fields without losing zero counts or mention data', () => {
    const post = normalizeDiscussionPost({
      id: 91,
      topicId: 28,
      authorId: 33,
      authorRole: 'STUDENT',
      content: '用于同步双方的初始序号。',
      likeCount: 0,
      mentions: '12,15',
    })

    expect(post).toMatchObject({
      authorName: '同学',
      likes: 0,
      likeCount: 0,
      mentions: '12,15',
    })
  })

  it('preserves an explicit author name and recognizes closed topics', () => {
    const topic = normalizeDiscussionTopic({
      id: 29,
      title: '已结束话题',
      content: '内容',
      authorName: '李老师',
      status: 'CLOSED',
      isPinned: false,
    })

    expect(topic.authorName).toBe('李老师')
    expect(topic.closed).toBe(true)
    expect(topic.pinned).toBe(false)
  })

  it('话题列表透传关键词、精华与“我参与”范围', async () => {
    requestMocks.get.mockResolvedValue({ code: 200, data: { records: [] } })
    await getTopics(4007, {
      keyword: '握手',
      scope: 'PARTICIPATED',
      essence: true,
      page: 1,
      size: 20,
    })
    expect(requestMocks.get).toHaveBeenCalledWith('/discussion/topic/course/4007', {
      params: { keyword: '握手', scope: 'PARTICIPATED', essence: true, page: 1, size: 20 },
    })
  })

  it('回复透传父楼层与 @提及用户', async () => {
    requestMocks.post.mockResolvedValue({ code: 200, data: { id: 92 } })
    await replyTopic(28, { content: '补充一句', parentId: 91, mentionUserIds: [12, 15] })
    expect(requestMocks.post).toHaveBeenCalledWith('/discussion/topic/28/reply', {
      content: '补充一句',
      parentId: 91,
      mentionUserIds: [12, 15],
    })
  })

  it('精华与删除话题走对应端点', async () => {
    requestMocks.post.mockResolvedValue({ code: 200 })
    requestMocks.delete.mockResolvedValue({ code: 200 })
    await markEssence(28, true)
    await deleteTopic(28)
    expect(requestMocks.post).toHaveBeenCalledWith('/discussion/topic/28/essence', null, {
      params: { essence: true },
    })
    expect(requestMocks.delete).toHaveBeenCalledWith('/discussion/28')
    expect(discussionApi.markEssence).toBe(markEssence)
    expect(discussionApi.deleteTopic).toBe(deleteTopic)
  })

  it('重新打开走独立端点，不再借用关闭接口', async () => {
    requestMocks.post.mockClear()
    requestMocks.post.mockResolvedValue({ code: 200 })
    await reopenTopic(28)
    expect(requestMocks.post).toHaveBeenCalledTimes(1)
    expect(requestMocks.post).toHaveBeenCalledWith('/discussion/topic/28/reopen')
    expect(discussionApi.reopenTopic).toBe(reopenTopic)
  })

  it('发话题带上类型、所属章节与匿名标记；未勾选匿名时不带该字段', async () => {
    requestMocks.post.mockClear()
    requestMocks.post.mockResolvedValue({ code: 200 })
    await createTopic({
      courseId: 4007,
      chapterId: 7,
      type: 'QA',
      title: '求解',
      content: '为什么需要三次握手？',
      anonymous: true,
    })
    expect(requestMocks.post).toHaveBeenCalledWith('/discussion/topic', {
      courseId: 4007,
      chapterId: 7,
      type: 'QA',
      title: '求解',
      content: '为什么需要三次握手？',
      anonymous: true,
    })
  })

  it('话题列表透传教师范围、最热排序、问答类型与章节', async () => {
    requestMocks.get.mockClear()
    requestMocks.get.mockResolvedValue({ code: 200, data: { records: [] } })
    await getTopics(4007, { scope: 'TEACHER', sort: 'HOT', type: 'QA', chapterId: 7 })
    expect(requestMocks.get).toHaveBeenCalledWith('/discussion/topic/course/4007', {
      params: { scope: 'TEACHER', sort: 'HOT', type: 'QA', chapterId: 7 },
    })
  })

  /** 归一化只读它关心的字段；样本只列这些字段，其余由断言补齐 */
  const topicOf = (patch: Record<string, unknown>) =>
    normalizeDiscussionTopic({
      id: 1,
      title: '话题',
      content: '正文',
      status: 'OPEN',
      ...patch,
    } as unknown as DiscussionTopic)

  it('匿名话题：姓名只认服务端下发的 creatorName，缺失即「匿名用户」，不拿旧字段或角色名顶替', () => {
    const visible = topicOf({ anonymous: true, creatorName: ' 张三 ', creatorRole: 'STUDENT' })
    expect(visible.anonymous).toBe(true)
    expect(visible.authorName).toBe('张三')

    // 服务端对无权看真名的读者不下发 creatorName：此时即便带着旧 authorName 也不得显示
    const hidden = topicOf({
      anonymous: true,
      authorName: '不该出现的旧名',
      creatorRole: 'STUDENT',
    })
    expect(hidden.anonymous).toBe(true)
    expect(hidden.authorName).toBe('匿名用户')
  })

  it('实名话题：旧 authorName 优先，其次 creatorName，再退回角色名', () => {
    expect(topicOf({ authorName: '李老师', creatorName: '王老师' }).authorName).toBe('李老师')
    expect(topicOf({ creatorName: '王老师', creatorRole: 'ADMIN' }).authorName).toBe('王老师')
    expect(topicOf({ creatorRole: 'ADMIN' }).authorName).toBe('管理员')
    // 角色不认识且没有任何姓名字段：不显示 undefined
    expect(topicOf({ creatorRole: 'GHOST' }).authorName).toBe('匿名用户')
  })

  it('浏览数按数字归一：数字串照收，缺省与非数字都回落为 0（NaN 不进模板）', () => {
    expect(topicOf({ viewCount: '12' }).viewCount).toBe(12)
    expect(topicOf({ viewCount: 12.0 }).viewCount).toBe(12)
    expect(topicOf({}).viewCount).toBe(0)
    expect(topicOf({ viewCount: 'abc' }).viewCount).toBe(0)
  })

  it('讨论评分 → POST /discussion/post/{id}/score，分数放 body', async () => {
    requestMocks.post.mockResolvedValue({ code: 200, message: 'ok', data: { score: 88 } })
    await scorePost(91, 88)
    expect(requestMocks.post).toHaveBeenCalledWith('/discussion/post/91/score', { score: 88 })
  })

  it('讨论统计 → GET /discussion/course/{id}/stats', async () => {
    requestMocks.get.mockResolvedValue({ code: 200, message: 'ok', data: { topicCount: 3 } })
    const res = await getCourseStats(4007)
    expect(requestMocks.get).toHaveBeenCalledWith('/discussion/course/4007/stats')
    expect(res.data.topicCount).toBe(3)
  })

  it('学生本人讨论得分 → GET /discussion/course/{id}/my-stats', async () => {
    requestMocks.get.mockResolvedValue({
      code: 200,
      message: 'ok',
      data: { participationScore: 66.67, qualityScore: 85, gradeComponents: [] },
    })
    const res = await getMyStats(4007)
    expect(requestMocks.get).toHaveBeenCalledWith('/discussion/course/4007/my-stats')
    expect(res.data.participationScore).toBe(66.67)
    expect(discussionApi.getMyStats).toBe(getMyStats)
  })
})
