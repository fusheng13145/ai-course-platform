import { describe, expect, it, vi } from 'vitest'

const requestMocks = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  delete: vi.fn(),
}))

vi.mock('@/api/request', () => ({ default: requestMocks }))

import discussionApi, {
  deleteTopic,
  getTopics,
  markEssence,
  normalizeDiscussionPost,
  normalizeDiscussionTopic,
  replyTopic,
} from '@/api/discussion'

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
})
