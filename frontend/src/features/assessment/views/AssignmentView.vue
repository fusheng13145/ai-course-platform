<template>
  <!-- 沉浸式作业页：独立路由，全屏展示题目要求 + 作答提交 -->
  <div class="task-room">
    <header class="room-head">
      <button class="btn btn-ghost btn-sm" @click="backToCourse">返回</button>
      <h1>{{ detail?.title || '作业' }}</h1>
      <span v-if="detail" class="chip" :class="statusChip">{{ statusLabel }}</span>
    </header>

    <main class="room-body">
      <p v-if="loading" class="hint">正在加载作业…</p>
      <p v-else-if="loadError" class="callout danger">{{ loadError }}</p>

      <template v-else-if="detail">
        <p class="meta-row">
          <span v-if="detail.startDate">开始 {{ fmtDate(detail.startDate) }}</span>
          <span>截止 {{ fmtDate(detail.dueDate) }}</span>
          <span v-if="detail.maxScore != null">满分 {{ detail.maxScore }}</span>
          <span v-if="attemptHint">{{ attemptHint }}</span>
        </p>

        <section v-if="detail.description" class="block">
          <h2>作业说明</h2>
          <p class="body-text">{{ detail.description }}</p>
        </section>

        <section v-if="detail.requirements" class="block">
          <h2>要求</h2>
          <p class="body-text">{{ detail.requirements }}</p>
        </section>

        <section v-if="detail.attachmentUrl" class="block">
          <h2>教师附件</h2>
          <a :href="safeUrl(detail.attachmentUrl)" target="_blank" rel="noopener noreferrer">
            下载附件
          </a>
        </section>

        <!-- 题目化作业：作答态 / 判分结果态 -->
        <section v-if="questions.length" class="block">
          <header class="block-head">
            <h2>题目</h2>
            <span class="meta-inline">
              {{ questions.length }} 题 · 满分 {{ scoreText(paperFullScore) }}
            </span>
            <span v-if="grade" class="chip" :class="grade.autoFinalized ? 'chip-ok' : 'chip-info'">
              {{ grade.autoFinalized ? '已自动判分' : '客观题已判分，简答题待教师批改' }}
            </span>
          </header>

          <p v-if="grade" class="grade-summary">
            客观题得分 <b>{{ scoreText(grade.objectiveScore) }}</b> /
            {{ scoreText(grade.fullScore) }} · 答对 {{ grade.correct }} / {{ grade.objectiveCount }}
          </p>

          <div class="q-layout">
            <ol class="q-list">
              <li
                v-for="(question, index) in questions"
                :id="`q-${question.questionId}`"
                :key="question.questionId"
                class="q-item"
              >
                <div class="q-stem">
                  <span class="chip chip-mute">{{ kindLabel(questionKind(question)) }}</span>
                  <b>{{ index + 1 }}.</b>
                  <span>{{ question.content }}</span>
                  <em class="q-score">{{ scoreText(question.score) }} 分</em>
                </div>

                <!-- 作答态：未提交且可提交 -->
                <template v-if="!grade && canSubmit">
                  <div v-if="questionKind(question) === 'essay'" class="q-options">
                    <textarea
                      v-model="answers[String(question.questionId)]"
                      class="input q-essay"
                      rows="4"
                      maxlength="20000"
                      :aria-label="`第 ${index + 1} 题作答`"
                      placeholder="填写你的作答…"
                      :disabled="submitting"
                    ></textarea>
                  </div>
                  <div v-else-if="questionKind(question) === 'fill'" class="q-options">
                    <input
                      v-model="answers[String(question.questionId)]"
                      class="input q-fill"
                      type="text"
                      :aria-label="`第 ${index + 1} 题答案`"
                      placeholder="填写答案"
                      :disabled="submitting"
                    />
                  </div>
                  <div v-else class="q-options">
                    <button
                      v-for="option in optionList(question)"
                      :key="option.key"
                      type="button"
                      class="q-option"
                      :class="{ 'is-picked': isPicked(question, option.key) }"
                      :aria-pressed="isPicked(question, option.key)"
                      @click="pick(question, option.key)"
                    >
                      <span class="q-option-key">{{ option.key }}</span>
                      <span>{{ option.text }}</span>
                    </button>
                  </div>
                </template>

                <!-- 结果态：已判分 -->
                <template v-else-if="grade">
                  <ul v-if="questionKind(question) !== 'essay'" class="q-options q-options-review">
                    <li
                      v-for="option in optionList(question)"
                      :key="option.key"
                      :class="optionState(question, option.key)"
                    >
                      <span class="q-option-key">{{ option.key }}</span>
                      <span>{{ option.text }}</span>
                    </li>
                  </ul>
                  <p v-else class="q-essay-answer">
                    <span class="label">我的作答：</span
                    >{{ rowOf(question)?.studentAnswer || '未作答' }}
                  </p>

                  <div v-if="rowOf(question)" class="q-result">
                    <span class="q-result-line">
                      我的答案：<b>{{
                        displayAnswer(rowOf(question)?.studentAnswer) || '未作答'
                      }}</b>
                      <template v-if="rowOf(question)?.correctAnswer">
                        · 正确答案：<b>{{ displayAnswer(rowOf(question)?.correctAnswer) }}</b>
                      </template>
                    </span>
                    <span
                      class="q-result-score"
                      :class="
                        rowOf(question)?.subjective
                          ? 'is-wait'
                          : rowOf(question)?.correct
                            ? 'is-ok'
                            : 'is-bad'
                      "
                    >
                      <template v-if="rowOf(question)?.subjective">待教师批改</template>
                      <template v-else>
                        {{ rowOf(question)?.correct ? '✓ 答对' : '✗ 答错' }} ·
                        {{ scoreText(rowOf(question)?.score) }} /
                        {{ scoreText(rowOf(question)?.fullScore) }}
                      </template>
                    </span>
                  </div>
                  <p v-if="rowOf(question)?.explanation" class="q-explanation">
                    解析：{{ rowOf(question)?.explanation }}
                  </p>
                  <p v-if="knowledgePointsOf(question).length" class="q-kp">
                    <span class="label">知识点：</span>
                    <span
                      v-for="name in knowledgePointsOf(question)"
                      :key="name"
                      class="chip chip-mute"
                    >
                      {{ name }}
                    </span>
                    <a
                      class="q-graph-link"
                      :href="graphUrl"
                      target="_blank"
                      rel="noopener noreferrer"
                    >
                      查看知识图谱
                    </a>
                  </p>
                </template>

                <!-- 只读态：不可提交且未判分 -->
                <p v-else class="q-readonly">本题未作答</p>
              </li>
            </ol>
            <aside v-if="!grade && canSubmit" class="q-card" aria-label="答题卡">
              <div class="q-card-head">
                <span>答题卡</span>
                <b>{{ answeredCount }} / {{ questions.length }}</b>
              </div>
              <div class="q-card-grid">
                <button
                  v-for="(question, index) in questions"
                  :key="question.questionId"
                  type="button"
                  class="q-card-dot"
                  :class="{ 'is-done': isAnswered(question) }"
                  :aria-label="`跳到第 ${index + 1} 题`"
                  @click="jumpToQuestion(question)"
                >
                  {{ index + 1 }}
                </button>
              </div>
              <p class="q-card-tip">点击题号跳转</p>
            </aside>
          </div>
        </section>

        <section v-if="submission" class="block">
          <h2>我的提交</h2>
          <p>
            得分：<b>{{ submission.score ?? '—' }}</b>
            <span v-if="submission.maxScore != null">/ {{ submission.maxScore }}</span>
            <span v-if="submission.submittedAt" class="meta-inline">
              · {{ fmtDate(submission.submittedAt) }}
            </span>
          </p>
          <p v-if="submission.content" class="body-text">
            <span class="label">作答：</span>{{ submission.content }}
          </p>
          <p v-if="submission.fileUrls.length" class="body-text">
            <span class="label">附件：</span>
            <a
              v-for="(url, index) in submission.fileUrls"
              :key="url"
              :href="safeUrl(url)"
              target="_blank"
              rel="noopener noreferrer"
              class="file-link"
            >
              附件 {{ index + 1 }}
            </a>
          </p>
          <p v-if="returnReason" class="body-text">
            <span class="label">退回原因：</span>{{ returnReason }}
          </p>
          <p v-if="submission.feedback" class="body-text">
            <span class="label">教师评语：</span>{{ submission.feedback }}
          </p>
        </section>

        <PeerReviewStudentPanel v-if="detail" :task-id="detail.taskId" />

        <section v-if="canSubmit" class="block submit-block">
          <h2>{{ submission ? '重新提交' : '提交作业' }}</h2>
          <label class="field">
            <span>{{ questions.length ? '补充说明（可选）' : '作答内容' }}</span>
            <textarea
              v-model="form.content"
              class="input"
              rows="8"
              maxlength="50000"
              :placeholder="questions.length ? '题目之外的补充说明…' : '填写你的作答内容…'"
              :disabled="submitting"
            ></textarea>
          </label>
          <div class="field">
            <span>附件（可选）</span>
            <FilePicker
              :items="attachmentItems"
              :multiple="true"
              :max-count="10"
              :max-size-mb="50"
              :disabled="uploading || submitting"
              hint="PDF / Word / 图片等，单个 ≤50MB，最多 10 个"
              @change="onFileChange"
              @remove="removeAttachmentItem"
            />
          </div>
          <p v-if="formError" class="form-error">{{ formError }}</p>
        </section>
        <p v-else class="callout">{{ blockedHint }}</p>
      </template>
    </main>

    <footer v-if="detail && canSubmit" class="room-foot">
      <span v-if="hasDraft && !questions.length" class="draft-hint">
        已有草稿，提交前可继续修改
      </span>
      <span v-else-if="questions.length" class="draft-hint">
        {{ autoSaveError || (autoSavedAt ? `已自动保存 ${autoSavedAt}` : '作答会自动保存') }}
      </span>
      <span class="foot-space"></span>
      <button
        v-if="!questions.length"
        class="btn btn-ghost"
        :disabled="submitting || uploading || draftSaving"
        @click="saveDraftNow"
      >
        {{ draftSaving ? '保存中…' : '保存草稿' }}
      </button>
      <button
        class="btn btn-primary"
        :disabled="submitting || uploading || draftSaving"
        @click="submit"
      >
        {{ submitting ? '提交中…' : submission ? '重新提交作业' : '提交作业' }}
      </button>
    </footer>

    <!-- 本页在 Shell 之外，toast 渲染器必须自己挂，否则保存/提交提示看不到 -->
    <Toasts />
  </div>
</template>

<script setup lang="ts">
// 本页在 Shell 之外，样式层同样由 main.ts 规范链承担

import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUi } from '../../../design/composables/ui'
import Toasts from '../../../design/components/Toasts.vue'
import FilePicker from '../../../design/components/FilePicker.vue'
import PeerReviewStudentPanel from '../../course/views/tabs/PeerReviewStudentPanel.vue'
import type { PickedFile } from '../../../design/components/FilePicker.vue'
import { useRoot } from '../../../design/composables/useRoot'
import assessmentStudentApi from '@/features/assessment/api/student'
import submissionApi from '@/features/assessment/api/submission'
import commonApi from '@/shared/api/common'
import taskApi from '@/features/assessment/api/task'
import { unwrap } from '@/shared/utils/response'
import { safeUrl } from '@/shared/utils/safeUrl'
import logger from '@/shared/utils/logger'
import {
  displayAnswer,
  kindLabel,
  questionKind,
  optionList,
  parseKnowledgePoints,
  parseSubmissionData,
  scoreText,
  type AssignmentGradeRow,
  type AssignmentQuestion,
} from '@/shared/utils/assignmentQuestions'

// 本页挂在 Shell 之外，自己挂主题属性，保证全局组件样式生效
const theme = ref<'light' | 'dark'>(localStorage.getItem('theme') === 'dark' ? 'dark' : 'light')
useRoot(theme, 'assignment')

interface AssignmentDetail {
  taskId: number
  title: string
  description: string
  requirements: string
  attachmentUrl: string
  dueDate: string
  startDate: string
  scoreVisibleAt: string
  answerVisibleAt: string
  maxScore: number | null
  maxSubmissions: number | null
  isPublished: boolean
  courseId: number | null
  /** 是否允许逾期提交：缺省允许；false 时截止后前端直接拦住提交 */
  allowLate: boolean
  /** 提交格式要求原文（逗号分隔后缀，TEXT/文本 表示可在线作答） */
  submissionFormat: string
}

interface SubmissionView {
  id: number
  status: string
  score: number | null
  maxScore: number | null
  feedback: string | null
  content: string | null
  fileUrls: string[]
  submittedAt: string | null
  attemptNumber: number | null
  /** 提交记录里的判分明细原文（JSON 文本），用于回看对错与解析 */
  submissionData: string | null
}

const route = useRoute()
const router = useRouter()
const { toast } = useUi()

const taskId = Number(route.params.taskId)
const loading = ref(true)
const loadError = ref('')
const detail = ref<AssignmentDetail | null>(null)
const submission = ref<SubmissionView | null>(null)
const questions = ref<AssignmentQuestion[]>([])
const answers = reactive<Record<string, string>>({})
const form = reactive({ content: '', fileUrls: [] as string[] })
const formError = ref('')
const submitting = ref(false)
const uploading = ref(false)
const draftSaving = ref(false)
/** 是否已有草稿（决定按钮文案与提示） */
const hasDraft = ref(false)
/** 自动保存状态：仅本地提示，不打断作答 */
const autoSavedAt = ref('')
const autoSaveError = ref('')
let autoSaveTimer: ReturnType<typeof setTimeout> | null = null
let lastAutoSaveSignature = ''

const STATUS_LABEL: Record<string, string> = {
  SUBMITTED: '已提交待批改',
  RESUBMITTED: '重新提交待批改',
  GRADED: '已批改',
  RETURNED: '已退回',
}

const statusKey = computed(() => (submission.value?.status || '').toUpperCase())
const statusLabel = computed(() => {
  if (!submission.value) return '待提交'
  return STATUS_LABEL[statusKey.value] || statusKey.value || '已提交'
})
const statusChip = computed(() => {
  if (!submission.value) return 'chip-warn'
  return statusKey.value === 'GRADED' ? 'chip-ok' : 'chip-info'
})

/** 判分明细：只在已正式提交后才有（草稿不判分） */
const grade = computed(() =>
  submission.value ? parseSubmissionData(submission.value.submissionData).grade : null,
)

/** 退回原因：后端写入 submissionData.returnReason，不覆盖教师评语。 */
const returnReason = computed(() => {
  const text = String(submission.value?.submissionData ?? '').trim()
  if (!text) return ''
  try {
    const data = JSON.parse(text) as Record<string, unknown>
    return typeof data.returnReason === 'string' ? data.returnReason : ''
  } catch {
    return ''
  }
})

/** 本卷满分：按题分值累加（题库分值缺失时落 0，与后端同口径） */
const paperFullScore = computed(() =>
  questions.value.reduce((sum, question) => sum + (Number(question.score) || 0), 0),
)

const graphUrl = computed(() =>
  detail.value?.courseId ? `/student/courses/${detail.value.courseId}/graph` : '/student/courses',
)

function rowOf(question: AssignmentQuestion): AssignmentGradeRow | undefined {
  return grade.value?.rows.find((row) => String(row.questionId) === String(question.questionId))
}

function knowledgePointsOf(question: AssignmentQuestion): string[] {
  return parseKnowledgePoints(rowOf(question)?.knowledgePoints ?? question.knowledgePoints)
}

function pickedKeys(question: AssignmentQuestion): string[] {
  return String(answers[String(question.questionId)] || '')
    .split(',')
    .filter(Boolean)
}

function isAnswered(question: AssignmentQuestion): boolean {
  return String(answers[String(question.questionId)] || '').trim().length > 0
}

const answeredCount = computed(
  () => questions.value.filter((question) => isAnswered(question)).length,
)

function jumpToQuestion(question: AssignmentQuestion) {
  document
    .getElementById(`q-${question.questionId}`)
    ?.scrollIntoView({ behavior: 'smooth', block: 'center' })
}

function isPicked(question: AssignmentQuestion, key: string): boolean {
  return pickedKeys(question).includes(key)
}

function pick(question: AssignmentQuestion, key: string) {
  const id = String(question.questionId)
  if (questionKind(question) === 'multiple') {
    const next = new Set(pickedKeys(question))
    if (next.has(key)) next.delete(key)
    else next.add(key)
    answers[id] = [...next].sort().join(',')
    return
  }
  answers[id] = key
}

function optionState(question: AssignmentQuestion, key: string): Record<string, boolean> {
  const row = rowOf(question)
  if (!row || row.subjective) return {}
  const correct = displayAnswer(row.correctAnswer).split(',').includes(key)
  const mine = displayAnswer(row.studentAnswer).split(',').includes(key)
  return { 'is-correct': correct, 'is-wrong-pick': mine && !correct }
}

function usedAttempts(): number {
  return Number(submission.value?.attemptNumber ?? 0) || 0
}

const attemptHint = computed(() => {
  if (!detail.value) return ''
  const used = usedAttempts()
  const max = Number(detail.value.maxSubmissions ?? 0)
  if (max > 0) return `已提交 ${used} / ${max} 次`
  return used > 0 ? `已提交 ${used} 次，可继续重新提交` : ''
})

const isPastDue = computed(() => {
  const text = String(detail.value?.dueDate ?? '')
  if (!text) return false
  const time = new Date(text.replace(' ', 'T')).getTime()
  return Number.isFinite(time) && time < Date.now()
})

const isBeforeStart = computed(() => {
  if (!detail.value?.startDate) return false
  const at = Date.parse(detail.value.startDate)
  return Number.isFinite(at) && Date.now() < at
})

const canSubmit = computed(() => {
  if (!detail.value || !detail.value.isPublished) return false
  if (isBeforeStart.value) return false
  if (isPastDue.value && !detail.value.allowLate) return false
  const max = Number(detail.value.maxSubmissions ?? 0)
  if (Number.isFinite(max) && max > 0 && usedAttempts() >= max) return false
  return true
})

const blockedHint = computed(() => {
  if (isBeforeStart.value) {
    return `作业将于 ${fmtDate(detail.value?.startDate)} 开始，当前不可作答。`
  }
  if (detail.value && isPastDue.value && !detail.value.allowLate) {
    return '已过截止时间，且该作业未开放逾期提交。'
  }
  const max = Number(detail.value?.maxSubmissions ?? 0)
  if (max > 0 && usedAttempts() >= max) return `已达到最大提交次数（${max} 次），无法再次提交。`
  return '该作业当前不可提交；如需补交请联系任课教师。'
})

function fmtDate(value?: string | null): string {
  const text = String(value ?? '')
  return text ? text.replace('T', ' ').slice(0, 16) : '—'
}

function normalizeUrls(value: unknown): string[] {
  if (Array.isArray(value))
    return value.filter((item): item is string => typeof item === 'string' && item.trim() !== '')
  if (typeof value !== 'string' || !value.trim()) return []
  const raw = value.trim()
  try {
    const parsed: unknown = JSON.parse(raw)
    if (Array.isArray(parsed))
      return parsed.filter((item): item is string => typeof item === 'string' && item.trim() !== '')
  } catch {
    /* 历史数据为逗号分隔 URL */
  }
  return raw
    .split(',')
    .map((url) => url.trim())
    .filter(Boolean)
}

function toSubmission(raw: Record<string, unknown> | null): SubmissionView | null {
  if (!raw) return null
  return {
    id: Number(raw.id),
    status: String(raw.status ?? '').toUpperCase(),
    score: raw.score == null ? null : Number(raw.score),
    maxScore: raw.maxScore == null ? null : Number(raw.maxScore),
    feedback: (raw.feedback as string | null) ?? null,
    content: (raw.content as string | null) ?? null,
    fileUrls: normalizeUrls(raw.fileUrls),
    submittedAt: (raw.submittedAt as string | null) ?? null,
    attemptNumber: raw.attemptNumber == null ? null : Number(raw.attemptNumber),
    submissionData: (raw.submissionData as string | null) ?? null,
  }
}

/** 取作业题目；失败一律降级为「纯文本作业」，不阻塞原有提交链路。 */
async function loadQuestions(): Promise<AssignmentQuestion[]> {
  try {
    const rows = unwrap<AssignmentQuestion[]>(await taskApi.getTaskQuestions(taskId))
    return Array.isArray(rows) ? rows : []
  } catch (error) {
    logger.warn('加载作业题目失败，按纯文本作业处理', error)
    return []
  }
}

/** 题目落位：已提交则回填提交记录里的按题作答，未提交则留空重填。 */
function applyQuestions(rows: AssignmentQuestion[]) {
  questions.value = rows
  for (const key of Object.keys(answers)) delete answers[key]
  if (submission.value) {
    const saved = parseSubmissionData(submission.value.submissionData).answers
    for (const [key, value] of Object.entries(saved)) answers[key] = value
  }
}

/** 草稿里的按题作答回填（题目化作业自动保存后继续写）。 */
function applyDraftAnswers(submissionData: string | null) {
  const saved = parseSubmissionData(submissionData).answers
  for (const [key, value] of Object.entries(saved)) answers[key] = value
}

function backToCourse() {
  router.push(
    detail.value?.courseId ? `/student/courses/${detail.value.courseId}/tasks` : '/student/courses',
  )
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const [detailRes, mySubmissions, questionRows] = await Promise.all([
      assessmentStudentApi.getAssignmentDetail(taskId),
      // 草稿不在详情 VO 里兜底时，从「我的提交」里补：草稿不算正式提交，只用于回填内容
      submissionApi.getAllMySubmissions().catch(() => []),
      // 题目与正文同批到位：避免「题目还没到就提交」把题目化作业提交成纯文本
      loadQuestions(),
    ])
    const body = unwrap<{
      assignment?: Record<string, unknown>
      submission?: Record<string, unknown>
    }>(detailRes)
    const assignment = body?.assignment
    if (!assignment) throw new Error('作业不存在或不可访问')
    detail.value = {
      taskId: Number(assignment.id ?? taskId),
      title: String(assignment.title ?? `作业 #${taskId}`),
      description: String(assignment.description ?? ''),
      requirements: String(assignment.requirements ?? ''),
      attachmentUrl: String(assignment.attachmentUrl ?? ''),
      dueDate: String(assignment.dueDate ?? ''),
      startDate: String(assignment.startDate ?? ''),
      scoreVisibleAt: String(assignment.scoreVisibleAt ?? ''),
      answerVisibleAt: String(assignment.answerVisibleAt ?? ''),
      maxScore: assignment.maxScore == null ? null : Number(assignment.maxScore),
      maxSubmissions: assignment.maxSubmissions == null ? null : Number(assignment.maxSubmissions),
      isPublished: assignment.isPublished === true,
      courseId: assignment.courseId == null ? null : Number(assignment.courseId),
      allowLate: assignment.allowLate !== false,
      submissionFormat: String(assignment.submissionFormat ?? ''),
    }
    const formal = toSubmission(body.submission ?? null)
    submission.value = formal && formal.status !== 'DRAFT' ? formal : null
    const draftRow = (mySubmissions as Record<string, unknown>[]).find(
      (row) => Number(row.taskId) === taskId && String(row.status ?? '').toUpperCase() === 'DRAFT',
    )
    const draft = toSubmission(draftRow ?? null)
    // 有正式提交时以正式提交为准；否则回填草稿内容，让学生接着写
    form.content = submission.value?.content ?? draft?.content ?? ''
    const savedFiles = submission.value?.fileUrls ?? draft?.fileUrls ?? []
    form.fileUrls = [...savedFiles]
    hydrateAttachments(savedFiles)
    hasDraft.value = Boolean(draft)
    applyQuestions(questionRows)
    if (!submission.value && draft) {
      applyDraftAnswers(draft.submissionData)
    }
  } catch (reason) {
    logger.error('加载作业详情失败', reason)
    loadError.value = reason instanceof Error ? reason.message : '作业加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

interface AttachmentMeta {
  id: string
  name: string
  size: number
  status: 'uploading' | 'done' | 'error'
  url?: string
  message?: string
}

const attachmentMeta = ref<AttachmentMeta[]>([])
const attachmentItems = computed<PickedFile[]>(() =>
  attachmentMeta.value.map((item) => ({
    id: item.id,
    name: item.name,
    size: item.size,
    status: item.status,
    message: item.message,
  })),
)

function hydrateAttachments(urls: string[]) {
  attachmentMeta.value = urls.map((url, index) => ({
    id: `saved-${index}-${url}`,
    name: decodeURIComponent(url.split('/').pop() || `附件${index + 1}`),
    size: 0,
    status: 'done' as const,
    url,
  }))
}

async function onFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const files = input.files ? Array.from(input.files) : []
  input.value = ''
  if (!files.length) return
  uploading.value = true
  formError.value = ''
  try {
    for (const file of files) {
      const meta: AttachmentMeta = {
        id: `${file.name}-${file.size}-${Date.now()}`,
        name: file.name,
        size: file.size,
        status: 'uploading',
      }
      attachmentMeta.value.push(meta)
      try {
        const data = unwrap<Record<string, string> | string>(await commonApi.uploadFile(file))
        const url = typeof data === 'string' ? data : String(data?.url || data?.fileUrl || '')
        if (url) {
          form.fileUrls.push(url)
          meta.url = url
          meta.status = 'done'
        } else {
          meta.status = 'error'
          meta.message = '服务端未返回文件地址'
        }
      } catch (error) {
        meta.status = 'error'
        meta.message = '上传失败，可移除后重试'
        throw error
      }
    }
  } catch (error) {
    logger.error('附件上传失败', error)
    formError.value = '附件上传失败，请重试（已上传的附件仍保留）'
  } finally {
    uploading.value = false
  }
}

function removeAttachment(url: string) {
  form.fileUrls = form.fileUrls.filter((item) => item !== url)
  attachmentMeta.value = attachmentMeta.value.filter((item) => item.url !== url)
}

function removeAttachmentItem(item: PickedFile) {
  const meta = attachmentMeta.value.find((entry) => entry.id === item.id)
  attachmentMeta.value = attachmentMeta.value.filter((entry) => entry.id !== item.id)
  if (meta?.url) removeAttachment(meta.url)
}

/** 保存草稿：不计入成绩与提交次数，正式提交时服务端复用同一行转正 */
async function saveDraftNow() {
  if (!detail.value || draftSaving.value) return
  const content = form.content.trim()
  const answerPayload = answeredQuestions()
  if (!content && !form.fileUrls.length && !Object.keys(answerPayload).length) {
    formError.value = '草稿也需要填写作答内容或上传附件'
    return
  }
  draftSaving.value = true
  formError.value = ''
  try {
    const payload: { content: string; fileUrls: string[]; answers?: Record<string, string> } = {
      content,
      fileUrls: [...form.fileUrls],
      answers: answerPayload,
    }
    if (!Object.keys(answerPayload).length) delete payload.answers
    await submissionApi.saveDraft(detail.value.taskId, payload)
    hasDraft.value = true
    toast('草稿已保存', 'ok')
  } catch (error) {
    logger.error('保存草稿失败', error)
    formError.value = '草稿保存失败，请稍后重试'
  } finally {
    draftSaving.value = false
  }
}

function scheduleAutoSave() {
  if (autoSaveTimer) clearTimeout(autoSaveTimer)
  autoSaveTimer = setTimeout(() => {
    void autoSaveDraft()
  }, 4000)
}

async function autoSaveDraft() {
  if (
    !detail.value ||
    submission.value ||
    draftSaving.value ||
    submitting.value ||
    isBeforeStart.value
  )
    return
  const content = form.content.trim()
  const answerPayload = answeredQuestions()
  if (!content && !form.fileUrls.length && !Object.keys(answerPayload).length) return
  const signature = JSON.stringify({ content, fileUrls: form.fileUrls, answers: answerPayload })
  if (signature === lastAutoSaveSignature) return
  draftSaving.value = true
  try {
    const payload: { content: string; fileUrls: string[]; answers?: Record<string, string> } = {
      content,
      fileUrls: [...form.fileUrls],
      answers: answerPayload,
    }
    if (!Object.keys(answerPayload).length) delete payload.answers
    await submissionApi.saveDraft(detail.value.taskId, payload)
    lastAutoSaveSignature = signature
    hasDraft.value = true
    autoSaveError.value = ''
    autoSavedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
  } catch (error) {
    logger.warn('自动保存草稿失败', error)
    autoSaveError.value = '自动保存失败，请手动保存'
  } finally {
    draftSaving.value = false
  }
}

watch([() => form.content, () => form.fileUrls, answers], () => scheduleAutoSave(), { deep: true })

onBeforeUnmount(() => {
  if (autoSaveTimer) clearTimeout(autoSaveTimer)
})

/** 题目化作业的按题作答：只提交已作答的题，空题不占位。 */
function answeredQuestions(): Record<string, string> {
  const payload: Record<string, string> = {}
  for (const question of questions.value) {
    const key = String(question.questionId)
    const value = String(answers[key] ?? '').trim()
    if (value) payload[key] = value
  }
  return payload
}

/**
 * 与后端 SubmissionWriteComponent#assertSubmissionFormat 同口径：
 * 逗号/顿号/空格分隔的允许形式，TEXT 或「文本」表示允许在线文本，其余按附件后缀匹配。
 * 前端先拦一次，避免学生填完才被 400 打回。
 */
function formatMismatch(format: string, content: string, urls: string[]): string {
  if (!String(format ?? '').trim()) return ''
  const tokens = String(format)
    .split(/[,，、/;；\s]+/)
    .map((token) => token.trim().toUpperCase().replace(/^\./, ''))
    .filter(Boolean)
  if (!tokens.length) return ''
  const allowsText = tokens.includes('TEXT') || tokens.includes('文本')
  if (allowsText && content) return ''
  const matched = urls.some((url) => {
    const path = String(url).split('?')[0].split('#')[0]
    const name = path.substring(path.lastIndexOf('/') + 1)
    const dot = name.lastIndexOf('.')
    return dot >= 0 && tokens.includes(name.substring(dot + 1).toUpperCase())
  })
  if (matched) return ''
  return `提交格式不符合要求：允许 ${tokens.join(' / ')}${allowsText ? '（可直接在线文本作答）' : ''}`
}

async function submit() {
  if (!detail.value || submitting.value) return
  const content = form.content.trim()
  const fileUrls = [...form.fileUrls]
  const questionAnswers = questions.value.length ? answeredQuestions() : null
  if (!content && !fileUrls.length && !Object.keys(questionAnswers ?? {}).length) {
    formError.value = questions.value.length ? '请至少作答一题' : '请填写作答内容或上传附件'
    return
  }
  if (isBeforeStart.value) {
    formError.value = blockedHint.value
    return
  }
  if (isPastDue.value && !detail.value.allowLate) {
    formError.value = '已过截止时间，且该作业未开放逾期提交。'
    return
  }
  // 题目化作业按题作答，不走文本/附件格式约束
  const formatError = questionAnswers
    ? ''
    : formatMismatch(detail.value.submissionFormat, content, fileUrls)
  if (formatError) {
    formError.value = formatError
    return
  }
  const isResubmission = Boolean(submission.value)
  submitting.value = true
  formError.value = ''
  try {
    // 纯文本作业保持原契约 { content, fileUrls }；题目化作业才带 answers
    const payload: Record<string, unknown> = { content, fileUrls }
    if (questionAnswers) payload.answers = questionAnswers
    await submissionApi.submitTask(detail.value.taskId, payload)
    toast(
      questions.value.length
        ? '已提交，客观题判分结果见题目区'
        : isResubmission
          ? '已重新提交，等待教师批改'
          : '提交成功，等待教师批改',
      'ok',
    )
    // 重新拉取，拿到新的 attemptNumber / 状态 / 判分明细
    await load()
    form.fileUrls = []
    form.content = ''
  } catch (error) {
    logger.error('作业提交失败', error)
    formError.value = '提交失败，请稍后重试（已保留填写内容）'
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.task-room {
  min-height: 100vh;
  background: var(--bg);
  display: flex;
  flex-direction: column;
}
.room-head {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 24px;
  border-bottom: 1px solid var(--line);
  background: var(--surface);
}
.room-head h1 {
  flex: 1;
  margin: 0;
  font-size: 16px;
  font-weight: 600;
}
.room-body {
  width: min(880px, 100%);
  margin: 0 auto;
  padding: 20px 24px 40px;
  flex: 1;
}
.meta-row {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  color: var(--ink-3);
  font-size: var(--fs-compact);
  margin: 0 0 16px;
}
.block {
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  padding: 18px 20px;
  margin-bottom: 14px;
}
.block h2 {
  margin: 0 0 10px;
  font-size: 14px;
  font-weight: 600;
}
.block-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.block-head h2 {
  margin: 0;
}
.body-text {
  margin: 6px 0;
  line-height: 1.75;
  white-space: pre-wrap;
}
.label {
  color: var(--ink-3);
}
.meta-inline {
  color: var(--ink-3);
  font-size: var(--fs-compact);
  margin-left: 8px;
}
.block-head .meta-inline {
  margin-left: 0;
}
.file-link {
  margin-right: 12px;
}
.field {
  display: block;
  margin-bottom: 12px;
}
.field > span {
  display: block;
  margin-bottom: 6px;
  font-size: var(--fs-ui);
  color: var(--ink-2);
}
.field .input {
  width: 100%;
}
.form-error {
  color: var(--danger);
  font-size: var(--fs-ui);
}
.room-foot {
  position: sticky;
  bottom: 0;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 24px;
  border-top: 1px solid var(--line);
  background: var(--surface);
}
.foot-space {
  flex: 1;
}
.draft-hint {
  color: var(--ink-3);
  font-size: var(--fs-compact);
}

/* ---- 题目区 ---- */
.grade-summary {
  margin: 0 0 12px;
  color: var(--ink-2);
  font-size: var(--fs-ui);
}
.grade-summary b {
  color: var(--ink);
  font-family: var(--font-mono);
}
.q-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 168px;
  gap: 20px;
  align-items: start;
}
.q-list {
  display: grid;
  gap: 16px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.q-card {
  position: sticky;
  top: 84px;
  padding: 14px;
  border: 1px solid var(--line-soft);
  border-radius: var(--r-card);
  background: var(--surface);
}
.q-card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 10px;
  font-size: 13px;
  color: var(--ink-2);
}
.q-card-head b {
  color: var(--ink);
  font-size: 13px;
}
.q-card-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 6px;
}
.q-card-dot {
  height: 28px;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  color: var(--ink-2);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}
.q-card-dot.is-done {
  border-color: var(--accent);
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: 600;
}
.q-card-tip {
  margin: 10px 0 0;
  color: var(--ink-3);
  font-size: 12px;
}
@media (max-width: 880px) {
  .q-layout {
    grid-template-columns: minmax(0, 1fr);
  }
  .q-card {
    position: static;
    order: -1;
  }
  .q-card-grid {
    grid-template-columns: repeat(8, minmax(0, 1fr));
  }
}
.q-item + .q-item {
  padding-top: 16px;
  border-top: 1px solid var(--line-soft);
}
.q-stem {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px;
  color: var(--ink);
  font-size: 14px;
  line-height: 1.7;
}
.q-score {
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: var(--fs-compact);
  font-style: normal;
}
.q-options {
  display: grid;
  gap: 6px;
  margin: 8px 0 0;
}
.q-options-review {
  padding: 0;
  list-style: none;
}
.q-option,
.q-options-review li {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 7px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  color: var(--ink-2);
  font: inherit;
  font-size: var(--fs-ui);
  line-height: 1.6;
  text-align: left;
}
.q-option {
  cursor: pointer;
}
.q-option:hover {
  border-color: var(--accent);
}
.q-option.is-picked {
  border-color: var(--accent);
  background: var(--accent-soft);
  color: var(--ink);
}
.q-options-review li.is-correct {
  border-color: var(--ok);
  background: var(--ok-soft);
}
.q-options-review li.is-wrong-pick {
  border-color: var(--danger);
  background: var(--surface-2);
}
.q-option-key {
  display: inline-grid;
  place-items: center;
  min-width: 20px;
  height: 20px;
  flex: none;
  border: 1px solid var(--line);
  border-radius: var(--r-circle);
  color: var(--ink-2);
  font-family: var(--font-mono);
  font-size: var(--fs-compact);
}
.q-fill {
  max-width: 420px;
}
.q-essay {
  width: 100%;
  line-height: 1.7;
}
.q-essay-answer {
  margin: 8px 0 0;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface-2);
  color: var(--ink-2);
  font-size: var(--fs-ui);
  line-height: 1.7;
  white-space: pre-wrap;
}
.q-result {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-top: 8px;
  font-size: var(--fs-ui);
}
.q-result-line b {
  color: var(--ink);
}
.q-result-score {
  font-family: var(--font-mono);
}
.q-result-score.is-ok {
  color: var(--ok);
}
.q-result-score.is-bad {
  color: var(--danger);
}
.q-result-score.is-wait {
  color: var(--ink-3);
}
.q-explanation {
  margin: 6px 0 0;
  color: var(--ink-3);
  font-size: var(--fs-ui);
  line-height: 1.7;
}
.q-kp {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin: 8px 0 0;
  font-size: var(--fs-compact);
}
.q-graph-link {
  margin-left: auto;
  font-size: var(--fs-compact);
}
.q-readonly {
  margin: 8px 0 0;
  color: var(--ink-3);
  font-size: var(--fs-ui);
}
</style>
