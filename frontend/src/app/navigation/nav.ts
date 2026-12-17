import navData from './data/nav.json'
import { ROLE_HOME, type Role } from './types'
import { courseTabHidden, pageDisposition } from './notProvided'

export { ROLE_HOME, ROLE_LABEL, type Role } from './types'

const PATHS: Record<Role, Record<string, string>> = {
  student: {
    home: '/student/home',
    courses: '/student/courses',
    tasks: '/student/tasks',
    assistant: '/student/assistant',
    academic: '/student/academic',
    exams: '/student/exams',
    messages: '/student/messages',
    extensions: '/student/extensions',
    profile: '/student/profile',
  },
  teacher: {
    home: '/teacher/home',
    courses: '/teacher/courses',
    pending: '/teacher/pending',
    bank: '/teacher/bank',
    exams: '/teacher/exams',
    grades: '/teacher/grades',
    interaction: '/teacher/interaction',
    knowledge: '/teacher/knowledge-management',
    inbox: '/teacher/inbox',
    analytics: '/teacher/analytics',
    resources: '/teacher/resources',
    advising: '/teacher/advising',
    advisingProfile: '/teacher/advising/profile',
    advisingAlerts: '/teacher/advising/alerts',
    advisingNotices: '/teacher/advising/notices',
    messages: '/teacher/messages',
    extensions: '/teacher/extensions',
    profile: '/teacher/profile',
  },
  admin: {
    home: '/admin/home',
    colleges: '/admin/colleges',
    adminClasses: '/admin/classes',
    users: '/admin/users',
    roles: '/admin/roles',
    semesters: '/admin/semesters',
    approvals: '/admin/approvals',
    courses: '/admin/courses',
    teachingClasses: '/admin/teaching-classes',
    enrollments: '/admin/enrollments',
    supervision: '/admin/supervision',
    examGovernance: '/admin/exam-governance',
    grades: '/admin/grades',
    aiUsage: '/admin/ai-usage',
    adminAi: '/admin/ai-provider',
    moderation: '/admin/moderation',
    adminQuestions: '/admin/questions',
    adminUploads: '/admin/uploads',
    notices: '/admin/notices',
    audit: '/admin/audit',
    sessions: '/admin/sessions',
    system: '/admin/system',
    extensions: '/admin/extensions',
    profile: '/admin/profile',
  },
}

export interface NavItem {
  id: string
  label: string
  icon: string
  badge?: string
  path: string
}

export interface NavGroup {
  label: string
  advisorOnly?: boolean
  items: NavItem[]
}

const protoNav = navData.nav as Record<
  Role,
  Array<{
    label: string
    advisorOnly?: boolean
    items: Array<{ id: string; label: string; icon: string; badge?: string }>
  }>
>

export function navGroups(role: Role): NavGroup[] {
  const groups: NavGroup[] = (protoNav[role] || []).map((group) => ({
    label: group.label,
    advisorOnly: group.advisorOnly,
    items: group.items.map((item) => ({
      ...item,
      path: PATHS[role][item.id] || ROLE_HOME[role],
    })),
  }))
  // 侧栏只保留全局入口：课程内的作业、考试、成绩、互动、知识点等一律由课程空间页签承接。
  // 管理员的内容治理入口已直接写入 nav.json 的「内容与 AI」组，避免运行期再插入一组重复项。
  // 本轮判为不提供的页面：导航不留入口，避免点进去只有示例读数（判据见 docs/功能设计与迭代路线.md §4）。
  for (const group of groups) {
    group.items = group.items.filter((item) => pageDisposition(role, item.id) !== 'hidden')
  }
  return groups.filter((group) => group.items.length > 0)
}

export interface CourseTab {
  id: string
  label: string
  icon?: string
  badge?: string
}

export const COURSE_TABS = navData.course_tabs as Record<Role, CourseTab[]>
export const ADMIN_COURSE_TABS = navData.admin_course_tabs as CourseTab[]

const TEACHER_EXTRA_TABS: CourseTab[] = [{ id: 'bank', label: '课程题库', icon: 'file' }]

export function courseTabs(role: Role): CourseTab[] {
  if (role === 'admin') return ADMIN_COURSE_TABS
  const tabs = [...(COURSE_TABS[role] || [])]
  // 旧端教师课程页签另有「课程题库」，原型漏了；迁移期补回。
  // 在线监考、AI 语料不再是独立页签，分别并入「考试」「AI 助教」。
  if (role === 'teacher') {
    const examsIndex = tabs.findIndex((tab) => tab.id === 'exams')
    tabs.splice(examsIndex >= 0 ? examsIndex : 1, 0, ...TEACHER_EXTRA_TABS)
  }
  return tabs.filter((tab) => !courseTabHidden(role, tab.id))
}

export interface CourseTabSection {
  label: string
  items: CourseTab[]
}

const COURSE_TAB_SECTIONS: Record<Role, Array<{ label: string; ids: string[] }>> = {
  // 课程页签按语义分组（学习通式）：14~16 个页签平铺一列会超出侧栏一屏，
  // 分组后每组自带折叠点，任意时刻只展开当前关注的一组。
  // 分组只改「怎么摆」，不改「有哪些页签」——页签集合仍以 nav.json 为准，
  // 未被任何分组命中的页签会落到最后的「其他」组，不会凭空消失。
  student: [
    { label: '学习', ids: ['chapters', 'points', 'ai', 'graph'] },
    { label: '作业与测评', ids: ['tasks', 'exams', 'groupTasks', 'grades', 'wrongbook'] },
    { label: '资源与练习', ids: ['resources', 'practice', 'records'] },
    { label: '概览与交流', ids: ['overview', 'activities', 'groups', 'discussion', 'notices'] },
  ],
  teacher: [
    {
      label: '教学',
      ids: ['chapters', 'classes', 'groups', 'groupTasks', 'grading', 'interaction'],
    },
    { label: '作业与测评', ids: ['tasks', 'exams', 'grades', 'analytics', 'bank'] },
    { label: '工具与资源', ids: ['knowledge', 'graph', 'ai'] },
    { label: '概览与设置', ids: ['overview', 'discussion', 'notices', 'settings'] },
  ],
  admin: [
    { label: '概览', ids: ['overview'] },
    { label: '运行', ids: ['classes', 'content', 'exams', 'grades', 'analytics'] },
    { label: '资源与智能', ids: ['bank', 'graph', 'aiUsage'] },
    { label: '审批', ids: ['approval'] },
  ],
}

/**
 * 课程页签的分组结果。
 *
 * 组内顺序沿用 nav.json 的原始顺序（不是分组 ids 写的顺序）——
 * nav.json 是页签顺序的唯一真相源，分组只决定「谁跟谁在一起」。
 * 未被任何分组 ids 命中的页签落到末尾的「其他」组，不会凭空消失：
 * 往 nav.json 加页签却忘了改分组时，入口仍然可见，只是归到兜底组。
 */
export function courseTabSections(role: Role): CourseTabSection[] {
  const tabs = courseTabs(role)
  const sections = COURSE_TAB_SECTIONS[role] || []
  if (!sections.length) {
    return [{ label: '', items: tabs }]
  }
  const claimed = new Set(sections.flatMap((section) => section.ids))
  const rest = tabs.filter((tab) => !claimed.has(tab.id))
  const groups = sections.map((section) => ({
    label: section.label,
    items: tabs.filter((tab) => section.ids.includes(tab.id)),
  }))
  if (rest.length) {
    groups.push({ label: '其他', items: rest })
  }
  return groups.filter((section) => section.items.length > 0)
}

export function courseTabPath(role: Role, courseId: number | string, tab: string): string {
  return `/${role}/courses/${courseId}/${tab}`
}

export interface Metric {
  label: string
  value: number | string
  unit?: string
  note?: string
  tone?: string
  icon?: string
  /** 有值即渲染为可点击卡片（F-01/F-04）：鼠标、键盘与读屏都能进入对应页面。 */
  to?: string
}

export type Cell = string | { text?: string; chip?: string } | null

export interface Table {
  title: string
  columns: string[]
  rows: Cell[][]
}

export interface PageDef {
  title: string
  special?: string
}

const STUDENT_PAGES: Record<string, PageDef> = {
  home: { title: '工作台' },
  courses: {
    title: '课程中心',
    special: 'courses',
  },
  tasks: {
    title: '学习任务',
    special: 'tasks',
  },
  academic: {
    title: '学业档案',
    special: 'academic',
  },
  exams: {
    title: '我的考试',
    special: 'exams',
  },
  messages: {
    title: '系统消息',
    special: 'messages',
  },
  profile: {
    title: '个人中心',
    special: 'profile',
  },
  // 全局 AI 助手页由 StudentAssistantView 承接；学生侧栏保留一级入口。
  assistant: {
    title: 'AI 助教',
    special: 'assistant',
  },
  extensions: {
    title: '扩展能力',
    special: 'extensions',
  },
}

const TEACHER_PAGES: Record<string, PageDef> = {
  home: {
    title: '工作台',
  },
  courses: {
    title: '课程中心',
    special: 'courses',
  },
  createCourse: {
    title: '创建课程',
  },
  pending: {
    title: '待批阅',
  },
  bank: {
    title: '题库管理',
  },
  exams: {
    title: '试卷库',
  },
  grades: {
    title: '成绩管理',
  },
  interaction: {
    title: '课堂互动',
  },
  knowledge: {
    title: '知识点管理',
  },
  inbox: {
    title: '教学任务',
    special: 'inbox',
  },
  analytics: {
    title: '学情分析',
    special: 'analytics',
  },
  resources: {
    title: '资源中心',
    special: 'resources',
  },
  advising: {
    title: '我的班级',
    special: 'advising',
  },
  advisingProfile: {
    title: '班级画像',
    special: 'advising',
  },
  advisingAlerts: {
    title: '学生预警',
    special: 'advising',
  },
  advisingNotices: {
    title: '班级通知',
    special: 'advising',
  },
  messages: {
    title: '系统消息',
    special: 'messages',
  },
  profile: {
    title: '个人中心',
    special: 'profile',
  },
  extensions: {
    title: '扩展能力',
    special: 'extensions',
  },
}

const ADMIN_PAGES: Record<string, PageDef> = {
  home: { title: '治理总览' },
  colleges: {
    title: '学院与专业',
    special: 'colleges',
  },
  adminClasses: {
    title: '行政班',
    special: 'adminClasses',
  },
  users: {
    title: '用户与账号',
    special: 'users',
  },
  roles: {
    title: '角色与权限',
    special: 'roles',
  },
  semesters: {
    title: '学期管理',
    special: 'semesters',
  },
  approvals: {
    title: '课程审批',
    special: 'approvals',
  },
  courses: {
    title: '课程目录',
    special: 'courses',
  },
  teachingClasses: {
    title: '教学班监管',
    special: 'teachingClasses',
  },
  enrollments: {
    title: '选课与名单',
    special: 'enrollments',
  },
  supervision: {
    title: '教学监督',
    special: 'supervision',
  },
  examGovernance: {
    title: '考试治理',
    special: 'examGovernance',
  },
  grades: {
    title: '成绩与预警',
    special: 'grades',
  },
  adminQuestions: {
    title: '题库管理',
  },
  adminUploads: {
    title: '上传会话监控',
  },
  aiUsage: {
    title: 'AI 使用与治理',
    special: 'aiUsage',
  },
  adminAi: {
    title: 'AI 供应商',
    special: 'adminAi',
  },
  moderation: {
    title: '内容审核',
    special: 'moderation',
  },
  notices: {
    title: '通知公告',
    special: 'notices',
  },
  audit: {
    title: '操作与登录日志',
    special: 'audit',
  },
  sessions: {
    title: '会话管理',
    special: 'sessions',
  },
  system: {
    title: '系统设置',
    special: 'system',
  },
  profile: {
    title: '个人中心',
    special: 'profile',
  },
  extensions: {
    title: '扩展能力',
    special: 'extensions',
  },
}

export const PAGE_DEFS: Record<Role, Record<string, PageDef>> = {
  student: STUDENT_PAGES,
  teacher: TEACHER_PAGES,
  admin: ADMIN_PAGES,
}

export function pageDef(role: Role, page: string): PageDef {
  return PAGE_DEFS[role][page] || PAGE_DEFS[role].home
}

export const STYLE = navData.style as { name: string; en: string }
