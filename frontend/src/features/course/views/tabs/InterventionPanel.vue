<template>
  <section class="card intervention-panel" aria-label="学情干预">
    <header class="card-head">
      <div>
        <h2>
          学情干预
          <span v-if="statusFilter !== 'CLOSED' && openCount" class="chip chip-warn"
            >{{ openCount }} 待跟进</span
          >
        </h2>
      </div>
      <div class="panel-actions">
        <select v-model="statusFilter" class="input" aria-label="筛选状态" @change="loadRecords">
          <option value="OPEN">待跟进</option>
          <option value="CLOSED">已关闭</option>
          <option value="">全部</option>
        </select>
        <label v-if="statusFilter !== 'CLOSED'" class="due-toggle">
          <input v-model="dueOnly" type="checkbox" @change="loadRecords" />
          只看待复核
        </label>
        <button
          class="btn btn-sm"
          type="button"
          :disabled="!selectableStudents.length"
          @click="openCreate"
        >
          发起干预
        </button>
      </div>
    </header>

    <p v-if="error" class="callout danger">{{ error }}</p>

    <section v-if="classWeak?.weakPoints?.length" class="class-weak" aria-label="班级共性薄弱">
      <div class="class-weak-head">
        <b>班级共性薄弱知识点</b>
        <span class="academic-note">
          已评估 {{ classWeak.evaluatedStudentCount }}/{{ classWeak.approvedStudentCount }} 人
        </span>
      </div>
      <ul class="class-weak-list">
        <li v-for="point in classWeak.weakPoints.slice(0, 3)" :key="point.knowledgePointId">
          <div class="row-main">
            <b>{{ point.name }}</b>
            <span class="chip chip-warn">{{ point.weakStudentCount }} 人薄弱</span>
            <span v-if="point.weakRatio != null" class="academic-note">{{ point.weakRatio }}%</span>
            <span v-if="point.avgMastery != null" class="academic-note">
              均分 {{ point.avgMastery }}
            </span>
          </div>
          <p class="row-note">{{ point.suggestedIntervention }}</p>
          <p v-if="point.commonCauses?.length" class="academic-note">
            共性错因：{{ point.commonCauses.map((c) => `${c.label}(${c.count})`).join('、') }}
          </p>
          <div class="row-actions">
            <button
              class="btn btn-sm"
              type="button"
              :disabled="!selectableStudents.length"
              @click="openCreateForPoint(point)"
            >
              按此薄弱点发起加练
            </button>
          </div>
        </li>
      </ul>
    </section>

    <div v-else-if="loading && !records.length" class="empty-state compact">
      <b>正在加载干预记录…</b>
    </div>
    <p v-else-if="!records.length" class="empty-state compact">
      <b>还没有干预记录</b>
    </p>
    <ul v-else class="intervention-list">
      <li v-for="row in records" :key="row.id" class="intervention-row">
        <div class="row-main">
          <b>{{ row.studentName || '学生' }}</b>
          <span class="chip" :class="riskTone(row.riskLevel)">{{ riskLabel(row.riskLevel) }}</span>
          <span class="chip chip-mute">{{ actionLabel(row.actionType) }}</span>
          <span v-if="row.overdue" class="chip chip-warn">已到复核时间</span>
        </div>
        <p class="row-note">{{ row.note || '未填写说明' }}</p>
        <div class="row-meta">
          <span>复核 {{ day(row.followUpAt) }}</span>
          <span v-if="row.practiceQuestionIds?.length"
            >加练 {{ row.practiceQuestionIds.length }} 题</span
          >
          <span v-if="row.status === 'CLOSED'">结论：{{ row.conclusion || '—' }}</span>
        </div>
        <div class="row-actions">
          <button
            v-if="row.status === 'OPEN'"
            class="btn btn-sm"
            type="button"
            @click="openClose(row)"
          >
            填写结论并关闭
          </button>
          <span v-else class="chip chip-ok">已关闭</span>
        </div>
      </li>
    </ul>

    <Modal v-model:open="createOpen" title="发起学情干预" width="620px">
      <div class="form-grid">
        <label class="field">
          <span>学生</span>
          <select v-model.number="form.studentId" class="input">
            <option :value="0">选择学生</option>
            <option
              v-for="student in selectableStudents"
              :key="student.studentId"
              :value="student.studentId"
            >
              {{ student.studentName || student.studentNo || student.studentId }} ·
              {{ riskLabel(student.riskTier) }} {{ student.riskScore }} 分
            </option>
          </select>
        </label>
        <label class="field">
          <span>干预方式</span>
          <select v-model="form.actionType" class="input">
            <option value="NOTICE">站内提醒</option>
            <option value="MEETING">约面谈</option>
            <option value="PRACTICE">派加练题</option>
          </select>
        </label>
        <label class="field">
          <span>复核日期</span>
          <input v-model="form.followUpDate" class="input" type="date" />
        </label>
        <label class="field field-wide">
          <span>说明（学生可见）</span>
          <textarea
            v-model="form.note"
            class="input"
            rows="3"
            placeholder="例如：本周先补齐第 3 章任务点，遇到卡点来办公室。"
          ></textarea>
        </label>
      </div>
      <template #footer>
        <button class="btn btn-ghost" type="button" @click="createOpen = false">取消</button>
        <button class="btn" type="button" :disabled="saving" @click="submitCreate">
          {{ saving ? '提交中…' : '发起' }}
        </button>
      </template>
    </Modal>

    <Modal v-model:open="closeOpen" title="关闭干预" width="520px">
      <p class="close-target">
        {{ closeTarget?.studentName || '学生' }} ·
        {{ actionLabel(closeTarget?.actionType) }}
      </p>
      <p v-if="closeRetest" class="close-retest">
        <template v-if="closeRetest.hasEvidence">
          再测证据：干预后练习 {{ closeRetest.practiceCount }} 次、答对
          {{ closeRetest.correctCount }} 次
          <template v-if="closeRetest.lastPracticedAt">
            · 最近 {{ day(closeRetest.lastPracticedAt) }}
          </template>
        </template>
        <template v-else>再测证据：干预发起后暂无练习记录</template>
      </p>
      <label class="field">
        <span>复核结论</span>
        <textarea
          v-model="conclusion"
          class="input"
          rows="4"
          placeholder="例如：已面谈，任务点补齐到 80%，下周继续观察。"
        ></textarea>
      </label>
      <template #footer>
        <button class="btn btn-ghost" type="button" @click="closeOpen = false">取消</button>
        <button class="btn" type="button" :disabled="saving" @click="submitClose">
          {{ saving ? '提交中…' : '确认关闭' }}
        </button>
      </template>
    </Modal>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import Modal from '../../../../design/components/Modal.vue'
import { useUi } from '../../../../design/composables/ui'
import analyticsApi, { type RiskPredictionStudent } from '@/features/analytics/api/analytics'
import interventionApi, {
  type InterventionRecord,
  type InterventionRetest,
} from '@/features/analytics/api/intervention'
import { unwrap } from '@/shared/utils/response'
import {
  getClassWeakPoints,
  type ClassWeakPoint,
  type ClassWeakSummary,
} from '@/features/learning/api/diagnosis'

const props = defineProps<{ courseId: number }>()
const { toast } = useUi()

const records = ref<InterventionRecord[]>([])
const classWeak = ref<ClassWeakSummary | null>(null)
const riskStudents = ref<RiskPredictionStudent[]>([])
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const statusFilter = ref('OPEN')
const dueOnly = ref(false)
const createOpen = ref(false)
const closeOpen = ref(false)
const closeTarget = ref<InterventionRecord | null>(null)
const closeRetest = ref<InterventionRetest | null>(null)
const conclusion = ref('')
const form = reactive({
  studentId: 0,
  actionType: 'NOTICE',
  followUpDate: plusDays(7),
  note: '',
})

const openCount = computed(() => records.value.filter((row) => row.status === 'OPEN').length)
const selectableStudents = computed(() => riskStudents.value)

function plusDays(days: number): string {
  const date = new Date()
  date.setDate(date.getDate() + days)
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(
    date.getDate(),
  ).padStart(2, '0')}`
}

function day(value?: string | null): string {
  return value ? String(value).replace('T', ' ').slice(0, 10) : '—'
}

function riskLabel(value?: string): string {
  return value === 'HIGH' ? '高风险' : value === 'MID' ? '中风险' : value === 'LOW' ? '低风险' : '—'
}

function riskTone(value?: string): string {
  return value === 'HIGH' ? 'chip-warn' : value === 'MID' ? 'chip-info' : 'chip-mute'
}

function actionLabel(value?: string): string {
  return value === 'PRACTICE'
    ? '加练'
    : value === 'MEETING'
      ? '面谈'
      : value === 'NOTICE'
        ? '提醒'
        : '—'
}

async function loadRecords() {
  if (!props.courseId) return
  loading.value = true
  error.value = ''
  try {
    const body = unwrap(
      await interventionApi.getInterventions({
        courseId: props.courseId,
        status: statusFilter.value || undefined,
        dueOnly: dueOnly.value || undefined,
      }),
    )
    records.value = Array.isArray(body) ? body : []
  } catch {
    records.value = []
    error.value = '干预记录加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function loadRisk() {
  try {
    const body = unwrap(await analyticsApi.getCourseRiskPrediction(props.courseId))
    riskStudents.value = Array.isArray(body?.students) ? body.students : []
  } catch {
    riskStudents.value = []
  }
}

async function loadClassWeak() {
  if (!props.courseId) return
  try {
    classWeak.value = unwrap(await getClassWeakPoints(props.courseId)) || null
  } catch {
    classWeak.value = null
  }
}

function openCreateForPoint(point: ClassWeakPoint) {
  const sample = point.sampleStudents?.find((s) => s.studentId)
  const fallback = selectableStudents.value[0]
  form.studentId = sample?.studentId || (fallback ? fallback.studentId : 0)
  form.actionType = 'PRACTICE'
  form.followUpDate = plusDays(7)
  form.note = `针对薄弱知识点「${point.name}」发起加练（${point.weakStudentCount} 人薄弱）`
  createOpen.value = true
}

function openCreate() {
  const first = selectableStudents.value[0]
  form.studentId = first ? first.studentId : 0
  form.actionType = 'NOTICE'
  form.followUpDate = plusDays(7)
  form.note = ''
  createOpen.value = true
}

async function submitCreate() {
  if (!form.studentId) {
    toast('请选择学生', 'danger')
    return
  }
  saving.value = true
  try {
    await interventionApi.createIntervention({
      courseId: props.courseId,
      studentId: form.studentId,
      actionType: form.actionType as 'NOTICE' | 'MEETING' | 'PRACTICE',
      note: form.note.trim() || undefined,
      followUpAt: form.followUpDate ? `${form.followUpDate}T23:59:59` : undefined,
    })
    createOpen.value = false
    toast('干预已发起，学生已收到通知', 'ok')
    await loadRecords()
  } catch {
    toast('发起失败，请稍后重试', 'danger')
  } finally {
    saving.value = false
  }
}

async function loadCloseRetest(id: number | string): Promise<void> {
  try {
    closeRetest.value = unwrap(await interventionApi.getInterventionRetest(id)) || null
  } catch {
    closeRetest.value = null
  }
}

function openClose(row: InterventionRecord) {
  closeTarget.value = row
  closeRetest.value = null
  conclusion.value = ''
  closeOpen.value = true
  void loadCloseRetest(row.id)
}

async function submitClose() {
  if (!closeTarget.value) return
  if (!conclusion.value.trim()) {
    toast('请填写复核结论', 'danger')
    return
  }
  saving.value = true
  try {
    await interventionApi.closeIntervention(closeTarget.value.id, conclusion.value.trim())
    closeOpen.value = false
    toast('干预已关闭', 'ok')
    await loadRecords()
  } catch {
    toast('关闭失败，请稍后重试', 'danger')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadRecords(), loadRisk(), loadClassWeak()])
})

watch(
  () => props.courseId,
  async () => {
    await Promise.all([loadRecords(), loadRisk(), loadClassWeak()])
  },
)
</script>

<style scoped>
.intervention-panel {
  display: grid;
  gap: 12px;
}
.class-weak {
  display: grid;
  gap: 8px;
  padding: 12px;
  border-radius: var(--r-sm);
  background: var(--surface-2, #f5f7f6);
}
.class-weak-head,
.class-weak-list li {
  display: grid;
  gap: 6px;
}
.class-weak-list {
  display: grid;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.panel-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.due-toggle {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--ink-2);
  font-size: 12px;
}
.intervention-list {
  display: grid;
  margin: 0;
  padding: 0;
  list-style: none;
}
.intervention-row {
  display: grid;
  gap: 6px;
  padding: 12px 0;
  border-top: 1px solid var(--line-soft);
}
.row-main,
.row-meta,
.row-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.row-note {
  margin: 0;
  color: var(--ink-2);
  font-size: 13px;
}
.close-retest {
  margin: 0 0 10px;
  padding: 8px 10px;
  border-radius: var(--r-sm);
  background: var(--surface-2, #f5f7f6);
  color: var(--ink-2);
  font-size: 13px;
}
.row-meta {
  color: var(--ink-3);
  font-size: 12px;
}
.row-actions {
  justify-content: flex-end;
}
.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}
.field {
  display: grid;
  gap: 6px;
  color: var(--ink-2);
  font-size: 12px;
}
.field-wide {
  grid-column: 1 / -1;
}
.close-target {
  margin: 0 0 10px;
  color: var(--ink-2);
}
</style>
