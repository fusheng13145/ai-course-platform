import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'

const studentApi = vi.hoisted(() => ({
  getPendingAssignments: vi.fn(),
  getCompletedAssignments: vi.fn(),
  getAllMyCourses: vi.fn(),
  getGrades: vi.fn(),
}))
const taskApi = vi.hoisted(() => ({ getTaskById: vi.fn() }))
const authApi = vi.hoisted(() => ({
  updateCurrentUser: vi.fn(),
  changePassword: vi.fn(),
}))
const userApi = vi.hoisted(() => ({ getProfile: vi.fn() }))
const xlsxExport = vi.hoisted(() => ({ downloadXlsx: vi.fn() }))
const router = vi.hoisted(() => ({
  push: vi.fn(),
  // resolve 只用于拼新标签页 href；测试里原样返回路径
  resolve: vi.fn((to: string) => ({ href: to })),
}))
// 课程任务行在新标签页打开前会镜像登录态；单测里不需要真 pinia，替身即可
const authStore = vi.hoisted(() => ({ mirrorUserForNewTab: vi.fn() }))

const uiState = vi.hoisted(() => ({
  toast: vi.fn(),
  setTheme: vi.fn(),
  theme: null as unknown as { value: 'light' | 'dark' },
  role: null as unknown as { value: string },
  auth: {
    user: {} as Record<string, unknown>,
    userId: 11 as number | null,
    resetAuthState: vi.fn(),
  },
}))

vi.mock('@/features/course/api/student', () => ({ ...studentApi, default: studentApi }))
vi.mock('@/features/assessment/api/student', () => ({ ...studentApi, default: studentApi }))
vi.mock('@/features/learning/api/student', () => ({ ...studentApi, default: studentApi }))
vi.mock('@/features/analytics/api/student', () => ({ ...studentApi, default: studentApi }))
vi.mock('@/features/assessment/api/task', () => ({ default: taskApi }))
vi.mock('@/shared/api/auth', () => ({ default: authApi }))
vi.mock('@/features/admin/api/user', () => ({ default: userApi }))
vi.mock('@/shared/utils/xlsxExport', () => xlsxExport)
vi.mock('@/shared/stores/auth', () => ({ useAuthStore: () => authStore }))
vi.mock('vue-router', () => ({
  useRouter: () => ({ push: router.push, resolve: router.resolve }),
}))

// ui 组合式函数持有共享 ref：主题开关与角色必须给真 ref，否则模板不会更新
vi.mock('../../design/composables/ui', async () => {
  const { ref } = await import('vue')
  uiState.theme = ref<'light' | 'dark'>('light')
  uiState.role = ref('student')
  return {
    useUi: () => ({
      toast: uiState.toast,
      setTheme: uiState.setTheme,
      theme: uiState.theme,
      role: uiState.role,
      auth: uiState.auth,
    }),
  }
})

import TasksBody from '../../features/assessment/views/TasksBody.vue'
import AcademicBody from '../../features/learning/views/AcademicBody.vue'
import ProfileBody from '../../features/identity/views/ProfileBody.vue'
import { pageDef } from '../navigation/nav'
import { specialBodyLoader } from '../specials'

const envelope = (data: unknown) => ({ code: 200, message: 'ok', data })

async function settle() {
  await flushPromises()
  await flushPromises()
}

function mountTasks(): VueWrapper {
  return mount(TasksBody)
}
function mountAcademic(): VueWrapper {
  return mount(AcademicBody)
}
function mountProfile(): VueWrapper {
  return mount(ProfileBody, {
    global: {
      stubs: {
        Modal: {
          props: ['open', 'title'],
          template: '<div v-if="open" class="modal-stub"><slot /><slot name="footer" /></div>',
        },
      },
    },
  })
}

function findButton(wrapper: VueWrapper, label: string) {
  return wrapper.findAll('button').find((node) => node.text().includes(label))
}

const COURSE_A = { id: 4007, name: '计算机网络' }
const COURSE_B = { id: 4008, name: '数据结构' }

const pendingFixtures = [
  { id: 9001, courseId: 4007, title: '实验一报告', dueDate: '2099-01-01T10:00:00' },
  { id: 9002, courseId: 4008, title: '图论习题', dueDate: '2099-02-01T10:00:00' },
]

const completedFixtures = [
  {
    id: 5501,
    taskId: 9003,
    status: 'GRADED',
    score: 88,
    submittedAt: '2026-10-01T10:00:00',
    attemptNumber: 1,
  },
  {
    id: 5502,
    taskId: 9004,
    status: 'SUBMITTED',
    submittedAt: '2026-10-02T11:00:00',
    attemptNumber: 1,
  },
]

const courseTaskFixtures: Record<number, Record<string, unknown>[]> = {
  4007: [
    {
      id: 9003,
      courseId: 4007,
      title: '实验二报告',
      dueDate: '2026-09-20T23:59:00',
      maxScore: 100,
    },
  ],
  4008: [
    { id: 9004, courseId: 4008, title: '期中作业', dueDate: '2026-09-25T23:59:00', maxScore: 50 },
  ],
}

const taskFixtures: Record<number, Record<string, unknown>> = Object.fromEntries(
  Object.values(courseTaskFixtures)
    .flat()
    .map((task) => [Number(task.id), task]),
)

function mockTaskDetailsById() {
  taskApi.getTaskById.mockImplementation((id: number) =>
    Promise.resolve(envelope(taskFixtures[id] ?? null)),
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  uiState.theme.value = 'light'
  uiState.role.value = 'student'
  uiState.auth.user = {
    id: 11,
    username: 'linzhiyuan',
    fullName: '林知远',
    email: 'lin@example.com',
    phone: '13800138000',
    role: 'STUDENT',
  }
  uiState.auth.userId = 11

  studentApi.getPendingAssignments.mockResolvedValue(envelope([]))
  studentApi.getCompletedAssignments.mockResolvedValue(envelope([]))
  studentApi.getAllMyCourses.mockResolvedValue(envelope({ records: [] }))
  studentApi.getGrades.mockResolvedValue(envelope({ courses: [] }))
  taskApi.getTaskById.mockResolvedValue(envelope(null))
  authApi.updateCurrentUser.mockResolvedValue(envelope({}))
  authApi.changePassword.mockResolvedValue(envelope(null))
  userApi.getProfile.mockResolvedValue(
    envelope({
      id: 11,
      username: 'linzhiyuan',
      fullName: '林知远',
      email: 'lin@example.com',
      phone: '13800138000',
      gender: 'MALE',
      avatarUrl: '/uploads/avatars/1.png',
      studentId: '2023010101',
      major: '计算机科学与技术',
      majorName: '计算机科学与技术',
      grade: '2023',
      department: '计算机学院',
      collegeName: '计算机学院',
      schoolName: '江苏科技大学',
      adminClassName: '计科 2301',
      role: 'STUDENT',
      lastLogin: '2026-10-20T10:00:00',
    }),
  )
})

describe('学生全局页 · 任务', () => {
  it('跨课程聚合待办与已完成，展示课程、任务、截止时间与状态', async () => {
    studentApi.getAllMyCourses.mockResolvedValue(envelope({ records: [COURSE_A, COURSE_B] }))
    studentApi.getPendingAssignments.mockResolvedValue(envelope(pendingFixtures))
    studentApi.getCompletedAssignments.mockResolvedValue(envelope(completedFixtures))
    mockTaskDetailsById()

    const wrapper = mountTasks()
    await settle()

    const text = wrapper.text()
    expect(text).toContain('计算机网络')
    expect(text).toContain('数据结构')
    expect(text).toContain('实验一报告')
    expect(text).toContain('图论习题')
    expect(text).toContain('实验二报告')
    expect(text).toContain('期中作业')
    expect(text).toContain('2099-01-01 10:00')
    expect(text).toContain('待完成')
    expect(text).toContain('已批改')
    expect(text).toContain('已提交待批改')
    expect(text).toContain('88 / 100')
    expect(text).not.toContain('示例数据')
    expect(wrapper.find('.callout.danger').exists()).toBe(false)
    // 只为“确实有已完成提交”的任务补详情，不再按每门已选课程扇出 /tasks。
    expect(taskApi.getTaskById).toHaveBeenCalledTimes(2)
    expect(taskApi.getTaskById).toHaveBeenCalledWith(9003)
    expect(taskApi.getTaskById).toHaveBeenCalledWith(9004)
    wrapper.unmount()
  })

  it('点击任务行在新标签页打开课程任务页；没有 courseId 的行不跳转', async () => {
    studentApi.getAllMyCourses.mockResolvedValue(envelope([COURSE_A]))
    studentApi.getPendingAssignments.mockResolvedValue(envelope([pendingFixtures[0]]))
    // taskId 9999 在课程任务里不存在 → 行无 courseId，按「不跳转」处理
    studentApi.getCompletedAssignments.mockResolvedValue(
      envelope([{ id: 5599, taskId: 9999, status: 'SUBMITTED' }]),
    )
    const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null)

    const wrapper = mountTasks()
    await settle()

    const navigable = wrapper.findAll('tr').find((node) => node.text().includes('实验一报告'))
    expect(navigable?.classes()).toContain('row-link')
    expect(navigable?.attributes('role')).toBe('link')
    await navigable?.trigger('click')
    expect(router.resolve).toHaveBeenCalledWith('/student/courses/4007/tasks')
    // 打开前先把登录态镜像给新标签页，否则新页会被守卫弹回登录页
    expect(authStore.mirrorUserForNewTab).toHaveBeenCalledTimes(1)
    expect(openSpy).toHaveBeenCalledWith('/student/courses/4007/tasks', '_blank', 'noopener')
    // 当前页不跳转：筛选与滚动位置保留
    expect(router.push).not.toHaveBeenCalled()

    openSpy.mockClear()
    await navigable?.trigger('keydown', { key: ' ' })
    expect(openSpy, '键盘 Space 应和点击同效').toHaveBeenCalledWith(
      '/student/courses/4007/tasks',
      '_blank',
      'noopener',
    )

    openSpy.mockClear()
    const orphan = wrapper.findAll('tr').find((node) => node.text().includes('任务 #9999'))
    expect(orphan, '未补齐任务信息的已完成行仍应可见').toBeTruthy()
    expect(orphan?.classes()).not.toContain('row-link')
    expect(orphan?.attributes('role')).toBeUndefined()
    await orphan?.trigger('click')
    expect(openSpy).not.toHaveBeenCalled()
    openSpy.mockRestore()
    wrapper.unmount()
  })

  it('空态与失败态分离：空列表只落空态，接口失败落错误态并可重试', async () => {
    const empty = mountTasks()
    await settle()
    expect(empty.text()).toContain('暂无待办任务')
    expect(empty.text()).toContain('暂无已完成作业')
    expect(empty.find('.callout.danger').exists()).toBe(false)
    empty.unmount()

    studentApi.getPendingAssignments.mockRejectedValueOnce(new Error('500'))
    studentApi.getCompletedAssignments.mockRejectedValueOnce(new Error('500'))
    const failed = mountTasks()
    await settle()
    const callouts = failed.findAll('.callout.danger')
    expect(callouts).toHaveLength(2)
    expect(callouts[0].text()).toContain('待办任务加载失败')
    expect(callouts[1].text()).toContain('已完成作业加载失败')
    expect(failed.text()).not.toContain('暂无待办任务')
    expect(failed.text()).not.toContain('暂无已完成作业')
    expect(failed.text()).not.toContain('示例数据')

    studentApi.getPendingAssignments.mockResolvedValueOnce(envelope([pendingFixtures[0]]))
    studentApi.getCompletedAssignments.mockResolvedValueOnce(envelope([]))
    await failed.findAll('.callout.danger button')[0].trigger('click')
    await settle()
    expect(failed.text()).toContain('实验一报告')
    expect(failed.find('.callout.danger').exists()).toBe(false)
    failed.unmount()
  })

  it('单边失败不拖垮另一侧：待办失败时已完成仍渲染', async () => {
    studentApi.getAllMyCourses.mockResolvedValue(envelope([COURSE_A]))
    studentApi.getPendingAssignments.mockRejectedValueOnce(new Error('500'))
    studentApi.getCompletedAssignments.mockResolvedValue(envelope([completedFixtures[0]]))
    mockTaskDetailsById()

    const wrapper = mountTasks()
    await settle()

    expect(wrapper.find('.callout.danger').text()).toContain('待办任务加载失败')
    expect(wrapper.text()).toContain('实验二报告')
    expect(wrapper.text()).not.toContain('暂无已完成作业')
    wrapper.unmount()
  })

  it('加载中 KPI 显示 —，而不是误导性的 0', async () => {
    studentApi.getPendingAssignments.mockReturnValue(new Promise(() => {}))
    studentApi.getCompletedAssignments.mockReturnValue(new Promise(() => {}))

    const wrapper = mountTasks()
    await flushPromises()

    const stats = wrapper.findAll('.stat')
    expect(stats).toHaveLength(3)
    for (const stat of stats) {
      expect(stat.text(), `KPI 在加载中应显示 —：${stat.text()}`).toContain('—')
    }
    wrapper.unmount()
  })

  it('重试进行中显示加载态，不回落到空态', async () => {
    const wrapper = mountTasks()
    await settle()
    expect(wrapper.text()).toContain('暂无待办任务')

    let resolvePending: (value: unknown) => void = () => {}
    const pending = new Promise((resolve) => {
      resolvePending = resolve
    })
    studentApi.getPendingAssignments.mockReturnValueOnce(pending)
    await findButton(wrapper, '刷新')?.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('正在加载待办任务…')
    expect(wrapper.text()).not.toContain('暂无待办任务')
    expect(wrapper.findAll('.stat').every((stat) => stat.text().includes('—'))).toBe(true)

    resolvePending(envelope([]))
    await settle()
    expect(wrapper.text()).toContain('暂无待办任务')
    wrapper.unmount()
  })

  it('已退回不计数为已完成，但仍保留在表内提示重交', async () => {
    studentApi.getCompletedAssignments.mockResolvedValue(
      envelope([
        { ...completedFixtures[0], status: 'GRADED' },
        {
          id: 5502,
          taskId: 9004,
          status: 'RETURNED',
          submittedAt: '2026-10-02T11:00:00',
          attemptNumber: 1,
        },
      ]),
    )
    mockTaskDetailsById()

    const wrapper = mountTasks()
    await settle()

    const completedStat = wrapper.findAll('.stat').find((node) => node.text().includes('已完成'))
    expect(completedStat?.text(), 'RETURNED 不应计入已完成').not.toContain('2')
    expect(completedStat?.text()).toContain('1')
    expect(wrapper.text()).toContain('已退回待重交')
    wrapper.unmount()
  })

  it('taskId 缺失的已完成提交保留提交行并给出说明', async () => {
    studentApi.getCompletedAssignments.mockResolvedValue(
      envelope([
        {
          id: 5601,
          taskId: null,
          status: 'GRADED',
          score: 90,
          maxScore: 100,
          submittedAt: '2026-10-03T10:00:00',
        },
      ]),
    )

    const wrapper = mountTasks()
    await settle()

    expect(wrapper.text()).toContain('提交 #5601')
    expect(wrapper.text()).toContain('1 条已完成记录缺少任务标识')
    expect(wrapper.text()).toContain('90 / 100')
    expect(taskApi.getTaskById).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})

describe('学生全局页 · 学业档案（仅成绩）', () => {
  const gradesPayload = envelope({
    courses: [
      {
        courseId: 4007,
        courseName: '计算机网络',
        finalScore: 86.5,
        assignments: [
          {
            submissionId: 5501,
            taskId: 9001,
            title: '实验一',
            score: 88,
            maxScore: 100,
            status: 'GRADED',
            submittedAt: '2026-10-01T10:00:00',
          },
        ],
        exams: [
          {
            sessionId: 44,
            title: '期中测验',
            score: 76,
            totalScore: 100,
            status: 'GRADED',
            submittedAt: '2026-10-20T09:00:00',
          },
        ],
      },
      {
        courseId: 4008,
        courseName: '数据结构',
        finalScore: null,
        assignments: [],
        exams: [
          {
            sessionId: 45,
            title: '单元测验',
            score: 90,
            totalScore: 100,
            status: 'SUBMITTED',
          },
        ],
      },
    ],
  })

  it('按课程渲染成绩并支持切换课程；可导出成绩，学情报告/学习路径/学习中心/错题本各归其页签', async () => {
    studentApi.getGrades.mockResolvedValue(gradesPayload)

    const wrapper = mountAcademic()
    await settle()

    expect(studentApi.getGrades).toHaveBeenCalledTimes(1)
    const text = wrapper.text()
    expect(text).toContain('计算机网络')
    expect(text).toContain('86.5')
    expect(text).toContain('实验一')
    expect(text).toContain('期中测验')
    expect(text).toContain('得分')
    expect(text).toContain('满分')
    // 成绩项按提交时间倒序（默认最新在前）：10-20 的考试排在 10-01 的作业之前
    const rows = wrapper.findAll('tbody tr').map((tr) => tr.findAll('td').map((td) => td.text()))
    expect(rows[0]).toEqual(['期中测验', '考试', '76', '100', '已批改', '2026-10-20 09:00'])
    expect(rows[1]).toEqual(['实验一', '作业', '88', '100', '已批改', '2026-10-01 10:00'])
    expect(text).toContain('已批改')
    expect(text).toContain('待出分')
    expect(text).toContain('学情报告')
    expect(text).toContain('学习路径')
    expect(text).toContain('学习中心')
    expect(text).toContain('错题本')
    expect(text).not.toContain('示例数据')
    const exportButton = findButton(wrapper, '导出成绩')
    expect(exportButton).toBeTruthy()
    await exportButton?.trigger('click')
    await settle()
    expect(xlsxExport.downloadXlsx).toHaveBeenCalledTimes(1)
    const [exportRows, sheetName, fileName] = xlsxExport.downloadXlsx.mock.calls[0]
    expect(sheetName).toBe('成绩')
    expect(fileName).toContain('学业成绩-')
    expect(exportRows).toHaveLength(3)
    expect(exportRows[0]).toMatchObject({
      课程: '计算机网络',
      成绩项: '期中测验',
      类型: '考试',
      得分: '76',
      满分: '100',
      状态: '已批改',
    })
    expect(exportRows[2]).toMatchObject({
      课程: '数据结构',
      成绩项: '单元测验',
      类型: '考试',
      得分: '90',
      满分: '100',
    })

    // 排序切换：切到「最早优先」后，10-01 的作业排回第一行
    const orderToggle = findButton(wrapper, '时间 ↓ 最新优先')
    expect(orderToggle).toBeTruthy()
    await orderToggle?.trigger('click')
    const ascRows = wrapper.findAll('tbody tr').map((tr) => tr.findAll('td').map((td) => td.text()))
    expect(ascRows[0][0]).toBe('实验一')
    expect(ascRows[1][0]).toBe('期中测验')
    await orderToggle?.trigger('click') // 复原为倒序，不影响后续课程切换断言

    const dataStructureChip = wrapper
      .findAll('.course-chip')
      .find((node) => node.text().includes('数据结构'))
    expect(dataStructureChip).toBeTruthy()
    await dataStructureChip?.trigger('click')
    expect(wrapper.text()).toContain('单元测验')
    expect(wrapper.text()).toContain('已提交')
    const switched = wrapper
      .findAll('tbody tr')
      .map((tr) => tr.findAll('td').map((td) => td.text()))
    // 考试行：90% × 卷面分 100 = 得分 90，满分即卷面总分
    expect(switched[0]).toEqual(['单元测验', '考试', '90', '100', '已提交', '—'])
    expect(wrapper.text()).not.toContain('实验一')
    wrapper.unmount()
  })

  it('后端只给扁平行时退化为扁表，不虚构课程选择器', async () => {
    studentApi.getGrades.mockResolvedValue(
      envelope([
        {
          courseName: '操作系统',
          title: '进程调度作业',
          score: 80,
          maxScore: 100,
          status: 'GRADED',
          submittedAt: '2026-10-03T08:30:00',
        },
      ]),
    )

    const wrapper = mountAcademic()
    await settle()

    expect(wrapper.find('.course-picker').exists()).toBe(false)
    expect(wrapper.text()).toContain('操作系统')
    expect(wrapper.text()).toContain('进程调度作业')
    const flat = wrapper.findAll('tbody tr').map((tr) => tr.findAll('td').map((td) => td.text()))
    expect(flat[0]).toEqual([
      '操作系统',
      '进程调度作业',
      '作业',
      '80',
      '100',
      '已批改',
      '2026-10-03 08:30',
    ])
    wrapper.unmount()
  })

  it('空载荷不冒充“暂无成绩”，按未能获取呈现并给重试', async () => {
    const empty = mountAcademic()
    await settle()
    expect(empty.text()).toContain('成绩数据未能获取（可能暂无成绩或服务暂不可用）')
    expect(empty.text()).not.toContain('暂无成绩记录')
    expect(empty.find('.callout.danger').exists()).toBe(false)
    empty.unmount()

    studentApi.getGrades.mockRejectedValueOnce(new Error('500'))
    const failed = mountAcademic()
    await settle()
    expect(failed.find('.callout.danger').text()).toContain('成绩数据加载失败')
    expect(failed.text()).not.toContain('成绩数据未能获取（可能暂无成绩或服务暂不可用）')

    studentApi.getGrades.mockResolvedValueOnce(gradesPayload)
    await failed.find('.callout.danger button').trigger('click')
    await settle()
    expect(failed.find('.callout.danger').exists()).toBe(false)
    expect(failed.text()).toContain('计算机网络')
    failed.unmount()
  })

  it('重试进行中显示加载态，不回落到不可判定空态', async () => {
    const wrapper = mountAcademic()
    await settle()
    expect(wrapper.text()).toContain('成绩数据未能获取')

    let resolveGrades: (value: unknown) => void = () => {}
    const pending = new Promise((resolve) => {
      resolveGrades = resolve
    })
    studentApi.getGrades.mockReturnValueOnce(pending)
    await findButton(wrapper, '重试')?.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('正在加载成绩…')
    expect(wrapper.text()).not.toContain('成绩数据未能获取')

    resolveGrades(gradesPayload)
    await settle()
    expect(wrapper.text()).toContain('计算机网络')
    wrapper.unmount()
  })
})

describe('学生全局页 · 个人中心', () => {
  it('只保留一张资料卡，展示本人关键字段且不再渲染旧扩展区', async () => {
    const wrapper = mountProfile()
    await settle()

    expect(userApi.getProfile).toHaveBeenCalledWith(11)
    expect(wrapper.findAll('.profile-card')).toHaveLength(1)
    const text = wrapper.text()
    expect(text).toContain('林知远')
    expect(text).toContain('UID 11')
    expect(text).toContain('学生')
    expect(text).toContain('13800138000')
    expect(text).toContain('lin@example.com')
    expect(text).toContain('linzhiyuan')
    expect(text).toContain('江苏科技大学')
    expect(text).toContain('计算机学院')
    expect(text).toContain('2023010101')
    expect(text).toContain('计算机科学与技术')
    expect(text).toContain('2023')
    expect(text).toContain('计科 2301')
    expect(text).not.toContain('数据概览')
    expect(text).not.toContain('我的课程')
    expect(text).not.toContain('学习动态')
    expect(text).toContain('学习数据')
    expect(text).toContain('账号安全')
    expect(text).not.toContain('外观主题')
    expect(text).not.toContain('示例数据')

    await findButton(wrapper, '编辑资料')?.trigger('click')
    await settle()

    const fullName = wrapper.find('[data-field="fullName"]').element as HTMLInputElement
    const email = wrapper.find('[data-field="email"]').element as HTMLInputElement
    const phone = wrapper.find('[data-field="phone"]').element as HTMLInputElement
    expect(fullName.value).toBe('林知远')
    expect(email.value).toBe('lin@example.com')
    expect(phone.value).toBe('13800138000')
    wrapper.unmount()
  })

  it('保存资料走 PUT /auth/me 白名单字段', async () => {
    const wrapper = mountProfile()
    await settle()

    await findButton(wrapper, '编辑资料')?.trigger('click')
    await settle()

    await wrapper.find('[data-field="email"]').setValue('new@example.com')
    await findButton(wrapper, '保存')?.trigger('click')
    await settle()

    expect(authApi.updateCurrentUser).toHaveBeenCalledTimes(1)
    expect(authApi.updateCurrentUser).toHaveBeenCalledWith({
      fullName: '林知远',
      email: 'new@example.com',
      phone: '13800138000',
    })
    expect(uiState.toast).toHaveBeenCalledWith('资料已更新', 'ok')
    wrapper.unmount()
  })

  it('留空邮箱不下发空字符串，避免被后端当成清空', async () => {
    const wrapper = mountProfile()
    await settle()

    await findButton(wrapper, '编辑资料')?.trigger('click')
    await settle()

    await wrapper.find('[data-field="email"]').setValue('')
    await findButton(wrapper, '保存')?.trigger('click')
    await settle()

    expect(authApi.updateCurrentUser).toHaveBeenCalledTimes(1)
    expect(authApi.updateCurrentUser.mock.calls[0][0]).not.toHaveProperty('email', '')
    wrapper.unmount()
  })

  it('教师个人中心展示工号与职称，不显示学生专属字段', async () => {
    uiState.role.value = 'teacher'
    userApi.getProfile.mockResolvedValueOnce(
      envelope({
        id: 11,
        username: 'wanglaoshi',
        fullName: '王老师',
        email: 'wang@example.com',
        role: 'TEACHER',
        teacherId: 'T2019007',
        title: '副教授',
        department: '计算机学院',
      }),
    )
    const wrapper = mountProfile()
    await settle()

    const text = wrapper.text()
    expect(text).not.toContain('学号')
    expect(text).toContain('工号')
    expect(text).toContain('T2019007')
    expect(text).toContain('职称')
    expect(text).toContain('副教授')
    expect(text).toContain('王老师')
    expect(text).not.toContain('数据概览')
    expect(text).not.toContain('最近通知')
    expect(studentApi.getPendingAssignments).not.toHaveBeenCalled()
    expect(studentApi.getCompletedAssignments).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('保存失败显式报错，不静默吞掉', async () => {
    authApi.updateCurrentUser.mockRejectedValueOnce(new Error('500'))
    const wrapper = mountProfile()
    await settle()

    await findButton(wrapper, '编辑资料')?.trigger('click')
    await settle()

    await wrapper.find('[data-field="fullName"]').setValue('林知远')
    await findButton(wrapper, '保存')?.trigger('click')
    await settle()

    expect(wrapper.find('.form-error').text()).toContain('保存失败')
    expect(uiState.toast).not.toHaveBeenCalledWith('资料已更新', 'ok')
    wrapper.unmount()
  })

  it('改密先做本地校验，再按 ChangePasswordDTO 三字段提交', async () => {
    const wrapper = mountProfile()
    await settle()

    await findButton(wrapper, '修改密码')?.trigger('click')
    await settle()

    await wrapper.find('[data-field="oldPassword"]').setValue('oldpass1')
    await wrapper.find('[data-field="newPassword"]').setValue('Abc12345!')
    await wrapper.find('[data-field="confirmPassword"]').setValue('Abc12345?')
    await findButton(wrapper, '确认修改')?.trigger('click')
    await settle()

    expect(authApi.changePassword).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('两次输入的新密码不一致')

    await wrapper.find('[data-field="confirmPassword"]').setValue('Abc12345!')
    await findButton(wrapper, '确认修改')?.trigger('click')
    await settle()

    expect(authApi.changePassword).toHaveBeenCalledTimes(1)
    expect(authApi.changePassword).toHaveBeenCalledWith({
      oldPassword: 'oldpass1',
      newPassword: 'Abc12345!',
      confirmPassword: 'Abc12345!',
    })
    expect(uiState.toast).toHaveBeenCalledWith('密码已修改，请重新登录', 'ok')
    expect(uiState.auth.resetAuthState).toHaveBeenCalledTimes(1)
    expect(router.push).toHaveBeenCalledWith('/login')
    wrapper.unmount()
  })

  it('个人中心不再提供外观主题开关（主题切换只保留在顶栏）', async () => {
    const wrapper = mountProfile()
    await settle()

    expect(wrapper.text()).not.toContain('外观主题')
    expect(wrapper.find('.theme-switch').exists()).toBe(false)
    expect(uiState.setTheme).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('可选资料为空时以占位符呈现，不虚构字段', async () => {
    userApi.getProfile.mockResolvedValueOnce(
      envelope({ id: 11, username: 'linzhiyuan', role: 'STUDENT' }),
    )
    const wrapper = mountProfile()
    await settle()

    expect(wrapper.text()).toContain('用户名')
    expect(wrapper.text()).toContain('学号')
    expect(wrapper.findAll('.profile-field dd.is-empty').length).toBeGreaterThan(0)
    await findButton(wrapper, '编辑资料')?.trigger('click')
    await settle()
    expect(wrapper.find('[data-field="fullName"]').element).toHaveProperty('value', '')
    expect(wrapper.findAll('.profile-card')).toHaveLength(1)
    expect(wrapper.text()).not.toContain('示例数据')
    wrapper.unmount()
  })

  it('资料接口失败时用危险提示保留登录缓存，不回落示例数据', async () => {
    userApi.getProfile.mockRejectedValueOnce(new Error('500'))
    const wrapper = mountProfile()
    await settle()

    const callout = wrapper.find('.callout.danger')
    expect(callout.exists(), '资料加载失败必须是危险提示而非普通状态条').toBe(true)
    expect(callout.text()).toContain('详细资料未能加载')
    expect(wrapper.text()).toContain('林知远')
    await findButton(wrapper, '编辑资料')?.trigger('click')
    await settle()
    const email = wrapper.find('[data-field="email"]').element as HTMLInputElement
    const phone = wrapper.find('[data-field="phone"]').element as HTMLInputElement
    expect(email.value).toBe('lin@example.com')
    expect(phone.value).toBe('13800138000')
    expect(wrapper.findAll('.profile-card')).toHaveLength(1)
    expect(wrapper.text()).not.toContain('示例数据')
    wrapper.unmount()
  })
})

describe('学生全局页 · 注册表接管', () => {
  it('三页的 special 都由 Task 6 的约定注册表加载 Body', () => {
    expect(pageDef('student', 'tasks').special).toBe('tasks')
    expect(pageDef('student', 'academic').special).toBe('academic')
    expect(pageDef('student', 'profile').special).toBe('profile')
    for (const special of ['tasks', 'academic', 'profile']) {
      expect(typeof specialBodyLoader(special), `${special} 没有被注册表加载`).toBe('function')
    }
  })
})
