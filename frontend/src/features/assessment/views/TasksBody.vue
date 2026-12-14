<template>
  <!-- 学生全局任务页：跨课程聚合待办 / 已完成作业（GET /student/assignments/{pending,completed}） -->
  <section class="tasks-body">
    <div class="tasks-toolbar">
      <button class="btn btn-ghost btn-sm" :disabled="loading" @click="load">
        {{ loading ? '刷新中…' : '刷新' }}
      </button>
    </div>

    <div class="stat-grid kpi-grid">
      <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" :role="role" />
    </div>

    <nav class="task-tabs" aria-label="任务分类">
      <button
        v-for="tab in kindTabs"
        :key="tab.kind"
        class="task-tab"
        :class="{ 'is-active': kindFilter === tab.kind }"
        :aria-pressed="kindFilter === tab.kind"
        @click="setKindFilter(tab.kind)"
      >
        <span>{{ tab.label }}</span>
        <em>{{ kindCounts[tab.kind] }}</em>
      </button>
    </nav>

    <div v-if="notices.length" class="callout" role="status">
      <span>INFO / 数据</span>
      <p v-for="notice in notices" :key="notice">{{ notice }}</p>
    </div>

    <section class="card table-card pending-card">
      <header class="card-head">
        <div>
          <h2>
            待完成 <span class="chip chip-warn">{{ visiblePendingRows.length }} 项</span>
          </h2>
        </div>
      </header>

      <div v-if="pendingError" class="callout danger" role="alert">
        <span>待完成</span>
        <p>{{ pendingError }}</p>
        <button class="btn btn-sm" :disabled="loading" @click="load">重试</button>
      </div>
      <div v-else-if="loading && !pendingRows.length" class="empty-state compact">
        <b>正在加载待办任务…</b>
      </div>
      <div v-else-if="!visiblePendingRows.length" class="empty-state compact">
        <span class="e-ico"><Icon name="check" /></span>
        <b>{{ pendingRows.length ? '该分类暂无待办任务' : '暂无待办任务' }}</b>
      </div>
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr>
              <th class="w-220">课程</th>
              <th>任务</th>
              <th class="w-220">截止时间</th>
              <th class="w-140">状态</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="row in visiblePendingRows"
              :key="row.key"
              :class="{ 'row-link': row.courseId != null }"
              :tabindex="row.courseId != null ? 0 : undefined"
              :role="row.courseId != null ? 'link' : undefined"
              :aria-label="row.courseId != null ? `打开课程任务：${row.title}` : undefined"
              @click="openRow(row)"
              @keydown.enter="openRow(row)"
              @keydown.space.prevent="openRow(row)"
            >
              <td class="t-course">{{ row.courseName }}</td>
              <td>
                <span class="task-kind">{{ kindLabel(row.kind) }}</span>
                <b class="t-title">{{ row.title }}</b>
              </td>
              <td>{{ row.dueDate }}</td>
              <td>
                <span class="chip" :class="row.chip">{{ row.statusLabel }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <section class="card table-card completed-card">
      <header class="card-head">
        <div>
          <h2>
            已完成 <span class="chip chip-ok">{{ completedFilteredCount }} 项</span>
          </h2>
        </div>
      </header>

      <div v-if="completedError" class="callout danger" role="alert">
        <span>已完成</span>
        <p>{{ completedError }}</p>
        <button class="btn btn-sm" :disabled="loading" @click="load">重试</button>
      </div>
      <div v-else-if="loading && !completedRows.length" class="empty-state compact">
        <b>正在加载已完成作业…</b>
      </div>
      <div v-else-if="!filteredCompletedRows.length" class="empty-state compact">
        <span class="e-ico"><Icon name="award" /></span>
        <b>{{ completedRows.length ? '该分类暂无已完成任务' : '暂无已完成作业' }}</b>
      </div>
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr>
              <th class="w-220">课程</th>
              <th>任务</th>
              <th class="w-220">截止时间</th>
              <th class="w-140">状态</th>
              <th class="w-220">提交时间</th>
              <th class="w-140">得分</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="row in visibleCompletedRows"
              :key="row.key"
              :class="{ 'row-link': row.courseId != null }"
              :tabindex="row.courseId != null ? 0 : undefined"
              :role="row.courseId != null ? 'link' : undefined"
              :aria-label="row.courseId != null ? `打开课程任务：${row.title}` : undefined"
              @click="openRow(row)"
              @keydown.enter="openRow(row)"
              @keydown.space.prevent="openRow(row)"
            >
              <td class="t-course">{{ row.courseName }}</td>
              <td>
                <span class="task-kind">{{ kindLabel(row.kind) }}</span>
                <b class="t-title">{{ row.title }}</b>
              </td>
              <td>{{ row.dueDate }}</td>
              <td>
                <span class="chip" :class="row.chip">{{ row.statusLabel }}</span>
              </td>
              <td>{{ row.submittedAt }}</td>
              <td>{{ row.score }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-if="filteredCompletedRows.length > completedLimit" class="tasks-more">
        <span>已显示 {{ visibleCompletedCount }} / {{ filteredCompletedRows.length }} 项</span>
        <button class="btn btn-ghost btn-sm" @click="completedLimit += 10">再显示 10 项</button>
      </div>
    </section>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import Icon from '../../../design/components/Icon.vue'
import Stat from '../../../design/components/Stat.vue'
import { useUi } from '../../../design/composables/ui'
import type { Metric } from '../../../app/navigation/nav'
import courseStudentApi from '@/features/course/api/student'
import assessmentStudentApi from '@/features/assessment/api/student'
import taskApi from '@/features/assessment/api/task'
import { useAuthStore } from '@/shared/stores/auth'
import { pickList, unwrap } from '@/shared/utils/response'
import logger from '@/shared/utils/logger'

type RawRow = Record<string, unknown>
type TaskKind = 'all' | 'assignment' | 'quiz' | 'project' | 'other'

const KIND_TABS: Array<{ kind: TaskKind; label: string }> = [
  { kind: 'all', label: '全部' },
  { kind: 'assignment', label: '作业' },
  { kind: 'quiz', label: '测验' },
  { kind: 'project', label: '项目' },
]

const KIND_LABELS: Record<TaskKind, string> = {
  all: '全部',
  assignment: '作业',
  quiz: '测验',
  project: '项目',
  other: '其他',
}

interface TaskRow {
  key: string
  courseId: number | null
  courseName: string
  title: string
  dueDate: string
  dueRaw: string
  statusLabel: string
  chip: string
  score: string
  submittedAt: string
  returned: boolean
  kind: TaskKind
}

const router = useRouter()
const { role } = useUi()

const pendingRows = ref<TaskRow[]>([])
const completedRows = ref<TaskRow[]>([])
const completedLimit = ref(10)
const pendingError = ref('')
const completedError = ref('')
const notices = ref<string[]>([])
const courseNames = ref<Record<string, string>>({})
const loading = ref(false)
const loaded = ref(false)
const kindFilter = ref<TaskKind>('all')
const kindTabs = KIND_TABS

const visiblePendingRows = computed(() =>
  kindFilter.value === 'all'
    ? pendingRows.value
    : pendingRows.value.filter((row) => row.kind === kindFilter.value),
)
const filteredCompletedRows = computed(() =>
  kindFilter.value === 'all'
    ? completedRows.value
    : completedRows.value.filter((row) => row.kind === kindFilter.value),
)
const visibleCompletedRows = computed(() =>
  filteredCompletedRows.value.slice(0, completedLimit.value),
)
const visibleCompletedCount = computed(() => visibleCompletedRows.value.length)
const completedFilteredCount = computed(
  () => filteredCompletedRows.value.filter((row) => !row.returned).length,
)
const kindCounts = computed<Record<TaskKind, number>>(() => {
  const counts: Record<TaskKind, number> = {
    all: pendingRows.value.length + completedRows.value.length,
    assignment: 0,
    quiz: 0,
    project: 0,
    other: 0,
  }
  for (const row of [...pendingRows.value, ...completedRows.value]) counts[row.kind] += 1
  return counts
})

const COMPLETED_STATUS: Record<string, { label: string; chip: string }> = {
  SUBMITTED: { label: '已提交待批改', chip: 'chip-info' },
  RESUBMITTED: { label: '重新提交待批改', chip: 'chip-info' },
  GRADED: { label: '已批改', chip: 'chip-ok' },
  RETURNED: { label: '已退回待重交', chip: 'chip-danger' },
}

const courseCount = computed(() => {
  const ids = new Set<number>()
  for (const row of [...pendingRows.value, ...completedRows.value]) {
    if (row.courseId != null) ids.add(row.courseId)
  }
  return ids.size
})

/** 已退回的记录仍在表内，但不计入「已完成」——学生还需要重新提交。 */
const completedCount = computed(() => completedRows.value.filter((row) => !row.returned).length)

const metrics = computed<Metric[]>(() => [
  {
    label: '待完成',
    value:
      pendingError.value || ((!loaded.value || loading.value) && !pendingRows.value.length)
        ? '—'
        : pendingRows.value.length,
    unit: '项',
    note: '跨课程待办',
    icon: 'clock',
    tone: 'warn',
  },
  {
    label: '已完成',
    value:
      completedError.value || ((!loaded.value || loading.value) && !completedRows.value.length)
        ? '—'
        : completedCount.value,
    unit: '项',
    note: '不含已退回待重交',
    icon: 'check',
    tone: 'ok',
  },
  {
    label: '覆盖课程',
    value:
      pendingError.value ||
      completedError.value ||
      ((!loaded.value || loading.value) && !pendingRows.value.length && !completedRows.value.length)
        ? '—'
        : courseCount.value,
    unit: '门',
    note: '有任务记录',
    icon: 'book',
  },
])

function isRecord(value: unknown): value is RawRow {
  return Boolean(value) && typeof value === 'object'
}

function asRecords(payload: unknown): RawRow[] {
  const rows = Array.isArray(payload) ? payload : pickList(payload)
  return rows.filter(isRecord)
}

function numberOrNull(value: unknown): number | null {
  if (value == null || value === '') return null
  const num = Number(value)
  return Number.isFinite(num) ? num : null
}

function idOrNull(value: unknown): number | null {
  const num = numberOrNull(value)
  return num == null ? null : num
}

function fmtTime(value: unknown): string {
  const text = String(value ?? '')
  return text ? text.replace('T', ' ').slice(0, 16) : '—'
}

function isOverdue(value: unknown): boolean {
  const text = String(value ?? '')
  if (!text) return false
  const time = new Date(text.replace(' ', 'T')).getTime()
  return Number.isFinite(time) && time < Date.now()
}

/** 后端 tasks.task_type 只有 assignment / quiz / project；缺失或未知值落到 other，不臆造类型。 */
function normalizeKind(value: unknown): TaskKind {
  const text = String(value ?? '')
    .trim()
    .toLowerCase()
  if (text === 'assignment' || text === 'quiz' || text === 'project') return text
  return 'other'
}

function kindLabel(kind: TaskKind): string {
  return KIND_LABELS[kind]
}

function setKindFilter(kind: TaskKind) {
  kindFilter.value = kind
  completedLimit.value = 10
}

function courseNameOf(courseId: number | null): string {
  if (courseId == null) return '—'
  return courseNames.value[String(courseId)] || `课程 #${courseId}`
}

function buildCourseNames(payload: unknown): Record<string, string> {
  const map: Record<string, string> = {}
  for (const row of asRecords(payload)) {
    const id = idOrNull(row.id ?? row.courseId)
    if (id == null) continue
    map[String(id)] = String(row.name ?? row.courseName ?? `课程 #${id}`)
  }
  return map
}

function toPendingRow(raw: RawRow, index: number): TaskRow {
  const taskId = idOrNull(raw.id)
  const courseId = idOrNull(raw.courseId)
  const dueRaw = String(raw.dueDate ?? raw.deadline ?? '')
  const overdue = isOverdue(dueRaw)
  return {
    key: `pending-${taskId ?? index}`,
    courseId,
    courseName: courseNameOf(courseId),
    title: String(raw.title ?? (taskId != null ? `任务 #${taskId}` : '任务')),
    dueDate: fmtTime(dueRaw),
    dueRaw,
    statusLabel: overdue ? '逾期' : '待完成',
    chip: overdue ? 'chip-danger' : 'chip-warn',
    score: '—',
    submittedAt: '—',
    returned: false,
    kind: normalizeKind(raw.taskType ?? raw.type),
  }
}

/** 同一任务多次提交只保留最新一次（优先 attemptNumber，其次 submittedAt）。 */
function isNewerSubmission(candidate: RawRow, current: RawRow): boolean {
  const attempt = Number(candidate.attemptNumber ?? 0) || 0
  const currentAttempt = Number(current.attemptNumber ?? 0) || 0
  if (attempt !== currentAttempt) return attempt > currentAttempt
  return String(candidate.submittedAt ?? '') >= String(current.submittedAt ?? '')
}

function latestSubmissionPerTask(rows: RawRow[]): RawRow[] {
  const byTask = new Map<number, RawRow>()
  for (const row of rows) {
    const taskId = idOrNull(row.taskId)
    if (taskId == null) continue
    const current = byTask.get(taskId)
    if (!current || isNewerSubmission(row, current)) byTask.set(taskId, row)
  }
  return [...byTask.values()]
}

async function loadTaskDetails(taskIds: number[]): Promise<Record<string, RawRow>> {
  // 只取“确实有已完成提交”的任务详情，不再按每门已选课程扇出 /tasks。
  // 同一次加载内按 taskId 去重（latestSubmissionPerTask 已保证唯一，这里再兜一层）。
  const uniqueIds = [...new Set(taskIds)]
  if (!uniqueIds.length) return {}
  const results = await Promise.allSettled(uniqueIds.map((id) => taskApi.getTaskById(id)))
  const map: Record<string, RawRow> = {}
  let failed = 0
  results.forEach((result, index) => {
    if (result.status === 'rejected') {
      failed += 1
      return
    }
    const task = unwrap(result.value)
    if (isRecord(task)) map[String(uniqueIds[index])] = task
  })
  if (failed) {
    notices.value.push('部分已完成作业的任务详情未能加载，仅显示任务编号。')
  }
  return map
}

function toCompletedRow(sub: RawRow, tasks: Record<string, RawRow>, index: number): TaskRow {
  const taskId = idOrNull(sub.taskId)
  const task = taskId == null ? undefined : tasks[String(taskId)]
  const courseId = task ? idOrNull(task.courseId) : null
  const status = String(sub.status ?? '').toUpperCase()
  const meta = COMPLETED_STATUS[status] || { label: status || '已完成', chip: 'chip-mute' }
  const score = numberOrNull(sub.score)
  const maxScore = numberOrNull(sub.maxScore) ?? numberOrNull(task?.maxScore)
  const fallbackTitle =
    taskId != null ? `任务 #${taskId}` : sub.id != null ? `提交 #${sub.id}` : '已完成提交'
  return {
    key: `completed-${taskId != null ? 'task' : 'sub'}-${sub.id ?? taskId ?? index}`,
    courseId,
    courseName: courseNameOf(courseId),
    title: String(task?.title ?? fallbackTitle),
    dueDate: fmtTime(task?.dueDate ?? task?.deadline),
    dueRaw: String(task?.dueDate ?? task?.deadline ?? ''),
    statusLabel: meta.label,
    chip: meta.chip,
    score: score == null ? '—' : maxScore == null ? String(score) : `${score} / ${maxScore}`,
    submittedAt: fmtTime(sub.submittedAt),
    returned: status === 'RETURNED',
    kind: normalizeKind(task?.taskType ?? task?.type),
  }
}

/**
 * 任务行在新标签页打开对应课程的任务页，与「我的课程」卡片一致：
 * 列表页的筛选和滚动位置不被覆盖，也便于同时对照多门课的任务。
 * href 走 router.resolve，保留 base 与查询串。
 */
function openRow(row: TaskRow) {
  if (row.courseId == null) return
  const href = router.resolve(`/student/courses/${row.courseId}/tasks`).href
  // 新标签页是独立 JS 上下文、读不到本页 sessionStorage：先把当前登录态
  // （非敏感 user）镜像到 localStorage，否则新页会被守卫判成未登录弹回 /login。
  useAuthStore().mirrorUserForNewTab()
  window.open(href, '_blank', 'noopener')
}

async function load() {
  loading.value = true
  pendingError.value = ''
  completedError.value = ''
  notices.value = []
  completedLimit.value = 10

  const [pendingRes, completedRes, courseRes] = await Promise.allSettled([
    assessmentStudentApi.getPendingAssignments(),
    assessmentStudentApi.getCompletedAssignments(),
    courseStudentApi.getAllMyCourses(),
  ])

  if (courseRes.status === 'fulfilled') {
    courseNames.value = buildCourseNames(unwrap(courseRes.value))
  } else {
    logger.warn('任务页课程名称加载失败')
    courseNames.value = {}
    notices.value.push('课程名称未能加载，暂以「课程 #编号」显示。')
  }

  if (pendingRes.status === 'fulfilled') {
    const rows = asRecords(unwrap(pendingRes.value))
    pendingRows.value = rows
      .map(toPendingRow)
      .sort((a, b) => String(a.dueRaw || '9999').localeCompare(String(b.dueRaw || '9999')))
  } else {
    logger.error('待办任务加载失败', pendingRes.reason)
    pendingRows.value = []
    pendingError.value = '待办任务加载失败，请检查网络后重试'
  }

  if (completedRes.status === 'fulfilled') {
    const allSubmissions = asRecords(unwrap(completedRes.value))
    const submissions = latestSubmissionPerTask(allSubmissions)
    // taskId 缺失的提交不能丢：保留一行按 submission id 展示，并在页内说明。
    const orphans = allSubmissions.filter((sub) => idOrNull(sub.taskId) == null)
    const taskIds = submissions
      .map((sub) => idOrNull(sub.taskId))
      .filter((id): id is number => id != null)
    const tasks = taskIds.length ? await loadTaskDetails(taskIds) : {}
    completedRows.value = [
      ...submissions.map((sub, index) => toCompletedRow(sub, tasks, index)),
      ...orphans.map((sub, index) => toCompletedRow(sub, {}, index)),
    ].sort((a, b) => String(b.submittedAt).localeCompare(String(a.submittedAt)))
    if (orphans.length) {
      notices.value.push(`${orphans.length} 条已完成记录缺少任务标识，仅显示提交信息。`)
    }
  } else {
    logger.error('已完成作业加载失败', completedRes.reason)
    completedRows.value = []
    completedError.value = '已完成作业加载失败，请检查网络后重试'
  }

  loading.value = false
  loaded.value = true
}

onMounted(load)
</script>

<style scoped>
.tasks-body {
  position: relative;
  display: grid;
  gap: 14px;
}
.tasks-toolbar {
  position: absolute;
  top: -54px;
  right: 0;
  z-index: 1;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.tasks-more {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 16px;
  border-top: 1px solid var(--line);
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.task-tabs {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 0 2px;
  border-bottom: 1px solid var(--line);
}
.task-tab {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 9px 12px 10px;
  border: 0;
  background: transparent;
  color: var(--ink-3);
  font-size: var(--fs-body);
  cursor: pointer;
  transition: color 0.15s ease-out;
}
.task-tab::after {
  content: '';
  position: absolute;
  right: 10px;
  bottom: -1px;
  left: 10px;
  height: 2px;
  border-radius: var(--r-bar);
  background: var(--accent);
  opacity: 0;
  transform: scaleX(0.4);
  transition:
    opacity 0.15s ease-out,
    transform 0.2s ease-out;
}
.task-tab em {
  min-width: 18px;
  padding: 0 5px;
  border-radius: var(--r-circle);
  background: var(--surface-3);
  color: var(--ink-3);
  font-size: 10.5px;
  font-style: normal;
  line-height: 18px;
  text-align: center;
}
.task-tab:hover {
  color: var(--ink);
}
.task-tab.is-active {
  color: var(--ink);
  font-weight: 550;
}
.task-tab.is-active::after {
  opacity: 1;
  transform: scaleX(1);
}
.task-tab.is-active em {
  background: var(--accent-soft, var(--surface-2));
  color: var(--accent);
}
.task-kind {
  display: inline-block;
  margin-right: 7px;
  padding: 1px 5px;
  border: 1px solid var(--line);
  border-radius: var(--r-chip);
  color: var(--ink-3);
  font-size: 10.5px;
  line-height: 16px;
  vertical-align: 1px;
}
@media (max-width: 760px) {
  .tasks-toolbar {
    position: static;
    justify-content: flex-end;
  }
}
.tasks-note {
  margin: 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--ink-3);
}
.callout.danger {
  border-left-color: var(--danger);
}
.callout.danger > span {
  color: var(--danger);
}
.t-course {
  color: var(--ink-2);
}
.t-title {
  display: block;
  max-width: 360px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 550;
}
.row-link {
  cursor: pointer;
}
.row-link:hover {
  background: var(--surface-2);
}
.row-link:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: -2px;
}
</style>
