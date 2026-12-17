<template>
  <!-- 学生视图：本人课程成绩（GET /student/grades，按 courseId 过滤） -->
  <div v-if="isStudent" class="student-grades">
    <div class="course-tab-bar">
      <div>
        <h2>
          我的成绩 <span class="chip chip-mute">{{ gradeItems.length }} 项</span>
        </h2>
      </div>
      <div class="course-tab-actions">
        <button
          class="btn btn-ghost"
          :aria-label="`成绩项排序：${gradeOrderLabel(timeOrder)}，点击切换`"
          @click="timeOrder = toggleGradeOrder(timeOrder)"
        >
          {{ gradeOrderLabel(timeOrder) }}
        </button>
        <button
          class="icon-btn"
          :disabled="loading"
          title="刷新"
          aria-label="刷新"
          @click="loadStudentGrades"
        >
          <Icon name="refresh" />
        </button>
      </div>
    </div>

    <div v-if="loadError" class="callout danger">
      <span>加载失败</span>
      <p>{{ loadError }}</p>
      <button class="btn btn-sm" @click="loadStudentGrades">重试</button>
    </div>

    <div v-if="loading" class="empty-state compact"><b>正在加载成绩…</b></div>
    <div v-else-if="loadError" class="empty-state compact">
      <b>成绩数据未能加载</b>
    </div>
    <!--
      课程条目缺失 ≠ 暂无成绩：后端 getGrades 吞异常后会返回 { courses: [] }，
      因此响应里找不到本课程时只能判定为「未能获取」，不能冒充空态。
    -->
    <div v-else-if="!gradeCourse" class="empty-state compact">
      <span class="e-ico"><Icon name="award" /></span>
      <b>成绩数据未能获取（可能暂不可用）</b>
      <button class="btn btn-sm" @click="loadStudentGrades">重试</button>
    </div>
    <div v-else-if="!gradeItems.length" class="empty-state compact">
      <span class="e-ico"><Icon name="award" /></span>
      <b>本课程暂无成绩记录</b>
    </div>
    <template v-else>
      <div class="grades-layout">
        <section class="card grade-summary">
          <h2>{{ gradeCourse.courseName || '本课程' }}</h2>
          <div class="grade-total">
            <b>{{ finalScoreText }}</b
            ><span v-if="hasFinalScore">/ 100</span>
          </div>
        </section>
        <section class="card">
          <h2>成绩口径</h2>
          <p class="side-body">
            作业分来自教师批阅；考试得分按得分率折算到卷面分，满分即卷面总分。
          </p>
          <ul class="side-list">
            <li>成绩以教师提交批阅为准</li>
            <li>AI 建议分不直接写入成绩</li>
            <li>评语为教师批阅时填写的内容</li>
          </ul>
        </section>
      </div>

      <section v-if="finalGrade" class="card table-card" style="margin-top: 16px">
        <header class="card-head">
          <div>
            <h2>总评构成</h2>
          </div>
          <span class="chip chip-info">按成绩方案加权</span>
        </header>
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>维度</th>
                <th class="w-140">权重</th>
                <th class="w-140">得分</th>
                <th class="w-140">贡献分</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="component in finalGradeComponents" :key="component.key">
                <td>
                  <b class="t-title">{{ component.name || component.key }}</b>
                </td>
                <td>{{ component.weight }}%</td>
                <td>
                  <span v-if="component.score == null" class="chip chip-mute">未评分</span>
                  <span v-else>{{ component.score }}</span>
                </td>
                <td>{{ component.contribution }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <footer class="card-foot">
          <span>方案总评</span>
          <b>{{ finalGrade.finalScore }}</b>
        </footer>
        <div v-if="finalGradeWarnings.length" class="callout">
          <span>口径提示</span>
          <p>{{ finalGradeWarnings.join('；') }}</p>
        </div>
      </section>

      <section class="card table-card" style="margin-top: 16px">
        <header class="card-head">
          <div>
            <h2>成绩项</h2>
          </div>
          <span v-if="feedbackNotice" class="chip chip-warn">{{ feedbackNotice }}</span>
        </header>
        <div v-if="gradeItems.length" class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>成绩项</th>
                <th class="w-140">类型</th>
                <th class="w-140">得分</th>
                <th class="w-140">满分</th>
                <th class="w-140">状态</th>
                <th class="w-220">提交时间</th>
                <th>教师评语</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in sortedGradeItems" :key="item.key">
                <td>
                  <b class="t-title">{{ item.title }}</b>
                </td>
                <td>
                  <span class="chip chip-info">{{ item.kind }}</span>
                </td>
                <td>{{ scoreText(item) }}</td>
                <td>{{ fullScoreText(item.maxScore ?? item.totalScore) }}</td>
                <td>
                  <span class="chip" :class="item.chip">{{ item.statusLabel }}</span>
                </td>
                <td>{{ fmtTime(item.submittedAt) }}</td>
                <td class="t-comment">{{ item.feedback || '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>
  </div>

  <!-- 教师 / 管理员：原为硬编码演示视图（batch 24 死示例层清算时整段删除）。
       教师课程空间没有「成绩」页签（批阅走 grading），管理员该页签走只读视图，
       所以这里只留一句明确说明，不再画示例均分、示例表格与示例绩点环。 -->
  <div v-else class="card empty-state">
    <span class="e-ico"><Icon name="award" /></span>
    <b>该角色暂无此页签</b>
  </div>
  <CapabilityPanel
    title="成绩快照与申诉"
    :course-id="props.courseId || null"
    :action-ids="['grade-my-snapshot', 'appeal-create']"
  />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, ref, watch } from 'vue'
import Icon from '../../../../design/components/Icon.vue'
import type { Role } from '../../../../app/navigation/nav'
import assessmentStudentApi from '@/features/assessment/api/student'
import submissionApi from '@/features/assessment/api/submission'
import gradeApi from '@/features/assessment/api/grade'
import { unwrap } from '@/shared/utils/response'
import {
  gradeOrderLabel,
  sortGradeItems,
  toggleGradeOrder,
  type GradeTimeOrder,
} from '@/shared/utils/gradeOrder'
import logger from '@/shared/utils/logger'

const props = withDefaults(defineProps<{ role: Role; courseId?: number }>(), { courseId: 0 })

const isStudent = computed(() => props.role === 'student')

/* ==================== 演示视图（教师 / 管理员） ==================== */

/* ==================== 学生成绩（真实接口） ==================== */

interface GradeAssignment {
  submissionId?: number | null
  taskId?: number | null
  title?: string
  score?: number | null
  maxScore?: number | null
  status?: string
  submittedAt?: string | null
}

interface GradeExam {
  sessionId?: number | null
  title?: string
  score?: number | null
  totalScore?: number | null
  status?: string
  submittedAt?: string | null
}

/** GET /student/grades 的 courses[] 项（StudentDashboardComponent#getGrades） */
interface GradeCoursePayload {
  courseId: number | string
  courseName?: string
  finalScore?: number | null
  progress?: number | null
  assignments?: GradeAssignment[]
  exams?: GradeExam[]
}

interface GradeItem {
  key: string
  title: string
  kind: '作业' | '考试'
  /** 作业为实际得分，考试为得分率（后端 exam.score = ExamSession.percentage） */
  score: number | null
  /** 作业满分（后端 task.maxScore） */
  maxScore: number | null
  /** 考试卷面分（后端 examPaper.totalScore）；考试行没有满分，作业行没有卷面分 */
  totalScore: number | null
  percent: boolean
  status: string
  statusLabel: string
  chip: string
  submittedAt: string
  feedback: string
}

/** 成绩方案构成项（GET /grade/final/me/{courseId} 的 components[] 项） */
interface FinalGradeComponent {
  key?: string
  name?: string
  weight?: number
  score?: number | null
  contribution?: number
  graded?: boolean
}

/** 方案总评（GET /grade/final/me/{courseId}） */
interface FinalGradePayload {
  components?: FinalGradeComponent[] | null
  finalScore?: number | null
  warnings?: string[] | null
}

const STATUS_LABEL: Record<string, string> = {
  SUBMITTED: '已提交',
  GRADED: '已批改',
  RETURNED: '已退回',
  STARTED: '进行中',
  PENDING: '待批改',
}
const STATUS_CHIP: Record<string, string> = {
  SUBMITTED: 'chip-info',
  GRADED: 'chip-ok',
  RETURNED: 'chip-danger',
  STARTED: 'chip-warn',
  PENDING: 'chip-warn',
}

function attemptTime(row: GradeAssignment): number {
  if (!row.submittedAt) return Number.NEGATIVE_INFINITY
  const time = new Date(String(row.submittedAt).replace(' ', 'T')).getTime()
  return Number.isFinite(time) ? time : Number.NEGATIVE_INFINITY
}

/**
 * 同一 taskId 重新提交会插入新行，/student/grades 会返回全部提交。
 * 成绩页按 taskId 分组只保留最新一次尝试，避免同一作业出现重复成绩行。
 */
function latestAttemptPerTask(rows: GradeAssignment[]): GradeAssignment[] {
  const latest = new Map<string, GradeAssignment>()
  const order: string[] = []
  for (const row of rows) {
    const key = String(row.taskId ?? `submission-${row.submissionId ?? order.length}`)
    const current = latest.get(key)
    if (!current) {
      latest.set(key, row)
      order.push(key)
      continue
    }
    const timeDelta = attemptTime(row) - attemptTime(current)
    const idDelta = Number(row.submissionId ?? 0) - Number(current.submissionId ?? 0)
    if (timeDelta > 0 || (timeDelta === 0 && idDelta > 0)) latest.set(key, row)
  }
  return order.map((key) => latest.get(key) as GradeAssignment)
}

const loading = ref(false)
const loadError = ref('')
const gradeCourse = ref<GradeCoursePayload | null>(null)
/** submissionId → 教师评语；/student/grades 不下发评语，按我的提交补齐 */
const feedbackBySubmission = ref<Record<string, string>>({})
const feedbackNotice = ref('')
/** 成绩方案口径的总评构成（与选课记录口径的总评分开展示） */
const finalGrade = ref<FinalGradePayload | null>(null)
const finalGradeComponents = computed<FinalGradeComponent[]>(() =>
  Array.isArray(finalGrade.value?.components)
    ? (finalGrade.value?.components as FinalGradeComponent[])
    : [],
)
const finalGradeWarnings = computed<string[]>(() =>
  Array.isArray(finalGrade.value?.warnings) ? (finalGrade.value?.warnings as string[]) : [],
)

const finalScoreText = computed(() => {
  const value = gradeCourse.value?.finalScore
  return value == null ? '待出分' : String(value)
})
const hasFinalScore = computed(() => gradeCourse.value?.finalScore != null)

/** 成绩项按提交时间排序的方向：默认最新在前，用户可切换 */
const timeOrder = ref<GradeTimeOrder>('desc')

const gradeItems = computed<GradeItem[]>(() => {
  const course = gradeCourse.value
  if (!course) return []
  const items: GradeItem[] = []
  for (const row of latestAttemptPerTask(course.assignments || [])) {
    const status = String(row.status || '').toUpperCase()
    items.push({
      key: `a-${row.taskId ?? row.submissionId}`,
      title: row.title || '作业',
      kind: '作业',
      score: row.score == null ? null : Number(row.score),
      maxScore: row.maxScore == null ? null : Number(row.maxScore),
      totalScore: null,
      percent: false,
      status,
      statusLabel: STATUS_LABEL[status] || status || '—',
      chip: STATUS_CHIP[status] || 'chip-mute',
      submittedAt: row.submittedAt || '',
      feedback: feedbackBySubmission.value[String(row.submissionId ?? '')] || '',
    })
  }
  for (const row of course.exams || []) {
    const status = String(row.status || '').toUpperCase()
    items.push({
      key: `e-${row.sessionId ?? row.title}`,
      title: row.title || '考试',
      kind: '考试',
      score: row.score == null ? null : Number(row.score),
      maxScore: null,
      totalScore: row.totalScore == null ? null : Number(row.totalScore),
      percent: true,
      status,
      statusLabel: STATUS_LABEL[status] || status || '—',
      chip: STATUS_CHIP[status] || 'chip-mute',
      submittedAt: row.submittedAt || '',
      feedback: '',
    })
  }
  return items
})

/** 按提交时间排序后的成绩项（正/倒序由 timeOrder 控制） */
const sortedGradeItems = computed(() => sortGradeItems(gradeItems.value, timeOrder.value))

function fmtTime(value?: string): string {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

function fullScoreText(value: number | null): string {
  return value == null ? '—' : String(value)
}

function trimNumber(value: number): string {
  const rounded = Math.round(value * 10) / 10
  return Number.isInteger(rounded) ? String(rounded) : rounded.toFixed(1)
}

/**
 * 得分：作业直接是批阅分数；考试后端只给百分制得分率，按「得分率 × 卷面分」换算成卷面得分。
 * 缺卷面分时无法换算，给「—」而不拿百分比冒充分数。
 */
function scoreText(item: GradeItem): string {
  if (item.score == null) return '—'
  if (!item.percent) return trimNumber(item.score)
  if (item.totalScore == null) return '—'
  return trimNumber((item.score * item.totalScore) / 100)
}

async function loadFeedback() {
  feedbackNotice.value = ''
  try {
    const rows = (await submissionApi.getAllMySubmissions()) as Record<string, unknown>[]
    const map: Record<string, string> = {}
    for (const row of Array.isArray(rows) ? rows : []) {
      const id = String(row.id ?? '')
      const feedback = String(row.feedback ?? '').trim()
      if (id && feedback) map[id] = feedback
    }
    feedbackBySubmission.value = map
  } catch (error) {
    // 评语是增量信息：失败不冒充「无评语」，显式标注
    logger.error('加载教师评语失败', error)
    feedbackBySubmission.value = {}
    feedbackNotice.value = '教师评语未能加载'
  }
}

async function loadStudentGrades() {
  if (!props.courseId) {
    gradeCourse.value = null
    finalGrade.value = null
    return
  }
  loading.value = true
  loadError.value = ''
  feedbackNotice.value = ''
  feedbackBySubmission.value = {}
  try {
    const body = unwrap(await assessmentStudentApi.getGrades()) as {
      courses?: GradeCoursePayload[]
    } | null
    const courses = Array.isArray(body?.courses) ? (body?.courses as GradeCoursePayload[]) : []
    gradeCourse.value =
      courses.find((item) => String(item.courseId) === String(props.courseId)) ?? null
  } catch (error) {
    logger.error('加载学生成绩失败', error)
    gradeCourse.value = null
    loadError.value = '成绩数据加载失败，请检查网络后重试'
  } finally {
    loading.value = false
  }
  if (gradeCourse.value) void loadFeedback()
  void loadFinalGrade()
}

/**
 * 方案总评构成（GET /grade/final/me/{courseId}）。
 *
 * <p>与页面上的「总评」是两套口径：后者来自选课记录 course_enrollments.final_score，
 * 前者是成绩方案按维度加权的结果。这里分开呈现，避免学生把两者当成同一个数。</p>
 */
async function loadFinalGrade() {
  finalGrade.value = null
  if (!props.courseId) return
  try {
    const body = unwrap(await gradeApi.getMyFinalGrade(props.courseId)) as FinalGradePayload | null
    finalGrade.value = body ?? null
  } catch (error) {
    // 构成缺失不该盖住成绩明细：静默降级为「不展示该卡片」，不打断主流程。
    logger.error('加载总评构成失败', error)
    finalGrade.value = null
  }
}

watch(
  () => [props.courseId, isStudent.value] as const,
  () => {
    if (isStudent.value) void loadStudentGrades()
  },
  { immediate: true },
)
</script>

<style scoped>
.student-grades {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.t-title {
  display: block;
  max-width: 300px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 550;
}
.t-comment {
  max-width: 280px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--ink-2);
}
.callout.danger {
  border-left-color: var(--danger);
}
.callout.danger > span {
  color: var(--danger);
}
</style>
