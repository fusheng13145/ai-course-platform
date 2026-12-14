<template>
  <div class="tq">
    <div class="tq-head">
      <span class="tq-title">题目</span>
      <span class="tq-meta">已选 {{ selected.length }} 题 · 共 {{ totalScore }} 分</span>
      <span class="tq-space"></span>
      <button class="btn btn-sm btn-ghost" type="button" @click="toggleBank">
        {{ bankOpen ? '收起题库' : '从题库选择' }}
      </button>
      <button class="btn btn-sm btn-ghost" type="button" @click="toggleDraft">
        {{ draftOpen ? '收起新建' : '新建题目' }}
      </button>
    </div>

    <p v-if="!selected.length" class="tq-empty"><b>未挂题目</b></p>
    <ol v-else class="tq-selected">
      <li v-for="(row, index) in selected" :key="row.id" class="tq-row">
        <span class="chip chip-mute">{{ kindLabel(questionKind(row)) }}</span>
        <span class="tq-stem">{{ index + 1 }}. {{ row.content }}</span>
        <span class="tq-score">{{ scoreText(row.score) }} 分</span>
        <button
          class="btn btn-sm btn-ghost"
          type="button"
          :disabled="index === 0"
          @click="move(index, -1)"
        >
          上移
        </button>
        <button
          class="btn btn-sm btn-ghost"
          type="button"
          :disabled="index === selected.length - 1"
          @click="move(index, 1)"
        >
          下移
        </button>
        <button class="btn btn-sm btn-ghost" type="button" @click="remove(row.id)">移除</button>
      </li>
    </ol>

    <!-- 题库选择 -->
    <div v-if="bankOpen" class="tq-panel">
      <div class="tq-filters">
        <input v-model="keyword" class="input" placeholder="搜索题干关键词" />
        <select v-model="typeFilter" class="input">
          <option value="">全部题型</option>
          <option v-for="type in TYPE_OPTIONS" :key="type.value" :value="type.value">
            {{ type.label }}
          </option>
        </select>
      </div>
      <p v-if="bankLoading" class="hint">正在加载题库…</p>
      <p v-else-if="bankError" class="form-error">{{ bankError }}</p>
      <p v-else-if="!filteredBank.length" class="hint"><b>题库暂无匹配题目</b></p>
      <ul v-else class="tq-bank">
        <li v-for="row in filteredBank" :key="row.id">
          <button
            type="button"
            class="tq-bank-row"
            :class="{ 'is-picked': pickedIds.includes(row.id) }"
            :aria-pressed="pickedIds.includes(row.id)"
            @click="togglePick(row)"
          >
            <span class="chip chip-mute">{{ kindLabel(questionKind(row)) }}</span>
            <span class="tq-stem">{{ row.content }}</span>
            <span class="tq-score">{{ scoreText(row.score) }} 分</span>
          </button>
        </li>
      </ul>
    </div>

    <!-- 新建题目：选择题绑定固定答案、可关联知识图谱；简答题录题干与解析 -->
    <div v-if="draftOpen" class="tq-panel">
      <div class="form-grid">
        <label class="field">
          <span>题型</span>
          <select v-model="draft.type" class="input">
            <option v-for="type in TYPE_OPTIONS" :key="type.value" :value="type.value">
              {{ type.label }}
            </option>
          </select>
        </label>
        <label class="field">
          <span>分值</span>
          <input v-model.number="draft.score" class="input" type="number" min="1" max="100" />
        </label>
        <label class="field span-2">
          <span>题干 *</span>
          <textarea
            v-model="draft.content"
            class="textarea"
            rows="2"
            placeholder="请输入题干"
          ></textarea>
        </label>

        <template v-if="needsOptions">
          <label v-if="draft.type !== 'TRUE_FALSE'" class="field span-2">
            <span>选项（每行一个）</span>
            <textarea
              v-model="draft.optionsText"
              class="textarea"
              rows="4"
              placeholder="每行一个选项，字母编号自动生成"
            ></textarea>
          </label>
          <div class="field span-2">
            <span>正确答案 *</span>
            <div class="tq-answers">
              <button
                v-for="option in draftOptions"
                :key="option.key"
                type="button"
                class="tq-answer"
                :class="{ 'is-picked': draft.answers.includes(option.key) }"
                :aria-pressed="draft.answers.includes(option.key)"
                @click="toggleAnswer(option.key)"
              >
                <span class="tq-option-key">{{ option.key }}</span>
                <span>{{ option.text }}</span>
              </button>
            </div>
          </div>
        </template>

        <label class="field span-2">
          <span>解析</span>
          <textarea
            v-model="draft.explanation"
            class="textarea"
            rows="2"
            placeholder="判分后展示给学生的解析"
          ></textarea>
        </label>

        <div class="field span-2">
          <span>关联知识点（知识图谱）</span>
          <p v-if="!knowledgePoints.length" class="hint">本课程暂无知识点</p>
          <div v-else class="tq-answers">
            <button
              v-for="point in knowledgePoints"
              :key="point.id"
              type="button"
              class="tq-answer"
              :class="{ 'is-picked': draft.knowledgePoints.includes(point.name) }"
              :aria-pressed="draft.knowledgePoints.includes(point.name)"
              @click="toggleKnowledge(point.name)"
            >
              <span>{{ point.name }}</span>
            </button>
          </div>
        </div>
      </div>
      <p v-if="draftError" class="form-error">{{ draftError }}</p>
      <div class="tq-actions">
        <button class="btn btn-sm btn-ghost" type="button" @click="draftOpen = false">取消</button>
        <button
          class="btn btn-sm btn-primary"
          type="button"
          :disabled="draftSaving"
          @click="createDraft"
        >
          {{ draftSaving ? '保存中…' : '保存并加入作业' }}
        </button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
// 作业题目编辑器：题库选择 + 新建题目（选择题绑定固定答案、可关联知识图谱；简答题录题干与解析）
import { computed, reactive, ref, watch } from 'vue'
import questionApi from '@/features/assessment/api/question'
import knowledgeApi from '@/features/knowledge/api/knowledge'
import { unwrap } from '@/shared/utils/response'
import logger from '@/shared/utils/logger'
import { kindLabel, questionKind, scoreText } from '@/shared/utils/assignmentQuestions'

interface QuestionRow {
  id: number
  type: string
  content: string
  options: string | null
  score: number | string | null
  knowledgePoints?: string | null
}

const props = defineProps<{
  courseId: number | string
  modelValue: number[]
}>()

const emit = defineEmits<{ (e: 'update:modelValue', value: number[]): void }>()

const TYPE_OPTIONS = [
  { value: 'SINGLE_CHOICE', label: '单选题' },
  { value: 'MULTIPLE_CHOICE', label: '多选题' },
  { value: 'TRUE_FALSE', label: '判断题' },
  { value: 'ESSAY', label: '简答题' },
] as const

/** 已选题目（按作业内顺序），行数据来自题库或详情补齐 */
const selected = ref<QuestionRow[]>([])
const cache = new Map<number, QuestionRow>()
const pickedIds = computed(() => selected.value.map((row) => row.id))
const totalScore = computed(() =>
  selected.value.reduce((sum, row) => sum + (Number(row.score) || 0), 0),
)

/* ---------------- 题库 ---------------- */
const bankOpen = ref(false)
const bankLoading = ref(false)
const bankError = ref('')
const bankRows = ref<QuestionRow[]>([])
const keyword = ref('')
const typeFilter = ref('')

const filteredBank = computed(() =>
  bankRows.value.filter((row) => {
    if (typeFilter.value && String(row.type || '').toUpperCase() !== typeFilter.value) return false
    const word = keyword.value.trim()
    return !word || String(row.content || '').includes(word)
  }),
)

function toRow(raw: Record<string, unknown>): QuestionRow | null {
  const id = Number(raw.id)
  if (!Number.isFinite(id)) return null
  return {
    id,
    type: String(raw.type ?? ''),
    content: String(raw.content ?? ''),
    options: (raw.options as string | null) ?? null,
    score: raw.score as number | string | null,
    knowledgePoints: (raw.knowledgePoints as string | null) ?? null,
  }
}

async function loadBank() {
  bankLoading.value = true
  bankError.value = ''
  try {
    const rows = (await questionApi.getAllQuestions({ courseId: props.courseId })) as Record<
      string,
      unknown
    >[]
    bankRows.value = (Array.isArray(rows) ? rows : [])
      .map(toRow)
      .filter((row): row is QuestionRow => row !== null)
    for (const row of bankRows.value) cache.set(row.id, row)
  } catch (error) {
    logger.error('加载题库失败', error)
    bankError.value = '题库加载失败，请稍后重试'
    bankRows.value = []
  } finally {
    bankLoading.value = false
  }
}

function toggleBank() {
  bankOpen.value = !bankOpen.value
  if (bankOpen.value && !bankRows.value.length) void loadBank()
}

/* ---------------- 新建题目 ---------------- */
const draftOpen = ref(false)
const draftSaving = ref(false)
const draftError = ref('')
const knowledgePoints = ref<Array<{ id: number; name: string }>>([])
const draft = reactive({
  type: 'SINGLE_CHOICE' as string,
  score: 10,
  content: '',
  optionsText: '',
  answers: [] as string[],
  explanation: '',
  knowledgePoints: [] as string[],
})

const needsOptions = computed(() => draft.type !== 'ESSAY')

const draftOptions = computed(() => {
  if (draft.type === 'TRUE_FALSE') {
    return [
      { key: '对', text: '正确' },
      { key: '错', text: '错误' },
    ]
  }
  return draft.optionsText
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean)
    .map((text, index) => ({
      key: 'ABCDEFGH'[index] || String(index + 1),
      text: text.replace(/^[A-Ha-h][.、．:：]\s*/, ''),
    }))
})

async function loadKnowledgePoints() {
  try {
    const body = unwrap<Record<string, unknown>[]>(
      await knowledgeApi.getKnowledgePoints(props.courseId),
    )
    const rows = Array.isArray(body) ? body : []
    knowledgePoints.value = rows
      .map((row) => ({
        id: Number(row.id),
        name: String(row.name ?? row.title ?? '').trim(),
      }))
      .filter((row) => Number.isFinite(row.id) && row.name)
  } catch (error) {
    logger.warn('加载知识点失败，题目可先不关联图谱', error)
    knowledgePoints.value = []
  }
}

function toggleDraft() {
  draftOpen.value = !draftOpen.value
  if (draftOpen.value && !knowledgePoints.value.length) void loadKnowledgePoints()
}

function toggleAnswer(key: string) {
  if (draft.type === 'MULTIPLE_CHOICE') {
    const next = new Set(draft.answers)
    if (next.has(key)) next.delete(key)
    else next.add(key)
    draft.answers = [...next].sort()
    return
  }
  draft.answers = [key]
}

function toggleKnowledge(name: string) {
  const next = new Set(draft.knowledgePoints)
  if (next.has(name)) next.delete(name)
  else next.add(name)
  draft.knowledgePoints = [...next]
}

function resetDraft() {
  draft.type = 'SINGLE_CHOICE'
  draft.score = 10
  draft.content = ''
  draft.optionsText = ''
  draft.answers = []
  draft.explanation = ''
  draft.knowledgePoints = []
  draftError.value = ''
}

async function createDraft() {
  const content = draft.content.trim()
  if (!content) {
    draftError.value = '请填写题干'
    return
  }
  if (needsOptions.value && draftOptions.value.length < 2) {
    draftError.value = '选择题至少需要两个选项'
    return
  }
  if (needsOptions.value && !draft.answers.length) {
    draftError.value = '请绑定正确答案'
    return
  }
  draftSaving.value = true
  draftError.value = ''
  try {
    // 题库 JSON 列契约：options / knowledgePoints 是 JSON 数组文本，correctAnswers 是 JSON 文本
    const payload: Record<string, unknown> = {
      courseId: props.courseId,
      type: draft.type,
      content,
      score: Number(draft.score) || 10,
      explanation: draft.explanation.trim() || null,
      knowledgePoints: JSON.stringify(draft.knowledgePoints),
      isActive: true,
    }
    if (needsOptions.value) {
      payload.options = JSON.stringify(
        draftOptions.value.map((option) => `${option.key}. ${option.text}`),
      )
      payload.correctAnswers =
        draft.type === 'MULTIPLE_CHOICE'
          ? JSON.stringify(draft.answers)
          : JSON.stringify(draft.answers[0])
    }
    const created = unwrap<Record<string, unknown>>(await questionApi.createQuestion(payload))
    const row = toRow({ ...payload, ...(created ?? {}) })
    if (!row) throw new Error('题目创建结果异常')
    cache.set(row.id, row)
    bankRows.value = [row, ...bankRows.value]
    append(row)
    resetDraft()
    draftOpen.value = false
  } catch (error) {
    logger.error('创建题目失败', error)
    draftError.value = '题目创建失败，请检查内容后重试'
  } finally {
    draftSaving.value = false
  }
}

/* ---------------- 已选顺序 ---------------- */
function emitIds() {
  emit(
    'update:modelValue',
    selected.value.map((row) => row.id),
  )
}

function append(row: QuestionRow) {
  if (selected.value.some((item) => item.id === row.id)) return
  selected.value = [...selected.value, row]
  emitIds()
}

function togglePick(row: QuestionRow) {
  if (selected.value.some((item) => item.id === row.id)) {
    remove(row.id)
    return
  }
  append(row)
}

function remove(id: number) {
  selected.value = selected.value.filter((row) => row.id !== id)
  emitIds()
}

function move(index: number, step: number) {
  const target = index + step
  if (target < 0 || target >= selected.value.length) return
  const next = [...selected.value]
  const [row] = next.splice(index, 1)
  next.splice(target, 0, row)
  selected.value = next
  emitIds()
}

/** 外部 ids → 已选行：命中缓存直接用，未命中的按详情补齐。 */
async function syncFromIds(ids: number[]) {
  const missing = ids.filter((id) => !cache.has(id))
  if (missing.length) {
    const rows = await Promise.all(
      missing.map(async (id) => {
        try {
          const detail = unwrap<Record<string, unknown>>(await questionApi.getQuestionById(id))
          const row = toRow({ ...(detail ?? {}), id })
          if (row) cache.set(id, row)
          return row
        } catch (error) {
          logger.warn('题目详情加载失败', error)
          return null
        }
      }),
    )
    void rows
  }
  selected.value = ids.map((id) => cache.get(id)).filter((row): row is QuestionRow => Boolean(row))
}

watch(
  () => props.modelValue,
  (ids) => {
    const current = selected.value.map((row) => row.id)
    if (ids.length === current.length && ids.every((id, index) => id === current[index])) return
    void syncFromIds(ids ?? [])
  },
  { immediate: true },
)
</script>

<style scoped>
.tq {
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  padding: 12px 14px;
}
.tq-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.tq-title {
  font-size: var(--fs-ui);
  font-weight: 600;
  color: var(--ink);
}
.tq-meta {
  font-size: var(--fs-compact);
  color: var(--ink-3);
}
.tq-space {
  flex: 1;
}
.tq-empty {
  margin: 10px 0 0;
  color: var(--ink-3);
  font-size: var(--fs-ui);
}
.tq-selected {
  display: grid;
  gap: 6px;
  margin: 10px 0 0;
  padding: 0;
  list-style: none;
}
.tq-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
}
.tq-stem {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--ink-2);
  font-size: var(--fs-ui);
}
.tq-score {
  flex: none;
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: var(--fs-compact);
}
.tq-panel {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px solid var(--line-soft);
}
.tq-filters {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
}
.tq-filters .input {
  flex: 1;
  min-width: 0;
}
.tq-filters select.input {
  flex: none;
  width: 132px;
}
.tq-bank {
  display: grid;
  gap: 6px;
  max-height: 260px;
  overflow-y: auto;
  margin: 0;
  padding: 0;
  list-style: none;
}
.tq-bank-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 6px 8px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  text-align: left;
}
.tq-bank-row:hover {
  border-color: var(--accent);
}
.tq-bank-row.is-picked {
  border-color: var(--accent);
  background: var(--accent-soft);
}
.tq-answers {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.tq-answer {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  color: var(--ink-2);
  font-size: var(--fs-ui);
}
.tq-answer:hover {
  border-color: var(--accent);
}
.tq-answer.is-picked {
  border-color: var(--accent);
  background: var(--accent-soft);
  color: var(--ink);
}
.tq-option-key {
  display: inline-grid;
  place-items: center;
  min-width: 18px;
  height: 18px;
  border: 1px solid var(--line);
  border-radius: var(--r-circle);
  color: var(--ink-2);
  font-family: var(--font-mono);
  font-size: var(--fs-compact);
}
.tq-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 10px;
}
</style>
