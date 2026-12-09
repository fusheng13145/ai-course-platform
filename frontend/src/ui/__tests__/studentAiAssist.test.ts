import { describe, expect, it, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'

const aiApi = vi.hoisted(() => ({
  weakPointsAnalysis: vi.fn(),
  learningAdvice: vi.fn(),
  qaAsk: vi.fn(),
  qaContinue: vi.fn(),
  qaStream: vi.fn(),
  getSessions: vi.fn(),
  getSessionDetail: vi.fn(),
  renameSession: vi.fn(),
  deleteSession: vi.fn(),
  essayCorrect: vi.fn(),
  essayPolish: vi.fn(),
  generateLearningPath: vi.fn(),
  listAssistants: vi.fn(),
  createAssistant: vi.fn(),
  updateAssistant: vi.fn(),
  deleteAssistant: vi.fn(),
}))
const courseApi = vi.hoisted(() => ({ getCourseById: vi.fn() }))
const resourceApi = vi.hoisted(() => ({
  getResourceList: vi.fn(),
  previewResource: vi.fn(),
}))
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
}))
const toast = vi.hoisted(() => vi.fn())
const dangerConfirm = vi.hoisted(() => ({ confirmDanger: vi.fn() }))
const router = vi.hoisted(() => ({ push: vi.fn(), replace: vi.fn() }))
vi.mock('vue-router', () => ({
  useRouter: () => router,
  useRoute: () => ({ query: {} }),
}))
const ragApi = vi.hoisted(() => ({
  ragListDocuments: vi.fn(),
  ragAddDocument: vi.fn(),
  ragBuildIndex: vi.fn(),
  ragClearIndex: vi.fn(),
  ragDeleteDocument: vi.fn(),
  ragUpdateDocument: vi.fn(),
}))

vi.mock('@/api/ai', () => ({ default: aiApi }))
vi.mock('@/api/course', () => ({ default: courseApi }))
vi.mock('@/api/resource', () => ({ default: resourceApi }))
vi.mock('@/api/knowledge', () => ({ default: knowledgeApi }))
vi.mock('@/utils/dangerConfirm', () => dangerConfirm)
vi.mock('@/api/rag', () => ragApi)
vi.mock('../composables/ui', () => ({ useUi: () => ({ toast }) }))
vi.mock('@/stores/auth', () => ({
  useAuthStore: () => ({ userId: 42, userName: '李昂', userAvatar: '/uploads/avatars/42.png' }),
}))

import AiCenterTab from '../views/course/tabs/AiCenterTab.vue'
import KnowledgeGraphTab from '../views/course/tabs/KnowledgeGraphTab.vue'
import ChapterTreeSelect from '../components/ChapterTreeSelect.vue'

const COURSE_ID = 4007
let courseId = COURSE_ID

/** 每次 qaStream 调用的入参与回调，测试用它按真实 SSE 顺序推事件 */
const streamCalls: {
  params: Record<string, unknown>
  handlers: {
    onToken?: (token: string) => void
    onSources?: (sources: unknown[]) => void
    onDone?: () => void
    onError?: (error: Error) => void
    onSession?: (sessionId: string) => void
  }
}[] = []

function latestStream() {
  return streamCalls[streamCalls.length - 1]
}

/** 模拟后端一帧一帧推：sessionId → token*n → sources → DONE */
async function finishStream(options: {
  sessionId?: string
  tokens?: string[]
  sources?: unknown[]
  error?: Error
}) {
  const call = latestStream()
  if (!call) throw new Error('qaStream 没有被调用')
  if (options.error) {
    call.handlers.onError?.(options.error)
  } else {
    if (options.sessionId) call.handlers.onSession?.(String(options.sessionId))
    for (const token of options.tokens ?? []) call.handlers.onToken?.(token)
    call.handlers.onSources?.(options.sources ?? [])
    call.handlers.onDone?.()
  }
  await flushPromises()
}

const findButton = (wrapper: ReturnType<typeof mount>, label: string) =>
  wrapper.findAll('button').find((node) => node.text().includes(label))

const tabLabels = (wrapper: ReturnType<typeof mount>) =>
  wrapper.findAll('[role="tab"]').map((node) => node.text())

beforeEach(() => {
  vi.resetAllMocks()
  dangerConfirm.confirmDanger.mockResolvedValue(true)
  streamCalls.length = 0
  aiApi.qaStream.mockImplementation((params, handlers) => {
    streamCalls.push({ params, handlers })
    return { abort: vi.fn() } as unknown as AbortController
  })
  courseId += 1
  aiApi.weakPointsAnalysis.mockResolvedValue({ data: [] })
  aiApi.learningAdvice.mockResolvedValue({ data: {} })
  aiApi.getSessions.mockResolvedValue({ data: [] })
  aiApi.renameSession.mockResolvedValue({ data: {} })
  aiApi.deleteSession.mockResolvedValue({ data: {} })
  aiApi.listAssistants.mockResolvedValue({
    data: [
      {
        id: 1,
        name: 'AI 助教',
        scope: 'DEFAULT',
        isDefault: 1,
        avatarUrl: null,
        temperature: 0.7,
        maxTokens: 2048,
        historyLimit: 20,
        enabled: 1,
        editable: false,
      },
    ],
  })
  ragApi.ragListDocuments.mockResolvedValue({ data: { data: [] } })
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

describe('学生侧 AI 助教：复用教师端真接口，只裁教师专属动作', () => {
  it('学生端不用页签：学习工具变成输入框上方的提问模板；teacher 端保留六项页签', async () => {
    const student = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    expect(student.text()).toContain('AI 学习助手')
    // 学生端没有 role=tab，三个工具以快捷提问按钮出现
    expect(tabLabels(student)).toEqual([])
    const chips = student.findAll('.quick-chip')
    expect(chips.map((node) => node.text())).toEqual(['薄弱点分析', '学习建议', '学习路径'])
    expect(student.findAll('.quick-prompts')).toHaveLength(1)

    const teacher = mount(AiCenterTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()
    expect(tabLabels(teacher)).toContain('作文批改')
    expect(tabLabels(teacher)).toContain('课程语料')
    expect(teacher.find('.quick-chip').exists()).toBe(false)
    expect(teacher.text()).toContain('AI 助教')
  })

  it('两端都不在挂载时预拉洞察；教师进入页签才发对应请求', async () => {
    mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    expect(aiApi.weakPointsAnalysis).not.toHaveBeenCalled()
    expect(aiApi.learningAdvice).not.toHaveBeenCalled()

    const teacher = mount(AiCenterTab, { props: { courseId: courseId + 1, mode: 'teacher' } })
    await flushPromises()
    // 挂载不预拉：避免两次真实 LLM 调用占满本地单并发队列
    expect(aiApi.weakPointsAnalysis).not.toHaveBeenCalled()
    expect(aiApi.learningAdvice).not.toHaveBeenCalled()

    await findButton(teacher, '薄弱点分析')!.trigger('click')
    await flushPromises()
    expect(aiApi.weakPointsAnalysis).toHaveBeenCalledWith({ courseId: courseId + 1 })
    expect(aiApi.learningAdvice).not.toHaveBeenCalled()

    await findButton(teacher, '学习建议')!.trigger('click')
    await flushPromises()
    expect(aiApi.learningAdvice).toHaveBeenCalledWith({ courseId: courseId + 1 })
  })

  it('点「薄弱点分析」只把模板填进输入框并聚焦，不自动发送', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    const chip = wrapper.findAll('.quick-chip').find((node) => node.text().includes('薄弱点分析'))
    await chip!.trigger('click')
    await flushPromises()

    const textarea = wrapper.find<HTMLTextAreaElement>('.composer-input')
    expect(textarea.element.value).toBe(
      '请帮我分析一下我在《计算机网络》各章节的薄弱点，并说明判断依据。',
    )
    expect(aiApi.qaAsk).not.toHaveBeenCalled()
    expect(wrapper.findAll('.turn')).toHaveLength(0)
  })

  it('三类模板各自带上真实课程名，且都能覆盖上一次的草稿', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    const textarea = wrapper.find<HTMLTextAreaElement>('.composer-input')
    const chipOf = (label: string) =>
      wrapper.findAll('.quick-chip').find((node) => node.text().includes(label))!

    await chipOf('学习建议').trigger('click')
    await flushPromises()
    expect(textarea.element.value).toContain('《计算机网络》')
    expect(textarea.element.value).toContain('学习建议')

    await chipOf('学习路径').trigger('click')
    await flushPromises()
    expect(textarea.element.value).toContain('《计算机网络》')
    expect(textarea.element.value).toContain('学习路径')
    expect(aiApi.qaAsk).not.toHaveBeenCalled()
  })

  it('学生端默认进欢迎态：给出课程名与可点击的提问建议', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    expect(wrapper.text()).toContain('你好，我是你的 AI 学习助手')
    expect(wrapper.text()).toContain('计算机网络')
    const suggestions = wrapper.findAll('.suggest-item')
    expect(suggestions).toHaveLength(4)
    expect(suggestions[0].text()).toBe('帮我梳理本课程的核心知识点')
  })

  it('空历史显示「暂无历史对话」，且不编造条目', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    expect(wrapper.text()).toContain('暂无历史对话')
    expect(wrapper.findAll('.side-item')).toHaveLength(0)
  })

  it('点建议即走真实流式：首帧建会话，token 逐段拼成回答与出处', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()

    await wrapper.findAll('.suggest-item')[1].trigger('click')
    await flushPromises()

    expect(aiApi.qaStream).toHaveBeenCalledWith(
      { courseId, question: '这个概念可以举例说明吗？', sessionId: undefined, assistantId: 1 },
      expect.any(Object),
    )
    await finishStream({
      sessionId: '901',
      tokens: ['**先讲**', '分层。'],
      sources: [{ documentName: '第 1 章' }],
    })

    expect(wrapper.findAll('.turn-user')).toHaveLength(1)
    // 模型返回的 **加粗** 标记不直接暴露给用户
    expect(wrapper.find('.turn-ai .turn-text').text()).toBe('先讲分层。')
    expect(wrapper.find('.turn-ai .turn-text').text()).not.toContain('**')
    // 资料出处按 sources 展开，不存在的出处不渲染
    expect(wrapper.text()).toContain('引用 1')
  })

  it('点引用：打开资料预览并把命中片段置顶，省去在整份资料里翻找', async () => {
    resourceApi.getResourceList.mockResolvedValue({ data: [{ id: 9, fileName: '第1章.pdf' }] })
    resourceApi.previewResource.mockResolvedValue(
      new Blob([JSON.stringify({ message: '该格式不支持预览' })], { type: 'application/json' }),
    )

    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    await wrapper.find('textarea').setValue('TCP 三次握手是什么')
    await wrapper.find('.composer-send').trigger('click')
    await flushPromises()
    await finishStream({
      sessionId: '907',
      tokens: ['三次握手用于同步序号。'],
      sources: [
        {
          documentName: '[资源]第1章.pdf',
          snippet: 'TCP 建立连接需要交换三个报文段。',
        },
      ],
    })
    await flushPromises()

    await wrapper.find('.src-item').trigger('click')
    await flushPromises()

    expect(resourceApi.getResourceList).toHaveBeenCalledWith(courseId)
    expect(document.body.textContent).toContain('引用片段')
    expect(document.body.textContent).toContain('TCP 建立连接需要交换三个报文段。')
  })

  it('用户头像取登录信息，AI 头像固定用大肥鱼助教', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    await wrapper.find('textarea').setValue('分层是什么')
    await wrapper.find('.composer-send').trigger('click')
    await flushPromises()
    await finishStream({ sessionId: '906', tokens: ['回答。'] })

    // /uploads/** 必须经 /api 静态映射访问，否则浏览器拿不到图片
    expect(wrapper.find('.turn-user .user-avatar img').attributes('src')).toBe(
      '/api/uploads/avatars/42.png',
    )
    expect(wrapper.find('.turn-ai .ai-avatar img').exists()).toBe(true)
  })

  it('重新进入页面：按课程拉到历史会话，点开后回放服务端消息正文', async () => {
    aiApi.getSessions.mockResolvedValue({
      data: {
        data: [
          {
            sessionId: '777',
            title: '上次问的分层',
            courseId,
            updatedAt: '2026-11-20T10:00:00',
            lastMessage: '上次的回答',
          },
          // 他课会话不能混进本课程历史
          { sessionId: '888', title: '别的课', courseId: courseId + 99 },
        ],
      },
    })
    aiApi.getSessionDetail.mockResolvedValue({
      data: {
        data: {
          sessionId: '777',
          title: '上次问的分层',
          messages: [
            { role: 'user', content: '上次我问了什么？' },
            { role: 'assistant', content: '上次你问的是协议分层。' },
          ],
        },
      },
    })
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()

    expect(wrapper.findAll('.side-item')).toHaveLength(1)
    // 重进页面不应停在欢迎态：最近一条本课程会话自动回放
    expect(aiApi.getSessionDetail).toHaveBeenCalledWith('777')
    expect(wrapper.text()).toContain('上次你问的是协议分层。')
    await wrapper.find('.side-item').trigger('click')
    await flushPromises()

    expect(aiApi.getSessionDetail).toHaveBeenCalledWith('777')
    expect(wrapper.text()).toContain('上次你问的是协议分层。')
    expect(wrapper.findAll('.turn-user')).toHaveLength(1)
  })

  it('会话可原地重命名：提交后调 PUT 并立即更新侧栏标题', async () => {
    aiApi.getSessions.mockResolvedValue({
      data: {
        data: [{ sessionId: '701', title: '旧标题', courseId, updatedAt: '2026-12-09T10:00:00' }],
      },
    })
    aiApi.getSessionDetail.mockResolvedValue({ data: { data: { sessionId: '701', messages: [] } } })
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()

    await wrapper.findAll('.side-menu-pop button')[0].trigger('click')
    await flushPromises()
    expect(wrapper.find('.side-rename').exists()).toBe(true)

    await wrapper.find('.side-rename .input').setValue('  新标题  ')
    await wrapper.find('.side-rename').trigger('submit')
    await flushPromises()

    expect(aiApi.renameSession).toHaveBeenCalledWith('701', '新标题')
    expect(wrapper.find('.side-item-title').text()).toBe('新标题')
  })

  it('删除会话先确认再调 DELETE；删掉当前会话后回到新对话', async () => {
    aiApi.getSessions.mockResolvedValue({
      data: {
        data: [{ sessionId: '702', title: '待删对话', courseId, updatedAt: '2026-12-09T10:00:00' }],
      },
    })
    aiApi.getSessionDetail.mockResolvedValue({ data: { data: { sessionId: '702', messages: [] } } })
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()

    await wrapper.findAll('.side-menu-pop button')[1].trigger('click')
    await flushPromises()

    expect(aiApi.deleteSession).toHaveBeenCalledWith('702')
    expect(wrapper.findAll('.side-item')).toHaveLength(0)
    expect(wrapper.text()).toContain('你好，我是你的 AI 学习助手')
  })

  it('打开旧会话不改侧栏顺序，只有发送新消息才把它提到最前', async () => {
    const now = Date.now()
    aiApi.getSessions.mockResolvedValue({
      data: {
        data: [
          {
            sessionId: 'older',
            title: '较早的会话',
            courseId,
            updatedAt: new Date(now - 3_600_000).toISOString(),
            lastMessage: '旧回答',
          },
          {
            sessionId: 'newer',
            title: '较新的会话',
            courseId,
            updatedAt: new Date(now - 60_000).toISOString(),
            lastMessage: '新回答',
          },
        ],
      },
    })
    aiApi.getSessionDetail.mockImplementation((sessionId: string) =>
      Promise.resolve({
        data: {
          data: {
            sessionId,
            title: sessionId === 'older' ? '较早的会话' : '较新的会话',
            messages: [
              { role: 'user', content: sessionId === 'older' ? '旧问题' : '新问题' },
              { role: 'assistant', content: sessionId === 'older' ? '旧回答' : '新回答' },
            ],
          },
        },
      }),
    )

    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    const titles = () => wrapper.findAll('.side-item-title').map((node) => node.text())
    expect(titles()).toEqual(['较新的会话', '较早的会话'])

    // 点开较早的会话只回填正文，排序位置必须保持不动
    await wrapper.findAll('.side-item')[1].trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('旧回答')
    expect(titles()).toEqual(['较新的会话', '较早的会话'])

    // 在这个旧会话里真正发出提问，才刷新最后对话时间并置顶
    await wrapper.find('textarea').setValue('继续问旧会话')
    await wrapper.find('.composer-send').trigger('click')
    await flushPromises()
    expect(titles()).toEqual(['较早的会话', '较新的会话'])
    expect(latestStream().params.sessionId).toBe('older')

    await finishStream({ sessionId: 'older', tokens: ['继续回答。'] })
  })

  it('同一会话继续追问沿用 sessionId，并把会话挂进侧栏', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()

    const input = wrapper.find('textarea')
    await input.setValue('什么是分层？')
    await input.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    await finishStream({ sessionId: '902', tokens: ['第一条回答。'] })

    await input.setValue('那协议呢？')
    await wrapper.find('.composer-send').trigger('click')
    await flushPromises()
    expect(latestStream().params.sessionId).toBe('902')

    await finishStream({ sessionId: '902', tokens: ['第二条回答。'] })

    expect(wrapper.findAll('.turn-ai')).toHaveLength(2)
    expect(wrapper.findAll('.side-item')).toHaveLength(1)
    expect(wrapper.find('.side-item-title').text()).toBe('什么是分层？')
  })

  it('「新对话」清空消息与会话，回到欢迎态', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    await wrapper.findAll('.suggest-item')[0].trigger('click')
    await flushPromises()
    await finishStream({ sessionId: '903', tokens: ['回答。'] })
    expect(wrapper.findAll('.turn')).toHaveLength(2)

    await wrapper.find('.side-new').trigger('click')
    await flushPromises()

    expect(wrapper.findAll('.turn')).toHaveLength(0)
    expect(wrapper.text()).toContain('你好，我是你的 AI 学习助手')
  })

  it('历史默认收起：顶栏补位「新对话」，展开抽屉后由侧栏承载', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()
    expect(wrapper.find('.top-new').exists()).toBe(true)

    await wrapper.find('.top-icon').trigger('click')
    await flushPromises()
    expect(wrapper.find('.top-new').exists()).toBe(false)
    expect(wrapper.find('.side-new').exists()).toBe(true)
  })

  it('失败提示优先后端原因（例如配额超限），不再一律说检查网络', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()

    await wrapper.find('textarea').setValue('配额用完了吗')
    await wrapper.find('.composer-send').trigger('click')
    await flushPromises()

    await finishStream({
      error: new Error('SSE 请求失败: HTTP 429 - 今日 AI 使用次数已达上限（100 次/日）'),
    })
    expect(wrapper.text()).toContain('今日 AI 使用次数已达上限')
    expect(wrapper.text()).not.toContain('请检查网络')
  })

  it('请求失败保留用户消息，只给错误与重试，不伪造 AI 回答', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()

    const input = wrapper.find('textarea')
    await input.setValue('会失败的问题')
    await wrapper.find('.composer-send').trigger('click')
    await flushPromises()

    await finishStream({ error: new Error('boom') })
    expect(wrapper.findAll('.turn-user')).toHaveLength(1)
    expect(wrapper.text()).toContain('回答失败，请稍后重试。')
    // 失败只留占位与重试入口，绝不伪造一条 AI 正文
    expect(wrapper.findAll('.turn-ai .turn-text')).toHaveLength(0)

    await wrapper.find('.mini-btn').trigger('click')
    await flushPromises()
    await finishStream({ sessionId: '904', tokens: ['重试成功。'] })
    expect(wrapper.text()).toContain('重试成功。')
    // 重试不重复插入用户消息
    expect(wrapper.findAll('.turn-user')).toHaveLength(1)
  })

  it('请求进行中禁用发送，避免重复提交', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()

    await wrapper.find('textarea').setValue('慢问题')
    await wrapper.find('.composer-send').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('正在思考…')
    // 生成中发送键切换为停止键：不再允许重复提交，但允许用户主动中断
    expect(wrapper.find('.composer-send[aria-label="发送"]').exists()).toBe(false)
    expect(wrapper.find('.composer-send[aria-label="停止生成"]').exists()).toBe(true)

    await finishStream({ sessionId: '905', tokens: ['慢回答。'] })
    expect(wrapper.text()).toContain('慢回答。')
  })

  it('知识图谱 student 模式隐藏「同步到引擎」，teacher 模式保留', async () => {
    const student = mount(KnowledgeGraphTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    expect(findButton(student, '同步到引擎')).toBeUndefined()
    expect(findButton(student, '重载图谱')).toBeTruthy()

    const teacher = mount(KnowledgeGraphTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()
    expect(findButton(teacher, '同步到引擎')).toBeTruthy()
  })

  it('学生点节点：按当前学生拉掌握度并在卡片上显示', async () => {
    const wrapper = mount(KnowledgeGraphTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    const node = wrapper.findAll('.kg-node')[0]
    await node.trigger('click')
    await flushPromises()
    expect(knowledgeApi.getMastery).toHaveBeenCalledWith(1, 42)
    expect(wrapper.text()).toContain('我的掌握度')
    expect(wrapper.text()).toContain('78 分')
  })

  it('学生选中知识点后可从卡片进入教材、资料、专项练习和 AI，并携带 point 参数', async () => {
    const wrapper = mount(KnowledgeGraphTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    await wrapper.findAll('.kg-node')[0].trigger('click')
    await flushPromises()

    const actions = wrapper.find('.kg-study-actions')
    expect(actions.exists()).toBe(true)
    expect(actions.findAll('button').map((node) => node.text())).toEqual([
      '读教材',
      '看资料',
      '做练习',
      '问 AI',
    ])

    await findButton(wrapper, '读教材')!.trigger('click')
    expect(router.push).toHaveBeenCalledWith({
      path: `/student/courses/${courseId}/chapters`,
      query: { point: '1' },
    })

    await findButton(wrapper, '做练习')!.trigger('click')
    expect(router.push).toHaveBeenCalledWith({
      path: `/student/courses/${courseId}/practice`,
      query: { point: '1' },
    })
  })

  it('教师选中知识点后进入现有题库页，不跳转到不存在的教师练习页', async () => {
    const wrapper = mount(KnowledgeGraphTab, {
      props: { courseId, mode: 'teacher' },
    })
    await flushPromises()
    await wrapper.findAll('.kg-node')[0].trigger('click')
    await flushPromises()

    expect(findButton(wrapper, '去题库')).toBeTruthy()
    expect(findButton(wrapper, '做练习')).toBeUndefined()
    await findButton(wrapper, '去题库')!.trigger('click')
    expect(router.push).toHaveBeenCalledWith({
      path: `/teacher/courses/${courseId}/bank`,
      query: { point: '1' },
    })
  })

  it('教师模式不拉掌握度（该读数只面向学生本人）', async () => {
    const wrapper = mount(KnowledgeGraphTab, {
      props: { courseId, mode: 'teacher' },
    })
    await flushPromises()
    await wrapper.findAll('.kg-node')[0].trigger('click')
    await flushPromises()
    expect(knowledgeApi.getMastery).not.toHaveBeenCalled()
    expect(wrapper.text()).not.toContain('我的掌握度')
  })

  it('无作答证据：显示未评估并说明原因，不用“暂无数据”占位', async () => {
    knowledgeApi.getMastery.mockResolvedValue({
      data: {
        score: null,
        level: '未评估',
        answered: false,
        totalQuestions: 2,
        answeredQuestions: 0,
        note: '该知识点暂无作答记录',
      },
    })
    const wrapper = mount(KnowledgeGraphTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    await wrapper.findAll('.kg-node')[0].trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('我的掌握度 未评估')
    const chip = wrapper.findAll('.chip').find((node) => node.text().includes('我的掌握度'))
    expect(chip?.attributes('title')).toContain('该知识点暂无作答记录')
    expect(wrapper.text()).not.toContain('暂无数据')
  })
})

describe('教师端 AI 助教：与学生端同一工作区骨架', () => {
  it('两端共用 ai-shell / 历史侧栏 / 顶栏 / 输入区，教师端多出能力页签', async () => {
    const student = mount(AiCenterTab, { props: { courseId, mode: 'student' } })
    await flushPromises()
    const teacher = mount(AiCenterTab, { props: { courseId: courseId + 1, mode: 'teacher' } })
    await flushPromises()

    for (const wrapper of [student, teacher]) {
      expect(wrapper.find('.ai-shell').exists()).toBe(true)
      expect(wrapper.find('.ai-side').exists()).toBe(true)
      expect(wrapper.find('.ai-top').exists()).toBe(true)
      expect(wrapper.find('.composer-box').exists()).toBe(true)
      expect(wrapper.find('.side-label').text()).toBe('历史对话')
    }
    expect(student.find('.ai-tabs').exists()).toBe(false)
    expect(teacher.find('.ai-tabs').exists()).toBe(true)
    expect(teacher.find('.ai-top-title b').text()).toBe('AI 助教')
    expect(student.find('.ai-top-title b').text()).toBe('AI 学习助手')
  })

  it('教师端欢迎态给教师向提问建议，六项页签与顺序不变', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()
    expect(wrapper.text()).toContain('你好，我是你的 AI 助教')
    expect(wrapper.findAll('.suggest-item')).toHaveLength(4)
    expect(tabLabels(wrapper)).toEqual([
      '智能答疑',
      '薄弱点分析',
      '学习建议',
      '作文批改',
      '学习路径',
      '课程语料',
    ])
  })

  it('切到每个能力页签都保留原动作；输入区只在智能答疑出现', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()
    const go = async (label: string) => {
      const tab = wrapper.findAll('[role="tab"]').find((node) => node.text() === label)
      await tab!.trigger('click')
      await flushPromises()
    }

    await go('薄弱点分析')
    expect(wrapper.find('.panel-head').text()).toContain('薄弱点分析')
    expect(findButton(wrapper, '重新分析')).toBeTruthy()
    expect(wrapper.find('.composer-box').exists()).toBe(false)

    await go('学习建议')
    expect(findButton(wrapper, '重新生成')).toBeTruthy()

    await go('作文批改')
    expect(findButton(wrapper, '批改')).toBeTruthy()
    expect(findButton(wrapper, '润色并回填')).toBeTruthy()

    await go('学习路径')
    expect(findButton(wrapper, '生成路径')).toBeTruthy()

    await go('智能答疑')
    expect(wrapper.find('.composer-box').exists()).toBe(true)
  })

  it('课程语料在同一工作区内保留刷新/新增/重建/清空四个动作', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()
    const tab = wrapper.findAll('[role="tab"]').find((node) => node.text() === '课程语料')
    await tab!.trigger('click')
    await flushPromises()

    expect(wrapper.find('.corpus-head h2').text()).toContain('知识库文档')
    for (const label of ['刷新', '重建索引', '清空索引', '新增文档']) {
      expect(findButton(wrapper, label), label).toBeTruthy()
    }
    expect(wrapper.text()).toContain('本课程还没有语料文档')
  })

  it('教师端答疑与学生端共用同一流式链路，回答与会话都落在侧栏', async () => {
    const wrapper = mount(AiCenterTab, { props: { courseId, mode: 'teacher' } })
    await flushPromises()

    await wrapper.find('textarea.composer-input').setValue('本章难点是什么？')
    await wrapper.find('.composer-send').trigger('click')
    await flushPromises()

    expect(aiApi.qaStream).toHaveBeenCalledWith(
      { courseId, question: '本章难点是什么？', sessionId: undefined, assistantId: 1 },
      expect.any(Object),
    )
    await finishStream({ sessionId: '911', tokens: ['教师回答。'] })
    expect(wrapper.findAll('.turn-ai')).toHaveLength(1)
    expect(wrapper.findAll('.side-item')).toHaveLength(1)
    expect(wrapper.find('.side-item-title').text()).toBe('本章难点是什么？')
  })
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
})
