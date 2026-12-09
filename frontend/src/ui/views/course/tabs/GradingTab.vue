<template>
  <div>
    <div class="stat-grid kpi-grid">
      <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" :role="role" />
    </div>

    <section class="card queue-panel">
      <header class="card-head">
        <div>
          <h2>待批阅队列</h2>
        </div>
        <div class="head-actions">
          <button
            v-if="selectedTaskId"
            class="btn btn-sm btn-ghost"
            :disabled="archiveLoading"
            @click="downloadAllAttachments"
          >
            {{ archiveLoading ? '打包中…' : '打包下载附件' }}
          </button>
          <select
            v-if="tasks.length"
            class="input task-select"
            :value="selectedTaskId ?? ''"
            aria-label="选择作业"
            @change="onTaskChange(($event.target as HTMLSelectElement).value)"
          >
            <option v-for="task in tasks" :key="task.id" :value="task.id">
              {{ task.title || `作业 #${task.id}` }}
            </option>
          </select>
        </div>
      </header>

      <div class="tabs grade-filter" role="tablist" aria-label="提交状态筛选">
        <button
          v-for="option in filters"
          :key="option.value"
          :class="{ 'is-active': statusFilter === option.value }"
          @click="statusFilter = option.value"
        >
          {{ option.label }}
        </button>
      </div>

      <div
        v-if="filteredSubmissions.length"
        class="grade-list"
        @keydown.down.prevent="moveSelection(1)"
        @keydown.up.prevent="moveSelection(-1)"
      >
        <button
          v-for="row in filteredSubmissions"
          :key="row.id"
          class="grade-row"
          :class="{
            'is-active': selected?.id === row.id,
            'is-batch-selected': isBatchSelected(row.id),
          }"
          :aria-current="selected?.id === row.id ? 'true' : undefined"
          @click="onRowClick(row)"
        >
          <span v-if="batchReturnMode" class="batch-check" aria-hidden="true">
            {{ isBatchSelected(row.id) ? '✓' : '' }}
          </span>
          <span class="grade-avatar">{{ initial(row) }}</span>
          <span class="grade-main">
            <b>{{ studentName(row) }}</b>
            <small>{{ selectedTask?.title || '作业' }} · {{ formatDate(row.submittedAt) }}</small>
          </span>
          <span class="grade-ai">{{ aiScore(row) }}</span>
          <span class="chip" :class="statusChip(row).cls">{{ statusChip(row).text }}</span>
        </button>
      </div>
      <div v-else class="empty-state compact">
        <span class="e-ico"><Icon name="check" /></span>
        <b>{{
          loading ? '正在加载提交…' : tasks.length ? '当前筛选下没有提交' : '该课程还没有作业'
        }}</b>
        <p>
          {{
            tasks.length ? '切换筛选或稍后刷新。' : '旧版的作业管理仍可创建任务；新版后续批次接入。'
          }}
        </p>
      </div>

      <footer class="card-foot">
        <span>{{ submissions.length }} 份提交 · {{ pendingCount }} 待批阅</span>
        <template v-if="batchReturnMode">
          <span class="queue-hint">已选 {{ batchReturnIds.length }} 份</span>
          <button class="text-btn" @click="exitBatchReturn">取消</button>
          <button class="text-btn danger-text" @click="openBatchReturn">确认退回</button>
        </template>
        <template v-else>
          <span class="queue-hint">↑ ↓ 切换 · Enter 打开</span>
          <button v-if="selectedTaskId" class="text-btn" @click="openUnsubmitted">
            未提交名单
          </button>
          <button v-if="selectedTaskId && pendingCount" class="text-btn" @click="enterBatchReturn">
            批量退回
          </button>
          <button class="text-btn" @click="reload">刷新</button>
        </template>
      </footer>
    </section>

    <Modal
      :open="gradeModal.visible"
      :title="selected ? studentName(selected) : '批阅'"
      width="min(920px, 92vw)"
      body-flush
      mobile-full
      @update:open="onDialogToggle"
    >
      <template #head>
        <div v-if="selected" class="dialog-head">
          <span class="dialog-avatar">{{ initial(selected) }}</span>
          <div class="dialog-title">
            <b>{{ studentName(selected) }}</b>
            <small>
              {{ selectedTask?.title || '作业' }} · 第 {{ selected.attemptNumber ?? 1 }} 次提交 ·
              {{ formatDate(selected.submittedAt) }}
            </small>
          </div>
          <span class="chip" :class="statusChip(selected).cls">{{
            statusChip(selected).text
          }}</span>
        </div>
        <h2 v-else>批阅</h2>
      </template>

      <div v-if="selected" class="grade-dialog">
        <div class="grade-dialog-col grade-answer">
          <section class="dialog-section">
            <h3>作答内容</h3>
            <dl class="answer-meta">
              <div>
                <dt>字数</dt>
                <dd>{{ contentLength }}</dd>
              </div>
              <div>
                <dt>是否逾期</dt>
                <dd>{{ selected.isLate ? '逾期提交' : '按时提交' }}</dd>
              </div>
              <div>
                <dt>本作业已交</dt>
                <dd>{{ submissions.length }} 份</dd>
              </div>
              <div>
                <dt>查重</dt>
                <dd v-if="plagiarism.loading">检测中…</dd>
                <dd
                  v-else-if="plagiarism.percent !== null"
                  :class="{ 'text-warn': plagiarism.percent >= 40 }"
                >
                  {{ plagiarism.percent }}%
                </dd>
                <dd v-else class="cell-sub">未检测</dd>
              </div>
            </dl>
            <pre v-if="selected.content" class="answer-text">{{ selected.content }}</pre>
            <p v-else class="cell-sub">学生未填写文字作答。</p>
          </section>

          <!-- 题目化作业：逐题对照题面与学生作答 -->
          <section v-if="gradeRows.length" class="dialog-section">
            <h3>逐题作答</h3>
            <ol class="grade-questions">
              <li v-for="(row, index) in gradeRows" :key="row.questionId" class="grade-question">
                <div class="grade-q-stem">
                  <span class="chip chip-mute">{{ kindLabel(kindOfRow(row)) }}</span>
                  <b>{{ index + 1 }}.</b>
                  <span>{{
                    gradeQuestionOf(row.questionId)?.content || `题目 #${row.questionId}`
                  }}</span>
                  <em class="grade-q-score">
                    {{ scoreText(row.score) }} / {{ scoreText(row.fullScore) }}
                  </em>
                </div>
                <p class="grade-q-answer">
                  <span class="grade-q-label">作答</span>
                  {{ displayAnswer(row.studentAnswer) || '未作答' }}
                </p>
                <p class="grade-q-flag">
                  <template v-if="row.subjective">简答题 · 待你评分</template>
                  <template v-else-if="row.graded">
                    {{ row.correct ? '客观题 · 判对' : '客观题 · 判错' }}
                    <template v-if="row.correctAnswer">
                      · 正确答案 {{ displayAnswer(row.correctAnswer) }}
                    </template>
                  </template>
                </p>
                <div v-if="row.subjective" class="grade-q-input">
                  <label :for="`grade-score-${row.questionId}`">本题得分</label>
                  <input
                    :id="`grade-score-${row.questionId}`"
                    v-model="gradeModal.form.questionScores[String(row.questionId)]"
                    class="input"
                    type="number"
                    min="0"
                    :max="Number(row.fullScore ?? 0)"
                    step="0.5"
                    @input="recalcScoreFromQuestions"
                  />
                  <span>/ {{ scoreText(row.fullScore) }}</span>
                </div>
              </li>
            </ol>
          </section>

          <section v-if="attachments(selected).length" class="dialog-section">
            <h3>附件</h3>
            <ul class="answer-files">
              <li v-for="file in attachments(selected)" :key="file">
                <a :href="file" target="_blank" rel="noopener">{{ fileName(file) }}</a>
              </li>
            </ul>
          </section>

          <section class="dialog-section">
            <h3>查重</h3>
            <div class="dialog-actions">
              <button
                class="btn btn-secondary"
                :disabled="plagiarism.loading || plagiarism.checking"
                @click="runPlagiarismCheck"
              >
                {{ plagiarism.checking ? '查重检测中…' : '查重检测' }}
              </button>
              <button
                v-if="plagiarism.result"
                class="text-btn"
                @click="plagiarism.detailOpen = !plagiarism.detailOpen"
              >
                {{ plagiarism.detailOpen ? '收起明细' : '查看明细' }}
              </button>
            </div>
            <div v-if="plagiarism.detailOpen && plagiarism.result" class="plagiarism-detail">
              <p class="detail-summary">
                {{
                  plagiarism.result.resultSummary ||
                  `最高相似度 ${plagiarism.percent ?? '—'}%，高相似匹配 ${plagiarism.result.highSimilarityCount ?? 0} 处`
                }}
              </p>
              <ul v-if="plagiarism.matches.length" class="match-list">
                <li v-for="(match, index) in plagiarism.matches" :key="index" class="match-item">
                  <div class="match-head">
                    <b
                      >与提交 #{{ match.matchedSubmissionId ?? '—' }} 相似
                      {{ formatPercent(match.similarity) }}</b
                    >
                    <span class="chip chip-mute">{{ match.matchType || 'TEXT' }}</span>
                  </div>
                  <p v-if="match.matchedText" class="match-text">{{ match.matchedText }}</p>
                </li>
              </ul>
              <p v-else class="detail-summary">未发现达到阈值的相似片段。</p>
            </div>
          </section>
        </div>

        <div class="grade-dialog-col grade-score">
          <section class="dialog-section">
            <h3>AI 建议</h3>
            <template v-if="suggestion">
              <p v-if="suggestion.suggestedScore !== null" class="ai-score">
                <b>{{ suggestion.suggestedScore }}</b>
                <small>/ {{ maxScore }} · 待教师确认</small>
              </p>
              <p v-if="suggestion.highlights" class="ai-line">亮点：{{ suggestion.highlights }}</p>
              <p v-if="suggestion.suggestions" class="ai-line">
                建议：{{ suggestion.suggestions }}
              </p>
              <p
                v-if="suggestion.feedback"
                class="ai-line"
                :class="{ 'text-warn': !hasAdoptableSuggestion }"
              >
                {{ suggestion.feedback }}
              </p>
              <p v-if="suggestion.answerEvidence" class="ai-line ai-evidence">
                依据原文：{{ suggestion.answerEvidence }}
              </p>
              <button
                v-if="hasAdoptableSuggestion"
                class="btn btn-secondary"
                @click="applyAiSuggestion"
              >
                采纳建议
              </button>
            </template>
            <p v-else class="cell-sub">尚未生成建议</p>
          </section>

          <section v-if="hasRubricGrading" class="grade-section">
            <p class="cell-sub">评分量规</p>
            <RubricScoreEditor
              :criteria="gradeModal.rubricCriteria"
              :scores="gradeModal.form.rubricScores"
              @update:scores="gradeModal.form.rubricScores = $event"
            />
          </section>

          <label class="field">
            <span>
              {{
                hasRubricGrading
                  ? '总分（量规合计）'
                  : hasPerQuestionGrading
                    ? '总分（按题合计）'
                    : `评分（0–${maxScore}）`
              }}
            </span>
            <input
              v-model="gradeModal.form.score"
              class="input"
              inputmode="numeric"
              aria-label="评分"
              :readonly="hasPerQuestionGrading || hasRubricGrading"
            />
          </label>

          <label class="field">
            <span>评语</span>
            <textarea
              v-model="gradeModal.form.feedback"
              class="textarea"
              rows="6"
              aria-label="评语"
            ></textarea>
          </label>
          <div class="grade-polish">
            <button
              class="btn btn-sm btn-ghost"
              :disabled="gradeModal.polishLoading || !gradeModal.form.feedback"
              @click="polishFeedback"
            >
              {{ gradeModal.polishLoading ? '润色中…' : 'AI 润色' }}
            </button>
          </div>

          <p class="hint">
            {{
              hasRubricGrading
                ? '按量规逐项给分，总分自动合计；分项得分不能超过各自满分。'
                : hasPerQuestionGrading
                  ? '主观题逐题给分，总分自动合计；客观题沿用系统判分。'
                  : 'AI 只回填建议分，提交后才写入成绩。'
            }}
          </p>
        </div>
      </div>

      <template #footer>
        <button class="btn btn-ghost" @click="startReturn">退回重做</button>
        <span class="dialog-foot-spacer" />
        <button
          class="btn btn-secondary"
          :disabled="gradeModal.aiLoading || !gradeRowHasContent"
          @click="runAiPreview"
        >
          {{ gradeModal.aiLoading ? 'AI 预批中…' : 'AI 预批' }}
        </button>
        <button class="btn btn-primary" @click="commitGrade">提交阅卷</button>
      </template>
    </Modal>

    <Modal
      :open="returnModal.visible"
      title="退回重做"
      width="min(520px, 92vw)"
      @update:open="onReturnToggle"
    >
      <div v-if="returnModal.row" class="return-body">
        <p class="cell-sub">
          {{ studentName(returnModal.row) }} ·
          {{
            returnModal.row.attemptNumber
              ? `第 ${returnModal.row.attemptNumber} 次提交`
              : '本次提交'
          }}
        </p>
        <label class="field">
          <span>退回原因</span>
          <textarea
            v-model="returnModal.form.reason"
            class="textarea"
            rows="4"
            aria-label="退回原因"
          ></textarea>
        </label>
      </div>
      <template #footer>
        <button class="btn btn-ghost" @click="cancelReturn">取消</button>
        <button class="btn btn-primary" @click="commitReturn">确认退回</button>
      </template>
    </Modal>

    <Modal
      :open="unsubmittedModal.visible"
      title="未提交名单"
      width="min(560px, 92vw)"
      @update:open="onUnsubmittedToggle"
    >
      <div v-if="unsubmittedModal.loading" class="empty-state compact">
        <b>正在加载未提交名单…</b>
      </div>
      <div v-else-if="unsubmittedModal.error" class="empty-state compact">
        <b>{{ unsubmittedModal.error }}</b>
        <button class="text-btn" @click="openUnsubmitted">重试</button>
      </div>
      <div v-else-if="!unsubmittedModal.rows.length" class="empty-state compact">
        <span class="e-ico"><Icon name="check" /></span>
        <b>该作业没有未提交学生</b>
      </div>
      <ul v-else class="unsubmitted-list">
        <li v-for="row in unsubmittedModal.rows" :key="row.studentId">
          <b>{{ row.fullName || row.username || `学生 #${row.studentId}` }}</b>
          <small>{{ row.studentNo || row.username || '' }}</small>
        </li>
      </ul>
      <template #footer>
        <span v-if="unsubmittedModal.rows.length" class="unsubmitted-count">
          共 {{ unsubmittedModal.rows.length }} 人未提交
        </span>
        <button class="btn btn-ghost" @click="closeUnsubmitted">关闭</button>
        <button
          class="btn btn-primary"
          :disabled="unsubmittedModal.reminding || !unsubmittedModal.rows.length"
          @click="remindAllUnsubmitted"
        >
          {{ unsubmittedModal.reminding ? '发送中…' : '一键催交' }}
        </button>
      </template>
    </Modal>

    <Modal
      :open="batchReturnModal.visible"
      title="批量退回"
      width="min(520px, 92vw)"
      @update:open="onBatchReturnToggle"
    >
      <div class="return-body">
        <p class="cell-sub">已选择 {{ batchReturnIds.length }} 份提交，退回后学生可继续重做。</p>
        <label class="field">
          <span>退回原因</span>
          <textarea
            v-model="batchReturnModal.reason"
            class="textarea"
            rows="4"
            maxlength="500"
            aria-label="批量退回原因"
          ></textarea>
        </label>
        <ul v-if="batchReturnModal.failures.length" class="batch-failures">
          <li
            v-for="item in batchReturnModal.failures"
            :key="`${item.submissionId}-${item.message}`"
          >
            提交 #{{ item.submissionId ?? '—' }}：{{ item.message }}
          </li>
        </ul>
      </div>
      <template #footer>
        <button class="btn btn-ghost" @click="closeBatchReturn">取消</button>
        <button
          class="btn btn-primary"
          :disabled="batchReturnModal.submitting"
          @click="submitBatchReturn"
        >
          {{ batchReturnModal.submitting ? '退回中…' : '确认退回' }}
        </button>
      </template>
    </Modal>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import taskApi from '@/api/task'
import submissionApi from '@/api/submission'
import {
  useSubmissionGrading,
  parseAiSuggestion,
  submissionStatusView,
  submissionFileUrls,
  SUBMISSION_FILTER_OPTIONS,
  type Submission,
} from '@/composables/useSubmissionGrading'
import Stat from '../../../components/Stat.vue'
import Modal from '../../../components/Modal.vue'
import { getPlagiarismResult, checkPlagiarism, downloadTaskAttachments } from '@/api/submission'
import { unwrap } from '@/utils/response'
import {
  displayAnswer,
  kindLabel,
  kindOf,
  questionKind,
  scoreText,
  type AssignmentGradeRow,
} from '@/utils/assignmentQuestions'
import Icon from '../../../components/Icon.vue'
import RubricScoreEditor from '../../../components/RubricScoreEditor.vue'
import type { Metric, Role } from '../../../nav'
import { useUi } from '../../../composables/ui'

interface TaskRow {
  id: number
  title?: string
  [key: string]: unknown
}

interface UnsubmittedStudent {
  studentId: number
  username?: string
  fullName?: string
  studentNo?: string
}

const props = defineProps<{ courseId: number; role: Role }>()
const route = useRoute()
const ui = useUi()

const tasks = ref<TaskRow[]>([])
const selectedTaskId = ref<number | null>(null)
const submissions = ref<Submission[]>([])
const selectedId = ref<number | null>(null)
const loading = ref(false)
const archiveLoading = ref(false)
const unsubmittedModal = reactive<{
  visible: boolean
  loading: boolean
  reminding: boolean
  error: string
  rows: UnsubmittedStudent[]
}>({
  visible: false,
  loading: false,
  reminding: false,
  error: '',
  rows: [],
})
const batchReturnMode = ref(false)
const batchReturnIds = ref<number[]>([])
const batchReturnModal = reactive<{
  visible: boolean
  reason: string
  submitting: boolean
  failures: Array<{ submissionId: number | null; message: string }>
}>({ visible: false, reason: '', submitting: false, failures: [] })
const courseIdRef = ref<number | null>(props.courseId)
const filters = SUBMISSION_FILTER_OPTIONS

const selectedTask = computed(
  () => tasks.value.find((task) => task.id === selectedTaskId.value) || null,
)
const selected = computed(
  () => submissions.value.find((row) => row.id === selectedId.value) || null,
)

const contentLength = computed(() => String(selected.value?.content || '').trim().length)

/**
 * 查重（2026-11-07 P3 批次：查重结果进批阅页）：读数此前是写死的
 * 「未发现异常」假读数；现按选中提交懒加载真实结果（GET /submissions/{id}/plagiarism），
 * 教师可手动触发检测（POST check-plagiarism，同学任务内逐对比对）。后端无记录/执行中/
 * 已完成三态均如实展示，不编造「未发现异常」。
 */
const plagiarism = reactive<{
  loading: boolean
  checking: boolean
  detailOpen: boolean
  percent: number | null
  result: Record<string, unknown> | null
  matches: Array<Record<string, unknown>>
}>({
  loading: false,
  checking: false,
  detailOpen: false,
  percent: null,
  result: null,
  matches: [],
})

async function loadPlagiarism(submissionId: number) {
  plagiarism.loading = true
  plagiarism.result = null
  plagiarism.matches = []
  plagiarism.percent = null
  plagiarism.detailOpen = false
  try {
    const payload = unwrap<Record<string, unknown>>(await getPlagiarismResult(submissionId))
    if (payload && typeof payload === 'object' && 'checkId' in payload) {
      // 任务执行中：如实显示状态，不伪装成已完成
      plagiarism.percent = null
      plagiarism.result = {
        status: payload.status,
        resultSummary: '查重任务正在执行中，稍后刷新查看',
      }
      return
    }
    if (payload && typeof payload === 'object' && Object.keys(payload).length > 0) {
      plagiarism.result = payload
      const score = payload.similarityScore ?? payload.similarity_score
      plagiarism.percent = score == null ? null : Math.round(Number(score) * 100)
      plagiarism.matches = Array.isArray(payload.matches)
        ? (payload.matches as Array<Record<string, unknown>>)
        : []
    }
  } catch {
    // 无记录/失败都落在「未检测」态，由教师手动触发；不弹错误打断批阅流
    plagiarism.result = null
  } finally {
    plagiarism.loading = false
  }
}

async function runPlagiarismCheck() {
  if (!selected.value || plagiarism.checking) return
  plagiarism.checking = true
  try {
    const payload = unwrap<Record<string, unknown>>(await checkPlagiarism(selected.value.id))
    plagiarism.result = payload && typeof payload === 'object' ? payload : null
    const score = plagiarism.result?.similarityScore ?? plagiarism.result?.similarity_score
    plagiarism.percent = score == null ? null : Math.round(Number(score) * 100)
    plagiarism.matches = Array.isArray(plagiarism.result?.matches)
      ? (plagiarism.result?.matches as Array<Record<string, unknown>>)
      : []
    plagiarism.detailOpen = true
    ui.toast('查重检测完成', 'ok')
  } catch (error) {
    ui.toast(
      (error as { response?: { data?: { message?: string } } })?.response?.data?.message ||
        '查重检测失败，请稍后重试',
      'danger',
    )
  } finally {
    plagiarism.checking = false
  }
}

function formatPercent(value: unknown): string {
  const num = Number(value)
  if (Number.isNaN(num)) return '—'
  return `${Math.round(num <= 1 ? num * 100 : num)}%`
}

watch(
  () => selectedId.value,
  (id) => {
    if (id != null) void loadPlagiarism(id)
  },
)

// 2026-11-14 P2-5：`/:role/courses/:id/:tab?` 组件复用下切换课程时 props.courseId 变化，
// 而 courseIdRef 仅初始化一次——批阅页残留上一门课的任务与提交。现同步 ref 并重拉任务
// 列表（loadTasks 内部会按新课程重置选中任务并连带刷新提交）。
watch(
  () => props.courseId,
  (value) => {
    if (value != null && value !== courseIdRef.value) {
      courseIdRef.value = value
      selectedId.value = null
      selectedTaskId.value = null
      returnModal.row = null
      closeUnsubmitted()
      exitBatchReturn()
      closeBatchReturn()
      void loadTasks()
    }
  },
)

const {
  statusFilter,
  filteredSubmissions,
  pendingCount,
  gradeModal,
  gradeRowHasContent,
  gradeRows,
  hasPerQuestionGrading,
  hasRubricGrading,
  rubricTotal,
  recalcScoreFromQuestions,
  gradeQuestionOf,
  returnModal,
  runAiPreview,
  applyAiSuggestion,
  polishFeedback,
  submitGrade,
  openGrade,
  openReturn,
  submitReturn,
} = useSubmissionGrading({
  courseId: courseIdRef,
  submissions,
  onGraded: async () => {
    await loadSubmissions()
  },
})

statusFilter.value = 'PENDING'

watch(rubricTotal, (value) => {
  if (hasRubricGrading.value) gradeModal.form.score = value
})

const suggestion = computed(() => {
  if (gradeModal.aiResult) return gradeModal.aiResult
  return parseAiSuggestion(selected.value)
})

/** 逐题明细的题型：优先取题面，题面缺失时退回判分行自带的 type。 */
function kindOfRow(row: AssignmentGradeRow) {
  const question = gradeQuestionOf(row.questionId)
  return question ? questionKind(question) : kindOf(row.type ?? '', false)
}

// 只有建议分或结构化建议才算「可采纳」；仅有 aiFeedback（可能是失败提示）不算
const hasAdoptableSuggestion = computed(() => {
  const item = suggestion.value
  if (!item) return false
  return item.suggestedScore != null || Boolean(item.highlights) || Boolean(item.suggestions)
})

const maxScore = computed(() => Number(selected.value?.maxScore ?? 100))
const gradedCount = computed(
  () => submissions.value.filter((row) => String(row.status).toUpperCase() === 'GRADED').length,
)

const metrics = computed<Metric[]>(() => [
  {
    label: '待批阅',
    value: pendingCount.value,
    unit: '份',
    note: '需教师确认',
    icon: 'check',
    tone: 'warn',
  },
  {
    label: '已提交',
    value: submissions.value.length,
    unit: '份',
    note: selectedTask.value?.title || '当前作业',
    icon: 'file',
  },
  {
    label: '已批阅',
    value: gradedCount.value,
    unit: '份',
    note: 'AI 不计入成绩',
    icon: 'award',
    tone: 'ok',
  },
])

/**
 * 未提交改动追踪（F-07）：打开弹窗时记下基线，关闭前比对；
 * 有改动就必须二次确认，避免误触 ESC/遮罩丢掉已写评语。
 */
const openedSnapshot = reactive<{ score: number | string | null; feedback: string }>({
  score: null,
  feedback: '',
})

const isDirty = computed(() => {
  if (!gradeModal.row) return false
  const scoreChanged = String(gradeModal.form.score ?? '') !== String(openedSnapshot.score ?? '')
  const feedbackChanged = gradeModal.form.feedback !== openedSnapshot.feedback
  return scoreChanged || feedbackChanged
})

function snapshotForm() {
  openedSnapshot.score = gradeModal.form.score
  openedSnapshot.feedback = gradeModal.form.feedback
}

function select(row: Submission) {
  selectedId.value = row.id
  openGrade(row)
  snapshotForm()
}

function resetGradeState() {
  gradeModal.visible = false
  gradeModal.row = null
  gradeModal.form.score = null
  gradeModal.form.feedback = ''
  gradeModal.aiResult = null
  openedSnapshot.score = null
  openedSnapshot.feedback = ''
}

function requestCloseDialog() {
  if (isDirty.value && !window.confirm('放弃本次评分？未提交的分数与评语会丢失。')) return
  resetGradeState()
}

function onDialogToggle(value: boolean) {
  if (!value) requestCloseDialog()
}

function onReturnToggle(value: boolean) {
  if (!value) cancelReturn()
}

/** ↑/↓ 切换提交：弹窗打开时先按 F-08 做未保存确认。 */
function moveSelection(delta: number) {
  const rows = filteredSubmissions.value
  if (!rows.length) return
  const currentIndex = rows.findIndex((row) => row.id === selectedId.value)
  let nextIndex: number
  if (currentIndex < 0) nextIndex = delta > 0 ? 0 : rows.length - 1
  else nextIndex = Math.min(Math.max(currentIndex + delta, 0), rows.length - 1)
  const next = rows[nextIndex]
  if (!next || next.id === selectedId.value) return
  if (gradeModal.visible && isDirty.value) {
    if (!window.confirm('放弃当前未提交的评分并切换？')) return
  }
  select(next)
}

function onWindowKey(event: KeyboardEvent) {
  if (!gradeModal.visible) return
  const target = event.target as HTMLElement | null
  const tag = target?.tagName?.toLowerCase()
  if (tag === 'input' || tag === 'textarea' || tag === 'select' || target?.isContentEditable) return
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    moveSelection(1)
  } else if (event.key === 'ArrowUp') {
    event.preventDefault()
    moveSelection(-1)
  }
}

function studentName(row: Submission): string {
  return row.studentName || row.studentNo || `学生 #${row.studentId ?? row.id}`
}

function initial(row: Submission): string {
  return studentName(row).slice(0, 1)
}

function formatDate(value: unknown): string {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

function statusChip(row: Submission): { text: string; cls: string } {
  const view = submissionStatusView(row.status)
  const tone =
    view.tagClass === 'green' ? 'chip-ok' : view.tagClass === 'red' ? 'chip-danger' : 'chip-warn'
  return { text: view.label, cls: tone }
}

function aiScore(row: Submission): string {
  const parsed = parseAiSuggestion(row)
  if (parsed?.suggestedScore != null) return String(parsed.suggestedScore)
  if (row.score != null) return String(row.score)
  return '—'
}

function attachments(row: Submission): string[] {
  return submissionFileUrls(row)
}

function fileName(url: string): string {
  const clean = url.split('?')[0]
  const name = clean.split('/').filter(Boolean).pop() || clean
  try {
    return decodeURIComponent(name)
  } catch {
    return name
  }
}

async function loadTasks() {
  loading.value = true
  try {
    const response = await taskApi.getAllTasks({ courseId: props.courseId })
    tasks.value = Array.isArray(response) ? (response as TaskRow[]) : []
    if (tasks.value.length) {
      const fromQuery = Number(route.query.taskId)
      const wanted = tasks.value.find((task) => task.id === fromQuery)
      selectedTaskId.value = wanted ? wanted.id : tasks.value[0].id
      await loadSubmissions()
    }
  } finally {
    loading.value = false
  }
}

async function loadSubmissions() {
  const taskId = selectedTaskId.value
  if (taskId == null) return
  loading.value = true
  try {
    // getAllTaskSubmissions 内部按页拉全（fetchAllPages），避免大班额提交被单页 100 条截断
    const rows = await submissionApi.getAllTaskSubmissions(taskId)
    submissions.value = rows.map((row) => ({
      ...(row as Record<string, unknown>),
    })) as Submission[]
    if (selectedId.value && !submissions.value.some((row) => row.id === selectedId.value)) {
      selectedId.value = null
    }
  } catch {
    ui.toast('提交记录加载失败，请稍后重试', 'danger')
    submissions.value = []
  } finally {
    loading.value = false
  }
}

function onTaskChange(value: string) {
  const id = Number(value)
  if (!id) return
  selectedTaskId.value = id
  selectedId.value = null
  returnModal.row = null
  closeUnsubmitted()
  exitBatchReturn()
  closeBatchReturn()
  loadSubmissions()
}

function reload() {
  loadSubmissions()
}

/** 打包下载当前作业全部附件：服务端聚合 zip，前端只负责触发浏览器下载。 */
async function downloadAllAttachments() {
  if (!selectedTaskId.value || archiveLoading.value) return
  archiveLoading.value = true
  try {
    const blob = await downloadTaskAttachments(selectedTaskId.value)
    const href = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = href
    link.download = `task-${selectedTaskId.value}-attachments.zip`
    document.body.appendChild(link)
    link.click()
    link.remove()
    // 立即 revoke 在部分浏览器会打断下载，延后释放更稳。
    setTimeout(() => URL.revokeObjectURL(href), 1000)
    ui.toast('附件包已开始下载', 'ok')
  } catch (error) {
    ui.toast((error as { message?: string })?.message || '附件打包失败，请稍后重试', 'danger')
  } finally {
    archiveLoading.value = false
  }
}

/** 打开未提交名单：每次打开都重新取，避免任务切换后看到旧名单。 */
async function openUnsubmitted() {
  if (!selectedTaskId.value) return
  unsubmittedModal.visible = true
  unsubmittedModal.loading = true
  unsubmittedModal.error = ''
  unsubmittedModal.rows = []
  try {
    const rows = unwrap<UnsubmittedStudent[]>(
      await submissionApi.getUnsubmitted(selectedTaskId.value),
    )
    unsubmittedModal.rows = Array.isArray(rows) ? rows : []
  } catch (error) {
    unsubmittedModal.error =
      (error as { message?: string })?.message || '未提交名单加载失败，请稍后重试'
  } finally {
    unsubmittedModal.loading = false
  }
}

function closeUnsubmitted() {
  unsubmittedModal.visible = false
  unsubmittedModal.error = ''
  unsubmittedModal.rows = []
}

function onUnsubmittedToggle(value: boolean) {
  if (!value) closeUnsubmitted()
}

/** 一键催交：给当前任务所有未提交学生发系统通知；后端已有计数与文案。 */
async function remindAllUnsubmitted() {
  if (!selectedTaskId.value || unsubmittedModal.reminding) return
  const count = unsubmittedModal.rows.length
  if (!count) {
    ui.toast('该作业没有未提交学生', 'ok')
    return
  }
  if (!window.confirm(`向 ${count} 名未提交学生发送催交通知？`)) return
  unsubmittedModal.reminding = true
  try {
    const result = unwrap<{ count?: number }>(
      await submissionApi.remindUnsubmitted(selectedTaskId.value),
    )
    const sent = result?.count ?? count
    ui.toast(sent > 0 ? `已向 ${sent} 名学生发送催交通知` : '没有未提交的学生', 'ok')
    closeUnsubmitted()
  } catch (error) {
    ui.toast((error as { message?: string })?.message || '催交失败，请稍后重试', 'danger')
  } finally {
    unsubmittedModal.reminding = false
  }
}

function isBatchSelected(id: number): boolean {
  return batchReturnIds.value.includes(id)
}

function onRowClick(row: Submission) {
  if (!batchReturnMode.value) {
    select(row)
    return
  }
  batchReturnIds.value = isBatchSelected(row.id)
    ? batchReturnIds.value.filter((id) => id !== row.id)
    : [...batchReturnIds.value, row.id]
}

function enterBatchReturn() {
  batchReturnMode.value = true
  batchReturnIds.value = []
  closeUnsubmitted()
}

function exitBatchReturn() {
  batchReturnMode.value = false
  batchReturnIds.value = []
}

function openBatchReturn() {
  if (!batchReturnIds.value.length) {
    ui.toast('请先选择要退回的提交', 'danger')
    return
  }
  batchReturnModal.reason = ''
  batchReturnModal.failures = []
  batchReturnModal.visible = true
}

function closeBatchReturn() {
  batchReturnModal.visible = false
  batchReturnModal.failures = []
}

function onBatchReturnToggle(value: boolean) {
  if (!value) closeBatchReturn()
}

async function submitBatchReturn() {
  if (!selectedTaskId.value || batchReturnModal.submitting) return
  const reason = batchReturnModal.reason.trim()
  if (!reason) {
    ui.toast('请填写退回原因', 'danger')
    return
  }
  batchReturnModal.submitting = true
  try {
    const result = unwrap<{
      successCount?: number
      failureCount?: number
      failures?: Array<{ submissionId?: number | null; message?: string }>
    }>(
      await submissionApi.batchReturnTask(selectedTaskId.value, {
        submissionIds: batchReturnIds.value,
        reason,
      }),
    )
    const success = result?.successCount ?? 0
    const failures = (result?.failures ?? []).map((item) => ({
      submissionId: item.submissionId ?? null,
      message: item.message || '退回失败',
    }))
    batchReturnModal.failures = failures
    if (success > 0) {
      await loadSubmissions()
    }
    if (failures.length) {
      const failedIds = failures
        .map((item) => item.submissionId)
        .filter((id): id is number => id != null)
      batchReturnIds.value = failedIds
      ui.toast(`已退回 ${success} 份，${failures.length} 份失败`, 'danger')
      return
    }
    ui.toast(`已退回 ${success} 份提交`, 'ok')
    closeBatchReturn()
    exitBatchReturn()
  } catch (error) {
    ui.toast((error as { message?: string })?.message || '批量退回失败，请稍后重试', 'danger')
  } finally {
    batchReturnModal.submitting = false
  }
}

/** 退回重做：先确认未保存改动，再关掉批阅弹窗、打开退回弹窗（避免两层弹窗叠放）。 */
function startReturn() {
  const row = selected.value
  if (!row) return
  if (isDirty.value && !window.confirm('放弃本次评分并退回重做？')) return
  resetGradeState()
  openReturn(row)
}

function cancelReturn() {
  returnModal.row = null
  returnModal.form.reason = ''
}

async function commitGrade() {
  const ok = await submitGrade()
  if (ok) {
    selectedId.value = null
    openedSnapshot.score = null
    openedSnapshot.feedback = ''
    ui.toast('批阅已提交，成绩以教师确认为准', 'ok')
  }
}

async function commitReturn() {
  const ok = await submitReturn()
  if (ok) {
    selectedId.value = null
    ui.toast('已退回，学生将收到原因', 'ok')
  }
}

// 从待批阅汇总页（/teacher/pending）跳进来时 query 会变，但组件可能已被复用：
// 显式按 query.taskId 切换作业，避免「点了某任务却停在上一份作业」。
watch(
  () => route.query.taskId,
  (value) => {
    const id = Number(value)
    if (!id) return
    if (!tasks.value.some((task) => task.id === id)) return
    if (selectedTaskId.value === id) return
    selectedTaskId.value = id
    selectedId.value = null
    exitBatchReturn()
    closeBatchReturn()
    void loadSubmissions()
  },
)

onMounted(() => {
  window.addEventListener('keydown', onWindowKey)
  void loadTasks()
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onWindowKey)
})
</script>

<style scoped>
.task-select {
  max-width: 210px;
}
.head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.unsubmitted-list {
  list-style: none;
  margin: 0;
  padding: 0;
  max-height: 360px;
  overflow: auto;
}
.unsubmitted-list li {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 2px;
  border-bottom: 1px solid var(--line-soft);
}
.unsubmitted-list li:last-child {
  border-bottom: 0;
}
.unsubmitted-list small {
  color: var(--ink-4);
}
.unsubmitted-count {
  margin-right: auto;
  color: var(--ink-4);
  font-size: 12px;
}
.batch-check {
  display: grid;
  place-items: center;
  flex: 0 0 auto;
  width: 18px;
  height: 18px;
  border: 1px solid var(--line-strong);
  border-radius: var(--r-chip);
  color: var(--accent);
  font-size: 12px;
}
.grade-row.is-batch-selected {
  background: var(--accent-soft);
}
.grade-row.is-batch-selected .batch-check {
  border-color: var(--accent);
}
.danger-text {
  color: var(--danger);
}
.batch-failures {
  margin: 12px 0 0;
  padding-left: 18px;
  color: var(--danger);
  font-size: 12px;
}
.grade-filter {
  margin-bottom: 8px;
}
.queue-hint {
  margin-left: auto;
  color: var(--ink-4);
  font-size: 12px;
}
.grade-list {
  display: grid;
  gap: 2px;
}
.grade-list .grade-row {
  border-radius: var(--r-md);
}
.grade-list .grade-row:focus-visible {
  outline: none;
  box-shadow: var(--focus);
}

/* ---- 中央批阅弹窗（F-05/F-06/F-09） ---- */
.dialog-head {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}
.dialog-avatar {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: var(--r-circle);
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: 600;
}
.dialog-title {
  display: grid;
  gap: 2px;
  min-width: 0;
}
.dialog-title b {
  font-size: 15px;
  font-weight: 600;
}
.dialog-title small {
  color: var(--ink-3);
}
.grade-dialog {
  display: grid;
  grid-template-columns: minmax(0, 3fr) minmax(0, 2fr);
  height: min(66vh, 720px);
}
.grade-dialog-col {
  display: grid;
  align-content: start;
  gap: 16px;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 20px;
  scrollbar-width: thin;
  scrollbar-gutter: stable;
}
.grade-dialog-col::-webkit-scrollbar {
  width: 8px;
}
.grade-dialog-col::-webkit-scrollbar-thumb {
  border-radius: var(--r-circle);
  background: var(--line-strong);
}
.grade-answer {
  border-right: 1px solid var(--line);
}
.grade-score {
  background: var(--surface-2);
}
.dialog-section {
  display: grid;
  gap: 10px;
}
.dialog-section h3 {
  margin: 0;
  color: var(--ink-3);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.02em;
}
.answer-text {
  margin: 0;
  padding: 14px 16px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--surface);
  color: var(--ink-2);
  font-family: var(--font-body);
  font-size: 13px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}
.answer-files {
  display: grid;
  gap: 6px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.answer-files a {
  display: inline-flex;
  align-items: center;
  max-width: 100%;
  padding: 6px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  color: var(--accent);
  font-size: 13px;
  text-decoration: none;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.answer-files a:hover {
  border-color: var(--accent);
}
.answer-meta {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  margin: 0;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--surface);
}
.answer-meta dt {
  color: var(--ink-3);
  font-size: 12px;
}
.answer-meta dd {
  margin: 2px 0 0;
  font-size: 13px;
  font-weight: 600;
}
.ai-score {
  display: flex;
  align-items: baseline;
  gap: 6px;
  margin: 0;
}
.ai-score b {
  font-size: 26px;
  font-weight: 700;
  letter-spacing: -0.02em;
}
.ai-score small {
  color: var(--ink-3);
}
.ai-line {
  margin: 0;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.6;
}
.dialog-actions {
  display: flex;
  gap: 8px;
}
.dialog-foot-spacer {
  flex: 1 1 auto;
}
.return-body {
  display: grid;
  gap: 12px;
}
.hint {
  margin: 0;
  color: var(--ink-3);
  font-size: 12px;
}

.plagiarism-detail {
  display: grid;
  gap: 8px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--surface);
}
.detail-summary {
  margin: 0;
  font-size: 13px;
  color: var(--ink-3);
}
.match-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 8px;
}
.match-item {
  padding: 8px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  display: grid;
  gap: 4px;
}
.match-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}
.match-text {
  margin: 0;
  font-size: 12px;
  color: var(--ink-3);
  white-space: pre-wrap;
}
.text-warn {
  color: var(--warn);
}
.cell-sub {
  color: var(--ink-3);
  font-size: 12px;
  font-weight: 400;
}

@media (max-width: 767px) {
  .grade-dialog {
    grid-template-columns: minmax(0, 1fr);
    height: auto;
  }
  .grade-answer {
    border-right: 0;
    border-bottom: 1px solid var(--line);
  }
  .answer-meta {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
.grade-polish {
  display: flex;
  justify-content: flex-end;
  margin-top: -6px;
}
.grade-questions {
  display: grid;
  gap: 12px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.grade-question + .grade-question {
  padding-top: 12px;
  border-top: 1px solid var(--line-soft);
}
.grade-q-stem {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px;
  color: var(--ink);
  font-size: var(--fs-ui);
  line-height: 1.7;
}
.grade-q-score {
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: var(--fs-compact);
  font-style: normal;
}
.grade-q-label {
  margin-right: 6px;
  color: var(--ink-4);
  font-size: var(--fs-compact);
}
.grade-q-answer {
  margin: 6px 0 0;
  color: var(--ink-2);
  font-size: var(--fs-ui);
  line-height: 1.7;
  white-space: pre-wrap;
}
.grade-q-flag {
  margin: 4px 0 0;
  color: var(--ink-3);
  font-size: var(--fs-compact);
}
.grade-q-input {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  color: var(--ink-3);
  font-size: var(--fs-compact);
}
.grade-q-input .input {
  width: 92px;
}
</style>
