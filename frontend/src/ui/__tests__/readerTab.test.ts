import { describe, expect, it, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'

/**
 * 学生课程目录（学习通式，ReaderTab）：顶部「已完成任务点 x/y」+ 进度条 + 搜索，
 * 下面是章节 / 任务点两级目录。完成态来自服务端，这里只钉住展示、收起 / 展开、搜索与跳转，
 * 以及「加载失败不画假章节」。
 */

const chapterApi = vi.hoisted(() => ({ getStudentOutline: vi.fn() }))

vi.mock('@/api/chapter', () => ({ default: chapterApi }))

const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({ useRouter: () => ({ push }) }))

import ReaderTab from '../views/course/tabs/ReaderTab.vue'

const COURSE_ID = 4007

const outline = {
  courseId: COURSE_ID,
  taskPointTotal: 4,
  taskPointDone: 2,
  completionPercent: 50,
  chapters: [
    {
      id: 6101,
      title: '绪论',
      orderIndex: 0,
      isPublished: true,
      taskPointTotal: 2,
      taskPointDone: 1,
      allDone: false,
      items: [
        { id: 101, title: '课程导学', itemType: 'PAGE', isTaskPoint: true, completed: true },
        { id: 102, title: '概述视频', itemType: 'VIDEO', isTaskPoint: true, completed: false },
      ],
      children: [],
    },
    {
      id: 6102,
      title: '协议分层',
      orderIndex: 1,
      isPublished: true,
      taskPointTotal: 2,
      taskPointDone: 1,
      allDone: false,
      items: [
        { id: 201, title: '分层原理', itemType: 'PAGE', isTaskPoint: true, completed: false },
        { id: 202, title: '拓展阅读', itemType: 'PAGE', isTaskPoint: false, completed: false },
      ],
      children: [
        {
          id: 6103,
          title: 'OSI 与 TCP/IP',
          orderIndex: 0,
          isPublished: true,
          taskPointTotal: 0,
          taskPointDone: 0,
          allDone: false,
          items: [],
          children: [],
        },
      ],
    },
  ],
}

function mountReader() {
  return mount(ReaderTab, { props: { courseId: COURSE_ID } })
}

const findButton = (wrapper: ReturnType<typeof mount>, label: string) =>
  wrapper.findAll('button').find((node) => node.text().includes(label))

beforeEach(() => {
  vi.clearAllMocks()
  push.mockResolvedValue(undefined)
  chapterApi.getStudentOutline.mockResolvedValue({ data: outline })
})

describe('学生课程目录 · 展示', () => {
  it('挂载即读学生大纲，画「已完成任务点 x/y」、章节编号、任务点行与类型标签', async () => {
    const wrapper = mountReader()
    await flushPromises()

    expect(chapterApi.getStudentOutline).toHaveBeenCalledWith(COURSE_ID)
    expect(wrapper.text()).toContain('已完成任务点：2/4')
    expect(wrapper.find('[role="progressbar"]').attributes('aria-valuenow')).toBe('50')
    // 根章节按 1、2 编号，子章节挂在父编号下
    expect(wrapper.findAll('.outline-number').map((node) => node.text())).toEqual(['1', '2', '2.1'])
    expect(wrapper.findAll('.outline-item-title').map((node) => node.text())).toEqual([
      '课程导学',
      '概述视频',
      '分层原理',
      '拓展阅读',
    ])
    // 任务点带类型标签；不计入任务点的项不带
    const chips = wrapper.findAll('.outline-item .chip').map((node) => node.text())
    expect(chips).toEqual(['图文', '视频', '图文'])
    // 已完成的任务点打勾
    expect(wrapper.findAll('.outline-item.is-done').map((node) => node.text())).toEqual([
      expect.stringContaining('课程导学'),
    ])
    wrapper.unmount()
  })

  it('目录项是真正的 button：可聚焦、不带 href，目录里没有链接', async () => {
    // 聚焦断言要求节点在 document 里（默认挂载是脱离文档的），故挂进一个临时容器
    const host = document.createElement('div')
    document.body.appendChild(host)
    const wrapper = mount(ReaderTab, { props: { courseId: COURSE_ID }, attachTo: host })
    await flushPromises()

    expect(wrapper.findAll('.outline-panel a')).toHaveLength(0)
    const items = wrapper.findAll('.outline-panel .outline-chapter-title')
    expect(items).toHaveLength(3)
    for (const item of items) {
      expect(item.attributes('type')).toBe('button')
      expect(item.attributes('href')).toBeUndefined()
    }

    const third = items[2].element as HTMLButtonElement
    third.focus()
    expect(document.activeElement).toBe(third)
    // 键盘激活在浏览器里由 UA 转成 click 事件，这里用原生 click() 复现同一条路径
    third.click()
    await flushPromises()
    wrapper.unmount()
    host.remove()
  })

  it('章节标题旁显示本章任务点完成度；没有任务点的章节不显示 0/0', async () => {
    const wrapper = mountReader()
    await flushPromises()
    expect(wrapper.findAll('.outline-chapter-meta').map((node) => node.text())).toEqual([
      '1/2',
      '1/2',
    ])
    wrapper.unmount()
  })
})

describe('学生课程目录 · 收起 / 展开 / 搜索', () => {
  it('「收起全部章节」后任务点行全部隐藏，按钮切换为「展开全部章节」', async () => {
    const wrapper = mountReader()
    await flushPromises()
    expect(wrapper.findAll('.outline-item')).toHaveLength(4)

    await findButton(wrapper, '收起全部章节')?.trigger('click')
    expect(wrapper.findAll('.outline-item')).toHaveLength(0)
    expect(findButton(wrapper, '展开全部章节')).toBeTruthy()

    // 单章展开：点章节标题重新露出该章任务点
    await wrapper.findAll('.outline-chapter-title')[0].trigger('click')
    expect(wrapper.findAll('.outline-item-title').map((node) => node.text())).toEqual([
      '课程导学',
      '概述视频',
    ])
    // 只要有章节展开，批量按钮就回到「收起全部章节」
    expect(findButton(wrapper, '收起全部章节')).toBeTruthy()

    await findButton(wrapper, '收起全部章节')?.trigger('click')
    expect(wrapper.findAll('.outline-item')).toHaveLength(0)
    await findButton(wrapper, '展开全部章节')?.trigger('click')
    expect(wrapper.findAll('.outline-item')).toHaveLength(4)
    wrapper.unmount()
  })

  it('搜索时按章节或任务点标题过滤，命中的章节强制展开', async () => {
    const wrapper = mountReader()
    await flushPromises()
    await findButton(wrapper, '收起全部章节')?.trigger('click')

    await wrapper.find('input[type="search"]').setValue('视频')
    expect(wrapper.findAll('.outline-item-title').map((node) => node.text())).toEqual(['概述视频'])

    // 章节标题命中：整章任务点都保留，其它章节不出现
    await wrapper.find('input[type="search"]').setValue('协议')
    expect(wrapper.text()).toContain('分层原理')
    expect(wrapper.text()).toContain('拓展阅读')
    expect(wrapper.text()).not.toContain('课程导学')

    // 没有匹配：给出明确空态，而不是空白页
    await wrapper.find('input[type="search"]').setValue('不存在的关键词')
    expect(wrapper.text()).toContain('没有匹配的章节或任务点')
    wrapper.unmount()
  })
})

describe('学生课程目录 · 跳转', () => {
  it('点任务点进到该任务点的学习页；点「进入」进到章首', async () => {
    const wrapper = mountReader()
    await flushPromises()

    await wrapper.findAll('.outline-item')[1].trigger('click')
    expect(push).toHaveBeenLastCalledWith(`/learn/${COURSE_ID}/6101/102`)

    await wrapper.findAll('.outline-enter')[1].trigger('click')
    expect(push).toHaveBeenLastCalledWith(`/learn/${COURSE_ID}/6102`)
    wrapper.unmount()
  })

  it('「继续学习」落到第一个未完成的任务点', async () => {
    const wrapper = mountReader()
    await flushPromises()
    await findButton(wrapper, '继续学习')?.trigger('click')
    expect(push).toHaveBeenLastCalledWith(`/learn/${COURSE_ID}/6101/102`)
    wrapper.unmount()
  })

  it('全部完成时「继续学习」仍可点，回到全课程第一项', async () => {
    const done = {
      ...outline,
      taskPointDone: 4,
      completionPercent: 100,
      chapters: outline.chapters.map((chapter) => ({
        ...chapter,
        taskPointDone: chapter.taskPointTotal,
        allDone: true,
        items: chapter.items.map((item) => ({ ...item, completed: true })),
      })),
    }
    chapterApi.getStudentOutline.mockResolvedValue({ data: done })
    const wrapper = mountReader()
    await flushPromises()
    expect(wrapper.text()).toContain('已完成任务点：4/4')
    const button = findButton(wrapper, '继续学习')
    expect(button?.attributes('disabled')).toBeUndefined()
    await button?.trigger('click')
    expect(push).toHaveBeenLastCalledWith(`/learn/${COURSE_ID}/6101/101`)
    wrapper.unmount()
  })

  it('大纲一个任务点都没有时「继续学习」禁用', async () => {
    chapterApi.getStudentOutline.mockResolvedValue({
      data: { ...outline, taskPointTotal: 0, taskPointDone: 0, chapters: [] },
    })
    const wrapper = mountReader()
    await flushPromises()
    expect(wrapper.text()).toContain('本课程还没有章节')
    expect(findButton(wrapper, '继续学习')?.attributes('disabled')).toBeDefined()
    wrapper.unmount()
  })
})

describe('学生课程目录 · 失败态', () => {
  it('大纲加载失败给失败态与重试，不出现任何可进入的假章节', async () => {
    chapterApi.getStudentOutline.mockRejectedValueOnce(new Error('500'))
    const wrapper = mountReader()
    await flushPromises()

    const alert = wrapper.find('[role="alert"]')
    expect(alert.exists()).toBe(true)
    expect(alert.text()).toContain('目录加载失败')
    expect(wrapper.find('.outline-panel').exists()).toBe(false)
    expect(wrapper.findAll('.outline-enter')).toHaveLength(0)
    expect(push).not.toHaveBeenCalled()

    await findButton(wrapper, '重试')?.trigger('click')
    await flushPromises()
    expect(chapterApi.getStudentOutline).toHaveBeenCalledTimes(2)
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('绪论')
    wrapper.unmount()
  })

  it('响应不是对象时按空大纲处理，不抛错', async () => {
    chapterApi.getStudentOutline.mockResolvedValueOnce({ data: null })
    const wrapper = mountReader()
    await flushPromises()
    expect(wrapper.text()).toContain('已完成任务点：0/0')
    expect(wrapper.text()).toContain('本课程还没有章节')
    wrapper.unmount()
  })
})
