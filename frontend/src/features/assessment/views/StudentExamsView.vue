<template>
  <section class="module exams-hub">
    <header class="page-head">
      <div class="page-head-main">
        <div class="page-date">学生 · {{ todayLabel }}</div>
        <h1>我的考试</h1>
        <p class="page-summary">{{ summaryLine }}</p>
      </div>
      <div class="page-head-actions">
        <button class="icon-btn" :disabled="loading" title="刷新" aria-label="刷新" @click="load">
          <Icon name="refresh" />
        </button>
      </div>
    </header>

    <dl class="kpi-grid" aria-label="考试概览">
      <div v-for="metric in metrics" :key="metric.label" class="kpi">
        <dt>
          <small>{{ metric.label }}</small>
        </dt>
        <dd class="v">
          {{ metric.value }}<u v-if="metric.unit">{{ metric.unit }}</u>
        </dd>
        <dd class="m">{{ metric.note }}</dd>
      </div>
    </dl>

    <div class="exams-toolbar">
      <div class="exams-filters" role="group" aria-label="按状态筛选">
        <button
          v-for="item in FILTERS"
          :key="item.id"
          class="exams-filter"
          :class="{ 'is-active': filter === item.id }"
          :aria-pressed="filter === item.id"
          @click="filter = item.id"
        >
          {{ item.label }} <b>{{ countFor(item.id) }}</b>
        </button>
      </div>
      <div class="exams-tools">
        <input
          v-model="keyword"
          class="exams-search"
          type="search"
          placeholder="搜索考试或课程"
          aria-label="搜索考试或课程"
        />
        <select v-model="courseFilter" class="exams-select" aria-label="按课程筛选">
          <option value="">全部课程</option>
          <option v-for="course in courseOptions" :key="course.id" :value="String(course.id)">
            {{ course.name }}
          </option>
        </select>
      </div>
    </div>

    <div v-if="loading" class="card empty-state"><b>正在加载考试…</b></div>
    <div v-else-if="error" class="card empty-state" role="alert">
      <b>{{ error }}</b>
      <button class="btn btn-sm btn-ghost" @click="load">重试</button>
    </div>
    <div v-else-if="!grouped.length" class="card empty-state">
      <b>{{ emptyText }}</b>
    </div>
    <div v-else class="exams-groups">
      <section v-for="group in grouped" :key="group.courseId" class="card exams-group">
        <header class="exams-group-head">
          <div class="exams-group-title">
            <span class="exams-mark" aria-hidden="true"><Icon name="clipboard" /></span>
            <div>
              <h2>{{ group.courseName }}</h2>
              <p>{{ group.rows.length }} 场考试</p>
            </div>
          </div>
          <button class="text-btn" @click="goCourse(group.courseId)">
            进入课程 <Icon name="arrow" />
          </button>
        </header>

        <ul class="exams-list">
          <li v-for="row in group.rows" :key="row.key" class="exams-row">
            <div class="exams-row-main">
              <b>{{ row.title }}</b>
              <p class="exams-meta">{{ row.metaText }}</p>
            </div>
            <span class="chip exams-state" :class="row.chipClass">{{ row.stateText }}</span>
            <span class="exams-score" :class="{ 'is-muted': !row.scoreText }">
              {{ row.scoreText || '—' }}
            </span>
            <button v-if="row.reviewVisible" class="btn btn-sm btn-ghost" @click="openReview(row)">
              查看试卷
            </button>
            <button
              class="btn btn-sm"
              :class="row.action.primary ? 'btn-primary' : 'btn-ghost'"
              :disabled="!row.action.enabled"
              :title="row.action.title"
              @click="row.action.run && row.action.run()"
            >
              {{ row.action.label }}
            </button>
          </li>
        </ul>
      </section>
    </div>

    <Modal v-model:open="reviewOpen" :title="reviewTitle" width="720px">
      <div v-if="reviewLoading" class="empty-state compact"><b>正在加载试卷…</b></div>
      <div v-else-if="reviewError" class="empty-state compact">
        <b>{{ reviewError }}</b>
        <button class="btn btn-sm btn-ghost" @click="loadReview">重试</button>
      </div>
      <div v-else-if="!reviewItems.length" class="empty-state compact">
        <b>本场考试没有题目记录</b>
      </div>
      <ol v-else class="review-list">
        <li v-for="(item, index) in reviewItems" :key="item.questionId" class="review-item">
          <header class="review-item-head">
            <b>{{ index + 1 }}. {{ item.typeText }}</b>
            <span v-if="item.scoreText" class="chip">{{ item.scoreText }}</span>
            <span v-else-if="item.pendingReview" class="chip chip-mute">待批阅</span>
          </header>
          <p class="review-content">{{ item.content }}</p>
          <p v-if="item.optionsText" class="review-options">{{ item.optionsText }}</p>
          <p class="review-line">我的答案：{{ item.studentAnswerText }}</p>
          <p v-if="item.correctAnswerText" class="review-line is-answer">
            正确答案：{{ item.correctAnswerText }}
          </p>
          <p v-if="item.explanation" class="review-line is-muted">解析：{{ item.explanation }}</p>
        </li>
      </ol>
    </Modal>

    <p class="exams-foot">成绩与答案的公布时机由教师设置：开放回顾后可在这里查看本场试卷。</p>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import Icon from '../../../design/components/Icon.vue'
import Modal from '../../../design/components/Modal.vue'
import examApi from '@/features/assessment/api/exam'
import logger from '@/shared/utils/logger'
import { unwrap, pickList } from '@/shared/utils/response'

type SessionRow = Record<string, unknown>
type ExamRow = Record<string, unknown>

interface ExamView {
  key: string
  courseId: number
  title: string
  metaText: string
  stateText: string
  chipClass: string
  scoreText: string
  phase: 'pending' | 'done' | 'ended'
  /** 最新一次会话ID（用于成绩回顾） */
  sessionId: number | null
  /** 教师是否开放试卷回顾（后端按 allowReview + 已判分裁定） */
  reviewVisible: boolean
  action: { label: string; primary: boolean; enabled: boolean; title: string; run?: () => void }
}

const FILTERS = [
  { id: 'all', label: '全部' },
  { id: 'pending', label: '待参加' },
  { id: 'done', label: '已完成' },
  { id: 'ended', label: '已结束' },
] as const

const router = useRouter()
const loading = ref(false)
const error = ref('')
const exams = ref<ExamRow[]>([])
const sessions = ref<SessionRow[]>([])
const filter = ref<(typeof FILTERS)[number]['id']>('all')
const keyword = ref('')
const courseFilter = ref('')

const todayLabel = computed(() =>
  new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(
    new Date(),
  ),
)

function fmtTime(value: unknown): string {
  if (!value) return ''
  const date = new Date(String(value))
  if (Number.isNaN(date.getTime())) return ''
  return new Intl.DateTimeFormat('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date)
}

function attemptStatus(session: SessionRow | null): string {
  return String(session?.status ?? '').toUpperCase()
}

/** 同一试卷取最近一次作答会话（attemptNumber 优先，其次提交/开始时间）。 */
function latestSessionByPaper(rows: SessionRow[]): Map<number, SessionRow> {
  const map = new Map<number, SessionRow>()
  for (const row of rows) {
    const paperId = Number(row?.examPaperId)
    if (!Number.isFinite(paperId)) continue
    const prev = map.get(paperId)
    if (!prev) {
      map.set(paperId, row)
      continue
    }
    const prevRank = [
      Number(prev?.attemptNumber ?? 0),
      new Date(String(prev?.submitTime ?? prev?.startTime ?? 0)).getTime(),
    ]
    const nextRank = [
      Number(row?.attemptNumber ?? 0),
      new Date(String(row?.submitTime ?? row?.startTime ?? 0)).getTime(),
    ]
    const newer =
      nextRank[0] > prevRank[0] || (nextRank[0] === prevRank[0] && nextRank[1] > prevRank[1])
    if (newer) map.set(paperId, row)
  }
  return map
}

function usedAttempts(rows: SessionRow[]): Map<number, number> {
  const counted = new Set(['STARTED', 'SUBMITTED', 'GRADED', 'TIMEOUT'])
  const counts = new Map<number, number>()
  for (const row of rows) {
    if (!counted.has(String(row?.status ?? '').toUpperCase())) continue
    const paperId = Number(row?.examPaperId)
    if (!Number.isFinite(paperId)) continue
    counts.set(paperId, (counts.get(paperId) ?? 0) + 1)
  }
  return counts
}

function metaText(exam: ExamRow): string {
  const parts: string[] = []
  const start = fmtTime(exam.startTime)
  const end = fmtTime(exam.endTime)
  if (start && end) parts.push(`${start} – ${end}`)
  else if (start) parts.push(`${start} 起`)
  else if (end) parts.push(`截止 ${end}`)
  else parts.push('不限时间')
  if (exam.duration) parts.push(`${Number(exam.duration)} 分钟`)
  if (exam.questionCount) parts.push(`${Number(exam.questionCount)} 题`)
  if (exam.totalScore != null) parts.push(`满分 ${Number(exam.totalScore)}`)
  if (exam.maxAttempts) parts.push(`${Number(exam.maxAttempts)} 次机会`)
  return parts.join(' · ')
}

function enterExam(paperId: number) {
  router.push(`/exam-room/${paperId}`)
}

function buildRow(exam: ExamRow, session: SessionRow | null, attempts: number): ExamView {
  const paperId = Number(exam.id)
  const maxAttempts = Number(exam.maxAttempts ?? 0)
  const limited = Number.isFinite(maxAttempts) && maxAttempts > 0
  const exhausted = limited && attempts >= maxAttempts
  const status = attemptStatus(session)
  const now = Date.now()
  const startsAt = exam.startTime ? new Date(String(exam.startTime)).getTime() : 0
  const endsAt = exam.endTime ? new Date(String(exam.endTime)).getTime() : 0
  const beforeStart = Boolean(startsAt && now < startsAt)
  const afterEnd = Boolean(endsAt && now > endsAt)
  const score = session?.totalScore == null ? null : Number(session.totalScore)
  // 教师关闭「显示分数」时后端不再下发 totalScore：区分「未出分」与「已出分但不公布」
  const scoreHidden = session?.scoreVisible === false
  const scoreText = scoreHidden
    ? '待公布'
    : session && score != null && Number.isFinite(score)
      ? `${score} 分`
      : ''
  const sessionId = session?.id == null ? null : Number(session.id)
  const reviewVisible = session?.reviewVisible === true

  let stateText = '待参加'
  let chipClass = 'chip-ok'
  let phase: ExamView['phase'] = 'pending'
  let action: ExamView['action'] = {
    label: '开始作答',
    primary: true,
    enabled: true,
    title: '',
    run: () => enterExam(paperId),
  }

  if (status === 'STARTED') {
    stateText = '进行中'
    chipClass = 'chip-warn'
    action = {
      label: '继续作答',
      primary: true,
      enabled: true,
      title: '',
      run: () => enterExam(paperId),
    }
  } else if (status === 'SUBMITTED') {
    stateText = '批阅中'
    chipClass = 'chip-mute'
    phase = 'done'
    action = { label: '批阅中', primary: false, enabled: false, title: '教师批阅后出分' }
  } else if (status === 'GRADED' || status === 'TIMEOUT') {
    stateText = '已完成'
    chipClass = 'chip-mute'
    phase = 'done'
    action = exhausted
      ? { label: '已完成', primary: false, enabled: false, title: '已用完作答次数' }
      : {
          label: '再次考试',
          primary: false,
          enabled: !afterEnd,
          title: afterEnd ? '考试已结束' : '',
          run: () => enterExam(paperId),
        }
  } else if (String(exam.status ?? '').toUpperCase() === 'EXPIRED' || afterEnd) {
    stateText = '已结束'
    chipClass = 'chip-mute'
    phase = 'ended'
    action = { label: '已结束', primary: false, enabled: false, title: '已超过截止时间' }
  } else if (beforeStart) {
    stateText = '未开始'
    chipClass = 'chip-info'
    action = { label: '未开始', primary: false, enabled: false, title: '考试尚未开始' }
  } else if (exhausted) {
    stateText = '已完成'
    chipClass = 'chip-mute'
    phase = 'done'
    action = { label: '已完成', primary: false, enabled: false, title: '已用完作答次数' }
  }

  return {
    key: `${paperId}`,
    courseId: Number(exam.courseId ?? 0),
    title: String(exam.title ?? exam.name ?? `试卷 #${paperId}`),
    metaText: metaText(exam),
    stateText,
    chipClass,
    scoreText,
    phase,
    sessionId,
    reviewVisible,
    action,
  }
}

const rows = computed<ExamView[]>(() => {
  const latest = latestSessionByPaper(sessions.value)
  const attempts = usedAttempts(sessions.value)
  return exams.value.map((exam) =>
    buildRow(exam, latest.get(Number(exam.id)) ?? null, attempts.get(Number(exam.id)) ?? 0),
  )
})

const courseOptions = computed(() => {
  const seen = new Map<number, { id: number; name: string }>()
  for (const exam of exams.value) {
    const id = Number(exam.courseId ?? 0)
    if (!id || seen.has(id)) continue
    seen.set(id, { id, name: String(exam.courseName ?? `课程 #${id}`) })
  }
  return [...seen.values()]
})

const searched = computed(() => {
  const key = keyword.value.trim().toLowerCase()
  return rows.value.filter((row) => {
    if (courseFilter.value && String(row.courseId) !== courseFilter.value) return false
    if (!key) return true
    return row.title.toLowerCase().includes(key) || row.metaText.toLowerCase().includes(key)
  })
})

function countFor(id: (typeof FILTERS)[number]['id']): number {
  const list = searched.value
  if (id === 'all') return list.length
  if (id === 'pending') return list.filter((row) => row.phase === 'pending').length
  if (id === 'done') return list.filter((row) => row.phase === 'done').length
  return list.filter((row) => row.phase === 'ended').length
}

const visible = computed(() => {
  if (filter.value === 'all') return searched.value
  return searched.value.filter((row) => row.phase === filter.value)
})

const grouped = computed(() => {
  const groups = new Map<number, { courseId: number; courseName: string; rows: ExamView[] }>()
  for (const row of visible.value) {
    const group = groups.get(row.courseId) ?? {
      courseId: row.courseId,
      courseName: String(
        exams.value.find((exam) => Number(exam.courseId) === row.courseId)?.courseName ??
          `课程 #${row.courseId}`,
      ),
      rows: [],
    }
    group.rows.push(row)
    groups.set(row.courseId, group)
  }
  return [...groups.values()]
})

const metrics = computed(() => {
  const pending = rows.value.filter((row) => row.phase === 'pending').length
  const done = rows.value.filter((row) => row.phase === 'done').length
  const scored = sessions.value
    .map((session) => Number(session?.percentage))
    .filter((value) => Number.isFinite(value))
  const avg = scored.length
    ? Math.round(scored.reduce((sum, value) => sum + value, 0) / scored.length)
    : null
  return [
    { label: '待参加', value: pending, unit: '场', note: '含进行中与未开始' },
    { label: '已完成', value: done, unit: '场', note: '交卷或批阅完成' },
    {
      label: '平均得分率',
      value: avg == null ? '--' : avg,
      unit: avg == null ? '' : '%',
      note: '按已出分考试',
    },
    { label: '覆盖课程', value: courseOptions.value.length, unit: '门', note: '本学期的考试' },
  ]
})

const summaryLine = computed(() => {
  if (loading.value) return '正在汇总考试安排'
  if (error.value) return '考试数据暂不可用'
  const pending = rows.value.filter((row) => row.phase === 'pending').length
  const done = rows.value.filter((row) => row.phase === 'done').length
  return `${rows.value.length} 场考试 · ${pending} 场待参加 · ${done} 场已完成`
})

const emptyText = computed(() => {
  if (keyword.value.trim() || courseFilter.value || filter.value !== 'all') return '没有匹配的考试'
  return '当前没有考试安排'
})

function goCourse(courseId: number) {
  if (!courseId) return
  router.push(`/student/courses/${courseId}/exams`)
}

/* ==================== 试卷回顾 ==================== */

interface ReviewItem {
  questionId: number
  typeText: string
  content: string
  optionsText: string
  studentAnswerText: string
  correctAnswerText: string
  explanation: string
  scoreText: string
  pendingReview: boolean
}

const TYPE_LABELS: Record<string, string> = {
  single: '单选题',
  single_choice: '单选题',
  multiple: '多选题',
  multiple_choice: '多选题',
  judge: '判断题',
  true_false: '判断题',
  fill: '填空题',
  blank: '填空题',
  short_answer: '简答题',
  essay: '简答题',
}

const reviewOpen = ref(false)
const reviewLoading = ref(false)
const reviewError = ref('')
const reviewItems = ref<ReviewItem[]>([])
const reviewTitle = ref('试卷回顾')
const reviewSessionId = ref<number | null>(null)

function textOf(value: unknown): string {
  return value == null ? '' : String(value).trim()
}

/** 标准答案 / 学生答案可能是字符串、数字或数组；数组按「、」连接。 */
function answerText(value: unknown): string {
  if (value == null) return '未作答'
  const raw = Array.isArray(value)
    ? value
        .map((item) => textOf(item))
        .filter(Boolean)
        .join('、')
    : textOf(value)
  return raw || '未作答'
}

function optionsText(value: unknown): string {
  if (!Array.isArray(value)) return ''
  return value
    .map((option, index) => `${String.fromCharCode(65 + index)}. ${textOf(option)}`)
    .filter((line) => line.length > 3)
    .join('　')
}

function normalizeReviewItem(raw: Record<string, unknown>): ReviewItem {
  const type = textOf(raw.type).toLowerCase()
  const score = raw.score == null ? null : Number(raw.score)
  return {
    questionId: Number(raw.questionId ?? 0),
    typeText: TYPE_LABELS[type] ?? '题目',
    content: textOf(raw.content) || '（题目内容缺失）',
    optionsText: optionsText(raw.options),
    studentAnswerText: answerText(raw.studentAnswer),
    correctAnswerText: raw.correctAnswer == null ? '' : answerText(raw.correctAnswer),
    explanation: textOf(raw.explanation),
    scoreText: score != null && Number.isFinite(score) ? `得分 ${score}` : '',
    pendingReview: raw.pendingReview === true,
  }
}

async function loadReview() {
  if (reviewSessionId.value == null) return
  reviewLoading.value = true
  reviewError.value = ''
  try {
    const data = unwrap<unknown>(await examApi.getExamReview(reviewSessionId.value))
    const list = Array.isArray(data) ? (data as Record<string, unknown>[]) : []
    reviewItems.value = list.map(normalizeReviewItem)
  } catch (err) {
    logger.error('加载试卷回顾失败', err)
    reviewItems.value = []
    reviewError.value = '试卷回顾加载失败，请稍后重试'
  } finally {
    reviewLoading.value = false
  }
}

function openReview(row: ExamView) {
  if (row.sessionId == null) return
  reviewSessionId.value = row.sessionId
  reviewTitle.value = `试卷回顾 · ${row.title}`
  reviewItems.value = []
  reviewOpen.value = true
  void loadReview()
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [papers, sessionRes] = await Promise.all([
      examApi.getAllExamPapers(),
      examApi.getMyExamSessions().catch(() => null),
    ])
    exams.value = pickList<ExamRow>(unwrap(papers))
    const rawSessions = sessionRes ? unwrap(sessionRes) : []
    sessions.value = Array.isArray(rawSessions) ? (rawSessions as SessionRow[]) : []
  } catch (err) {
    logger.error('加载考试中心失败', err)
    exams.value = []
    sessions.value = []
    error.value = '考试列表加载失败，请检查网络后重试'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.exams-hub {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.exams-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
}

.exams-filters {
  display: inline-flex;
  gap: 3px;
  padding: 4px;
  border: 1px solid var(--white-line);
  border-radius: var(--r-chip);
  background: var(--glass-chip);
}

.exams-filter {
  height: 30px;
  padding: 0 13px;
  border: 0;
  border-radius: var(--r-chip);
  background: transparent;
  color: var(--ink-3);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
  transition:
    background 0.16s ease,
    color 0.16s ease;
}

.exams-filter b {
  margin-left: 4px;
  color: var(--ink-4);
  font-weight: 600;
}

.exams-filter:hover {
  color: var(--ink);
}

.exams-filter.is-active {
  background: var(--glass-ctl-hover);
  color: var(--ink);
  box-shadow: 0 1px 2px rgba(28, 38, 56, 0.08);
}

.exams-filter.is-active b {
  color: var(--accent);
}

.exams-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.exams-search,
.exams-select {
  height: 34px;
  padding: 0 12px;
  border: 1px solid var(--white-line);
  border-radius: var(--r-chip);
  background: var(--glass-ctl);
  color: var(--ink-2);
  font: inherit;
  font-size: 12px;
}

.exams-search {
  width: 210px;
}

.exams-search:focus,
.exams-select:focus {
  outline: none;
  border-color: var(--accent);
}

.exams-groups {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.exams-group {
  overflow: hidden;
}

.exams-group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 16px 18px 14px;
}

.exams-group-title {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.exams-mark {
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  flex: none;
  border-radius: var(--r-sm);
  background: var(--accent-soft);
  color: var(--accent);
}

.exams-group-title h2 {
  margin: 0;
  font-size: 15px;
  font-weight: 650;
}

.exams-group-title p {
  margin: 3px 0 0;
  color: var(--ink-4);
  font-size: 11.5px;
}

.exams-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.exams-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 76px 78px 92px;
  align-items: center;
  gap: 12px;
  padding: 12px 18px;
  border-top: 1px solid var(--line-soft);
}

.exams-row:hover {
  background: var(--glass-wash);
}

.exams-row-main {
  min-width: 0;
}

.exams-row-main b {
  display: block;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.exams-meta {
  margin: 4px 0 0;
  color: var(--ink-3);
  font-size: 11.5px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.exams-state {
  justify-self: start;
}

.exams-score {
  color: var(--accent-strong);
  font-size: var(--fs-compact);
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}

.exams-score.is-muted {
  color: var(--ink-4);
  font-weight: 500;
}

.exams-foot {
  margin: 0;
  color: var(--ink-4);
  font-size: 11.5px;
}

@media (max-width: 760px) {
  .exams-toolbar {
    align-items: stretch;
  }

  .exams-tools {
    width: 100%;
  }

  .exams-search {
    flex: 1;
    min-width: 0;
  }

  .exams-row {
    grid-template-columns: minmax(0, 1fr) auto;
    grid-template-areas:
      'main state'
      'score action';
    gap: 8px 12px;
  }

  .exams-row-main {
    grid-area: main;
  }

  .exams-state {
    grid-area: state;
  }

  .exams-score {
    grid-area: score;
  }

  .exams-row .btn {
    grid-area: action;
    justify-self: end;
  }
}

.review-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.review-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--white-line);
}

.review-item:last-child {
  border-bottom: none;
  padding-bottom: 0;
}

.review-item-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.review-content {
  margin: 0;
  color: var(--ink);
  line-height: 1.7;
  white-space: pre-wrap;
}

.review-options,
.review-line {
  margin: 0;
  color: var(--ink-2);
  line-height: 1.6;
}

.review-line.is-answer {
  color: var(--accent);
}

.review-line.is-muted {
  color: var(--ink-3);
}
</style>
