import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

/**
 * 成绩自动汇总（P0-7）前端交互测试。
 *
 * <p>覆盖两条新增能力：教师端「重新汇总」与维度手工录入；学生端「总评构成」卡片的展示。</p>
 */

/** 页头低频动作已收进「更多」菜单（2026-12-06 按钮收口）：先展开再取菜单项。 */
async function pickFromMore(wrapper: ReturnType<typeof mount>, label: string) {
  const trigger = wrapper.findAll('button').find((b) => b.text().includes('更多'))
  expect(trigger, '页头缺少「更多」按钮').toBeTruthy()
  await trigger!.trigger('click')
  const item = wrapper.findAll('.overflow-menu-item').find((b) => b.text() === label)
  expect(item, `「更多」菜单里缺少 ${label}`).toBeTruthy()
  return item!
}

const gradeApi = vi.hoisted(() => ({
  getGradePolicy: vi.fn(),
  saveGradePolicy: vi.fn(),
  saveGradeItem: vi.fn(),
  syncCourseGrades: vi.fn(),
  getMyFinalGrade: vi.fn(),
}))
vi.mock('@/features/assessment/api/grade', () => ({ ...gradeApi, default: gradeApi }))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
}))

const studentApi = vi.hoisted(() => ({
  getGrades: vi.fn(),
}))
vi.mock('@/features/assessment/api/student', () => ({ ...studentApi, default: studentApi }))

const submissionApi = vi.hoisted(() => ({
  getAllMySubmissions: vi.fn(),
}))
vi.mock('@/features/assessment/api/submission', () => ({ ...submissionApi, default: submissionApi }))

const currentStudent = vi.hoisted(() => ({ value: null as unknown }))

vi.mock('@/features/assessment/composables/useTeacherGrades', async () => {
  const { ref } = await import('vue')
  return {
    useTeacherGrades: () => ({
      loading: ref(false),
      searchText: ref(''),
      selectedCourseId: ref(1),
      courseList: ref([{ id: 1, name: '计算机网络' }]),
      overview: ref({ avgScore: null, maxScore: null, minScore: null, pendingCount: null }),
      gradeList: ref([]),
      pendingTasks: ref([]),
      pendingUnavailable: ref(false),
      loadNotice: ref(''),
      detailDialogVisible: ref(true),
      currentStudent: ref(currentStudent.value),
      filteredGradeList: ref([]),
      distributionOption: ref(null),
      hasDistribution: ref(false),
      loadCourseOptions: vi.fn(),
      loadGradeData: vi.fn(),
      refresh: vi.fn(),
      handleExport: vi.fn(),
      viewStudentDetail: vi.fn(),
      goToGrading: vi.fn(),
      getGradeTagType: vi.fn(),
    }),
  }
})

const toast = vi.hoisted(() => vi.fn())
vi.mock('../../../design/composables/ui', () => ({
  useUi: () => ({ toast }),
}))

import TeacherGradesView from '../views/TeacherGradesView.vue'
import GradesTab from '../../course/views/tabs/GradesTab.vue'

const stubs = {
  Modal: {
    props: ['open', 'title'],
    template: '<div v-if="open" class="modal-stub"><slot /><slot name="footer" /></div>',
  },
}

const envelope = (data: unknown) => ({ code: 200, message: 'ok', data })

const studentRow = {
  id: '1:45',
  studentId: 45,
  courseId: 1,
  studentNo: '20230001',
  studentName: '李昂',
  courseName: '计算机网络',
  homeworkScore: 80,
  examScore: 70,
  totalScore: 76,
  gradeLevel: '良好',
  needsGrading: false as const,
  submitTime: '',
  details: [
    {
      taskName: '日常',
      componentKey: 'usual',
      type: 'component' as const,
      score: null,
      weight: 30,
      contribution: null,
      graded: false,
      status: 'pending' as const,
    },
  ],
  warnings: [] as string[],
}

beforeEach(() => {
  vi.clearAllMocks()
  currentStudent.value = studentRow
  gradeApi.getGradePolicy.mockResolvedValue(
    envelope({ id: 580031, name: '默认方案', components: [] }),
  )
  gradeApi.saveGradeItem.mockResolvedValue(envelope({}))
  gradeApi.syncCourseGrades.mockResolvedValue(envelope({ students: 5, syncedDimensions: 10 }))
  gradeApi.getMyFinalGrade.mockResolvedValue(envelope({}))
  studentApi.getGrades.mockResolvedValue(envelope({ courses: [] }))
  submissionApi.getAllMySubmissions.mockResolvedValue(envelope([]))
})

describe('教师端 · 重新汇总成绩', () => {
  it('点击「重新汇总」调用课程级重算端点并提示汇总人数', async () => {
    const wrapper = mount(TeacherGradesView, { global: { stubs } })
    // 「重新汇总」属低频动作，已收进页头「更多」菜单（2026-12-06 按钮收口）
    const button = await pickFromMore(wrapper, '重新汇总')
    expect(button).toBeTruthy()

    await button!.trigger('click')
    await flushPromises()

    expect(gradeApi.syncCourseGrades).toHaveBeenCalledWith(1)
    expect(toast).toHaveBeenCalledWith(expect.stringContaining('已重新汇总'), 'ok')
  })

  it('重算失败时给出失败提示，不吞异常', async () => {
    gradeApi.syncCourseGrades.mockRejectedValue(new Error('boom'))
    const wrapper = mount(TeacherGradesView, { global: { stubs } })
    const button = await pickFromMore(wrapper, '重新汇总')

    await button!.trigger('click')
    await flushPromises()

    expect(toast).toHaveBeenCalledWith('重新汇总失败', 'danger')
  })
})

describe('教师端 · 维度手工录入', () => {
  it('录入未评分维度时按 policyId + studentId + componentKey 提交', async () => {
    const wrapper = mount(TeacherGradesView, { global: { stubs } })
    await flushPromises()

    const input = wrapper.find('input[aria-label="日常 得分"]')
    expect(input.exists()).toBe(true)
    await input.setValue('85')
    const saveButton = wrapper.findAll('.modal-stub button').find((b) => b.text() === '保存')
    await saveButton!.trigger('click')
    await flushPromises()

    expect(gradeApi.saveGradeItem).toHaveBeenCalledWith({
      policyId: 580031,
      studentId: 45,
      componentKey: 'usual',
      score: 85,
      remark: '教师手工录入',
    })
  })

  it('分数越界时拒绝提交并提示', async () => {
    const wrapper = mount(TeacherGradesView, { global: { stubs } })
    await flushPromises()

    const input = wrapper.find('input[aria-label="日常 得分"]')
    await input.setValue('150')
    const saveButton = wrapper.findAll('.modal-stub button').find((b) => b.text() === '保存')
    await saveButton!.trigger('click')
    await flushPromises()

    expect(gradeApi.saveGradeItem).not.toHaveBeenCalled()
    expect(toast).toHaveBeenCalledWith('请输入 0-100 之间的分数', 'warn')
  })
})

describe('学生端 · 总评构成', () => {
  it('展示各维度得分、权重、贡献分与方案总评', async () => {
    gradeApi.getMyFinalGrade.mockResolvedValue(
      envelope({
        finalScore: 82.5,
        components: [
          { key: 'usual', name: '日常', weight: 30, score: 90, contribution: 32.73, graded: true },
          { key: 'exam', name: '考试', weight: 40, score: 75, contribution: 27.27, graded: true },
          {
            key: 'assignment',
            name: '作业',
            weight: 30,
            score: null,
            contribution: 0,
            graded: false,
          },
        ],
        warnings: ['维度 作业 未评分，总评已按已评分维度权重合计 70% 归一化'],
      }),
    )
    studentApi.getGrades.mockResolvedValue(
      envelope({
        courses: [
          {
            courseId: 4178,
            courseName: '计算机网络',
            finalScore: 80,
            assignments: [
              {
                taskId: 1,
                submissionId: 11,
                title: '第一次作业',
                score: 90,
                maxScore: 100,
                status: 'GRADED',
                submittedAt: '2026-12-01 10:00:00',
              },
            ],
            exams: [],
          },
        ],
      }),
    )

    const wrapper = mount(GradesTab, {
      props: { role: 'student', courseId: 4178 },
      global: { stubs },
    })
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('总评构成')
    expect(text).toContain('82.5')
    expect(text).toContain('未评分')
    expect(text).toContain('归一化')
  })

  it('总评构成接口失败时不阻断成绩明细展示', async () => {
    gradeApi.getMyFinalGrade.mockRejectedValue(new Error('boom'))
    studentApi.getGrades.mockResolvedValue(
      envelope({
        courses: [
          {
            courseId: 4178,
            courseName: '计算机网络',
            finalScore: 80,
            assignments: [
              {
                taskId: 1,
                submissionId: 11,
                title: '第一次作业',
                score: 90,
                maxScore: 100,
                status: 'GRADED',
                submittedAt: '2026-12-01 10:00:00',
              },
            ],
            exams: [],
          },
        ],
      }),
    )

    const wrapper = mount(GradesTab, {
      props: { role: 'student', courseId: 4178 },
      global: { stubs },
    })
    await flushPromises()

    expect(wrapper.text()).not.toContain('总评构成')
    expect(wrapper.text()).toContain('第一次作业')
  })
})
