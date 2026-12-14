<template>
  <div v-if="!validTab" class="card empty-state">
    <b>未知的课程页签</b>
    <p>正在返回课程概览…</p>
  </div>
  <template v-else>
    <!-- 2026-12-06 重排：原来「返回课程库」独占一行、标题一行、状态 chips 再一行，
         三段竖排把课程头撑到 118px，右侧只剩一个进度环和三个按钮，中间大片留白。
         现在收成一行：返回图标 + 课程名 + 状态 chips | 进度 | 主操作。 -->
    <header class="course-head course-hero">
      <div class="course-title-line">
        <button
          class="course-back"
          type="button"
          title="返回课程库"
          aria-label="返回课程库"
          @click="backToCourses"
        >
          <Icon name="chevron" />
        </button>
        <div class="course-head-main">
          <!-- 课程名以打字机式浮现：逐字给视觉，完整文本交给读屏（aria-label） -->
          <h1
            class="course-title-type"
            :class="{ 'is-typing': !titleTypedDone }"
            :aria-label="courseTitleText"
          >
            <span aria-hidden="true">{{ titleTyped }}</span>
          </h1>
          <!-- 这排是纯展示的课程信息，不是可点按钮：用 title/aria 明确语义，
               并让鼠标不要表现成可点（视觉保持不变，避免动到视觉基线） -->
          <div
            v-if="statusVisible || courseMetaItems.length"
            class="course-head-meta"
            title="课程信息"
            aria-label="课程信息"
          >
            <span v-if="statusVisible" class="course-status" :class="statusChip.cls">
              {{ statusChip.text }}
            </span>
            <span v-for="item in courseMetaItems" :key="item">{{ item }}</span>
          </div>
        </div>
        <div v-if="courseCard || heroActions.length" class="course-hero-side">
          <div v-if="courseCard" class="course-hero-meter">
            <ProgressRing :value="courseCard.progress" :size="40" compact label="课程进度" />
            <div class="course-hero-meter-copy">
              <b>{{ Math.round(courseCard.progress) }}%</b>
              <em v-if="heroFacts.length">
                <span v-for="fact in heroFacts" :key="fact.label">
                  {{ fact.value }} {{ fact.label }}
                </span>
              </em>
            </div>
          </div>
          <div v-if="heroActions.length" class="course-hero-actions">
            <button
              v-for="action in heroActions"
              :key="action.tab"
              class="btn btn-sm"
              :class="action.primary ? 'btn-primary' : 'btn-ghost'"
              @click="goTab(action.tab)"
            >
              {{ action.label }}
            </button>
          </div>
        </div>
      </div>
    </header>

    <div v-if="showArchiveBanner" class="course-archive-banner">
      <span>课程已结课归档：新增作业、考试、资料等教学写入已冻结，查看、批阅与导出不受影响。</span>
      <button class="btn btn-sm btn-ghost" @click="goTab('settings')">去设置恢复</button>
    </div>

    <div class="course-workspace">
      <div class="course-body">
        <CourseOverviewTab
          v-if="currentTab === 'overview'"
          :course-id="courseId"
          :role="role"
          :course="courseRecord"
        />
        <GradingTab v-else-if="currentTab === 'grading'" :course-id="courseId" :role="role" />
        <TasksTab
          v-else-if="currentTab === 'tasks' && (role === 'teacher' || role === 'student')"
          :course-id="courseId"
          :role="role"
        />
        <ChaptersTab
          v-else-if="currentTab === 'chapters' && role === 'teacher'"
          :course-id="courseId"
        />
        <TeacherClassesTab
          v-else-if="currentTab === 'classes' && role === 'teacher'"
          :course-id="courseId"
        />
        <GroupsTab
          v-else-if="currentTab === 'groups' && (role === 'teacher' || role === 'student')"
          :course-id="courseId"
          :role="role"
        />
        <GroupTasksTab
          v-else-if="currentTab === 'groupTasks' && (role === 'teacher' || role === 'student')"
          :course-id="courseId"
          :role="role"
        />
        <ReaderTab
          v-else-if="currentTab === 'chapters' && role === 'student'"
          :course-id="courseId"
          :point-id="routePointId"
        />
        <AnalyticsTab v-else-if="currentTab === 'analytics'" :course-id="courseId" />
        <AdminReadOnlyTab v-else-if="adminReadOnly" :tab="currentTab" />
        <KnowledgeGraphTab
          v-else-if="currentTab === 'graph' && (role === 'teacher' || role === 'student')"
          :course-id="courseId"
          :mode="role === 'student' ? 'student' : 'teacher'"
        />
        <KnowledgeManagementView
          v-else-if="currentTab === 'knowledge' && role === 'teacher'"
          :embed-course-id="courseId"
        />
        <AiCenterTab
          v-else-if="currentTab === 'ai' && (role === 'teacher' || role === 'student')"
          :course-id="courseId"
          :mode="role === 'student' ? 'student' : 'teacher'"
        />
        <GradesTab
          v-else-if="currentTab === 'grades' && role === 'student'"
          :role="role"
          :course-id="courseId"
        />
        <TeacherGradesView
          v-else-if="currentTab === 'grades' && role === 'teacher'"
          :embed-course-id="courseId"
        />
        <TeacherBankView
          v-else-if="currentTab === 'bank' && role === 'teacher'"
          :course-id="courseId"
          :point-id="routePointId"
        />
        <TeacherExamsView
          v-else-if="currentTab === 'exams' && role === 'teacher'"
          :course-id="courseId"
          :initial-tab="route.query.tab === 'proctor' ? 'proctor' : 'papers'"
        />
        <StudentExamPanel
          v-else-if="currentTab === 'exams' && role === 'student'"
          :course-id="courseId"
        />
        <StudentPracticeTab
          v-else-if="currentTab === 'practice' && role === 'student'"
          :course-id="courseId"
          :point-id="routePointId"
          :intervention-id="routeInterventionId"
        />
        <SettingsTab
          v-else-if="currentTab === 'settings' || currentTab === 'approval'"
          :role="role"
          :course="courseForSettings"
          :course-id="courseId"
          @updated="applyCourseUpdate"
        />
        <DiscussionTab
          v-else-if="currentTab === 'discussion' && (role === 'teacher' || role === 'student')"
          :course-id="courseId"
          :role="role"
          :topic-id="topicId"
        />
        <TaskPointsTab
          v-else-if="currentTab === 'points' && role === 'student'"
          :course-id="courseId"
        />
        <CourseResourcesTab
          v-else-if="currentTab === 'resources' && role === 'student'"
          :course-id="courseId"
        />
        <LearningRecordsTab
          v-else-if="currentTab === 'records' && role === 'student'"
          :course-id="courseId"
        />
        <WrongBookPanel
          v-else-if="currentTab === 'wrongbook' && role === 'student'"
          :course-id="courseId"
        />
        <InteractionView
          v-else-if="currentTab === 'interaction' && role === 'teacher'"
          :embed-course-id="courseId"
        />
        <CourseNoticesTab
          v-else-if="currentTab === 'notices' && (role === 'teacher' || role === 'student')"
          :course-id="courseId"
          :role="role"
        />
        <ClassroomActivitiesTab
          v-else-if="currentTab === 'activities' && role === 'student'"
          :course-id="courseId"
        />
        <TabUnavailable v-else />
      </div>
    </div>
  </template>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { track } from '@/shared/utils/track'
import CourseOverviewTab from './tabs/CourseOverviewTab.vue'
import AdminReadOnlyTab from './tabs/AdminReadOnlyTab.vue'
import GradesTab from './tabs/GradesTab.vue'
import ChaptersTab from './tabs/ChaptersTab.vue'
import TabUnavailable from './tabs/TabUnavailable.vue'
import { courseTabs, type Role } from '../../../app/navigation/nav'
import Icon from '../../../design/components/Icon.vue'
import ProgressRing from '../../../design/components/ProgressRing.vue'
import { useUi } from '../../../design/composables/ui'
import { useTypewriter } from '../../../design/composables/useTypewriter'
import { loadCourse, getCourses, type CourseCard, type CourseDetail } from '../api/index'

// 非首屏页签按需加载：课程页只下载当前页签，避免一次拉入全部 tab（含 xlsx / 图谱等重依赖）。
const GradingTab = defineAsyncComponent(() => import('./tabs/GradingTab.vue'))
const ReaderTab = defineAsyncComponent(() => import('./tabs/ReaderTab.vue'))
const AnalyticsTab = defineAsyncComponent(() => import('./tabs/AnalyticsTab.vue'))
const SettingsTab = defineAsyncComponent(() => import('./tabs/SettingsTab.vue'))
const TeacherClassesTab = defineAsyncComponent(() => import('./tabs/TeacherClassesTab.vue'))
const GroupsTab = defineAsyncComponent(() => import('./tabs/GroupsTab.vue'))
const GroupTasksTab = defineAsyncComponent(() => import('./tabs/GroupTasksTab.vue'))
const CourseNoticesTab = defineAsyncComponent(() => import('./tabs/CourseNoticesTab.vue'))
const ClassroomActivitiesTab = defineAsyncComponent(
  () => import('./tabs/ClassroomActivitiesTab.vue'),
)
const TeacherBankView = defineAsyncComponent(() => import('../../assessment/views/TeacherBankView.vue'))
const TeacherExamsView = defineAsyncComponent(() => import('../../assessment/views/TeacherExamsView.vue'))
const TeacherGradesView = defineAsyncComponent(() => import('../../assessment/views/TeacherGradesView.vue'))
const InteractionView = defineAsyncComponent(() => import('../../communication/views/InteractionView.vue'))
const KnowledgeManagementView = defineAsyncComponent(
  () => import('../../knowledge/views/KnowledgeManagementView.vue'),
)
const TasksTab = defineAsyncComponent(() => import('./tabs/TasksTab.vue'))
const DiscussionTab = defineAsyncComponent(() => import('./tabs/DiscussionTab.vue'))
const TaskPointsTab = defineAsyncComponent(() => import('./tabs/TaskPointsTab.vue'))
const CourseResourcesTab = defineAsyncComponent(() => import('./tabs/CourseResourcesTab.vue'))
const LearningRecordsTab = defineAsyncComponent(() => import('./tabs/LearningRecordsTab.vue'))
const KnowledgeGraphTab = defineAsyncComponent(() => import('./tabs/KnowledgeGraphTab.vue'))
const AiCenterTab = defineAsyncComponent(() => import('./tabs/AiCenterTab.vue'))
const StudentExamPanel = defineAsyncComponent(() => import('../../assessment/views/StudentExamPanel.vue'))
const StudentPracticeTab = defineAsyncComponent(() => import('./tabs/StudentPracticeTab.vue'))
const WrongBookPanel = defineAsyncComponent(() => import('../../learning/views/WrongBookPanel.vue'))

const route = useRoute()
const router = useRouter()
const { role, courseContext, setCourseContext } = useUi()

const detail = ref<CourseDetail | null>(null)
const card = ref<CourseCard | null>(null)
const fallbackName = ref('')
const courseId = computed(() => Number(route.params.id) || 0)
const routePointId = computed<number | null>(() => {
  const raw = Array.isArray(route.query.point) ? route.query.point[0] : route.query.point
  const id = Number(raw)
  return Number.isFinite(id) && id > 0 ? id : null
})
const routeInterventionId = computed<number | null>(() => {
  const raw = Array.isArray(route.query.intervention)
    ? route.query.intervention[0]
    : route.query.intervention
  const id = Number(raw)
  return Number.isFinite(id) && id > 0 ? id : null
})
const LEGACY_TAB_TARGETS: Record<string, { tab: string; query?: Record<string, string> }> = {
  proctor: { tab: 'exams', query: { tab: 'proctor' } },
  corpus: { tab: 'ai' },
}
const currentTab = computed(() => {
  const raw = String(route.params.tab || 'overview')
  return LEGACY_TAB_TARGETS[raw]?.tab || raw
})
const tabs = computed(() => courseTabs(role.value as Role))
const validTab = computed(() => tabs.value.some((tab) => tab.id === currentTab.value))
// 讨论深链：学习页右栏「讨论」与通知把 ?topic=<id> 带进课程页时直接展开该话题
const topicId = computed(() => {
  const raw = String(route.query.topic || '')
  return raw ? raw : null
})

// 管理员在这些页签没有任何接口数据面；渲染示例读数会让学生/教师读数被误当成平台事实。
const ADMIN_READONLY_TABS = new Set([
  'content',
  'bank',
  'exams',
  'grades',
  'graph',
  'aiUsage',
  'classes',
])
const adminReadOnly = computed(
  () => role.value === 'admin' && ADMIN_READONLY_TABS.has(currentTab.value),
)

const courseLabel = computed(
  () =>
    String(detail.value?.name || '') ||
    fallbackName.value ||
    courseContext.name ||
    `课程 #${courseId.value}`,
)
const courseRecord = computed(() => detail.value)
interface CourseLike {
  name?: string
  code?: string
  semester?: string
  credits?: number | null
  category?: string
  approvalStatus?: string
}
const courseForSettings = computed<CourseLike | null>(() => {
  if (!detail.value) return null
  return {
    name: String(detail.value.name ?? ''),
    code: String(detail.value.code ?? ''),
    semester: String(detail.value.semester ?? ''),
    credits: detail.value.credits == null ? null : Number(detail.value.credits),
    category: String(detail.value.category ?? ''),
    approvalStatus: String(detail.value.approvalStatus ?? ''),
  }
})
const statusChip = computed(() => {
  if (detail.value?.completedAt) return { text: '已结课', cls: 'chip-mute' }
  // demo 首芯片是课程进行状态：优先 status，审批结果只作回退，避免把「已通过」当成进行状态
  const status = String(detail.value?.status || detail.value?.approvalStatus || '')
  if (status === 'ACTIVE' || status === '进行中') return { text: '进行中', cls: 'chip-mute' }
  if (status === 'APPROVED' || status === '已通过') return { text: '已通过', cls: 'chip-ok' }
  if (status === 'PENDING' || status === '待审批') return { text: '待审批', cls: 'chip-warn' }
  if (status === 'REJECTED' || status === '已驳回') return { text: '已驳回', cls: 'chip-danger' }
  return { text: status || '课程', cls: 'chip-info' }
})
const statusVisible = computed(() => Boolean(statusChip.value.text))

/** 结课归档横幅只对教学侧显示：学生看到的是课程结束，不需要「去设置恢复」入口。 */
const showArchiveBanner = computed(
  () => Boolean(detail.value?.completedAt) && (role.value === 'teacher' || role.value === 'admin'),
)

const courseMetaItems = computed(() => {
  const data = detail.value
  if (!data) return []
  return [
    data.teacher ? `授课教师 ${data.teacher}` : '',
    String(data.semester || ''),
    String(data.code || ''),
    data.credits == null ? '' : `${data.credits} 学分`,
    card.value?.students ? `${card.value.students} 名学生` : '',
  ].filter(Boolean)
})

const courseCard = computed(() => card.value)

/** 课程名：打字机逐字浮现的取数源（放在 courseLabel 之后，避免初始化期 TDZ） */
const courseTitleText = computed(() => detail.value?.name || courseLabel.value)
const { typed: titleTyped, done: titleTypedDone } = useTypewriter(() => courseTitleText.value)

const heroFacts = computed(() => {
  const data = card.value
  if (!data) return []
  if (role.value === 'student') return []
  return [
    data.students ? { label: '学生', value: data.students } : null,
    data.pending ? { label: '待批阅', value: data.pending } : null,
  ].filter((item): item is { label: string; value: number } => Boolean(item))
})

// 2026-12-06：「知识图谱」「AI 助手」两项与左侧「课程图谱」、顶栏「AI 助手」重复，
// 课程头只留一个主操作，避免同一入口在同屏出现三次。
const heroActions = computed(() => {
  if (role.value === 'student' || role.value === 'teacher') {
    return [{ tab: 'chapters', label: '继续学习', primary: true }]
  }
  return []
})

function goTab(tab: string) {
  router.push(`/${role.value}/courses/${courseId.value}/${tab}`)
}

function backToCourses() {
  router.push(`/${role.value}/courses`)
}

async function load() {
  if (!courseId.value) return
  detail.value = await loadCourse(role.value as Role, courseId.value)
  const rows = await getCourses(role.value as Role)
  card.value = rows.find((row) => row.id === courseId.value) || null
  if (!detail.value) {
    const row = card.value
    if (row) {
      fallbackName.value = row.name || ''
      detail.value = {
        id: row.id,
        name: row.name,
        code: row.code,
        teacher: row.teacher,
        semester: row.semester,
        credits: null,
        status: row.status,
        approvalStatus: '',
        category: '',
        description: '',
        completedAt: null,
      }
    }
  }
  setCourseContext({
    id: courseId.value,
    name: String(detail.value?.name || fallbackName.value || ''),
    code: String(detail.value?.code || ''),
    semester: String(detail.value?.semester || ''),
    credits: detail.value?.credits == null ? null : Number(detail.value.credits),
    teacher: String(detail.value?.teacher || ''),
    status: statusChip.value.text,
  })
  if (!validTab.value) {
    router.replace(`/${role.value}/courses/${courseId.value}/overview`)
  }
}

// 业务埋点（2026-11-07 P2–P3 批次）：course_view 是学习漏斗的第一个事件；
// 端点未配置时 track 为 no-op，不影响页面行为。
onMounted(() => {
  track({ event: 'course_view', props: { courseId: courseId.value } })
  void load()
})

/** 设置页保存后直接用 PUT 响应回填：后端课程缓存未随更新失效，重新读会拿到旧值 */
function applyCourseUpdate(course: Record<string, unknown>) {
  if (!detail.value) return
  detail.value = { ...detail.value, ...course } as typeof detail.value
  setCourseContext({
    id: courseId.value,
    name: String(detail.value?.name || fallbackName.value || ''),
    code: String(detail.value?.code || ''),
    semester: String(detail.value?.semester || ''),
    credits: detail.value?.credits == null ? null : Number(detail.value.credits),
    teacher: String(detail.value?.teacher || ''),
    status: statusChip.value.text,
  })
}

watch(() => route.params.id, load)
watch(
  () => route.params.tab,
  (tab) => {
    const target = LEGACY_TAB_TARGETS[String(tab || '')]
    if (target) {
      router.replace({
        path: `/${role.value}/courses/${courseId.value}/${target.tab}`,
        query: target.query,
      })
      return
    }
    if (tab && !tabs.value.some((item) => item.id === tab)) {
      router.replace(`/${role.value}/courses/${courseId.value}/overview`)
    }
  },
  { immediate: true, flush: 'post' },
)
</script>

<style scoped>
/* 结课归档只读提示：一条通栏，不加副标题式解释 */
.course-archive-banner {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 0 0 12px;
  padding: 10px 14px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface-2);
  color: var(--ink-2);
  font-size: 13px;
}
.course-archive-banner span {
  flex: 1;
  min-width: 0;
}
.course-title-line {
  align-items: center;
}
.course-head-main {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 4px 12px;
  min-width: 0;
  flex: 1;
}
/* 课程名是页内主标题：此前没有任何规则给它设字号，走的是浏览器默认 h1（2em≈38px），
   视觉重量压过下方内容区。收敛到 26–32px，与元信息行、进度环形成清晰层级。 */
.course-title-line h1 {
  font-size: 22px;
  line-height: 1.25;
  letter-spacing: -0.02em;
  overflow-wrap: anywhere;
}
.course-hero-side {
  display: flex;
  flex: none;
  align-items: center;
  gap: 14px;
  margin-left: auto;
  padding-left: 12px;
}
.course-hero-meter {
  display: flex;
  align-items: center;
  gap: 8px;
}
.course-hero-meter-copy {
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.course-hero-meter-copy b {
  color: var(--ink);
  font-family: var(--font-mono);
  font-size: 15px;
  font-weight: 600;
  line-height: 1.15;
}
.course-hero-meter-copy em {
  display: flex;
  flex-wrap: wrap;
  gap: 0 8px;
  color: var(--ink-3);
  font-size: 10.5px;
  font-style: normal;
  line-height: 1.4;
}
.course-hero-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.course-hero-actions .btn {
  height: 32px;
  padding: 0 12px;
  font-size: 12px;
}
@media (max-width: 900px) {
  .course-title-line {
    flex-wrap: wrap;
  }
  .course-hero-side {
    width: 100%;
    justify-content: space-between;
    margin-left: 0;
    padding-left: 0;
  }
}
</style>
