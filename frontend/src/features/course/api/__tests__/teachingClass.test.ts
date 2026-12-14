import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  generateTeachingClassInvite,
  getTeachingClassInvite,
  revokeTeachingClassInvite,
} from '@/features/course/api/teachingClass'

const mocks = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  delete: vi.fn(),
}))

vi.mock('@/shared/api/request', () => ({
  default: {
    get: mocks.get,
    post: mocks.post,
    patch: vi.fn(),
    delete: mocks.delete,
  },
}))

describe('teachingClass 邀请码 API 契约', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.get.mockResolvedValue({ code: 200, data: {} })
    mocks.post.mockResolvedValue({ code: 200, data: {} })
    mocks.delete.mockResolvedValue({ code: 200, data: null })
  })

  it('读取邀请码走 GET /teaching-classes/{id}/invite', async () => {
    await getTeachingClassInvite(30)
    expect(mocks.get).toHaveBeenCalledWith('/teaching-classes/30/invite')
  })

  it('生成邀请码默认 7 天，走 POST + days 查询参数', async () => {
    await generateTeachingClassInvite(30)
    expect(mocks.post).toHaveBeenCalledWith('/teaching-classes/30/invite', null, {
      params: { days: 7 },
    })
  })

  it('生成邀请码可指定有效期', async () => {
    await generateTeachingClassInvite(30, 14)
    expect(mocks.post).toHaveBeenCalledWith('/teaching-classes/30/invite', null, {
      params: { days: 14 },
    })
  })

  it('停用邀请码走 DELETE /teaching-classes/{id}/invite', async () => {
    await revokeTeachingClassInvite(30)
    expect(mocks.delete).toHaveBeenCalledWith('/teaching-classes/30/invite')
  })
})
