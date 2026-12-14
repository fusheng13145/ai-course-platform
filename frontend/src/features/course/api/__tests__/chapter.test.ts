import { describe, it, expect, vi, beforeEach } from 'vitest'
import * as chapterApi from '@/features/course/api/chapter'

/**
 * 章节 API 契约测试（2026-10-04）
 * <p>此前 0% 覆盖。除路径参数插值外，两处需专门锁定：
 * ① `importChaptersExcel` 手工拼装 FormData 并把 courseId 拼进 query；
 * ② `batchReorder` 当前打到 `/batch-reorder`（无 /chapters 前缀），锁定真实行为防漂移。</p>
 */

const mocks = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  put: vi.fn(),
  delete: vi.fn(),
}))

vi.mock('@/shared/api/request', () => ({
  default: {
    get: mocks.get,
    post: mocks.post,
    put: mocks.put,
    delete: mocks.delete,
  },
}))

const spyOf = { get: mocks.get, post: mocks.post, put: mocks.put, delete: mocks.delete }

/** [导出名, 方法, 期望 URL, 调用实参, 期望传给 request 的完整实参] */
const CONTRACT: Array<
  [keyof typeof chapterApi, 'get' | 'post' | 'put' | 'delete', string, unknown[], unknown[]]
> = [
  ['getChapters', 'get', '/chapters/course/3', [3], []],
  ['getChapterById', 'get', '/chapters/7', [7], []],
  ['createChapter', 'post', '/chapters', [{ title: '第1章' }], [{ title: '第1章' }]],
  ['updateChapter', 'put', '/chapters/7', [7, { title: '改后' }], [{ title: '改后' }]],
  ['deleteChapter', 'delete', '/chapters/7', [7], []],
  ['batchReorder', 'put', '/batch-reorder', [{ order: [1, 2] }], [{ order: [1, 2] }]],
]

describe('chapter 契约（方法 / URL / 路径参数插值）', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.get.mockResolvedValue({ code: 200, data: [] })
    mocks.post.mockResolvedValue({ code: 200, data: {} })
    mocks.put.mockResolvedValue({ code: 200, data: {} })
    mocks.delete.mockResolvedValue({ code: 200, data: {} })
  })

  for (const [name, method, url, callArgs, requestArgs] of CONTRACT) {
    it(`${String(name)} 走 ${method.toUpperCase()} ${url}`, async () => {
      const spy = spyOf[method]
      const fn = (chapterApi as unknown as Record<string, Function>)[name as string]
      expect(typeof fn).toBe('function')

      await fn(...callArgs)

      expect(spy).toHaveBeenCalledTimes(1)
      expect(spy).toHaveBeenCalledWith(url, ...requestArgs)
    })
  }

  it('路径参数插值：数字/字符串 id 均正确内联进 URL', async () => {
    await chapterApi.getChapterById('abc-123')
    expect(mocks.get).toHaveBeenCalledWith('/chapters/abc-123')

    await chapterApi.getChapters(0)
    expect(mocks.get).toHaveBeenCalledWith('/chapters/course/0')
  })
})

describe('chapter.importChaptersExcel - 文件上传', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.post.mockResolvedValue({ code: 200, data: {} })
  })

  it('把 file 装进 FormData 的 file 字段，courseId 拼进 URL query', async () => {
    const file = new File(['xlsx-bytes'], 'chapters.xlsx', {
      type: 'application/vnd.ms-excel',
    })

    await chapterApi.importChaptersExcel(5, file)

    expect(mocks.post).toHaveBeenCalledTimes(1)
    const [url, body] = mocks.post.mock.calls[0] as [string, FormData]
    expect(url).toBe('/teacher/chapters/import-excel?courseId=5')
    expect(body).toBeInstanceOf(FormData)
    expect(body.get('file')).toBe(file)
  })

  it('URL 拼接使用调用方传入的 courseId，不做额外编码', async () => {
    const file = new Blob(['x'])
    await chapterApi.importChaptersExcel(12, file)
    expect(mocks.post.mock.calls[0][0]).toBe('/teacher/chapters/import-excel?courseId=12')
  })
})

describe('chapter 章节任务点契约（V46：任务点编排 / 学生进度 / 章节测验 / 标注）', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.get.mockResolvedValue({ code: 200, data: {} })
    mocks.post.mockResolvedValue({ code: 200, data: {} })
    mocks.put.mockResolvedValue({ code: 200, data: {} })
    mocks.delete.mockResolvedValue({ code: 200, data: {} })
  })

  /** [导出名, 方法, 期望 URL, 调用实参, 期望传给 request 的完整实参] */
  const TASK_POINT_CONTRACT: Array<
    [keyof typeof chapterApi, 'get' | 'post' | 'put' | 'delete', string, unknown[], unknown[]]
  > = [
    ['getTeacherOutline', 'get', '/chapters/course/3/outline', [3], []],
    ['getChapterItems', 'get', '/chapters/7/items', [7], []],
    [
      'createChapterItem',
      'post',
      '/chapters/7/items',
      [7, { itemType: 'PAGE' }],
      [{ itemType: 'PAGE' }],
    ],
    [
      'updateChapterItem',
      'put',
      '/chapters/items/9',
      [9, { itemType: 'VIDEO' }],
      [{ itemType: 'VIDEO' }],
    ],
    ['deleteChapterItem', 'delete', '/chapters/items/9', [9], []],
    [
      'reorderChapterItems',
      'put',
      '/chapters/7/items/reorder',
      [7, [{ id: 9, orderIndex: 0 }]],
      [{ orderList: [{ id: 9, orderIndex: 0 }] }],
    ],
    ['getStudentOutline', 'get', '/student/courses/3/outline', [3], []],
    [
      'reportItemProgress',
      'post',
      '/student/courses/3/items/9/progress',
      [3, 9, { dwellSeconds: 15 }],
      [{ dwellSeconds: 15 }],
    ],
    ['getChapterQuiz', 'get', '/student/courses/3/items/9/quiz', [3, 9], []],
    [
      'submitChapterQuiz',
      'post',
      '/student/courses/3/items/9/quiz-submit',
      [3, 9, { answers: { 101: 'B' }, timeSpent: 42 }],
      [{ answers: { 101: 'B' }, timeSpent: 42 }],
    ],
    ['getChapterQuizAttempt', 'get', '/student/courses/3/items/9/quiz/attempts/5', [3, 9, 5], []],
    ['listChapterAnnotations', 'get', '/student/courses/3/chapters/7/annotations', [3, 7], []],
    [
      'addChapterAnnotation',
      'post',
      '/student/courses/3/items/9/annotations',
      [3, 9, { quote: '三次握手', color: 'yellow' }],
      [{ quote: '三次握手', color: 'yellow' }],
    ],
    ['deleteChapterAnnotation', 'delete', '/student/courses/3/annotations/4', [3, 4], []],
  ]

  // 阴性对照：契约表不是空的，循环确实在跑用例
  it('契约表覆盖了全部 14 个任务点接口', () => {
    expect(TASK_POINT_CONTRACT).toHaveLength(14)
    for (const [name] of TASK_POINT_CONTRACT) {
      expect(typeof (chapterApi as unknown as Record<string, Function>)[name as string]).toBe(
        'function',
      )
    }
  })

  for (const [name, method, url, callArgs, requestArgs] of TASK_POINT_CONTRACT) {
    it(`${String(name)} 走 ${method.toUpperCase()} ${url}`, async () => {
      const fn = (chapterApi as unknown as Record<string, Function>)[name as string]
      await fn(...callArgs)
      expect(mocks[method]).toHaveBeenCalledTimes(1)
      expect(mocks[method]).toHaveBeenCalledWith(url, ...requestArgs)
    })
  }

  it('重排接口把列表包进 orderList 字段，而不是裸数组', async () => {
    await chapterApi.reorderChapterItems('7', [
      { id: '9', orderIndex: 1 },
      { id: 10, orderIndex: 2 },
    ])
    expect(mocks.put).toHaveBeenCalledWith('/chapters/7/items/reorder', {
      orderList: [
        { id: '9', orderIndex: 1 },
        { id: 10, orderIndex: 2 },
      ],
    })
  })

  it('进度上报原样透传视频心跳字段，不在前端换算或截断', async () => {
    await chapterApi.reportItemProgress(3, 9, {
      position: 61.8,
      totalDuration: 300,
      playbackSpeed: 1.5,
      ended: false,
    })
    expect(mocks.post).toHaveBeenCalledWith('/student/courses/3/items/9/progress', {
      position: 61.8,
      totalDuration: 300,
      playbackSpeed: 1.5,
      ended: false,
    })
  })
})

describe('chapter 任务点完成明细（L1-01）', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.get.mockResolvedValue({ code: 200, data: {} })
  })

  it('全部状态不带 status 参数；指定状态才带上', async () => {
    await chapterApi.getItemCompletionDetail(9, 'ALL')
    expect(mocks.get).toHaveBeenCalledWith('/chapter-items/9/completion-detail', {
      params: undefined,
    })

    await chapterApi.getItemCompletionDetail(9, 'COMPLETED')
    expect(mocks.get).toHaveBeenLastCalledWith('/chapter-items/9/completion-detail', {
      params: { status: 'COMPLETED' },
    })
  })

  it('导出走同一路径 + /export，并要求 blob', async () => {
    await chapterApi.exportItemCompletionDetail(9, 'NOT_STARTED')
    expect(mocks.get).toHaveBeenCalledWith('/chapter-items/9/completion-detail/export', {
      params: { status: 'NOT_STARTED' },
      responseType: 'blob',
    })
  })
})

describe('chapter 模块导出完整性', () => {
  it('默认导出应包含全部具名接口', () => {
    const named = Object.keys(chapterApi).filter((k) => k !== 'default')
    const defaultKeys = Object.keys(chapterApi.default as object)
    const missing = named.filter((k) => !defaultKeys.includes(k))
    expect(missing).toEqual([])
  })
})
