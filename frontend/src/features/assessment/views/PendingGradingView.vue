<template>
  <section class="module pending">
    <PageHead title="待批阅">
      <template #actions>
        <button class="btn btn-ghost" :disabled="loading" @click="load()">
          {{ loading ? '加载中…' : '刷新' }}
        </button>
      </template>
    </PageHead>

    <div v-if="loadError" class="callout danger" role="alert">
      <span>待批阅</span>
      <p>{{ loadError }}</p>
      <button class="btn btn-sm btn-ghost" @click="load()">重试</button>
    </div>

    <div class="pending-layout">
      <section class="card pending-queue" aria-label="提交队列">
        <header class="card-head">
          <div>
            <h2>提交队列</h2>
          </div>
          <span class="chip chip-warn">{{ total }} 份待批</span>
        </header>

        <div class="pending-filters" role="group" aria-label="队列筛选">
          <button
            v-for="option in filterOptions"
            :key="option.value"
            class="pending-filter"
            :class="{ 'is-active': lateFilter === option.value }"
            @click="lateFilter = option.value"
          >
            {{ option.label }} {{ option.count }}
          </button>
        </div>

        <div class="pending-scroll">
          <div v-if="loading && !queue.length" class="empty-state compact">
            <b>正在加载待批阅…</b>
          </div>
          <template v-else-if="groups.length">
            <div v-for="group in groups" :key="group.courseId" class="pending-group">
              <div class="pending-group-label">
                <span>{{ group.courseName }}</span>
                <span>{{ group.items.length }} 份</span>
              </div>
              <button
                v-for="row in group.items"
                :key="row.id"
                class="pending-item"
                :class="{ 'is-active': row.id === selectedId }"
                :aria-current="row.id === selectedId ? 'true' : undefined"
                @click="select(row)"
              >
                <span class="pending-avatar">{{ initial(row) }}</span>
                <span class="pending-copy">
                  <b>{{ studentName(row) }}</b>
                  <small>{{ taskOf(row).taskTitle || '作业' }} · {{ studentNo(row) }}</small>
                </span>
                <span class="pending-time" :class="{ 'is-late': isLate(row) }">
                  {{ isLate(row) ? '已逾期' : shortDate(row.submittedAt) }}
                </span>
              </button>
            </div>
          </template>
          <div v-else class="empty-state compact">
            <span class="e-ico"><Icon name="check" /></span>
            <b>{{ loading ? '正在加载待批阅…' : '当前没有待批阅的提交' }}</b>
          </div>
        </div>
      </section>

      <section v-if="selected" class="card pending-detail" aria-label="批阅详情">
        <header class="pending-detail-head">
          <span class="pending-avatar lg">{{ initial(selected) }}</span>
          <div class="pending-detail-title">
            <b>{{ studentName(selected) }} · {{ taskOf(selected).taskTitle || '作业' }}</b>
            <small>
              {{ taskOf(selected).courseName || '课程' }} · {{ studentNo(selected) }} · 提交于
              {{ formatDate(selected.submittedAt) }}
            </small>
          </div>
          <span class="chip chip-warn">第 {{ selected.attemptNumber ?? 1 }} 次提交</span>
          <span v-if="isLate(selected)" class="chip chip-danger">逾期</span>
        </header>

        <div class="pending-body">
          <div class="pending-answer">
            <h3>作答内容</h3>
            <div v-if="contentText" class="pending-doc">{{ contentText }}</div>
            <div v-else class="empty-state compact"><b>本次提交没有文字作答</b></div>

            <!-- 题目化作业：逐题对照题面与学生作答 -->
            <ol v-if="gradeRows.length" class="pending-questions">
              <li v-for="(row, index) in gradeRows" :key="row.questionId" class="pending-question">
                <div class="pending-q-stem">
                  <span class="chip chip-mute">{{ kindLabel(kindOfRow(row)) }}</span>
                  <b>{{ index + 1 }}.</b>
                  <span>{{
                    gradeQuestionOf(row.questionId)?.content || `题目 #${row.questionId}`
                  }}</span>
                  <em class="pending-q-score">
                    {{ scoreText(row.score) }} / {{ scoreText(row.fullScore) }}
                  </em>
                </div>
                <p class="pending-q-answer">
                  <span class="pending-ai-label">作答</span
                  >{{ displayAnswer(row.studentAnswer) || '未作答' }}
                </p>
                <p v-if="row.subjective" class="pending-q-flag">简答题 · 待你评分</p>
                <p v-else-if="row.graded" class="pending-q-flag">
                  {{ row.correct ? '客观题 · 判对' : '客观题 · 判错' }}
                  <template v-if="row.correctAnswer">
                    · 正确答案 {{ displayAnswer(row.correctAnswer) }}
                  </template>
                </p>
              </li>
            </ol>

            <ul v-if="attachments.length" class="pending-files">
              <li v-for="url in attachments" :key="url">
                <span class="pending-file-icon"><Icon name="file" /></span>
                <span>{{ fileName(url) }}</span>
              </li>
            </ul>
          </div>

          <aside class="pending-grade">
            <h3>评分</h3>
            <div v-if="hasRubricGrading" class="pending-rubric">
              <RubricScoreEditor
                :criteria="gradeModal.rubricCriteria"
                :scores="gradeModal.form.rubricScores"
                @update:scores="gradeModal.form.rubricScores = $event"
              />
            </div>
            <div class="pending-score-row">
              <input
                v-model="gradeModal.form.score"
                class="pending-score"
                type="number"
                min="0"
                :max="gradeModal.maxScore"
                aria-label="得分"
                :readonly="hasRubricGrading"
              />
              <span>/ {{ gradeModal.maxScore }}</span>
            </div>
            <div v-if="!hasRubricGrading" class="pending-quick">
              <button type="button" @click="quickScore(1)">满分</button>
              <button type="button" @click="quickScore(0.6)">及格</button>
              <button
                type="button"
                class="pending-ai-btn"
                :disabled="gradeModal.aiLoading"
                @click="runAiPreview"
              >
                {{ gradeModal.aiLoading ? 'AI 预批中…' : 'AI 预批' }}
              </button>
            </div>

            <div v-if="gradeModal.aiResult" class="pending-ai">
              <div class="pending-ai-head">
                <b v-if="gradeModal.aiResult.suggestedScore !== null">
                  参考分数 {{ gradeModal.aiResult.suggestedScore }} 分
                </b>
                <b v-else>AI 建议</b>
                <button type="button" class="text-btn" @click="applyAiSuggestion">采纳建议</button>
              </div>
              <p v-if="gradeModal.aiResult.feedback">
                <span class="pending-ai-label">点评</span>{{ gradeModal.aiResult.feedback }}
              </p>
              <p v-if="gradeModal.aiResult.highlights">
                <span class="pending-ai-label">亮点</span>{{ gradeModal.aiResult.highlights }}
              </p>
              <p v-if="gradeModal.aiResult.suggestions">
                <span class="pending-ai-label">建议</span>{{ gradeModal.aiResult.suggestions }}
              </p>
            </div>

            <div class="field pending-feedback">
              <div class="pending-feedback-head">
                <span>评语（学生可见）</span>
                <button
                  type="button"
                  class="text-btn"
                  :disabled="gradeModal.polishLoading || !gradeModal.form.feedback"
                  @click="polishFeedback"
                >
                  {{ gradeModal.polishLoading ? '润色中…' : 'AI 润色' }}
                </button>
              </div>
              <textarea
                v-model="gradeModal.form.feedback"
                class="textarea"
                rows="4"
                placeholder="可选，写清扣分点与改进建议"
              ></textarea>
            </div>

            <div class="pending-actions">
              <button class="btn btn-ghost" :disabled="busy" @click="startReturn">退回重做</button>
              <button class="btn btn-primary" :disabled="busy" @click="commitGrade">
                {{ busy ? '提交中…' : '提交批阅' }}
              </button>
            </div>
          </aside>
        </div>
      </section>

      <section v-else class="card pending-detail pending-empty">
        <span class="e-ico"><Icon name="check" /></span>
        <b>选择左侧一份提交开始批阅</b>
      </section>
    </div>

    <Modal
      :open="returnModal.visible"
      title="退回重做"
      width="460px"
      :close-on-backdrop="false"
      @update:open="onReturnToggle"
    >
      <label class="field">
        <span>退回原因（学生可见）</span>
        <textarea
          v-model="returnModal.form.reason"
          class="textarea"
          rows="4"
          placeholder="说明需要修改的内容"
        ></textarea>
      </label>
      <template #footer>
        <button class="btn btn-ghost" :disabled="busy" @click="cancelReturn">取消</button>
        <button class="btn btn-primary" :disabled="busy" @click="commitReturn">
          {{ busy ? '提交中…' : '确认退回' }}
        </button>
      </template>
    </Modal>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import PageHead from '../../../design/components/PageHead.vue'
import Icon from '../../../design/components/Icon.vue'
import Modal from '../../../design/components/Modal.vue'
import RubricScoreEditor from '../components/RubricScoreEditor.vue'
import { useUi } from '../../../design/composables/ui'
import taskApi from '@/features/assessment/api/task'
import submissionApi from '@/features/assessment/api/submission'
import {
  PENDING_STATUSES,
  useSubmissionGrading,
  submissionFileUrls,
  type Submission,
} from '@/features/assessment/composables/useSubmissionGrading'
import { unwrap } from '@/shared/utils/response'
import {
  displayAnswer,
  kindLabel,
  kindOf,
  questionKind,
  scoreText,
  type AssignmentGradeRow,
} from '@/shared/utils/assignmentQuestions'

interface PendingTaskRow {
  courseId: number
  courseName?: string
  taskId: number
  taskTitle?: string
  taskType?: string
  dueDate?: string
  pendingCount: number
}

type LateFilter = 'ALL' | 'LATE' | 'ONTIME'

const ui = useUi()

const tasks = ref<PendingTaskRow[]>([])
const submissions = ref<Submission[]>([])
const loading = ref(false)
const loadError = ref('')
const selectedId = ref<number | null>(null)
const lateFilter = ref<LateFilter>('ALL')
const busy = ref(false)

const taskMap = computed(() => {
  const map = new Map<number, PendingTaskRow>()
  for (const task of tasks.value) map.set(task.taskId, task)
  return map
})

const {
  gradeModal,
  gradeRows,
  gradeQuestionOf,
  hasRubricGrading,
  rubricTotal,
  openGrade,
  runAiPreview,
  applyAiSuggestion,
  polishFeedback,
  submitGrade,
  returnModal,
  openReturn,
  submitReturn,
} = useSubmissionGrading({
  courseId: ref<number | null>(null),
  submissions,
  fallbackMaxScore: ref(100),
  onGraded: async () => {
    await load(false)
  },
})

watch(rubricTotal, (value) => {
  if (hasRubricGrading.value) gradeModal.form.score = value
})

const total = computed(() => submissions.value.length)
const lateCount = computed(() => submissions.value.filter((row) => isLate(row)).length)
const filterOptions = computed(() => [
  { value: 'ALL' as const, label: '全部', count: total.value },
  { value: 'LATE' as const, label: '逾期', count: lateCount.value },
  { value: 'ONTIME' as const, label: '按时', count: total.value - lateCount.value },
])

const filtered = computed(() =>
  submissions.value.filter((row) => {
    if (lateFilter.value === 'ALL') return true
    return lateFilter.value === 'LATE' ? isLate(row) : !isLate(row)
  }),
)

const queue = computed(() => filtered.value)
const groups = computed(() => {
  const buckets = new Map<number, { courseId: number; courseName: string; items: Submission[] }>()
  for (const row of queue.value) {
    const task = taskMap.value.get(Number(row.taskId))
    const courseId = Number(task?.courseId ?? 0)
    const bucket = buckets.get(courseId) ?? {
      courseId,
      courseName: task?.courseName || `课程 #${courseId}`,
      items: [],
    }
    bucket.items.push(row)
    buckets.set(courseId, bucket)
  }
  return [...buckets.values()]
})

const selected = computed(
  () => submissions.value.find((row) => row.id === selectedId.value) || null,
)
const contentText = computed(() => String(selected.value?.content || '').trim())
const attachments = computed(() => (selected.value ? submissionFileUrls(selected.value) : []))

/** 逐题明细的题型：优先取题面，题面缺失时退回判分行自带的 type。 */
function kindOfRow(row: AssignmentGradeRow) {
  const question = gradeQuestionOf(row.questionId)
  return question ? questionKind(question) : kindOf(row.type ?? '', false)
}

const snapshot = reactive<{ score: number | string | null; feedback: string }>({
  score: null,
  feedback: '',
})
const isDirty = computed(
  () =>
    String(gradeModal.form.score ?? '') !== String(snapshot.score ?? '') ||
    gradeModal.form.feedback !== snapshot.feedback,
)

function remember(): void {
  snapshot.score = gradeModal.form.score
  snapshot.feedback = gradeModal.form.feedback
}

function taskOf(row: Submission): PendingTaskRow {
  return (
    taskMap.value.get(Number(row.taskId)) || {
      courseId: 0,
      courseName: '课程',
      taskId: Number(row.taskId),
      taskTitle: '作业',
      pendingCount: 0,
    }
  )
}

function isLate(row: Submission): boolean {
  if (row.isLate === true) return true
  const due = taskOf(row).dueDate
  const dueAt = due ? Date.parse(String(due)) : Number.NaN
  const submittedAt = row.submittedAt ? Date.parse(String(row.submittedAt)) : Number.NaN
  if (Number.isFinite(dueAt) && Number.isFinite(submittedAt)) return submittedAt > dueAt
  return false
}

function studentName(row: Submission): string {
  return row.studentName || row.studentNo || `学生 #${row.studentId ?? row.id}`
}

function studentNo(row: Submission): string {
  return row.studentNo || `#${row.studentId ?? row.id}`
}

function initial(row: Submission): string {
  return studentName(row).slice(0, 1)
}

function formatDate(value: unknown): string {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

function shortDate(value: unknown): string {
  const text = formatDate(value)
  return text.length >= 10 ? text.slice(5, 10) : text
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

function select(row: Submission, force = false): void {
  if (!force && isDirty.value && !window.confirm('放弃当前未提交的评分并切换？')) return
  selectedId.value = row.id
  openGrade(row)
  remember()
}

function quickScore(ratio: number): void {
  const max = gradeModal.maxScore
  gradeModal.form.score = ratio >= 1 ? max : Math.round(max * ratio)
}

async function load(autoSelect = true): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const summary = unwrap<PendingTaskRow[]>(await taskApi.getPendingGradingSummary())
    tasks.value = (Array.isArray(summary) ? summary : []).filter(
      (row) => Number(row.pendingCount) > 0,
    )
    const batches = await mapLimit(tasks.value, 5, async (task) => {
      try {
        const rows = await submissionApi.getAllTaskSubmissions(task.taskId)
        return (rows as Submission[]).filter((row) =>
          PENDING_STATUSES.includes(String(row.status || '').toUpperCase()),
        )
      } catch {
        return []
      }
    })
    submissions.value = batches.flat()
    if (selectedId.value && !submissions.value.some((row) => row.id === selectedId.value)) {
      selectedId.value = null
      gradeModal.form.score = null
      gradeModal.form.feedback = ''
      remember()
    }
    if (autoSelect && !selectedId.value && queue.value.length) {
      select(queue.value[0], true)
    }
  } catch {
    loadError.value = '待批阅加载失败，请稍后重试'
    tasks.value = []
    submissions.value = []
  } finally {
    loading.value = false
  }
}

async function mapLimit<T, R>(
  items: T[],
  limit: number,
  worker: (item: T) => Promise<R>,
): Promise<R[]> {
  const results: R[] = new Array(items.length)
  let cursor = 0
  const runners = Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (cursor < items.length) {
      const index = cursor
      cursor += 1
      results[index] = await worker(items[index])
    }
  })
  await Promise.all(runners)
  return results
}

async function commitGrade(): Promise<void> {
  if (busy.value) return
  busy.value = true
  try {
    const ok = await submitGrade()
    if (ok) {
      ui.toast('批阅已提交，成绩以教师确认为准', 'ok')
      selectedId.value = null
      remember()
    }
  } finally {
    busy.value = false
  }
}

function startReturn(): void {
  if (!selected.value) return
  if (isDirty.value && !window.confirm('放弃当前评分并退回重做？')) return
  openReturn(selected.value)
}

function cancelReturn(): void {
  returnModal.form.reason = ''
  returnModal.visible = false
}

function onReturnToggle(value: boolean): void {
  if (!value) cancelReturn()
}

async function commitReturn(): Promise<void> {
  if (busy.value) return
  busy.value = true
  try {
    const ok = await submitReturn()
    if (ok) {
      ui.toast('已退回，学生将收到原因', 'ok')
      selectedId.value = null
    }
  } finally {
    busy.value = false
  }
}

onMounted(() => load())
</script>

<style scoped>
.pending {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.pending-layout {
  display: grid;
  /* 2026-12-06 布局重排：队列是辅助选择器，300px；两卡等高，把宽度与高度都还给作答区 */
  grid-template-columns: 300px minmax(0, 1fr);
  gap: 16px;
  /* 顶部对齐：详情高度跟随内容，不为了和队列齐平而在评分区下方留出大块空白 */
  align-items: start;
}
.pending-queue {
  display: flex;
  flex-direction: column;
  /* 队列固定占满一屏（内部滚动），详情卡按内容自适应但不超过同一高度 */
  height: calc(100dvh - var(--header-h) - 132px);
  min-height: 360px;
}
.pending-filters {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding: 0 14px 10px;
}
.pending-filter {
  height: 30px;
  padding: 0 13px;
  border: 1px solid transparent;
  border-radius: var(--r-chip);
  background: var(--glass-wash);
  color: var(--ink-3);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}
.pending-filter:hover {
  background: var(--glass-ctl-hover);
  color: var(--ink);
}
.pending-filter.is-active {
  background: var(--glass-ctl-hover);
  color: var(--ink);
  font-weight: 600;
  box-shadow: var(--sh-card);
}
.pending-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 0 12px 12px;
  scrollbar-width: thin;
}
.pending-group + .pending-group {
  margin-top: 6px;
}
.pending-group-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 12px 6px;
  color: var(--ink-4);
  font-size: 10px;
  letter-spacing: 0.12em;
}
.pending-item {
  display: grid;
  grid-template-columns: 26px minmax(0, 1fr) auto;
  align-items: center;
  gap: 9px;
  width: 100%;
  padding: 7px 8px;
  border: 1px solid transparent;
  border-radius: var(--r-ctl);
  background: transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
  transition:
    background var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
}
.pending-item:hover {
  background: var(--glass-wash);
}
.pending-item.is-active {
  background: var(--glass-ctl-hover);
  box-shadow: var(--sh-card);
}
.pending-avatar {
  width: 26px;
  height: 26px;
  display: grid;
  place-items: center;
  border-radius: var(--r-circle);
  background: linear-gradient(150deg, #e7eef8, #cfdcec);
  color: #33455c;
  font-size: 10.5px;
  font-weight: 600;
  flex: none;
}
.pending-avatar.lg {
  width: 34px;
  height: 34px;
  font-size: 12px;
}
.pending-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.pending-copy b {
  overflow: hidden;
  color: var(--ink);
  font-size: var(--fs-compact);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pending-copy small {
  overflow: hidden;
  color: var(--ink-3);
  font-size: 10.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pending-time {
  color: var(--ink-4);
  font-size: 10.5px;
  white-space: nowrap;
}
.pending-time.is-late {
  color: var(--danger);
}
.pending-detail {
  display: flex;
  flex-direction: column;
  min-height: 360px;
  max-height: calc(100dvh - var(--header-h) - 132px);
  overflow: hidden;
}
.pending-detail-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding: 12px 18px 11px;
  border-bottom: 1px solid var(--line-soft);
}
.pending-detail-title {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.pending-detail-title b {
  color: var(--ink);
  font-size: 15px;
  font-weight: 650;
}
.pending-detail-title small {
  overflow: hidden;
  color: var(--ink-3);
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pending-body {
  flex: 1;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 272px;
  min-height: 0;
}
.pending-answer {
  padding: 14px 18px 18px;
  border-right: 1px solid var(--line-soft);
  overflow-y: auto;
}
.pending-answer h3,
.pending-grade h3 {
  margin: 0 0 12px;
  color: var(--ink);
  /* 2026-12-06：小节标题字号原为 12.5px（令牌体系外的非标准值），改为 --fs-body：
     本处是小节标题，应高于正文 --fs-ui(13px)、低于卡片标题 16px。 */
  font-size: var(--fs-body);
  font-weight: 650;
}
.pending-doc {
  padding: 14px 16px;
  border: 1px solid var(--white-line);
  border-radius: var(--r-ctl);
  background: var(--glass-ctl);
  color: var(--ink-2);
  font-size: var(--fs-compact);
  line-height: 1.8;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.pending-files {
  display: grid;
  gap: 8px;
  margin: 12px 0 0;
  padding: 0;
  list-style: none;
}
.pending-files li {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: var(--r-ctl);
  background: var(--chip-bg);
  color: var(--ink-2);
  font-size: 11.5px;
}
.pending-file-icon {
  width: 28px;
  height: 28px;
  display: grid;
  place-items: center;
  border-radius: var(--r-xs);
  background: var(--glass-ctl-hover);
  color: var(--accent);
  flex: none;
}
.pending-grade {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px 16px 16px;
  overflow-y: auto;
}
.pending-rubric {
  margin-bottom: 12px;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
}
.pending-score-row {
  display: flex;
  align-items: baseline;
  gap: 8px;
}
.pending-score {
  width: 84px;
  height: 40px;
  padding: 0 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--glass-ctl);
  color: var(--ink);
  font: inherit;
  font-size: 20px;
  font-weight: 700;
  text-align: center;
}
.pending-score-row span {
  color: var(--ink-3);
  font-size: 12px;
}
.pending-quick {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.pending-quick button {
  height: 26px;
  padding: 0 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-chip);
  background: transparent;
  color: var(--ink-2);
  font: inherit;
  font-size: 11px;
  cursor: pointer;
}
.pending-quick button:hover {
  background: var(--glass-ctl-hover);
  color: var(--ink);
}
.pending-ai-btn {
  color: var(--accent-strong);
  border-color: var(--accent-soft);
}
.pending-ai {
  display: grid;
  gap: 6px;
  padding: 10px 12px;
  border: 1px solid rgba(16, 111, 99, 0.16);
  border-radius: var(--r-ctl);
  background: var(--accent-soft);
}
.pending-ai-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: var(--accent-strong);
  font-size: 12px;
}
.pending-ai p {
  margin: 0;
  color: var(--ink-2);
  font-size: 11.5px;
  line-height: 1.7;
}
.pending-feedback {
  margin-top: 2px;
}
/* 评语标题行：右侧挂「AI 润色」，贴着它作用的输入框，不再单独占一行 */
.pending-feedback-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.pending-ai-label {
  margin-right: 6px;
  color: var(--ink-4);
  font-size: var(--fs-compact);
}
.pending-questions {
  display: grid;
  gap: 12px;
  margin: 14px 0 0;
  padding: 0;
  list-style: none;
}
.pending-question + .pending-question {
  padding-top: 12px;
  border-top: 1px solid var(--line-soft);
}
.pending-q-stem {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px;
  color: var(--ink);
  font-size: var(--fs-ui);
  line-height: 1.7;
}
.pending-q-score {
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: var(--fs-compact);
  font-style: normal;
}
.pending-q-answer {
  margin: 6px 0 0;
  color: var(--ink-2);
  font-size: var(--fs-ui);
  line-height: 1.7;
  white-space: pre-wrap;
}
.pending-q-flag {
  margin: 4px 0 0;
  color: var(--ink-3);
  font-size: var(--fs-compact);
}
.pending-actions {
  display: flex;
  gap: 8px;
  margin-top: auto;
  padding-top: 4px;
}
.pending-actions .btn {
  flex: 1;
}
.pending-empty {
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--ink-3);
  font-size: var(--fs-compact);
}
@media (max-width: 1150px) {
  .pending-layout {
    grid-template-columns: minmax(0, 1fr);
  }
  .pending-queue {
    height: auto;
    /* 单列时列表按内容收，但不超过半屏：138 条全展开会把详情推到几屏之外 */
    max-height: 60vh;
    min-height: 0;
  }
  .pending-detail {
    max-height: none;
    min-height: 0;
  }
  .pending-body {
    grid-template-columns: minmax(0, 1fr);
  }
  .pending-answer {
    border-right: 0;
    border-bottom: 1px solid var(--line-soft);
  }
}
</style>
