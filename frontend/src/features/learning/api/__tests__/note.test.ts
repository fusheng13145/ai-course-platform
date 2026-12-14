import { describe, expect, it, vi, beforeEach } from 'vitest'
import * as noteApi from '@/features/learning/api/note'

/**
 * 笔记 API 契约（NoteController，前缀 /notes；笔记只属于本人）。
 * 章节学习页右栏「笔记」全靠这组接口：列表按课程 / 章节 / 任务点过滤，收藏是独立的 PATCH。
 */

const mocks = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  put: vi.fn(),
  delete: vi.fn(),
  patch: vi.fn(),
}))

vi.mock('@/shared/api/request', () => ({ default: mocks }))

const spyOf = {
  get: mocks.get,
  post: mocks.post,
  put: mocks.put,
  delete: mocks.delete,
  patch: mocks.patch,
}

const PAYLOAD = {
  courseId: 4007,
  chapterId: 7,
  itemId: 9,
  title: '三次握手',
  content: 'SYN → SYN+ACK → ACK',
}

/** [导出名, 方法, 期望 URL, 调用实参, 期望传给 request 的完整实参] */
const CONTRACT: Array<[keyof typeof noteApi, keyof typeof spyOf, string, unknown[], unknown[]]> = [
  [
    'getNotes',
    'get',
    '/notes',
    [{ courseId: 4007, chapterId: 7, itemId: 9 }],
    [{ params: { courseId: 4007, chapterId: 7, itemId: 9 } }],
  ],
  ['getNote', 'get', '/notes/5', [5], []],
  ['createNote', 'post', '/notes', [PAYLOAD], [PAYLOAD]],
  ['updateNote', 'put', '/notes/5', [5, PAYLOAD], [PAYLOAD]],
  ['deleteNote', 'delete', '/notes/5', [5], []],
  ['setNoteFavorite', 'patch', '/notes/5/favorite', [5, true], [{ favorite: true }]],
]

describe('note 契约（方法 / URL / 载荷）', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    for (const spy of Object.values(spyOf)) spy.mockResolvedValue({ code: 200, data: {} })
  })

  it('契约表覆盖了全部具名导出', () => {
    const named = Object.keys(noteApi).filter((key) => key !== 'default')
    expect(named.sort()).toEqual(CONTRACT.map(([name]) => String(name)).sort())
  })

  for (const [name, method, url, callArgs, requestArgs] of CONTRACT) {
    it(`${String(name)} 走 ${method.toUpperCase()} ${url}`, async () => {
      const fn = (noteApi as unknown as Record<string, Function>)[name as string]
      expect(typeof fn).toBe('function')

      await fn(...callArgs)

      expect(spyOf[method]).toHaveBeenCalledTimes(1)
      expect(spyOf[method]).toHaveBeenCalledWith(url, ...requestArgs)
    })
  }

  it('列表不带条件时不传 params（取本人全部笔记）', async () => {
    await noteApi.getNotes()
    expect(mocks.get).toHaveBeenCalledWith('/notes', { params: {} })
  })

  it('收藏是独立的 PATCH，取消收藏显式传 false', async () => {
    await noteApi.setNoteFavorite(5, false)
    expect(mocks.patch).toHaveBeenCalledWith('/notes/5/favorite', { favorite: false })
  })

  it('关键词与收藏筛选原样进 query，关键字不做转义或截断', async () => {
    await noteApi.getNotes({ courseId: 4007, favorite: true, keyword: '拥塞控制 & 流量' })
    expect(mocks.get).toHaveBeenCalledWith('/notes', {
      params: { courseId: 4007, favorite: true, keyword: '拥塞控制 & 流量' },
    })
  })
})

describe('note 模块导出完整性', () => {
  it('默认导出与具名导出逐项相同', () => {
    const named = Object.keys(noteApi).filter((key) => key !== 'default')
    const defaultKeys = Object.keys(noteApi.default as object)
    expect(defaultKeys.sort()).toEqual(named.sort())
    for (const key of named) {
      expect((noteApi.default as Record<string, unknown>)[key]).toBe(
        (noteApi as unknown as Record<string, unknown>)[key],
      )
    }
  })
})
