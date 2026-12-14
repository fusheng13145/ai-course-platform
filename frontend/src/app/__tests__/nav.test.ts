import { describe, expect, it } from 'vitest'
import { appRouter as router } from '../router'
import {
  ADMIN_COURSE_TABS,
  COURSE_TABS,
  PAGE_DEFS,
  courseTabSections,
  courseTabs,
  navGroups,
  pageDef,
  type Role,
} from '../navigation/nav'

const ROLES: Role[] = ['student', 'teacher', 'admin']
const CATCH_ALL = '/:pathMatch(.*)*'

function resolves(path: string): boolean {
  const matched = router.resolve(path).matched
  const leaf = matched[matched.length - 1]
  return Boolean(leaf) && leaf.path !== CATCH_ALL
}

describe('导航与路由一致性', () => {
  it('三端侧栏条目都命中 /路由，而不是兜底 404', () => {
    for (const role of ROLES) {
      for (const group of navGroups(role)) {
        for (const item of group.items) {
          expect(item.path.startsWith(`/${role}/`), `${role}/${item.id} 不在本端命名空间`).toBe(
            true,
          )
          expect(resolves(item.path), `${role}/${item.id} 是死链：${item.path}`).toBe(true)
        }
      }
    }
  })

  it('登录/注册/找回密码/法务/错误页是公开路由，且不会被兜底 404 拦截', () => {
    for (const path of [
      '/login',
      '/register',
      '/forgot-password',
      '/agreement',
      '/privacy',
      '/403',
      '/404',
      '/503',
    ]) {
      const matched = router.resolve(path).matched
      const leaf = matched[matched.length - 1]
      expect(leaf, `${path} 未命中路由`).toBeTruthy()
      expect(leaf.path, `${path} 落到了兜底`).not.toBe(CATCH_ALL)
      expect(leaf.path, `${path} 落到了 兜底`).not.toContain(':pathMatch')
      expect(
        matched.some((record) => record.meta?.requiresAuth === false),
        `${path} 不是公开路由`,
      ).toBe(true)
    }
  })

  it('三端首页不被 兜底 404 拦截', () => {
    for (const path of ['/student/home', '/teacher/home', '/admin/home']) {
      const leaf = router.resolve(path).matched.at(-1)
      expect(leaf?.path, `${path} 被 兜底接走`).not.toContain(':pathMatch')
    }
  })

  it('课程页签路径全部命中课程壳路由', () => {
    for (const role of ROLES) {
      for (const tab of courseTabs(role)) {
        const path = `/${role}/courses/1/${tab.id}`
        expect(resolves(path), `${role}/${tab.id} 是死链：${path}`).toBe(true)
      }
    }
  })

  it('课程页签数量与原型 IA 对齐，监考与语料已并入考试/AI 助教', () => {
    // 学生侧 17：课堂互动（activities）、课程分组（groups）与分组任务（groupTasks）上线后与教师端对齐。
    expect(COURSE_TABS.student).toHaveLength(17)
    expect(COURSE_TABS.teacher).toHaveLength(17)
    expect(ADMIN_COURSE_TABS).toHaveLength(10)
    const teacherTabs = courseTabs('teacher').map((tab) => tab.id)
    expect(courseTabs('teacher')).toHaveLength(COURSE_TABS.teacher.length + 1)
    expect(teacherTabs).toContain('bank')
    expect(teacherTabs).not.toContain('proctor')
    expect(teacherTabs).not.toContain('corpus')
    expect(teacherTabs).toContain('grades')
    expect(teacherTabs).toContain('interaction')
    expect(teacherTabs).toContain('knowledge')
    expect(courseTabs('teacher').find((tab) => tab.id === 'ai')?.label).toBe('AI 助教')
    expect(courseTabs('student').map((tab) => tab.id)).not.toContain('proctor')
    expect(courseTabs('student').map((tab) => tab.id)).toContain('practice')
  })

  it('课程页签集合与原型 IA 对齐：任务 / 资料 / 错题集 / 学习记录在位，不再带写死的角标', () => {
    const studentIds = COURSE_TABS.student.map((tab) => tab.id)
    expect(studentIds).toEqual([
      'ai',
      'graph',
      'points',
      'chapters',
      'discussion',
      'tasks',
      'exams',
      'resources',
      'wrongbook',
      'practice',
      'records',
      'overview',
      'activities',
      'groups',
      'groupTasks',
      'grades',
      'notices',
    ])
    // 教师端同序，保留教学班 / 批阅等教师专属项（「课程题库」由 courseTabs 在考试前补入）
    expect(COURSE_TABS.teacher.map((tab) => tab.id)).toEqual([
      'ai',
      'graph',
      'chapters',
      'discussion',
      'tasks',
      'exams',
      'classes',
      'groups',
      'groupTasks',
      'grading',
      'interaction',
      'analytics',
      'grades',
      'knowledge',
      'settings',
      'notices',
      'overview',
    ])
    // 学生 / 教师按语义分组：分组只决定「谁跟谁在一起」，
    // 不增删页签、也不改组内顺序——所有页签仍恰好出现一次。
    for (const role of ['student', 'teacher'] as const) {
      const sections = courseTabSections(role)
      expect(sections.length, `${role} 应按语义分组`).toBeGreaterThan(1)
      const flat = sections.flatMap((section) => section.items.map((tab) => tab.id))
      expect(new Set(flat).size, `${role} 分组内有页签重复`).toBe(flat.length)
      expect(flat.sort()).toEqual(
        courseTabs(role)
          .map((tab) => tab.id)
          .sort(),
      )
      // 组内顺序沿用 nav.json 的原始顺序，不是分组 ids 写的顺序
      const navOrder = courseTabs(role).map((tab) => tab.id)
      for (const section of sections) {
        const ids = section.items.map((tab) => tab.id)
        expect(ids).toEqual(navOrder.filter((id) => ids.includes(id)))
      }
    }
    // 管理员课程页仍按治理环节分组
    expect(courseTabSections('admin').length).toBeGreaterThan(1)
    // 角标曾是写死的示例数字（"3" / "1" / "22"）；真实读数由各页签自己拉，导航不再伪造
    expect([...COURSE_TABS.student, ...COURSE_TABS.teacher].filter((tab) => tab.badge)).toEqual([])
    // 阴性对照：顺序断言确实对换位敏感，不是恒真
    expect([...studentIds].reverse()).not.toEqual(studentIds)
  })

  it('教师一级入口在侧栏、路由标题与页面定义中同名', () => {
    const labels = new Map(
      navGroups('teacher').flatMap((group) => group.items.map((item) => [item.id, item.label])),
    )
    const entries = [
      ['/teacher/home', 'home', '工作台'],
      ['/teacher/courses', 'courses', '课程中心'],
      ['/teacher/pending', 'pending', '待批阅'],
      ['/teacher/inbox', 'inbox', '教学任务'],
      ['/teacher/advising', 'advising', '我的班级'],
    ] as const
    for (const [path, pageKey, title] of entries) {
      expect(router.resolve(path).meta.title, path).toBe(title)
      expect(pageDef('teacher', pageKey).title, pageKey).toBe(title)
      expect(labels.get(pageKey), pageKey).toBe(title)
    }
  })

  it('教师侧栏只保留跨课程入口，课程级工具全部归课程空间', () => {
    const ids = navGroups('teacher')
      .map((group) => group.items.map((item) => item.id))
      .flat()
    expect(ids).toEqual(
      expect.arrayContaining([
        'home',
        'courses',
        'pending',
        'inbox',
        'advising',
        'resources',
        'messages',
      ]),
    )
    // 层级划分：题库/考试/成绩/互动/知识/学情属于具体课程，不得再占全局侧栏；
    // 资源中心是跨课程聚合页（2026-12-04 起由 TeacherResourcesView 承接），保留全局入口。
    for (const moved of ['bank', 'exams', 'grades', 'interaction', 'knowledge', 'analytics']) {
      expect(ids, `教师侧栏不应再有课程级入口 ${moved}（应归入课程空间）`).not.toContain(moved)
    }
    // 是移动而不是删除：课程空间页签仍提供这些能力
    const tabs = courseTabs('teacher').map((tab) => tab.id)
    for (const kept of ['bank', 'exams', 'grades', 'interaction', 'knowledge', 'analytics']) {
      expect(tabs, `课程空间缺少 ${kept} 页签`).toContain(kept)
    }
    for (const nested of ['advisingProfile', 'advisingAlerts', 'advisingNotices']) {
      expect(ids, `教师侧栏不应重复展开班级子页 ${nested}`).not.toContain(nested)
    }
  })

  it('新建课程不被课程空间的 :id 动态段吞掉', () => {
    const leaf = router.resolve('/teacher/courses/create').matched.slice(-1)[0]
    expect(leaf.meta.pageKey, '创建课程落到了课程空间路由').toBe('createCourse')
    expect(leaf.meta.courseSpace).toBeUndefined()
    expect(
      router.resolve('/teacher/courses/4060/overview').matched.slice(-1)[0].meta.courseSpace,
    ).toBe(true)
  })

  it('学生侧栏保留学习任务、AI 助教与考试入口，知识图谱只进课程空间', () => {
    const ids = navGroups('student')
      .map((group) => group.items.map((item) => item.id))
      .flat()
    expect(ids).toEqual(
      expect.arrayContaining(['home', 'courses', 'academic', 'messages', 'profile']),
    )
    expect(ids).toContain('tasks')
    expect(ids, '知识图谱不得再占全局侧栏').not.toContain('graph')
    expect(ids).toContain('assistant')
    expect(ids).toContain('exams')
    expect(courseTabs('student').map((tab) => tab.id)).toContain('graph')
    expect(courseTabs('student').map((tab) => tab.id)).toContain('exams')
    expect(pageDef('student', 'messages').title).toBe('系统消息')
  })

  it('全局知识图谱入口统一回课程空间，课程页签继续保留图谱', () => {
    const route = router.getRoutes().find((item) => item.path === '/student/graph')
    expect(typeof route?.redirect, '旧全局图谱页应改为课程空间重定向').toBe('function')
    const redirect = route?.redirect as (to: { query: Record<string, string | string[]> }) => string
    expect(redirect({ query: { courseId: '4178' } })).toBe('/student/courses/4178/graph')
    expect(redirect({ query: { courseId: '4178', chapter: '7003004' } })).toBe(
      '/student/courses/4178/graph?chapter=7003004',
    )
    expect(redirect({ query: {} })).toBe('/student/courses')
    expect(router.getRoutes().some((item) => item.path === '/student/knowledge-graph')).toBe(true)
    expect(courseTabs('student').map((tab) => tab.id)).toContain('graph')
  })

  it('每个全局页面定义都有标题', () => {
    for (const role of ROLES) {
      for (const [page, def] of Object.entries(PAGE_DEFS[role])) {
        expect(pageDef(role, page).title, `${role}/${page} 缺标题`).toBeTruthy()
        expect(def.title, `${role}/${page} 缺标题`).toBeTruthy()
      }
    }
  })

  it('页面定义不再挂示例模块编号（示例层已于 batch 24 整体删除）', () => {
    for (const role of ROLES) {
      for (const [page, def] of Object.entries(PAGE_DEFS[role])) {
        expect(
          (def as { moduleId?: string }).moduleId,
          `${role}/${page} 仍声明 moduleId`,
        ).toBeUndefined()
      }
    }
  })
})
