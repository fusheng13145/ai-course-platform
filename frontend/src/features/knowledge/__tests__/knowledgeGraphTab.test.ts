import { describe, expect, it, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'

const courseApi = vi.hoisted(() => ({ getCourseById: vi.fn() }))
const knowledgeApi = vi.hoisted(() => ({
  getRelationGraphData: vi.fn(),
  getKnowledgeOverview: vi.fn(),
  getStudyOverview: vi.fn(),
  getLearningMap: vi.fn(),
  getMastery: vi.fn(),
  getKnowledgePointById: vi.fn(),
  planLearningPath: vi.fn(),
  getKnowledgeSubGraph: vi.fn(),
  ingestKnowledgeGraph: vi.fn(),
  getPointResources: vi.fn(),
  bindPointResources: vi.fn(),
  unbindPointResource: vi.fn(),
  unbindPointResources: vi.fn(),
}))
const toast = vi.hoisted(() => vi.fn())
const router = vi.hoisted(() => ({ push: vi.fn(), replace: vi.fn() }))
vi.mock('vue-router', () => ({
  useRouter: () => router,
  useRoute: () => ({ query: {} }),
}))
vi.mock('@/features/course/api/course', () => ({ default: courseApi }))
vi.mock('@/features/knowledge/api/knowledge', () => ({ default: knowledgeApi }))
vi.mock('../../../design/composables/ui', () => ({ useUi: () => ({ toast }) }))
vi.mock('@/shared/stores/auth', () => ({
  useAuthStore: () => ({ userId: 42, userName: '李昂', userAvatar: '/uploads/avatars/42.png' }),
}))

import KnowledgeGraphTab from '../../course/views/tabs/KnowledgeGraphTab.vue'
import ChapterTreeSelect from '../../course/components/ChapterTreeSelect.vue'

const COURSE_ID = 4007
let courseId = COURSE_ID

const findButton = (wrapper: ReturnType<typeof mount>, label: string) =>
  wrapper.findAll('button').find((node) => node.text().includes(label))

beforeEach(() => {
  vi.resetAllMocks()
  courseId += 1
  // 组件会读课程名做顶栏副标题：拦掉，免得住测试里真发一次 /courses/:id
  courseApi.getCourseById.mockResolvedValue({ data: { id: COURSE_ID, name: '计算机网络' } })
  knowledgeApi.getRelationGraphData.mockResolvedValue({
    data: {
      nodes: [
        { id: 1, name: '绪论', category: 'CONCEPT' },
        { id: 2, name: '协议分层', category: 'CONCEPT' },
      ],
      links: [{ source: 1, target: 2, type: 'PREREQUISITE' }],
    },
  })
  knowledgeApi.getKnowledgeOverview.mockResolvedValue({ data: {} })
  knowledgeApi.getStudyOverview.mockResolvedValue({ data: null })
  knowledgeApi.getLearningMap.mockResolvedValue({ data: null })
  knowledgeApi.getKnowledgePointById.mockResolvedValue({ data: null })
  knowledgeApi.getMastery.mockResolvedValue({ data: { score: 78, level: '熟练' } })
})

describe('知识图谱 · 路径规划与高亮', () => {
  /** 三个点两条边的线性图：1 → 2 → 3，方便断言"路径上有几个点、几条边" */
  function mockChainGraph() {
    knowledgeApi.getRelationGraphData.mockResolvedValue({
      data: {
        nodes: [
          { id: 1, name: '绪论', category: 'CONCEPT' },
          { id: 2, name: '协议分层', category: 'CONCEPT' },
          { id: 3, name: '传输层', category: 'CONCEPT' },
        ],
        links: [
          { source: 1, target: 2, type: 'PREREQUISITE' },
          { source: 2, target: 3, type: 'PREREQUISITE' },
        ],
      },
    })
  }

  async function planTo(wrapper: ReturnType<typeof mount>, source: string, target: string) {
    const selects = wrapper.findAll('.form-grid select')
    await selects[0].setValue(source)
    await selects[1].setValue(target)
    const button = wrapper.findAll('button').find((node) => node.text().includes('规划路径'))
    await button!.trigger('click')
    await flushPromises()
  }

  it('找到路径：步骤、跳数与模式章按接口读数渲染，图上只点亮路径上的点与边', async () => {
    mockChainGraph()
    knowledgeApi.planLearningPath.mockResolvedValue({
      data: {
        found: true,
        hops: 2,
        mode: 'LOCAL',
        path: [
          { id: 1, name: '绪论' },
          { id: 2, name: '协议分层' },
          { id: 3, name: '传输层' },
        ],
      },
    })
    // 学生端已隐藏该入口（B-13㉖：端点恒 403），用例按教师视角验证规划与高亮
    const wrapper = mount(KnowledgeGraphTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()

    await planTo(wrapper, '1', '3')

    expect(knowledgeApi.planLearningPath).toHaveBeenCalledWith(1, 3, expect.anything())
    const steps = wrapper.findAll('.path-list li')
    expect(steps.map((node) => node.text())).toEqual([
      expect.stringContaining('绪论'),
      expect.stringContaining('协议分层'),
      expect.stringContaining('传输层'),
    ])
    expect(wrapper.text()).toContain('2 跳')
    // 高亮：3 个点在路径上、2 条边在路径上，其余（本例没有）被压暗
    expect(wrapper.findAll('.kg-node.is-path')).toHaveLength(3)
    expect(wrapper.findAll('.kg-svg line.is-path')).toHaveLength(2)
    expect(wrapper.findAll('.kg-node.is-dim')).toHaveLength(0)
  })

  it('后端 404（无路可走）按"没有找到可用路径"呈现，不报"规划失败"', async () => {
    mockChainGraph()
    // 后端对"无路径"返回 404 + note，axios 会 reject —— 这是业务结论，不是故障
    knowledgeApi.planLearningPath.mockRejectedValue({
      response: { status: 404, data: { message: '未找到从起点到目标的学习路径' } },
    })
    // 学生端已隐藏该入口（B-13㉖：端点恒 403），用例按教师视角验证规划与高亮
    const wrapper = mount(KnowledgeGraphTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()

    await planTo(wrapper, '1', '3')

    expect(wrapper.text()).toContain('没有找到可用路径')
    expect(wrapper.text()).not.toContain('路径规划失败')
    expect(wrapper.findAll('.kg-node.is-path')).toHaveLength(0)
  })

  it('未找到路径：如实提示没有可用路径，且一个点都不点亮（不可达不等于全图重要）', async () => {
    mockChainGraph()
    knowledgeApi.planLearningPath.mockResolvedValue({
      data: { found: false, hops: 0, mode: 'LOCAL', path: [] },
    })
    // 学生端已隐藏该入口（B-13㉖：端点恒 403），用例按教师视角验证规划与高亮
    const wrapper = mount(KnowledgeGraphTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()

    await planTo(wrapper, '1', '3')

    expect(wrapper.text()).toContain('没有找到可用路径')
    expect(wrapper.findAll('.kg-node.is-path')).toHaveLength(0)
    expect(wrapper.findAll('.kg-svg line.is-path')).toHaveLength(0)
    expect(wrapper.findAll('.kg-node.is-dim')).toHaveLength(0)
  })
})

describe('知识图谱 · 现有页面显示控制骨架', () => {
  const chapterNodes = [
    { id: 'root', name: '计算机网络', category: 'CHAPTER' },
    { id: 'c1', name: '第1章 概述', category: 'CHAPTER' },
    { id: 'c2', name: '第2章 物理层', category: 'CHAPTER' },
    { id: 'n1', name: '分层结构', category: 'CONCEPT', importance: 9 },
    { id: 'n2', name: '协议', category: 'CONCEPT', importance: 3 },
    { id: 'n3', name: '信道', category: 'CONCEPT', importance: 7 },
    { id: 'n4', name: '码元', category: 'CONCEPT', importance: 2 },
  ]
  const chapterLinks = [
    { source: 'c1', target: 'root', relationType: '包含章节' },
    { source: 'c2', target: 'root', relationType: '包含章节' },
    { source: 'n1', target: 'c1', relationType: '属于' },
    { source: 'n2', target: 'c1', relationType: '属于' },
    { source: 'n3', target: 'c2', relationType: '属于' },
    { source: 'n4', target: 'c2', relationType: '属于' },
    { source: 'n2', target: 'n1', relationType: '前置知识' },
    { source: 'n3', target: 'n1', relationType: '相关' },
  ]

  function mountChapterGraph() {
    knowledgeApi.getRelationGraphData.mockResolvedValue({
      data: { nodes: chapterNodes, links: chapterLinks },
    })
    return mount(KnowledgeGraphTab, { props: { courseId, mode: 'student' } })
  }

  it('默认核心视图展示知识点前 N 个，并随数量选择器收缩', async () => {
    const manyNodes = [
      ...chapterNodes,
      ...Array.from({ length: 40 }, (_, index) => ({
        id: `p${index + 1}`,
        name: `知识点 ${index + 1}`,
        category: 'CONCEPT',
        importance: 10 - index / 10,
      })),
    ]
    const manyLinks = [
      ...chapterLinks,
      ...Array.from({ length: 40 }, (_, index) => ({
        source: `p${index + 1}`,
        target: index % 2 ? 'c2' : 'c1',
        relationType: '属于',
      })),
    ]
    knowledgeApi.getRelationGraphData.mockResolvedValue({
      data: { nodes: manyNodes, links: manyLinks },
    })
    const wrapper = mount(KnowledgeGraphTab, { props: { courseId, mode: 'student' } })
    await flushPromises()

    const limit = wrapper.find('select[aria-label="知识点数量"]')
    expect(limit.exists()).toBe(true)
    expect((limit.element as HTMLSelectElement).value).toBe('100')
    expect(wrapper.findAll('.kg-node')).toHaveLength(47)

    await limit.setValue('30')
    await flushPromises()
    expect(wrapper.findAll('.kg-node')).toHaveLength(33)
    expect(wrapper.text()).toContain('33/47 节点')
    expect(wrapper.find('.kg-scope-row').text()).toContain('知识点前 30 个（共 44 个） + 3 个章节')

    await limit.setValue('all')
    await flushPromises()
    expect(wrapper.findAll('.kg-node')).toHaveLength(47)
  })

  it('全景图谱是独立的全量关系视图，切回后保留当前知识点数量范围', async () => {
    const wrapper = mountChapterGraph()
    await flushPromises()

    const panorama = findButton(wrapper, '全景')!
    const relations = findButton(wrapper, '全景图谱')!
    expect(panorama.classes()).toContain('is-active')
    expect(relations.classes()).not.toContain('is-active')
    expect(wrapper.find('.kg-panorama-stage').exists()).toBe(true)
    expect(wrapper.findAll('.kg-node')).toHaveLength(7)

    await relations.trigger('click')
    await flushPromises()

    expect(relations.classes()).toContain('is-active')
    expect(panorama.classes()).not.toContain('is-active')
    expect(wrapper.find('.kg-panorama-stage').exists()).toBe(false)
    expect(wrapper.find('.kg-echarts.is-relations').exists()).toBe(true)
    expect(wrapper.text()).toContain('7/7 节点 · 8/8 边')
    expect(wrapper.find('.kg-scope-row').text()).toContain('全景图谱 ·')
    expect(wrapper.find('.kg-scope-row').text()).toContain('8 条关系 · 拖拽平移，滚轮滚动页面')

    wrapper.findComponent(ChapterTreeSelect).vm.$emit('update:modelValue', 'c1')
    await flushPromises()
    expect(relations.classes()).toContain('is-active')
    expect(panorama.classes()).not.toContain('is-active')
    expect(wrapper.find('.kg-echarts.is-relations').exists()).toBe(true)
    expect(wrapper.find('.kg-scope-row').text()).toContain('全景图谱 ·')
    expect(wrapper.find('.kg-scope-row').text()).toContain('4 条关系')

    wrapper.findComponent(ChapterTreeSelect).vm.$emit('update:modelValue', '')
    await flushPromises()
    expect(wrapper.find('.kg-scope-row').text()).toContain('8 条关系')

    await panorama.trigger('click')
    await flushPromises()
    expect(panorama.classes()).toContain('is-active')
    expect(wrapper.find('.kg-panorama-stage').exists()).toBe(true)
    expect(wrapper.findAll('.kg-node')).toHaveLength(7)
  })

  it('全景章节目录默认收起子章节，圆形按钮只切换目录展开状态', async () => {
    knowledgeApi.getRelationGraphData.mockResolvedValue({
      data: {
        nodes: [
          { id: 'c4', name: '第4章 网络层', category: 'CHAPTER', importance: 10 },
          { id: 'c41', name: '4.1 网络层概念', category: 'CHAPTER', importance: 8 },
          { id: 'c411', name: '4.1.1 两种服务', category: 'CHAPTER', importance: 5 },
          { id: 'c5', name: '第5章 传输层', category: 'CHAPTER', importance: 9 },
        ],
        links: [
          { source: 'c41', target: 'c4', relationType: '包含章节' },
          { source: 'c411', target: 'c41', relationType: '包含章节' },
        ],
      },
    })
    const wrapper = mount(KnowledgeGraphTab, { props: { courseId, mode: 'student' } })
    await flushPromises()

    const index = wrapper.find('.kg-chapter-index')
    expect(wrapper.get('button[aria-label="聚焦章节"] .chapter-trigger-text').text()).toBe(
      '全部章节',
    )
    expect(index.text()).toContain('第4章 网络层')
    expect(index.text()).toContain('第5章 传输层')
    expect(index.text()).not.toContain('4.1 网络层概念')
    expect(index.findAll('.kg-chapter-index-toggle')).toHaveLength(1)

    const toggle = index.get('.kg-chapter-index-toggle')
    expect(toggle.attributes('aria-expanded')).toBe('false')
    expect(toggle.attributes('aria-label')).toBe('展开第4章 网络层的小章节')
    expect(toggle.text()).toBe('↓')
    await toggle.trigger('click')

    expect(index.text()).toContain('4.1 网络层概念')
    expect(index.text()).not.toContain('4.1.1 两种服务')
    expect(index.get('.kg-chapter-index-toggle').attributes('aria-expanded')).toBe('true')
    expect(index.get('.kg-chapter-index-toggle').text()).toBe('↑')
    expect(wrapper.get('button[aria-label="聚焦章节"] .chapter-trigger-text').text()).toBe(
      '全部章节',
    )

    const childToggle = index.get(
      '.kg-chapter-index-toggle[aria-label="展开4.1 网络层概念的小章节"]',
    )
    expect(childToggle.text()).toBe('↓')
    await childToggle.trigger('click')

    expect(index.text()).toContain('4.1.1 两种服务')
    expect(
      index.get('.kg-chapter-index-toggle[aria-label="收起4.1 网络层概念的小章节"]').text(),
    ).toBe('↑')
    expect(wrapper.get('button[aria-label="聚焦章节"] .chapter-trigger-text').text()).toBe(
      '全部章节',
    )

    const child = index
      .findAll('.kg-chapter-index-main')
      .find((node) => node.text().includes('4.1 网络层概念'))
    await child!.trigger('click')
    expect(wrapper.get('button[aria-label="聚焦章节"] .chapter-trigger-text').text()).toBe(
      '4.1 网络层概念',
    )
  })

  it('章节聚焦、搜索与重置共用同一套可见节点骨架', async () => {
    const wrapper = mountChapterGraph()
    await flushPromises()

    wrapper.findComponent(ChapterTreeSelect).vm.$emit('update:modelValue', 'c1')
    await flushPromises()
    expect(wrapper.findAll('.kg-node')).toHaveLength(4)
    expect(wrapper.text()).toContain('已聚焦「第1章 概述」')

    await wrapper.find('input[aria-label="查找知识点"]').setValue('信道')
    await flushPromises()
    expect(wrapper.find('.kg-search-results').text()).toContain('信道')
    expect(wrapper.text()).toContain('搜索“信道”')

    await wrapper.find('.kg-search-results button').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('已聚焦「信道」')

    const reset = wrapper.findAll('button').find((node) => node.text() === '重置筛选')
    await reset!.trigger('click')
    expect(wrapper.findAll('.kg-node')).toHaveLength(7)
  })

  it('点级资料多选批量：解绑只发已挂接的，绑定只发未挂接的', async () => {
    knowledgeApi.getLearningMap.mockResolvedValue({
      data: {
        resources: [
          { id: 11, fileName: 'tcp.pdf' },
          { id: 12, fileName: 'ip.pdf' },
          { id: 13, fileName: 'dns.pdf' },
        ],
      },
    })
    knowledgeApi.getPointResources.mockResolvedValue({
      data: [{ id: 11, fileName: 'tcp.pdf' }],
    })
    knowledgeApi.unbindPointResources.mockResolvedValue({ data: 1 })
    knowledgeApi.bindPointResources.mockResolvedValue({ data: { bound: 2, skipped: 0 } })

    const wrapper = mount(KnowledgeGraphTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()
    await wrapper.findAll('.kg-node')[0].trigger('click')
    await flushPromises()

    const rows = wrapper.findAll('.kg-point-resource-row')
    expect(rows).toHaveLength(3)
    expect(rows[0].text()).toContain('已挂接')
    expect(rows[1].text()).not.toContain('已挂接')

    await findButton(wrapper, '全选')!.trigger('click')
    await flushPromises()
    expect(findButton(wrapper, '解绑所选（1）')).toBeTruthy()
    expect(findButton(wrapper, '绑定所选（2）')).toBeTruthy()

    await findButton(wrapper, '解绑所选（1）')!.trigger('click')
    await flushPromises()
    expect(knowledgeApi.unbindPointResources).toHaveBeenCalledWith(1, ['11'])
    // 批量写成功后勾选必须清空，否则下一次操作会误带上一轮的选中集
    expect(findButton(wrapper, '解绑所选')!.attributes('disabled')).toBeDefined()

    await findButton(wrapper, '全选')!.trigger('click')
    await flushPromises()
    await findButton(wrapper, '绑定所选（2）')!.trigger('click')
    await flushPromises()
    expect(knowledgeApi.bindPointResources).toHaveBeenCalledWith(1, ['12', '13'])
    expect(toast).toHaveBeenCalledWith('已挂接 2 项资料', 'ok')
  })
})
