<template>
  <section class="module">
    <PageHead v-if="!embedded" title="成绩管理">
      <template #actions>
        <button class="btn btn-ghost" :disabled="!filteredGradeList.length" @click="handleExport">
          导出成绩
        </button>
        <button
          class="icon-btn"
          :disabled="loading"
          title="刷新"
          aria-label="刷新"
          @click="refresh"
        >
          <Icon name="refresh" />
        </button>
        <OverflowMenu :items="secondaryActions" />
      </template>
    </PageHead>

    <div v-else class="course-tab-bar">
      <div>
        <h2>成绩管理</h2>
      </div>
      <div class="course-tab-actions">
        <button class="btn btn-ghost" :disabled="!filteredGradeList.length" @click="handleExport">
          导出成绩
        </button>
        <button
          class="icon-btn"
          :disabled="loading"
          title="刷新"
          aria-label="刷新"
          @click="refresh"
        >
          <Icon name="refresh" />
        </button>
        <OverflowMenu :items="secondaryActions" />
      </div>
    </div>

    <div v-if="loadNotice" class="callout">
      <span>数据可用性</span>
      <p>{{ loadNotice }}</p>
    </div>

    <div class="stat-grid kpi-grid">
      <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" role="teacher" />
    </div>

    <section class="card table-card">
      <header class="card-head">
        <div>
          <h2>成绩总览</h2>
        </div>
        <div class="filter-row">
          <select
            v-if="!embedded"
            v-model="selectedCourseId"
            class="input filter-course"
            aria-label="按课程筛选成绩"
            @change="loadGradeData"
          >
            <option :value="null">全部课程</option>
            <option v-for="course in courseList" :key="course.id" :value="course.id">
              {{ course.name || `课程 ${course.id}` }}
            </option>
          </select>
          <input
            v-model="searchText"
            class="input filter-search"
            type="search"
            placeholder="搜索学号/姓名/课程…"
          />
        </div>
      </header>

      <div v-if="filteredGradeList.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th class="w-140">学号</th>
              <th>姓名</th>
              <th v-if="!selectedCourseId" class="w-220">课程</th>
              <th class="w-96">作业均分</th>
              <th class="w-96">考试均分</th>
              <th class="w-96">总评</th>
              <th class="w-96">等级</th>
              <th class="w-96 th-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in filteredGradeList" :key="row.id">
              <td>{{ row.studentNo }}</td>
              <td>
                <b class="s-name">{{ row.studentName }}</b>
              </td>
              <td v-if="!selectedCourseId">{{ row.courseName }}</td>
              <td>{{ formatScore(row.homeworkScore) }}</td>
              <td>{{ formatScore(row.examScore) }}</td>
              <td>
                <b>{{ formatScore(row.totalScore) }}</b>
              </td>
              <td>
                <span class="chip" :class="levelChip(row.gradeLevel)">{{
                  row.gradeLevel || '—'
                }}</span>
              </td>
              <td>
                <div class="row-actions">
                  <button class="text-btn" @click="openDetail(row)">详情</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-else-if="loading" class="empty-state compact"><b>正在加载成绩…</b></div>
      <div v-else class="empty-state compact">
        <span class="e-ico"><Icon name="award" /></span>
        <b>{{ searchText.trim() ? '没有匹配的学生' : '暂无可显示的学生成绩' }}</b>
        <p>
          {{
            searchText.trim() ? '换个学号、姓名或课程关键词。' : '选择课程后重试，或等待成绩录入。'
          }}
        </p>
      </div>

      <footer class="card-foot">
        <span>共 {{ filteredGradeList.length }} 名学生</span>
      </footer>
    </section>

    <div class="grades-side">
      <section class="card">
        <header class="card-head">
          <div>
            <h2>总评分布</h2>
          </div>
        </header>
        <div v-if="!hasScores" class="empty-state compact"><b>暂无可统计的总评成绩</b></div>
        <ul v-else class="dist-list">
          <li v-for="bar in distribution" :key="bar.label">
            <span class="dist-label">{{ bar.label }}</span>
            <span class="dist-track"><i :style="{ width: `${bar.pct}%` }" /></span>
            <b class="dist-num">{{ bar.count }}</b>
          </li>
        </ul>
      </section>

      <section class="card">
        <header class="card-head">
          <div>
            <h2>待批阅任务</h2>
          </div>
        </header>
        <div v-if="pendingUnavailable" class="empty-state compact">
          <b>待批阅任务暂不可用</b>
        </div>
        <div v-else-if="!pendingTasks.length" class="empty-state compact">
          <b>没有待批阅任务</b>
        </div>
        <ul v-else class="pending-list">
          <li v-for="task in pendingTasks" :key="task.id">
            <span class="p-name">{{ task.taskName }}</span>
            <span class="chip chip-warn">{{ display(task.pendingCount) }} 份</span>
            <button class="text-btn" @click="goToGrading(task)">进入批阅</button>
          </li>
        </ul>
      </section>
    </div>

    <Modal
      v-model:open="policyOpen"
      :title="`成绩方案 · ${policyCourseName}`"
      width="680px"
      :close-on-backdrop="false"
    >
      <div v-if="policyLoading" class="empty-state compact"><b>正在读取成绩方案…</b></div>
      <div v-else-if="policyError" class="callout">
        <span>成绩方案</span>
        <p>{{ policyError }}</p>
        <button class="btn btn-ghost btn-sm" @click="loadPolicy">重试</button>
      </div>
      <template v-else>
        <table v-if="policyComponents.length" class="policy-table">
          <thead>
            <tr>
              <th>构成项</th>
              <th>数据来源</th>
              <th class="w-140">权重 %</th>
              <th class="w-64"></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(component, index) in policyComponents" :key="component.key">
              <td>
                <input
                  v-model="component.name"
                  class="input"
                  :data-testid="`policy-name-${index}`"
                  maxlength="40"
                  placeholder="如 作业"
                />
              </td>
              <td>
                <select
                  v-model="component.source"
                  class="input"
                  :data-testid="`policy-source-${index}`"
                >
                  <option
                    v-for="option in policySourceOptions"
                    :key="option.value"
                    :value="option.value"
                  >
                    {{ option.label }}
                  </option>
                </select>
              </td>
              <td>
                <input
                  v-model.number="component.weight"
                  class="input"
                  :data-testid="`policy-weight-${index}`"
                  type="number"
                  min="0"
                  max="100"
                  step="1"
                />
              </td>
              <td>
                <button class="text-btn danger" @click="removePolicyComponent(index)">移除</button>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-else class="empty-state compact"><b>尚无成绩构成项</b></div>
        <div class="policy-foot">
          <button class="btn btn-ghost btn-sm" @click="addPolicyComponent">添加构成项</button>
          <span class="policy-sum" :class="{ danger: policyWeightSum !== 100 }">
            合计 {{ policyWeightSum }}%
          </span>
        </div>
      </template>
      <template #footer>
        <button class="btn btn-ghost" :disabled="policyBusy" @click="policyOpen = false">
          取消
        </button>
        <button
          class="btn btn-primary"
          :disabled="policyBusy || policyLoading || Boolean(policyError)"
          @click="savePolicy"
        >
          {{ policyBusy ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <Modal v-model:open="adjustmentsOpen" title="成绩调整记录" width="720px">
      <div v-if="adjustmentsLoading" class="empty-state compact"><b>正在加载调整记录…</b></div>
      <div v-else-if="adjustmentsError" class="callout">
        <span>调整记录</span>
        <p>{{ adjustmentsError }}</p>
        <button class="btn btn-ghost btn-sm" @click="loadAdjustments">重试</button>
      </div>
      <div v-else-if="!adjustments.length" class="empty-state compact">
        <b>本课程还没有手工改分记录</b>
      </div>
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>时间</th>
              <th>学生</th>
              <th>维度</th>
              <th class="num">原分</th>
              <th class="num">新分</th>
              <th>操作人</th>
              <th>原因</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in adjustments" :key="row.id">
              <td>{{ row.createdAt || '—' }}</td>
              <td>{{ row.studentName || row.studentId }}</td>
              <td>{{ row.componentName || row.componentKey }}</td>
              <td class="num">{{ row.oldScore ?? '—' }}</td>
              <td class="num">
                <b>{{ row.newScore ?? '—' }}</b>
              </td>
              <td>{{ row.operatorName || row.operatorId || '—' }}</td>
              <td>{{ row.reason || '—' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </Modal>

    <Modal
      v-model:open="detailDialogVisible"
      :title="currentStudent ? `成绩构成 · ${currentStudent.studentName}` : '成绩构成'"
      width="680px"
    >
      <div v-if="currentStudent" class="detail-body">
        <dl class="detail-meta">
          <div>
            <dt>学号</dt>
            <dd>{{ currentStudent.studentNo }}</dd>
          </div>
          <div>
            <dt>课程</dt>
            <dd>{{ currentStudent.courseName }}</dd>
          </div>
          <div>
            <dt>总评</dt>
            <dd>{{ formatScore(currentStudent.totalScore) }}</dd>
          </div>
          <div>
            <dt>等级</dt>
            <dd>{{ currentStudent.gradeLevel || '—' }}</dd>
          </div>
        </dl>
        <table v-if="currentStudent.details.length">
          <thead>
            <tr>
              <th>构成项</th>
              <th class="w-96">得分</th>
              <th class="w-96">权重</th>
              <th class="w-96">贡献</th>
              <th class="w-96">状态</th>
              <th class="w-160">录入</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="detail in currentStudent.details" :key="detail.taskName">
              <td>{{ detail.taskName }}</td>
              <td>{{ formatScore(detail.score) }}</td>
              <td>{{ display(detail.weight) }}</td>
              <td>{{ formatScore(detail.contribution) }}</td>
              <td>
                <span class="chip" :class="detail.graded ? 'chip-ok' : 'chip-warn'">
                  {{ detail.graded ? '已评分' : '待评分' }}
                </span>
              </td>
              <td>
                <div v-if="detail.componentKey" class="row-actions">
                  <input
                    v-model="entryScores[detail.componentKey]"
                    class="input"
                    type="number"
                    min="0"
                    max="100"
                    step="0.5"
                    placeholder="0-100"
                    :aria-label="`${detail.taskName} 得分`"
                  />
                  <button
                    class="text-btn"
                    :disabled="entrySaving"
                    @click="saveComponentScore(currentStudent, detail)"
                  >
                    保存
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-else class="empty-state compact">
          <b>该课程尚无成绩构成项</b>
        </div>
        <div v-if="currentStudent.warnings.length" class="callout">
          <span>WARNINGS</span>
          <p>{{ currentStudent.warnings.join('；') }}</p>
        </div>
      </div>
      <template #footer>
        <button class="btn btn-ghost" @click="detailDialogVisible = false">关闭</button>
      </template>
    </Modal>
  </section>
  <CapabilityPanel
    v-if="selectedCourseId || embedCourseId"
    title="成绩发布与申诉处理"
    :course-id="selectedCourseId || embedCourseId || null"
    :action-ids="[
      'grade-publish',
      'grade-freeze',
      'grade-snapshot',
      'grade-xlsx',
      'class-report',
      'appeal-list',
      'appeal-handle',
    ]"
  />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import PageHead from '../../../design/components/PageHead.vue'
import Modal from '../../../design/components/Modal.vue'
import Stat from '../../../design/components/Stat.vue'
import Icon from '../../../design/components/Icon.vue'
import OverflowMenu from '../../../design/components/OverflowMenu.vue'
import type { OverflowMenuItem } from '../../../design/components/OverflowMenu.vue'
import { useUi } from '../../../design/composables/ui'
import {
  useTeacherGrades,
  type TeacherGradeRow,
  type TeacherGradesTone,
} from '@/features/assessment/composables/useTeacherGrades'
import gradeApi from '@/features/assessment/api/grade'
import { unwrap } from '@/shared/utils/response'
import { saveBlobFile } from '@/features/resource/utils/resourceFiles'
import logger from '@/shared/utils/logger'
import type { Metric } from '../../../app/navigation/nav'

const props = defineProps<{ embedCourseId?: number | string }>()
const embedded = computed(
  () =>
    props.embedCourseId !== undefined && props.embedCourseId !== null && props.embedCourseId !== '',
)
const router = useRouter()
const { toast } = useUi()

const tones: Record<TeacherGradesTone, 'info' | 'ok' | 'warn' | 'danger'> = {
  info: 'info',
  ok: 'ok',
  warn: 'warn',
  error: 'danger',
}

const {
  loading,
  searchText,
  selectedCourseId,
  courseList,
  overview,
  gradeList,
  pendingTasks,
  pendingUnavailable,
  loadNotice,
  detailDialogVisible,
  currentStudent,
  filteredGradeList,
  refresh,
  loadGradeData,
  handleExport,
  viewStudentDetail,
  goToGrading,
} = useTeacherGrades({
  notify: (message, tone) => toast(message, tones[tone]),
  openGrading: (task) => {
    router.push(`/teacher/courses/${task.courseId}/grading?taskId=${String(task.id)}`)
  },
  courseId: props.embedCourseId,
})

/** 标题行只留高频动作（导出成绩、刷新）；成绩方案 / 重新汇总 / 调整记录 / 导出 CSV
    属低频，收进「更多」，避免六个按钮把标题行挤满。 */
const secondaryActions = computed<OverflowMenuItem[]>(() => [
  { key: 'policy', label: '成绩方案', disabled: !selectedCourseId.value, run: openPolicy },
  {
    key: 'resync',
    label: '重新汇总',
    disabled: !selectedCourseId.value || syncing.value,
    run: resyncCourse,
  },
  {
    key: 'adjustments',
    label: '调整记录',
    disabled: !selectedCourseId.value,
    run: openAdjustments,
  },
  { key: 'csv', label: '导出 CSV', disabled: !selectedCourseId.value, run: downloadCourseCsv },
])

interface PolicyComponent {
  key: string
  name: string
  weight: number
  source?: string
}

interface PolicyComponentInput {
  key?: string
  name?: string
  weight?: number | string
  source?: string
}

interface GradePolicyResponse {
  name?: string
  components?: PolicyComponentInput[] | null
}

const policyOpen = ref(false)
const policyLoading = ref(false)
const policyBusy = ref(false)

interface AdjustmentRow {
  id: number
  studentId?: number
  studentName?: string
  componentKey?: string
  componentName?: string
  oldScore?: number | string | null
  newScore?: number | string | null
  operatorId?: number
  operatorName?: string
  reason?: string
  createdAt?: string
}
const adjustmentsOpen = ref(false)
const adjustmentsLoading = ref(false)
const adjustmentsError = ref('')
const adjustments = ref<AdjustmentRow[]>([])

async function loadAdjustments(): Promise<void> {
  const courseId = selectedCourseId.value
  if (!courseId) return
  adjustmentsLoading.value = true
  adjustmentsError.value = ''
  try {
    const body = unwrap(await gradeApi.getCourseAdjustments(courseId))
    adjustments.value = Array.isArray(body) ? (body as AdjustmentRow[]) : []
  } catch (error) {
    logger.error('加载成绩调整记录失败', error)
    adjustmentsError.value = '调整记录加载失败，请稍后重试'
    adjustments.value = []
  } finally {
    adjustmentsLoading.value = false
  }
}

function openAdjustments(): void {
  adjustmentsOpen.value = true
  void loadAdjustments()
}

/** 服务端生成 CSV（带 BOM、未评分维度留空），按课程导出。 */
async function downloadCourseCsv(): Promise<void> {
  const courseId = selectedCourseId.value
  if (!courseId) return
  try {
    const blob = await gradeApi.exportCourseReport(courseId)
    const course = courseList.value.find((item) => String(item.id) === String(courseId))
    saveBlobFile(blob, `${course?.name || '课程'} -成绩报表.csv`)
    toast('成绩报表已导出', 'ok')
  } catch (error) {
    logger.error('导出课程成绩 CSV 失败', error)
    toast('导出失败，请稍后重试', 'danger')
  }
}
const policyError = ref('')
const policyComponents = ref<PolicyComponent[]>([])
let policyKeySeq = 0

const policyCourseName = computed(() => {
  const course = courseList.value.find(
    (item) => String(item.id) === String(selectedCourseId.value || ''),
  )
  return course?.name || '当前课程'
})

/** 成绩方案维度的数据来源；value 与后端 GradeSyncComponent.AutoSource 别名一致。 */
const policySourceOptions = [
  { value: 'manual', label: '手工录入' },
  { value: 'sign_in', label: '签到（自动）' },
  { value: 'submission', label: '作业（自动）' },
  { value: 'quiz', label: '章节测验（自动）' },
  { value: 'task_point', label: '任务点（自动）' },
  { value: 'group_task', label: '分组任务（自动）' },
  { value: 'discussion_participation', label: '讨论参与（自动）' },
  { value: 'discussion_score', label: '讨论质量（自动）' },
  { value: 'classroom_quiz', label: '随堂练习（自动）' },
  { value: 'exam', label: '考试（自动）' },
]

const policyWeightSum = computed(() =>
  policyComponents.value.reduce((sum, component) => {
    const weight = Number(component.weight)
    return sum + (Number.isFinite(weight) ? weight : 0)
  }, 0),
)

function defaultPolicyComponents(): PolicyComponent[] {
  return [
    { key: 'SIGN_IN', name: '出勤', weight: 10, source: 'sign_in' },
    { key: 'HOMEWORK', name: '作业', weight: 30, source: 'submission' },
    { key: 'EXAM', name: '考试', weight: 60, source: 'exam' },
  ]
}

function policyErrorText(error: unknown): string {
  const err = error as { response?: { data?: { message?: string } }; message?: string } | null
  return err?.response?.data?.message || '成绩方案读取失败，请稍后重试'
}

function normalizePolicyComponent(row: PolicyComponentInput, index: number): PolicyComponent {
  return {
    key: String(row.key || `ITEM_${index + 1}`),
    name: String(row.name || row.key || `构成项 ${index + 1}`),
    weight: Number(row.weight ?? 0),
    // 存量方案大多没有 source：统一回落到手工录入，避免选择器显示空白
    source: row.source || 'manual',
  }
}

async function loadPolicy() {
  const courseId = selectedCourseId.value
  if (!courseId) return
  policyLoading.value = true
  policyError.value = ''
  try {
    const data = unwrap<GradePolicyResponse | null>(await gradeApi.getGradePolicy(courseId))
    const components = Array.isArray(data?.components) ? data.components : []
    policyComponents.value =
      components.length > 0
        ? components.map((component, index) => normalizePolicyComponent(component, index))
        : defaultPolicyComponents()
  } catch (error) {
    policyComponents.value = []
    policyError.value = policyErrorText(error)
  } finally {
    policyLoading.value = false
  }
}

function openPolicy() {
  policyOpen.value = true
  void loadPolicy()
}

/* ==================== 成绩汇总与录入（P0-7） ==================== */

/** 课程ID → 成绩方案ID（录入维度成绩需要定位方案） */
const policyIdByCourse = ref<Record<string, number>>({})
/** 构成项键 → 教师录入的分数文本 */
const entryScores = ref<Record<string, string>>({})
const entrySaving = ref(false)
const syncing = ref(false)

/** 打开学生详情：同时准备该课程的成绩方案ID，供维度录入使用。 */
function openDetail(row: TeacherGradeRow) {
  viewStudentDetail(row)
  entryScores.value = {}
  void loadPolicyId(row.courseId)
}

async function loadPolicyId(courseId: number | string) {
  const key = String(courseId)
  if (policyIdByCourse.value[key]) return
  try {
    const data = unwrap<(GradePolicyResponse & { id?: number }) | null>(
      await gradeApi.getGradePolicy(courseId),
    )
    if (data?.id) policyIdByCourse.value = { ...policyIdByCourse.value, [key]: Number(data.id) }
  } catch (error) {
    logger.error('加载成绩方案ID失败', error)
  }
}

/**
 * 课程筛选就绪即预取成绩方案ID。
 *
 * <p>录入维度成绩需要 policyId 定位方案；只在「打开详情」时取会让教师先看到输入框、
 * 点保存才发现方案未知。把预取挂在课程筛选上，进页面即可用。</p>
 */
watch(
  () => selectedCourseId.value,
  (courseId) => {
    if (courseId) void loadPolicyId(courseId)
  },
  { immediate: true },
)

/**
 * 教师手工录入某个维度的成绩（补录无自动来源的维度，如「日常」）。
 *
 * <p>自动汇总托管的维度（考试 / 作业）由系统按来源回写，教师在此处录入会被下一次自动汇总覆盖，
 * 因此这类维度的输入框应当避免误导——这里对已有自动得分的维度直接提示而不提供改写。</p>
 */
async function saveComponentScore(
  row: TeacherGradeRow,
  detail: TeacherGradeRow['details'][number],
): Promise<void> {
  const componentKey = detail.componentKey
  if (!componentKey) {
    toast('该构成项缺少标识，无法录入', 'warn')
    return
  }
  const policyId = policyIdByCourse.value[String(row.courseId)]
  if (!policyId) {
    toast('该课程尚未配置成绩方案', 'warn')
    return
  }
  const raw = entryScores.value[componentKey]
  const score = Number(raw)
  if (raw == null || raw === '' || !Number.isFinite(score) || score < 0 || score > 100) {
    toast('请输入 0-100 之间的分数', 'warn')
    return
  }
  entrySaving.value = true
  try {
    await gradeApi.saveGradeItem({
      policyId,
      studentId: row.studentId,
      componentKey,
      score,
      remark: '教师手工录入',
    })
    toast('成绩已保存', 'ok')
    entryScores.value = { ...entryScores.value, [componentKey]: '' }
    await refresh()
  } catch (error) {
    logger.error('保存维度成绩失败', error)
    toast('成绩保存失败', 'danger')
  } finally {
    entrySaving.value = false
  }
}

/**
 * 重新汇总课程下全部在读学生的过程性成绩。
 *
 * <p>判分与批改后系统会自动汇总；此入口用于历史数据补录或口径调整后的一次性重算。</p>
 */
async function resyncCourse(): Promise<void> {
  const courseId = selectedCourseId.value
  if (!courseId) return
  syncing.value = true
  try {
    const data = unwrap<{ students?: number; syncedDimensions?: number } | null>(
      await gradeApi.syncCourseGrades(courseId),
    )
    toast(`已重新汇总 ${data?.students ?? 0} 名学生的成绩`, 'ok')
    await refresh()
  } catch (error) {
    logger.error('重新汇总成绩失败', error)
    toast('重新汇总失败', 'danger')
  } finally {
    syncing.value = false
  }
}

function addPolicyComponent() {
  policyKeySeq += 1
  policyComponents.value.push({
    key: `CUSTOM_${policyKeySeq}`,
    name: '',
    weight: 0,
    source: 'manual',
  })
}

function removePolicyComponent(index: number) {
  policyComponents.value.splice(index, 1)
}

async function savePolicy() {
  const courseId = selectedCourseId.value
  if (!courseId || policyBusy.value) return
  if (policyComponents.value.length === 0) {
    toast('请至少添加一个成绩构成项', 'warn')
    return
  }
  const components = policyComponents.value.map((component, index) => ({
    key: component.key || `ITEM_${index + 1}`,
    name: component.name.trim(),
    weight: Number(component.weight),
    source: component.source || 'manual',
  }))
  if (components.some((component) => !component.name)) {
    toast('构成项名称不能为空', 'warn')
    return
  }
  if (
    components.some(
      (component) =>
        !Number.isFinite(component.weight) || component.weight < 0 || component.weight > 100,
    )
  ) {
    toast('权重必须是 0–100 的数字', 'warn')
    return
  }
  if (Math.abs(policyWeightSum.value - 100) > 0.01) {
    toast('权重合计须为 100%', 'warn')
    return
  }
  policyBusy.value = true
  policyError.value = ''
  try {
    await gradeApi.saveGradePolicy({
      courseId,
      name: '默认方案',
      components,
    })
    toast('成绩方案已保存', 'ok')
    policyOpen.value = false
    await loadGradeData()
  } catch (error) {
    policyError.value = policyErrorText(error)
  } finally {
    policyBusy.value = false
  }
}

const metrics = computed<Metric[]>(() => [
  {
    label: '平均分',
    value: formatScore(overview.value.avgScore),
    unit: '分',
    note: '当前范围',
    icon: 'chart',
  },
  {
    label: '最高分',
    value: formatScore(overview.value.maxScore),
    unit: '分',
    note: '当前范围',
    icon: 'award',
    tone: 'ok',
  },
  {
    label: '最低分',
    value: formatScore(overview.value.minScore),
    unit: '分',
    note: '当前范围',
    icon: 'alert',
  },
  {
    label: '待批阅任务',
    value: overview.value.pendingCount ?? '—',
    unit: '项',
    note: '当前范围',
    icon: 'clock',
    tone: 'warn',
  },
])

const BUCKETS = [
  { label: '90-100', min: 90 },
  { label: '80-89', min: 80 },
  { label: '70-79', min: 70 },
  { label: '60-69', min: 60 },
  { label: '0-59', min: null },
]

const scores = computed(() =>
  gradeList.value.map((row) => row.totalScore).filter((score): score is number => score !== null),
)
const hasScores = computed(() => scores.value.length > 0)
const distribution = computed(() => {
  const counts = BUCKETS.map((bucket) => ({
    label: bucket.label,
    count:
      bucket.min === null
        ? scores.value.filter((score) => score < 60).length
        : scores.value.filter((score) => score >= bucket.min && score < bucket.min + 10).length,
  }))
  const max = Math.max(1, ...counts.map((item) => item.count))
  return counts.map((item) => ({ ...item, pct: Math.round((item.count / max) * 100) }))
})

function display(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === '') return '—'
  return String(value)
}

function formatScore(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === '') return '—'
  const num = Number(value)
  if (!Number.isFinite(num)) return '—'
  return num.toFixed(1)
}

function levelChip(level: string): string {
  const map: Record<string, string> = {
    A: 'chip-ok',
    B: 'chip-accent',
    C: 'chip-warn',
    D: 'chip-danger',
    F: 'chip-mute',
  }
  return map[level] || 'chip-mute'
}
</script>

<style scoped>
.filter-course {
  height: 34px;
  width: auto;
  min-width: 150px;
  padding: 0 8px;
  font-size: 12px;
}
.filter-search {
  flex: 1;
  min-width: 180px;
  height: 34px;
}
.s-name {
  font-weight: 550;
}
.grades-side {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
  margin-top: 14px;
}
.dist-list,
.pending-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.dist-list li {
  display: grid;
  grid-template-columns: 62px 1fr 34px;
  align-items: center;
  gap: 10px;
}
.dist-label {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-3);
}
.dist-track {
  height: 8px;
  border-radius: var(--r-xs);
  background: var(--surface-3);
  overflow: hidden;
}
.dist-track i {
  display: block;
  height: 100%;
  border-radius: var(--r-xs);
  background: var(--accent);
}
.dist-num {
  text-align: right;
  font-family: var(--font-display);
  font-size: 14px;
}
.pending-list li {
  display: flex;
  align-items: center;
  gap: 10px;
}
.p-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12px;
}
.policy-table {
  width: 100%;
}
.policy-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 12px;
}
.policy-sum {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-2);
}
.policy-sum.danger {
  color: var(--danger);
}
.detail-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.detail-meta {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin: 0;
}
.detail-meta dt {
  font-family: var(--font-mono);
  font-size: 8.5px;
  letter-spacing: 0.08em;
  color: var(--ink-3);
}
.detail-meta dd {
  margin: 3px 0 0;
  font-size: 14px;
  font-weight: 600;
}
@media (max-width: 900px) {
  .grades-side {
    grid-template-columns: 1fr;
  }
  .detail-meta {
    grid-template-columns: 1fr 1fr;
  }
}
</style>
