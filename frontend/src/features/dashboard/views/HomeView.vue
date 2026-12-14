<template>
  <section class="module hv">
    <header class="page-head">
      <div class="page-head-main">
        <div class="page-date">{{ roleLabel }} · {{ todayLabel }}</div>
        <h1>{{ greeting }}，{{ displayName }}</h1>
        <p class="page-summary">{{ summaryLine }}</p>
      </div>
      <div class="page-head-actions">
        <button class="btn btn-ghost" @click="secondaryAction">{{ secondary.label }}</button>
        <button class="btn btn-primary" @click="primaryAction">
          {{ primary.label }}
          <Icon name="arrow" />
        </button>
      </div>
    </header>

    <dl class="kpi-grid hv-stats" aria-label="今日关键指标">
      <div v-for="metric in stats" :key="metric.label" class="kpi hv-stat">
        <dt>
          <small>{{ metric.label }}</small>
        </dt>
        <dd class="v">
          {{ metric.value }}<u v-if="metric.unit">{{ metric.unit }}</u>
        </dd>
        <dd class="m hv-stat-note">{{ metric.note || '实时读数' }}</dd>
      </div>
    </dl>

    <div class="hv-grid">
      <section class="card hv-courses">
        <header class="card-head">
          <div>
            <h2>{{ courseTitle }}</h2>
          </div>
          <button class="text-btn" @click="goCourses">全部课程 <Icon name="arrow" /></button>
        </header>

        <div v-if="courseLoading" class="hv-course-grid" role="status" aria-label="正在加载课程">
          <div v-for="index in 4" :key="index" class="hv-course-skeleton" aria-hidden="true">
            <SkeletonBlock :lines="3" :height="12" :widths="['28%', '92%', '64%']" />
          </div>
        </div>
        <div v-else-if="courseError" class="callout danger" role="alert">
          <span>课程</span>
          <p>{{ courseError }}</p>
          <button class="btn btn-sm" @click="loadHome()">重试</button>
        </div>
        <div v-else-if="courses.length" class="hv-course-grid">
          <template v-if="role === 'admin'">
            <CourseFolderCard
              v-for="course in courses"
              :key="course.id"
              :course="adminCard(course)"
              :approval="course.approvalStatus"
              role="admin"
              @open="openCourse"
            />
          </template>
          <template v-else>
            <button
              v-for="course in courses"
              :key="course.id"
              class="hv-course"
              @click="openCourse(course.id)"
            >
              <span class="hv-course-top">
                <span class="hv-course-pct">{{ pctText(course.progress) }}</span>
              </span>
              <strong class="hv-course-name">{{ course.name }}</strong>
              <span v-if="courseMeta(course)" class="hv-course-meta">{{ courseMeta(course) }}</span>
              <span v-if="course.progress !== null" class="track hv-course-bar">
                <i :style="{ width: pctText(course.progress) }"></i>
              </span>
            </button>
          </template>
        </div>
        <div v-else class="empty-state compact"><b>暂无课程</b></div>
      </section>

      <aside class="hv-side">
        <section class="card hv-queue">
          <header class="card-head">
            <div>
              <h2>{{ queueTitle }}</h2>
            </div>
            <button class="text-btn" @click="goQueue">
              {{ role === 'admin' ? '进入审批' : '查看全部' }} <Icon name="arrow" />
            </button>
          </header>

          <div v-if="queueLoading" class="hv-loading" role="status" aria-label="正在加载待办">
            <SkeletonBlock :lines="4" :height="10" :widths="['88%', '70%', '94%', '60%']" />
          </div>
          <div v-else-if="queueError" class="callout danger" role="alert">
            <span>待办</span>
            <p>{{ queueError }}</p>
            <button class="btn btn-sm" @click="loadHome()">重试</button>
          </div>
          <ol v-else-if="queueRows.length" class="hv-queue-list">
            <li
              v-for="item in queueRows"
              :key="item.key"
              class="hv-task"
              :class="{ 'is-link': Boolean(item.to) }"
              @click="item.to ? go(item.to) : undefined"
            >
              <span class="hv-task-body">
                <strong>{{ item.title }}</strong>
                <small>{{ item.meta }}</small>
              </span>
            </li>
          </ol>
          <div v-else-if="role === 'admin'" class="hv-empty-note">
            <b>审批队列已清空</b>
            <button class="text-btn" @click="go('/admin/courses')">
              复核课程目录 <Icon name="arrow" />
            </button>
          </div>
          <div v-else class="empty-state compact">
            <b>{{ queueEmptyTitle }}</b>
          </div>
          <footer class="hv-panel-foot">
            <span class="mono">{{ queueCountLabel }}</span>
            <span v-if="queueTruncated">{{ queueTruncated }}</span>
          </footer>
        </section>

        <section class="card hv-feed">
          <header class="card-head">
            <div>
              <h2>最近动态</h2>
            </div>
            <span class="chip" :class="feedChipClass">{{ feedChip }}</span>
          </header>
          <div v-if="feedLoading" class="hv-loading" role="status" aria-label="正在加载动态">
            <SkeletonBlock :lines="3" :height="10" :widths="['74%', '58%', '82%']" />
          </div>
          <div v-else-if="feedError" class="callout danger" role="alert">
            <span>动态</span>
            <p>{{ feedError }}</p>
            <button class="btn btn-sm" @click="loadHome()">重试</button>
          </div>
          <ul v-else-if="feedRows.length" class="hv-feed-list">
            <li v-for="item in feedRows" :key="item.key">
              <span class="hv-feed-dot" :data-tone="item.tone"></span>
              <span class="hv-feed-title">{{ item.title }}</span>
              <time>{{ item.time }}</time>
            </li>
          </ul>
          <div v-else class="empty-state compact"><b>暂无动态</b></div>
        </section>
      </aside>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import Icon from '../../../design/components/Icon.vue'
import CourseFolderCard from '../../course/components/CourseFolderCard.vue'
import SkeletonBlock from '../../../design/components/SkeletonBlock.vue'
import { useUi } from '../../../design/composables/ui'
import {
  getCourseCatalog,
  loadAdminOverview,
  loadNotifications,
  loadStudentDashboard,
  type CourseCard,
  type Notification,
} from '../../course/api/index'
import { pickList, unwrap } from '@/shared/utils/response'
import analyticsTeacherApi from '@/features/analytics/api/teacher'
import taskApi from '@/features/assessment/api/task'
import examApi from '@/features/assessment/api/exam'
import courseApi from '@/features/course/api/course'

type Dict = Record<string, unknown>

interface HomeCourse {
  id: number
  name: string
  code: string
  teacher: string
  semester: string
  students: number | null
  pending: number | null
  progress: number | null
  status: string
  approvalStatus: string
}

interface QueueRow {
  key: string
  title: string
  meta: string
  action: string
  to: string | null
  avatar: string
}

interface FeedRow {
  key: string
  title: string
  time: string
  tone: string
}

interface Kpi {
  label: string
  value: string | number
  unit?: string
  note?: string
  to?: string
}

const router = useRouter()
const { role, displayName, roleLabel, auth } = useUi()
const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 12) return '早上好'
  if (hour < 18) return '下午好'
  return '晚上好'
})
const todayLabel = computed(() =>
  new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(
    new Date(),
  ),
)

const studentData = ref<Dict | null>(null)
const teacherDashboard = ref<Dict | null>(null)
const teacherPending = ref<Dict[] | null>(null)
const teacherPapers = ref<Dict[] | null>(null)
const teacherPapersPartial = ref(false)
const adminOverview = ref<Dict | null>(null)
const adminStats = ref<Dict | null>(null)
const adminCourses = ref<Dict[] | null>(null)
const notifications = ref<Notification[]>([])

const courseLoading = ref(true)
const courseError = ref('')
const queueLoading = ref(true)
const queueError = ref('')
const feedLoading = ref(true)
const feedError = ref('')

let loadSeq = 0

const isDict = (value: unknown): value is Dict =>
  Boolean(value) && typeof value === 'object' && !Array.isArray(value)

const num = (value: unknown): number | null => {
  if (value === null || value === undefined || value === '') return null
  const n = Number(value)
  return Number.isFinite(n) ? n : null
}

const str = (value: unknown, fallback = ''): string => {
  if (value === null || value === undefined) return fallback
  const s = String(value).trim()
  return s || fallback
}

const formatDateTime = (value: unknown): string => {
  const s = str(value)
  return s ? s.replace('T', ' ').slice(0, 16) : '—'
}

const pctText = (value: number | null): string =>
  value === null ? '--' : `${Math.max(0, Math.min(100, Math.round(value)))}%`

function toHomeCourse(raw: Dict): HomeCourse {
  const id = num(raw.courseId ?? raw.id) ?? 0
  return {
    id,
    name: str(raw.name ?? raw.courseName, `课程 #${id}`),
    code: str(raw.code),
    teacher: str(raw.teacherName ?? raw.teacher),
    semester: str(raw.semester),
    students: num(raw.studentCount),
    pending: num(raw.pendingGrading ?? raw.pending),
    progress: num(raw.progress ?? raw.avgProgress),
    status: str(raw.status),
    approvalStatus: str(raw.approvalStatus),
  }
}

const studentCourses = computed<Dict[]>(() => {
  const rows = studentData.value?.courses
  return Array.isArray(rows) ? rows.filter(isDict) : []
})

const studentSummary = computed<Dict>(() => {
  const summary = studentData.value?.summary
  return isDict(summary) ? summary : {}
})

const studentTodos = computed<Dict | null>(() => {
  const todos = studentData.value?.todos
  return isDict(todos) ? todos : null
})

const studentTodoLists = computed(() => {
  const assignments = studentTodos.value?.assignments
  const exams = studentTodos.value?.exams
  const signIns = studentTodos.value?.signIns
  return {
    assignments: Array.isArray(assignments) ? assignments.filter(isDict) : [],
    exams: Array.isArray(exams) ? exams.filter(isDict) : [],
    signIns: Array.isArray(signIns) ? signIns.filter(isDict) : [],
  }
})

const studentProgressAvg = computed<number | null>(() => {
  const values = studentCourses.value
    .map((course) => num(course.progress))
    .filter((value): value is number => value !== null)
  if (!values.length) return null
  return Math.round(values.reduce((sum, value) => sum + value, 0) / values.length)
})

const teacherCourseCards = computed<Dict[]>(() => {
  const cards = teacherDashboard.value?.courseCards
  return Array.isArray(cards) ? cards.filter(isDict) : []
})

const teacherUpcomingPapers = computed<Dict[] | null>(() => {
  if (!teacherPapers.value) return null
  const now = Date.now()
  return teacherPapers.value.filter((paper) => {
    if (str(paper.status).toUpperCase() !== 'PUBLISHED') return false
    const start = Date.parse(str(paper.startTime))
    const end = Date.parse(str(paper.endTime))
    const hasStart = !Number.isNaN(start)
    const hasEnd = !Number.isNaN(end)
    if (!hasStart && !hasEnd) return false
    return !hasEnd || end >= now
  })
})

const adminPendingCourses = computed<Dict[]>(() =>
  (adminCourses.value ?? []).filter((row) => str(row.approvalStatus).toUpperCase() === 'PENDING'),
)

const courses = computed<HomeCourse[]>(() => {
  if (role.value === 'student') return studentCourses.value.map(toHomeCourse)
  if (role.value === 'teacher') return teacherCourseCards.value.map(toHomeCourse)
  return (adminCourses.value ?? []).map(toHomeCourse)
})

function courseNameOf(courseId: unknown): string {
  const id = num(courseId)
  if (id === null) return '课程未知'
  return courses.value.find((course) => course.id === id)?.name || `课程 #${id}`
}

const studentQueueRows = computed<QueueRow[]>(() => {
  const lists = studentTodoLists.value
  const coursePath = (courseId: unknown, tab: string) => {
    const id = num(courseId)
    return id === null ? '/student/courses' : `/student/courses/${id}/${tab}`
  }
  return [
    ...lists.assignments.map((row) => ({
      key: `assignment-${str(row.taskId ?? row.id)}`,
      title: str(row.title, '作业'),
      meta: `${courseNameOf(row.courseId)} · ${
        str(row.dueDate) ? `截止 ${formatDateTime(row.dueDate)}` : '未设置截止'
      }`,
      action: '查看',
      to: coursePath(row.courseId, 'tasks'),
      avatar: '作',
    })),
    ...lists.exams.map((row) => ({
      key: `exam-${str(row.examPaperId ?? row.id)}`,
      title: str(row.title, '考试'),
      meta: `${courseNameOf(row.courseId)} · ${
        str(row.startTime) ? `开考 ${formatDateTime(row.startTime)}` : '时间待定'
      }`,
      action: '查看',
      to: coursePath(row.courseId, 'exams'),
      avatar: '考',
    })),
    ...lists.signIns.map((row) => ({
      key: `signin-${str(row.signInId ?? row.id)}`,
      title: str(row.title, '签到'),
      meta: `${courseNameOf(row.courseId)} · ${
        str(row.closedAt) ? `关闭 ${formatDateTime(row.closedAt)}` : '关闭时间待定'
      }`,
      action: '查看',
      to: `/student/sign-in/${str(row.signInId ?? row.id)}`,
      avatar: '签',
    })),
  ]
})

const queueRows = computed<QueueRow[]>(() => {
  if (role.value === 'teacher') {
    return (teacherPending.value ?? []).slice(0, 6).map((row) => {
      const courseId = num(row.courseId)
      return {
        key: `grading-${str(row.id)}`,
        title: str(row.title, '待批阅任务'),
        meta: `${courseNameOf(row.courseId)} · ${
          str(row.dueDate) ? `截止 ${formatDateTime(row.dueDate)}` : '未设置截止'
        }`,
        action: '批阅',
        to: courseId === null ? null : `/teacher/courses/${courseId}/grading`,
        avatar: '批',
      }
    })
  }
  if (role.value === 'admin') {
    return adminPendingCourses.value.slice(0, 6).map((row) => {
      const id = num(row.id ?? row.courseId) ?? 0
      return {
        key: `approval-${id}`,
        title: str(row.name ?? row.courseName, `课程 #${id}`),
        meta: [str(row.code), str(row.semester)].filter(Boolean).join(' · ') || `课程 #${id}`,
        action: '审批',
        to: id ? `/admin/courses/${id}/overview` : null,
        avatar: '审',
      }
    })
  }
  return studentQueueRows.value.slice(0, 6)
})

const queueTotal = computed(() => {
  if (role.value === 'teacher') return teacherPending.value?.length ?? 0
  if (role.value === 'admin') return adminPendingCourses.value.length
  return studentQueueRows.value.length
})

const queueTruncated = computed(() =>
  queueTotal.value > 6 ? `共 ${queueTotal.value} 条，显示前 6 条` : '',
)

const studentMetrics = computed<Kpi[]>(() => {
  const data = studentData.value
  const summary = studentSummary.value
  const lists = studentTodoLists.value
  const courseCount = data ? (num(summary.courseCount) ?? studentCourses.value.length) : null
  const progress = data ? studentProgressAvg.value : null
  const todoCount =
    data && studentTodos.value
      ? lists.assignments.length + lists.exams.length + lists.signIns.length
      : null
  return [
    {
      label: '已选课程',
      value: courseCount ?? '--',
      unit: courseCount === null ? undefined : '门',
      note: courseCount === null ? '暂不可用' : '本学期在修',
      to: '/student/courses',
    },
    {
      label: '学习进度',
      value: progress ?? '--',
      unit: progress === null ? undefined : '%',
      note: progress === null ? '暂不可用' : '全部课程平均',
      to: '/student/courses',
    },
    {
      label: '待办事项',
      value: todoCount ?? '--',
      unit: todoCount === null ? undefined : '项',
      note: todoCount === null ? '暂不可用' : '作业 · 考试 · 签到',
      to: '/student/tasks',
    },
  ]
})

const teacherMetrics = computed<Kpi[]>(() => {
  const dashboard = teacherDashboard.value
  const courseCount = dashboard
    ? (num(dashboard.courseCount) ?? teacherCourseCards.value.length)
    : null
  const pending = teacherPending.value ? teacherPending.value.length : null
  const upcoming = teacherPapers.value ? (teacherUpcomingPapers.value?.length ?? 0) : null
  const students = dashboard ? num(dashboard.studentCount) : null
  return [
    {
      label: '我的课程',
      value: courseCount ?? '--',
      unit: courseCount === null ? undefined : '门',
      note: courseCount === null ? '暂不可用' : '本学期在授',
      to: '/teacher/courses',
    },
    {
      label: '待批阅任务',
      value: pending ?? '--',
      unit: pending === null ? undefined : '项',
      note: pending === null ? '暂不可用' : pending ? '需要处理' : '队列已清空',
      to: '/teacher/pending',
    },
    {
      label: '近期考试',
      value: upcoming ?? '--',
      unit: upcoming === null ? undefined : '场',
      note:
        upcoming === null
          ? '暂不可用'
          : teacherPapersPartial.value
            ? '部分课程未加载'
            : '已发布未结束',
      to: '/teacher/exams',
    },
    {
      label: '学生总数',
      value: students ?? '--',
      unit: students === null ? undefined : '人',
      note: students === null ? '暂不可用' : '覆盖全部课程',
      to: '/teacher/analytics',
    },
  ]
})

const adminMetrics = computed<Kpi[]>(() => {
  const overview = adminOverview.value ?? {}
  const dashboard = adminStats.value ?? {}
  const totalUsers = num(overview.totalUsers) ?? num(dashboard.totalUsers)
  const totalCourses =
    num(overview.totalCourses) ??
    num(dashboard.totalCourses) ??
    (adminCourses.value ? adminCourses.value.length : null)
  const pending = adminCourses.value ? adminPendingCourses.value.length : null
  const activeUsers = num(dashboard.activeUsers)
  return [
    {
      label: '平台用户',
      value: totalUsers ?? '--',
      unit: totalUsers === null ? undefined : '人',
      note: totalUsers === null ? '暂不可用' : '学生 · 教师 · 管理员',
      to: '/admin/users',
    },
    {
      label: '课程总数',
      value: totalCourses ?? '--',
      unit: totalCourses === null ? undefined : '门',
      note: totalCourses === null ? '暂不可用' : '含草稿与归档',
      to: '/admin/courses',
    },
    {
      label: '待审批课程',
      value: pending ?? '--',
      unit: pending === null ? undefined : '门',
      note: pending === null ? '暂不可用' : pending ? '需要复核' : '审批队列已清空',
      to: '/admin/approvals',
    },
    {
      label: '启用用户',
      value: activeUsers ?? '--',
      unit: activeUsers === null ? undefined : '人',
      note: activeUsers === null ? '暂不可用' : '当前可登录账号',
      to: '/admin/users',
    },
  ]
})

const stats = computed<Kpi[]>(() => {
  if (role.value === 'teacher') return teacherMetrics.value
  if (role.value === 'admin') return adminMetrics.value
  return studentMetrics.value
})

const summaryLine = computed(() => {
  if (role.value === 'teacher') {
    return `${teacherMetrics.value[0].value} 门课程在授 · ${teacherMetrics.value[1].value} 项作业待批阅 · ${teacherMetrics.value[3].value} 名学生在学`
  }
  if (role.value === 'admin') {
    return `${adminMetrics.value[0].value} 名用户 · ${adminMetrics.value[1].value} 门课程 · ${adminMetrics.value[2].value} 门待审批`
  }
  return `${studentMetrics.value[0].value} 门课程在学 · 平均进度 ${studentMetrics.value[1].value}% · ${studentMetrics.value[2].value} 项待办`
})

const feedRows = computed<FeedRow[]>(() =>
  notifications.value.slice(0, 4).map((item) => ({
    key: String(item.id),
    title: item.title,
    time: formatDateTime(item.time),
    tone: item.unread ? 'accent' : 'info',
  })),
)

const unreadCount = computed(() => notifications.value.filter((item) => item.unread).length)

const courseTitle = computed(() => (role.value === 'admin' ? '课程目录' : '在授课程'))

const queueTitle = computed(() => {
  if (role.value === 'teacher') return '待批阅'
  if (role.value === 'admin') return '待审批'
  return '今日待办'
})
const queueEmptyTitle = computed(() => {
  if (role.value === 'teacher') return '暂无待批阅任务'
  if (role.value === 'admin') return '暂无待审批课程'
  return '暂无待办'
})
const queueCountLabel = computed(() => {
  if (queueLoading.value) return '加载中'
  if (queueError.value) return '暂不可用'
  return `${queueTotal.value} 项`
})

const feedChip = computed(() => {
  if (feedLoading.value) return '加载中'
  if (feedError.value) return '暂不可用'
  return unreadCount.value > 0 ? `${unreadCount.value} 条未读` : '全部已读'
})
const feedChipClass = computed(() =>
  feedError.value ? 'chip-danger' : unreadCount.value > 0 ? 'chip-warn' : 'chip-mute',
)

const primary = computed(() => {
  if (role.value === 'student') return { label: '继续学习' }
  if (role.value === 'teacher') return { label: '开始批阅' }
  return { label: '课程审批' }
})
const secondary = computed(() => {
  if (role.value === 'student') return { label: '问 AI 助手' }
  if (role.value === 'teacher') return { label: '我的课程' }
  return { label: '教学班监管' }
})

function adminCard(course: HomeCourse): CourseCard {
  return {
    id: course.id,
    name: course.name,
    code: course.code,
    teacher: course.teacher,
    semester: course.semester,
    progress: course.progress ?? 0,
    students: course.students ?? 0,
    pending: course.pending ?? 0,
    short: '',
    tone: 0,
    status: course.status,
  }
}

function courseMeta(course: HomeCourse): string {
  if (role.value === 'teacher') {
    return (
      [
        course.students === null ? '' : `${course.students} 名学生`,
        course.pending === null ? '' : `${course.pending} 项待批`,
        course.semester,
      ]
        .filter(Boolean)
        .join(' · ') || '本人负责'
    )
  }
  return course.code || course.semester
}

function go(path: string | null) {
  if (path) router.push(path)
}

function goCourses() {
  router.push(`/${role.value}/courses`)
}

function openCourse(id: number) {
  // 与课程中心同口径：课程空间开在新标签页，工作台保留
  const href = router.resolve(`/${role.value}/courses/${id}/overview`).href
  auth.mirrorUserForNewTab()
  window.open(href, '_blank', 'noopener')
}

function goQueue() {
  if (role.value === 'student') router.push('/student/courses')
  else if (role.value === 'teacher') router.push('/teacher/pending')
  else router.push('/admin/approvals')
}

function primaryAction() {
  if (role.value === 'student') {
    const id = courses.value[0]?.id
    router.push(id ? `/student/courses/${id}/chapters` : '/student/courses')
    return
  }
  if (role.value === 'teacher') {
    router.push('/teacher/pending')
    return
  }
  router.push('/admin/approvals')
}

function secondaryAction() {
  if (role.value === 'student') {
    const id = courses.value[0]?.id
    router.push(id ? `/student/courses/${id}/ai` : '/student/assistant')
    return
  }
  if (role.value === 'teacher') {
    router.push('/teacher/courses')
    return
  }
  router.push('/admin/teaching-classes')
}

async function fetchFeed() {
  try {
    notifications.value = await loadNotifications(true)
    feedError.value = ''
  } catch {
    notifications.value = []
    feedError.value = '通知加载失败，请重试'
  } finally {
    feedLoading.value = false
  }
}

function resetState() {
  studentData.value = null
  teacherDashboard.value = null
  teacherPending.value = null
  teacherPapers.value = null
  teacherPapersPartial.value = false
  adminOverview.value = null
  adminStats.value = null
  adminCourses.value = null
  notifications.value = []
  courseLoading.value = true
  courseError.value = ''
  queueLoading.value = true
  queueError.value = ''
  feedLoading.value = true
  feedError.value = ''
}

async function loadStudentHome(seq: number) {
  const [dashResult] = await Promise.allSettled([loadStudentDashboard(), fetchFeed()])
  if (seq !== loadSeq) return

  const data = dashResult.status === 'fulfilled' ? dashResult.value : null
  studentData.value = isDict(data) ? data : null
  courseLoading.value = false
  queueLoading.value = false
  if (!studentData.value) {
    courseError.value = '课程数据加载失败，请重试'
    queueError.value = '待办数据加载失败，请重试'
  } else if (!studentTodos.value) {
    queueError.value = '待办数据暂不可用，请重试'
  }
}

async function loadTeacherHome(seq: number) {
  const [dashResult, pendingResult] = await Promise.allSettled([
    analyticsTeacherApi.getTeacherDashboard(),
    taskApi.getPendingGrading(),
    fetchFeed(),
  ])
  if (seq !== loadSeq) return

  let dashboard: Dict | null = null
  if (dashResult.status === 'fulfilled') {
    const data = unwrap<Dict>(dashResult.value)
    // 后端在异常时返回 error + 全 0 兜底字段，这类响应不能当作真实读数。
    if (isDict(data) && !data.error) dashboard = data
  }
  teacherDashboard.value = dashboard
  courseLoading.value = false
  if (!dashboard) courseError.value = '课程数据加载失败，请重试'

  if (pendingResult.status === 'fulfilled') {
    teacherPending.value = pickList<Dict>(unwrap(pendingResult.value)).filter(isDict)
  } else {
    teacherPending.value = null
    queueError.value = '待批阅加载失败，请重试'
  }
  queueLoading.value = false

  if (!dashboard) {
    teacherPapers.value = null
    return
  }
  const courseIds = teacherCourseCards.value
    .map((card) => num(card.courseId))
    .filter((id): id is number => id !== null)
  if (!courseIds.length) {
    teacherPapers.value = []
    return
  }
  const results = await Promise.allSettled(
    courseIds.map((courseId) => examApi.getAllExamPapersByCourse(courseId)),
  )
  if (seq !== loadSeq) return
  const papers: Dict[] = []
  let failures = 0
  results.forEach((result) => {
    if (result.status === 'rejected') {
      failures++
      return
    }
    const rows = Array.isArray(result.value) ? result.value : []
    rows.filter(isDict).forEach((row) => papers.push(row))
  })
  teacherPapersPartial.value = failures > 0
  teacherPapers.value = failures === results.length ? null : papers
}

async function loadAdminHome(seq: number) {
  const [overviewResult, coursesResult, catalogResult] = await Promise.allSettled([
    loadAdminOverview(),
    courseApi.getAllCourses(),
    getCourseCatalog(),
    fetchFeed(),
  ])
  if (seq !== loadSeq) return

  if (overviewResult.status === 'fulfilled') {
    const payload = overviewResult.value
    const overview = isDict(payload.overview) ? payload.overview : {}
    const dashboard = isDict(payload.dashboard) ? payload.dashboard : {}
    if (Object.keys(overview).length || Object.keys(dashboard).length) {
      adminOverview.value = overview
      adminStats.value = dashboard
    }
  }

  if (coursesResult.status === 'fulfilled' && Array.isArray(coursesResult.value)) {
    const catalog =
      catalogResult.status === 'fulfilled' && Array.isArray(catalogResult.value)
        ? catalogResult.value
        : []
    const byId = new Map(catalog.map((item) => [item.id, item]))
    adminCourses.value = coursesResult.value.filter(isDict).map((row) => {
      const id = num(row.id ?? row.courseId) ?? 0
      const extra = byId.get(id)
      return {
        ...row,
        code: str(row.code) || extra?.code || '',
        semester: str(row.semester) || extra?.semester || '',
        teacherName: str(row.teacherName ?? row.teacher) || extra?.teacher || '',
      }
    })
  } else {
    adminCourses.value = null
    courseError.value = '课程列表加载失败，请重试'
    queueError.value = '待审批课程加载失败，请重试'
  }
  courseLoading.value = false
  queueLoading.value = false
}

async function loadHome() {
  const seq = ++loadSeq
  resetState()
  if (role.value === 'teacher') await loadTeacherHome(seq)
  else if (role.value === 'admin') await loadAdminHome(seq)
  else await loadStudentHome(seq)
}

onMounted(loadHome)
</script>

<style scoped>
.hv {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.hv-stats {
  margin: 0;
}

.hv-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 336px;
  gap: 18px;
  align-items: start;
}

.hv-courses,
.hv-queue,
.hv-feed {
  min-width: 0;
}

.hv-course-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  padding: 0 20px 20px;
}

.hv-course-skeleton {
  padding: 16px;
  border: 1px solid var(--line);
  border-radius: var(--r-tile);
  background: var(--glass-wash);
}

.hv-loading {
  padding: 4px 20px 20px;
}

.hv-course {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  min-width: 0;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: var(--r-tile);
  background: var(--glass-wash);
  text-align: left;
  cursor: pointer;
  transition:
    border-color 0.22s ease,
    background 0.18s ease;
}

.hv-course:hover {
  border-color: var(--line-strong);
  background: var(--glass-ctl);
}

.hv-course-top {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  min-height: 18px;
}

.hv-course-pct {
  flex: none;
  color: var(--accent);
  font-size: 11.5px;
  font-weight: 650;
}

.hv-course-name {
  margin-top: 8px;
  overflow: hidden;
  color: var(--ink);
  font-size: 14px;
  font-weight: 620;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hv-course-meta {
  margin-top: 5px;
  overflow: hidden;
  color: var(--ink-3);
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hv-course-bar {
  margin-top: 12px;
  height: 4px;
}

.hv-side {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}

.hv-queue-list {
  list-style: none;
  margin: 0;
  padding: 0 8px 10px;
  display: grid;
  gap: 2px;
}

.hv-task {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border-radius: var(--r-ctl);
  transition: background 0.16s ease;
}

.hv-task:hover {
  background: var(--glass-wash);
}

.hv-task.is-link {
  cursor: pointer;
}

.hv-task-body {
  display: flex;
  flex-direction: column;
  min-width: 0;
  flex: 1;
}

.hv-task-body strong {
  overflow: hidden;
  color: var(--ink);
  font-size: var(--fs-compact);
  font-weight: 550;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hv-task-body small {
  overflow: hidden;
  margin-top: 2px;
  color: var(--ink-4);
  font-size: 10.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hv-empty-note {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 26px 16px;
  color: var(--ink-3);
  font-size: 12px;
}

.hv-feed-list {
  list-style: none;
  margin: 0;
  padding: 0 20px 18px;
  display: grid;
  gap: 10px;
}

.hv-feed-list li {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.hv-feed-dot {
  width: 6px;
  height: 6px;
  flex: none;
  border-radius: var(--r-circle);
  background: var(--ink-4);
}

.hv-feed-dot[data-tone='accent'] {
  background: var(--accent);
}

.hv-feed-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  color: var(--ink-2);
  font-size: 11.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hv-feed-list time {
  flex: none;
  color: var(--ink-4);
  font-size: 10.5px;
  font-variant-numeric: tabular-nums;
}

.hv-panel-foot {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 20px 14px;
  border-top: 1px solid var(--line);
  color: var(--ink-4);
  font-size: 10.5px;
}

@media (max-width: 1180px) {
  .hv-grid {
    grid-template-columns: minmax(0, 1fr);
  }
  .hv-side {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 900px) {
  .hv-course-grid,
  .hv-side {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>


