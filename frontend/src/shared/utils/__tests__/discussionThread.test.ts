import { describe, expect, it } from 'vitest'
import { buildDiscussionThread } from '../discussionThread'

interface Post {
  id: number
  parentId?: number | null
  floor?: number
  content?: string
  [key: string]: unknown
}

describe('buildDiscussionThread', () => {
  it('按 parentId 还原楼中楼，并保持楼层升序', () => {
    const posts: Post[] = [
      { id: 1, floor: 1, content: '楼主' },
      { id: 3, parentId: 1, floor: 3, content: '二级' },
      { id: 2, parentId: 1, floor: 2, content: '一级' },
      { id: 4, parentId: 2, floor: 4, content: '三级' },
    ]

    const rows = buildDiscussionThread(posts)

    expect(rows.map((row) => row.post.id)).toEqual([1, 2, 4, 3])
    expect(rows.map((row) => row.depth)).toEqual([0, 1, 2, 1])
    expect(rows[1].parentFloor).toBe(1)
    expect(rows[2].parentFloor).toBe(2)
  })

  it('父回复缺失时按顶层兜底，避免回复丢失', () => {
    const rows = buildDiscussionThread<Post>([
      { id: 1, floor: 1 },
      { id: 2, parentId: 99, floor: 2 },
    ])

    expect(rows.map((row) => [row.post.id, row.depth])).toEqual([
      [1, 0],
      [2, 0],
    ])
  })

  it('环引用不会死循环，且每个回复只展示一次', () => {
    const rows = buildDiscussionThread<Post>([
      { id: 1, parentId: 2, floor: 1 },
      { id: 2, parentId: 1, floor: 2 },
      { id: 3, floor: 3 },
      { id: 3, floor: 3 },
    ])

    expect(rows.map((row) => row.post.id)).toEqual([3, 1, 2])
    expect(new Set(rows.map((row) => row.post.id)).size).toBe(3)
  })

  it('parentId 为 0 或空按顶层处理', () => {
    const rows = buildDiscussionThread<Post>([
      { id: 1, parentId: 0, floor: 1 },
      { id: 2, parentId: null, floor: 2 },
    ])

    expect(rows.map((row) => row.depth)).toEqual([0, 0])
  })
})
