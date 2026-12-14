import { describe, expect, it, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'

const api = vi.hoisted(() => ({
  getAllExamPapers: vi.fn(),
  getAllExamPapersByCourse: vi.fn(),
  getMyExamSessions: vi.fn(),
  getExamPaperById: vi.fn(),
  getMyExamSession: vi.fn(),
  startExam: vi.fn(),
  getExamQuestions: vi.fn(),
  getSessionQuestions: vi.fn(),
  getRemainingTime: vi.fn(),
  submitExam: vi.fn(),
  getExamResult: vi.fn(),
  getScoreReport: vi.fn(),
  autoSaveAnswers: vi.fn(),
}))
vi.mock('@/features/assessment/api/exam', () => ({ default: api }))

const toast = vi.hoisted(() => vi.fn())
vi.mock('../../../design/composables/ui', () => ({ useUi: () => ({ toast }) }))

const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({
  useRoute: () => ({ params: { paperId: '7100' } }),
  useRouter: () => ({ push }),
}))

import ExamRoomView from '../views/ExamRoomView.vue'

const stubs = {
  Modal: {
    props: ['open', 'title'],
    template: '<div v-if="open" class="modal-stub"><slot /><slot name="footer" /></div>',
  },
}

function mountRoom() {
  return mount(ExamRoomView, { global: { stubs } })
}

/** 同时设置试卷级与会话级题目 mock：有会话后作答页走会话接口（W-07）。 */
function mockQuestions(data: unknown) {
  api.getExamQuestions.mockResolvedValue({ data })
  api.getSessionQuestions.mockResolvedValue({ data })
}

beforeEach(() => {
  vi.clearAllMocks()
  api.getExamPaperById.mockResolvedValue({
    data: { id: 7100, title: '期中测验', courseId: 4007, duration: 30, isPublished: true },
  })
  api.getMyExamSessions.mockResolvedValue({ data: [] })
  api.getAllExamPapers.mockResolvedValue({ data: [] })
  api.getMyExamSession.mockResolvedValue({ data: null })
  api.startExam.mockResolvedValue({ data: { id: 999, status: 'STARTED' } })
  api.getRemainingTime.mockResolvedValue({ data: 1800 })
  api.autoSaveAnswers.mockResolvedValue({ data: {} })
  api.submitExam.mockResolvedValue({ data: { totalScore: 85 } })
  api.getExamResult.mockResolvedValue({ data: { totalScore: 85, percentage: 85 } })
  const questions = [
    {
      id: 7001,
      type: 'SINGLE_CHOICE',
      content: '网络层协议?',
      options: '["HTTP","IP","TCP","ARP"]',
      score: 5,
    },
    {
      id: 7002,
      type: 'MULTIPLE_CHOICE',
      content: '属于路由协议?',
      options: '["RIP","OSPF","BGP","SMTP"]',
    },
  ]
  api.getExamQuestions.mockResolvedValue({ data: questions })
  // W-07：作答页有会话后走会话级接口；无 optionOrder 时应与试卷级接口等价
  api.getSessionQuestions.mockResolvedValue({ data: questions })
})

describe('沉浸式答题页', () => {
  it('进入即开考并渲染题目与倒计时', async () => {
    const wrapper = mountRoom()
    await flushPromises()

    expect(api.startExam).toHaveBeenCalledWith(7100)
    expect(wrapper.text()).toContain('期中测验')
    expect(wrapper.text()).toContain('网络层协议')
    expect(wrapper.find('.timer').exists()).toBe(true)
    wrapper.unmount()
  })

  it('W-07：走会话接口取题，按 optionOrder 渲染乱序选项并提交展示位字母', async () => {
    // mock 直接给归一化后的形态（真实链路中由 normalizeSessionQuestions 完成重排）
    mockQuestions([
      {
        id: 7101,
        type: 'SINGLE_CHOICE',
        content: '乱序题',
        options: JSON.stringify(['错误2', '错误1', '错误3', '正确项']),
        score: 5,
        displayOrder: [2, 0, 3, 1],
      },
    ])

    const wrapper = mountRoom()
    await flushPromises()

    // 确实走了会话级接口
    expect(api.getSessionQuestions).toHaveBeenCalledWith(999)
    // 选项按展示位重排：第 0 项显示原题下标 2 的内容
    const labels = wrapper.findAll('.q-options label')
    expect(labels[0].text()).toContain('错误2')
    expect(labels[1].text()).toContain('错误1')
    expect(labels[3].text()).toContain('正确项')

    // 学生按看到的顺序点第 4 项（展示位 D），提交的是展示位字母 D
    await wrapper.findAll('.q-options input')[3].setValue(true)
    await wrapper.findAll('.sheet-foot button').at(-1)?.trigger('click')
    await flushPromises()
    const confirm = wrapper.findAll('.modal-stub button')
    await confirm[confirm.length - 1].trigger('click')
    await flushPromises()

    expect(api.submitExam.mock.calls[0][1].answers).toEqual({ '7101': 'D' })
    wrapper.unmount()
  })

  it('存在 STARTED 会话时恢复作答，不新建会话', async () => {
    api.getMyExamSession.mockResolvedValue({
      data: { id: 555, status: 'STARTED', answers: '{"7001":"C"}' },
    })

    const wrapper = mountRoom()
    await flushPromises()

    expect(api.startExam).not.toHaveBeenCalled()
    expect(toast).toHaveBeenCalledWith('已恢复上次未完成的作答，请继续答题', 'ok')
    const checked = wrapper.findAll('.q-options input')[2].element as HTMLInputElement
    expect(checked.checked).toBe(true)
    wrapper.unmount()
  })

  it('交卷载荷：多选题是字母数组，作答体不是数组', async () => {
    const wrapper = mountRoom()
    await flushPromises()

    await wrapper.findAll('.q-options input')[1].setValue(true) // 第 1 题选 B
    await wrapper.findAll('.qnav-btn')[1].trigger('click')
    await wrapper.findAll('.q-options input')[1].setValue(true) // 多选 B
    await wrapper.findAll('.q-options input')[2].setValue(true) // 多选 C
    expect(wrapper.text()).toContain('已作答 2 / 2')

    await wrapper.findAll('.sheet-foot button').at(-1)?.trigger('click') // 交卷
    await flushPromises()
    const confirm = wrapper.findAll('.modal-stub button')
    await confirm[confirm.length - 1].trigger('click')
    await flushPromises()

    expect(api.submitExam).toHaveBeenCalledTimes(1)
    const [sid, body] = api.submitExam.mock.calls[0]
    expect(sid).toBe(999)
    expect(body.answers).toEqual({ '7001': 'B', '7002': ['B', 'C'] })
    expect(Array.isArray(body.answers)).toBe(false)
    expect(wrapper.text()).toContain('85')
    wrapper.unmount()
  })

  it('填空题按题干占位符渲染多空输入，交卷按分隔符合并', async () => {
    mockQuestions([
      {
        id: 7003,
        type: 'FILL_BLANK',
        content: 'TCP 建立连接需要 __ 次握手，断开需要 __ 次挥手',
        options: '[]',
        score: 10,
      },
    ])

    const wrapper = mountRoom()
    await flushPromises()

    expect(wrapper.find('.q-head .chip').text()).toBe('填空题')
    const inputs = wrapper.findAll('.q-fill input')
    expect(inputs.length).toBe(2)

    await inputs[0].setValue('三')
    await inputs[1].setValue('四')
    expect(wrapper.text()).toContain('已作答 1 / 1')

    await wrapper.findAll('.sheet-foot button').at(-1)?.trigger('click')
    await flushPromises()
    const confirm = wrapper.findAll('.modal-stub button')
    await confirm[confirm.length - 1].trigger('click')
    await flushPromises()

    expect(api.submitExam.mock.calls[0][1].answers).toEqual({ '7003': '三；四' })
    wrapper.unmount()
  })

  it('论述题提供多行输入并计入已作答', async () => {
    mockQuestions([
      {
        id: 7004,
        type: 'ESSAY',
        content: '简述 Python 中列表与元组的区别及各自适用场景',
        options: '[]',
        score: 10,
      },
    ])

    const wrapper = mountRoom()
    await flushPromises()

    expect(wrapper.find('.q-head .chip').text()).toBe('论述题')
    const textarea = wrapper.find('textarea.q-text')
    expect(textarea.exists()).toBe(true)
    expect(textarea.attributes('rows')).toBe('8')

    await textarea.setValue('列表可变、元组不可变；元组可作字典键')
    expect(wrapper.text()).toContain('已作答 1 / 1')
    wrapper.unmount()
  })

  it('恢复作答时多空填空逐空回填', async () => {
    api.getMyExamSession.mockResolvedValue({
      data: { id: 556, status: 'STARTED', answers: '{"7003":"三；四"}' },
    })
    mockQuestions([
      {
        id: 7003,
        type: 'FILL_BLANK',
        content: 'TCP 建立连接需要 __ 次握手，断开需要 __ 次挥手',
        options: '[]',
        score: 10,
      },
    ])

    const wrapper = mountRoom()
    await flushPromises()

    const inputs = wrapper.findAll('.q-fill input')
    expect(inputs.length).toBe(2)
    expect((inputs[0].element as HTMLInputElement).value).toBe('三')
    expect((inputs[1].element as HTMLInputElement).value).toBe('四')
    wrapper.unmount()
  })

  it('未识别题型不静默：给出明示且不渲染作答控件', async () => {
    mockQuestions([{ id: 8001, type: 'UNKNOWN_TYPE', content: '异常题', options: '[]' }])

    const wrapper = mountRoom()
    await flushPromises()

    expect(wrapper.find('.callout.warn').text()).toContain('未识别的题型')
    expect(wrapper.findAll('.q-options input').length).toBe(0)
    wrapper.unmount()
  })

  it('开考被后端拒绝时展示错误而不是白屏', async () => {
    api.startExam.mockRejectedValueOnce(new Error('已达到最大尝试次数限制（1次）'))

    const wrapper = mountRoom()
    await flushPromises()

    expect(wrapper.find('.callout.danger').text()).toContain('未能进入考试')
    wrapper.unmount()
  })
})

describe('答题页样式纪律（源码级断言）', () => {
  // jsdom 不支持 :has，选中态只能在浏览器生效；这里钉住 scoped 样式里
  // 必须存在的规则与降级块，防止后续改样式时把可读性关键态删掉。
  const SOURCE = readFileSync(join(__dirname, '../views/ExamRoomView.vue'), 'utf8')
  const STYLE = SOURCE.slice(SOURCE.indexOf('<style scoped>'))

  it('单选/多选选项有选中态与键盘焦点环', () => {
    expect(STYLE).toContain('.q-options label:has(input:checked)')
    expect(STYLE).toContain('.q-options label:focus-within')
    expect(STYLE).toMatch(/\.q-options label:has\(input:checked\)\s*\{[^}]*--accent/)
  })

  it('倒计时在剩余不足时用危险色胶囊，题目导航有 hover 与焦点环', () => {
    expect(STYLE).toMatch(/\.timer\.warn\s*\{[^}]*--danger-soft/)
    expect(STYLE).toMatch(/\.qnav-btn:hover\s*\{/)
    expect(STYLE).toMatch(/\.qnav-btn:focus-visible\s*\{[^}]*--focus/)
    expect(STYLE).toContain('@media (prefers-reduced-motion: reduce)')
  })

  it('阴性对照：样式缺失时断言必须判红', () => {
    const bare = '<style scoped>.x { color: red; }</style>'
    expect(bare.includes('.q-options label:has(input:checked)')).toBe(false)
    expect(/\.timer\.warn\s*\{[^}]*--danger-soft/.test(bare)).toBe(false)
  })
})
