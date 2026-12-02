<template>
  <aside class="sidenav" :class="`role-${role}`" aria-label="主导航">
    <!-- 折叠手柄：骑跨在侧栏右缘上 -->
    <button
      class="side-collapse"
      :aria-label="sidebarCollapsed ? '展开导航' : '收起导航'"
      :aria-expanded="sidebarCollapsed ? 'false' : 'true'"
      @click="sidebarCollapsed = !sidebarCollapsed"
    >
      <Icon name="chevron" />
    </button>

    <div class="nav-scroll">
      <template v-if="isCourse">
        <button class="rail-back" @click="go(`/${role}/courses`)">
          <Icon name="chevron" />
          <span v-if="!sidebarCollapsed">全部课程</span>
        </button>

        <div class="rail-course">
          <div class="rail-course-top">
            <span class="rail-course-mark" aria-hidden="true"><Icon name="book" /></span>
            <div v-if="!sidebarCollapsed" class="rail-course-name">
              <strong>{{ courseLabel }}</strong>
            </div>
          </div>
          <label v-if="courses.length && !sidebarCollapsed" class="course-switcher-wrap">
            <span class="sr-only">切换课程</span>
            <select
              class="course-switcher"
              :value="courseId"
              aria-label="切换课程"
              @change="switchCourse(($event.target as HTMLSelectElement).value)"
            >
              <option v-for="course in courses" :key="course.id" :value="course.id">
                {{ course.name }}{{ course.code ? ` · ${course.code}` : '' }}
              </option>
            </select>
          </label>
        </div>

        <nav class="rail-tabs" aria-label="课程功能">
          <div v-if="!sidebarCollapsed" class="rail-tabs-head">
            <span>课程功能</span>
            <em>{{ courseTabsCount }}</em>
          </div>
          <section v-for="section in courseTabRows" :key="section.label" class="rail-tab-group">
            <span v-if="!sidebarCollapsed" class="rail-tab-group-label">{{ section.label }}</span>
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
              <span v-if="!sidebarCollapsed">{{ tab.label }}</span>
              <em v-if="tab.badge && !sidebarCollapsed">{{ tab.badge }}</em>
            </button>
          </section>
        </nav>
      </template>

      <template v-else>
        <div v-for="group in groups" :key="group.label" class="nav-group">
          <div v-if="!sidebarCollapsed" class="nav-group-label">
            <span>{{ group.label }}</span>
            <em>{{ group.items.length }}</em>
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
            <span v-if="!sidebarCollapsed" class="nav-label">{{ item.label }}</span>
            <span
              v-if="item.id === 'messages' && unread > 0"
              class="nav-badge hot"
              :class="{ 'is-dot': sidebarCollapsed }"
              >{{ sidebarCollapsed ? '' : unread }}</span
            >
          </button>
        </div>
      </template>
    </div>

    <footer v-if="role" class="rail-footer">
      <button
        class="rail-user"
        :title="`${displayName} · ${roleLabel}`"
        @click="go(`/${role}/profile`)"
      >
        <span class="rail-avatar">{{ avatar }}</span>
        <span v-if="!sidebarCollapsed" class="rail-user-copy">
          <strong>{{ displayName }}</strong>
          <small>{{ roleLabel }}</small>
        </span>
      </button>
    </footer>
  </aside>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Icon from './Icon.vue'
import { useUi } from '../composables/ui'
import { courseTabSections, courseTabs, navGroups } from '../nav'
import { getCourses, type CourseCard } from '../data/api'

const route = useRoute()
const router = useRouter()
const {
  auth,
  role,
  unread,
  courseContext,
  mobileNavOpen,
  sidebarCollapsed,
  avatar,
  displayName,
  roleLabel,
} = useUi()

const courses = ref<CourseCard[]>([])
const isCourse = computed(() => Boolean(route.meta.courseSpace))
const courseId = computed(() => Number(route.params.id) || courseContext.id || 0)
// 学生端按设计文档保留「个人中心」一级入口；教师/管理员仍用顶栏账号菜单承接。
const groups = computed(() =>
  navGroups(role.value)
    .map((group) => ({
      ...group,
      items: group.items.filter((item) => item.id !== 'profile' || role.value === 'student'),
    }))
    .filter((group) => group.items.length > 0),
)

const courseLabel = computed(
  () => courseContext.name || courses.value.find((c) => c.id === courseId.value)?.name || '课程',
)
const courseTabsCount = computed(() => courseTabs(role.value).length)
const courseTabRows = computed(() => courseTabSections(role.value))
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
