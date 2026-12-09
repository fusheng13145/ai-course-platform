import { describe, expect, it } from 'vitest'
import {
  chapterLearnPath,
  completionCondition,
  filterOutline,
  firstPending,
  flattenTaskPoints,
  isVideoItem,
  ITEM_TYPE_ICON,
  ITEM_TYPE_LABEL,
  normalizeChapterItems,
  normalizeItem,
  normalizeOutline,
  numberChapters,
  resourcePreviewUrl,
  type OutlineChapter,
  type OutlineItem,
} from '../chapterOutline'

/**
 * 章节任务点大纲展示模型（V46）：目录页 / 任务页 / 学习页右栏都吃这份归一化结果，
 * 这里钉住「服务端缺字段时页面看到什么」，避免三处各自兜底、口径分叉。
 */

function item(id: number, patch: Record<string, unknown> = {}): OutlineItem {
  return normalizeItem({
    id,
    chapterId: 1,
    itemType: 'PAGE',
    title: `任务点 ${id}`,
    isTaskPoint: true,
    ...patch,
  })
}

function chapter(
  id: number,
  title: string,
  items: OutlineItem[],
  children: OutlineChapter[] = [],
): OutlineChapter {
  const taskPoints = items.filter((row) => row.isTaskPoint)
  return {
    id,
    title,
    orderIndex: 0,
    isPublished: true,
    unlockExempt: false,
    locked: false,
    lockReason: null,
    items,
    children,
    taskPointTotal: taskPoints.length,
    taskPointDone: taskPoints.filter((row) => row.completed).length,
    allDone: taskPoints.length > 0 && taskPoints.every((row) => row.completed),
  }
}

describe('normalizeItem · 单个任务点', () => {
  it('完整出参逐字段落到展示模型（数字串、布尔 1/0、可空字段都按类型归一）', () => {
    const row = normalizeItem({
      id: '9',
      chapterId: '7',
      itemType: 'QUIZ',
      title: '第一章测验',
      orderIndex: '2',
      isTaskPoint: 1,
      isPublished: 0,
      completed: '1',
      requiredValue: null,
      maxAttempts: '3',
      timeLimit: '15',
      content: '<p>正文</p>',
      resourceId: '31',
      fileName: 'a.mp4',
      fileType: 'video/mp4',
      resourceMissing: false,
      taskId: 55,
      taskTitle: '实验一',
      dueDate: '2026-12-31T23:59:59',
      taskPublished: true,
      maxScore: '100',
      questionCount: '10',
      fullScore: 100,
      questionIds: ['101', 102],
      questionScores: { 101: '5', 102: 10, 103: 'bad' },
      fromLegacyContent: 1,
      watchedSeconds: '12.6',
      lastPosition: 30,
      totalDuration: '300',
      dwellSeconds: 45,
      completedAt: '2026-12-05T10:00:00',
      submitted: 1,
      submissionStatus: 'GRADED',
      submissionScore: '88',
      attemptCount: '2',
      bestScore: 95,
      lastScore: 80,
      canRetake: 0,
      completedCount: '4',
      completionRate: '0.5',
    })

    expect(row).toEqual({
      id: 9,
      chapterId: 7,
      itemType: 'QUIZ',
      title: '第一章测验',
      orderIndex: 2,
      isTaskPoint: true,
      isPublished: false,
      completed: true,
      requiredValue: null,
      maxAttempts: 3,
      timeLimit: 15,
      content: '<p>正文</p>',
      resourceId: 31,
      fileName: 'a.mp4',
      fileType: 'video/mp4',
      resourceMissing: false,
      taskId: 55,
      taskTitle: '实验一',
      dueDate: '2026-12-31T23:59:59',
      taskPublished: true,
      maxScore: 100,
      questionCount: 10,
      fullScore: 100,
      questionIds: [101, 102],
      questionScores: { 101: 5, 102: 10, 103: 0 },
      fromLegacyContent: true,
      watchedSeconds: 12.6,
      lastPosition: 30,
      totalDuration: 300,
      dwellSeconds: 45,
      completedAt: '2026-12-05T10:00:00',
      submitted: true,
      submissionStatus: 'GRADED',
      submissionScore: 88,
      attemptCount: 2,
      bestScore: 95,
      lastScore: 80,
      canRetake: false,
      completedCount: 4,
      completionRate: 0.5,
    })
  })

  it('空对象 / 非对象输入给安全缺省：未发布态不乱猜（缺省视为发布），可空字段为 null', () => {
    const defaults = {
      id: 0,
      chapterId: 0,
      itemType: '',
      title: '任务点',
      orderIndex: 0,
      isTaskPoint: false,
      isPublished: true,
      completed: false,
      requiredValue: null,
      maxAttempts: 0,
      timeLimit: 0,
      content: '',
      resourceId: null,
      fileName: null,
      fileType: null,
      resourceMissing: false,
      taskId: null,
      taskTitle: null,
      dueDate: null,
      taskPublished: false,
      maxScore: null,
      questionCount: 0,
      fullScore: null,
      questionIds: [],
      questionScores: {},
      fromLegacyContent: false,
      watchedSeconds: 0,
      lastPosition: 0,
      totalDuration: 0,
      dwellSeconds: 0,
      completedAt: null,
      submitted: false,
      submissionStatus: null,
      submissionScore: null,
      attemptCount: 0,
      bestScore: null,
      lastScore: null,
      canRetake: true,
      completedCount: 0,
      completionRate: 0,
    }
    expect(normalizeItem({})).toEqual(defaults)
    expect(normalizeItem(null)).toEqual(defaults)
    expect(normalizeItem('不是对象')).toEqual(defaults)
    expect(normalizeItem(42)).toEqual(defaults)
  })

  it('类型大小写归一，缺标题时用类型中文名兜底', () => {
    const video = normalizeItem({ id: 1, itemType: 'video' })
    expect(video.itemType).toBe('VIDEO')
    expect(video.title).toBe('视频')

    const unknown = normalizeItem({ id: 2, itemType: 'LIVE' })
    expect(unknown.title).toBe('任务点')
  })

  it('可空数字：空串与非法值都是 null，不会变成 0 冒充「有值」', () => {
    const row = normalizeItem({
      requiredValue: '',
      resourceId: 'abc',
      taskId: '7',
      maxScore: 0,
    })
    expect(row.requiredValue).toBeNull()
    expect(row.resourceId).toBeNull()
    expect(row.taskId).toBe(7)
    expect(row.maxScore).toBe(0)
  })

  it('发布态缺省为发布；明确给了 null 也按发布处理（学生端只收到可见任务点）', () => {
    expect(normalizeItem({ isPublished: null }).isPublished).toBe(true)
    expect(normalizeItem({ isPublished: '0' }).isPublished).toBe(false)
    expect(normalizeItem({ isPublished: 1 }).isPublished).toBe(true)
  })
})

describe('normalizeOutline · 课程大纲', () => {
  const payload = {
    courseId: '4007',
    taskPointTotal: 8,
    taskPointDone: 3,
    studentCount: 5,
    chapters: [
      {
        id: 1,
        title: '绪论',
        items: [{ id: 11, title: '导学', isTaskPoint: true, completed: true }],
        children: [
          {
            id: 2,
            title: '1.1 计算机网络定义',
            items: [
              { id: 21, title: '图文', isTaskPoint: true, completed: false },
              { id: 22, title: '视频', isTaskPoint: false, itemType: 'VIDEO' },
            ],
          },
        ],
      },
      { id: '', title: '' },
    ],
  }

  it('章节树与任务点递归归一，子章节挂在 children 下', () => {
    const outline = normalizeOutline(payload)
    expect(outline.courseId).toBe(4007)
    expect(outline.taskPointTotal).toBe(8)
    expect(outline.taskPointDone).toBe(3)
    expect(outline.studentCount).toBe(5)
    expect(outline.chapters).toHaveLength(2)
    const [first, unnamed] = outline.chapters
    expect(first.items.map((row) => row.id)).toEqual([11])
    expect(first.children[0].items.map((row) => row.id)).toEqual([21, 22])
    expect(first.children[0].items[1].itemType).toBe('VIDEO')
    // 无标题的章节不能渲染成空白行
    expect(unnamed.title).toBe('未命名章节')
    expect(unnamed.id).toBe(0)
    // 章节级汇总字段缺省为 0 / false，不是 undefined
    expect(first.taskPointTotal).toBe(0)
    expect(first.allDone).toBe(false)
  })

  it('服务端没给完成率时按 已完成/总数 计算，四舍五入到整数', () => {
    expect(normalizeOutline(payload).completionPercent).toBe(38)
    expect(normalizeOutline({ taskPointTotal: 3, taskPointDone: 2 }).completionPercent).toBe(67)
  })

  it('服务端给了完成率就以它为准；没有任务点时完成率为 0', () => {
    expect(
      normalizeOutline({ taskPointTotal: 8, taskPointDone: 3, completionPercent: 40 })
        .completionPercent,
    ).toBe(40)
    expect(normalizeOutline({ taskPointTotal: 0, taskPointDone: 0 }).completionPercent).toBe(0)
  })

  it('非对象载荷给空大纲而不是抛错', () => {
    expect(normalizeOutline(null)).toEqual({
      courseId: 0,
      sequentialUnlock: false,
      taskPointTotal: 0,
      taskPointDone: 0,
      completionPercent: 0,
      studentCount: 0,
      chapters: [],
    })
    expect(normalizeOutline([]).chapters).toEqual([])
  })
})

describe('normalizeChapterItems · 章节学习页出参', () => {
  it('任务点取自 body.items，上一节 / 下一节可空，学生数缺省为 0', () => {
    const body = normalizeChapterItems({
      chapter: { id: 7, title: '传输层', items: [{ id: 1, title: '不该被用到的旧列表' }] },
      items: [{ id: 71, title: '图文', isTaskPoint: true }],
      prevChapterId: '6',
      nextChapterId: null,
    })
    expect(body.items.map((row) => row.id)).toEqual([71])
    // 右栏目录用的是 chapter.items：必须与 body.items 同一份，不能回退到 chapter 自带的旧列表
    expect(body.chapter.items.map((row) => row.id)).toEqual([71])
    expect(body.chapter.title).toBe('传输层')
    expect(body.prevChapterId).toBe(6)
    expect(body.nextChapterId).toBeNull()
    expect(body.studentCount).toBe(0)
  })

  it('空载荷给空章节与空列表', () => {
    const body = normalizeChapterItems(undefined)
    expect(body.items).toEqual([])
    expect(body.chapter.items).toEqual([])
    expect(body.prevChapterId).toBeNull()
    expect(body.nextChapterId).toBeNull()
  })
})

describe('numberChapters · 章节编号', () => {
  it('根章节按顺序编号，子章节挂在父编号下（只到两级）', () => {
    const numbers = numberChapters([
      chapter(1, '一', [], [chapter(11, '一之一', []), chapter(12, '一之二', [])]),
      chapter(2, '二', [], [chapter(21, '二之一', [])]),
    ])
    expect(numbers.get(1)).toBe('1')
    expect(numbers.get(11)).toBe('1.1')
    expect(numbers.get(12)).toBe('1.2')
    expect(numbers.get(2)).toBe('2')
    expect(numbers.get(21)).toBe('2.1')
  })

  it('空大纲给空映射', () => {
    expect(numberChapters([]).size).toBe(0)
  })
})

describe('filterOutline · 目录搜索', () => {
  const tree = [
    chapter(
      1,
      '传输层',
      [item(11, { title: '三次握手' }), item(12, { title: '拥塞控制' })],
      [chapter(13, 'UDP', [item(131, { title: '校验和' })])],
    ),
    chapter(
      2,
      '网络层',
      [item(21, { title: 'IP 地址' })],
      [chapter(22, '路由算法', [item(221, { title: '最短路径' })])],
    ),
  ]

  it('空关键词原样返回同一份数组（不复制、不过滤）', () => {
    expect(filterOutline(tree, '   ')).toBe(tree)
  })

  it('章节标题命中：整章任务点都保留，子章节不命中的被收起', () => {
    const [hit] = filterOutline(tree, '传输层')
    expect(hit.items).toHaveLength(2)
    expect(hit.children).toHaveLength(0)
  })

  it('任务点标题命中：只留命中的任务点；大小写不敏感', () => {
    const [hit] = filterOutline(tree, 'ip 地址')
    expect(hit.id).toBe(2)
    expect(hit.items.map((row) => row.title)).toEqual(['IP 地址'])
    // 兄弟章节与子章节都不命中 → 整章不出现
    expect(filterOutline(tree, 'ip 地址')).toHaveLength(1)
  })

  it('只有子章节命中时，父章节作为容器保留但自身任务点被滤空', () => {
    const [parent] = filterOutline(tree, '最短路径')
    expect(parent.id).toBe(2)
    expect(parent.items).toEqual([])
    expect(parent.children[0].id).toBe(22)
    expect(parent.children[0].items.map((row) => row.title)).toEqual(['最短路径'])
  })

  it('关键词首尾空白不算匹配内容', () => {
    expect(filterOutline(tree, '  UDP ')[0].children[0].items).toHaveLength(1)
    expect(filterOutline(tree, '不存在的关键词')).toEqual([])
  })
})

describe('flattenTaskPoints · 任务页清单', () => {
  it('只平铺计入任务点的项，按深度优先顺序，带章节编号', () => {
    const tree = [
      chapter(
        1,
        '一',
        [item(11), item(12, { isTaskPoint: false })],
        [chapter(13, '一之一', [item(131, { itemType: 'VIDEO' })])],
      ),
      chapter(2, '二', [item(21, { completed: true })]),
    ]
    const rows = flattenTaskPoints(tree, numberChapters(tree))
    expect(rows.map((row) => [row.item.id, row.number, row.chapter.id])).toEqual([
      [11, '1', 1],
      [131, '1.1', 13],
      [21, '2', 2],
    ])
    expect(rows[1].item.itemType).toBe('VIDEO')
  })

  it('编号映射缺失时编号为空串，不抛错', () => {
    const rows = flattenTaskPoints([chapter(1, '一', [item(11)])], new Map())
    expect(rows[0].number).toBe('')
  })
})

describe('firstPending · 继续学习落点', () => {
  it('跳过非任务点与已完成的任务点，取第一个未完成项', () => {
    const target = firstPending([
      chapter(
        1,
        '一',
        [
          item(11, { isTaskPoint: false }),
          item(12, { completed: true }),
          item(13, { completed: true }),
        ],
        [chapter(14, '一之一', [item(141, { completed: true })])],
      ),
      chapter(2, '二', [item(21), item(22)]),
    ])
    expect(target).toEqual({ chapterId: 2, itemId: 21 })
  })

  it('子章节里的未完成项先于后续根章节', () => {
    const target = firstPending([
      chapter(1, '一', [item(11, { completed: true })], [chapter(14, '一之一', [item(141)])]),
      chapter(2, '二', [item(21)]),
    ])
    expect(target).toEqual({ chapterId: 14, itemId: 141 })
  })

  it('全部完成则回到全课程第一个任务点（含子章节）；空大纲或没有任何任务点时没有落点', () => {
    const done = [chapter(1, '一', [item(11, { completed: true })])]
    expect(firstPending(done)).toEqual({ chapterId: 1, itemId: 11 })
    // 第一章没有直属内容：兜底落到它子章节的第一项
    const nestedDone = [
      chapter(1, '一', [], [chapter(14, '一之一', [item(141, { completed: true })])]),
    ]
    expect(firstPending(nestedDone)).toEqual({ chapterId: 14, itemId: 141 })
    expect(firstPending([])).toBeNull()
    expect(firstPending([chapter(1, '一', [], [chapter(14, '一之一', [])])])).toBeNull()
  })

  it('第一章只有不计任务点的内容时，「继续学习」仍落到第一项而不是禁用', () => {
    const loose = [chapter(1, '一', [item(11, { isTaskPoint: false })])]
    expect(firstPending(loose)).toEqual({ chapterId: 1, itemId: 11 })
  })
})

describe('completionCondition · 完成条件文案', () => {
  it('视频按百分比，缺省 90%，并夹在 50–100 之间', () => {
    expect(completionCondition({ itemType: 'VIDEO', requiredValue: null })).toBe('观看 90%')
    expect(completionCondition({ itemType: 'VIDEO', requiredValue: 70 })).toBe('观看 70%')
    expect(completionCondition({ itemType: 'VIDEO', requiredValue: 20 })).toBe('观看 50%')
    expect(completionCondition({ itemType: 'VIDEO', requiredValue: 150 })).toBe('观看 100%')
  })

  it('图文 / 文档按停留秒数，缺省 60 秒；测验与作业以提交为准', () => {
    expect(completionCondition({ itemType: 'PAGE', requiredValue: null })).toBe('停留 60 秒')
    expect(completionCondition({ itemType: 'DOCUMENT', requiredValue: 30 })).toBe('停留 30 秒')
    expect(completionCondition({ itemType: 'QUIZ', requiredValue: null })).toBe('提交后完成')
    expect(completionCondition({ itemType: 'ASSIGNMENT', requiredValue: 100 })).toBe('提交后完成')
  })
})

describe('isVideoItem · 资源能否用 video 标签直接播放', () => {
  it('只有视频任务点才算；MIME 或扩展名任一命中即可', () => {
    expect(isVideoItem({ itemType: 'PAGE', fileType: 'video/mp4', fileName: 'a.mp4' })).toBe(false)
    expect(isVideoItem({ itemType: 'VIDEO', fileType: 'VIDEO/WEBM', fileName: null })).toBe(true)
    expect(
      isVideoItem({
        itemType: 'VIDEO',
        fileType: 'application/octet-stream',
        fileName: '讲义.MOV',
      }),
    ).toBe(true)
    expect(isVideoItem({ itemType: 'VIDEO', fileType: null, fileName: 'clip.mp4?x=1' })).toBe(true)
    expect(isVideoItem({ itemType: 'VIDEO', fileType: 'text/plain', fileName: 'notes.pdf' })).toBe(
      false,
    )
  })
})

describe('resourcePreviewUrl / chapterLearnPath · 站内地址', () => {
  it('预览地址走同源 Cookie 鉴权端点；没有资源 id 时给空串而不是 undefined', () => {
    expect(resourcePreviewUrl(31)).toBe('/api/resources/31/preview')
    expect(resourcePreviewUrl('31')).toBe('/api/resources/31/preview')
    expect(resourcePreviewUrl(0)).toBe('/api/resources/0/preview')
    expect(resourcePreviewUrl(null)).toBe('')
    expect(resourcePreviewUrl(undefined)).toBe('')
    expect(resourcePreviewUrl('')).toBe('')
  })

  it('学习页路由带可选的任务点段', () => {
    expect(chapterLearnPath(4007, 7)).toBe('/learn/4007/7')
    expect(chapterLearnPath(4007, 7, 9)).toBe('/learn/4007/7/9')
    expect(chapterLearnPath('4007', '7', '9')).toBe('/learn/4007/7/9')
    expect(chapterLearnPath(4007, 7, null)).toBe('/learn/4007/7')
  })
})

describe('ITEM_TYPE_LABEL / ITEM_TYPE_ICON · 五类任务点都有中文名与图标', () => {
  it('图文 / 视频 / 文档 / 章节测验 / 作业 逐类在位', () => {
    for (const type of ['PAGE', 'VIDEO', 'DOCUMENT', 'QUIZ', 'ASSIGNMENT']) {
      expect(ITEM_TYPE_LABEL[type], `${type} 缺中文名`).toBeTruthy()
      expect(ITEM_TYPE_ICON[type], `${type} 缺图标`).toBeTruthy()
    }
    expect(ITEM_TYPE_LABEL.QUIZ).toBe('章节测验')
  })
})
