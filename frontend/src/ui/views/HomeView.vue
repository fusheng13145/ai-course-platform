<template>
  <section class="module hv">
    <header class="hv-head">
      <div class="hv-context">
        <span class="hv-role">{{ roleLabel }}</span>
        <span class="hv-dot" aria-hidden="true"></span>
        <span>{{ todayLabel }}</span>
      </div>
      <div class="hv-head-main">
        <div class="hv-copy">
          <h1>{{ greeting }}，{{ displayName }}</h1>
          <p>{{ heroLine }}</p>
        </div>
        <div class="hv-actions">
          <button class="btn btn-ghost" @click="secondaryAction">{{ secondary.label }}</button>
          <button class="btn btn-primary" @click="primaryAction">
            {{ primary.label }}
            <Icon name="arrow" />
          </button>
        </div>
      </div>
      <dl class="hv-stats" aria-label="今日关键指标">
        <div
          v-for="(metric, index) in stats"
          :key="metric.label"
          class="hv-stat"
          :data-tone="index + 1"
        >
          <dt>
            <span>{{ metric.label }}</span>
            <Icon :name="metric.icon || 'chart'" />
          </dt>
          <dd>
            {{ metric.value }}<i v-if="metric.unit">{{ metric.unit }}</i>
          </dd>
          <small v-if="metric.note" class="hv-stat-note">{{ metric.note }}</small>
        </div>
      </dl>
    </header>

    <div class="hv-grid">
      <section class="hv-panel hv-courses" :class="{ 'is-tall': role === 'teacher' }">
        <header class="hv-panel-head">
          <div>
            <h2>{{ courseTitle }}</h2>
          </div>
          <button class="text-btn" @click="goCourses">全部课程 <Icon name="arrow" /></button>
        </header>

        <div v-if="courseLoading" class="empty-state compact"><b>正在加载课程…</b></div>
        <div v-else-if="courseError" class="callout danger" role="alert">
          <span>课程</span>
          <p>{{ courseError }}</p>
          <button class="btn btn-sm" @click="loadHome">重试</button>
        </div>
        <div v-else-if="courses.length" class="hv-course-grid">
          <button
            v-for="(course, index) in courses"
            :key="course.id"
            class="hv-course"
            :class="{ 'is-odd-last': index === courses.length - 1 && courses.length % 2 === 1 }"
            :data-tone="index + 1"
            @click="openCourse(course.id)"
          >
            <span class="hv-course-top">
              <span class="hv-course-mark" aria-hidden="true"></span>
              <span
                v-if="role === 'admin' && approvalView(course).text !== '已通过'"
                class="chip"
                :class="approvalView(course).cls"
              >
                {{ approvalView(course).text }}
              </span>
              <span v-else-if="role !== 'admin'" class="hv-course-pct">
                {{ course.progress === null ? '--' : course.progress + '%' }}
              </span>
            </span>
            <strong class="hv-course-name">{{ course.name }}</strong>
            <span v-if="courseMeta(course)" class="hv-course-meta">{{ courseMeta(course) }}</span>
            <span v-if="role !== 'admin' && course.progress !== null" class="hv-course-bar">
              <i :style="{ '--p': course.progress + '%' }"></i>
            </span>
          </button>
          <button
            v-if="courses.length % 3"
            class="hv-course hv-course-all"
            :style="{ gridColumn: `span ${3 - (courses.length % 3)}` }"
            @click="goCourses"
          >
            <span class="hv-all-count">{{ courses.length }}</span>
            <span class="hv-all-copy">
              <b>门课程</b>
              <small>查看全部</small>
            </span>
            <Icon name="arrow" />
          </button>
        </div>
        <div v-else class="empty-state compact"><b>暂无课程</b></div>

        <div v-if="role === 'teacher' && chartHasData" class="hv-course-progress">
          <header class="hv-progress-head">
            <h3>课程进度</h3>
            <span>%</span>
          </header>
          <ul class="hv-meters" role="img" :aria-label="chartLabel">
            <li v-for="bar in chartBars" :key="bar.label">
              <span class="hv-meter-label">{{ bar.label }}</span>
              <span class="hv-meter-track">
                <i :style="{ width: Math.round((bar.value / chartMax) * 100) + '%' }"></i>
              </span>
              <span class="hv-meter-value">{{ bar.display }}</span>
            </li>
          </ul>
        </div>
      </section>

      <section class="hv-panel hv-queue">
        <header class="hv-panel-head">
          <div>
            <h2>{{ queueTitle }}</h2>
          </div>
          <button class="text-btn" @click="goQueue">
            {{ role === 'admin' ? '进入审批' : '查看全部' }} <Icon name="arrow" />
          </button>
        </header>

        <div v-if="queueLoading" class="empty-state compact"><b>正在加载待办…</b></div>
        <div v-else-if="queueError" class="callout danger" role="alert">
          <span>待办</span>
          <p>{{ queueError }}</p>
          <button class="btn btn-sm" @click="loadHome">重试</button>
        </div>
        <ol v-else-if="queueRows.length" class="hv-queue-list">
          <li v-for="item in queueRows" :key="item.key" class="hv-task">
            <span class="hv-task-body">
              <strong>{{ item.title }}</strong>
              <small>{{ item.meta }}</small>
            </span>
            <span class="chip" :class="'chip-' + item.tone">{{ item.chip }}</span>
            <button
              v-if="item.to"
              class="hv-task-go"
              :aria-label="item.action"
              @click.stop="go(item.to)"
            >
              <Icon name="arrow" />
            </button>
          </li>
        </ol>
        <div v-else-if="role === 'admin'" class="hv-empty-note">
          <b>审批队列已清空</b>
          <small>当前没有待审课程。可到课程目录复核已通过课程的开课信息与教学班。</small>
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

      <section
        v-if="role !== 'teacher'"
        class="hv-panel hv-chart"
        :class="{ 'is-wide': !showAiCard }"
      >
        <header class="hv-panel-head">
          <div>
            <h2>{{ chartTitle }}</h2>
          </div>
          <span class="hv-unit">{{ chartUnit }}</span>
        </header>
        <div v-if="courseLoading" class="empty-state compact"><b>正在加载图表…</b></div>
        <div v-else-if="courseError" class="callout danger" role="alert">
          <span>图表</span>
          <p>{{ courseError }}</p>
          <button class="btn btn-sm" @click="loadHome">重试</button>
        </div>
        <ul v-else-if="chartHasData" class="hv-meters" role="img" :aria-label="chartLabel">
          <li v-for="bar in chartBars" :key="bar.label">
            <span class="hv-meter-label">{{ bar.label }}</span>
            <span class="hv-meter-track">
              <i :style="{ width: Math.round((bar.value / chartMax) * 100) + '%' }"></i>
            </span>
            <span class="hv-meter-value">{{ bar.display }}</span>
          </li>
        </ul>
        <div v-else class="empty-state compact"><b>暂无数据</b></div>
      </section>

      <section
        v-if="role === 'teacher' ? courseLoading || weakRows.length || Boolean(courseError) : true"
        class="hv-panel hv-weak"
        :class="{
          'is-wide': !showAiCard && role !== 'teacher',
          'is-full': role === 'teacher',
          'is-risk': role === 'student',
        }"
      >
        <header class="hv-panel-head">
          <div>
            <h2>{{ weakTitle }}</h2>
          </div>
          <button
            v-if="role === 'teacher'"
            class="text-btn"
            @click="go('/teacher/advising/alerts')"
          >
            全部预警 <Icon name="arrow" />
          </button>
          <Icon v-else name="chart" />
        </header>
        <div v-if="courseLoading" class="empty-state compact"><b>正在加载…</b></div>
        <ul v-else-if="weakRows.length" class="hv-weak-list">
          <li v-for="item in weakRows" :key="item.label" :data-tone="item.tone">
            <span class="hv-weak-label">{{ item.label }}</span>
            <b>{{ item.value }}</b>
            <span class="hv-weak-bar"><i :style="{ '--p': item.pct + '%' }"></i></span>
          </li>
        </ul>
        <div v-else-if="courseError" class="callout danger" role="alert">
          <span>风险学生</span>
          <p>{{ courseError }}</p>
          <button class="btn btn-sm" @click="loadHome">重试</button>
        </div>
        <div v-else class="empty-state compact"><b>暂无记录</b></div>
      </section>

      <section v-if="showAiCard" class="hv-panel hv-ai" :class="{ 'is-full': role === 'teacher' }">
        <span class="hv-ai-mark" aria-hidden="true"><Icon name="sparkle" /></span>

        <h2>{{ aiTitle }}</h2>
        <p>{{ aiSummary }}</p>
        <button class="text-btn hv-ai-action" @click="aiAction">
          {{ aiActionLabel }} <Icon name="arrow" />
        </button>
      </section>

      <section class="hv-panel hv-feed">
        <header class="hv-panel-head">
          <div>
            <h2>最近通知</h2>
          </div>
          <span class="chip" :class="feedChipClass">{{ feedChip }}</span>
        </header>
        <div v-if="feedLoading" class="empty-state compact"><b>正在加载通知…</b></div>
        <div v-else-if="feedError" class="callout danger" role="alert">
          <span>通知</span>
          <p>{{ feedError }}</p>
          <button class="btn btn-sm" @click="loadHome">重试</button>
        </div>
        <ul v-else-if="feedRows.length" class="hv-feed-list">
          <li v-for="item in feedRows" :key="item.key">
            <span class="hv-feed-dot" :data-tone="item.tone"></span>
            <span class="hv-feed-title">{{ item.title }}</span>
            <time>{{ item.time }}</time>
          </li>
        </ul>
        <div v-else-if="role === 'admin'" class="hv-empty-note">
          <b>最近没有新通知</b>
          <small>平台公告与课程变更会出现在这里；需要触达时可直接发布通知。</small>
          <button class="text-btn" @click="go('/admin/notices')">
            发布通知 <Icon name="arrow" />
          </button>
        </div>
        <div v-else class="empty-state compact"><b>暂无通知</b></div>
      </section>

      <section v-if="role === 'admin'" class="hv-panel hv-shortcuts">
        <header class="hv-panel-head">
          <div>
            <h2>治理快捷入口</h2>
          </div>
          <span class="hv-unit">常用操作</span>
        </header>
        <div class="hv-shortcut-grid">
          <button
            v-for="shortcut in adminShortcuts"
            :key="shortcut.path"
            class="hv-shortcut"
            @click="go(shortcut.path)"
          >
            <span class="hv-shortcut-icon"><Icon :name="shortcut.icon" /></span>
            <span class="hv-shortcut-copy">
              <b>{{ shortcut.label }}</b>
              <small>{{ shortcut.scope }}</small>
            </span>
            <Icon name="arrow" />
          </button>
        </div>
      </section>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import PageHead from '../components/PageHead.vue'
import Stat from '../components/Stat.vue'
import Icon from '../components/Icon.vue'
import { pageDef, type Metric, type Role } from '../nav'
import { useUi } from '../composables/ui'
import {
  loadAdminOverview,
  loadNotifications,
  loadStudentDashboard,
  type Notification,
} from '../data/api'
import { pickList, unwrap } from '@/utils/response'
import teacherApi from '@/api/teacher'
import taskApi from '@/api/task'
import examApi from '@/api/exam'
import courseApi from '@/api/course'

type Dict = Record<string, unknown>

interface HomeCourse {
  id: number
  name: string
  code: string
  semester: string
  students: number | null
  progress: number | null
  status: string
  approvalStatus: string
  short: string
  tone: number
}

interface QueueRow {
  key: string
  title: string
  meta: string
  chip: string
  tone: string
  action: string
  to: string | null
  avatar: string
}

interface ChartBar {
  label: string
  value: number
  display: string
}

interface WeakRow {
  label: string
  value: string
  pct: number
  tone: string
}

interface FeedRow {
  key: string
  title: string
  time: string
  tone: string
}

const router = useRouter()
const { role, displayName, roleLabel } = useUi()
const adminShortcuts = [
  { path: '/admin/approvals', label: '课程审批', scope: '处理待审与驳回', icon: 'check' },
  { path: '/admin/courses', label: '课程目录', scope: '查看全部开课', icon: 'book' },
  { path: '/admin/users', label: '用户与账号', scope: '角色、状态与检索', icon: 'users' },
  { path: '/admin/teaching-classes', label: '教学班', scope: '班级与授课关系', icon: 'layers' },
  { path: '/admin/supervision', label: '教学运行', scope: '开课与运行状态', icon: 'chart' },
  { path: '/admin/system', label: '系统设置', scope: '平台参数与策略', icon: 'settings' },
]
const def = computed(() => pageDef(role.value as Role, 'home'))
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
const heroLine = computed(() => {
  if (role.value === 'teacher') return '把待批作业、课程进度和待发通知放在同一条工作线上。'
  if (role.value === 'student') return '课程、任务与练习集中呈现，先处理离截止最近的一件事。'
  return '审批、课程运行与内容治理，是今天需要盯住的三个抓手。'
})

const studentData = ref<Dict | null>(null)
const teacherDashboard = ref<Dict | null>(null)
const teacherAiOverview = ref<Dict | null>(null)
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

const clampPct = (value: number): number => Math.min(100, Math.max(0, Math.round(value)))

const formatDateTime = (value: unknown): string => {
  const s = str(value)
  return s ? s.replace('T', ' ').slice(0, 16) : '—'
}

const shortOf = (name: string, code: string): string => {
  const ascii = code
    .replace(/[^A-Za-z0-9]/g, '')
    .slice(0, 4)
    .toUpperCase()
  return ascii || name.slice(0, 2)
}

const toneOf = (id: number): number => (Math.abs(Number(id) || 1) % 5) + 1

const unavailable = (label: string, icon: string): Metric => ({
  label,
  value: '--',
  note: '暂不可用',
  icon,
})

function toHomeCourse(raw: Dict): HomeCourse {
  const id = num(raw.courseId ?? raw.id) ?? 0
  const name = str(raw.name ?? raw.courseName, `课程 #${id}`)
  const code = str(raw.code)
  return {
    id,
    name,
    code,
    semester: str(raw.semester),
    students: num(raw.studentCount),
    progress: num(raw.progress ?? raw.avgProgress),
    status: str(raw.status),
    approvalStatus: str(raw.approvalStatus),
    short: shortOf(name, code),
    tone: toneOf(id),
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
    // 无起止时间的已发布试卷无法判断是否「近期」，不计入；有开始无结束视为长期开放。
    if (!hasStart && !hasEnd) return false
    return !hasEnd || end >= now
  })
})

const adminPendingCourses = computed<Dict[]>(() => {
  const rows = adminCourses.value ?? []
  return rows.filter((row) => str(row.approvalStatus).toUpperCase() === 'PENDING')
})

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
      chip: '作业',
      tone: 'warn',
      action: '查看',
      to: coursePath(row.courseId, 'tasks'),
      avatar: '',
    })),
    ...lists.exams.map((row) => ({
      key: `exam-${str(row.examPaperId ?? row.id)}`,
      title: str(row.title, '考试'),
      meta: `${courseNameOf(row.courseId)} · ${
        str(row.startTime) ? `开考 ${formatDateTime(row.startTime)}` : '时间待定'
      }`,
      chip: '考试',
      tone: 'info',
      action: '查看',
      to: coursePath(row.courseId, 'exams'),
      avatar: '',
    })),
    ...lists.signIns.map((row) => ({
      key: `signin-${str(row.signInId ?? row.id)}`,
      title: str(row.title, '签到'),
      meta: `${courseNameOf(row.courseId)} · ${
        str(row.closedAt) ? `关闭 ${formatDateTime(row.closedAt)}` : '关闭时间待定'
      }`,
      chip: '签到',
      tone: 'ok',
      action: '查看',
      to: coursePath(row.courseId, 'overview'),
      avatar: '',
    })),
  ]
})

const queueRows = computed<QueueRow[]>(() => {
  if (role.value === 'teacher') {
    return (teacherPending.value ?? []).slice(0, 7).map((row) => {
      const courseId = num(row.courseId)
      return {
        key: `grading-${str(row.id)}`,
        title: str(row.title, '待批阅任务'),
        meta: `${courseNameOf(row.courseId)} · ${
          str(row.dueDate) ? `截止 ${formatDateTime(row.dueDate)}` : '未设置截止'
        }`,
        chip: '待批阅',
        tone: 'warn',
        action: '去批阅',
        to: courseId === null ? null : `/teacher/courses/${courseId}/grading`,
        avatar: str(row.title, '任').slice(0, 1),
      }
    })
  }
  if (role.value === 'admin') {
    return adminPendingCourses.value.slice(0, 7).map((row) => {
      const id = num(row.id ?? row.courseId) ?? 0
      return {
        key: `approval-${id}`,
        title: str(row.name ?? row.courseName, `课程 #${id}`),
        meta: [str(row.code), str(row.semester)].filter(Boolean).join(' · ') || `课程 #${id}`,
        chip: '待审批',
        tone: 'warn',
        action: '查看',
        to: id ? `/admin/courses/${id}/overview` : null,
        avatar: '',
      }
    })
  }
  return studentQueueRows.value.slice(0, 7)
})

const queueTotal = computed(() => {
  if (role.value === 'teacher') return teacherPending.value?.length ?? 0
  if (role.value === 'admin') return adminPendingCourses.value.length
  return studentQueueRows.value.length
})

const queueTruncated = computed(() =>
  queueTotal.value > 7 ? `共 ${queueTotal.value} 条，显示前 7 条。` : '',
)

const studentMetrics = computed<Metric[]>(() => {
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
    courseCount === null
      ? unavailable('已选课程', 'book')
      : { label: '已选课程', value: courseCount, unit: '门', icon: 'book', to: '/student/courses' },
    progress === null
      ? unavailable('学习进度', 'chart')
      : {
          label: '学习进度',
          value: progress,
          unit: '%',
          icon: 'chart',
          tone: 'ok',
          to: '/student/courses',
        },
    todoCount === null
      ? unavailable('待办事项', 'check')
      : {
          label: '待办事项',
          value: todoCount,
          unit: '项',
          icon: 'check',
          tone: 'warn',
          to: '/student/tasks',
        },
  ]
})

const teacherMetrics = computed<Metric[]>(() => {
  const dashboard = teacherDashboard.value
  const courseCount = dashboard
    ? (num(dashboard.courseCount) ?? teacherCourseCards.value.length)
    : null
  const pending = teacherPending.value ? teacherPending.value.length : null
  const upcoming = teacherPapers.value ? (teacherUpcomingPapers.value?.length ?? 0) : null
  const students = dashboard ? num(dashboard.studentCount) : null
  return [
    courseCount === null
      ? unavailable('我的课程', 'book')
      : { label: '我的课程', value: courseCount, unit: '门', icon: 'book', to: '/teacher/courses' },
    pending === null
      ? unavailable('待批阅任务', 'check')
      : {
          label: '待批阅任务',
          value: pending,
          unit: '项',
          icon: 'check',
          tone: 'warn',
          to: '/teacher/pending',
        },
    upcoming === null
      ? unavailable('近期考试', 'clipboard')
      : {
          label: '近期考试',
          value: upcoming,
          unit: '场',
          note: teacherPapersPartial.value ? '部分课程未加载' : undefined,
          icon: 'clipboard',
          tone: 'info',
          to: '/teacher/exams',
        },
    students === null
      ? unavailable('学生', 'users')
      : { label: '学生', value: students, unit: '人', icon: 'users', to: '/teacher/analytics' },
  ]
})

const adminMetrics = computed<Metric[]>(() => {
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
    totalUsers === null
      ? unavailable('平台用户', 'users')
      : { label: '平台用户', value: totalUsers, unit: '人', icon: 'users', to: '/admin/users' },
    totalCourses === null
      ? unavailable('课程总数', 'book')
      : {
          label: '课程总数',
          value: totalCourses,
          unit: '门',
          icon: 'book',
          to: '/admin/courses',
        },
    pending === null
      ? unavailable('待审批课程', 'check')
      : {
          label: '待审批课程',
          value: pending,
          unit: '门',
          icon: 'check',
          tone: 'warn',
          to: '/admin/approvals',
        },
    activeUsers === null
      ? unavailable('启用用户', 'user')
      : {
          label: '启用用户',
          value: activeUsers,
          unit: '人',
          icon: 'user',
          tone: 'ok',
          to: '/admin/users',
        },
  ]
})

const stats = computed<Metric[]>(() => {
  if (role.value === 'teacher') return teacherMetrics.value
  if (role.value === 'admin') return adminMetrics.value
  return studentMetrics.value
})

const chartBars = computed<ChartBar[]>(() => {
  if (role.value === 'admin') {
    const rows = adminCourses.value ?? []
    if (!rows.length) return []
    const known = new Set(['PENDING', 'APPROVED', 'REJECTED'])
    const counts = { PENDING: 0, APPROVED: 0, REJECTED: 0, OTHER: 0 }
    rows.forEach((row) => {
      const status = str(row.approvalStatus).toUpperCase()
      if (status === 'PENDING') counts.PENDING++
      else if (status === 'APPROVED') counts.APPROVED++
      else if (status === 'REJECTED') counts.REJECTED++
      else if (!known.has(status)) counts.OTHER++
    })
    return [
      { label: '待审批', value: counts.PENDING, display: `${counts.PENDING}` },
      { label: '已通过', value: counts.APPROVED, display: `${counts.APPROVED}` },
      { label: '已驳回', value: counts.REJECTED, display: `${counts.REJECTED}` },
      { label: '其他', value: counts.OTHER, display: `${counts.OTHER}` },
    ].filter((bar) => bar.value > 0)
  }
  return courses.value
    .filter((course) => course.progress !== null)
    .slice(0, 8)
    .map((course) => ({
      label: course.name,
      value: course.progress as number,
      display: `${course.progress}%`,
    }))
})

const chartMax = computed(() => Math.max(...chartBars.value.map((bar) => bar.value), 1))
/* 全 0 的柱图等于空白：宁可一行空态，也不摆一排 0% 标签 */
const chartHasData = computed(() => chartBars.value.some((bar) => bar.value > 0))
const chartLabel = computed(
  () =>
    `${chartTitle.value}：${chartBars.value.map((bar) => `${bar.label} ${bar.display}`).join('，')}`,
)

const weakRows = computed<WeakRow[]>(() => {
  if (role.value === 'teacher') {
    const list = teacherDashboard.value?.atRiskStudents
    const rows = Array.isArray(list) ? list.filter(isDict) : []
    // 后端按「学生 × 课程」给记录，同一人同一课可能出现多条；同一对象只留一条
    const seen = new Set<string>()
    return rows
      .filter((row) => {
        const key = `${str(row.studentName)}|${str(row.courseName)}`
        if (seen.has(key)) return false
        seen.add(key)
        return true
      })
      .slice(0, 6)
      .map((row) => {
        const progress = num(row.progress)
        const score = num(row.finalScore)
        return {
          label: `${str(row.studentName, '学生')} · ${str(row.courseName, '课程')}`,
          value: progress !== null ? `${progress}%` : score !== null ? `${score} 分` : '—',
          pct: progress !== null ? clampPct(progress) : score !== null ? clampPct(score) : 0,
          tone: str(row.level) === 'HIGH' ? 'danger' : 'warn',
        }
      })
  }
  if (role.value === 'admin') {
    const rows = adminCourses.value ?? []
    if (!rows.length) return []
    const labels: Record<string, string> = {
      ACTIVE: '在用',
      INACTIVE: '停用',
      DRAFT: '草稿',
      ARCHIVED: '归档',
      UNKNOWN: '未标记',
    }
    const counts = new Map<string, number>()
    rows.forEach((row) => {
      const status = str(row.status).toUpperCase() || 'UNKNOWN'
      counts.set(status, (counts.get(status) ?? 0) + 1)
    })
    return [...counts.entries()]
      .sort((a, b) => b[1] - a[1])
      .slice(0, 4)
      .map(([status, count]) => ({
        label: labels[status] ?? status,
        value: `${count} 门`,
        pct: Math.round((count * 100) / rows.length),
        tone: status === 'ACTIVE' ? 'ok' : status === 'INACTIVE' ? 'danger' : 'warn',
      }))
  }
  return courses.value
    .filter((course) => course.progress !== null && (course.progress as number) < 60)
    .sort((a, b) => (a.progress as number) - (b.progress as number))
    .slice(0, 4)
    .map((course) => {
      const progress = course.progress as number
      return {
        label: course.name,
        value: `${progress}%`,
        pct: clampPct(progress),
        tone: progress < 60 ? 'danger' : 'warn',
      }
    })
})

const feedRows = computed<FeedRow[]>(() =>
  notifications.value.slice(0, 6).map((item) => ({
    key: String(item.id),
    title: item.title,
    time: formatDateTime(item.time),
    tone: item.unread ? 'accent' : 'info',
  })),
)

const unreadCount = computed(() => notifications.value.filter((item) => item.unread).length)

const courseTitle = computed(() => (role.value === 'admin' ? '课程目录' : '课程'))

const queueTitle = computed(() => {
  if (role.value === 'teacher') return '待批阅任务'
  if (role.value === 'admin') return '待审批课程'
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

const chartTitle = computed(() => (role.value === 'admin' ? '审批状态分布' : '课程进度'))
const chartUnit = computed(() => (role.value === 'admin' ? '门' : '%'))

/* AI 块只在教师拿到真实总览时出现：没有内容就不占一行，入口在页头次动作 */
const aiTitle = 'AI 教学总览'
const aiSummary = computed(() => {
  const overview = teacherAiOverview.value
  const summary = isDict(overview) ? str(overview.summary).trim() : ''
  // 模型未配置 / 调用失败时后端回的是一句固定说明，不是总览内容：不摆进卡里
  if (summary.startsWith('暂不可用') || summary.startsWith('暂无')) return ''
  return summary
})
const showAiCard = computed(() => role.value === 'teacher' && !!aiSummary.value)
const aiActionLabel = '查看学情分析'
const aiTo = computed(() => {
  const id = courses.value[0]?.id
  return id ? `/teacher/courses/${id}/analytics` : '/teacher/courses'
})

const weakTitle = computed(() => {
  if (role.value === 'teacher') return '风险学生'
  if (role.value === 'admin') return '课程状态'
  return '进度偏低课程'
})

const feedChip = computed(() => {
  if (feedLoading.value) return '加载中'
  if (feedError.value) return '暂不可用'
  return unreadCount.value > 0 ? `${unreadCount.value} 条未读` : '全部已读'
})
const feedChipClass = computed(() => {
  if (feedError.value) return 'chip-danger'
  if (feedLoading.value || unreadCount.value === 0) return 'chip-mute'
  return 'chip-mute'
})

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

function approvalView(course: HomeCourse): { text: string; cls: string } {
  const approval = course.approvalStatus.toUpperCase()
  if (approval === 'APPROVED') return { text: '已通过', cls: 'chip-ok' }
  if (approval === 'PENDING') return { text: '待审批', cls: 'chip-warn' }
  if (approval === 'REJECTED') return { text: '已驳回', cls: 'chip-danger' }
  const status = course.status.toUpperCase()
  if (status === 'ACTIVE') return { text: '在用', cls: 'chip-ok' }
  if (status === 'INACTIVE') return { text: '停用', cls: 'chip-danger' }
  if (status === 'DRAFT') return { text: '草稿', cls: 'chip-warn' }
  return { text: course.approvalStatus || course.status || '未标记', cls: 'chip-mute' }
}

function courseMeta(course: HomeCourse): string {
  if (role.value === 'admin') {
    return [course.code, course.semester].filter(Boolean).join(' · ') || `课程 #${course.id}`
  }
  if (role.value === 'teacher') {
    return (
      [course.code, course.students === null ? '' : `${course.students} 名学生`]
        .filter(Boolean)
        .join(' · ') || '本人负责'
    )
  }
  return course.code
}

function go(path: string | null) {
  if (path) router.push(path)
}

function goCourses() {
  router.push(`/${role.value}/courses`)
}

function openCourse(id: number) {
  router.push(`/${role.value}/courses/${id}/overview`)
}

function goQueue() {
  if (role.value === 'student') router.push('/student/courses')
  else if (role.value === 'teacher') router.push('/teacher/inbox')
  else router.push('/admin/approvals')
}

function primaryAction() {
  if (role.value === 'student') {
    const id = courses.value[0]?.id
    router.push(id ? `/student/courses/${id}/chapters` : '/student/courses')
    return
  }
  if (role.value === 'teacher') {
    const id = courses.value[0]?.id
    router.push(id ? `/teacher/courses/${id}/grading` : '/teacher/courses')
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

function aiAction() {
  router.push(aiTo.value)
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
  teacherAiOverview.value = null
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
    teacherApi.getTeacherDashboard(),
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
  if (!dashboard) {
    teacherAiOverview.value = null
    courseError.value = '课程数据加载失败，请重试'
  } else {
    // AI 教学总览异步补数：不阻塞主统计首屏
    teacherApi
      .getTeacherDashboardAiOverview()
      .then((res) => {
        if (seq !== loadSeq) return
        const data = unwrap<Dict>(res)
        teacherAiOverview.value = isDict(data) ? data : null
      })
      .catch(() => {
        if (seq === loadSeq) teacherAiOverview.value = null
      })
  }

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
  const [overviewResult, coursesResult] = await Promise.allSettled([
    loadAdminOverview(),
    courseApi.getAllCourses(),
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
    adminCourses.value = coursesResult.value.filter(isDict)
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
  --hv-gap: 12px;
  display: flex;
  flex-direction: column;
  gap: var(--hv-gap);
}

.hv-head {
  padding: 2px 0 0;
}
.hv-context {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  font-weight: 400;
  letter-spacing: 0;
  color: var(--ink-4);
}
.hv-role {
  color: var(--ink-2);
}
.hv-dot {
  width: 2px;
  height: 2px;
  border-radius: var(--r-circle);
  background: var(--ink-4);
}
.hv-head-main {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 28px;
  margin-top: 7px;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--line);
}
.hv-copy h1 {
  margin: 0;
  font-family: var(--font-display);
  font-size: 27px;
  line-height: 1.18;
  letter-spacing: -0.03em;
  font-weight: 600;
  color: var(--ink);
}
.hv-copy p {
  max-width: 500px;
  margin: 6px 0 0;
  font-size: 12.5px;
  line-height: 1.65;
  color: var(--ink-3);
}
.hv-actions {
  display: flex;
  gap: 7px;
  flex: none;
  padding-top: 3px;
}
.hv-stats {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(0, 1fr));
  gap: 10px;
  margin: 12px 0 0;
  border: 0;
}
.hv-stat {
  min-width: 0;
  padding: 13px 16px 14px;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
}
.hv-stat:first-child {
  border-left: 1px solid var(--line);
  padding-left: 16px;
}
.hv-stat-note {
  display: block;
  margin-top: 1px;
  overflow: hidden;
  font-size: 10.5px;
  color: var(--ink-4);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hv-stat dt {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 11.5px;
  color: var(--ink-4);
}
.hv-stat dt :deep(.icon) {
  width: 13px;
  height: 13px;
  color: var(--ink-4);
}
.hv-stat dd {
  margin: 6px 0 0;
  font-family: var(--font-display);
  font-size: 24px;
  line-height: 1.1;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ink);
}
.hv-stat dd i {
  margin-left: 2px;
  font-size: 11px;
  font-style: normal;
  font-weight: 400;
  color: var(--ink-4);
}

.hv-grid {
  display: grid;
  grid-template-columns: repeat(12, minmax(0, 1fr));
  gap: var(--hv-gap);
}
.hv-panel {
  align-self: start;
  position: relative;
  min-width: 0;
  padding: 16px;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
  box-shadow: none;
}
.hv-courses {
  grid-column: span 7;
}
.hv-courses.is-tall {
  align-self: stretch;
}
.hv-queue {
  grid-column: span 5;
}
.hv-queue {
  display: flex;
  flex-direction: column;
  max-height: 520px;
}
.hv-chart {
  grid-column: span 5;
}
.hv-chart.is-wide {
  grid-column: span 7;
}
.hv-weak {
  grid-column: span 4;
}
.hv-weak.is-wide {
  grid-column: span 5;
}
.hv-weak.is-full {
  grid-column: span 12;
}
.hv-ai {
  grid-column: span 3;
}
.hv-ai.is-full {
  grid-column: span 12;
}
.hv-feed {
  grid-column: span 12;
}

.hv-panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.hv-panel-head h2 {
  margin: 0;
  font-size: 14px;
  line-height: 1.3;
  letter-spacing: -0.015em;
  font-weight: 600;
  color: var(--ink);
}
.hv-unit {
  font-size: 10px;
  color: var(--ink-4);
}

.hv-course-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}
.hv-course {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 5px;
  min-width: 0;
  padding: 10px;
  border: 1px solid var(--line-soft);
  border-radius: var(--r-sm);
  background: var(--surface);
  color: var(--ink);
  text-align: left;
  cursor: pointer;
  transition:
    border-color 0.16s ease,
    background 0.16s ease;
}
.hv-course:hover {
  border-color: var(--line-strong);
  background: var(--surface-2);
}
.hv-course-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.hv-course-mark {
  width: 6px;
  height: 6px;
  flex: none;
  border-radius: var(--r-xs);
  background: var(--accent);
}
.hv-course-pct {
  font-family: var(--font-mono);
  font-size: 10px;
  color: var(--ink-4);
}
.hv-course-name {
  overflow: hidden;
  font-size: 12.5px;
  line-height: 1.4;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hv-course-meta {
  overflow: hidden;
  font-size: 10px;
  color: var(--ink-4);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hv-course-bar {
  height: 3px;
  margin-top: 5px;
  border-radius: var(--r-bar);
  background: var(--surface-3);
  overflow: hidden;
}
.hv-course-bar i {
  display: block;
  height: 100%;
  width: var(--p);
  border-radius: var(--r-bar);
  background: var(--accent);
}
.hv-course-all {
  flex-direction: row;
  align-items: center;
  justify-content: flex-start;
  gap: 11px;
  min-height: 92px;
  border-color: var(--line-soft);
  background: var(--surface-2);
  color: var(--ink-3);
  text-align: left;
}
.hv-all-count {
  font-family: var(--font-display);
  font-size: 24px;
  line-height: 1;
  font-weight: 600;
  letter-spacing: -0.03em;
  color: var(--ink);
}
.hv-all-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.hv-all-copy b {
  font-size: 11px;
  font-weight: 500;
  color: var(--ink-2);
}
.hv-all-copy small {
  font-size: 10px;
  font-weight: 400;
  color: var(--ink-4);
}
.hv-course-all:hover {
  border-color: var(--line-strong);
  color: var(--ink);
}
.hv-course-all :deep(.icon) {
  width: 13px;
  height: 13px;
  margin-left: auto;
  color: var(--ink-4);
}

.hv-queue-list {
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow-y: auto;
  margin: 0;
  padding: 0;
  list-style: none;
}
.hv-task {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 9px 0;
  border-top: 1px solid var(--line-soft);
}
.hv-task:first-child {
  border-top: 0;
}
.hv-task-body {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.hv-task-body strong {
  overflow: hidden;
  font-size: 12px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hv-task-body small {
  overflow: hidden;
  font-size: 10.5px;
  color: var(--ink-4);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hv-task-go {
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  flex: none;
  border: 0;
  border-radius: var(--r-xs);
  background: transparent;
  color: var(--ink-4);
  cursor: pointer;
  transition: 0.15s ease;
}
.hv-task-go:hover {
  background: var(--surface-3);
  color: var(--ink);
}
.hv-task-go :deep(.icon) {
  width: 12px;
  height: 12px;
}
.hv-panel-foot {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  margin-top: 10px;
  padding-top: 9px;
  border-top: 1px solid var(--line-soft);
  font-size: 9.5px;
  color: var(--ink-4);
}

.hv-meters {
  display: flex;
  flex-direction: column;
  gap: 9px;
  margin: 0;
  padding: 2px 0 0;
  list-style: none;
}
.hv-meters li {
  display: grid;
  grid-template-columns: 104px minmax(0, 1fr) 40px;
  align-items: center;
  gap: 8px;
  min-height: 17px;
}
.hv-meter-label {
  overflow: hidden;
  font-size: 11px;
  color: var(--ink-3);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hv-meter-track {
  height: 3px;
  border-radius: var(--r-bar);
  background: var(--surface-3);
  overflow: hidden;
}
.hv-meter-track i {
  display: block;
  height: 100%;
  border-radius: var(--r-bar);
  background: var(--accent);
  transition: width 0.55s var(--ease);
}
.hv-meter-value {
  font-family: var(--font-mono);
  font-size: 10px;
  color: var(--ink-3);
  text-align: right;
}

.hv-weak-list {
  display: flex;
  flex-direction: column;
  gap: 11px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.hv-weak-list li {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 3px 12px;
  align-items: center;
}
.hv-weak-label {
  overflow: hidden;
  font-size: 11.5px;
  color: var(--ink-2);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hv-weak-list b {
  font-family: var(--font-mono);
  font-size: 10.5px;
  font-weight: 500;
  color: var(--ink-3);
}
.hv-weak-bar {
  grid-column: span 2;
  height: 2px;
  border-radius: var(--r-bar);
  background: var(--surface-3);
  overflow: hidden;
}
.hv-weak-bar i {
  display: block;
  width: var(--p);
  height: 100%;
  border-radius: var(--r-bar);
  background: var(--accent);
}
.hv-weak.is-risk .hv-weak-bar i {
  background: var(--accent-2);
}

.hv-course-progress {
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px solid var(--line-soft);
}
.hv-progress-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}
.hv-progress-head h3 {
  margin: 0;
  font-size: 12px;
  font-weight: 500;
  color: var(--ink-2);
}
.hv-progress-head span {
  font-size: 10px;
  color: var(--ink-4);
}

.hv-ai {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
  border-color: var(--line);
  background: var(--surface);
}
.hv-ai-mark {
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  margin-bottom: 3px;
  border-radius: var(--r-xs);
  background: var(--accent-soft);
  color: var(--accent);
}
.hv-ai-mark :deep(.icon) {
  width: 14px;
  height: 14px;
}
.hv-ai h2 {
  margin: 0;
  font-size: 13px;
  line-height: 1.35;
  letter-spacing: -0.015em;
  font-weight: 600;
  color: var(--ink);
}
.hv-ai p {
  flex: 1;
  margin: 0;
  font-size: 11px;
  line-height: 1.65;
  color: var(--ink-3);
}
.hv-ai-action {
  margin-top: 4px;
}

.hv-feed-list {
  display: grid;
  grid-template-columns: 1fr;
  gap: 0;
  margin: 0;
  padding: 0;
  list-style: none;
}
.hv-feed-list li {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
  padding: 8px 0;
  border-top: 1px solid var(--line-soft);
}
.hv-feed-list li:first-child {
  border-top: 0;
}
.hv-feed-dot {
  width: 5px;
  height: 5px;
  flex: none;
  border-radius: var(--r-circle);
  background: var(--ink-4);
}
.hv-feed-dot[data-tone='2'] {
  background: var(--accent-2);
}
.hv-feed-dot[data-tone='3'] {
  background: var(--ok);
}
.hv-feed-title {
  min-width: 0;
  flex: 1;
  overflow: hidden;
  font-size: 11.5px;
  color: var(--ink-2);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hv-feed-list time {
  flex: none;
  font-family: var(--font-mono);
  font-size: 9.5px;
  color: var(--ink-4);
}

@media (max-width: 1180px) {
  .hv-courses,
  .hv-queue,
  .hv-chart,
  .hv-weak,
  .hv-ai {
    grid-column: span 6;
  }
  .hv-weak.is-full {
    grid-column: span 12;
  }
  .hv-ai {
    grid-column: span 12;
  }
}
@media (max-width: 760px) {
  .hv-head {
    padding-top: 0;
  }
  .hv-head-main {
    flex-direction: column;
    align-items: flex-start;
    gap: 14px;
    padding-bottom: 16px;
  }
  .hv-actions {
    width: 100%;
    padding-top: 0;
  }
  .hv-actions .btn {
    flex: 1;
    justify-content: center;
  }
  .hv-copy h1 {
    font-size: 23px;
  }
  .hv-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
  }
  .hv-stats:not(:has(.hv-stat:nth-child(4))) {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .hv-stat {
    border: 1px solid var(--line);
    padding: 12px 13px 13px;
  }
  .hv-stat:first-child {
    padding-left: 13px;
  }
  .hv-stat:nth-child(-n + 2) {
    border-top: 1px solid var(--line);
  }
  .hv-stats:not(:has(.hv-stat:nth-child(4))) .hv-stat {
    border-top: 1px solid var(--line);
  }
  .hv-stats:not(:has(.hv-stat:nth-child(4))) .hv-stat:nth-child(3) {
    border-left: 1px solid var(--line);
  }
  .hv-stat:nth-child(odd) {
    border-left: 1px solid var(--line);
  }
  .hv-courses,
  .hv-queue,
  .hv-chart,
  .hv-weak,
  .hv-ai,
  .hv-feed {
    grid-column: span 12;
  }
  .hv-chart.is-wide,
  .hv-weak.is-wide {
    grid-column: span 12;
  }
  .hv-course-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .hv-course.is-odd-last {
    grid-column: span 2;
  }
  .hv-course-all {
    grid-column: span 2 !important;
  }
  .hv-queue {
    max-height: 420px;
  }
}
</style>
