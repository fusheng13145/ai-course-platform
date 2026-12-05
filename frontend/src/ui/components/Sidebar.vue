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
          <label v-if="courses.length" class="course-switcher-wrap">
            <span class="sr-only">切换课程</span>
            <select
              class="course-switcher"
              :value="courseId"
              aria-label="切换课程"
              :tabindex="sidebarCollapsed ? -1 : 0"
              @change="switchCourse(($event.target as HTMLSelectElement).value)"
            >
              <option v-for="course in courses" :key="course.id" :value="course.id">
                {{ course.name }}{{ course.code ? ` · ${course.code}` : '' }}
              </option>
            </select>
            <Icon name="chevron" class="course-switcher-caret" />
          </label>
          <strong v-else class="rail-course-name">{{ courseLabel }}</strong>
        </div>

        <nav class="rail-tabs" :class="{ 'is-flat': !courseTabGrouped }" aria-label="课程功能">
          <div v-if="courseTabGrouped" class="rail-tabs-head">
            <span>课程功能</span>
          </div>
          <section
            v-for="section in courseTabRows"
            :key="section.label || 'all'"
            class="rail-tab-group"
          >
            <span v-if="section.label" class="rail-tab-group-label">{{ section.label }}</span>
            <button
              v-for="tab in section.items"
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
import { useUi } from '../composables/ui'
import { courseTabSections, navGroups } from '../nav'
import { getCourses, type CourseCard } from '../data/api'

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
