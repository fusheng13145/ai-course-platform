import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const mocks = vi.hoisted(() => ({
  getCourses: vi.fn(),
  getResourceList: vi.fn(),
  getResourceStats: vi.fn(),
  getKnowledgePoints: vi.fn(),
  getResourcePoints: vi.fn(),
  replaceResourcePoints: vi.fn(),
  toast: vi.fn(),
}))

vi.mock('@/ui/data/api', () => ({
  getCourses: mocks.getCourses,
}))

vi.mock('@/api/resource', () => ({
  default: {
    getResourceList: mocks.getResourceList,
    getResourceStats: mocks.getResourceStats,
  },
}))

vi.mock('@/api/knowledge', () => ({
  default: {
    getKnowledgePoints: mocks.getKnowledgePoints,
    getResourcePoints: mocks.getResourcePoints,
    replaceResourcePoints: mocks.replaceResourcePoints,
  },
}))

vi.mock('@/ui/composables/ui', async () => {
  const { ref } = await import('vue')
  return {
    useUi: () => ({ role: ref('teacher'), toast: mocks.toast }),
  }
})

vi.mock('@/utils/logger', () => ({
  default: { error: vi.fn(), warn: vi.fn(), info: vi.fn() },
}))

import TeacherResourcesView from '../views/teacher/TeacherResourcesView.vue'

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
})
