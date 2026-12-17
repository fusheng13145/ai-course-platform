<template>
  <section class="module">
    <PageHead v-if="!isCourseScope" title="题库管理">
      <template #actions>
        <button class="btn btn-ghost" :disabled="transferBusy" @click="handleImport">导入</button>
        <button class="btn btn-ghost" :disabled="transferBusy" @click="handleExport">导出</button>
        <button class="btn btn-ghost" @click="openAi">AI 出题</button>
        <button class="btn btn-primary" @click="openCreate">新建题目</button>
      </template>
    </PageHead>
    <div v-else class="course-tab-bar">
      <div>
        <h2>课程题库</h2>
      </div>
      <div class="course-tab-actions">
        <button class="btn btn-ghost" :disabled="transferBusy" @click="handleImport">导入</button>
        <button class="btn btn-ghost" :disabled="transferBusy" @click="handleExport">导出</button>
        <button class="btn btn-ghost" @click="openAi">AI 出题</button>
        <button class="btn btn-primary" @click="openCreate">新建题目</button>
      </div>
    </div>

    <div class="stat-grid kpi-grid">
      <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" role="teacher" />
    </div>

    <section class="card table-card">
      <header class="card-head">
        <div>
          <h2>题目列表</h2>
        </div>
        <span class="chip chip-mute">{{ total }} 条</span>
      </header>
      <div class="table-toolbar">
        <div class="filter-row">
          <select
            v-if="!isCourseScope"
            v-model="filters.courseId"
            class="input filter-course"
            @change="applyFilters"
          >
            <option value="">全部课程</option>
            <option v-for="course in courses" :key="course.id" :value="course.id">
              {{ course.name || course.title }}
            </option>
          </select>
          <select v-model="filters.type" class="input filter-type" @change="applyFilters">
            <option value="">全部题型</option>
            <option
              v-for="option in QUESTION_TYPE_OPTIONS"
              :key="option.value"
              :value="option.value"
            >
              {{ option.label }}
            </option>
          </select>
          <select v-model="filters.difficulty" class="input filter-diff" @change="applyFilters">
            <option value="">全部难度</option>
            <option
              v-for="option in QUESTION_DIFFICULTY_OPTIONS"
              :key="option.value"
              :value="option.value"
            >
              {{ option.label }}
            </option>
          </select>
          <label class="table-search filter-keyword">
            <Icon name="search" />
            <input
              v-model="filters.keyword"
              placeholder="搜索题干…"
              aria-label="搜索题干"
              @keyup.enter="applyFilters"
            />
          </label>
          <button class="btn btn-sm" @click="applyFilters">查询</button>
          <button class="btn btn-sm btn-ghost" @click="resetFilters">重置</button>
          <span v-if="activePointId" class="chip chip-mute">
            知识点：{{ pointName || `#${activePointId}` }}
            <button class="text-btn" type="button" @click="clearPointFilter">清除</button>
          </span>
        </div>
      </div>

      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>题干</th>
              <th class="w-96">题型</th>
              <th class="w-96">难度</th>
              <th v-if="!isCourseScope" class="w-140">所属课程</th>
              <th class="w-96">审核</th>
              <th class="w-260 th-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in questions" :key="row.id">
              <td>
                <b class="q-text">{{ questionText(row) }}</b>
              </td>
              <td>
                <span class="chip" :class="typeChipClass(row.type)">{{
                  questionTypeLabel(row.type)
                }}</span>
              </td>
              <td>
                <span class="chip" :class="difficultyChipClass(row.difficulty)">{{
                  questionDifficultyLabel(row.difficulty)
                }}</span>
              </td>
              <td v-if="!isCourseScope">{{ courseNameOf(row) }}</td>
              <td>
                <span class="chip" :class="reviewView(row).cls">{{ reviewView(row).text }}</span>
              </td>
              <td>
                <div class="row-actions">
                  <button class="text-btn" @click="openEdit(row)">编辑</button>
                  <button class="text-btn" @click="openPointBind(row)">知识点</button>
                  <button class="text-btn" @click="openTrace(row)">引用</button>
                  <button class="text-btn" @click="openReview(row)">审核</button>
                  <button class="text-btn" @click="copyRow(row)">复制</button>
                  <button class="text-btn danger" @click="removeRow(row)">删除</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-if="!loading && !questions.length" class="empty-state compact">
        <span class="e-ico"><Icon name="book" /></span>
        <b>题库暂无题目</b>
      </div>
      <div v-else-if="loading" class="empty-state compact">
        <b>正在加载题目…</b>
      </div>

      <footer class="card-foot">
        <span>第 {{ page }} / {{ pageCount }} 页 · 共 {{ total }} 条</span>
        <Pagination :page="page" :page-count="pageCount" @turn="goPage" />
      </footer>
    </section>

    <!-- 新建 / 编辑题目 -->
    <Modal v-model:open="formOpen" :title="editingId ? '编辑题目' : '新建题目'" width="760px">
      <div class="form-grid">
        <label class="field">
          <span>题型</span>
          <select v-model="form.type" class="input">
            <option
              v-for="option in QUESTION_TYPE_OPTIONS"
              :key="option.value"
              :value="option.value"
            >
              {{ option.label }}
            </option>
          </select>
        </label>
        <label class="field">
          <span>难度</span>
          <select v-model="form.difficulty" class="input">
            <option
              v-for="option in QUESTION_DIFFICULTY_OPTIONS"
              :key="option.value"
              :value="option.value"
            >
              {{ option.label }}
            </option>
          </select>
        </label>
        <label v-if="!isCourseScope" class="field span-2">
          <span>所属课程</span>
          <select v-model="form.courseId" class="input">
            <option value="">请选择课程</option>
            <option v-for="course in courses" :key="course.id" :value="course.id">
              {{ course.name || course.title }}
            </option>
          </select>
        </label>
        <label class="field span-2">
          <span>知识点（用于错题按知识点分组，可多选）</span>
          <p v-if="!form.courseId" class="academic-note">先选择课程后可勾选知识点。</p>
          <p v-else-if="kpLoading" class="academic-note">正在加载知识点…</p>
          <p v-else-if="!kpOptions.length" class="academic-note">
            该课程还没有知识点；可在「知识点管理」里创建后再回来勾选。
          </p>
          <div v-else class="kp-picker">
            <label v-for="kp in kpOptions" :key="kp.id ?? kp.name" class="kp-chip">
              <input v-model="form.knowledgePoints" type="checkbox" :value="kp.name" />
              <span>{{ kp.name }}</span>
            </label>
          </div>
        </label>
        <label class="field span-2">
          <span>题干</span>
          <textarea
            v-model="form.content"
            class="textarea"
            rows="4"
            placeholder="请输入题干内容"
          ></textarea>
        </label>
        <label v-if="isChoice" class="field span-2">
          <span>选项（至少 2 项；答案用 A/B/C 填写）</span>
          <div class="opt-list">
            <div v-for="(opt, index) in form.options" :key="index" class="opt-row">
              <span class="opt-label">{{ String.fromCharCode(65 + index) }}</span>
              <input
                v-model="form.options[index]"
                class="input"
                :placeholder="'选项 ' + String.fromCharCode(65 + index)"
                :aria-label="'选项 ' + String.fromCharCode(65 + index)"
              />
              <button
                class="text-btn"
                type="button"
                :disabled="form.options.length <= 2"
                @click="removeOption(index)"
              >
                删除
              </button>
            </div>
          </div>
          <button
            class="btn btn-ghost btn-sm"
            type="button"
            :disabled="form.options.length >= 8"
            @click="addOption"
          >
            添加选项
          </button>
        </label>
        <p v-else-if="isTrueFalse" class="academic-note span-2">
          判断题固定为「正确／错误」两个选项；参考答案填 true 或 false（也接受「正确／错误」）。
        </p>
        <label class="field span-2">
          <span>参考答案</span>
          <textarea
            v-model="form.answer"
            class="textarea"
            rows="2"
            placeholder="请输入参考答案"
          ></textarea>
        </label>
        <label class="field span-2">
          <span>解析</span>
          <textarea
            v-model="form.explanation"
            class="textarea"
            rows="3"
            placeholder="可选的解析"
          ></textarea>
        </label>
      </div>
      <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="formOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="saving" @click="saveForm">
          {{ saving ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <!-- 审核 -->
    <Modal v-model:open="reviewOpen" title="审核题目" width="520px">
      <p class="modal-text">{{ reviewRow ? questionText(reviewRow) : '' }}</p>
      <div class="form-grid">
        <label class="field span-2">
          <span>审核结论</span>
          <select v-model="reviewStatus" class="input">
            <option value="APPROVED">通过</option>
            <option value="REJECTED">驳回</option>
          </select>
        </label>
        <label class="field span-2">
          <span>审核意见</span>
          <textarea
            v-model="reviewComment"
            class="textarea"
            rows="3"
            placeholder="可选的审核意见"
          ></textarea>
        </label>
      </div>
      <template #footer>
        <button class="btn btn-ghost" @click="reviewOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="reviewing" @click="saveReview">
          {{ reviewing ? '提交中…' : '提交审核' }}
        </button>
      </template>
    </Modal>

    <!-- 题目知识点显式绑定 -->
    <Modal v-model:open="pointBindOpen" title="题目知识点" width="620px">
      <p class="modal-text">{{ pointBindRow ? questionText(pointBindRow) : '' }}</p>
      <p v-if="pointBindLoading" class="academic-note">正在加载知识点…</p>
      <template v-else>
        <input
          v-model="pointBindKeyword"
          class="input"
          placeholder="筛选知识点名称"
          aria-label="筛选知识点名称"
        />
        <p class="academic-note">
          已选 {{ pointBindSelected.length }} 个 · 共 {{ pointBindOptions.length }} 个
        </p>
        <p v-if="!pointBindOptions.length" class="academic-note">
          该课程还没有知识点；可在「知识点管理」里创建后再回来绑定。
        </p>
        <p v-else-if="!pointBindFiltered.length" class="academic-note">没有匹配的知识点。</p>
        <div v-else class="kp-picker">
          <label v-for="kp in pointBindFiltered" :key="kp.id" class="kp-chip">
            <input v-model="pointBindSelected" type="checkbox" :value="kp.id" />
            <span>{{ kp.name }}</span>
          </label>
        </div>
      </template>
      <p v-if="pointBindError" class="form-error" role="alert">{{ pointBindError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="pointBindSaving" @click="pointBindOpen = false">
          取消
        </button>
        <button
          class="btn btn-primary"
          :disabled="pointBindSaving || pointBindLoading || !pointBindLoaded"
          @click="savePointBind"
        >
          {{ pointBindSaving ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <!-- AI 出题 -->
    <Modal v-model:open="aiOpen" title="AI 出题" width="560px">
      <div class="form-grid">
        <label v-if="!isCourseScope" class="field span-2">
          <span>课程</span>
          <select v-model="aiForm.courseId" class="input">
            <option value="">请选择课程</option>
            <option v-for="course in courses" :key="course.id" :value="course.id">
              {{ course.name || course.title }}
            </option>
          </select>
        </label>
        <label class="field">
          <span>题型</span>
          <select v-model="aiForm.type" class="input">
            <option
              v-for="option in QUESTION_TYPE_OPTIONS"
              :key="option.value"
              :value="option.value"
            >
              {{ option.label }}
            </option>
          </select>
        </label>
        <label class="field">
          <span>难度</span>
          <select v-model="aiForm.difficulty" class="input">
            <option
              v-for="option in QUESTION_DIFFICULTY_OPTIONS"
              :key="option.value"
              :value="option.value"
            >
              {{ option.label }}
            </option>
          </select>
        </label>
        <label class="field span-2">
          <span>知识点（逗号分隔，可留空）</span>
          <input v-model="aiForm.points" class="input" placeholder="如：拥塞控制，子网划分" />
        </label>
      </div>
      <p class="modal-hint">AI 出题会写入题库，但不改变已发布试卷。生成失败时不会写入任何题目。</p>
      <template #footer>
        <button class="btn btn-ghost" @click="aiOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="aiBusy" @click="generate">
          {{ aiBusy ? '生成中…' : '开始生成' }}
        </button>
      </template>
    </Modal>

    <!-- 引用与版本（L1-07） -->
    <QuestionTraceModal
      v-model:open="traceOpen"
      :question-id="traceRow?.id ?? null"
      :question-label="traceRow ? questionText(traceRow) : ''"
      @restored="loadQuestions"
    />

    <!-- 确认 -->
    <Modal
      v-model:open="confirmState.open"
      :title="confirmState.title"
      width="460px"
      :close-on-backdrop="false"
    >
      <p class="modal-text">{{ confirmState.message }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="confirmState.open = false">取消</button>
        <button
          class="btn"
          :class="confirmState.danger ? 'btn-danger' : 'btn-primary'"
          :disabled="confirmState.busy"
          @click="runConfirm"
        >
          {{ confirmState.busy ? '处理中…' : confirmState.confirmText }}
        </button>
      </template>
    </Modal>
  </section>
  <CapabilityPanel
    title="题库智能与标准交换"
    :course-id="courseId || null"
    :action-ids="['ai-questions', 'variants-create', 'qti-export', 'qti-import', 'question-stats']"
  />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import {
  copyQuestion,
  createQuestion,
  deleteQuestion,
  generateByAI,
  getAllQuestions,
  getByKnowledgePoint,
  getQuestionKnowledgePoints,
  getQuestionUsages,
  replaceQuestionKnowledgePoints,
  reviewQuestion,
  updateQuestion,
} from '@/features/assessment/api/question'
import { getAllMyCourses } from '@/features/course/api/course'
import knowledgeApi from '@/features/knowledge/api/knowledge'
import { pickList, unwrap } from '@/shared/utils/response'
import { createQuestionTransfer } from '@/features/assessment/utils/questionTransfer'
import { resolveReviewStatus } from '@/features/assessment/composables/useQuestionBank'
import {
  QUESTION_DIFFICULTY_OPTIONS,
  QUESTION_TYPE_OPTIONS,
  questionDifficultyLabel,
  questionDifficultyTag,
  questionTypeLabel,
  questionTypeTag,
} from '@/shared/constants/questionTypes'
import PageHead from '../../../design/components/PageHead.vue'
import Pagination from '../../../design/components/Pagination.vue'
import Stat from '../../../design/components/Stat.vue'
import Icon from '../../../design/components/Icon.vue'
import Modal from '../../../design/components/Modal.vue'
import QuestionTraceModal from './QuestionTraceModal.vue'
import { useUi } from '../../../design/composables/ui'
import type { Metric } from '../../../app/navigation/nav'

interface QuestionRow {
  id: number
  content?: string
  stem?: string
  type?: string
  difficulty?: string
  courseId?: number
  courseName?: string
  answer?: string
  explanation?: string
  knowledgePoints?: string | null
  options?: string | null
  analysis?: string
  isActive?: boolean
  reviewStatus?: string
  [key: string]: unknown
}

interface CourseRow {
  id: number
  name?: string
  title?: string
}

const props = defineProps<{ courseId?: number; pointId?: number | null }>()
const { toast, toasts, dismissToast } = useUi()

const isCourseScope = computed(() => Number(props.courseId) > 0)
const activePointId = ref<number | null>(Number(props.pointId) > 0 ? Number(props.pointId) : null)
const allQuestions = ref<QuestionRow[]>([])
const courses = ref<CourseRow[]>([])
const loading = ref(false)
const page = ref(1)
const pageSize = ref(10)
const filters = reactive({ courseId: '', type: '', difficulty: '', keyword: '' })

/* 批量导入导出：逻辑与旧端同源于 utils/questionTransfer，提示走 toast */
let transferToastId: number | null = null
const {
  handleExport,
  handleImport,
  busy: transferBusy,
} = createQuestionTransfer({
  filters,
  fetchQuestions: loadQuestions,
  notify: {
    loading(message) {
      toast(message, 'info')
      transferToastId = toasts.value[toasts.value.length - 1]?.id ?? null
    },
    close() {
      if (transferToastId !== null) dismissToast(transferToastId)
      transferToastId = null
    },
    success(message) {
      toast(message, 'ok')
    },
    error(message) {
      toast(message, 'danger')
    },
  },
})

const formOpen = ref(false)
const editingId = ref<number | null>(null)
const saving = ref(false)
const formError = ref('')
const form = reactive({
  type: 'SINGLE_CHOICE',
  difficulty: 'MEDIUM',
  courseId: '',
  content: '',
  answer: '',
  explanation: '',
  knowledgePoints: [] as string[],
  options: ['', '', '', ''] as string[],
})

// 题目侧的知识点标签：后端 question.knowledge_points 存 JSON 数组文本，兼容逗号分隔
const kpOptions = ref<{ id?: number | string; name: string }[]>([])
const kpLoading = ref(false)
const pointName = computed(
  () => kpOptions.value.find((item) => String(item.id) === String(activePointId.value))?.name || '',
)

// correct_answers 是 MySQL JSON 列：直接发纯文本会 400（数据完整性校验失败）。
// 单答/判断存 JSON 字符串（"B"），多选存 JSON 数组（["A","C"]）。
function splitAnswers(text: string): string[] {
  return text
    .split(/[,，;；、\s]+/)
    .map((v) => v.trim())
    .filter(Boolean)
}

function encodeAnswers(type: string, text: string): string | undefined {
  const raw = text.trim()
  if (!raw) return undefined
  if (type === 'TRUE_FALSE') {
    const lower = raw.toLowerCase()
    const truthy = ['true', 't', '正确', '对', '是', '1'].includes(lower)
    const falsy = ['false', 'f', '错误', '错', '否', '0'].includes(lower)
    return JSON.stringify(truthy ? 'true' : falsy ? 'false' : raw)
  }
  if (type === 'MULTIPLE_CHOICE') return JSON.stringify(splitAnswers(raw))
  return JSON.stringify(raw)
}

function decodeAnswers(raw?: string | null): string {
  if (!raw) return ''
  const text = String(raw).trim()
  try {
    const parsed = JSON.parse(text)
    if (Array.isArray(parsed)) return parsed.map(String).join('，')
    if (typeof parsed === 'string') return parsed
    return String(parsed)
  } catch {
    return text.replace(/^"|"$/g, '')
  }
}

function parseOptionList(raw?: string | null): string[] {
  if (!raw) return ['', '', '', '']
  const text = String(raw).trim()
  let list: string[] = []
  if (text.startsWith('[')) {
    try {
      const parsed = JSON.parse(text)
      if (Array.isArray(parsed)) list = parsed.map((v) => String(v))
    } catch {
      /* 退回换行拆分 */
    }
  }
  if (!list.length) list = text.split(/\r?\n/).map((v) => v.trim())
  list = list.filter(Boolean)
  if (list.length < 2) list = list.concat(['', ''])
  return list
}

function parseKpList(raw?: string | null): string[] {
  if (!raw) return []
  const text = String(raw).trim()
  if (!text) return []
  if (text.startsWith('[')) {
    try {
      const parsed = JSON.parse(text)
      if (Array.isArray(parsed))
        return parsed
          .map(String)
          .map((v) => v.trim())
          .filter(Boolean)
    } catch {
      /* 退回分隔符拆分 */
    }
  }
  return text
    .split(/[,，;；]/)
    .map((v) => v.trim())
    .filter(Boolean)
}

const isChoice = computed(() => form.type === 'SINGLE_CHOICE' || form.type === 'MULTIPLE_CHOICE')
const isTrueFalse = computed(() => form.type === 'TRUE_FALSE')

function addOption() {
  if (form.options.length >= 8) return
  form.options.push('')
}

function removeOption(index: number) {
  if (form.options.length <= 2) return
  form.options.splice(index, 1)
}

function cleanedOptions(): string[] {
  return form.options.map((v) => v.trim()).filter(Boolean)
}

/** 选择题答案必须是选项字母；多选用逗号/顿号分隔 */
function validateChoiceAnswers(): string | null {
  const letters = form.answer
    .toUpperCase()
    .split(/[,，;；、\s]+/)
    .map((v) => v.trim())
    .filter(Boolean)
  if (!letters.length) return '选择题必须填写参考答案（用 A/B/C 表示）'
  const max = cleanedOptions().length
  const bad = letters.find((letter) => !/^[A-H]$/.test(letter) || letter.charCodeAt(0) - 64 > max)
  if (bad) return `参考答案「${bad}」超出选项范围（当前 ${max} 项）`
  return null
}

async function loadKpOptions(courseId?: string | number | null) {
  const cid = courseId ? Number(courseId) : 0
  if (!cid) {
    kpOptions.value = []
    return
  }
  kpLoading.value = true
  try {
    const body = unwrap(await knowledgeApi.getKnowledgePoints(cid))
    const list = Array.isArray(body) ? body : []
    kpOptions.value = list
      .map((item: { id?: number | string; name?: string }) => ({
        id: item.id,
        name: String(item.name || '').trim(),
      }))
      .filter((item: { name: string }) => item.name)
  } catch {
    kpOptions.value = []
  } finally {
    kpLoading.value = false
  }
}

watch(
  () => form.courseId,
  (value) => {
    void loadKpOptions(value as string | number | null)
  },
)

const reviewOpen = ref(false)
const reviewRow = ref<QuestionRow | null>(null)
const reviewStatus = ref('APPROVED')
const reviewComment = ref('')
const reviewing = ref(false)

const traceOpen = ref(false)
const traceRow = ref<QuestionRow | null>(null)

const pointBindOpen = ref(false)
const pointBindRow = ref<QuestionRow | null>(null)
const pointBindOptions = ref<{ id: number | string; name: string }[]>([])
const pointBindSelected = ref<Array<number | string>>([])
const pointBindKeyword = ref('')
const pointBindLoading = ref(false)
const pointBindLoaded = ref(false)
const pointBindSaving = ref(false)
const pointBindError = ref('')
const pointBindFiltered = computed(() => {
  const keyword = pointBindKeyword.value.trim().toLowerCase()
  return keyword
    ? pointBindOptions.value.filter((item) => item.name.toLowerCase().includes(keyword))
    : pointBindOptions.value
})

async function openPointBind(row: QuestionRow) {
  if (!row.courseId) {
    toast('题目未归属课程，无法绑定知识点', 'danger')
    return
  }
  pointBindOpen.value = true
  pointBindRow.value = row
  pointBindError.value = ''
  pointBindSelected.value = []
  pointBindOptions.value = []
  pointBindKeyword.value = ''
  pointBindLoading.value = true
  pointBindLoaded.value = false
  try {
    const [pointsBody, boundBody] = await Promise.all([
      knowledgeApi.getKnowledgePoints(row.courseId),
      getQuestionKnowledgePoints(row.id),
    ])
    const rawPoints = unwrap(pointsBody)
    const points: Array<{ id?: number | string; name?: string }> = Array.isArray(rawPoints)
      ? rawPoints
      : []
    pointBindOptions.value = points
      .map((item) => ({
        id: item.id,
        name: String(item.name || '').trim(),
      }))
      .filter((item): item is { id: number | string; name: string } => {
        return item.id !== undefined && Boolean(item.name)
      })
    const rawBound = unwrap(boundBody)
    const bound: Array<{ id?: number | string }> = Array.isArray(rawBound) ? rawBound : []
    pointBindSelected.value = bound
      .map((item) => item.id)
      .filter((id: number | string | undefined): id is number | string => id !== undefined)
    pointBindLoaded.value = true
  } catch {
    pointBindError.value = '知识点加载失败，请稍后重试'
  } finally {
    pointBindLoading.value = false
  }
}

async function savePointBind() {
  const row = pointBindRow.value
  if (!row || pointBindSaving.value || !pointBindLoaded.value) return
  pointBindSaving.value = true
  pointBindError.value = ''
  try {
    await replaceQuestionKnowledgePoints(row.id, pointBindSelected.value)
    toast('知识点绑定已保存', 'ok')
    pointBindOpen.value = false
    await loadQuestions()
  } catch {
    pointBindError.value = '保存失败，请稍后重试'
  } finally {
    pointBindSaving.value = false
  }
}

const aiOpen = ref(false)
const aiBusy = ref(false)
const aiForm = reactive({ courseId: '', type: 'SINGLE_CHOICE', difficulty: 'MEDIUM', points: '' })

const confirmState = reactive({
  open: false,
  title: '',
  message: '',
  confirmText: '确认',
  danger: true,
  busy: false,
  action: null as null | (() => Promise<void>),
})

const pageCount = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
const filteredQuestions = computed(() => {
  const scopeId = isCourseScope.value ? Number(props.courseId) : 0
  const filterCourseId = Number(filters.courseId) || 0
  const keyword = filters.keyword.trim().toLowerCase()
  return allQuestions.value.filter((row) => {
    const rowCourseId = Number(row.courseId) || 0
    if (scopeId && rowCourseId && rowCourseId !== scopeId) return false
    if (filterCourseId && rowCourseId !== filterCourseId) return false
    if (filters.type && row.type !== filters.type) return false
    if (filters.difficulty && row.difficulty !== filters.difficulty) return false
    if (keyword && !questionText(row).toLowerCase().includes(keyword)) return false
    return true
  })
})
const total = computed(() => filteredQuestions.value.length)
const questions = computed(() =>
  filteredQuestions.value.slice((page.value - 1) * pageSize.value, page.value * pageSize.value),
)
const pendingCount = computed(
  () => filteredQuestions.value.filter((row) => resolveReviewStatus(row) === 'PENDING').length,
)
const approvedCount = computed(
  () => filteredQuestions.value.filter((row) => resolveReviewStatus(row) === 'APPROVED').length,
)
const rejectedCount = computed(
  () => filteredQuestions.value.filter((row) => resolveReviewStatus(row) === 'REJECTED').length,
)
const metrics = computed<Metric[]>(() => [
  {
    label: '题目',
    value: total.value,
    unit: '道',
    note: '当前筛选',
    icon: 'book',
  },
  {
    label: '待审核',
    value: pendingCount.value,
    unit: '道',
    note: '当前筛选',
    icon: 'clock',
    tone: 'warn',
  },
  {
    label: '已通过',
    value: approvedCount.value,
    unit: '道',
    note: '当前筛选',
    icon: 'check',
    tone: 'ok',
  },
  {
    label: '已驳回',
    value: rejectedCount.value,
    unit: '道',
    note: '当前筛选',
    icon: 'alert',
  },
])

function errMsg(error: unknown, fallback: string): string {
  const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
  return message || fallback
}

function questionText(row: QuestionRow): string {
  return String(row.content || row.stem || '—')
}

function courseNameOf(row: QuestionRow): string {
  if (row.courseName) return row.courseName
  const course = courses.value.find((item) => item.id === Number(row.courseId))
  return course?.name || course?.title || '—'
}

const CHIP_MAP: Record<string, string> = {
  primary: 'chip-info',
  success: 'chip-ok',
  warning: 'chip-warn',
  danger: 'chip-danger',
  info: 'chip-mute',
}

function typeChipClass(type?: string): string {
  return CHIP_MAP[questionTypeTag(type)] || 'chip-mute'
}
function difficultyChipClass(difficulty?: string): string {
  return CHIP_MAP[questionDifficultyTag(difficulty)] || 'chip-mute'
}
function reviewView(row: QuestionRow): { text: string; cls: string } {
  const status = resolveReviewStatus(row)
  if (status === 'APPROVED') return { text: '已通过', cls: 'chip-ok' }
  if (status === 'REJECTED') return { text: '已驳回', cls: 'chip-danger' }
  return { text: '待审核', cls: 'chip-warn' }
}

async function loadCourses() {
  try {
    const response = await getAllMyCourses()
    const list = Array.isArray(response) ? response : pickList(unwrap(response))
    courses.value = (list || []) as CourseRow[]
  } catch {
    courses.value = []
  }
}

async function loadQuestions() {
  loading.value = true
  try {
    const list = activePointId.value
      ? await getByKnowledgePoint(activePointId.value)
      : await getAllQuestions(isCourseScope.value ? { courseId: Number(props.courseId) } : {})
    const rows = (Array.isArray(list) ? list : pickList(unwrap(list))) as QuestionRow[]
    const owned = new Set(courses.value.map((course) => Number(course.id)))
    allQuestions.value = isCourseScope.value
      ? rows
      : rows.filter((row) => !row.courseId || owned.has(Number(row.courseId)))
  } catch (error) {
    allQuestions.value = []
    toast(errMsg(error, '题目列表加载失败'), 'danger')
  } finally {
    loading.value = false
  }
}

function applyFilters() {
  page.value = 1
}

function resetFilters() {
  filters.type = ''
  filters.difficulty = ''
  filters.keyword = ''
  filters.courseId = isCourseScope.value ? String(props.courseId) : ''
  activePointId.value = null
  applyFilters()
  void loadQuestions()
}

function clearPointFilter() {
  activePointId.value = null
  applyFilters()
  void loadQuestions()
}

function goPage(delta: number) {
  const next = page.value + delta
  if (next < 1 || next > pageCount.value) return
  page.value = next
}

function resetForm() {
  Object.assign(form, {
    type: 'SINGLE_CHOICE',
    difficulty: 'MEDIUM',
    courseId: isCourseScope.value ? String(props.courseId) : '',
    content: '',
    answer: '',
    explanation: '',
    knowledgePoints: [],
    options: ['', '', '', ''],
  })
  formError.value = ''
}

function openCreate() {
  editingId.value = null
  resetForm()
  formOpen.value = true
}

function openEdit(row: QuestionRow) {
  editingId.value = row.id
  Object.assign(form, {
    type: row.type || 'SINGLE_CHOICE',
    difficulty: row.difficulty || 'MEDIUM',
    courseId: String(row.courseId ?? (isCourseScope.value ? props.courseId : '') ?? ''),
    content: row.content || row.stem || '',
    answer: decodeAnswers(String(row.correctAnswers ?? row.answer ?? '')),
    explanation: row.explanation || row.analysis || '',
    knowledgePoints: parseKpList(row.knowledgePoints),
    options: parseOptionList(row.options),
  })
  formError.value = ''
  formOpen.value = true
}

async function saveForm() {
  if (isChoice.value) {
    if (cleanedOptions().length < 2) {
      formError.value = '选择题至少需要 2 个非空选项'
      return
    }
    const answerIssue = validateChoiceAnswers()
    if (answerIssue) {
      formError.value = answerIssue
      return
    }
  }
  if (!form.content.trim()) {
    formError.value = '请填写题干'
    return
  }
  if (!isCourseScope.value && !form.courseId) {
    formError.value = '请选择所属课程'
    return
  }
  saving.value = true
  formError.value = ''
  try {
    const payload = {
      type: form.type,
      difficulty: form.difficulty,
      courseId: form.courseId ? Number(form.courseId) : undefined,
      content: form.content.trim(),
      // 后端 Question 实体字段是 correctAnswers；旧端一直发 answer，答案其实没落库。
      // 该列是 JSON 类型，必须编码后再发，否则 400（数据完整性校验失败）。
      correctAnswers: encodeAnswers(form.type, form.answer),
      explanation: form.explanation.trim(),
      // 新建留空即不写；编辑时用空 JSON 数组显式清空（后端约定 [] = 无标签）
      knowledgePoints: form.knowledgePoints.length
        ? JSON.stringify(form.knowledgePoints)
        : editingId.value
          ? '[]'
          : undefined,
      options: isChoice.value
        ? JSON.stringify(cleanedOptions())
        : isTrueFalse.value
          ? JSON.stringify(['正确', '错误'])
          : editingId.value
            ? ''
            : undefined,
    }
    if (editingId.value) await updateQuestion(editingId.value, payload)
    else await createQuestion(payload)
    toast(editingId.value ? '题目已更新' : '题目已创建', 'ok')
    formOpen.value = false
    await loadQuestions()
  } catch (error) {
    formError.value = errMsg(error, '保存失败')
  } finally {
    saving.value = false
  }
}

function askConfirm(options: {
  title: string
  message: string
  confirmText?: string
  danger?: boolean
  action: () => Promise<void>
}) {
  Object.assign(confirmState, {
    open: true,
    title: options.title,
    message: options.message,
    confirmText: options.confirmText || '确认',
    danger: options.danger !== false,
    busy: false,
    action: options.action,
  })
}

async function runConfirm() {
  if (!confirmState.action) return
  confirmState.busy = true
  try {
    await confirmState.action()
    confirmState.open = false
  } catch (error) {
    toast(errMsg(error, '操作失败'), 'danger')
  } finally {
    confirmState.busy = false
  }
}

function copyRow(row: QuestionRow) {
  askConfirm({
    title: '复制题目',
    message: `将复制「${questionText(row)}」到同一课程题库。`,
    confirmText: '复制',
    danger: false,
    action: async () => {
      await copyQuestion(row.id)
      toast('题目已复制', 'ok')
      await loadQuestions()
    },
  })
}

function openTrace(row: QuestionRow) {
  traceRow.value = row
  traceOpen.value = true
}

interface UsageSummary {
  total: number
  taskCount: number
  chapterQuizCount: number
  examPaperCount: number
  items: Array<{ sourceTitle?: string }>
}

async function removeRow(row: QuestionRow) {
  // 删除前先看影响面（L1-07）：被引用时由前端给出分解并阻断，后端同样有 400 闸
  let usages: UsageSummary | null = null
  try {
    usages = unwrap<UsageSummary>(await getQuestionUsages(row.id)) ?? null
  } catch {
    // 引用读取失败时不阻塞：后端 assertDeletable 会兜住
  }
  if (usages && usages.total > 0) {
    const names = usages.items
      .map((item) => item.sourceTitle)
      .filter(Boolean)
      .slice(0, 3)
      .join('、')
    askConfirm({
      title: '无法删除',
      message: `该题被 ${usages.total} 处引用（作业 ${usages.taskCount} / 章节测验 ${usages.chapterQuizCount} / 试卷 ${usages.examPaperCount}）${names ? `：${names}` : ''}。请先在对应作业、测验或试卷中移除后再删除。`,
      confirmText: '知道了',
      danger: false,
      action: async () => {},
    })
    return
  }
  askConfirm({
    title: '删除题目',
    message: `删除「${questionText(row)}」后不可恢复；已引用该题的试卷可能受到影响。`,
    confirmText: '删除',
    action: async () => {
      await deleteQuestion(row.id)
      toast('题目已删除', 'ok')
      await loadQuestions()
    },
  })
}

function openReview(row: QuestionRow) {
  reviewRow.value = row
  reviewStatus.value = 'APPROVED'
  reviewComment.value = ''
  reviewOpen.value = true
}

async function saveReview() {
  if (!reviewRow.value) return
  reviewing.value = true
  try {
    await reviewQuestion(reviewRow.value.id, {
      status: reviewStatus.value,
      comment: reviewComment.value,
    })
    toast('审核已提交', 'ok')
    reviewOpen.value = false
    await loadQuestions()
  } catch (error) {
    toast(errMsg(error, '审核失败'), 'danger')
  } finally {
    reviewing.value = false
  }
}

function openAi() {
  aiForm.courseId = isCourseScope.value ? String(props.courseId) : filters.courseId
  aiForm.type = filters.type || 'SINGLE_CHOICE'
  aiForm.difficulty = filters.difficulty || 'MEDIUM'
  aiForm.points = ''
  aiOpen.value = true
}

async function generate() {
  if (!isCourseScope.value && !aiForm.courseId) {
    toast('请选择课程', 'warn')
    return
  }
  aiBusy.value = true
  try {
    const names = aiForm.points
      .split(/[,，\s]+/)
      .map((item) => item.trim())
      .filter(Boolean)
    await generateByAI({
      courseId: aiForm.courseId ? Number(aiForm.courseId) : undefined,
      type: aiForm.type,
      difficulty: aiForm.difficulty,
      knowledgePointNames: names,
    })
    toast('AI 出题完成', 'ok')
    aiOpen.value = false
    await loadQuestions()
  } catch (error) {
    toast(errMsg(error, 'AI 生成失败'), 'danger')
  } finally {
    aiBusy.value = false
  }
}

watch(
  () => props.courseId,
  (value) => {
    filters.courseId = Number(value) > 0 ? String(value) : ''
    activePointId.value = null
    page.value = 1
    void loadQuestions()
  },
)

watch(
  () => props.pointId,
  (value) => {
    const id = Number(value)
    activePointId.value = id > 0 ? id : null
    page.value = 1
    void loadQuestions()
  },
)

onMounted(async () => {
  filters.courseId = isCourseScope.value ? String(props.courseId) : ''
  await loadCourses()
  await Promise.all([loadQuestions(), loadKpOptions(props.courseId)])
})
</script>

<style scoped>
.opt-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.opt-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.opt-label {
  width: 18px;
  text-align: center;
  color: var(--ink-3);
  font-size: 12px;
}
.opt-row .input {
  flex: 1;
}
.kp-picker {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 12px;
  max-height: 132px;
  overflow: auto;
}
.kp-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--ink-2);
}
.filter-course,
.filter-type,
.filter-diff {
  height: 34px;
  width: auto;
  min-width: 116px;
  padding: 0 8px;
  font-size: 12px;
}
.filter-keyword {
  flex: 1;
  min-width: 180px;
}
.q-text {
  display: block;
  max-width: 360px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 550;
}
@media (max-width: 720px) {
  .q-text {
    max-width: 200px;
  }
}
</style>
