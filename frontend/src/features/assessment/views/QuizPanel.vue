<template>
  <section class="card table-card">
    <header class="card-head">
      <div>
        <h2>随堂练习列表</h2>
      </div>
      <div class="course-tab-actions">
        <button class="btn btn-ghost" @click="load">刷新</button>
        <button class="btn btn-primary" @click="openCreate">发起随堂练习</button>
      </div>
    </header>

    <div v-if="rows.length" class="table-wrap">
      <table>
        <thead>
          <tr>
            <th>标题</th>
            <th class="w-80">题数</th>
            <th class="w-96">状态</th>
            <th class="w-140">已交 / 应到</th>
            <th class="w-96">平均分</th>
            <th class="w-160">发起时间</th>
            <th class="w-220 th-actions">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(row, index) in rows" :key="rowKey(row, index)">
            <td>
              <b class="i-text">{{ row.title || `随堂练习 #${row.id}` }}</b>
            </td>
            <td>{{ row.questionCount }}</td>
            <td>
              <span class="chip" :class="statusChip(row.status)">{{ statusText(row.status) }}</span>
            </td>
            <td>{{ row.submittedCount ?? 0 }} / {{ row.totalCount ?? 0 }}</td>
            <td>{{ row.averageScore ?? '—' }}</td>
            <td>{{ fmt(row.startedAt) || '—' }}</td>
            <td>
              <div class="row-actions">
                <button class="text-btn" @click="openDistribution(row)">分布</button>
                <button
                  v-if="String(row.status) === 'OPEN'"
                  class="text-btn danger"
                  @click="askClose(row)"
                >
                  结束
                </button>
                <span v-else class="muted-text">已结束</span>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <div v-else-if="loading" class="empty-state compact"><b>正在加载随堂练习…</b></div>
    <div v-else class="empty-state compact">
      <span class="e-ico"><Icon name="clipboard" /></span>
      <b>{{ error ? '随堂练习未能加载' : '暂无随堂练习，点击「发起随堂练习」' }}</b>
    </div>

    <Modal v-model:open="createOpen" title="发起随堂练习" width="760px">
      <div class="form-grid">
        <label class="field">
          <span>练习标题</span>
          <input v-model="form.title" class="input" placeholder="如：第4章随堂练习" />
        </label>
        <label class="field">
          <span>限时（分钟）</span>
          <input
            v-model.number="form.timeLimitMinutes"
            class="input"
            type="number"
            min="1"
            max="30"
          />
        </label>
        <div class="field span-2">
          <TaskQuestionPicker v-model="form.questionIds" :course-id="courseId ?? ''" />
        </div>
      </div>
      <p class="modal-hint">
        只支持客观题；默认不计入成绩方案，需在「成绩方案」中配置「随堂练习」来源后生效。
      </p>
      <p v-if="formError" class="form-error">{{ formError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="createOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="submitting" @click="submitCreate">
          {{ submitting ? '提交中…' : '发起' }}
        </button>
      </template>
    </Modal>

    <Modal
      v-model:open="distOpen"
      :title="distribution ? `随堂练习分布 · ${distribution.title}` : '随堂练习分布'"
      width="620px"
    >
      <div v-if="distLoading" class="empty-state compact"><b>正在加载分布…</b></div>
      <template v-else-if="distribution">
        <div class="course-tab-actions">
          <span class="chip chip-ok">已交 {{ distribution.submittedCount }}</span>
          <span class="chip chip-mute">未交 {{ distribution.notSubmittedCount }}</span>
          <span class="chip chip-mute">应到 {{ distribution.totalCount }}</span>
          <span class="chip chip-ok">平均 {{ distribution.averagePercentage ?? '—' }}%</span>
        </div>
        <div class="table-wrap quiz-dist-table">
          <table>
            <thead>
              <tr>
                <th>分数段</th>
                <th>人数</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="bucket in distribution.buckets" :key="bucket.label">
                <td>{{ bucket.label }}</td>
                <td>{{ bucket.count }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="table-wrap quiz-dist-table">
          <table>
            <thead>
              <tr>
                <th>题目</th>
                <th class="w-96">作答</th>
                <th class="w-96">答对</th>
                <th class="w-96">正确率</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="question in distribution.questions" :key="question.id">
                <td>{{ question.content }}</td>
                <td>{{ question.answeredCount }}</td>
                <td>{{ question.correctCount }}</td>
                <td>{{ question.correctRate }}%</td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
      <div v-else class="empty-state compact"><b>暂无分布数据</b></div>
      <template #footer>
        <button class="btn btn-ghost" @click="distOpen = false">关闭</button>
      </template>
    </Modal>

    <Modal v-model:open="confirm.open" :title="confirm.title" width="460px">
      <p class="modal-text">{{ confirm.text }}</p>
      <p v-if="confirm.note" class="modal-hint">{{ confirm.note }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="confirm.open = false">取消</button>
        <button class="btn btn-danger" :disabled="confirm.busy" @click="runConfirm">确定</button>
      </template>
    </Modal>
  </section>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import Modal from '../../../design/components/Modal.vue'
import Icon from '../../../design/components/Icon.vue'
import TaskQuestionPicker from '../../course/views/tabs/TaskQuestionPicker.vue'
import { useUi } from '../../../design/composables/ui'
import interactionApi, { type ClassroomQuizDistribution } from '@/features/communication/api/interaction'
import { unwrap } from '@/shared/utils/response'
import logger from '@/shared/utils/logger'

const props = defineProps<{ courseId?: number | string }>()
const emit = defineEmits<{ count: [number] }>()
const { toast } = useUi()

const rows = ref<Record<string, unknown>[]>([])
const loading = ref(false)
const error = ref('')
const createOpen = ref(false)
const submitting = ref(false)
const formError = ref('')
const form = ref<{ title: string; timeLimitMinutes: number; questionIds: number[] }>({
  title: '',
  timeLimitMinutes: 5,
  questionIds: [],
})
const distOpen = ref(false)
const distLoading = ref(false)
const distribution = ref<ClassroomQuizDistribution | null>(null)
const confirm = reactive({
  open: false,
  title: '结束随堂练习',
  text: '',
  note: '',
  busy: false,
  action: null as null | (() => Promise<void>),
})

function rowKey(row: Record<string, unknown>, index: number): string {
  return `quiz-${row.id ?? index}`
}

function fmt(value: unknown): string {
  if (!value) return ''
  const text = String(value)
  return text.length >= 16 ? text.slice(0, 16).replace('T', ' ') : text
}

function statusText(status: unknown): string {
  return status === 'OPEN' ? '进行中' : status === 'CLOSED' ? '已结束' : '未知'
}

function statusChip(status: unknown): string {
  return status === 'OPEN' ? 'chip-ok' : 'chip-mute'
}

async function load() {
  if (!props.courseId) {
    rows.value = []
    emit('count', 0)
    return
  }
  loading.value = true
  error.value = ''
  try {
    const list = unwrap(await interactionApi.getQuizList(props.courseId)) as
      Record<string, unknown>[] | undefined
    rows.value = Array.isArray(list) ? list : []
    emit('count', rows.value.length)
  } catch (err) {
    rows.value = []
    error.value = 'load'
    emit('count', 0)
    logger.error('加载随堂练习失败', err)
  } finally {
    loading.value = false
  }
}

function openCreate() {
  formError.value = ''
  form.value = { title: '', timeLimitMinutes: 5, questionIds: [] }
  createOpen.value = true
}

async function submitCreate() {
  if (!form.value.title.trim()) {
    formError.value = '请输入练习标题'
    return
  }
  if (!form.value.questionIds.length) {
    formError.value = '请至少选择 1 道题'
    return
  }
  if (!props.courseId) {
    formError.value = '请先选择课程'
    return
  }
  submitting.value = true
  try {
    await interactionApi.createQuiz({
      courseId: props.courseId,
      title: form.value.title.trim(),
      questionIds: form.value.questionIds,
      timeLimitSeconds: form.value.timeLimitMinutes * 60,
    })
    toast('随堂练习已发起', 'ok')
    createOpen.value = false
    await load()
  } catch (err) {
    formError.value = '发起随堂练习失败，请稍后重试'
    logger.error('发起随堂练习失败', err)
  } finally {
    submitting.value = false
  }
}

function askClose(row: Record<string, unknown>) {
  confirm.title = '结束随堂练习'
  confirm.text = `确定结束「${row.title || `随堂练习 #${row.id}`}」？结束后学生不能继续作答，已交卷成绩进入成绩方案来源。`
  confirm.note = '结束后暂不支持重新开启'
  confirm.action = async () => {
    try {
      await interactionApi.closeQuiz(row.id as number | string)
      toast('已结束', 'ok')
      await load()
    } catch (err) {
      toast('结束失败，请稍后重试', 'danger')
      logger.error('结束随堂练习失败', err)
    }
  }
  confirm.open = true
}

async function runConfirm() {
  if (!confirm.action || confirm.busy) return
  confirm.busy = true
  try {
    await confirm.action()
    confirm.open = false
  } finally {
    confirm.busy = false
  }
}

async function openDistribution(row: Record<string, unknown>) {
  distribution.value = null
  distOpen.value = true
  distLoading.value = true
  try {
    distribution.value =
      unwrap<ClassroomQuizDistribution>(
        await interactionApi.getQuizDistribution(row.id as number | string),
      ) ?? null
  } catch (err) {
    logger.error('加载随堂练习分布失败', err)
    toast('分布加载失败', 'danger')
  } finally {
    distLoading.value = false
  }
}

watch(
  () => props.courseId,
  () => {
    rows.value = []
    error.value = ''
    void load()
  },
)
onMounted(load)
</script>

<style scoped>
.quiz-dist-table {
  margin-top: 12px;
}
</style>
