<template>
  <aside class="sidenav" :class="`role-${role}`" aria-label="主导航">
    <!-- 折叠手柄：固定在侧栏顶部，不再骑跨右缘 -->
    <div class="nav-rail-head">
      <button
        class="side-collapse"
        :aria-label="sidebarCollapsed ? '展开导航' : '收起导航'"
        :aria-expanded="sidebarCollapsed ? 'false' : 'true'"
        @click="sidebarCollapsed = !sidebarCollapsed"
      >
        <Icon name="chevron" />
      </button>
    </div>

    <div class="nav-scroll">
      <template v-if="isCourse">
        <button class="rail-back" @click="go(`/${role}/courses`)">
          <Icon name="chevron" />
          <span v-if="!sidebarCollapsed">全部课程</span>
        </button>

        <div class="rail-course">
          <span class="rail-course-mark" aria-hidden="true"><Icon name="book" /></span>
          <!-- 原生 select 展开后是系统默认样式，与本站风格不搭；换成自定义下拉。
               折叠态下整个切换器不渲染（只留书籍图标）：原先靠样式层隐藏，
               换成组件后该隐藏已失效，不处理会在折叠侧栏顶部留一个空方块。 -->
          <CourseSwitcher
            v-if="courses.length && !sidebarCollapsed"
            :courses="courses"
            :model-value="courseId"
            @change="switchCourse"
          />
          <strong v-else class="rail-course-name">{{ courseLabel }}</strong>
        </div>

        <nav class="rail-tabs" :class="{ 'is-flat': !courseTabGrouped }" aria-label="课程功能">
          <div v-if="courseTabGrouped" class="rail-tabs-head">
            <span>课程功能</span>
          </div>
          <!--
            分组可折叠：14~16 个页签平铺会超出一屏，折叠后每组只留一行标题，
            需要哪组展开哪组。展开状态按「角色 + 组名」记在 localStorage，
            换角色不串味。当前页签所在的组强制展开——否则切页后看不到自己在哪。
          -->
          <section
            v-for="(section, sectionIndex) in courseTabRows"
            :id="section.label ? `rail-group-${role}-${groupIndex(section)}` : undefined"
            :key="section.label || 'all'"
            class="rail-tab-group"
            :class="{ 'is-collapsed': isGroupCollapsed(section) }"
          >
            <button
              v-if="section.label"
              class="rail-tab-group-label"
              type="button"
              :aria-expanded="!isGroupCollapsed(section)"
              :aria-controls="`rail-group-${role}-${groupIndex(section)}`"
              @click="toggleGroup(section)"
            >
              <span>{{ section.label }}</span>
              <Icon name="chevron" class="rail-group-caret" />
              <em v-if="section.items.length">{{ section.items.length }}</em>
            </button>
            <button
              v-for="tab in section.items"
              v-show="!isGroupCollapsed(section)"
              :key="tab.id"
              class="rail-tab"
              :class="{ 'is-active': currentCourseTab === tab.id }"
              :title="tab.label"
              :aria-current="currentCourseTab === tab.id ? 'page' : undefined"
              @click="goCourseTab(tab.id)"
            >
              <Icon :name="tab.icon || 'dashboard'" />
              <span class="rail-tab-label">{{ tab.label }}</span>
              <em v-if="tab.badge">{{ tab.badge }}</em>
            </button>
          </section>
        </nav>
      </template>

      <template v-else>
        <div v-for="group in groups" :key="group.label" class="nav-group">
          <div class="nav-group-label">
            <span>{{ group.label }}</span>
          </div>
          <button
            v-for="item in group.items"
            :key="item.id"
            class="nav-item"
            :class="{ 'is-active': isActive(item.path), 'is-icon-only': sidebarCollapsed }"
            :title="item.label"
            :aria-current="isActive(item.path) ? 'page' : undefined"
            @click="go(item.path)"
          >
            <Icon :name="item.icon" />
            <span class="nav-label">{{ item.label }}</span>
            <span
              v-if="item.id === 'messages' && unread > 0"
              class="nav-badge hot"
              :class="{ 'is-dot': sidebarCollapsed }"
              >{{ sidebarCollapsed ? '' : unread }}</span
            >
          </button>
        </div>
        <button
          v-if="role === 'admin' && adminMoreCount > 0"
          class="rail-more"
          :aria-expanded="moreOpen ? 'true' : 'false'"
          :aria-hidden="sidebarCollapsed ? 'true' : undefined"
          :tabindex="sidebarCollapsed ? -1 : 0"
          @click="moreOpen = !moreOpen"
        >
          <Icon :name="moreOpen ? 'chevron' : 'plus'" />
          <span>{{ moreOpen ? '收起更多功能' : `更多功能 ${adminMoreCount}` }}</span>
        </button>
      </template>

      <div v-if="!isCourse" class="rail-hint">{{ termHint }}</div>
    </div>
  </aside>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Icon from './Icon.vue'
import CourseSwitcher from '../../features/course/components/CourseSwitcher.vue'
import { useUi } from '../composables/ui'
import { courseTabSections, navGroups } from '../../app/navigation/nav'
import { getCourses, type CourseCard } from '../../features/course/api/index'

const route = useRoute()
const router = useRouter()
const { auth, role, unread, courseContext, mobileNavOpen, sidebarCollapsed } = useUi()

const courses = ref<CourseCard[]>([])
const isCourse = computed(() => Boolean(route.meta.courseSpace))
const courseId = computed(() => Number(route.params.id) || courseContext.id || 0)
const moreOpen = ref(false)
const ADMIN_PRIMARY = [
  'users',
  'roles',
  'semesters',
  'adminClasses',
  'approvals',
  'courses',
  'audit',
  'system',
]
const allRows = computed(() =>
  navGroups(role.value)
    .map((group) => ({
      ...group,
      items: group.items.filter((item) => item.id !== 'profile' || role.value === 'student'),
    }))
    .filter((group) => group.items.length > 0),
)
const adminSplit = computed(() => {
  const items = allRows.value.flatMap((group) => group.items)
  const byId = new Map(items.map((item) => [item.id, item]))
  const primary = ADMIN_PRIMARY.map((id) => byId.get(id)).filter(
    (item): item is NonNullable<typeof item> => Boolean(item),
  )
  const primaryIds = new Set(primary.map((item) => item.id))
  return { primary, rest: items.filter((item) => !primaryIds.has(item.id)) }
})
const adminMoreCount = computed(() => (role.value === 'admin' ? adminSplit.value.rest.length : 0))
// 学生端按设计文档保留「个人中心」一级入口；教师/管理员仍用顶栏账号菜单承接。
// 管理员侧栏与 demo 同口径：治理 / 系统两组常用入口，其余收进「更多功能」。
const groups = computed(() => {
  if (role.value !== 'admin') return allRows.value
  const { primary, rest } = adminSplit.value
  const result: { label: string; items: typeof primary }[] = []
  const governance = primary.filter((item) =>
    ['users', 'roles', 'semesters', 'adminClasses', 'approvals', 'courses'].includes(item.id),
  )
  const system = primary.filter((item) => ['audit', 'system'].includes(item.id))
  if (governance.length) result.push({ label: '治理', items: governance })
  if (system.length) result.push({ label: '系统', items: system })
  if (moreOpen.value && rest.length) result.push({ label: '更多', items: rest })
  return result
})

const courseLabel = computed(
  () => courseContext.name || courses.value.find((c) => c.id === courseId.value)?.name || '课程',
)
/** 侧栏底部学期线：按当前日期推算学期与教学周，不写死文案 */
const termHint = computed(() => {
  const now = new Date()
  const month = now.getMonth() + 1
  const year = now.getFullYear()
  let start: Date
  let label: string
  if (month >= 8) {
    start = new Date(year, 8, 1)
    label = `${year} 秋`
  } else if (month === 1) {
    start = new Date(year - 1, 8, 1)
    label = `${year - 1} 秋`
  } else {
    start = new Date(year, 1, 15)
    label = `${year} 春`
  }
  const week = Math.max(1, Math.floor((now.getTime() - start.getTime()) / 604800000) + 1)
  return `${label} · 第 ${week} 教学周`
})
const courseTabRows = computed(() => courseTabSections(role.value))
// 学生 / 教师的课程页签是学习通式单列：不渲染「课程功能」标题与分组标题
const courseTabGrouped = computed(() => courseTabRows.value.length > 1)
const currentCourseTab = computed(() => String(route.params.tab || 'overview'))

/**
 * 课程页签分组的折叠状态。
 *
 * 口径：
 * - 键是「角色 + 组内首个页签 id」，换角色不串味、改组名也不丢状态；
 * - 只记「显式折叠」的组：没被记过的组默认展开，
 *   这样新加分组默认可见，不需要用户先点一次才看到；
 * - 当前页签所在的组永远展开——折叠着切页会让人找不到自己在哪。
 */
const GROUP_KEY = 'ai-course:rail-group-collapsed:v1'
const collapsedGroups = ref<string[]>([])

/**
 * 折叠状态的键：用「角色 + 组内首个页签 id」而不是组名。
 * 组名是给人看的，改个措辞就把已折叠状态弄丢了；
 * 页签 id 稳定，组名随便改都不影响已记下的折叠状态。
 */
function groupKey(section: { label: string; items: Array<{ id: string }> }): string {
  const anchor = section.items[0]?.id || section.label
  return `${role.value}:${anchor}`
}

function readCollapsed(): string[] {
  if (typeof localStorage === 'undefined') return []
  try {
    const raw = localStorage.getItem(GROUP_KEY)
    const parsed = raw ? JSON.parse(raw) : []
    return Array.isArray(parsed) ? parsed.filter((v): v is string => typeof v === 'string') : []
  } catch {
    return []
  }
}

function writeCollapsed(list: string[]) {
  if (typeof localStorage === 'undefined') return
  try {
    localStorage.setItem(GROUP_KEY, JSON.stringify(list))
  } catch {
    // 隐私模式等场景下写不进去也不影响使用：本次会话内折叠仍然生效
  }
}

/**
 * 分组的稳定序号：用于生成 DOM id（rail-group-<角色>-<序号>）。
 * 用序号而不是中文组名：组名会改，序号不会，aria-controls 才指得稳。
 */
function groupIndex(section: { label: string }): number {
  return courseTabRows.value.findIndex((row) => row.label === section.label)
}

function isGroupCollapsed(section: { label: string; items: Array<{ id: string }> }): boolean {
  if (!section.label) return false
  // 当前页签所在组不折叠
  if (section.items.some((tab) => tab.id === currentCourseTab.value)) return false
  return collapsedGroups.value.includes(groupKey(section))
}

function toggleGroup(section: { label: string; items: Array<{ id: string }> }) {
  if (!section.label) return
  const key = groupKey(section)
  const next = collapsedGroups.value.includes(key)
    ? collapsedGroups.value.filter((k) => k !== key)
    : [...collapsedGroups.value, key]
  collapsedGroups.value = next
  writeCollapsed(next)
}

watch(
  role,
  () => {
    collapsedGroups.value = readCollapsed()
  },
  { immediate: true },
)

function isActive(path: string): boolean {
  if (route.path === path) return true
  if (path === `/${role.value}/messages`) return false
  return route.path.startsWith(`${path}/`)
}

async function loadCourses() {
  courses.value = await getCourses(role.value)
}

watch(
  () => [role.value, isCourse.value],
  async ([, courseMode]) => {
    if (courseMode && auth.isLoggedIn) await loadCourses()
  },
  { immediate: true },
)

function go(path: string) {
  mobileNavOpen.value = false
  router.push(path)
}

function switchCourse(value: string) {
  const id = Number(value)
  if (!id || id === courseId.value) return
  mobileNavOpen.value = false
  const tab = String(route.params.tab || 'overview')
  router.push(`/${role.value}/courses/${id}/${tab}`)
}

function goCourseTab(tab: string) {
  mobileNavOpen.value = false
  router.push(`/${role.value}/courses/${courseId.value}/${tab}`)
}
</script>
