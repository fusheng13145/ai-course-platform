<template>
  <header class="topbar">
    <button class="topbar-brand" type="button" aria-label="云枢 AI 助教首页" @click="go(homePath)">
      <BrandMark :size="30" />
      <span class="topbar-brand-word">云枢 AI 助教</span>
    </button>
    <span class="topbar-brand-divider" aria-hidden="true"></span>
    <nav v-if="globalNav.length" class="topbar-nav" aria-label="全局">
      <button
        v-for="item in globalNav"
        :key="item.path"
        class="topbar-nav-item"
        :class="{ 'is-active': item.active }"
        :aria-current="item.active ? 'page' : undefined"
        @click="go(item.path)"
      >
        {{ item.label }}
      </button>
    </nav>
    <div v-else class="topbar-context">
      <span class="context-root">{{ roleLabel }}</span>
      <span class="context-sep">/</span>
      <span v-if="sectionLabel" class="context-group">{{ sectionLabel }}</span>
      <span v-if="sectionLabel" class="context-sep">/</span>
      <strong class="context-page">{{ pageTitle }}</strong>
    </div>

    <div class="topbar-search">
      <button
        class="search-trigger"
        aria-label="搜索课程、任务或知识点 Ctrl K"
        @click="paletteOpen = true"
      >
        <Icon name="search" />
        <span class="search-label">搜索课程、任务或知识点</span>
        <kbd>Ctrl K</kbd>
      </button>
    </div>

    <div class="topbar-actions">
      <button
        class="icon-btn theme-toggle"
        :aria-label="theme === 'dark' ? '切换到浅色模式' : '切换到深色模式'"
        :aria-pressed="theme === 'dark'"
        :title="theme === 'dark' ? '切换到浅色模式' : '切换到深色模式'"
        @click="toggleTheme"
      >
        <Icon :name="theme === 'dark' ? 'sun' : 'moon'" />
      </button>
      <button
        v-if="role !== 'admin' && !isAssistantPage"
        class="ai-trigger"
        :aria-label="role === 'student' ? 'AI 助教' : 'AI 助手'"
        @click="openAssistant"
      >
        <Icon name="sparkle" />
        <span>{{ role === 'student' ? 'AI 助教' : 'AI 助手' }}</span>
      </button>
      <button class="icon-btn notif-btn" aria-label="通知" @click="notifOpen = true">
        <Icon name="bell" />
        <span v-if="unread > 0" class="notif-dot"></span>
      </button>
      <button class="nav-toggle" aria-label="打开导航" @click="mobileNavOpen = true">
        <Icon name="menu" />
      </button>
      <span v-if="role === 'admin'" class="role-chip">{{ roleLabel }}</span>
      <div class="user-menu">
        <button
          class="user-chip"
          aria-haspopup="menu"
          :aria-expanded="userMenuOpen ? 'true' : 'false'"
          :aria-label="`账号菜单：${avatar} ${displayName} ${roleLabel}`"
          @click="userMenuOpen = !userMenuOpen"
          @keydown.esc="userMenuOpen = false"
        >
          <span class="user-avatar">{{ avatar }}</span>
          <span class="user-text">
            <b>{{ displayName }}</b>
            <small>{{ roleLabel }}</small>
          </span>
          <Icon class="user-caret" name="chevron" />
        </button>
        <!-- 透明遮罩：点面板外任意处收起菜单；面板自身 z 更高不受影响 -->
        <div
          v-if="userMenuOpen"
          class="user-menu-scrim"
          aria-hidden="true"
          @click="userMenuOpen = false"
        ></div>
        <div
          v-if="userMenuOpen"
          class="user-dropdown"
          role="menu"
          :aria-label="`${displayName} 的账号菜单`"
          @keydown.esc="userMenuOpen = false"
        >
          <button class="user-menu-item" role="menuitem" @click="goProfile">
            <Icon name="user" />
            <span>个人中心</span>
          </button>
          <div class="user-menu-sep" role="separator"></div>
          <button class="user-menu-item user-menu-item--danger" role="menuitem" @click="onLogout">
            <Icon name="logout" />
            <span>退出登录</span>
          </button>
        </div>
      </div>
    </div>
  </header>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Icon from './Icon.vue'
import BrandMark from './BrandMark.vue'
import { useUi } from '../composables/ui'
import { navGroups, ROLE_HOME, type Role } from '../nav'
import { clearCourses } from '../data/api'

const route = useRoute()
const router = useRouter()
const {
  auth,
  role,
  roleLabel,
  displayName,
  avatar,
  theme,
  toggleTheme,
  mobileNavOpen,
  paletteOpen,
  notifOpen,
  userMenuOpen,
  unread,
  courseContext,
  toast,
} = useUi()

const roleValue = computed(() => role.value as Role)
const homePath = computed(() => `/${role.value}/home`)
const profilePath = computed(() => `/${role.value}/profile`)
const aiPath = computed(() => `/${role.value}/assistant`)
const pageTitle = computed(() =>
  String(route.meta.title || (route.meta.courseSpace ? '课程空间' : '工作台')),
)
const sectionLabel = computed(() => {
  const groups = navGroups(roleValue.value)
  const currentPath = String(route.path || '')
  const hit = groups.find((group) =>
    group.items.some(
      (item) =>
        currentPath === item.path ||
        currentPath.startsWith(`${item.path}/`) ||
        (route.meta.courseSpace && item.id === 'courses'),
    ),
  )
  return hit?.label || ''
})
const isAssistantPage = computed(
  () => route.meta.pageKey === 'assistant' || route.params.tab === 'ai',
)

// 教师一级页面与 demo 一致用顶栏全局导航（工作台/课程/批阅/班级），其余页面保留角色路径
const globalNav = computed(() => {
  if (role.value !== 'teacher') return []
  const pageKey = String(route.meta.pageKey || '')
  const items = [
    { id: 'home', label: '工作台', path: '/teacher/home' },
    { id: 'courses', label: '课程', path: '/teacher/courses' },
    { id: 'pending', label: '批阅', path: '/teacher/pending' },
    { id: 'teaching-classes', label: '班级', path: '/teacher/advising' },
  ]
  const current = route.meta.courseSpace
    ? 'courses'
    : pageKey.startsWith('advising')
      ? 'teaching-classes'
      : pageKey
  if (!items.some((item) => item.id === current)) return []
  return items.map((item) => ({ ...item, active: item.id === current }))
})

// AI 助手入口仍依赖课程上下文（课程内直达课程 AI 页签）
const isCourse = computed(() => Boolean(route.meta.courseSpace))
const courseId = computed(() => Number(route.params.id) || courseContext.id || 0)

function go(path: string) {
  router.push(path)
}

function goProfile() {
  userMenuOpen.value = false
  router.push(profilePath.value)
}

// 与原侧栏退出按钮同口径：清课程缓存 → 登出 → 回登录页
async function onLogout() {
  userMenuOpen.value = false
  clearCourses()
  await auth.logout()
  router.push('/login')
}

function openAssistant() {
  if (isCourse.value && courseId.value) {
    router.push(`/${role.value}/courses/${courseId.value}/ai`)
    return
  }
  if (role.value === 'student') {
    router.push('/student/assistant')
    return
  }
  if (role.value === 'teacher') {
    toast('AI 助教在课程上下文中打开', 'info')
    router.push('/teacher/courses')
    return
  }
  router.push(aiPath.value || ROLE_HOME[roleValue.value])
}
</script>
