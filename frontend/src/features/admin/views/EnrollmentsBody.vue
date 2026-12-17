<template>
  <section class="enrollments-body">
    <div class="stat-grid kpi-grid">
      <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" role="admin" />
    </div>

    <section class="card table-card">
      <header class="card-head">
        <div>
          <h2>
            选课与名单 <span class="chip chip-mute">{{ total }} 条</span>
          </h2>
        </div>
        <div class="filter-row class-tools">
          <input
            v-model="keyword"
            class="input search-input"
            type="search"
            placeholder="学生姓名 / 用户名"
            aria-label="按学生搜索"
            @keyup.enter="load(true)"
          />
          <select
            v-model="status"
            class="input filter-select"
            aria-label="按审批状态筛选"
            @change="load(true)"
          >
            <option value="">全部状态</option>
            <option value="PENDING">待审批</option>
            <option value="APPROVED">已通过</option>
            <option value="CANCELLED">已取消</option>
            <option value="REJECTED">已驳回</option>
          </select>
          <select
            v-model="courseId"
            class="input filter-select"
            aria-label="按课程筛选"
            @change="load(true)"
          >
            <option :value="null">全部课程</option>
            <option v-for="course in courseOptions" :key="String(course.id)" :value="course.id">
              {{ course.name }}
            </option>
          </select>
          <button class="btn btn-sm" :disabled="loading" @click="load(true)">
            {{ loading ? '查询中…' : '查询' }}
          </button>
        </div>
      </header>

      <div v-if="rows.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th class="w-220">学生</th>
              <th>课程</th>
              <th class="w-160">教学班</th>
              <th class="w-96">状态</th>
              <th class="w-140">审批人</th>
              <th class="w-140 th-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in rows" :key="String(row.id)">
              <td>
                <b>{{ studentLabel(row) }}</b>
              </td>
              <td>{{ courseLabel(row) }}</td>
              <td>{{ classLabel(row) }}</td>
              <td>
                <span class="chip" :class="statusClass(row.approvalStatus)">{{
                  statusLabel(row.approvalStatus)
                }}</span>
              </td>
              <td>{{ approverLabel(row) }}</td>
              <td>
                <div v-if="row.approvalStatus === 'PENDING'" class="row-actions">
                  <button
                    class="text-btn"
                    :disabled="acting === String(row.id)"
                    @click="act(row, 'approve')"
                  >
                    通过
                  </button>
                  <button
                    class="text-btn danger"
                    :disabled="acting === String(row.id)"
                    @click="act(row, 'reject')"
                  >
                    驳回
                  </button>
                </div>
                <div v-else-if="row.approvalStatus === 'APPROVED'" class="row-actions">
                  <button
                    class="text-btn danger"
                    :disabled="acting === String(row.id)"
                    @click="askCancel(row)"
                  >
                    取消选课
                  </button>
                </div>
                <span v-else class="muted">—</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else-if="loading" class="empty-state compact"><b>正在加载选课记录…</b></div>
      <div v-else class="empty-state compact">
        <b>暂无符合条件的选课记录</b>
      </div>

      <footer class="card-foot">
        <span>第 {{ page }} 页 · 共 {{ total }} 条</span>
        <Pagination
          :page="page"
          :page-count="Math.ceil(total / pageSize)"
          :loading="loading"
          @turn="turnPage(page + $event)"
        />
      </footer>
    </section>

    <Modal v-model:open="cancelOpen" title="取消选课" width="520px" :close-on-backdrop="false">
      <p class="modal-text">
        取消 <b>{{ cancelTarget ? studentLabel(cancelTarget) : '该学生' }}</b> 的选课？
        记录会保留为「已取消」，学生可重新选课。
      </p>
      <label class="field">
        <span>取消原因 *</span>
        <textarea
          v-model="cancelReason"
          class="input textarea"
          maxlength="200"
          rows="3"
          data-testid="cancel-reason"
          placeholder="2–200 字，写入审批记录"
        />
      </label>
      <label class="check-row">
        <input v-model="cancelConfirmed" type="checkbox" data-testid="cancel-confirm" />
        <span>我已核对学生与课程，确认取消选课</span>
      </label>
      <p v-if="cancelError" class="form-error" role="alert">{{ cancelError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="cancelling" @click="closeCancel">返回</button>
        <button
          class="btn btn-danger"
          :disabled="cancelling || !cancelConfirmed || cancelReason.trim().length < 2"
          @click="confirmCancel"
        >
          {{ cancelling ? '取消中…' : '确认取消选课' }}
        </button>
      </template>
    </Modal>
  </section>
  <CapabilityPanel title="名单自动退选" :action-ids="['admin-batch-withdraw']" />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, onMounted, ref } from 'vue'
import Modal from '../../../design/components/Modal.vue'
import Pagination from '../../../design/components/Pagination.vue'
import Stat from '../../../design/components/Stat.vue'
import { useUi } from '../../../design/composables/ui'
import { getAllUsers, listAllEnrollments, getTeachingClassesByCourse } from '@/features/admin/api/admin'
import { getAllCourses } from '@/features/course/api/course'
import { approveEnrollment, cancelEnrollment, rejectEnrollment } from '@/features/enrollment/api/enrollment'
import { pickList, readTotal, unwrap } from '@/shared/utils/response'
import type { Metric } from '../../../app/navigation/nav'

interface EnrollmentRow {
  id?: number | string
  studentId?: number | string
  courseId?: number | string
  teachingClassId?: number | string | null
  approvalStatus?: string
  approvedBy?: number | string | null
  [key: string]: unknown
}

const { toast } = useUi()
const rows = ref<EnrollmentRow[]>([])
const page = ref(1)
const pageSize = 10
const total = ref(0)
const loading = ref(false)
const status = ref('')
const keyword = ref('')
const courseId = ref<number | null>(null)
const courseOptions = ref<{ id: number; name: string }[]>([])
const acting = ref('')
const studentNames = new Map<string, string>()
const userNames = new Map<string, string>()
const courseNames = new Map<string, string>()
const classNames = new Map<string, string>()
const cancelOpen = ref(false)
const cancelTarget = ref<EnrollmentRow | null>(null)
const cancelReason = ref('')
const cancelConfirmed = ref(false)
const cancelError = ref('')
const cancelling = ref(false)

const pendingCount = computed(
  () => rows.value.filter((row) => row.approvalStatus === 'PENDING').length,
)

const metrics = computed<Metric[]>(() => [
  { label: '记录总数', value: total.value, unit: '条', note: '当前筛选', icon: 'layers' },
  {
    label: '本页待审批',
    value: pendingCount.value,
    unit: '条',
    note: '待审批中',
    icon: 'users',
    tone: 'warn',
  },
  {
    label: '本页条数',
    value: rows.value.length,
    unit: '条',
    note: `每页 ${pageSize}`,
    icon: 'chart',
  },
  {
    label: '本页课程',
    value: new Set(rows.value.map((row) => String(row.courseId ?? ''))).size,
    unit: '门',
    note: '当前页去重',
    icon: 'building',
  },
])

function errorText(error: unknown, fallback: string): string {
  const err = error as { response?: { data?: { message?: string } }; message?: string } | null
  return err?.response?.data?.message || fallback
}

function statusLabel(status: unknown): string {
  return (
    (
      {
        PENDING: '待审批',
        APPROVED: '已通过',
        REJECTED: '已驳回',
        CANCELLED: '已取消',
      } as Record<string, string>
    )[String(status ?? '')] || '未知状态'
  )
}

function statusClass(status: unknown): string {
  if (status === 'APPROVED') return 'chip-ok'
  if (status === 'CANCELLED' || status === 'REJECTED') return 'chip-mute'
  return 'chip-warn'
}

function studentLabel(row: EnrollmentRow): string {
  return studentNames.get(`${row.studentId}`) || `学生 #${row.studentId}`
}

function courseLabel(row: EnrollmentRow): string {
  return courseNames.get(`${row.courseId}`) || `课程 #${row.courseId}`
}

function classLabel(row: EnrollmentRow): string {
  if (!row.teachingClassId) return '未分班'
  const name = classNames.get(`${row.teachingClassId}`)
  if (!name) return `教学班 #${row.teachingClassId}`
  const course = courseNames.get(`${row.courseId}`)
  if (course && name.startsWith(course)) return name.slice(course.length).trim() || name
  return name
}

function approverLabel(row: EnrollmentRow): string {
  if (!row.approvedBy) return '—'
  return userNames.get(`${row.approvedBy}`) || `用户 #${row.approvedBy}`
}

async function loadStudentDirectory() {
  // 学生/审批人/课程/教学班名称目录：一次列表 + 每课程一次教学班查询，本地映射。
  try {
    const [users, courses] = await Promise.all([getAllUsers({}), getAllCourses({})])
    for (const user of users as Record<string, unknown>[]) {
      const id = String(user.id ?? '')
      if (!id) continue
      const name = String(user.fullName || user.username || `用户 ${id}`)
      userNames.set(id, name)
      if (String(user.role || '').toUpperCase() === 'STUDENT') studentNames.set(id, name)
    }
    for (const course of courses as Record<string, unknown>[]) {
      const id = String(course.id ?? '')
      const numericId = Number(id)
      if (id) {
        const name = String(course.name || `课程 ${id}`)
        courseNames.set(id, name)
        if (Number.isFinite(numericId)) courseOptions.value.push({ id: numericId, name })
      }
    }
    await Promise.all(
      (courses as Record<string, unknown>[]).map(async (course) => {
        const cid = String(course.id ?? '')
        if (!cid) return
        try {
          const res = await getTeachingClassesByCourse(cid)
          for (const cls of pickList<Record<string, unknown>>(unwrap(res))) {
            const id = String(cls.id ?? '')
            if (id) classNames.set(id, String(cls.name || `教学班 ${id}`))
          }
        } catch {
          /* 单课程教学班失败不阻断名单 */
        }
      }),
    )
  } catch {
    /* 目录失败不阻断列表，回退 #id 展示 */
  }
}

async function load(resetPage = false) {
  if (resetPage) page.value = 1
  loading.value = true
  try {
    const payload = unwrap(
      await listAllEnrollments({
        page: page.value,
        size: pageSize,
        status: status.value || undefined,
        courseId: courseId.value || undefined,
        keyword: keyword.value.trim() || undefined,
      }),
    )
    rows.value = pickList<EnrollmentRow>(payload)
    total.value = readTotal(payload, rows.value.length)
    // 学生名目录由 loadStudentDirectory 先加载完成，这里不再写入 #id 占位，
    // 否则占位值会覆盖真实姓名（Map 非响应式，后到的姓名不会触发重渲染）。
  } catch (error) {
    toast(errorText(error, '选课列表加载失败'), 'danger')
  } finally {
    loading.value = false
  }
}

function turnPage(next: number) {
  page.value = next
  void load()
}

async function act(row: EnrollmentRow, action: 'approve' | 'reject') {
  if (row.id === undefined || row.id === null) return
  acting.value = String(row.id)
  try {
    if (action === 'approve') {
      await approveEnrollment(row.id)
      toast(`已通过 ${studentLabel(row)} 的选课`, 'ok')
    } else {
      await rejectEnrollment(row.id)
      toast(`已驳回 ${studentLabel(row)} 的选课`, 'ok')
    }
    await load()
  } catch (error) {
    toast(errorText(error, '审批操作失败'), 'danger')
  } finally {
    acting.value = ''
  }
}

function askCancel(row: EnrollmentRow) {
  cancelTarget.value = row
  cancelReason.value = ''
  cancelConfirmed.value = false
  cancelError.value = ''
  cancelOpen.value = true
}

function closeCancel() {
  if (cancelling.value) return
  cancelOpen.value = false
  cancelTarget.value = null
  cancelError.value = ''
}

async function confirmCancel() {
  const row = cancelTarget.value
  if (!row || row.id === undefined || row.id === null || !cancelConfirmed.value) return
  const reason = cancelReason.value.trim()
  if (reason.length < 2 || reason.length > 200) {
    cancelError.value = '取消原因需为 2–200 字'
    return
  }
  cancelling.value = true
  cancelError.value = ''
  try {
    await cancelEnrollment(row.id, reason)
    toast(`已取消 ${studentLabel(row)} 的选课`, 'ok')
    cancelOpen.value = false
    cancelTarget.value = null
    await load()
  } catch (error) {
    cancelError.value = errorText(error, '取消选课失败，请稍后重试')
  } finally {
    cancelling.value = false
  }
}

onMounted(async () => {
  // 先建立姓名目录再拉列表：load() 渲染时就能拿到真实姓名，不落 #id 占位。
  await loadStudentDirectory()
  await load()
})
</script>

<style scoped>
.enrollments-body {
  display: grid;
  gap: 14px;
}
.class-tools {
  width: auto;
  justify-content: flex-end;
}
.search-input {
  width: 170px;
  height: 30px;
}
.filter-select {
  width: 120px;
  height: 30px;
}
input.filter-select {
  width: 100px;
}
.textarea {
  min-height: 84px;
  resize: vertical;
}
.check-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
  font-size: 14px;
}
.check-row input {
  width: 16px;
  height: 16px;
}
</style>
