<template>
  <div class="quiz-block">
    <!-- 教师预览不取题：作答与判分只属于学生，这里只给编排读数 -->
    <div v-if="!canStudent" class="quiz-summary">
      <span>章节测验 · {{ item.questionCount }} 题 · 满分 {{ score(item.fullScore) }}</span>
    </div>
    <div v-else-if="error" class="callout danger" role="alert">
      <span>{{ error }}</span>
      <button class="btn btn-sm" @click="load">重试</button>
    </div>
    <p v-else-if="!quiz" class="quiz-state">章节测验加载中…</p>

    <template v-else>
      <div class="quiz-meta">
        <span>题量: {{ quiz.questions.length }} · 满分: {{ score(quiz.fullScore) }}</span>
        <span
          v-if="timerActive"
          class="quiz-timer"
          :class="{ 'is-urgent': remainingSeconds <= 60 }"
        >
          剩余 {{ remainingText }}
        </span>
        <label v-if="quiz.attempts.length && mode !== 'take'" class="quiz-attempt-pick">
          <span class="sr-only">选择作答记录</span>
          <select v-model="attemptId" @change="loadAttempt">
            <option v-for="attempt in quiz.attempts" :key="attempt.id" :value="attempt.id">
              第{{ attempt.attemptNo }}次作答 · {{ score(attempt.totalScore) }} 分
            </option>
          </select>
        </label>
      </div>

      <div v-if="mode !== 'take'" class="quiz-summary">
        <span v-if="review">
          本次成绩 <b>{{ score(review.totalScore) }}</b> 分 · 答对 {{ review.correctCount }}/{{
            review.questionCount
          }}
        </span>
        <span v-else>还没有作答记录</span>
        <button
          v-if="canStudent && quiz.canRetake"
          class="btn btn-sm btn-primary"
          type="button"
          @click="startTake"
        >
          {{ quiz.attempts.length ? '重做' : '开始作答' }}
        </button>
        <span v-else-if="canStudent && !quiz.canRetake" class="quiz-exhausted">作答次数已用完</span>
      </div>

      <form v-if="mode === 'take'" class="quiz-form" @submit.prevent="submit()">
        <ol class="quiz-list">
          <li v-for="(question, index) in quiz.questions" :key="question.id" class="quiz-question">
            <template v-if="question.available">
              <div class="quiz-stem">
                <span class="chip chip-mute">{{ typeLabel(kindOf(question)) }}</span>
                <b>{{ index + 1 }}.</b>
                <span>{{ question.content }}</span>
                <em class="quiz-score-tag">{{ score(question.score) }} 分</em>
              </div>
              <div v-if="kindOf(question) === 'fill'" class="quiz-options">
                <input
                  v-model="draft[String(question.id)]"
                  class="input quiz-fill"
                  type="text"
                  :aria-label="`第 ${index + 1} 题答案`"
                  placeholder="填写答案"
                />
              </div>
              <div v-else class="quiz-options">
                <button
                  v-for="option in optionList(question)"
                  :key="option.key"
                  type="button"
                  class="quiz-option"
                  :class="{ 'is-picked': isPicked(question, option.key) }"
                  :aria-pressed="isPicked(question, option.key)"
                  @click="pick(question, option.key)"
                >
                  <span class="quiz-option-key">{{ option.key }}</span>
                  <span>{{ option.text }}</span>
                </button>
              </div>
            </template>
            <p v-else class="quiz-missing">第 {{ index + 1 }} 题已不在题库，本题不计分</p>
          </li>
        </ol>
        <div class="quiz-actions">
          <span v-if="formError" class="form-error" role="alert">{{ formError }}</span>
          <button class="btn btn-ghost" type="button" @click="cancelTake">取消</button>
          <button class="btn btn-primary" type="submit" :disabled="submitting">
            {{ submitting ? '提交中…' : '提交' }}
          </button>
        </div>
      </form>

      <ol v-else class="quiz-list">
        <li v-for="(question, index) in quiz.questions" :key="question.id" class="quiz-question">
          <template v-if="question.available">
            <div class="quiz-stem">
              <span class="chip chip-mute">{{ typeLabel(kindOf(question)) }}</span>
              <b>{{ index + 1 }}.</b>
              <span>{{ question.content }}</span>
            </div>
            <ul class="quiz-options quiz-options-review">
              <li
                v-for="option in optionList(question)"
                :key="option.key"
                :class="optionState(question, option.key)"
              >
                <span class="quiz-option-key">{{ option.key }}</span>
                <span>{{ option.text }}</span>
              </li>
            </ul>
            <div v-if="rowOf(question)" class="quiz-result">
              <span class="quiz-result-line">
                我的答案: <b>{{ displayAnswer(rowOf(question)?.studentAnswer) || '未作答' }}</b>
                <template v-if="!rowOf(question)?.correct">
                  · 正确答案: <b>{{ displayAnswer(rowOf(question)?.correctAnswer) }}</b>
                </template>
              </span>
              <span
                class="quiz-result-score"
                :class="rowOf(question)?.correct ? 'is-ok' : 'is-bad'"
              >
                {{ rowOf(question)?.correct ? '✓' : '✗' }} {{ score(rowOf(question)?.score) }} 分
              </span>
              <button
                class="btn btn-sm btn-ghost"
                type="button"
                :aria-expanded="explaining === String(question.id)"
                @click="toggleExplain(question)"
              >
                {{ explaining === String(question.id) ? '收起讲解' : 'AI讲解' }}
              </button>
            </div>
            <div v-if="rowOf(question)?.explanation" class="quiz-explanation">
              解析：{{ rowOf(question)?.explanation }}
            </div>
            <div
              v-if="explaining === String(question.id)"
              class="quiz-explain-panel"
              aria-live="polite"
            >
              <p v-if="explanation.error" class="form-error">{{ explanation.error }}</p>
              <template v-else>
                <p class="quiz-explain-text">{{ explanation.text || '正在生成讲解…' }}</p>
                <p v-if="explanation.sources.length" class="quiz-sources">
                  依据：{{ explanation.sources.map((name) => name).join('、') }}
                </p>
              </template>
            </div>
          </template>
          <p v-else class="quiz-missing">第 {{ index + 1 }} 题已不在题库，本题不计分</p>
        </li>
      </ol>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import chapterApi from '@/features/course/api/chapter'
import { qaStream, type QaSourcePayload } from '@/features/ai/api/ai'
import { useUi } from '../../../design/composables/ui'
import { unwrap } from '@/shared/utils/response'
import type { OutlineItem } from '@/shared/utils/chapterOutline'

/**
 * 章节测验块（学习通式）：取题不带答案，提交后才显示「我的答案 / 得分 / 正确答案 / AI讲解」。
 * 作答中不提供 AI 讲解入口——那等于把答案交给还在作答的学生。
 */
const props = defineProps<{
  courseId: number
  item: OutlineItem
  role: string
}>()
const emit = defineEmits<{ submitted: [] }>()
const ui = useUi()

interface QuizQuestion {
  id: number | string
  available: boolean
  type?: string
  quizType?: string | null
  content?: string
  options?: string[]
  score?: number | string
}
interface AttemptRow {
  questionId: number | string
  studentAnswer: string
  correctAnswer: string
  explanation?: string | null
  correct: boolean
  score?: number | string
}
interface Attempt {
  id: number | string
  attemptNo: number
  totalScore?: number | string | null
  fullScore?: number | string | null
  correctCount?: number
  questionCount?: number
}
interface QuizPayload {
  fullScore: number | string
  questions: QuizQuestion[]
  attempts: Attempt[]
  canRetake: boolean
  /** 限时（分钟）：0 / 缺省表示不限时 */
  timeLimit?: number
}
interface Review extends Attempt {
  answers: Record<string, string>
  result: AttemptRow[]
}

const quiz = ref<QuizPayload | null>(null)
const error = ref('')
const mode = ref<'review' | 'take'>('review')
const attemptId = ref<number | string | null>(null)
const review = ref<Review | null>(null)
const draft = ref<Record<string, string>>({})
const submitting = ref(false)
const formError = ref('')
const explaining = ref('')
const explanation = ref<{ text: string; sources: string[]; error: string }>({
  text: '',
  sources: [],
  error: '',
})
let explainController: AbortController | null = null
const startedAt = ref(Date.now())
/** 限时剩余秒数：0 表示不限时 */
const remainingSeconds = ref(0)
let timer: ReturnType<typeof setInterval> | null = null

const limitSeconds = computed(() => Math.max(0, Number(quiz.value?.timeLimit ?? 0)) * 60)
const timerActive = computed(() => mode.value === 'take' && limitSeconds.value > 0)
const remainingText = computed(() => {
  const total = Math.max(0, remainingSeconds.value)
  const mm = String(Math.floor(total / 60)).padStart(2, '0')
  const ss = String(total % 60).padStart(2, '0')
  return `${mm}:${ss}`
})

const canStudent = computed(() => props.role === 'student')

function score(value: unknown): string {
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed.toFixed(1) : '0.0'
}

type QuizKind = 'single' | 'multiple' | 'judge' | 'fill'

/**
 * 后端 quizType 是大写枚举（SINGLE / MULTIPLE / TRUE_FALSE / FILL_BLANK，旧数据还有别名），
 * 页面内部只认四种小写种类；比较前必须先归一，否则判断题没选项、多选变单选、填空变选择。
 */
function kindOf(question: QuizQuestion): QuizKind {
  switch (
    String(question.quizType || question.type || '')
      .trim()
      .toUpperCase()
  ) {
    case 'SINGLE':
    case 'SINGLE_CHOICE':
      return 'single'
    case 'MULTIPLE':
    case 'MULTIPLE_CHOICE':
      return 'multiple'
    case 'JUDGE':
    case 'TRUE_FALSE':
      return 'judge'
    case 'BLANK':
    case 'FILL':
    case 'FILL_BLANK':
      return 'fill'
    default:
      // 类型不认识：带选项按单选，没选项只能填空
      return question.options?.length ? 'single' : 'fill'
  }
}

function typeLabel(kind: QuizKind): string {
  switch (kind) {
    case 'single':
      return '单选题'
    case 'multiple':
      return '多选题'
    case 'judge':
      return '判断题'
    default:
      return '填空题'
  }
}

const LETTERS = 'ABCDEFGH'

function optionList(question: QuizQuestion): Array<{ key: string; text: string }> {
  if (kindOf(question) === 'judge') {
    return [
      { key: '对', text: '正确' },
      { key: '错', text: '错误' },
    ]
  }
  return (question.options || []).map((text, index) => ({
    key: LETTERS[index] || String(index + 1),
    text: String(text).replace(/^[A-Ha-h][.、．:：]\s*/, ''),
  }))
}

function pickedKeys(question: QuizQuestion): string[] {
  return String(draft.value[String(question.id)] || '')
    .split(',')
    .filter(Boolean)
}

function isPicked(question: QuizQuestion, key: string): boolean {
  return pickedKeys(question).includes(key)
}

function pick(question: QuizQuestion, key: string) {
  const id = String(question.id)
  if (kindOf(question) === 'multiple') {
    const next = new Set(pickedKeys(question))
    if (next.has(key)) next.delete(key)
    else next.add(key)
    draft.value = {
      ...draft.value,
      [id]: [...next].sort().join(','),
    }
    return
  }
  draft.value = { ...draft.value, [id]: key }
}

function rowOf(question: QuizQuestion): AttemptRow | undefined {
  return review.value?.result.find((row) => String(row.questionId) === String(question.id))
}

/** 判分口径：正确答案里的 A / B 与判断题的对错都要能按选项字母显示。 */
function displayAnswer(value?: string | null): string {
  if (value == null || value === '') return ''
  const raw = String(value).trim()
  const judgeMap: Record<string, string> = {
    true: '对',
    false: '错',
    t: '对',
    f: '错',
    正确: '对',
    错误: '错',
  }
  return raw
    .split(',')
    .map((part) => judgeMap[part.trim().toLowerCase()] || judgeMap[part.trim()] || part.trim())
    .join(',')
}

function optionState(question: QuizQuestion, key: string): Record<string, boolean> {
  const row = rowOf(question)
  if (!row) return {}
  const correct = displayAnswer(row.correctAnswer).split(',').includes(key)
  const mine = displayAnswer(row.studentAnswer).split(',').includes(key)
  return { 'is-correct': correct, 'is-wrong-pick': mine && !correct }
}

function normalize(raw: unknown): QuizPayload {
  const body = (raw || {}) as Record<string, unknown>
  const questions = (Array.isArray(body.questions) ? body.questions : []) as QuizQuestion[]
  const attempts = (Array.isArray(body.attempts) ? body.attempts : []) as Attempt[]
  const latest = attempts[attempts.length - 1] || null
  attemptId.value = latest ? latest.id : null
  review.value = latest
    ? {
        ...latest,
        answers: {},
        result: [],
      }
    : null
  return {
    fullScore: (body.fullScore ?? 0) as number | string,
    questions,
    attempts,
    canRetake: body.canRetake !== false,
    timeLimit: Number(body.timeLimit) > 0 ? Number(body.timeLimit) : 0,
  }
}

async function loadAttempt() {
  if (!attemptId.value) {
    review.value = null
    return
  }
  try {
    const body = unwrap(
      await chapterApi.getChapterQuizAttempt(props.courseId, props.item.id, attemptId.value),
    ) as Record<string, unknown>
    review.value = {
      ...(review.value || {}),
      ...(body as unknown as Review),
      answers: (body.answers || {}) as Record<string, string>,
      result: (Array.isArray(body.result) ? body.result : []) as AttemptRow[],
    }
  } catch {
    ui.toast('作答记录加载失败，请稍后重试', 'danger')
  }
}

async function load() {
  if (!canStudent.value) return
  error.value = ''
  try {
    quiz.value = normalize(unwrap(await chapterApi.getChapterQuiz(props.courseId, props.item.id)))
    if (attemptId.value) await loadAttempt()
  } catch {
    quiz.value = null
    error.value = '章节测验加载失败，请稍后重试'
  }
}

function startTake() {
  mode.value = 'take'
  draft.value = {}
  formError.value = ''
  startedAt.value = Date.now()
  startTimer()
}

function cancelTake() {
  stopTimer()
  mode.value = 'review'
}

/** 起表：到点自动交卷（客户端计时只是体验，服务端仍按 time_spent 兜底）。 */
function startTimer() {
  stopTimer()
  if (limitSeconds.value <= 0) {
    remainingSeconds.value = 0
    return
  }
  remainingSeconds.value = limitSeconds.value
  timer = setInterval(() => {
    const elapsed = Math.round((Date.now() - startedAt.value) / 1000)
    remainingSeconds.value = Math.max(0, limitSeconds.value - elapsed)
    if (remainingSeconds.value <= 0) {
      stopTimer()
      void submit(true)
    }
  }, 1000)
}

function stopTimer() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

async function submit(auto = false) {
  if (submitting.value || !quiz.value) return
  const unanswered = quiz.value.questions.filter(
    (question) => question.available && !String(draft.value[String(question.id)] || '').trim(),
  ).length
  // 自动交卷不要求至少答一题：到点了交白卷也是有效作答记录
  if (
    !auto &&
    unanswered === quiz.value.questions.filter((question) => question.available).length
  ) {
    formError.value = '请至少作答一题'
    return
  }
  submitting.value = true
  formError.value = ''
  try {
    unwrap(
      await chapterApi.submitChapterQuiz(props.courseId, props.item.id, {
        answers: Object.fromEntries(
          Object.entries(draft.value).filter(([, value]) => String(value).trim() !== ''),
        ),
        timeSpent: Math.max(0, Math.round((Date.now() - startedAt.value) / 1000)),
      }),
    )
    stopTimer()
    mode.value = 'review'
    ui.toast(auto ? '已到限时，自动交卷' : '已提交', 'ok')
    await load()
    emit('submitted')
  } catch (raw) {
    const message = (raw as { message?: string })?.message
    formError.value = message || '提交失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

function toggleExplain(question: QuizQuestion) {
  const id = String(question.id)
  if (explaining.value === id) {
    explaining.value = ''
    explainController?.abort()
    return
  }
  explainController?.abort()
  explaining.value = id
  explanation.value = { text: '', sources: [], error: '' }
  const row = rowOf(question)
  const options = optionList(question)
    .map((option) => `${option.key}. ${option.text}`)
    .join('；')
  explainController = qaStream(
    {
      question: `请讲解这道题的解题思路：${question.content || ''}（选项：${options}）。正确答案是「${displayAnswer(
        row?.correctAnswer,
      )}」，请说明为什么选它、其它选项错在哪里。`,
      courseId: props.courseId,
      chapterId: props.item.chapterId,
    },
    {
      onToken: (token) => {
        explanation.value = { ...explanation.value, text: explanation.value.text + token }
      },
      onSources: (sources: QaSourcePayload[]) => {
        explanation.value = {
          ...explanation.value,
          sources: sources.map((source) => source.documentName || `资料 #${source.documentId}`),
        }
      },
      onError: () => {
        explanation.value = { ...explanation.value, error: 'AI 讲解暂时不可用，请稍后重试' }
      },
    },
  )
}

watch(() => props.item.id, load, { immediate: true })
onBeforeUnmount(() => {
  explainController?.abort()
  stopTimer()
})
</script>

<style scoped>
.quiz-block {
  display: grid;
  gap: 10px;
}
.quiz-state {
  margin: 0;
  color: var(--ink-3);
  font-size: 13px;
}
.quiz-meta,
.quiz-summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  color: var(--ink-2);
  font-size: 13px;
}
.quiz-summary {
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface-2);
}
.quiz-summary b {
  color: var(--ink);
  font-family: var(--font-mono);
}
.quiz-attempt-pick select {
  height: 30px;
  padding: 0 8px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  color: var(--ink);
  font: inherit;
  font-size: 13px;
}
.quiz-exhausted {
  color: var(--ink-3);
  font-size: 12px;
}
.quiz-form {
  display: grid;
  gap: 12px;
}
.quiz-list {
  display: grid;
  gap: 14px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.quiz-question {
  padding: 0;
}
.quiz-stem {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px;
  color: var(--ink);
  font-size: 14px;
  line-height: 1.7;
}
.quiz-score-tag {
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: 12px;
  font-style: normal;
}
.quiz-options {
  display: grid;
  gap: 6px;
  margin: 8px 0 0;
}
.quiz-options-review {
  margin: 0;
  padding: 0;
  list-style: none;
}
.quiz-option,
.quiz-options-review li {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 7px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  color: var(--ink-2);
  font: inherit;
  font-size: 13px;
  line-height: 1.6;
  text-align: left;
}
.quiz-option {
  cursor: pointer;
}
.quiz-option:hover {
  border-color: var(--accent);
}
.quiz-option.is-picked {
  border-color: var(--accent);
  background: var(--accent-soft);
  color: var(--ink);
}
.quiz-options-review li.is-correct {
  border-color: var(--ok);
  background: var(--ok-soft);
}
.quiz-options-review li.is-wrong-pick {
  border-color: var(--danger, var(--accent-2));
  background: var(--surface-2);
}
.quiz-option-key {
  display: inline-grid;
  place-items: center;
  min-width: 20px;
  height: 20px;
  flex: none;
  border: 1px solid var(--line);
  border-radius: var(--r-circle);
  color: var(--ink-2);
  font-family: var(--font-mono);
  font-size: 12px;
}
.quiz-fill {
  max-width: 420px;
}
.quiz-missing {
  margin: 0;
  color: var(--ink-3);
  font-size: 13px;
}
.quiz-result {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-top: 8px;
  font-size: 13px;
}
.quiz-result-line b {
  color: var(--ink);
}
.quiz-result-score {
  font-family: var(--font-mono);
}
.quiz-result-score.is-ok {
  color: var(--ok);
}
.quiz-result-score.is-bad {
  color: var(--danger, var(--accent-2));
}
.quiz-explanation {
  margin-top: 6px;
  color: var(--ink-3);
  font-size: 13px;
  line-height: 1.7;
}
.quiz-explain-panel {
  margin-top: 8px;
  padding: 10px 12px;
  border-left: 3px solid var(--accent);
  border-radius: var(--r-xs);
  background: var(--surface-2);
}
.quiz-explain-text {
  margin: 0;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.8;
  white-space: pre-wrap;
}
.quiz-sources {
  margin: 6px 0 0;
  color: var(--ink-3);
  font-size: 12px;
}
.quiz-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}
.quiz-timer {
  font-variant-numeric: tabular-nums;
  font-size: 13px;
  color: var(--ink-2);
}
.quiz-timer.is-urgent {
  color: #b3261e;
  font-weight: 600;
}
</style>
