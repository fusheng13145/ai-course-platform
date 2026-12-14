import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const mocks = vi.hoisted(() => ({
  getCourses: vi.fn(),
  getResourceList: vi.fn(),
  getResourceStats: vi.fn(),
  getResourceAccessStats: vi.fn(),
  changeLifecycle: vi.fn(),
  bindResourceTeachingClass: vi.fn(),
  rebuildCourseCorpus: vi.fn(),
  getTeachingClasses: vi.fn(),
  getKnowledgePoints: vi.fn(),
  getResourcePoints: vi.fn(),
  replaceResourcePoints: vi.fn(),
  getTeacherOutline: vi.fn(),
  createChapterItem: vi.fn(),
  toast: vi.fn(),
}))

vi.mock('@/features/course/api', () => ({
  getCourses: mocks.getCourses,
}))

vi.mock('@/features/resource/api/resource', () => ({
  getResourceList: mocks.getResourceList,
  getResourceStats: mocks.getResourceStats,
  getResourceAccessStats: mocks.getResourceAccessStats,
  changeLifecycle: mocks.changeLifecycle,
  bindResourceTeachingClass: mocks.bindResourceTeachingClass,
  rebuildCourseCorpus: mocks.rebuildCourseCorpus,
}))

vi.mock('@/features/course/api/teachingClass', () => ({
  getTeachingClasses: mocks.getTeachingClasses,
}))

vi.mock('@/features/course/api/chapter', () => ({
  getTeacherOutline: mocks.getTeacherOutline,
  createChapterItem: mocks.createChapterItem,
}))

vi.mock('@/features/knowledge/api/knowledge', () => ({
  default: {
    getKnowledgePoints: mocks.getKnowledgePoints,
    getResourcePoints: mocks.getResourcePoints,
    replaceResourcePoints: mocks.replaceResourcePoints,
  },
}))

vi.mock('@/design/composables/ui', async () => {
  const { ref } = await import('vue')
  return {
    useUi: () => ({ role: ref('teacher'), toast: mocks.toast }),
  }
})

vi.mock('@/shared/utils/logger', () => ({
  default: { error: vi.fn(), warn: vi.fn(), info: vi.fn() },
}))

import TeacherResourcesView from '../views/TeacherResourcesView.vue'

const courses = [
  { id: 1, name: 'Python程序设计', code: 'CS101', semester: '2026 秋' },
  { id: 2, name: '数据结构与算法', code: 'CS201', semester: '2026 秋' },
]

const resources: Record<number, Record<string, unknown>[]> = {
  1: [
    {
      id: 11,
      fileName: '第1章 变量与数据类型.pptx',
      fileType: 'pptx',
      description: '课堂讲义',
      visibleToAll: false,
      teachingClassId: 88,
      chapterId: 10,
      uploadTime: '2026-11-18T10:00:00',
    },
    {
      id: 12,
      fileName: '实验指导书.pdf',
      fileType: 'pdf',
      description: '',
      visibleToAll: true,
      uploadTime: '2026-11-19T10:00:00',
    },
  ],
  2: [
    {
      id: 21,
      fileName: '树与二叉树.docx',
      fileType: 'docx',
      description: '课后阅读',
      visibleToAll: false,
      uploadTime: '2026-11-20T10:00:00',
    },
  ],
}

function kpiMap(wrapper: ReturnType<typeof mount>): Record<string, string> {
  const map: Record<string, string> = {}
  wrapper.findAll('.kpi').forEach((node) => {
    map[node.find('small').text()] = node.find('.v').text().replace(/\s+/g, '')
  })
  return map
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.getCourses.mockResolvedValue(courses)
  mocks.getResourceList.mockImplementation((courseId: number) =>
    Promise.resolve({ code: 200, message: 'ok', data: resources[courseId] ?? [] }),
  )
  mocks.getResourceStats.mockImplementation((courseId: number) =>
    Promise.resolve({
      code: 200,
      message: 'ok',
      data: {
        totalViewCount: courseId === 1 ? 12 : 3,
        totalDownloadCount: courseId === 1 ? 5 : 1,
        topResources: [],
      },
    }),
  )
  mocks.changeLifecycle.mockResolvedValue({
    code: 200,
    data: { ragSync: 'ENGINE', stale: 0, corpusVersion: 'v-test' },
  })
  mocks.getTeachingClasses.mockImplementation((courseId: number) =>
    Promise.resolve({
      code: 200,
      data:
        courseId === 1
          ? [
              { id: 88, name: '计网1班', status: 'ACTIVE' },
              { id: 89, name: '计网2班', status: 'CLOSED' },
            ]
          : [],
    }),
  )
  mocks.bindResourceTeachingClass.mockResolvedValue({ code: 200, data: null })
  mocks.rebuildCourseCorpus.mockResolvedValue({
    code: 200,
    data: { ragSync: 'ENGINE', stale: 0 },
  })
  mocks.getKnowledgePoints.mockResolvedValue({
    code: 200,
    data: [
      { id: 101, name: '变量与数据类型' },
      { id: 102, name: '控制结构' },
    ],
  })
  mocks.getResourcePoints.mockResolvedValue({
    code: 200,
    data: [{ id: 101, name: '变量与数据类型' }],
  })
  mocks.replaceResourcePoints.mockResolvedValue({ code: 200, data: [] })
  mocks.getResourceAccessStats.mockResolvedValue({
    code: 200,
    data: {
      resourceId: 11,
      fileName: '第1章 变量与数据类型.pptx',
      from: '2026-11-12',
      to: '2026-12-11',
      viewCount: 4,
      downloadCount: 2,
      viewerCount: 3,
      downloaderCount: 2,
      daily: [
        { date: '2026-12-10', viewCount: 3, downloadCount: 1 },
        { date: '2026-12-11', viewCount: 1, downloadCount: 1 },
      ],
    },
  })
  mocks.getTeacherOutline.mockResolvedValue({
    code: 200,
    data: {
      chapters: [
        {
          id: 10,
          title: '第1章 变量',
          children: [{ id: 11, title: '1.1 数据类型' }],
        },
      ],
    },
  })
  mocks.createChapterItem.mockResolvedValue({ code: 200, data: { id: 501 } })
})

const stubs = {
  ResourcePreviewDialog: true,
  ResourceUploadDialog: true,
}

describe('教师资源中心', () => {
  it('跨课程聚合资源并按课程分组，KPI 由真实读数汇总', async () => {
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    expect(mocks.getCourses).toHaveBeenCalledWith('teacher', true)
    const kpis = kpiMap(wrapper)
    expect(kpis['资源总数']).toBe('3个')
    expect(kpis['覆盖课程']).toBe('2门')

    const text = wrapper.text()
    expect(text).toContain('Python程序设计')
    expect(text).toContain('数据结构与算法')
    expect(text).toContain('实验指导书.pdf')
    expect(text).toContain('全平台可见')
    expect(text).toContain('仅本课程')
    expect(wrapper.findAll('.res-group')).toHaveLength(2)
  })

  it('课程卡片展示预览/下载留痕，KPI 汇总全课程访问量', async () => {
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    const kpis = kpiMap(wrapper)
    expect(kpis['站内浏览']).toBe('15次')
    expect(kpis['资料下载']).toBe('6次')
    expect(wrapper.text()).toContain('浏览 12')
    expect(wrapper.text()).toContain('下载 5')
    expect(mocks.getResourceStats).toHaveBeenCalledWith(1)
  })

  it('统计接口失败不影响资源列表与上传入口', async () => {
    mocks.getResourceStats.mockRejectedValue(new Error('500'))
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    expect(wrapper.text()).toContain('实验指导书.pdf')
    expect(wrapper.text()).not.toContain('资源中心加载失败')
  })

  it('资源行展示班级范围，并可在弹窗中收回为全班可见', async () => {
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    const rows = wrapper.findAll('.res-table tbody tr')
    const classRow = rows.find((row) => row.text().includes('变量与数据类型'))!
    const allRow = rows.find((row) => row.text().includes('实验指导书'))!
    expect(classRow.find('.scope-btn').text()).toBe('计网1班')
    expect(allRow.find('.scope-btn').text()).toBe('全班学生')

    await classRow.find('.scope-btn').trigger('click')
    await flushPromises()
    const panel = document.body.querySelector('.modal-panel') as HTMLElement
    expect(panel.textContent).toContain('班级范围')
    const select = panel.querySelector('select') as HTMLSelectElement
    select.value = '0'
    select.dispatchEvent(new Event('change'))
    await flushPromises()
    const save = Array.from(panel.querySelectorAll('button')).find(
      (node) => node.textContent?.trim() === '保存',
    ) as HTMLButtonElement
    save.click()
    await flushPromises()

    expect(mocks.bindResourceTeachingClass).toHaveBeenCalledWith(11, null)
    expect(mocks.toast).toHaveBeenCalledWith('班级范围已更新', 'ok')
  })

  it('课程卡片可手动同步知识库，并把复查残留数反馈给教师', async () => {
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    const sync = wrapper.findAll('button').find((node) => node.text() === '同步知识库')!
    await sync.trigger('click')
    await flushPromises()

    expect(mocks.rebuildCourseCorpus).toHaveBeenCalledWith(1)
    expect(mocks.toast).toHaveBeenCalledWith('知识库已同步（残留 0 条）', 'ok')
  })

  it('类型筛选与关键字搜索只保留匹配资源', async () => {
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    const slide = wrapper.findAll('.res-filter').find((node) => node.text().startsWith('课件'))!
    await slide.trigger('click')
    const rows = wrapper.findAll('.res-table tbody tr')
    expect(rows).toHaveLength(1)
    expect(rows[0].text()).toContain('变量与数据类型')

    await wrapper.find('input[type="search"]').setValue('二叉树')
    // 课件筛选仍生效，关键字命中被筛掉 → 空态而不是错误态
    expect(wrapper.text()).toContain('该课程暂无资源')
  })

  it('单门课程资源失败只标记该课程，不影响其他课程', async () => {
    mocks.getResourceList.mockImplementation((courseId: number) =>
      courseId === 2
        ? Promise.reject(new Error('500'))
        : Promise.resolve({ code: 200, message: 'ok', data: resources[courseId] }),
    )
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    expect(wrapper.text()).toContain('该课程资源加载失败')
    expect(wrapper.text()).toContain('实验指导书.pdf')
    expect(wrapper.text()).not.toContain('资源中心加载失败')
  })

  it('资源行「知识点」入口回填挂接并按 ID 整组保存', async () => {
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    const bindBtn = wrapper
      .findAll('.res-table tbody tr')
      .find((row) => row.text().includes('变量与数据类型'))!
      .findAll('button')
      .find((node) => node.text() === '知识点')!
    await bindBtn.trigger('click')
    await flushPromises()

    expect(mocks.getKnowledgePoints).toHaveBeenCalledWith(1)
    expect(mocks.getResourcePoints).toHaveBeenCalledWith(11)
    const checked = Array.from(
      document.body.querySelectorAll('.kp-chip input:checked'),
    ) as HTMLInputElement[]
    expect(checked.map((node) => node.value)).toEqual(['101'])
    const save = Array.from(document.body.querySelectorAll('button')).find(
      (node) => node.textContent === '保存',
    ) as HTMLButtonElement
    save.click()
    await flushPromises()
    expect(mocks.replaceResourcePoints).toHaveBeenCalledWith(11, [101])
  })

  it('资源行「访问」打开去重统计（默认最近 30 天）', async () => {
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    const accessBtn = wrapper
      .findAll('.res-table tbody tr')
      .find((row) => row.text().includes('变量与数据类型'))!
      .findAll('button')
      .find((node) => node.text() === '访问')!
    await accessBtn.trigger('click')
    await flushPromises()

    expect(mocks.getResourceAccessStats).toHaveBeenCalledWith(11)

    const bodyText = document.body.textContent || ''
    expect(bodyText).toContain('去重预览')
    expect(bodyText).toContain('最近 30 天；同一人同一天重复预览或下载只计 1 次')

    const close = Array.from(document.body.querySelectorAll('button')).find(
      (node) => node.textContent === '关闭',
    ) as HTMLButtonElement
    close.click()
    await flushPromises()
  })

  it('资源行「必读」用资料所属章节创建 DOCUMENT 任务点', async () => {
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    const requiredBtn = wrapper
      .findAll('.res-table tbody tr')
      .find((row) => row.text().includes('变量与数据类型'))!
      .findAll('button')
      .find((node) => node.text() === '必读')!
    await requiredBtn.trigger('click')
    await flushPromises()

    const dwell = Array.from(
      document.body.querySelectorAll('input[type="number"]'),
    ) as HTMLInputElement[]
    dwell[dwell.length - 1].value = '90'
    dwell[dwell.length - 1].dispatchEvent(new Event('input'))
    await flushPromises()

    const save = Array.from(document.body.querySelectorAll('button')).find(
      (node) => node.textContent === '设为必读',
    ) as HTMLButtonElement
    save.click()
    await flushPromises()

    expect(mocks.createChapterItem).toHaveBeenCalledWith(10, {
      itemType: 'DOCUMENT',
      title: '第1章 变量与数据类型.pptx',
      resourceId: 11,
      isTaskPoint: true,
      requiredValue: 90,
      isPublished: true,
    })
    expect(mocks.toast).toHaveBeenCalledWith('已设为必读任务点', 'ok')
  })

  it('资源行「下线」调用生命周期接口并提示知识库残留数', async () => {
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    const offline = wrapper
      .findAll('.res-table tbody tr')
      .find((row) => row.text().includes('变量与数据类型'))!
      .findAll('button')
      .find((node) => node.text() === '下线')!
    await offline.trigger('click')
    await flushPromises()

    expect(mocks.changeLifecycle).toHaveBeenCalledWith(11, 'OFFLINE', '教师资源中心手动变更')
    expect(mocks.toast).toHaveBeenCalledWith('已下线，知识库已同步（残留 0 条）', 'ok')
  })

  it('资源行「归档」调用 ARCHIVE，与下线使用同一联动链路', async () => {
    const wrapper = mount(TeacherResourcesView, { global: { stubs } })
    await flushPromises()

    const archive = wrapper
      .findAll('.res-table tbody tr')
      .find((row) => row.text().includes('变量与数据类型'))!
      .findAll('button')
      .find((node) => node.text() === '归档')!
    await archive.trigger('click')
    await flushPromises()

    expect(mocks.changeLifecycle).toHaveBeenCalledWith(11, 'ARCHIVE', '教师资源中心手动变更')
    expect(mocks.toast).toHaveBeenCalledWith('已归档，知识库已同步（残留 0 条）', 'ok')
  })
})
