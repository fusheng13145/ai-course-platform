import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const mocks = vi.hoisted(() => ({
  getCourses: vi.fn(),
  getResourceList: vi.fn(),
  toast: vi.fn(),
}))

vi.mock('@/ui/data/api', () => ({
  getCourses: mocks.getCourses,
}))

vi.mock('@/api/resource', () => ({
  default: { getResourceList: mocks.getResourceList },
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
})
