<template>
  <section class="module">
    <header class="page-head">
      <div class="page-head-main">
        <div class="page-date">{{ roleLabel }} · {{ todayLabel }}</div>
        <h1>{{ def.title }}</h1>
        <p class="page-summary">{{ summaryLine }}</p>
      </div>
      <div class="page-head-actions">
        <select
          v-if="role === 'student' && joinable.length"
          v-model="selectedCourseId"
          class="input join-course-select"
          aria-label="选择要加入的课程"
        >
          <option value="" disabled>选择要加入的课程</option>
          <option v-for="course in joinable" :key="course.id" :value="course.id">
            {{ course.name }}
          </option>
        </select>
        <button v-if="role === 'teacher'" class="btn btn-ghost" @click="goTeachingClasses">
          教学班名单
        </button>
        <button v-if="role === 'admin'" class="btn btn-ghost" @click="openLibrary">课程库</button>
        <button v-if="role === 'admin'" class="btn btn-ghost" @click="managerOpen = true">
          课程管理
        </button>
        <button v-if="role === 'student'" class="btn btn-ghost" @click="inviteOpen = true">
          邀请码加入
        </button>
        <button class="btn btn-primary" :disabled="joining" @click="onPrimary">
          {{ primaryLabel }}
        </button>
      </div>
    </header>

    <div class="courses-toolbar">
      <div class="filters" role="group" aria-label="课程筛选">
        <button
          v-for="option in filterOptions"
          :key="option.value"
          class="filter-chip"
          :class="{ 'is-active': filter === option.value }"
          @click="filter = option.value"
        >
          {{ option.label }} <b>{{ option.count }}</b>
        </button>
      </div>
      <div class="courses-toolbar-grow"></div>
      <label v-if="role === 'student'" class="courses-search">
        <Icon name="search" />
        <input
          ref="searchInput"
          v-model="keyword"
          type="search"
          placeholder="搜索课程名或课程编号"
          aria-label="搜索课程"
        />
      </label>
      <div class="filters" role="group" aria-label="学期筛选">
        <button
          class="filter-chip"
          :class="{ 'is-active': semester === '' }"
          @click="semester = ''"
        >
          全部学期
        </button>
        <button
          v-for="item in semesters"
          :key="item"
          class="filter-chip"
          :class="{ 'is-active': semester === item }"
          @click="semester = item"
        >
          {{ item }}
        </button>
      </div>
    </div>

    <div v-if="loaded && courses.length" class="summary-bar" aria-label="课程汇总">
      <span v-if="role !== 'student'"
        ><b>{{ summaryStudents }}</b
        >名学生</span
      >
      <span v-if="role !== 'student'" class="sep" aria-hidden="true"></span>
      <span
        ><b>{{ summaryPending }}</b
        >项{{ role === 'student' ? '待处理' : '待批阅' }}</span
      >
      <span class="sep" aria-hidden="true"></span>
      <span
        ><b>{{ summaryCourses }}</b
        >门课程</span
      >
      <span class="sep" aria-hidden="true"></span>
      <span
        ><b>{{ summaryProgress }}%</b>平均{{ role === 'student' ? '学习' : '教学' }}进度</span
      >
    </div>

    <div
      v-if="role === 'student' && pendingApplications.length"
      class="pending-strip card"
      aria-label="待审核选课申请"
    >
      <div class="pending-strip-head">
        <b>待审核申请</b>
        <span>{{ pendingApplications.length }} 门</span>
      </div>
      <div
        v-for="item in pendingApplications"
        :key="String(item.enrollmentId ?? item.courseId)"
        class="pending-item"
      >
        <span>
          <b>{{ item.courseName || `课程 #${item.courseId}` }}</b>
          <small>{{ item.teachingClassName || '教学班待定' }}</small>
        </span>
        <button class="text-btn" @click="withdrawPending(item)">撤回申请</button>
      </div>
    </div>

    <div v-if="loaded && courses.length && filtered.length" class="courses-grid-3">
      <CourseFolderCard
        v-for="course in filtered"
        :key="course.id"
        :course="course"
        :role="role"
        :dropping="dropping"
        :spotlight="spotlightId === course.id"
        @open="open"
        @drop="askDrop"
        @spotlight="spotlightId = $event"
      />
      <button class="create-card" @click="onPrimary">
        <span aria-hidden="true">+</span>
        <b>{{ primaryLabel }}</b>
        <span>{{
          role === 'student'
            ? joinable.length
              ? `${joinable.length} 门课程可选，加入后进入课程空间`
              : '暂无可加入课程，可联系教师确认开课'
            : '配置学期、教师与教学班后生成课程空间'
        }}</span>
      </button>
    </div>
    <div v-else-if="loaded" class="card empty-state">
      <span class="e-ico"><Icon name="book" /></span>
      <b>{{ emptyTitle }}</b>
    </div>

    <div v-else class="courses-skeleton" role="status" aria-label="正在加载课程">
      <div v-for="index in 3" :key="index" class="card courses-skeleton-card" aria-hidden="true">
        <SkeletonBlock :lines="3" :height="14" :widths="['46%', '100%', '72%']" />
      </div>
    </div>

    <Modal v-model:open="managerOpen" title="课程管理" width="920px" :close-on-backdrop="false">
      <div v-if="courses.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th class="w-120">编号</th>
              <th>课程名称</th>
              <th class="w-120">教师</th>
              <th class="w-140">学期</th>
              <th class="w-80">状态</th>
              <th class="w-180 th-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="course in courses" :key="course.id">
              <td class="mono">{{ course.code || '—' }}</td>
              <td>{{ course.name }}</td>
              <td>{{ course.teacher || '—' }}</td>
              <td>{{ course.semester || '—' }}</td>
              <td>
                <span class="chip" :class="course.status === 'INACTIVE' ? 'chip-mute' : 'chip-ok'">
                  {{ courseStatusLabel(course.status) }}
                </span>
              </td>
              <td>
                <div class="row-actions">
                  <button
                    class="text-btn"
                    :disabled="courseActionId === course.id"
                    @click="toggleCourse(course)"
                  >
                    {{ course.status === 'INACTIVE' ? '启用' : '停用' }}
                  </button>
                  <button
                    class="text-btn danger"
                    :disabled="courseActionId === course.id"
                    @click="askDeleteCourse(course)"
                  >
                    删除
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else class="empty-state compact"><b>暂无课程</b></div>
      <template #footer>
        <button class="btn btn-ghost" @click="managerOpen = false">关闭</button>
      </template>
    </Modal>

    <Modal
      v-model:open="deleteCourseOpen"
      title="删除课程"
      width="460px"
      :close-on-backdrop="false"
    >
      <p class="modal-text">
        确定删除「{{ deleteCourseTarget?.name || '该课程' }}」？该课程的教学班与选课记录将一并移除。
      </p>
      <p v-if="deleteCourseError" class="form-error" role="alert">{{ deleteCourseError }}</p>
      <template #footer>
        <button
          class="btn btn-ghost"
          :disabled="deleteCourseBusy"
          @click="deleteCourseOpen = false"
        >
          取消
        </button>
        <button class="btn btn-danger" :disabled="deleteCourseBusy" @click="confirmDeleteCourse">
          {{ deleteCourseBusy ? '删除中…' : '确定删除' }}
        </button>
      </template>
    </Modal>

    <Modal v-model:open="libraryOpen" title="课程库" width="860px" :close-on-backdrop="false">
      <div class="table-tools">
        <button class="btn btn-sm btn-ghost" @click="openDefinitionCreate">新增课程定义</button>
      </div>
      <div v-if="libraryLoading" class="empty-state compact"><b>正在读取课程库…</b></div>
      <div v-else-if="libraryError" class="callout">
        <span>课程库</span>
        <p>{{ libraryError }}</p>
        <button class="btn btn-ghost btn-sm" @click="loadLibrary">重试</button>
      </div>
      <div v-else-if="definitions.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th class="w-120">编号</th>
              <th>课程名称</th>
              <th class="w-64">学分</th>
              <th class="w-64">性质</th>
              <th class="w-80">状态</th>
              <th class="w-64 th-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in definitions" :key="String(row.id)">
              <td class="mono">{{ row.code }}</td>
              <td>{{ row.name }}</td>
              <td>{{ row.credits ?? '—' }}</td>
              <td>{{ row.nature || '—' }}</td>
              <td>
                <span class="chip" :class="row.status === 'INACTIVE' ? 'chip-mute' : 'chip-ok'">
                  {{ row.status === 'INACTIVE' ? '已停用' : '可用' }}
                </span>
              </td>
              <td>
                <div class="row-actions">
                  <button class="text-btn" @click="openDefinitionEdit(row)">编辑</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else class="empty-state compact"><b>课程库为空</b></div>
      <template #footer>
        <button class="btn btn-ghost" @click="libraryOpen = false">关闭</button>
      </template>
    </Modal>

    <Modal
      v-model:open="definitionOpen"
      :title="definitionEditingId === null ? '新增课程定义' : '编辑课程定义'"
      width="640px"
      :close-on-backdrop="false"
    >
      <div class="form-grid">
        <label class="field">
          <span>课程编号 *</span>
          <input
            v-model="definitionForm.code"
            class="input mono"
            data-testid="definition-code"
            maxlength="50"
            placeholder="如 CN202"
          />
        </label>
        <label class="field">
          <span>课程名称 *</span>
          <input
            v-model="definitionForm.name"
            class="input"
            data-testid="definition-name"
            maxlength="255"
          />
        </label>
        <label class="field">
          <span>学分</span>
          <input
            v-model.number="definitionForm.credits"
            class="input"
            type="number"
            min="0"
            step="0.5"
          />
        </label>
        <label class="field">
          <span>学时</span>
          <input v-model.number="definitionForm.hours" class="input" type="number" min="0" />
        </label>
        <label class="field">
          <span>课程性质</span>
          <select v-model="definitionForm.nature" class="input">
            <option value="必修">必修</option>
            <option value="选修">选修</option>
            <option value="公选">公选</option>
          </select>
        </label>
        <label class="field">
          <span>学院</span>
          <select v-model="definitionForm.collegeId" class="input">
            <option value="">不限学院</option>
            <option
              v-for="college in colleges"
              :key="String(college.id)"
              :value="String(college.id)"
            >
              {{ college.name }}
            </option>
          </select>
        </label>
        <label v-if="definitionEditingId !== null" class="field">
          <span>状态</span>
          <select v-model="definitionForm.status" class="input">
            <option value="ACTIVE">可用</option>
            <option value="INACTIVE">停用</option>
          </select>
        </label>
      </div>
      <p v-if="definitionError" class="form-error" role="alert">{{ definitionError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="definitionBusy" @click="definitionOpen = false">
          取消
        </button>
        <button class="btn btn-primary" :disabled="definitionBusy" @click="submitDefinition">
          {{ definitionBusy ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <!-- 邀请码加入：教师把教学班邀请码发到群里，学生直接输码，不必在目录里找课 -->
    <Modal v-model:open="inviteOpen" title="邀请码加入" width="420px">
      <label class="field">
        <span>教学班邀请码</span>
        <input
          v-model="inviteCode"
          class="input mono"
          maxlength="32"
          autocomplete="off"
          placeholder="输入教师提供的邀请码"
          @keyup.enter="joinByInvite"
        />
      </label>
      <p v-if="inviteError" class="form-error" role="alert">{{ inviteError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="inviteJoining" @click="inviteOpen = false">
          取消
        </button>
        <button
          class="btn btn-primary"
          :disabled="inviteJoining || !inviteCode.trim()"
          @click="joinByInvite"
        >
          {{ inviteJoining ? '加入中…' : '加入' }}
        </button>
      </template>
    </Modal>

    <!-- 选班：同一开课任务下有多个启用教学班时，先选班再加入 -->
    <Modal v-model:open="sectionOpen" title="选择教学班" width="420px">
      <div class="section-list">
        <label v-for="item in sections" :key="String(item.id)" class="section-option">
          <input v-model="selectedSectionId" type="radio" :value="String(item.id)" />
          <span>{{ item.name || `教学班 ${item.id}` }}</span>
          <small>
            {{
              item.remaining != null
                ? `余 ${item.remaining} 人`
                : item.capacity
                  ? `${item.capacity} 人`
                  : '不限'
            }}
          </small>
        </label>
      </div>
      <template #footer>
        <button class="btn btn-ghost" :disabled="joining" @click="sectionOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="joining" @click="confirmJoinSection">
          {{ joining ? '加入中…' : '加入' }}
        </button>
      </template>
    </Modal>

    <!-- 退选二次确认 -->
    <Modal v-model:open="dropOpen" title="退选课程" width="480px" :close-on-backdrop="false">
      <p class="modal-text">
        确定退选「{{ dropTarget?.name || '该课程' }}」？退选后将从「我的课程」移除，学习记录保留。
      </p>
      <label class="check-row drop-check">
        <input v-model="dropConfirmed" type="checkbox" data-testid="drop-confirm" />
        <span>我已确认课程与教学班，退选后可重新选课</span>
      </label>
      <template #footer>
        <button class="btn btn-ghost" :disabled="dropping" @click="dropOpen = false">取消</button>
        <button class="btn btn-danger" :disabled="dropping || !dropConfirmed" @click="runDrop">
          {{ dropping ? '退选中…' : '确定退选' }}
        </button>
      </template>
    </Modal>
  </section>
  <CapabilityPanel
    v-if="role === 'student'"
    title="课程门户申请"
    :action-ids="['catalog', 'catalog-detail', 'catalog-apply', 'catalog-my-apps']"
  />
  <CapabilityPanel
    v-else-if="role === 'admin'"
    title="课程治理批处理"
    :action-ids="['admin-batch-teacher', 'admin-batch-recycle']"
  />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import Icon from '../../../design/components/Icon.vue'
import Modal from '../../../design/components/Modal.vue'
import CourseFolderCard from '../components/CourseFolderCard.vue'
import SkeletonBlock from '../../../design/components/SkeletonBlock.vue'
import courseStudentApi from '@/features/course/api/student'
import {
  createCourseDefinition,
  deleteCourse,
  getCourseDefinitions,
  toggleCourseStatus,
  updateCourseDefinition,
} from '@/features/course/api/course'
import { getColleges } from '@/features/admin/api/admin'
import { pageDef, type Role } from '../../../app/navigation/nav'
import { useUi } from '../../../design/composables/ui'
import { getCourses, getCourseCatalog, type CourseCard } from '../api/index'
import { pickList, unwrap } from '@/shared/utils/response'
import { useAuthStore } from '@/shared/stores/auth'

const router = useRouter()
const { role, roleLabel, toast } = useUi()
const courses = ref<CourseCard[]>([])
const loaded = ref(false)
const spotlightId = ref<number | null>(null)
const searchInput = ref<HTMLInputElement | null>(null)
const filter = ref<'all' | 'active' | 'done'>('all')
const keyword = ref('')
const semester = ref('')
// 学生「加入课程」：服务端返回的真实可加入目录（已过审、启用、未结课、有班、未满、未加入）。
const selectedCourseId = ref<number | ''>('')
interface JoinableSection {
  id?: number | string
  name?: string
  capacity?: number | null
  enrolled?: number | null
  remaining?: number | null
}
interface JoinableCourse {
  id: number
  name: string
  code?: string
  semester?: string
  sections: JoinableSection[]
}
interface PendingApplication {
  enrollmentId?: number | string
  courseId?: number | string
  courseName?: string
  courseCode?: string
  teachingClassName?: string
  enrolledAt?: string
}
const joinable = ref<JoinableCourse[]>([])
const pendingApplications = ref<PendingApplication[]>([])
const joining = ref(false)
// 邀请码加入：教师把码发到班级群，学生不必先找到课程。
const inviteOpen = ref(false)
const inviteCode = ref('')
const inviteJoining = ref(false)
const inviteError = ref('')
// 选班：一门开课任务可能有多个启用教学班，加入前必须先确定教学班。
const sectionOpen = ref(false)
const sections = ref<
  { id?: number | string; name?: string; capacity?: number | null; remaining?: number | null }[]
>([])
const selectedSectionId = ref('')
const pendingCourseId = ref<number | null>(null)
// 退选：后端 DELETE /student/courses/{courseId}/enroll 已存在，二次确认后走真实写口。
const dropOpen = ref(false)
const dropTarget = ref<CourseCard | null>(null)
const dropping = ref(false)
const dropConfirmed = ref(false)

interface DefinitionRow {
  id?: number | string
  code?: string
  name?: string
  credits?: number | string | null
  hours?: number | null
  nature?: string
  collegeId?: number | string | null
  status?: string
}

interface CollegeRow {
  id?: number | string
  name?: string
}

const libraryOpen = ref(false)
const libraryLoading = ref(false)
const libraryError = ref('')
const definitions = ref<DefinitionRow[]>([])
const colleges = ref<CollegeRow[]>([])
const definitionOpen = ref(false)
const definitionEditingId = ref<number | string | null>(null)
const definitionBusy = ref(false)
const definitionError = ref('')
const definitionForm = reactive({
  code: '',
  name: '',
  credits: 3,
  hours: 48,
  nature: '选修',
  collegeId: '',
  status: 'ACTIVE',
})

const managerOpen = ref(false)
const courseActionId = ref<number | null>(null)
const deleteCourseOpen = ref(false)
const deleteCourseTarget = ref<CourseCard | null>(null)
const deleteCourseBusy = ref(false)
const deleteCourseError = ref('')

const def = computed(() => pageDef(role.value as Role, 'courses'))
const todayLabel = computed(() =>
  new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: 'long', day: 'numeric' }).format(
    new Date(),
  ),
)
const primaryLabel = computed(() => (role.value === 'student' ? '加入课程' : '新建课程'))
const doneCount = computed(() => courses.value.filter((course) => course.progress >= 100).length)
const activeCount = computed(() => courses.value.length - doneCount.value)
const filterOptions = computed(() => [
  { value: 'all' as const, label: '全部', count: courses.value.length },
  { value: 'active' as const, label: '进行中', count: activeCount.value },
  { value: 'done' as const, label: '已完成', count: doneCount.value },
])
const summaryStudents = computed(() =>
  courses.value.reduce((sum, course) => sum + (course.students || 0), 0),
)
const summaryPending = computed(() =>
  courses.value.reduce((sum, course) => sum + (course.pending || 0), 0),
)
const summaryProgress = computed(() => {
  if (!courses.value.length) return 0
  const total = courses.value.reduce((sum, course) => sum + (course.progress || 0), 0)
  return Math.round(total / courses.value.length)
})
const summaryCourses = computed(() => courses.value.length)
const summaryLine = computed(() => {
  if (!loaded.value || !courses.value.length) return '正在读取课程…'
  if (role.value === 'student') {
    return `${summaryCourses.value} 门课程在学 · 平均进度 ${summaryProgress.value}% · ${summaryPending.value} 项待处理`
  }
  return `${summaryCourses.value} 门课程 · ${summaryStudents.value} 名学生 · ${summaryPending.value} 项待批阅`
})
const semesters = computed(() =>
  [...new Set(courses.value.map((course) => course.semester).filter(Boolean))].sort(),
)
const filtered = computed(() => {
  let rows =
    filter.value === 'done'
      ? courses.value.filter((course) => course.progress >= 100)
      : filter.value === 'active'
        ? courses.value.filter((course) => course.progress < 100)
        : [...courses.value]
  const text = keyword.value.trim().toLowerCase()
  if (text) {
    rows = rows.filter((course) =>
      `${course.name}${course.code}${course.teacher}`.toLowerCase().includes(text),
    )
  }
  if (semester.value) {
    rows = rows.filter((course) => course.semester === semester.value)
  }
  return rows.sort((a, b) => b.progress - a.progress)
})
const emptyTitle = computed(() => {
  if (keyword.value.trim() || semester.value) return '没有匹配的课程'
  if (filter.value === 'done') return '暂无已完成课程'
  return '暂无课程'
})

/**
 * 课程卡在新标签页打开：列表页状态（筛选、滚动位置）不被覆盖，
 * 也便于同时对照多门课。href 走 router.resolve，保留 base 与查询串。
 * 返回列表 = 关掉课程标签页（原列表页仍在，不会叠出第二份）。
 */
function open(id: number) {
  const href = router.resolve(`/${role.value}/courses/${id}/overview`).href
  // 新标签页是独立 JS 上下文、读不到本页的 sessionStorage：先把当前登录态
  // （非敏感 user）镜像到 localStorage，否则新页会被守卫判成未登录弹回 /login。
  useAuthStore().mirrorUserForNewTab()
  window.open(href, '_blank', 'noopener')
}

/** 可加入课程由服务端判定，前端不再拉全量课程目录自行过滤。 */
async function refreshJoinable() {
  try {
    const payload = unwrap<unknown>(await courseStudentApi.getJoinableCourses())
    const rows = pickList<Record<string, unknown>>(payload)
    joinable.value = rows
      .map((row) => ({
        id: Number(row.id ?? row.courseId ?? 0),
        name: String(row.name ?? row.courseName ?? ''),
        code: String(row.code ?? ''),
        semester: String(row.semester ?? ''),
        sections: pickList<Record<string, unknown>>(row.teachingClasses).map((item) => ({
          id: item.id as number | string | undefined,
          name: item.name as string | undefined,
          capacity: item.capacity as number | null | undefined,
          enrolled: item.enrolled as number | null | undefined,
          remaining: item.remaining as number | null | undefined,
        })),
      }))
      .filter((row) => row.id > 0 && row.sections.length > 0)
    if (
      selectedCourseId.value &&
      !joinable.value.some((course) => course.id === Number(selectedCourseId.value))
    ) {
      selectedCourseId.value = ''
    }
  } catch {
    joinable.value = []
  }
}

async function refreshPending() {
  if (role.value !== 'student') {
    pendingApplications.value = []
    return
  }
  try {
    const payload = unwrap<unknown>(await courseStudentApi.getPendingEnrollments())
    pendingApplications.value = pickList<PendingApplication>(payload)
  } catch {
    pendingApplications.value = []
  }
}

async function joinSelectedCourse() {
  const courseId = Number(selectedCourseId.value)
  if (!courseId) {
    toast(joinable.value.length ? '请先选择要加入的课程' : '暂无可加入的课程', 'warn')
    return
  }
  const course = joinable.value.find((item) => item.id === courseId)
  sections.value = course?.sections ?? []
  if (!sections.value.length) {
    toast('该课程暂无启用教学班', 'warn')
    return
  }
  if (sections.value.length === 1) {
    await enrollWithSection(courseId, sections.value[0].id)
    return
  }
  pendingCourseId.value = courseId
  selectedSectionId.value = String(sections.value[0].id)
  sectionOpen.value = true
}

async function enrollWithSection(courseId: number, teachingClassId: unknown) {
  joining.value = true
  try {
    const result = unwrap<{ approvalStatus?: string }>(
      await courseStudentApi.enrollCourse(courseId, teachingClassId as number | string),
    )
    if (result?.approvalStatus === 'PENDING') {
      toast('已提交申请，等待教师审核', 'ok')
    } else {
      toast('已加入课程', 'ok')
    }
    selectedCourseId.value = ''
    sectionOpen.value = false
    pendingCourseId.value = null
    courses.value = await getCourses('student', true)
    await Promise.all([refreshJoinable(), refreshPending()])
  } catch (error) {
    const message = errorText(error, '加入课程失败，请稍后重试')
    toast(message, 'warn')
  } finally {
    joining.value = false
  }
}

/** 撤回待审核申请：复用退课状态机，申请记录保留为已取消。 */
async function withdrawPending(item: PendingApplication) {
  if (item.courseId == null) return
  try {
    await courseStudentApi.unenrollCourse(item.courseId)
    toast('已撤回申请', 'ok')
    await Promise.all([refreshPending(), refreshJoinable()])
  } catch (error) {
    toast(errorText(error, '撤回失败，请稍后重试'), 'warn')
  }
}

async function confirmJoinSection() {
  if (!selectedSectionId.value || pendingCourseId.value == null) return
  await enrollWithSection(pendingCourseId.value, selectedSectionId.value)
}

async function joinByInvite() {
  const code = inviteCode.value.trim()
  if (!code || inviteJoining.value) return
  inviteJoining.value = true
  inviteError.value = ''
  try {
    const result = unwrap<{ approvalStatus?: string }>(await courseStudentApi.enrollByInviteCode(code))
    if (result?.approvalStatus === 'PENDING') {
      toast('已提交申请，等待教师审核', 'ok')
    } else {
      toast('已加入课程', 'ok')
    }
    inviteOpen.value = false
    inviteCode.value = ''
    courses.value = await getCourses('student', true)
    await Promise.all([refreshJoinable(), refreshPending()])
  } catch (error) {
    inviteError.value = errorText(error, '邀请码无效或已过期')
  } finally {
    inviteJoining.value = false
  }
}

/** 打开退选确认弹层（二次确认后才发写请求）。 */
function askDrop(course: CourseCard) {
  dropTarget.value = course
  dropConfirmed.value = false
  dropOpen.value = true
}

async function runDrop() {
  const course = dropTarget.value
  if (!course || !dropConfirmed.value) return
  dropping.value = true
  try {
    // 后端契约：StudentController.unenrollCourse —— DELETE /student/courses/{courseId}/enroll，
    // 路径参数、无请求体；成功后 GET /student/courses 不再返回该课。
    await courseStudentApi.unenrollCourse(course.id)
    toast('已退选课程', 'ok')
    dropOpen.value = false
    dropTarget.value = null
    courses.value = await getCourses('student', true)
    await Promise.all([refreshJoinable(), refreshPending()])
  } catch {
    toast('退选失败，请稍后重试', 'warn')
  } finally {
    dropping.value = false
  }
}

function goTeachingClasses() {
  router.push('/teacher/advising')
}

async function onPrimary() {
  if (role.value === 'teacher') {
    router.push('/teacher/courses/create')
    return
  }
  if (role.value === 'admin') {
    router.push('/admin/courses/create')
    return
  }
  if (role.value === 'student') {
    await joinSelectedCourse()
  }
}

function errorText(error: unknown, fallback: string): string {
  const err = error as { response?: { data?: { message?: string } }; message?: string } | null
  return err?.response?.data?.message || fallback
}

function definitionErrorText(error: unknown): string {
  return errorText(error, '保存失败，请稍后重试')
}

async function loadLibrary() {
  libraryLoading.value = true
  libraryError.value = ''
  try {
    const [definitionPayload, collegePayload] = await Promise.all([
      getCourseDefinitions(),
      getColleges(),
    ])
    const definitionRows = pickList<DefinitionRow>(unwrap(definitionPayload))
    const collegeRows = pickList<CollegeRow>(unwrap(collegePayload))
    definitions.value = definitionRows
    colleges.value = collegeRows
  } catch {
    libraryError.value = '课程库读取失败，请稍后重试'
  } finally {
    libraryLoading.value = false
  }
}

function openLibrary() {
  libraryOpen.value = true
  void loadLibrary()
}

function openDefinitionCreate() {
  definitionEditingId.value = null
  definitionError.value = ''
  Object.assign(definitionForm, {
    code: '',
    name: '',
    credits: 3,
    hours: 48,
    nature: '选修',
    collegeId: colleges.value[0]?.id ? String(colleges.value[0].id) : '',
    status: 'ACTIVE',
  })
  definitionOpen.value = true
}

function openDefinitionEdit(row: DefinitionRow) {
  definitionEditingId.value = row.id ?? null
  definitionError.value = ''
  Object.assign(definitionForm, {
    code: String(row.code || ''),
    name: String(row.name || ''),
    credits: Number(row.credits ?? 0),
    hours: Number(row.hours ?? 0),
    nature: String(row.nature || '选修'),
    collegeId: row.collegeId == null ? '' : String(row.collegeId),
    status: String(row.status || 'ACTIVE'),
  })
  definitionOpen.value = true
}

async function submitDefinition() {
  if (definitionBusy.value) return
  const code = definitionForm.code.trim().toUpperCase()
  const name = definitionForm.name.trim()
  if (!code) {
    definitionError.value = '请填写课程编号'
    return
  }
  if (!name) {
    definitionError.value = '请填写课程名称'
    return
  }
  if (!Number.isFinite(Number(definitionForm.credits)) || Number(definitionForm.credits) < 0) {
    definitionError.value = '学分必须是非负数字'
    return
  }
  definitionBusy.value = true
  definitionError.value = ''
  const payload = {
    code,
    name,
    credits: Number(definitionForm.credits),
    hours: Number(definitionForm.hours) || 0,
    nature: definitionForm.nature,
    collegeId: definitionForm.collegeId ? Number(definitionForm.collegeId) : undefined,
    status: definitionForm.status,
  }
  try {
    const editing = definitionEditingId.value
    if (editing === null || editing === undefined) {
      await createCourseDefinition(payload)
      toast('课程定义已创建', 'ok')
    } else {
      await updateCourseDefinition(editing, payload)
      toast('课程定义已更新', 'ok')
    }
    definitionOpen.value = false
    await loadLibrary()
  } catch (error) {
    definitionError.value = definitionErrorText(error)
  } finally {
    definitionBusy.value = false
  }
}

function courseStatusLabel(status: string): string {
  const key = String(status || '').toUpperCase()
  if (key === 'INACTIVE') return '已停用'
  if (key === 'ACTIVE') return '启用'
  return status || '—'
}

async function refreshCourses() {
  courses.value = await getCourses('admin')
}

async function toggleCourse(course: CourseCard) {
  if (courseActionId.value === course.id) return
  courseActionId.value = course.id
  try {
    await toggleCourseStatus(course.id)
    toast(String(course.status).toUpperCase() === 'INACTIVE' ? '课程已启用' : '课程已停用', 'ok')
    await refreshCourses()
  } catch {
    toast('课程状态切换失败，请稍后重试', 'warn')
  } finally {
    courseActionId.value = null
  }
}

function askDeleteCourse(course: CourseCard) {
  deleteCourseTarget.value = course
  deleteCourseError.value = ''
  deleteCourseOpen.value = true
}

async function confirmDeleteCourse() {
  const course = deleteCourseTarget.value
  if (!course || deleteCourseBusy.value) return
  deleteCourseBusy.value = true
  deleteCourseError.value = ''
  try {
    await deleteCourse(course.id)
    toast('课程已删除', 'ok')
    deleteCourseOpen.value = false
    deleteCourseTarget.value = null
    await refreshCourses()
  } catch (error) {
    deleteCourseError.value = definitionErrorText(error)
  } finally {
    deleteCourseBusy.value = false
  }
}

onMounted(async () => {
  try {
    // 课程页是“我的课程”的权威入口：进入页面时强制回源，避免后台
    // 选课数据修复后仍命中当前 SPA 会话里的旧课程缓存。
    const rows = await getCourses(role.value as Role, true)
    // 驾驶舱只回课程名与进度；编号/学期/教师从课程目录补齐（同源真实数据）。
    if (role.value !== 'admin') {
      const catalog = await getCourseCatalog()
      const byId = new Map(catalog.map((item) => [item.id, item]))
      courses.value = rows.map((course) => ({
        ...course,
        code: course.code || byId.get(course.id)?.code || '',
        semester: course.semester || byId.get(course.id)?.semester || '',
        teacher: course.teacher || byId.get(course.id)?.teacher || '',
      }))
      if (role.value === 'student') await Promise.all([refreshJoinable(), refreshPending()])
    } else {
      courses.value = rows
    }
  } finally {
    loaded.value = true
  }
})
</script>

<style scoped>
.section-list {
  display: grid;
  gap: 6px;
}
.section-option {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 36px;
  padding: 0 8px;
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
  cursor: pointer;
}
.section-option small {
  margin-left: auto;
  color: var(--ink-3);
}
.drop-check {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 12px;
  font-size: 13px;
  color: var(--ink-2);
}
.drop-check input {
  width: 16px;
  height: 16px;
}
.courses-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-top: 4px;
}
.courses-skeleton {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
  margin-top: 16px;
}
.courses-skeleton-card {
  padding: 18px;
}
@media (max-width: 1180px) {
  .courses-skeleton {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 760px) {
  .courses-skeleton {
    grid-template-columns: minmax(0, 1fr);
  }
}
.courses-toolbar-grow {
  flex: 1;
}
.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}
.filter-chip {
  height: 32px;
  padding: 0 14px;
  border: 1px solid var(--line);
  border-radius: var(--r-chip);
  background: var(--glass-wash);
  color: var(--ink-3);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
  transition:
    background 0.16s ease,
    color 0.16s ease,
    border-color 0.16s ease;
}
.filter-chip:hover {
  color: var(--ink-2);
  background: var(--glass-ctl);
}
.filter-chip.is-active {
  border-color: var(--white-line-2);
  background: var(--glass-ctl);
  color: var(--ink);
  box-shadow: 0 1px 2px rgba(20, 40, 36, 0.06);
}
.filter-chip b {
  margin-left: 4px;
  color: var(--ink-4);
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}
.filter-chip.is-active b {
  color: var(--ink-3);
}
.courses-search {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 32px;
  min-width: 220px;
  max-width: 300px;
  flex: 1 1 220px;
  padding: 0 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-chip);
  background: var(--glass-ctl);
  color: var(--ink-3);
}
.courses-search .icon {
  flex: none;
  width: 14px;
  height: 14px;
}
.courses-search input {
  flex: 1;
  min-width: 0;
  border: 0;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: 12px;
  outline: none;
}
.courses-search input::placeholder {
  color: var(--ink-4);
}
.pending-strip {
  display: grid;
  gap: 8px;
  padding: 12px 14px;
  border-color: color-mix(in srgb, var(--warn) 28%, var(--line));
}
.pending-strip-head,
.pending-item {
  display: flex;
  align-items: center;
  gap: 12px;
}
.pending-strip-head {
  justify-content: space-between;
  font-size: 12px;
  color: var(--ink-3);
}
.pending-item {
  justify-content: space-between;
  padding-top: 8px;
  border-top: 1px solid var(--line);
  font-size: 13px;
}
.pending-item > span {
  display: grid;
  gap: 2px;
  min-width: 0;
}
.pending-item b {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pending-item small {
  color: var(--ink-3);
  font-size: 12px;
}
@media (max-width: 1180px) {
  .courses-search {
    max-width: none;
  }
}
@media (max-width: 760px) {
  .courses-toolbar-grow {
    display: none;
  }
  .courses-search {
    flex-basis: 100%;
    max-width: none;
  }
}
</style>
