<template>
  <section class="approvals-body">
    <div v-if="listError" class="callout" role="alert">
      <span>审批队列</span>
      <p>{{ listError }}</p>
      <button class="btn btn-sm" :disabled="loading" @click="loadCourses()">
        {{ loading ? '重试中…' : '重试' }}
      </button>
    </div>

    <div class="stat-grid kpi-grid">
      <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" role="admin" />
    </div>

    <section class="card table-card">
      <header class="card-head">
        <div>
          <h2>
            待审批课程 <span class="chip chip-warn">{{ pending.length }} 门</span>
          </h2>
        </div>
        <div class="filter-row">
          <button class="btn btn-sm btn-ghost" :disabled="loading" @click="loadCourses()">
            {{ loading ? '刷新中…' : '刷新队列' }}
          </button>
        </div>
      </header>

      <div v-if="pending.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>课程名称 / 编号</th>
              <th class="w-140">分类</th>
              <th class="w-140">学期</th>
              <th class="w-140">教师</th>
              <th class="w-80">学分</th>
              <th class="w-220">提交时间</th>
              <th class="w-140 th-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(row, index) in pending" :key="String(row.id ?? index)">
              <td>
                <b>{{ row.name || '未命名课程' }}</b>
                <small class="cell-sub">
                  {{ row.code || '—' }} · {{ row.plannedSections ?? 1 }} 个教学班
                </small>
              </td>
              <td>{{ row.category || '未分类' }}</td>
              <td>{{ row.semester || '—' }}</td>
              <td>{{ teacherLabel(row) }}</td>
              <td>{{ row.credits ?? '—' }}</td>
              <td>{{ formatTime(row.createdAt) }}</td>
              <td>
                <div class="row-actions">
                  <button class="text-btn" @click="openApprove(row)">通过</button>
                  <button class="text-btn danger" @click="openReject(row)">驳回</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-else-if="loading" class="empty-state compact">
        <b>正在加载审批队列…</b>
      </div>
      <div v-else class="approvals-empty">
        <div class="approvals-empty-copy">
          <span class="e-ico"><Icon name="check" /></span>
          <b>{{ emptyDescription() }}</b>
          <div class="approvals-empty-actions">
            <router-link class="btn btn-sm btn-ghost" to="/admin/courses">查看课程目录</router-link>
            <button class="btn btn-sm btn-primary" :disabled="loading" @click="loadCourses()">
              刷新队列
            </button>
          </div>
        </div>
        <div v-if="approved.length" class="approvals-recent-wrap">
          <span class="approvals-recent-label">最近通过</span>
          <ul class="approvals-recent" aria-label="最近通过的课程">
            <li v-for="row in approved.slice(0, 5)" :key="String(row.id ?? row.code)">
              <span class="chip chip-ok">已通过</span>
              <b>{{ row.name || '未命名课程' }}</b>
              <small>{{ row.code || '—' }} · {{ row.semester || '未设置学期' }}</small>
            </li>
          </ul>
        </div>
      </div>
    </section>

    <section
      v-if="!loading && !listError && !pending.length"
      class="approvals-guide"
      aria-label="审批口径"
    >
      <article>
        <span>01</span>
        <b>材料完整性</b>
        <p>课程简介、学分与教学班计划需可用于开课，不留下占位内容。</p>
      </article>
      <article>
        <span>02</span>
        <b>课程唯一性</b>
        <p>同一学期同一编号只保留一门课程，重复提交应驳回并说明原因。</p>
      </article>
      <article>
        <span>03</span>
        <b>教学归属</b>
        <p>确认授课教师、学院与学期匹配后再通过，避免后续调课返工。</p>
      </article>
    </section>

    <Modal v-model:open="approveOpen" title="通过课程审批" width="460px" :close-on-backdrop="false">
      <p class="modal-text">
        确定通过 <b>{{ approveTarget?.name || '该课程' }}</b> 的审批吗？
      </p>
      <p v-if="approveError" class="form-error" role="alert">{{ approveError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="approveBusy" @click="closeApprove">取消</button>
        <button class="btn btn-primary" :disabled="approveBusy" @click="confirmApprove">
          {{ approveBusy ? '审批中…' : '确定通过' }}
        </button>
      </template>
    </Modal>

    <Modal v-model:open="rejectOpen" title="驳回课程审批" width="520px" :close-on-backdrop="false">
      <p class="modal-text">
        驳回 <b>{{ rejectTarget?.name || '该课程' }}</b> 的审批；理由将写入课程审核备注。
      </p>
      <label class="field">
        <span>驳回理由（可选）</span>
        <textarea
          v-model="rejectReason"
          class="input textarea"
          data-testid="reject-reason"
          rows="3"
          maxlength="500"
          placeholder="如：课程简介与教学大纲不完整"
        ></textarea>
      </label>
      <p v-if="rejectError" class="form-error" role="alert">{{ rejectError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="rejectBusy" @click="closeReject">取消</button>
        <button class="btn btn-danger" :disabled="rejectBusy" @click="confirmReject">
          {{ rejectBusy ? '驳回中…' : '确定驳回' }}
        </button>
      </template>
    </Modal>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import Icon from '../../../design/components/Icon.vue'
import Modal from '../../../design/components/Modal.vue'
import Stat from '../../../design/components/Stat.vue'
import { useUi } from '../../../design/composables/ui'
import { useListFeedback } from '@/shared/composables/useListFeedback'
import { approveCourse, getAllCourses, rejectCourse } from '@/features/course/api/course'
import type { Metric } from '../../../app/navigation/nav'

interface CourseRow {
  id?: number | string
  name?: string
  code?: string
  category?: string
  semester?: string
  teacherId?: number | string | null
  credits?: number | string | null
  plannedSections?: number | null
  approvalStatus?: string
  status?: string
  createdAt?: string
  approvalComment?: string | null
  [key: string]: unknown
}

const { toast } = useUi()

const courses = ref<CourseRow[]>([])
const approveOpen = ref(false)
const approveTarget = ref<CourseRow | null>(null)
const approveBusy = ref(false)
const approveError = ref('')

const rejectOpen = ref(false)
const rejectTarget = ref<CourseRow | null>(null)
const rejectReason = ref('')
const rejectBusy = ref(false)
const rejectError = ref('')

const { loading, listError, run, emptyDescription } = useListFeedback({
  failMessage: '课程审批队列加载失败，请稍后重试。',
  toastMessage: '课程审批队列加载失败',
  emptyText: '当前没有待审批课程',
  errorEmptyText: '无法确认审批队列，请查看上方提示后重试',
  notify: (message) => toast(message, 'danger'),
})

const pending = computed(() =>
  courses.value.filter((row) => normalize(row.approvalStatus) === 'PENDING'),
)

const approved = computed(() =>
  courses.value.filter((row) => normalize(row.approvalStatus) === 'APPROVED'),
)

const metrics = computed<Metric[]>(() => [
  {
    label: '待审批',
    value: listError.value ? '—' : pending.value.length,
    unit: '门',
    note: '待审批中',
    icon: 'clock',
    tone: 'warn',
  },
  {
    label: '课程总数',
    value: listError.value ? '—' : courses.value.length,
    unit: '门',
    note: '服务端全量',
    icon: 'book',
  },
  {
    label: '已通过',
    value: listError.value ? '—' : countBy('APPROVED'),
    unit: '门',
    note: '全量课程',
    icon: 'check',
    tone: 'ok',
  },
  {
    label: '已驳回',
    value: listError.value ? '—' : countBy('REJECTED'),
    unit: '门',
    note: '全量课程',
    icon: 'alert',
    tone: 'danger',
  },
])

function normalize(value?: string): string {
  return String(value || '').toUpperCase()
}

function countBy(status: string): number {
  return courses.value.filter((row) => normalize(row.approvalStatus) === status).length
}

function teacherLabel(row: CourseRow): string {
  return row.teacherId ? `教师 #${row.teacherId}` : '—'
}

function formatTime(value?: string | null): string {
  return value ? String(value).replace('T', ' ').slice(0, 16) : '—'
}

function errorText(error: unknown, fallback: string): string {
  const err = error as { response?: { data?: { message?: string } }; message?: string } | null
  return err?.response?.data?.message || fallback
}

async function loadCourses() {
  await run(async () => {
    const list = await getAllCourses()
    if (!Array.isArray(list)) throw new Error('课程列表响应格式无效')
    courses.value = list as CourseRow[]
  })
}

function openApprove(row: CourseRow) {
  approveTarget.value = row
  approveError.value = ''
  approveOpen.value = true
}

function closeApprove() {
  if (approveBusy.value) return
  approveOpen.value = false
  approveTarget.value = null
  approveError.value = ''
}

async function confirmApprove() {
  const row = approveTarget.value
  if (!row || row.id === undefined || row.id === null) return
  approveBusy.value = true
  approveError.value = ''
  try {
    await approveCourse(row.id)
    approveOpen.value = false
    approveTarget.value = null
    toast('课程审批已通过', 'ok')
    await loadCourses()
  } catch (error) {
    approveError.value = errorText(error, '审批失败，请稍后重试')
  } finally {
    approveBusy.value = false
  }
}

function openReject(row: CourseRow) {
  rejectTarget.value = row
  rejectReason.value = ''
  rejectError.value = ''
  rejectOpen.value = true
}

function closeReject() {
  if (rejectBusy.value) return
  rejectOpen.value = false
  rejectTarget.value = null
  rejectReason.value = ''
  rejectError.value = ''
}

async function confirmReject() {
  const row = rejectTarget.value
  if (!row || row.id === undefined || row.id === null) return
  rejectBusy.value = true
  rejectError.value = ''
  try {
    const reason = rejectReason.value.trim()
    await rejectCourse(row.id, reason || undefined)
    rejectOpen.value = false
    rejectTarget.value = null
    rejectReason.value = ''
    toast('课程已驳回', 'ok')
    await loadCourses()
  } catch (error) {
    rejectError.value = errorText(error, '驳回失败，请稍后重试')
  } finally {
    rejectBusy.value = false
  }
}

onMounted(() => {
  void loadCourses()
})
</script>

<style scoped>
.approvals-body {
  display: grid;
  gap: 14px;
}

.approvals-empty {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(260px, 0.85fr);
  gap: 18px;
  padding: 18px;
}

.approvals-empty-copy {
  display: flex;
  align-items: flex-start;
  flex-direction: column;
  gap: 7px;
  padding: 4px 4px 4px 0;
}

.approvals-empty-copy b {
  font-size: 15px;
}

.approvals-empty-copy p {
  max-width: 46ch;
  margin: 0;
  color: var(--ink-3);
  font-size: 12px;
  line-height: 1.7;
}

.approvals-empty-actions {
  display: flex;
  gap: 8px;
  margin-top: 4px;
}

.approvals-recent-wrap {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.approvals-recent-label {
  color: var(--ink-4);
  font-size: 11px;
  letter-spacing: 0.08em;
}

.approvals-recent {
  display: grid;
  gap: 0;
  margin: 0;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  list-style: none;
}

.approvals-recent li {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 4px 8px;
  align-items: center;
  padding: 9px 11px;
  border-bottom: 1px solid var(--line-soft);
}

.approvals-recent li:last-child {
  border-bottom: 0;
}

.approvals-recent b {
  overflow: hidden;
  font-size: 11.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.approvals-recent small {
  grid-column: 2;
  color: var(--ink-3);
  font-size: 10.5px;
}

.approvals-guide {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
}

.approvals-guide article {
  padding: 16px;
  border-right: 1px solid var(--line);
}

.approvals-guide article:last-child {
  border-right: 0;
}

.approvals-guide span {
  display: block;
  margin-bottom: 6px;
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 9px;
}

.approvals-guide b {
  display: block;
  margin-bottom: 4px;
  font-size: 12px;
}

.approvals-guide p {
  margin: 0;
  color: var(--ink-3);
  font-size: 11px;
  line-height: 1.7;
}

@media (max-width: 960px) {
  .approvals-empty,
  .approvals-guide {
    grid-template-columns: minmax(0, 1fr);
  }

  .approvals-guide article {
    border-right: 0;
    border-bottom: 1px solid var(--line);
  }

  .approvals-guide article:last-child {
    border-bottom: 0;
  }
}
</style>
