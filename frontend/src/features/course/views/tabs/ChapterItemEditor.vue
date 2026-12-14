<template>
  <div class="cie">
    <header class="cie-head">
      <h3>
        任务点 <span class="chip chip-mute">{{ items.length }}</span>
      </h3>
      <div class="cie-add" role="group" aria-label="添加任务点">
        <button
          v-for="type in ADDABLE"
          :key="type.value"
          class="btn btn-sm"
          type="button"
          :disabled="loading"
          @click="openCreate(type.value)"
        >
          <Icon :name="ITEM_TYPE_ICON[type.value]" cls="cie-add-icon" />
          {{ type.label }}
        </button>
      </div>
    </header>

    <div v-if="error" class="callout danger" role="alert">
      <span>{{ error }}</span>
      <button class="btn btn-sm" type="button" :disabled="loading" @click="load">重试</button>
    </div>
    <p v-else-if="loading && !items.length" class="cie-empty">任务点加载中…</p>
    <p v-else-if="!items.length" class="cie-empty"><b>本章还没有任务点</b></p>
    <ol v-else class="cie-list">
      <li
        v-for="(item, index) in items"
        :key="item.id"
        class="cie-row"
        :class="{ 'is-busy': busyId === item.id }"
      >
        <span class="cie-order">{{ index + 1 }}</span>
        <Icon :name="ITEM_TYPE_ICON[item.itemType] || 'file'" cls="cie-type-icon" />
        <button class="cie-title" type="button" @click="openEdit(item)">{{ item.title }}</button>
        <span class="chip chip-mute">{{ ITEM_TYPE_LABEL[item.itemType] || item.itemType }}</span>
        <span
          v-if="item.fromLegacyContent"
          class="chip chip-mute"
          title="由章节旧版正文迁入；编辑会回写旧正文，删除会清空旧正文"
        >
          旧版正文
        </span>
        <label class="cie-check">
          <input
            type="checkbox"
            :checked="item.isTaskPoint"
            :disabled="taskPointForced(item) || busyId === item.id"
            @change="quickSave(item, { isTaskPoint: !item.isTaskPoint })"
          />
          任务点
        </label>
        <span class="cie-condition">{{ completionCondition(item) }}</span>
        <label class="cie-check">
          <input
            type="checkbox"
            :checked="item.isPublished"
            :disabled="busyId === item.id"
            @change="quickSave(item, { isPublished: !item.isPublished })"
          />
          发布
        </label>
        <span class="cie-stat">
          {{ item.completedCount }}/{{ studentCount }} 人完成{{
            item.completionRate ? ` · ${item.completionRate}%` : ''
          }}
        </span>
        <span class="cie-actions">
          <button class="text-btn" type="button" @click="openCompletion(item)">完成明细</button>
          <button class="text-btn" type="button" :disabled="index === 0" @click="move(index, -1)">
            上移
          </button>
          <button
            class="text-btn"
            type="button"
            :disabled="index === items.length - 1"
            @click="move(index, 1)"
          >
            下移
          </button>
          <button class="text-btn" type="button" @click="openEdit(item)">编辑</button>
          <button class="text-btn danger" type="button" @click="askRemove(item)">删除</button>
        </span>
      </li>
    </ol>

    <Modal
      v-model:open="modal.open"
      :title="modal.id ? '编辑任务点' : `添加${modal.label}`"
      width="680px"
    >
      <div class="form-grid">
        <label class="field span-2">
          <span>标题</span>
          <input
            v-model="form.title"
            class="input"
            maxlength="255"
            placeholder="留空则取资料 / 作业名"
          />
        </label>

        <label v-if="form.itemType === 'PAGE'" class="field span-2">
          <span>正文（支持 HTML）</span>
          <textarea v-model="form.content" class="textarea" rows="8"></textarea>
        </label>

        <label
          v-if="form.itemType === 'VIDEO' || form.itemType === 'DOCUMENT'"
          class="field span-2"
        >
          <span>{{ form.itemType === 'VIDEO' ? '视频资料' : '文档资料' }}</span>
          <select v-model="form.resourceId" class="input">
            <option value="">请选择</option>
            <option v-for="res in resourceOptions" :key="res.id" :value="res.id">
              {{ res.fileName }}
            </option>
          </select>
        </label>

        <template v-if="form.itemType === 'QUIZ'">
          <div class="field span-2">
            <span>题目（已选 {{ form.questionIds.length }} 题 · 满分 {{ quizFullScore }}）</span>
            <div class="cie-picker">
              <p v-if="!questionOptions.length" class="cie-empty">
                <b>题库里还没有可自动判分的题</b>
              </p>
              <label v-for="question in questionOptions" :key="question.id" class="cie-pick">
                <input v-model="form.questionIds" type="checkbox" :value="question.id" />
                <span class="cie-pick-text">{{ question.content }}</span>
                <template v-if="form.questionIds.includes(question.id)">
                  <input
                    v-model.number="form.questionScores[question.id]"
                    class="input cie-score"
                    type="number"
                    min="1"
                    max="100"
                    :aria-label="`第 ${question.id} 题分值`"
                  />
                  <span class="cie-pick-unit">分</span>
                </template>
              </label>
            </div>
          </div>
          <label class="field">
            <span>最多次数（0 为不限）</span>
            <input
              v-model.number="form.maxAttempts"
              class="input"
              type="number"
              min="0"
              max="100"
            />
          </label>
          <label class="field">
            <span>限时（分钟，0 为不限）</span>
            <input v-model.number="form.timeLimit" class="input" type="number" min="0" max="600" />
          </label>
        </template>

        <label v-if="form.itemType === 'ASSIGNMENT'" class="field span-2">
          <span>作业</span>
          <select v-model="form.taskId" class="input">
            <option value="">请选择</option>
            <option v-for="task in taskOptions" :key="task.id" :value="task.id">
              {{ task.title }}
            </option>
          </select>
        </label>

        <label v-if="hasThreshold" class="field">
          <span>{{ form.itemType === 'VIDEO' ? '观看比例（50–100%）' : '停留秒数' }}</span>
          <input
            v-model.number="form.requiredValue"
            class="input"
            type="number"
            :min="form.itemType === 'VIDEO' ? 50 : 1"
            :max="form.itemType === 'VIDEO' ? 100 : 3600"
          />
        </label>
        <label v-if="!taskPointForced(form)" class="field cie-check cie-check-field">
          <input v-model="form.isTaskPoint" type="checkbox" />
          计入任务点
        </label>
        <label class="field cie-check cie-check-field">
          <input v-model="form.isPublished" type="checkbox" />
          发布
        </label>
      </div>
      <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
      <template #footer>
        <button class="btn btn-ghost" type="button" @click="modal.open = false">取消</button>
        <button class="btn btn-primary" type="button" :disabled="saving" @click="save">
          {{ saving ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <Modal v-model:open="confirmOpen" title="删除任务点" width="460px">
      <p class="modal-text">
        确定删除「{{ target?.title }}」？学生在这项任务点上的完成记录会一并删除。<template
          v-if="target?.fromLegacyContent"
          >章节的旧版正文也会一并清空。</template
        >
      </p>
      <template #footer>
        <button class="btn btn-ghost" type="button" @click="confirmOpen = false">取消</button>
        <button class="btn btn-danger" type="button" :disabled="saving" @click="remove">
          {{ saving ? '删除中…' : '删除' }}
        </button>
      </template>
    </Modal>

    <ChapterCompletionDrawer
      v-model:open="completion.open"
      :item-id="completion.id"
      :item-title="completion.title"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import Modal from '../../../../design/components/Modal.vue'
import Icon from '../../../../design/components/Icon.vue'
import ChapterCompletionDrawer from './ChapterCompletionDrawer.vue'
import chapterApi, { type ChapterItemSavePayload } from '@/features/course/api/chapter'
import questionApi from '@/features/assessment/api/question'
import taskApi from '@/features/assessment/api/task'
import { useUi } from '../../../../design/composables/ui'
import { unwrap } from '@/shared/utils/response'
import {
  completionCondition,
  isVideoItem,
  ITEM_TYPE_ICON,
  ITEM_TYPE_LABEL,
  normalizeChapterItems,
  type OutlineItem,
} from '@/shared/utils/chapterOutline'

/**
 * 教师端章节任务点编排（学习通式）：一章一个任务点清单，增 / 改 / 删 / 排序 / 任务点与发布开关。
 * 修改走整条覆盖：每次保存都回传完整任务点，未带的可空字段在服务端会被清空。
 */
const ADDABLE = ['PAGE', 'VIDEO', 'DOCUMENT', 'QUIZ', 'ASSIGNMENT'].map((value) => ({
  value,
  label: ITEM_TYPE_LABEL[value],
}))

const props = defineProps<{
  courseId: number
  chapterId: number
  resources: Array<{ id: number | string; fileName?: string; fileType?: string }>
}>()
const emit = defineEmits<{ changed: [] }>()
const { toast } = useUi()

interface ResourceOption {
  id: number
  fileName: string
}
interface QuestionOption {
  id: number
  content: string
  score: number
}
interface TaskOption {
  id: number
  title: string
}

const items = ref<OutlineItem[]>([])
const studentCount = ref(0)
const loading = ref(false)
const error = ref('')
const busyId = ref<number | null>(null)
const saving = ref(false)
const formError = ref('')
const questionOptions = ref<QuestionOption[]>([])
const taskOptions = ref<TaskOption[]>([])

const modal = reactive({ open: false, id: null as number | null, label: '' })
const form = reactive({
  itemType: 'PAGE',
  title: '',
  content: '',
  resourceId: '' as '' | number,
  taskId: '' as '' | number,
  questionIds: [] as number[],
  questionScores: {} as Record<string, number>,
  maxAttempts: 0,
  timeLimit: 0,
  isTaskPoint: false,
  requiredValue: 0,
  isPublished: true,
})

const confirmOpen = ref(false)
const target = ref<OutlineItem | null>(null)
const completion = reactive({ open: false, id: null as number | null, title: '' })

/** 打开某任务点的完成明细抽屉（只读名单；归档后仍可查看与导出）。 */
function openCompletion(item: OutlineItem): void {
  completion.id = Number(item.id)
  completion.title = item.title || `任务点 #${item.id}`
  completion.open = true
}

const hasThreshold = computed(
  () => form.itemType === 'VIDEO' || form.itemType === 'PAGE' || form.itemType === 'DOCUMENT',
)

/** 章节测验与作业以提交为完成条件，必须计入任务点，教师不能关掉。 */
function taskPointForced(item: { itemType: string }): boolean {
  return item.itemType === 'QUIZ' || item.itemType === 'ASSIGNMENT'
}

const resourceOptions = computed<ResourceOption[]>(() =>
  props.resources
    .filter(
      (res) =>
        isVideoItem({
          itemType: 'VIDEO',
          fileType: res.fileType ?? null,
          fileName: res.fileName ?? null,
        }) ===
        (form.itemType === 'VIDEO'),
    )
    .map((res) => ({ id: Number(res.id), fileName: String(res.fileName || `资料 #${res.id}`) })),
)

const quizFullScore = computed(() =>
  form.questionIds.reduce((sum, id) => sum + (Number(form.questionScores[id]) || 0), 0).toFixed(1),
)

async function load() {
  if (!props.chapterId) return
  loading.value = true
  error.value = ''
  try {
    const payload = normalizeChapterItems(unwrap(await chapterApi.getChapterItems(props.chapterId)))
    items.value = payload.items
    studentCount.value = payload.studentCount
  } catch {
    error.value = '任务点加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function loadOptions() {
  try {
    const rows = await questionApi.getAllQuestions({ courseId: props.courseId })
    questionOptions.value = (Array.isArray(rows) ? rows : [])
      .filter((row) => row && row.id != null && row.isActive !== false && row.type)
      .filter((row) =>
        [
          'SINGLE',
          'SINGLE_CHOICE',
          'MULTIPLE',
          'MULTIPLE_CHOICE',
          'JUDGE',
          'TRUE_FALSE',
          'FILL_BLANK',
          'FILL',
          'BLANK',
        ].includes(String(row.type).toUpperCase().trim()),
      )
      .map((row) => ({
        id: Number(row.id),
        content: String(row.content || ''),
        score: Number(row.score) || 5,
      }))
  } catch {
    questionOptions.value = []
  }
  try {
    const rows = await taskApi.getAllTasks({ courseId: props.courseId })
    taskOptions.value = (Array.isArray(rows) ? rows : [])
      .filter((row) => row && row.id != null)
      .map((row) => ({ id: Number(row.id), title: String(row.title || `作业 #${row.id}`) }))
  } catch {
    taskOptions.value = []
  }
}

function resetForm(type: string) {
  form.itemType = type
  form.title = ''
  form.content = ''
  form.resourceId = ''
  form.taskId = ''
  form.questionIds = []
  form.questionScores = {}
  form.maxAttempts = 0
  form.timeLimit = 0
  form.isTaskPoint = type === 'VIDEO'
  form.requiredValue = type === 'VIDEO' ? 90 : 60
  form.isPublished = true
  formError.value = ''
}

function openCreate(type: string) {
  if (!questionOptions.value.length || !taskOptions.value.length) void loadOptions()
  resetForm(type)
  modal.id = null
  modal.label = ITEM_TYPE_LABEL[type]
  modal.open = true
}

function openEdit(item: OutlineItem) {
  if (!questionOptions.value.length || !taskOptions.value.length) void loadOptions()
  resetForm(item.itemType)
  form.title = item.title
  form.content = item.content
  form.resourceId = item.resourceId ?? ''
  form.taskId = item.taskId ?? ''
  form.questionIds = [...item.questionIds]
  form.questionScores = { ...item.questionScores }
  form.maxAttempts = item.maxAttempts
  form.timeLimit = item.timeLimit ?? 0
  form.isTaskPoint = item.isTaskPoint
  form.requiredValue = item.requiredValue ?? (item.itemType === 'VIDEO' ? 90 : 60)
  form.isPublished = item.isPublished
  modal.id = item.id
  modal.label = ITEM_TYPE_LABEL[item.itemType] || item.itemType
  modal.open = true
}

/** 把表单 / 既有任务点整理成服务端的整条覆盖载荷。 */
function payloadOf(source: typeof form, orderIndex?: number): ChapterItemSavePayload {
  const type = source.itemType
  const isQuiz = type === 'QUIZ'
  return {
    itemType: type,
    title: source.title.trim(),
    content: type === 'PAGE' ? source.content : null,
    resourceId: type === 'VIDEO' || type === 'DOCUMENT' ? source.resourceId || null : null,
    taskId: type === 'ASSIGNMENT' ? source.taskId || null : null,
    questionIds: isQuiz ? [...source.questionIds] : undefined,
    questionScores: isQuiz
      ? Object.fromEntries(
          source.questionIds
            .filter(
              (id) =>
                Number.isFinite(Number(source.questionScores[id])) &&
                Number(source.questionScores[id]) > 0,
            )
            .map((id) => [String(id), Number(source.questionScores[id])]),
        )
      : undefined,
    maxAttempts: isQuiz ? Math.max(0, Number(source.maxAttempts) || 0) : 0,
    timeLimit: isQuiz ? Math.max(0, Number(source.timeLimit) || 0) : 0,
    isTaskPoint: taskPointForced({ itemType: type }) || source.isTaskPoint,
    requiredValue:
      type === 'VIDEO' || type === 'PAGE' || type === 'DOCUMENT'
        ? Number(source.requiredValue)
        : null,
    orderIndex,
    isPublished: source.isPublished,
  }
}

function validate(): string {
  if (form.itemType === 'VIDEO' || form.itemType === 'DOCUMENT') {
    if (!form.resourceId) return '请选择资料'
  }
  if (form.itemType === 'ASSIGNMENT' && !form.taskId) return '请选择作业'
  if (form.itemType === 'QUIZ') {
    if (!form.questionIds.length) return '章节测验至少选择一道题'
    if (form.questionIds.length > 100) return '章节测验最多 100 题'
  }
  return ''
}

async function save() {
  const problem = validate()
  if (problem) {
    formError.value = problem
    return
  }
  const editing = items.value.find((item) => item.id === modal.id)
  saving.value = true
  formError.value = ''
  try {
    if (modal.id) {
      await chapterApi.updateChapterItem(modal.id, payloadOf(form, editing?.orderIndex))
    } else {
      await chapterApi.createChapterItem(props.chapterId, payloadOf(form))
    }
    modal.open = false
    toast(modal.id ? '任务点已更新' : '任务点已添加', 'ok')
    await load()
    emit('changed')
  } catch (raw) {
    const message = (raw as { message?: string })?.message
    formError.value = message || '保存失败，请稍后重试'
  } finally {
    saving.value = false
  }
}

/** 行内开关（任务点 / 发布）：其余字段原样回传，避免整条覆盖时被清空。 */
async function quickSave(item: OutlineItem, patch: Partial<typeof form>) {
  busyId.value = item.id
  try {
    await chapterApi.updateChapterItem(
      item.id,
      payloadOf(
        {
          ...form,
          itemType: item.itemType,
          title: item.title,
          content: item.content,
          resourceId: item.resourceId ?? '',
          taskId: item.taskId ?? '',
          questionIds: item.questionIds,
          questionScores: item.questionScores,
          maxAttempts: item.maxAttempts,
          timeLimit: item.timeLimit ?? 0,
          isTaskPoint: item.isTaskPoint,
          requiredValue: item.requiredValue ?? 0,
          isPublished: item.isPublished,
          ...patch,
        },
        item.orderIndex,
      ),
    )
    await load()
    emit('changed')
  } catch {
    toast('保存失败，请稍后重试', 'danger')
  } finally {
    busyId.value = null
  }
}

async function move(index: number, delta: number) {
  const targetIndex = index + delta
  const next = [...items.value]
  const [row] = next.splice(index, 1)
  next.splice(targetIndex, 0, row)
  items.value = next
  try {
    await chapterApi.reorderChapterItems(
      props.chapterId,
      next.map((item, order) => ({ id: item.id, orderIndex: order })),
    )
    emit('changed')
  } catch {
    toast('排序保存失败', 'danger')
    await load()
  }
}

function askRemove(item: OutlineItem) {
  target.value = item
  confirmOpen.value = true
}

async function remove() {
  if (!target.value) return
  saving.value = true
  try {
    await chapterApi.deleteChapterItem(target.value.id)
    confirmOpen.value = false
    toast('任务点已删除', 'ok')
    await load()
    emit('changed')
  } catch {
    toast('删除失败，请稍后重试', 'danger')
  } finally {
    saving.value = false
  }
}

watch(
  () => form.questionIds,
  (ids) => {
    // 勾选题目的同时补上缺省分值：优先取题目自身分值，没有则按 5 分
    ids.forEach((id) => {
      if (!(id in form.questionScores)) {
        form.questionScores[id] =
          questionOptions.value.find((question) => question.id === id)?.score ?? 5
      }
    })
  },
  { deep: true },
)

watch(() => props.chapterId, load, { immediate: true })
</script>

<style scoped>
.cie {
  display: grid;
  gap: 8px;
}
.cie-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.cie-head h3 {
  margin: 0;
  font-size: 13px;
  font-weight: 600;
}
.cie-add {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.cie-add-icon {
  width: 12px;
  height: 12px;
}
.cie-list {
  display: grid;
  gap: 4px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.cie-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  min-height: 36px;
  padding: 4px 8px;
  border: 1px solid var(--line-soft);
  border-radius: var(--r-ctl);
  background: var(--surface);
  font-size: 13px;
}
.cie-row.is-busy {
  opacity: 0.6;
}
.cie-order {
  display: inline-grid;
  place-items: center;
  width: 20px;
  height: 20px;
  flex: none;
  border-radius: var(--r-circle);
  background: var(--surface-2);
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: 12px;
}
.cie-type-icon {
  width: 13px;
  height: 13px;
  flex: none;
  color: var(--ink-3);
}
.cie-title {
  min-width: 0;
  padding: 0;
  border: 0;
  background: none;
  color: var(--ink);
  font: inherit;
  font-weight: 600;
  text-align: left;
  cursor: pointer;
}
.cie-title:hover {
  color: var(--accent);
}
.cie-check {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--ink-2);
  font-size: 12px;
  white-space: nowrap;
}
.cie-check-field {
  flex-direction: row;
  align-self: end;
  padding-bottom: 8px;
}
.cie .field.cie-check-field {
  flex-direction: row;
  align-items: center;
  gap: 6px;
}
.cie-condition,
.cie-stat {
  color: var(--ink-3);
  font-size: 12px;
  white-space: nowrap;
}
.cie-actions {
  display: flex;
  gap: 10px;
  margin-left: auto;
}
.cie-empty {
  margin: 0;
  color: var(--ink-3);
  font-size: 12px;
}
.cie-picker {
  display: grid;
  max-height: 260px;
  gap: 4px;
  overflow: auto;
  padding: 6px 8px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
}
.cie-pick {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}
.cie-pick-text {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cie .input.cie-score {
  width: 72px;
  flex: none;
}
.cie-pick-unit {
  color: var(--ink-3);
  font-size: 12px;
}
</style>
