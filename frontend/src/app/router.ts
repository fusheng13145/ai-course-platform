import { createRouter, createWebHistory } from 'vue-router'
import type { RouteLocationGeneric, RouteRecordRaw, Router, RouterHistory } from 'vue-router'
import { useAuthStore } from '@/shared/stores/auth'
import { installRouterGuard } from './router/guard'
import { cancelAllPendingRequests } from '@/shared/api/request'
import { ROLE_HOME } from './navigation/types'

const Shell = () => import('../design/Shell.vue')
const HomeView = () => import('../features/dashboard/views/HomeView.vue')
const StudentHomeView = () => import('../features/dashboard/views/StudentHomeView.vue')
const StudentSignInView = () => import('../features/learning/views/StudentSignInView.vue')
const StudentAssistantView = () => import('../features/ai/views/StudentAssistantView.vue')
const StudentExamsView = () => import('../features/assessment/views/StudentExamsView.vue')
const LoginView = () => import('../features/identity/views/LoginView.vue')
const RegisterView = () => import('../features/identity/views/RegisterView.vue')
const ForgotPasswordView = () => import('../features/identity/views/ForgotPasswordView.vue')
const LegalView = () => import('../features/legal/views/LegalView.vue')
const ErrorView = () => import('./views/ErrorView.vue')
/** 沉浸式答题 / 作业页：挂在 Shell 之外，全屏无侧边栏 */
const ExamRoomView = () => import('../features/assessment/views/ExamRoomView.vue')
const AssignmentView = () => import('../features/assessment/views/AssignmentView.vue')
const ExamReviewView = () => import('../features/assessment/views/ExamReviewView.vue')
/** 沉浸式章节学习页：同样挂在 Shell 之外；学生在此完成学习，教师进入为预览 */
const ChapterLearnView = () => import('../features/learning/views/ChapterLearnView.vue')

function homeFor(roleValue: unknown): string {
  const role = String(roleValue || '')
    .trim()
    .toLowerCase()
  if (role === 'student' || role === 'teacher' || role === 'admin') return ROLE_HOME[role]
  return ''
}

const authRedirect = () => {
  const auth = useAuthStore()
  if (!auth.isLoggedIn) return true
  return homeFor(auth.effectiveRole || auth.userRole) || '/login'
}
const GlobalPage = () => import('./views/GlobalPage.vue')
const AdminQuestionsView = () => import('../features/admin/views/AdminQuestionsView.vue')
const AdminUploadsView = () => import('../features/admin/views/AdminUploadsView.vue')
const CoursesView = () => import('../features/course/views/CoursesView.vue')
const CourseView = () => import('../features/course/views/CourseView.vue')
const CreateCourseView = () => import('../features/course/views/CreateCourseView.vue')
const PendingGradingView = () => import('../features/assessment/views/PendingGradingView.vue')
const AnalyticsView = () => import('../features/analytics/views/AnalyticsView.vue')
const TeacherResourcesView = () => import('../features/resource/views/TeacherResourcesView.vue')

const page = (
  path: string,
  role: 'STUDENT' | 'TEACHER' | 'ADMIN',
  pageKey: string,
  title: string,
) => ({
  path,
  component: GlobalPage,
  meta: { role, pageKey, title },
})

/**
 * 旧全局图谱地址统一回课程空间：带 courseId 时落到该课程图谱页，
 * 没有课程上下文才回课程中心。chapter 查询参数一并带到课程图谱。
 */
function legacyGraphTarget(to: RouteLocationGeneric): string {
  const rawCourseId = Array.isArray(to.query.courseId) ? to.query.courseId[0] : to.query.courseId
  const courseId = Number(rawCourseId)
  if (!Number.isFinite(courseId) || courseId <= 0) return '/student/courses'
  const rawChapter = Array.isArray(to.query.chapter) ? to.query.chapter[0] : to.query.chapter
  const chapter = rawChapter ? `?chapter=${encodeURIComponent(String(rawChapter))}` : ''
  return `/student/courses/${courseId}/graph${chapter}`
}

export const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    component: LoginView,
    meta: { requiresAuth: false, title: '登录' },
    beforeEnter: authRedirect,
  },
  {
    path: '/register',
    component: RegisterView,
    meta: { requiresAuth: false, title: '注册' },
    beforeEnter: authRedirect,
  },
  {
    path: '/forgot-password',
    component: ForgotPasswordView,
    meta: { requiresAuth: false, title: '找回密码' },
  },
  {
    path: '/agreement',
    component: LegalView,
    props: { kind: 'agreement' },
    meta: { requiresAuth: false, title: '用户服务协议' },
  },
  {
    path: '/privacy',
    component: LegalView,
    props: { kind: 'privacy' },
    meta: { requiresAuth: false, title: '隐私政策' },
  },
  {
    path: '/403',
    component: ErrorView,
    meta: { requiresAuth: false, errorCode: '403', title: '无权限' },
  },
  {
    path: '/404',
    component: ErrorView,
    meta: { requiresAuth: false, errorCode: '404', title: '页面不存在' },
  },
  {
    path: '/503',
    component: ErrorView,
    meta: { requiresAuth: false, errorCode: '503', title: '服务连接失败' },
  },
  {
    // 沉浸式考试：独立全屏路由，不进 Shell（无侧边栏），答题过程不被打断
    path: '/exam-room/:paperId',
    component: ExamRoomView,
    meta: { requiresAuth: true, role: 'STUDENT', title: '在线考试' },
  },
  {
    // 沉浸式作业：独立全屏路由，详情 + 作答 + 提交都在这一页完成
    path: '/assignment/:taskId',
    component: AssignmentView,
    meta: { requiresAuth: true, role: 'STUDENT', title: '作业提交' },
  },
  {
    // 沉浸式章节学习：任务点正文流 + 右栏（目录 / 讨论 / 笔记 / 标注）。
    // 不限定单一角色：学生产生学习数据，教师 / 管理员进入为只读预览（写端点在服务端按角色拦截）。
    path: '/learn/:courseId/:chapterId/:itemId?',
    component: ChapterLearnView,
    meta: { requiresAuth: true, title: '章节学习' },
  },
  {
    path: '/',
    component: Shell,
    meta: { requiresAuth: true, title: '新版工作台' },
    redirect: () => {
      const auth = useAuthStore()
      if (!auth.isLoggedIn) return '/login'
      return homeFor(auth.effectiveRole || auth.userRole) || '/login'
    },
    children: [
      {
        path: 'student/home',
        component: StudentHomeView,
        meta: { role: 'STUDENT', pageKey: 'home', title: '学习首页' },
      },
      {
        path: 'student/courses',
        component: CoursesView,
        meta: { role: 'STUDENT', pageKey: 'courses', title: '课程中心' },
      },
      {
        path: 'student/sign-in/:id',
        component: StudentSignInView,
        meta: { role: 'STUDENT', pageKey: 'home', title: '课堂签到' },
      },
      {
        path: 'student/courses/:id/:tab?',
        component: CourseView,
        meta: { role: 'STUDENT', courseSpace: true, title: '课程空间' },
      },
      page('student/tasks', 'STUDENT', 'tasks', '学习任务'),
      {
        // 知识图谱只在课程空间内提供；旧全局入口统一回课程空间。
        path: 'student/graph',
        redirect: legacyGraphTarget,
      },
      {
        // 更早的视觉/书签地址，同样保留兼容重定向。
        path: 'student/knowledge-graph',
        redirect: legacyGraphTarget,
      },
      page('student/academic', 'STUDENT', 'academic', '学业档案'),
      {
        path: 'student/exams',
        component: StudentExamsView,
        meta: { role: 'STUDENT', pageKey: 'exams', title: '我的考试' },
      },
      page('student/messages', 'STUDENT', 'messages', '系统消息'),
      page('student/profile', 'STUDENT', 'profile', '个人中心'),
      { path: 'student/extensions', redirect: '/student/courses' },
      {
        path: 'student/assistant',
        component: StudentAssistantView,
        meta: { role: 'STUDENT', pageKey: 'assistant', title: 'AI 助教' },
      },

      {
        path: 'teacher/home',
        component: HomeView,
        meta: { role: 'TEACHER', pageKey: 'home', title: '工作台' },
      },
      {
        path: 'teacher/courses',
        component: CoursesView,
        meta: { role: 'TEACHER', pageKey: 'courses', title: '课程中心' },
      },
      {
        path: 'teacher/courses/create',
        component: CreateCourseView,
        meta: { role: 'TEACHER', pageKey: 'createCourse', title: '创建课程' },
      },
      {
        path: 'teacher/courses/:id/:tab?',
        component: CourseView,
        meta: { role: 'TEACHER', courseSpace: true, title: '课程空间' },
      },
      {
        // 待批阅汇总页（F-02）：工作台「待批阅任务」卡的落地页，按课程分组后直达批阅页。
        path: 'teacher/pending',
        component: PendingGradingView,
        meta: { role: 'TEACHER', pageKey: 'pending', title: '待批阅' },
      },
      {
        path: 'teacher/bank',
        redirect: '/teacher/courses',
        meta: { role: 'TEACHER', pageKey: 'bank', title: '题库管理' },
      },
      {
        path: 'teacher/exams',
        redirect: '/teacher/courses',
        meta: { role: 'TEACHER', pageKey: 'exams', title: '试卷库' },
      },
      {
        // 考试阅卷台：主观题人工评分 + 逐份答卷查看
        path: 'teacher/exams/:paperId/review',
        component: ExamReviewView,
        meta: { role: 'TEACHER', pageKey: 'exams', title: '考试阅卷' },
      },
      {
        path: 'teacher/grades',
        redirect: '/teacher/courses',
        meta: { role: 'TEACHER', pageKey: 'grades', title: '成绩管理' },
      },
      {
        path: 'teacher/interaction',
        redirect: '/teacher/courses',
        meta: { role: 'TEACHER', pageKey: 'interaction', title: '课堂互动' },
      },
      {
        path: 'teacher/knowledge-management',
        redirect: '/teacher/courses',
        meta: { role: 'TEACHER', pageKey: 'knowledge', title: '知识点管理' },
      },
      page('teacher/inbox', 'TEACHER', 'inbox', '教学任务'),
      {
        // 学情分析（F-03）：人数口径与首页同源，均为 /teacher/dashboard 的聚合读数
        path: 'teacher/analytics',
        component: AnalyticsView,
        meta: { role: 'TEACHER', pageKey: 'analytics', title: '学情分析' },
      },
      {
        path: 'teacher/resources',
        component: TeacherResourcesView,
        meta: { role: 'TEACHER', pageKey: 'resources', title: '资源中心' },
      },
      page('teacher/advising', 'TEACHER', 'advising', '我的班级'),
      page('teacher/advising/profile', 'TEACHER', 'advisingProfile', '班级画像'),
      page('teacher/advising/alerts', 'TEACHER', 'advisingAlerts', '学生预警'),
      page('teacher/advising/notices', 'TEACHER', 'advisingNotices', '班级通知'),
      page('teacher/messages', 'TEACHER', 'messages', '系统消息'),
      page('teacher/profile', 'TEACHER', 'profile', '个人中心'),
      { path: 'teacher/extensions', redirect: '/teacher/courses' },

      {
        path: 'admin/home',
        component: HomeView,
        meta: { role: 'ADMIN', pageKey: 'home', title: '治理总览' },
      },
      {
        path: 'admin/courses',
        component: CoursesView,
        meta: { role: 'ADMIN', pageKey: 'courses', title: '课程目录' },
      },
      {
        path: 'admin/courses/create',
        component: CreateCourseView,
        meta: { role: 'ADMIN', pageKey: 'courses', title: '新建开课任务' },
      },
      {
        path: 'admin/courses/:id/:tab?',
        component: CourseView,
        meta: { role: 'ADMIN', courseSpace: true, title: '课程治理' },
      },
      page('admin/colleges', 'ADMIN', 'colleges', '学院与专业'),
      page('admin/classes', 'ADMIN', 'adminClasses', '行政班'),
      page('admin/users', 'ADMIN', 'users', '用户与账号'),
      page('admin/roles', 'ADMIN', 'roles', '角色与权限'),
      page('admin/semesters', 'ADMIN', 'semesters', '学期管理'),
      page('admin/approvals', 'ADMIN', 'approvals', '课程审批'),
      page('admin/teaching-classes', 'ADMIN', 'teachingClasses', '教学班监管'),
      page('admin/enrollments', 'ADMIN', 'enrollments', '选课与名单'),
      page('admin/supervision', 'ADMIN', 'supervision', '教学监督'),
      page('admin/exam-governance', 'ADMIN', 'examGovernance', '考试治理'),
      page('admin/grades', 'ADMIN', 'grades', '成绩与预警'),
      page('admin/ai-usage', 'ADMIN', 'aiUsage', 'AI 使用与治理'),
      page('admin/ai-provider', 'ADMIN', 'adminAi', 'AI 供应商'),
      {
        path: 'admin/questions',
        component: AdminQuestionsView,
        meta: { role: 'ADMIN', pageKey: 'adminQuestions', title: '题库管理' },
      },
      {
        path: 'admin/uploads',
        component: AdminUploadsView,
        meta: { role: 'ADMIN', pageKey: 'adminUploads', title: '上传会话监控' },
      },
      page('admin/moderation', 'ADMIN', 'moderation', '内容审核'),
      page('admin/notices', 'ADMIN', 'notices', '通知公告'),
      page('admin/audit', 'ADMIN', 'audit', '操作与登录日志'),
      page('admin/sessions', 'ADMIN', 'sessions', '会话管理'),
      page('admin/system', 'ADMIN', 'system', '系统设置'),
      page('admin/profile', 'ADMIN', 'profile', '个人中心'),
      { path: 'admin/extensions', redirect: '/admin/courses' },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    component: ErrorView,
    meta: { requiresAuth: false, errorCode: '404', title: '页面不存在' },
  },
]

/**
 * 给任意 router 装上 的鉴权守卫：落点固定在本命名空间内，
 * 因此旧 router 摘除后 仍能独立完成登录态校验、权限探针与角色门禁。
 */
export function installGuards(router: Router): void {
  installRouterGuard(router, () => ({
    loginPath: '/login',
    forbiddenPath: '/403',
    unavailablePath: '/503',
  }))
  // 2026-11-14 P2-5：路由切换后取消上一页遗留的在途请求——此前
  // cancelAllPendingRequests 全仓零调用，「页面切换统一取消」是死功能，旧页响应
  // 仍会写入新页状态。放在 afterEach（守卫探针 fetchPermissions 之后发起，
  // 不会被误杀）；新页请求在 afterEach 之后才发出，不受影响。
  router.afterEach(() => {
    cancelAllPendingRequests()
  })
}

/**
 * 独立可用的 router（测试传 createMemoryHistory，正式环境用浏览器历史）。
 */
export function createAppRouter(history: RouterHistory = createWebHistory()): Router {
  const router = createRouter({ history, routes: routes })
  installGuards(router)
  return router
}

/** 正式应用的唯一 router：入口与 HTTP 宿主共用同一个实例 */
export const appRouter = createAppRouter()
