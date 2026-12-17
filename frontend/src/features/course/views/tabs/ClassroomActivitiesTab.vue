<template>
  <section class="classroom-activities" aria-label="课堂活动">
    <div class="course-tab-bar">
      <div>
        <h2>
          课堂活动
          <span class="chip chip-mute">{{ openCount }} 项进行中</span>
        </h2>
      </div>
      <div class="course-tab-actions">
        <button class="btn btn-ghost" type="button" :disabled="loading" @click="load()">
          {{ loading ? '刷新中…' : '刷新' }}
        </button>
      </div>
    </div>

    <div v-if="error" class="callout danger" role="alert">
      <span>{{ error }}</span>
      <button class="btn btn-sm" type="button" :disabled="loading" @click="load()">重试</button>
    </div>

    <template v-else>
      <section class="card">
        <header class="card-head">
          <div>
            <h2>
              签到 <span class="chip chip-mute">{{ signIns.length }} 次</span>
            </h2>
          </div>
        </header>

        <ul v-if="signIns.length" class="activity-list">
          <li v-for="row in signIns" :key="`sign-${row.id}`" class="activity-row">
            <div class="activity-main">
              <b>{{ row.title || `签到 #${row.id}` }}</b>
              <span class="activity-meta">
                <span class="chip chip-mute">{{ signTypeText(row.type) }}</span>
                <span class="chip" :class="statusChip(row.status)">{{
                  statusText(row.status)
                }}</span>
                <span v-if="row.signed" class="chip chip-ok">已签到</span>
                <time>{{ formatTime(row.startedAt || row.createdAt) }}</time>
              </span>
            </div>
            <div class="activity-actions">
              <template v-if="row.status === 'ONGOING'">
                <span v-if="row.signed" class="muted">已签到，无需重复</span>
                <span v-else-if="row.type === 'GESTURE'" class="muted">
                  手势签到需按教师现场手势完成
                </span>
                <template v-else>
                  <input
                    v-if="needsCode(row.type)"
                    v-model="codeInput[row.id]"
                    class="input code-input"
                    :placeholder="row.type === 'QR' ? '二维码内容' : '签到码'"
                    :aria-label="`签到码 ${row.title || row.id}`"
                  />
                  <button
                    class="btn btn-primary btn-sm"
                    type="button"
                    :disabled="submittingSign === row.id"
                    @click="submitSign(row)"
                  >
                    {{ submittingSign === row.id ? '签到中…' : '签到' }}
                  </button>
                </template>
              </template>
              <span v-else-if="row.signed" class="muted">已签到</span>
              <span v-else class="muted">已结束</span>
            </div>
          </li>
        </ul>
        <div v-else-if="loading" class="empty-state compact"><b>正在加载签到…</b></div>
        <div v-else class="empty-state compact">
          <span class="e-ico"><Icon name="check" /></span>
          <b>本课程暂无签到</b>
        </div>
      </section>

      <section class="card">
        <header class="card-head">
          <div>
            <h2>
              投票 <span class="chip chip-mute">{{ votes.length }} 项</span>
            </h2>
          </div>
        </header>

        <ul v-if="votes.length" class="activity-list">
          <li v-for="row in votes" :key="`vote-${row.id}`" class="activity-row vote-row">
            <div class="activity-main">
              <b>{{ row.title || `投票 #${row.id}` }}</b>
              <span class="activity-meta">
                <span class="chip chip-mute">{{ voteModeText(row.voteMode) }}</span>
                <span class="chip" :class="statusChip(row.status)">{{
                  statusText(row.status)
                }}</span>
                <span v-if="answered(row)" class="chip chip-ok">已投票</span>
                <time>{{ formatTime(row.startedAt || row.createdAt) }}</time>
              </span>
              <p v-if="row.description" class="vote-desc">{{ row.description }}</p>

              <div v-if="row.status === 'ONGOING'" class="vote-options">
                <template v-if="row.voteMode === 'TEXT'">
                  <textarea
                    v-model="draft[row.id]"
                    class="input"
                    rows="2"
                    placeholder="填写你的回答"
                    :aria-label="`回答 ${row.title || row.id}`"
                  ></textarea>
                </template>
                <template v-else>
                  <label v-for="option in optionsOf(row)" :key="option.id" class="vote-option">
                    <input
                      v-model="draft[row.id]"
                      :type="row.voteMode === 'MULTIPLE_CHOICE' ? 'checkbox' : 'radio'"
                      :value="option.id"
                      :name="`vote-${row.id}`"
                    />
                    <span>{{ option.text }}</span>
                  </label>
                </template>
              </div>

              <div v-if="resultOf(row)" class="vote-result">
                <div v-for="option in optionsOf(row)" :key="option.id" class="result-line">
                  <span class="result-label">{{ option.text }}</span>
                  <span class="result-bar">
                    <i :style="{ width: resultPercent(row, option.id) + '%' }"></i>
                  </span>
                  <b>{{ resultCount(row, option.id) }}</b>
                </div>
                <p class="result-total">共 {{ resultOf(row)?.total || 0 }} 票</p>
              </div>
            </div>
            <div class="activity-actions">
              <button
                v-if="row.status === 'ONGOING'"
                class="btn btn-primary btn-sm"
                type="button"
                :disabled="submittingVote === row.id"
                @click="submitVote(row)"
              >
                {{ submittingVote === row.id ? '提交中…' : answered(row) ? '改投' : '投票' }}
              </button>
              <span v-else class="muted">已结束</span>
            </div>
          </li>
        </ul>
        <div v-else-if="loading" class="empty-state compact"><b>正在加载投票…</b></div>
        <div v-else class="empty-state compact">
          <span class="e-ico"><Icon name="clipboard" /></span>
          <b>本课程暂无投票</b>
        </div>
      </section>

      <section class="card">
        <header class="card-head">
          <div>
            <h2>
              抢答 <span class="chip chip-mute">{{ rushes.length }} 题</span>
            </h2>
          </div>
        </header>

        <ul v-if="rushes.length" class="activity-list">
          <li v-for="row in rushes" :key="`rush-${row.id}`" class="activity-row">
            <div class="activity-main">
              <b>{{ row.question || `抢答 #${row.id}` }}</b>
              <span class="activity-meta">
                <span class="chip" :class="statusChip(row.status)">{{
                  statusText(row.status)
                }}</span>
                <span v-if="row.winnerName" class="chip chip-ok">已抢到：{{ row.winnerName }}</span>
                <time>{{ formatTime(row.createdAt) }}</time>
              </span>
            </div>
            <div class="activity-actions">
              <button
                v-if="row.status === 'OPEN' && !row.winnerId"
                class="btn btn-primary btn-sm"
                type="button"
                :disabled="buzzingRush === row.id"
                @click="submitBuzz(row)"
              >
                {{ buzzingRush === row.id ? '抢答中…' : '抢答' }}
              </button>
              <span v-else-if="row.winnerId" class="muted">已被抢答</span>
              <span v-else class="muted">已结束</span>
            </div>
          </li>
        </ul>
        <div v-else-if="loading" class="empty-state compact"><b>正在加载抢答…</b></div>
        <div v-else class="empty-state compact">
          <span class="e-ico"><Icon name="play" /></span>
          <b>本课程暂无抢答</b>
        </div>
      </section>

      <section class="card">
        <header class="card-head">
          <div>
            <h2>
              随堂练习 <span class="chip chip-mute">{{ quizzes.length }} 次</span>
            </h2>
          </div>
        </header>

        <ul v-if="quizzes.length" class="activity-list">
          <li v-for="row in quizzes" :key="`quiz-${row.id}`" class="activity-row quiz-row">
            <div class="activity-main">
              <b>{{ row.title }}</b>
              <span class="activity-meta">
                <span class="chip" :class="statusChip(row.status)">{{
                  quizStatusText(row.status)
                }}</span>
                <span class="chip chip-mute">{{ row.questionCount }} 题</span>
                <span class="chip chip-mute"
                  >限时 {{ Math.round(row.timeLimitSeconds / 60) }} 分钟</span
                >
                <span v-if="row.submitted" class="chip chip-ok">
                  {{ row.myScore }}/{{ row.myFullScore }} 分
                </span>
                <time>{{ formatTime(row.startedAt) }}</time>
              </span>

              <div v-if="row.accepting && !row.submitted" class="quiz-questions">
                <div
                  v-for="(question, index) in row.questions"
                  :key="question.id"
                  class="quiz-question"
                >
                  <p class="quiz-stem">{{ index + 1 }}. {{ question.content }}</p>
                  <div v-if="question.type === 'TRUE_FALSE'" class="quiz-options">
                    <label class="quiz-option">
                      <input
                        v-model="quizDraft[row.id][question.id]"
                        type="radio"
                        :value="'TRUE'"
                        :name="`quiz-${row.id}-${question.id}`"
                      />
                      <span>正确</span>
                    </label>
                    <label class="quiz-option">
                      <input
                        v-model="quizDraft[row.id][question.id]"
                        type="radio"
                        :value="'FALSE'"
                        :name="`quiz-${row.id}-${question.id}`"
                      />
                      <span>错误</span>
                    </label>
                  </div>
                  <div v-else class="quiz-options">
                    <label
                      v-for="(option, optionIndex) in question.options"
                      :key="option"
                      class="quiz-option"
                    >
                      <input
                        v-model="quizDraft[row.id][question.id]"
                        :type="question.type === 'MULTIPLE_CHOICE' ? 'checkbox' : 'radio'"
                        :value="optionKey(option, optionIndex)"
                        :name="`quiz-${row.id}-${question.id}`"
                      />
                      <span>{{ option }}</span>
                    </label>
                  </div>
                </div>
              </div>

              <div v-else-if="row.submitted" class="quiz-result">
                <p class="quiz-score">得分 {{ row.myScore }}/{{ row.myFullScore }}</p>
                <p v-for="question in row.questions" :key="question.id" class="quiz-result-row">
                  <span class="chip" :class="question.correct ? 'chip-ok' : 'chip-warn'">
                    {{ question.correct ? '正确' : '错误' }}
                  </span>
                  <span>{{ question.content }}</span>
                  <span class="muted">
                    你的答案 {{ question.studentAnswer || '未答' }} · 正确答案
                    {{ question.correctAnswer }}
                  </span>
                </p>
              </div>
              <p v-else class="muted">活动已结束，未参加</p>
            </div>
            <div class="activity-actions">
              <button
                v-if="row.accepting && !row.submitted"
                class="btn btn-primary btn-sm"
                type="button"
                :disabled="submittingQuiz === row.id"
                @click="submitQuiz(row)"
              >
                {{ submittingQuiz === row.id ? '提交中…' : '交卷' }}
              </button>
              <span v-else-if="row.submitted" class="muted">已提交</span>
              <span v-else class="muted">已结束</span>
            </div>
          </li>
        </ul>
        <div v-else-if="loading" class="empty-state compact"><b>正在加载随堂练习…</b></div>
        <div v-else class="empty-state compact">
          <span class="e-ico"><Icon name="clipboard" /></span>
          <b>本课程暂无随堂练习</b>
        </div>
      </section>
    </template>
  </section>
  <CapabilityPanel title="抢答参与" :course-id="props.courseId" :action-ids="['rush-join']" />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, onMounted, ref, watch } from 'vue'
import Icon from '../../../../design/components/Icon.vue'
import interactionApi, { type StudentClassroomQuiz } from '@/features/communication/api/interaction'
import { unwrap } from '@/shared/utils/response'
import { useUi } from '../../../../design/composables/ui'

interface SignInRow {
  id: number
  title?: string
  type?: string
  status?: string
  signed?: boolean
  startedAt?: string | null
  createdAt?: string | null
}

interface VoteOption {
  id: string
  text: string
}

interface VoteRow {
  id: number
  title?: string
  description?: string
  voteMode?: string
  options?: string
  status?: string
  myChoice?: string | null
  myTextAnswer?: string | null
  startedAt?: string | null
  createdAt?: string | null
}

interface VoteResult {
  total: number
  counts: Record<string, number>
}

interface RushRow {
  id: number
  question?: string
  status?: string
  winnerId?: number | null
  winnerName?: string | null
  winnerAt?: string | null
  createdAt?: string | null
}

const props = defineProps<{ courseId: number }>()
const ui = useUi()

const signIns = ref<SignInRow[]>([])
const votes = ref<VoteRow[]>([])
const rushes = ref<RushRow[]>([])
const quizzes = ref<StudentClassroomQuiz[]>([])
const results = ref<Record<number, VoteResult>>({})
const loading = ref(false)
const error = ref('')
const submittingSign = ref<number | null>(null)
const submittingVote = ref<number | null>(null)
const buzzingRush = ref<number | null>(null)
const submittingQuiz = ref<number | null>(null)
const codeInput = ref<Record<number, string>>({})
const draft = ref<Record<number, string | string[]>>({})
const quizDraft = ref<Record<number, Record<number, string | string[]>>>({})

const openCount = computed(
  () =>
    signIns.value.filter((row) => row.status === 'ONGOING' && !row.signed).length +
    votes.value.filter((row) => row.status === 'ONGOING').length +
    rushes.value.filter((row) => row.status === 'OPEN' && !row.winnerId).length +
    quizzes.value.filter((row) => row.accepting && !row.submitted).length,
)

function errMsg(e: unknown, fallback: string): string {
  const resp = (e as { response?: { data?: { message?: string } } })?.response
  return resp?.data?.message || fallback
}

function rowList<T>(value: unknown): T[] {
  const data = unwrap<T[] | { list?: T[]; records?: T[] }>(value)
  if (Array.isArray(data)) return data
  return data?.list || data?.records || []
}

function optionsOf(row: VoteRow): VoteOption[] {
  if (!row.options) return []
  try {
    const parsed = JSON.parse(row.options)
    if (!Array.isArray(parsed)) return []
    return parsed
      .map((item, index) => {
        if (typeof item === 'string') return { id: item, text: item }
        if (item && typeof item === 'object') {
          const raw = item as Record<string, unknown>
          const id = String(raw.id ?? raw.value ?? index)
          return { id, text: String(raw.text ?? raw.label ?? id) }
        }
        return { id: String(index), text: String(item) }
      })
      .filter((item) => item.id !== '')
  } catch {
    return []
  }
}

function answered(row: VoteRow): boolean {
  return Boolean(row.myChoice || row.myTextAnswer)
}

function resultOf(row: VoteRow): VoteResult | null {
  return results.value[row.id] || null
}

function resultCount(row: VoteRow, optionId: string): number {
  return resultOf(row)?.counts?.[optionId] || 0
}

function resultPercent(row: VoteRow, optionId: string): number {
  const total = resultOf(row)?.total || 0
  if (!total) return 0
  return Math.round((resultCount(row, optionId) / total) * 100)
}

function syncDraft(rows: VoteRow[]) {
  const next: Record<number, string | string[]> = {}
  for (const row of rows) {
    const current = draft.value[row.id]
    if (current !== undefined) {
      next[row.id] = current
      continue
    }
    if (row.voteMode === 'TEXT') {
      next[row.id] = row.myTextAnswer || ''
    } else if (row.voteMode === 'MULTIPLE_CHOICE') {
      next[row.id] = parseMulti(row.myChoice)
    } else {
      next[row.id] = row.myChoice || ''
    }
  }
  draft.value = next
}

function parseMulti(value?: string | null): string[] {
  if (!value) return []
  try {
    const parsed = JSON.parse(value)
    return Array.isArray(parsed) ? parsed.map(String) : []
  } catch {
    return [value]
  }
}

async function loadResults(rows: VoteRow[]) {
  const targets = rows.filter((row) => row.status !== 'ONGOING' || answered(row))
  const pairs = await Promise.all(
    targets.map(async (row) => {
      try {
        const res = await interactionApi.getVoteResult(row.id)
        return [row.id, unwrap<VoteResult>(res)] as const
      } catch {
        return [row.id, null] as const
      }
    }),
  )
  const next: Record<number, VoteResult> = {}
  for (const [id, result] of pairs) {
    if (result) next[id] = result
  }
  results.value = next
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [signRes, voteRes, rushRes, quizRes] = await Promise.all([
      interactionApi.getStudentSignIns(props.courseId),
      interactionApi.getStudentVotes(props.courseId),
      interactionApi.getStudentRushes(props.courseId),
      interactionApi.getStudentQuizzes(props.courseId),
    ])
    signIns.value = rowList<SignInRow>(signRes)
    votes.value = rowList<VoteRow>(voteRes)
    rushes.value = rowList<RushRow>(rushRes)
    quizzes.value = rowList<StudentClassroomQuiz>(quizRes)
    syncDraft(votes.value)
    syncQuizDraft(quizzes.value)
    await loadResults(votes.value)
  } catch (e) {
    error.value = errMsg(e, '课堂活动加载失败')
  } finally {
    loading.value = false
  }
}

function syncQuizDraft(rows: StudentClassroomQuiz[]) {
  const next: Record<number, Record<number, string | string[]>> = {}
  for (const row of rows) {
    const current = quizDraft.value[row.id] || {}
    const answers: Record<number, string | string[]> = {}
    for (const question of row.questions || []) {
      const existing = current[question.id]
      if (existing !== undefined) {
        answers[question.id] = existing
      } else if (question.type === 'MULTIPLE_CHOICE') {
        answers[question.id] = []
      } else {
        answers[question.id] = ''
      }
    }
    next[row.id] = answers
  }
  quizDraft.value = next
}

function optionKey(option: string, index: number): string {
  const matched = /^\s*([A-Za-z])[.、．)）\s]/.exec(option)
  return matched ? matched[1].toUpperCase() : String.fromCharCode(65 + index)
}

async function submitQuiz(row: StudentClassroomQuiz) {
  if (submittingQuiz.value === row.id) return
  const draftRow = quizDraft.value[row.id] || {}
  const answers: Record<string, string> = {}
  for (const question of row.questions || []) {
    const value = draftRow[question.id]
    const text = Array.isArray(value) ? value.join(',') : String(value || '').trim()
    if (text) answers[String(question.id)] = text
  }
  if (!Object.keys(answers).length) {
    ui.toast('请至少作答一道题', 'danger')
    return
  }
  const elapsed = row.startedAt
    ? Math.max(0, Math.round((Date.now() - new Date(row.startedAt).getTime()) / 1000))
    : 0
  submittingQuiz.value = row.id
  try {
    const body = unwrap<{ score?: number; percentage?: number }>(
      await interactionApi.submitQuiz(row.id, { answers, timeSpent: elapsed }),
    )
    ui.toast(`已交卷：${body?.score ?? 0} 分`, 'ok')
    await load()
  } catch (e) {
    ui.toast(errMsg(e, '交卷失败'), 'danger')
  } finally {
    submittingQuiz.value = null
  }
}

function needsCode(type?: string): boolean {
  return type === 'CODE' || type === 'QR'
}

function signTypeText(type?: string): string {
  const map: Record<string, string> = {
    NORMAL: '普通签到',
    QR: '二维码签到',
    CODE: '签到码',
    GESTURE: '手势签到',
    LOCATION: '定位签到',
  }
  return map[type || ''] || '签到'
}

function voteModeText(mode?: string): string {
  const map: Record<string, string> = {
    SINGLE_CHOICE: '单选',
    MULTIPLE_CHOICE: '多选',
    TEXT: '问答',
  }
  return map[mode || ''] || '投票'
}

function statusText(status?: string): string {
  const map: Record<string, string> = {
    PENDING: '未发布',
    OPEN: '抢答中',
    ONGOING: '进行中',
    CLOSED: '已结束',
  }
  return map[status || ''] || '未知'
}

/** 随堂练习与抢答共用 OPEN/CLOSED，但语义是「进行中/已结束」，不能显示成「抢答中」。 */
function quizStatusText(status?: string): string {
  return status === 'OPEN' ? '进行中' : status === 'CLOSED' ? '已结束' : statusText(status)
}

function statusChip(status?: string): string {
  if (status === 'ONGOING' || status === 'OPEN') return 'chip-ok'
  if (status === 'PENDING') return 'chip-warn'
  return 'chip-mute'
}

function formatTime(value?: string | null): string {
  if (!value) return '时间未知'
  return String(value).replace('T', ' ').slice(0, 16)
}

function locate(): Promise<{ latitude: number; longitude: number } | null> {
  return new Promise((resolve) => {
    if (!navigator.geolocation) {
      resolve(null)
      return
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => resolve({ latitude: pos.coords.latitude, longitude: pos.coords.longitude }),
      () => resolve(null),
      { timeout: 8000 },
    )
  })
}

async function submitSign(row: SignInRow) {
  if (submittingSign.value === row.id) return
  const payload: Record<string, unknown> = {}
  if (needsCode(row.type)) {
    const code = String(codeInput.value[row.id] || '').trim()
    if (!code) {
      ui.toast('请先输入签到码', 'danger')
      return
    }
    payload.submittedCode = code
  }
  if (row.type === 'LOCATION') {
    const point = await locate()
    if (!point) {
      ui.toast('无法获取位置，请在浏览器允许定位后重试', 'danger')
      return
    }
    payload.latitude = point.latitude
    payload.longitude = point.longitude
  }
  submittingSign.value = row.id
  try {
    await interactionApi.signIn(row.id, payload)
    ui.toast('签到成功', 'ok')
    await load()
  } catch (e) {
    ui.toast(errMsg(e, '签到失败'), 'danger')
  } finally {
    submittingSign.value = null
  }
}

async function submitBuzz(row: RushRow) {
  if (buzzingRush.value === row.id) return
  buzzingRush.value = row.id
  try {
    const body = unwrap<{ winnerId?: number; winnerName?: string }>(
      await interactionApi.buzzRush(row.id),
    )
    const mine = body?.winnerId != null && Number(body.winnerId) === Number(ui.auth.user?.id)
    if (mine) {
      ui.toast('抢答成功', 'ok')
    } else if (body?.winnerName) {
      ui.toast(`手慢了，${body.winnerName} 已抢到`, 'warn')
    } else {
      ui.toast('已抢答', 'ok')
    }
    await load()
  } catch (e) {
    ui.toast(errMsg(e, '抢答失败'), 'danger')
  } finally {
    buzzingRush.value = null
  }
}

async function submitVote(row: VoteRow) {
  if (submittingVote.value === row.id) return
  const value = draft.value[row.id]
  const payload: Record<string, unknown> = {}
  if (row.voteMode === 'TEXT') {
    const text = String(value || '').trim()
    if (!text) {
      ui.toast('请先填写回答', 'danger')
      return
    }
    payload.textAnswer = text
  } else if (row.voteMode === 'MULTIPLE_CHOICE') {
    const choices = Array.isArray(value) ? value : []
    if (!choices.length) {
      ui.toast('请至少选择一个选项', 'danger')
      return
    }
    payload.choice = JSON.stringify(choices)
  } else {
    if (!value) {
      ui.toast('请先选择选项', 'danger')
      return
    }
    payload.choice = String(value)
  }
  submittingVote.value = row.id
  try {
    await interactionApi.castVote(row.id, payload)
    ui.toast('投票成功', 'ok')
    await load()
  } catch (e) {
    ui.toast(errMsg(e, '投票失败'), 'danger')
  } finally {
    submittingVote.value = null
  }
}

onMounted(load)
watch(
  () => props.courseId,
  () => load(),
)
</script>

<style scoped>
.classroom-activities {
  display: grid;
  gap: 16px;
}

.activity-list {
  list-style: none;
  margin: 0;
  padding: 0;
}

.activity-row {
  display: flex;
  gap: 16px;
  align-items: flex-start;
  justify-content: space-between;
  padding: 14px 0;
  border-top: 1px solid var(--line, #e7e9ee);
}

.activity-row:first-child {
  border-top: none;
}

.activity-main {
  display: grid;
  gap: 8px;
  min-width: 0;
}

.activity-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  color: var(--muted, #6b7280);
  font-size: 12px;
}

.activity-actions {
  display: flex;
  gap: 8px;
  align-items: center;
  flex: none;
}

.code-input {
  width: 120px;
}

.muted {
  color: var(--muted, #6b7280);
  font-size: 13px;
}

.quiz-questions {
  display: grid;
  gap: 12px;
  max-width: 640px;
}

.quiz-question {
  display: grid;
  gap: 6px;
}

.quiz-stem {
  margin: 0;
  font-size: 14px;
}

.quiz-options {
  display: grid;
  gap: 4px;
}

.quiz-option {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  color: var(--muted, #6b7280);
  font-size: 13px;
}

.quiz-result {
  display: grid;
  gap: 6px;
  max-width: 640px;
  padding: 10px 12px;
  border-radius: var(--r-card);
  background: var(--surface-2, #f6f7f9);
}

.quiz-score {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
}

.quiz-result-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin: 0;
  font-size: 13px;
}

.vote-desc {
  margin: 0;
  color: var(--muted, #6b7280);
  font-size: 13px;
}

.vote-options {
  display: grid;
  gap: 6px;
  max-width: 480px;
}

.vote-option {
  display: flex;
  gap: 8px;
  align-items: center;
  font-size: 14px;
}

.vote-result {
  display: grid;
  gap: 6px;
  max-width: 480px;
  padding: 10px 12px;
  border-radius: var(--r-card);
  background: var(--surface-2, #f6f7f9);
}

.result-line {
  display: grid;
  grid-template-columns: 96px 1fr 40px;
  gap: 8px;
  align-items: center;
  font-size: 13px;
}

.result-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.result-bar {
  height: 6px;
  border-radius: var(--r-pill);
  background: var(--line, #e7e9ee);
  overflow: hidden;
}

.result-bar i {
  display: block;
  height: 100%;
  background: var(--accent, #106f63);
}

.result-total {
  margin: 0;
  color: var(--muted, #6b7280);
  font-size: 12px;
}
</style>
