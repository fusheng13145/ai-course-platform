<template>
  <section class="sh">
    <header class="sh-head">
      <div class="sh-head-copy">
        <p class="sh-date">{{ todayLabel }}</p>
        <h1>{{ greeting }}，{{ displayName }}</h1>
        <p class="sh-sub">课程、任务与知识掌握集中呈现，先处理离截止最近的一件事。</p>
      </div>
      <div class="sh-head-actions">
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

    <dl class="sh-stats" aria-label="学习概览">
      <div v-for="stat in stats" :key="stat.label" class="sh-stat">
        <span class="sh-stat-icon" :data-tone="stat.tone" aria-hidden="true">
          <Icon :name="stat.icon" />
        </span>
        <div class="sh-stat-main">
          <dt>{{ stat.label }}</dt>
          <dd>
            <span class="sh-stat-value">{{ stat.value }}</span>
            <i v-if="stat.unit">{{ stat.unit }}</i>
          </dd>
          <small>{{ stat.note }}</small>
        </div>
      </div>
    </dl>

    <div class="sh-layout">
      <main class="sh-main">
        <section class="sh-card sh-tasks" aria-labelledby="sh-task-title">
          <header class="sh-card-head">
            <div>
              <h2 id="sh-task-title">今日待办</h2>
              <p>按截止时间排序，已逾期事项会在任务页单独提示。</p>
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
            <b>今天没有待办</b>
            <p>可以复习错题，或到知识图谱检查薄弱知识点。</p>
          </div>
        </section>

        <section class="sh-card sh-courses" aria-labelledby="sh-course-title">
          <header class="sh-card-head">
            <div>
              <h2 id="sh-course-title">在学课程</h2>
              <p>{{ courseCards.length }} 门课程 · 按最近学习排序</p>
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
                <span class="sh-course-icon" aria-hidden="true"><Icon name="book" /></span>
                <span class="sh-course-progress">{{ course.progress }}%</span>
              </span>
              <strong>{{ course.name }}</strong>
              <small>{{
                course.teacher ||
                [course.code, course.semester].filter(Boolean).join(' · ') ||
                '课程进行中'
              }}</small>
              <span class="sh-progress" aria-hidden="true">
                <i :style="{ width: course.progress + '%' }"></i>
              </span>
            </button>
            <button class="sh-course sh-course-all" @click="go('/student/courses')">
              <span class="sh-course-top">
                <span class="sh-course-icon" aria-hidden="true"><Icon name="layers" /></span>
                <span class="sh-course-progress">全部</span>
              </span>
              <strong>课程中心</strong>
              <small>查看 {{ courseCards.length }} 门课程与可加入课程</small>
              <span class="sh-all-link">进入课程中心 <Icon name="arrow" /></span>
            </button>
          </div>
          <div v-else class="sh-empty">
            <span class="sh-empty-icon"><Icon name="book" /></span>
            <b>还没有在学课程</b>
            <p>去课程中心加入一门课程后，学习进度会出现在这里。</p>
          </div>
        </section>
      </main>

      <aside class="sh-rail" aria-label="学习辅助">
        <section class="sh-card sh-advice">
          <header class="sh-card-head">
            <div>
              <h2>学习建议</h2>
              <p>根据当前进度与待办整理</p>
            </div>
            <span class="sh-ai-mark" aria-hidden="true"><Icon name="sparkle" /></span>
          </header>
          <ul class="sh-advice-list">
            <li v-for="item in suggestions" :key="item.title">
              <strong>{{ item.title }}</strong>
              <p>{{ item.detail }}</p>
              <button v-if="item.to" class="text-btn" @click="go(item.to)">
                {{ item.action }} <Icon name="arrow" />
              </button>
            </li>
          </ul>
        </section>

        <section class="sh-card sh-qa">
          <header class="sh-card-head">
            <div>
              <h2>最近问答</h2>
              <p>继续上次的 AI 对话</p>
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
            <p>遇到概念或作业思路问题时，可以直接向 AI 助教提问。</p>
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
              <span>{{ masteryAvailable ? masteryPercent + '%' : '—' }}</span>
            </div>
            <div class="sh-ring-copy">
              <strong>{{ masteryAvailable ? masteryPercent + '%' : '暂无数据' }}</strong>
              <p>
                {{
                  masteryAvailable
                    ? '已掌握知识点占已评估图谱的比例。'
                    : '进入课程图谱并完成练习后，这里会显示覆盖率。'
                }}
              </p>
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
import Icon from '../../components/Icon.vue'
import { useUi } from '../../composables/ui'
import { getCourses, loadStudentDashboard, type CourseCard } from '../../data/api'
import aiApi from '@/api/ai'
import knowledgeApi from '@/api/knowledge'
import { pickList, unwrap } from '@/utils/response'
import logger from '@/utils/logger'

type Dict = Record<string, unknown>

interface QueueItem {
  key: string
  title: string
  meta: string
  time: string
  sortAt: number
  label: string
  kind: 'assignment' | 'exam' | 'signin'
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
const { displayName } = useUi()

const dashboard = ref<Dict | null>(null)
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

const summary = computed<Dict>(() => {
  const value = dashboard.value?.summary
  return isDict(value) ? value : {}
})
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
const pendingCount = computed(
  () =>
    todoGroups.value.assignments.length +
    todoGroups.value.exams.length +
    todoGroups.value.signIns.length,
)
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
      label: '今日待办',
      value: dashboard.value ? String(pendingCount.value) : '—',
      unit: dashboard.value ? '项' : undefined,
      note: '作业、考试与签到',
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

const queueRows = computed<QueueItem[]>(() => {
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
      to: `/student/courses/${num(row.courseId) ?? 0}/overview`,
    })),
  ]
  return rows.sort((a, b) => a.sortAt - b.sortAt).slice(0, 5)
})

const recentSessions = computed(() => sessions.value.slice(0, 3))

const suggestions = computed(() => {
  const rows: Array<{ title: string; detail: string; action?: string; to?: string }> = []
  const low = focusCourse.value
  if (low && low.progress < 85) {
    rows.push({
      title: `先补齐《${low.name}》`,
      detail: `当前进度 ${low.progress}%，是已选课程中最低的一门。建议从章节目录定位未完成部分，完成后再回到任务页处理对应作业。`,
      action: '打开课程',
      to: `/student/courses/${low.id}/overview`,
    })
  } else if (low) {
    rows.push({
      title: '保持当前学习节奏',
      detail: `已选课程进度都在 85% 以上，可以先复习知识图谱中的薄弱点，或处理尚未提交的任务。`,
    })
  }
  const firstTask = queueRows.value[0]
  if (firstTask) {
    rows.push({
      title: '最近截止',
      detail: `${firstTask.meta} · ${firstTask.title}，截止 ${firstTask.time}。先完成这一项，再开始新的章节。`,
      action: '去任务页',
      to: '/student/tasks',
    })
  }
  if (!rows.length) {
    rows.push({
      title: '今天从复习开始',
      detail: '暂无课程和待办数据。加入课程后，这里会按进度和截止时间给出具体建议。',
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
    const [dashboardData, courseData, sessionData] = await Promise.all([
      loadStudentDashboard(),
      getCourses('student'),
      aiApi.getSessions(),
    ])
    dashboard.value = dashboardData
    courses.value = courseData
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
  router.push(id ? `/student/graph?courseId=${id}` : '/student/graph')
}

function openCourse(id?: number) {
  if (!id) return
  router.push(`/student/courses/${id}/overview`)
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
  gap: var(--space-6);
}
.sh-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-6);
  padding-bottom: var(--space-5);
  border-bottom: 1px solid var(--line);
}
.sh-date {
  margin: 0 0 var(--space-2);
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.sh-head-copy h1 {
  margin: 0;
  color: var(--ink);
  font-size: var(--fs-title);
  font-weight: 600;
  letter-spacing: -0.02em;
}
.sh-sub {
  margin: var(--space-2) 0 0;
  color: var(--ink-2);
  font-size: var(--fs-body);
  line-height: 1.7;
}
.sh-head-actions {
  display: flex;
  flex: none;
  gap: var(--space-2);
}
.sh-notice {
  margin: 0;
}
.sh-stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-3);
  margin: 0;
}
.sh-stat {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-5);
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
  box-shadow: var(--sh-card);
}
.sh-stat-icon {
  flex: none;
  width: 32px;
  height: 32px;
  display: grid;
  place-items: center;
  border-radius: var(--r-ctl);
  background: var(--accent-soft);
  color: var(--accent);
}
.sh-stat-icon[data-tone='gold'] {
  background: var(--warn-soft);
  color: var(--warn);
}
.sh-stat-icon[data-tone='violet'] {
  background: var(--graph-soft);
  color: var(--graph);
}
.sh-stat-icon[data-tone='cyan'] {
  background: var(--ai-soft);
  color: var(--ai);
}
.sh-stat-icon .icon {
  width: 16px;
  height: 16px;
}
.sh-stat-main {
  min-width: 0;
}
.sh-stat-main dt {
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.sh-stat-main dd {
  display: flex;
  align-items: baseline;
  gap: 3px;
  margin: 4px 0;
  color: var(--ink);
  font-size: 27px;
  font-weight: 600;
  line-height: 1.05;
  font-variant-numeric: tabular-nums;
}
.sh-stat-value {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sh-stat-main dd i {
  color: var(--ink-3);
  font-size: var(--fs-meta);
  font-style: normal;
  font-weight: 400;
}
.sh-stat-main small {
  display: block;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  line-height: 1.45;
  white-space: normal;
}
.sh-layout {
  display: grid;
  grid-template-columns: minmax(0, 2.1fr) minmax(300px, 0.92fr);
  gap: var(--space-4);
  align-items: start;
}
.sh-main,
.sh-rail {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
}
.sh-card {
  min-width: 0;
  padding: var(--space-6);
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
  box-shadow: var(--sh-card);
}
.sh-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}
.sh-card-head h2 {
  margin: 0;
  color: var(--ink);
  font-size: var(--fs-section);
  font-weight: 600;
  letter-spacing: -0.01em;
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
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
}
.sh-course {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-4);
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  text-align: left;
  cursor: pointer;
  transition:
    border-color 0.2s ease-out,
    box-shadow 0.2s ease-out,
    transform 0.2s ease-out;
}
.sh-course:hover {
  transform: translateY(-2px);
  border-color: var(--line-strong);
  box-shadow: var(--sh-card-hover);
}
.sh-course-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}
.sh-course-icon {
  width: 24px;
  height: 24px;
  display: grid;
  place-items: center;
  border-radius: var(--r-xs);
  background: var(--accent-soft);
  color: var(--accent);
}
.sh-course-icon .icon {
  width: 13px;
  height: 13px;
}
.sh-course-progress {
  color: var(--ink-3);
  font-size: var(--fs-meta);
  font-variant-numeric: tabular-nums;
}
.sh-course strong {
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
  height: 3px;
  margin-top: var(--space-1);
  overflow: hidden;
  border-radius: var(--r-bar);
  background: var(--surface-3);
}
.sh-progress i {
  display: block;
  height: 100%;
  border-radius: var(--r-bar);
  background: var(--accent);
}
.sh-advice-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  margin: 0;
  padding: 0;
  list-style: none;
}
.sh-advice-list li {
  padding-bottom: var(--space-3);
  border-bottom: 1px solid var(--line-soft);
}
.sh-advice-list li:last-child {
  padding-bottom: 0;
  border-bottom: 0;
}
.sh-advice-list strong {
  display: block;
  color: var(--ink);
  font-size: var(--fs-body);
  font-weight: 600;
  line-height: 1.5;
}
.sh-advice-list p {
  margin: var(--space-1) 0 var(--space-2);
  color: var(--ink-2);
  font-size: var(--fs-meta);
  line-height: 1.7;
}
.sh-ai-mark {
  flex: none;
  width: 26px;
  height: 26px;
  display: grid;
  place-items: center;
  border-radius: var(--r-circle);
  background: var(--ai-soft);
  color: var(--ai);
}
.sh-ai-mark .icon {
  width: 13px;
  height: 13px;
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
  gap: var(--space-4);
}
.sh-ring {
  flex: none;
  width: 76px;
  height: 76px;
  display: grid;
  place-items: center;
  border-radius: var(--r-circle);
  background: conic-gradient(var(--graph) var(--p), var(--surface-3) 0);
  position: relative;
}
.sh-ring::before {
  content: '';
  position: absolute;
  inset: 8px;
  border-radius: var(--r-circle);
  background: var(--surface);
}
.sh-ring span {
  position: relative;
  z-index: 1;
  color: var(--ink);
  font-size: var(--fs-section);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.sh-ring-copy {
  min-width: 0;
}
.sh-ring-copy strong {
  display: block;
  color: var(--ink);
  font-size: var(--fs-body);
  font-weight: 600;
}
.sh-ring-copy p {
  margin: var(--space-1) 0 0;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  line-height: 1.65;
}
.sh-empty {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-1);
  padding: var(--space-5) 0;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  line-height: 1.65;
}
.sh-empty b {
  color: var(--ink-2);
  font-size: var(--fs-body);
}
.sh-empty p {
  margin: 0;
  max-width: 46ch;
}
.sh-empty-icon {
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  margin-bottom: var(--space-1);
  border-radius: var(--r-circle);
  background: var(--surface-2);
  color: var(--ink-3);
}
.sh-empty-icon .icon {
  width: 14px;
  height: 14px;
}
.sh-empty.compact {
  padding: var(--space-2) 0;
}
@media (max-width: 1120px) {
  .sh-layout {
    grid-template-columns: minmax(0, 1fr) 250px;
  }
  .sh-stats,
  .sh-course-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 980px) {
  .sh-layout {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (max-width: 760px) {
  .sh-head {
    align-items: flex-start;
    flex-direction: column;
    gap: var(--space-3);
  }
  .sh-head-actions {
    width: 100%;
    flex-wrap: wrap;
  }
  .sh-head-actions .btn {
    flex: 1 1 0;
    min-width: 0;
    justify-content: center;
    white-space: nowrap;
  }
  .sh-layout {
    grid-template-columns: minmax(0, 1fr);
  }
  .sh-stats,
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
  .sh-stats,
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
