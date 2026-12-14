<template>
  <section class="sh">
    <header class="page-head">
      <div class="page-head-main">
        <div class="page-date">学生 · {{ todayLabel }}</div>
        <h1>{{ greeting }}，{{ displayName }}</h1>
        <p class="page-summary">{{ summaryLine }}</p>
      </div>
      <div class="page-head-actions">
        <button class="btn btn-ghost" @click="go('/student/assistant')">
          <Icon name="sparkle" />
          问 AI 助教
        </button>
        <button
          class="btn btn-primary"
          :disabled="!focusCourse"
          @click="openCourse(focusCourse?.id)"
        >
          继续学习
          <Icon name="arrow" />
        </button>
      </div>
    </header>

    <div v-if="loadError" class="callout danger sh-notice" role="alert">
      <span>学习数据</span>
      <p>{{ loadError }}</p>
      <button class="btn btn-sm" @click="loadAll">重试</button>
    </div>

    <dl class="kpi-grid" aria-label="学习概览">
      <div v-for="stat in stats" :key="stat.label" class="kpi">
        <dt>
          <small>{{ stat.label }}</small>
        </dt>
        <dd class="v">
          {{ stat.value }}<u v-if="stat.unit">{{ stat.unit }}</u>
        </dd>
        <dd class="m">{{ stat.note }}</dd>
      </div>
    </dl>

    <div class="sh-layout">
      <main class="sh-main">
        <section
          class="sh-card sh-tasks"
          :class="{ 'is-empty': !loading && !queueRows.length }"
          aria-labelledby="sh-task-title"
        >
          <header class="sh-card-head">
            <div>
              <h2 id="sh-task-title">待办</h2>
            </div>
            <button class="text-btn" @click="go('/student/tasks')">
              全部任务 <Icon name="arrow" />
            </button>
          </header>

          <div v-if="loading" class="sh-empty"><b>正在加载待办…</b></div>
          <ol v-else-if="queueRows.length" class="sh-task-list">
            <li v-for="row in queueRows" :key="row.key">
              <span class="sh-task-dot" :data-kind="row.kind" aria-hidden="true"></span>
              <button class="sh-task-body" @click="openTask(row)">
                <strong>{{ row.title }}</strong>
                <small>{{ row.meta }}</small>
              </button>
              <span class="sh-task-time">{{ row.time }}</span>
              <span class="sh-task-chip">{{ row.label }}</span>
            </li>
          </ol>
          <div v-else class="sh-empty">
            <span class="sh-empty-icon"><Icon name="check" /></span>
            <b>没有待办</b>
          </div>
        </section>

        <section
          class="sh-card sh-courses"
          :class="{ 'is-empty': !loading && !courseCards.length }"
          aria-labelledby="sh-course-title"
        >
          <header class="sh-card-head">
            <div>
              <h2 id="sh-course-title">在学课程</h2>
              <p>{{ courseCards.length }} 门 · 最近学习</p>
            </div>
            <button class="text-btn" @click="go('/student/courses')">
              课程中心 <Icon name="arrow" />
            </button>
          </header>

          <div v-if="loading" class="sh-empty"><b>正在加载课程…</b></div>
          <div v-else-if="courseCards.length" class="sh-course-grid">
            <button
              v-for="course in courseCards"
              :key="course.id"
              class="sh-course"
              @click="openCourse(course.id)"
            >
              <span class="sh-course-top">
                <span class="sh-course-code">{{ course.code || '—' }}</span>
                <span class="sh-course-progress">{{ course.progress }}%</span>
              </span>
              <strong>{{ course.name }}</strong>
              <small>课程进行中 · {{ course.semester || course.teacher || '本学期' }}</small>
              <span class="sh-progress" aria-hidden="true">
                <i :style="{ width: course.progress + '%' }"></i>
              </span>
            </button>
            <button class="sh-course sh-course-all" @click="go('/student/courses')">
              <span class="sh-course-top">
                <span class="sh-course-code">课程中心</span>
                <span class="sh-course-progress">全部</span>
              </span>
              <strong>查看全部课程</strong>
              <small>{{ courseCards.length }} 门在学 · 可加入新课程</small>
              <span class="sh-all-link">进入课程中心 <Icon name="arrow" /></span>
            </button>
          </div>
          <div v-else class="sh-empty">
            <span class="sh-empty-icon"><Icon name="book" /></span>
            <b>还没有在学课程</b>
          </div>
        </section>
      </main>

      <aside class="sh-rail" aria-label="学习辅助">
        <section class="sh-card sh-advice">
          <header class="sh-card-head">
            <div>
              <h2>学习建议</h2>
            </div>
            <span class="chip chip-ok">图谱生成</span>
          </header>
          <div v-if="primarySuggestion" class="sh-advice-note">
            <b>{{ primarySuggestion.title }}</b>
            <p>{{ primarySuggestion.detail }}</p>
            <button v-if="primarySuggestion.to" class="text-btn" @click="go(primarySuggestion.to!)">
              {{ primarySuggestion.action || '查看' }} <Icon name="arrow" />
            </button>
          </div>
          <div v-else class="sh-empty compact"><b>暂无建议</b></div>
        </section>

        <section class="sh-card sh-qa">
          <header class="sh-card-head">
            <div>
              <h2>最近问答</h2>
            </div>
            <button class="text-btn" @click="go('/student/assistant')">打开 AI 助教</button>
          </header>
          <ul v-if="recentSessions.length" class="sh-qa-list">
            <li v-for="session in recentSessions" :key="session.id">
              <button @click="openSession(session)">
                <strong>{{ session.title }}</strong>
                <small>{{ session.courseLabel || '通用问答' }} · {{ session.time }}</small>
              </button>
            </li>
          </ul>
          <div v-else class="sh-empty compact">
            <b>还没有问答记录</b>
          </div>
        </section>

        <section class="sh-card sh-mastery">
          <header class="sh-card-head">
            <div>
              <h2>图谱掌握度</h2>
              <p>{{ masteryNote }}</p>
            </div>
            <button class="text-btn" @click="goGraph">查看图谱</button>
          </header>
          <div class="sh-ring-row">
            <div
              class="sh-ring"
              :style="{ '--p': masteryPercent + '%' }"
              role="img"
              :aria-label="`知识点覆盖率 ${masteryPercent}%`"
            >
              <span>{{ masteryAvailable ? masteryPercent : '—' }}<small>%</small></span>
            </div>
            <div class="sh-ring-copy">
              <b>{{ masteryAvailable ? '知识点覆盖率' : '暂无图谱数据' }}</b>
              <p>{{ masteryAvailable ? masteryNote : '进入课程图谱后生成' }}</p>
            </div>
          </div>
        </section>
      </aside>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import Icon from '../../../design/components/Icon.vue'
import { useUi } from '../../../design/composables/ui'
import { getCourseCatalog, getCourses, loadStudentDashboard, type CourseCard } from '../../course/api/index'
import aiApi from '@/features/ai/api/ai'
import knowledgeApi from '@/features/knowledge/api/knowledge'
import { getStudentTodos } from '@/features/learning/api/student'
import { pickList, unwrap } from '@/shared/utils/response'
import logger from '@/shared/utils/logger'

type Dict = Record<string, unknown>

interface QueueItem {
  key: string
  title: string
  meta: string
  time: string
  sortAt: number
  label: string
  kind: 'assignment' | 'exam' | 'signin' | 'chapter'
  to: string
}

interface SessionItem {
  id: string
  title: string
  courseLabel: string
  time: string
  sortAt: number
  courseId: number | null
}

interface StatItem {
  label: string
  value: string
  unit?: string
  note: string
  icon: string
  tone: string
}

const router = useRouter()
const { displayName, auth } = useUi()

const dashboard = ref<Dict | null>(null)
const todos = ref<Dict | null>(null)
const courses = ref<CourseCard[]>([])
const sessions = ref<SessionItem[]>([])
const masteryRate = ref<number | null>(null)
const masteryCourses = ref(0)
const loading = ref(true)
const loadError = ref('')

const todayLabel = computed(() =>
  new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(
    new Date(),
  ),
)
const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 12) return '早上好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

const isDict = (value: unknown): value is Dict =>
  Boolean(value) && typeof value === 'object' && !Array.isArray(value)
const num = (value: unknown): number | null => {
  if (value === null || value === undefined || value === '') return null
  const n = Number(value)
  return Number.isFinite(n) ? n : null
}
const str = (value: unknown, fallback = ''): string => {
  if (value === null || value === undefined) return fallback
  const text = String(value).trim()
  return text || fallback
}
const formatTime = (value: unknown): string => {
  const text = str(value)
  if (!text) return '时间待定'
  const date = new Date(text)
  if (Number.isNaN(date.getTime())) return text.replace('T', ' ').slice(0, 16)
  return new Intl.DateTimeFormat('zh-CN', {
    month: 'numeric',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date)
}
const sortStamp = (value: unknown): number => {
  const stamp = Date.parse(str(value))
  return Number.isNaN(stamp) ? Number.POSITIVE_INFINITY : stamp
}

const todoGroups = computed(() => {
  const value = dashboard.value?.todos
  if (!isDict(value)) return { assignments: [], exams: [], signIns: [] }
  return {
    assignments: Array.isArray(value.assignments) ? value.assignments.filter(isDict) : [],
    exams: Array.isArray(value.exams) ? value.exams.filter(isDict) : [],
    signIns: Array.isArray(value.signIns) ? value.signIns.filter(isDict) : [],
  }
})
const courseName = (courseId: unknown): string => {
  const id = num(courseId)
  return courses.value.find((course) => course.id === id)?.name || '课程'
}
const todoItems = computed(() =>
  Array.isArray(todos.value?.items) ? (todos.value?.items as unknown[]).filter(isDict) : [],
)
const pendingCount = computed(() => {
  const total = num(todos.value?.total)
  if (todos.value && total !== null) return total
  return (
    todoGroups.value.assignments.length +
    todoGroups.value.exams.length +
    todoGroups.value.signIns.length
  )
})
const learningStats = computed<Dict>(() => {
  const value = dashboard.value?.learningStats
  return isDict(value) ? value : {}
})
const totalMinutes = computed(() => num(learningStats.value.totalDuration) ?? 0)
const learningDays = computed(() => num(learningStats.value.learningDays) ?? 0)

const courseCards = computed(() => [...courses.value].sort((a, b) => b.progress - a.progress))
const focusCourse = computed(() => {
  if (!courseCards.value.length) return null
  return [...courseCards.value].sort((a, b) => a.progress - b.progress)[0] || null
})

const masteryAvailable = computed(() => masteryRate.value !== null)
const masteryPercent = computed(() => Math.round((masteryRate.value ?? 0) * 100))
const masteryNote = computed(() =>
  masteryCourses.value
    ? `覆盖 ${masteryCourses.value} 门课程 · 已评估知识点占比`
    : '进入课程图谱后生成',
)

const stats = computed<StatItem[]>(() => {
  const hours = totalMinutes.value / 60
  const hourText = hours >= 10 ? Math.round(hours).toString() : hours.toFixed(1)
  return [
    {
      label: '学习时长',
      value: totalMinutes.value ? hourText : '—',
      unit: totalMinutes.value ? '小时' : undefined,
      note: totalMinutes.value ? `累计 ${learningDays.value} 天` : '完成章节学习后开始累计',
      icon: 'clock',
      tone: 'blue',
    },
    {
      label: '待办',
      value: dashboard.value || todos.value ? String(pendingCount.value) : '—',
      unit: dashboard.value || todos.value ? '项' : undefined,
      note: '作业、任务点、考试与签到',
      icon: 'check',
      tone: 'gold',
    },
    {
      label: '知识点掌握',
      value: masteryAvailable.value ? String(masteryPercent.value) : '—',
      unit: masteryAvailable.value ? '%' : undefined,
      note: masteryAvailable.value ? `覆盖 ${masteryCourses.value} 门课程` : '暂无图谱数据',
      icon: 'graph',
      tone: 'violet',
    },
    {
      label: 'AI 问答',
      value: String(sessions.value.length),
      unit: '次',
      note: sessions.value.length ? '累计会话数' : '还没有提问记录',
      icon: 'sparkle',
      tone: 'cyan',
    },
  ]
})

const CHAPTER_LABELS: Record<string, string> = {
  VIDEO: '视频',
  PAGE: '图文',
  DOCUMENT: '资料',
  QUIZ: '测验',
}

const queueRows = computed<QueueItem[]>(() => {
  // L1-08：/student/todos 已按「签到 > 考试 > 作业 > 任务点」排好序并给出真实计数，
  // 这里只做展示映射，不再二次排序；接口未就绪时才回退到驾驶舱旧聚合。
  if (todos.value) {
    return todoItems.value.slice(0, 5).map((row, index) => {
      const type = str(row.type)
      const courseId = num(row.courseId) ?? 0
      const refId = str(row.refId)
      const common = {
        key: `${type}-${refId}`,
        title: str(row.title, '待办'),
        meta: str(row.courseName, courseName(row.courseId)),
        time: '待完成',
        sortAt: index,
      }
      if (type === 'EXAM') {
        return {
          ...common,
          time: formatTime(row.startAt),
          label: '考试',
          kind: 'exam' as const,
          to: `/student/courses/${courseId}/exams`,
        }
      }
      if (type === 'SIGN_IN') {
        return {
          ...common,
          time: row.closedAt ? formatTime(row.closedAt) : '进行中',
          label: '签到',
          kind: 'signin' as const,
          to: `/student/sign-in/${refId}`,
        }
      }
      if (type === 'ASSIGNMENT') {
        return {
          ...common,
          meta: row.overdue ? `已逾期 · ${common.meta}` : common.meta,
          time: row.dueAt ? formatTime(row.dueAt) : '截止待定',
          label: row.overdue ? '逾期' : '作业',
          kind: 'assignment' as const,
          to: `/student/courses/${courseId}/tasks`,
        }
      }
      return {
        ...common,
        meta: `${common.meta} · ${str(row.chapterTitle, '章节任务点')}`,
        label: CHAPTER_LABELS[str(row.itemType)] || '任务点',
        kind: 'chapter' as const,
        to: `/learn/${courseId}/${num(row.chapterId) ?? 0}/${refId}`,
      }
    })
  }

  const groups = todoGroups.value
  const rows: QueueItem[] = [
    ...groups.assignments.map((row) => ({
      key: `assignment-${str(row.taskId ?? row.id)}`,
      title: str(row.title, '作业'),
      meta: courseName(row.courseId),
      time: formatTime(row.dueDate),
      sortAt: sortStamp(row.dueDate),
      label: '作业',
      kind: 'assignment' as const,
      to: `/student/courses/${num(row.courseId) ?? 0}/tasks`,
    })),
    ...groups.exams.map((row) => ({
      key: `exam-${str(row.examPaperId ?? row.id)}`,
      title: str(row.title, '考试'),
      meta: courseName(row.courseId),
      time: formatTime(row.startTime),
      sortAt: sortStamp(row.startTime),
      label: '考试',
      kind: 'exam' as const,
      to: `/student/courses/${num(row.courseId) ?? 0}/exams`,
    })),
    ...groups.signIns.map((row) => ({
      key: `signin-${str(row.signInId ?? row.id)}`,
      title: str(row.title, '签到'),
      meta: courseName(row.courseId),
      time: row.closedAt ? formatTime(row.closedAt) : '进行中',
      sortAt: sortStamp(row.closedAt),
      label: '签到',
      kind: 'signin' as const,
      to: `/student/sign-in/${str(row.signInId ?? row.id)}`,
    })),
  ]
  return rows.sort((a, b) => a.sortAt - b.sortAt).slice(0, 5)
})

const recentSessions = computed(() => sessions.value.slice(0, 3))
const primarySuggestion = computed(() => suggestions.value[0] || null)
const averageProgress = computed(() => {
  if (!courseCards.value.length) return 0
  const total = courseCards.value.reduce((sum, course) => sum + (course.progress || 0), 0)
  return Math.round(total / courseCards.value.length)
})
const summaryLine = computed(() => {
  if (loading.value) return '正在读取学习数据…'
  return `${courseCards.value.length} 门课程在学 · 平均进度 ${averageProgress.value}% · ${pendingCount.value} 项待办`
})

const suggestions = computed(() => {
  const rows: Array<{ title: string; detail: string; action?: string; to?: string }> = []
  const low = focusCourse.value
  if (low && low.progress < 85) {
    rows.push({
      title: `先补齐《${low.name}》`,
      detail: `进度 ${low.progress}% · 已选课程最低`,
      action: '打开课程',
      to: `/student/courses/${low.id}/overview`,
    })
  } else if (low) {
    rows.push({
      title: '保持当前学习节奏',
      detail: '全部课程 ≥ 85% · 可转向薄弱点复习',
    })
  }
  const firstTask = queueRows.value[0]
  if (firstTask) {
    rows.push({
      title: '最近截止',
      detail: `${firstTask.meta} · 截止 ${firstTask.time}`,
      action: '去任务页',
      to: '/student/tasks',
    })
  }
  if (!rows.length) {
    rows.push({
      title: '今天从复习开始',
      detail: '暂无课程与待办',
    })
  }
  return rows
})

async function loadMastery(courseList: CourseCard[]) {
  if (!courseList.length) return
  const targets = courseList.slice(0, 3)
  const results = await Promise.allSettled(
    targets.map((course) => knowledgeApi.getKnowledgeOverview(course.id)),
  )
  const rates: number[] = []
  for (const result of results) {
    if (result.status !== 'fulfilled') continue
    const body = (unwrap(unwrap(result.value)) || {}) as Dict
    const rate = num(body.coverageRate)
    if (rate !== null) rates.push(rate)
  }
  if (!rates.length) {
    masteryRate.value = null
    masteryCourses.value = 0
    return
  }
  masteryRate.value = rates.reduce((sum, value) => sum + value, 0) / rates.length
  masteryCourses.value = rates.length
}

function normalizeSessions(payload: unknown): SessionItem[] {
  const list = pickList(payload)
  return list
    .filter(isDict)
    .map((row) => {
      const courseId = num(row.courseId)
      return {
        id: str(row.sessionId ?? row.id),
        title: str(row.title, '未命名对话'),
        courseLabel: courseId ? courseName(courseId) : '通用问答',
        time: formatTime(row.updatedAt ?? row.createdAt),
        sortAt: sortStamp(row.updatedAt ?? row.createdAt),
        courseId,
      }
    })
    .filter((row) => row.id)
    .sort((a, b) => b.sortAt - a.sortAt)
}

async function loadAll() {
  loading.value = true
  loadError.value = ''
  try {
    const [dashboardData, todoData, courseData, sessionData, catalog] = await Promise.all([
      loadStudentDashboard(),
      getStudentTodos()
        .then((res) => unwrap(res) ?? null)
        .catch((error) => {
          logger.warn('加载待办聚合失败，回退驾驶舱旧聚合', error)
          return null
        }),
      getCourses('student'),
      aiApi.getSessions(),
      getCourseCatalog(),
    ])
    dashboard.value = dashboardData
    todos.value = isDict(todoData) ? todoData : null
    // 学生驾驶舱只回课程名与进度；课程编号/学期从课程目录补齐（同源真实数据，不造假）
    const catalogById = new Map(catalog.map((item) => [item.id, item]))
    courses.value = courseData.map((course) => ({
      ...course,
      code: course.code || catalogById.get(course.id)?.code || '',
      semester: course.semester || catalogById.get(course.id)?.semester || '',
    }))
    const sessionBody = unwrap(sessionData)
    sessions.value = normalizeSessions(sessionBody)
    await loadMastery(courseData)
    if (!dashboardData) {
      loadError.value = '学习概览暂时没有返回数据，课程和问答仍可继续使用。'
    }
  } catch (error) {
    logger.error('加载学习首页失败', error)
    loadError.value = '学习数据加载失败，请稍后重试。'
  } finally {
    loading.value = false
  }
}

function go(path: string) {
  router.push(path)
}

function goGraph() {
  const id = focusCourse.value?.id
  router.push(id ? `/student/courses/${id}/graph` : '/student/courses')
}

function openCourse(id?: number) {
  if (!id) return
  // 与课程中心同口径：课程空间开在新标签页，首页保留
  const href = router.resolve(`/student/courses/${id}/overview`).href
  auth.mirrorUserForNewTab()
  window.open(href, '_blank', 'noopener')
}

function openTask(row: QueueItem) {
  router.push(row.to)
}

function openSession(session: SessionItem) {
  const query = session.courseId ? `?courseId=${session.courseId}` : ''
  router.push(`/student/assistant${query}`)
}

onMounted(loadAll)
</script>

<style scoped>
.sh {
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.sh-notice {
  margin: 0;
}
.sh-layout {
  display: grid;
  grid-template-columns: minmax(0, 2.1fr) minmax(300px, 0.92fr);
  gap: 18px;
  /* 2026-12-06：原 align-items:start 使右列按内容高度排列，而左列「在学课程」课程网格
     长列表把栅格撑到 1170px，右列内容仅 694px → 列末留下约 475px 空洞（实测）。
     改为 stretch 让两列等高，由右列末卡吸收余量。 */
  align-items: stretch;
}
.sh-main,
.sh-rail {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}
/* 2026-12-06：右列内容天然短于左列（左侧含在学课程长列表），末卡吸收两列高度差，
   消除列末约 475px 空洞；卡内内容纵向分布（标题在上、环图在下），
   避免把空洞从列间挪进卡内。 */
.sh-rail > .sh-card:last-child {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}
.sh-card {
  min-width: 0;
  padding: 18px 20px 20px;
  border: 1px solid var(--white-line);
  border-radius: var(--r-card);
  background: var(--glass);
  box-shadow: var(--sh-card);
  backdrop-filter: blur(20px) saturate(1.05);
  -webkit-backdrop-filter: blur(20px) saturate(1.05);
}
.sh-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}
/* 2026-12-06：字号/字重/行高/字距统一由 space.css 的卡片标题收口（原 font-weight:600、
   letter-spacing:-0.01em 与全站 650/0 不一致，实测该页 H2 行高 26.4px 偏离全局 20.8px）。
   本处只保留本组件特有的颜色声明。 */
.sh-card-head h2 {
  margin: 0;
  color: var(--ink);
}
.sh-card-head p {
  margin: var(--space-1) 0 0;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  line-height: 1.55;
}
.sh-task-list {
  display: flex;
  flex-direction: column;
  gap: 0;
  margin: 0;
  padding: 0;
  list-style: none;
}
.sh-task-list li {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  min-height: 48px;
  padding: var(--space-3) 0;
  border-top: 1px solid var(--line-soft);
}
.sh-task-list li:first-child {
  border-top: 0;
  padding-top: 0;
}
.sh-task-dot {
  flex: none;
  width: 6px;
  height: 6px;
  border-radius: var(--r-circle);
  background: var(--accent);
}
.sh-task-dot[data-kind='exam'] {
  background: var(--warn);
}
.sh-task-dot[data-kind='signin'] {
  background: var(--ok);
}
.sh-task-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 0;
  border: 0;
  background: transparent;
  text-align: left;
  cursor: pointer;
}
.sh-task-body strong {
  overflow: hidden;
  color: var(--ink);
  font-size: var(--fs-body);
  font-weight: 550;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sh-task-body small {
  overflow: hidden;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sh-task-body:hover strong {
  color: var(--accent);
}
.sh-task-time {
  flex: none;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  font-variant-numeric: tabular-nums;
}
.sh-task-chip {
  flex: none;
  min-width: 40px;
  padding: 3px 7px;
  border-radius: var(--r-xs);
  background: var(--surface-2);
  color: var(--ink-2);
  font-size: var(--fs-meta);
  text-align: center;
}
.sh-course-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
.sh-course {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 16px;
  border: 1px solid var(--line);
  border-radius: var(--r-tile);
  background: var(--glass-wash);
  text-align: left;
  cursor: pointer;
  transition:
    border-color 0.2s ease-out,
    box-shadow 0.2s ease-out,
    transform 0.2s ease-out;
}
.sh-course:hover {
  border-color: var(--line-strong);
  background: var(--glass-ctl);
}
.sh-course:focus-visible {
  outline: none;
  border-color: var(--accent);
  box-shadow: var(--focus);
}
.sh-course:active {
  transform: translateY(0);
}
.sh-course-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}
.sh-course-code {
  overflow: hidden;
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 10px;
  letter-spacing: 0.1em;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sh-course-progress {
  flex: none;
  color: var(--accent);
  font-size: 11.5px;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}
.sh-course strong {
  margin-top: 2px;
  overflow: hidden;
  color: var(--ink);
  font-size: var(--fs-body);
  font-weight: 600;
  line-height: 1.4;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sh-course small {
  overflow: hidden;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sh-progress {
  height: 5px;
  margin-top: 6px;
  overflow: hidden;
  border-radius: var(--r-bar);
  background: var(--track-bg);
}
.sh-progress i {
  display: block;
  height: 100%;
  border-radius: var(--r-bar);
  background: linear-gradient(90deg, var(--accent), var(--accent-strong));
}
.sh-advice-note {
  padding: 14px 16px;
  border: 1px solid rgba(16, 111, 99, 0.16);
  border-radius: var(--r-tile);
  background: var(--accent-soft);
}
.sh-advice-note b {
  display: block;
  color: var(--ink);
  font-size: var(--fs-body);
  font-weight: 600;
  line-height: 1.5;
}
.sh-advice-note p {
  margin: 6px 0 8px;
  color: var(--ink-2);
  font-size: var(--fs-meta);
  line-height: 1.7;
}
.sh-qa-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}
.sh-qa-list button {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--space-2) 0;
  border: 0;
  background: transparent;
  text-align: left;
  cursor: pointer;
}
.sh-qa-list button + button {
  border-top: 1px solid var(--line-soft);
}
.sh-qa-list strong {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  color: var(--ink);
  font-size: var(--fs-body);
  font-weight: 600;
  line-height: 1.45;
}
.sh-qa-list small {
  overflow: hidden;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sh-qa-list button:hover strong {
  color: var(--ai);
}
.sh-ring-row {
  display: flex;
  align-items: center;
  gap: 16px;
}
.sh-ring {
  flex: none;
  width: 92px;
  height: 92px;
  display: grid;
  place-items: center;
  border-radius: var(--r-circle);
  background: conic-gradient(var(--accent) var(--p), var(--track-bg) 0);
  position: relative;
}
.sh-ring::before {
  content: '';
  position: absolute;
  inset: 9px;
  border-radius: var(--r-circle);
  background: var(--glass-2);
}
.sh-ring span {
  position: relative;
  z-index: 1;
  color: var(--ink);
  font-size: 26px;
  font-weight: 700;
  letter-spacing: -0.02em;
  font-variant-numeric: tabular-nums;
}
.sh-ring span small {
  margin-left: 1px;
  color: var(--ink-3);
  font-size: 12px;
  font-weight: 500;
}
.sh-ring-copy {
  min-width: 0;
}
.sh-ring-copy b {
  display: block;
  color: var(--ink);
  font-size: var(--fs-body);
  font-weight: 600;
}
.sh-ring-copy p {
  margin: 4px 0 0;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  line-height: 1.6;
}
.sh-empty {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 14px 0;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  line-height: 1.65;
}
.sh-empty b {
  color: var(--ink-2);
  font-size: var(--fs-meta);
  font-weight: 550;
}
.sh-empty p {
  margin: 0;
  max-width: 46ch;
}
.sh-empty-icon {
  width: 24px;
  height: 24px;
  display: grid;
  flex: none;
  place-items: center;
  border-radius: var(--r-circle);
  background: var(--surface-2);
  color: var(--ink-3);
}
.sh-empty-icon .icon {
  width: 13px;
  height: 13px;
}
.sh-empty.compact {
  padding: var(--space-2) 0;
}
/* 2026-12-06：空态不再沿用有内容时的卡高。原先卡头 margin 16 + 空态 padding 14/14
   叠加成 136px 的卡，只为显示一行"今天没有待办"，首屏被一块没有信息量的卡占掉。 */
.sh-card.is-empty {
  padding-block: 14px;
}
.sh-card.is-empty .sh-card-head {
  margin-bottom: 4px;
}
.sh-card.is-empty .sh-empty {
  padding: 2px 0;
}
@media (max-width: 1120px) {
  .sh-layout {
    grid-template-columns: minmax(0, 1fr) 250px;
  }
}
@media (max-width: 980px) {
  .sh-layout {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (max-width: 760px) {
  .sh-course-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .sh-task-time,
  .sh-task-chip {
    display: none;
  }
  .sh-card {
    padding: var(--space-4);
  }
}
@media (max-width: 360px) {
  .sh-course-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (prefers-reduced-motion: reduce) {
  .sh-course {
    transition: none;
  }
  .sh-course:hover {
    transform: none;
  }
}
</style>
