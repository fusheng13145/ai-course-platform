<template>
  <header class="topbar">
    <button class="topbar-brand" type="button" aria-label="云枢 AI 助教首页" @click="go(homePath)">
      <BrandMark :size="30" />
      <span class="topbar-brand-word">云枢 AI 助教</span>
    </button>
    <span class="topbar-brand-divider" aria-hidden="true"></span>
    <!-- 侧栏是唯一主导航；顶栏只显示当前位置，避免与侧栏重复一套全局入口 -->
    <div class="topbar-context" aria-label="当前位置">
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
          ref="userChip"
          class="user-chip"
          aria-haspopup="menu"
          :aria-expanded="userMenuOpen ? 'true' : 'false'"
          :aria-label="`账号菜单：${avatar} ${displayName} ${roleLabel}`"
          @click="userMenuOpen = !userMenuOpen"
          @keydown.esc="closeUserMenu"
          @keydown.down.prevent="openUserMenuAndFocus"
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
          ref="userDropdown"
          class="user-dropdown"
          role="menu"
          :aria-label="`${displayName} 的账号菜单`"
          @keydown.esc.prevent="closeUserMenu"
          @keydown.down.prevent="moveUserMenuFocus(1)"
          @keydown.up.prevent="moveUserMenuFocus(-1)"
          @keydown.home.prevent="focusUserMenuItem(0)"
          @keydown.end.prevent="focusUserMenuItem(-1)"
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
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Icon from './Icon.vue'
import BrandMark from './BrandMark.vue'
import { useUi } from '../composables/ui'
import { navGroups, ROLE_HOME, type Role } from '../../app/navigation/nav'
import { clearCourses } from '../../features/course/api/index'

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

const userChip = ref<HTMLButtonElement | null>(null)
const userDropdown = ref<HTMLElement | null>(null)

function userMenuItems(): HTMLButtonElement[] {
  if (!userDropdown.value) return []
  return Array.from(userDropdown.value.querySelectorAll<HTMLButtonElement>('[role="menuitem"]'))
}

function focusUserMenuItem(index: number) {
  const items = userMenuItems()
  if (!items.length) return
  const target = index < 0 ? items.length - 1 : Math.min(index, items.length - 1)
  items[target]?.focus()
}

function moveUserMenuFocus(delta: number) {
  const items = userMenuItems()
  if (!items.length) return
  const current = items.indexOf(document.activeElement as HTMLButtonElement)
  const next = current < 0 ? (delta > 0 ? 0 : items.length - 1) : current + delta
  focusUserMenuItem((next + items.length) % items.length)
}

function closeUserMenu() {
  userMenuOpen.value = false
  nextTick(() => userChip.value?.focus())
}

function openUserMenuAndFocus() {
  userMenuOpen.value = true
  nextTick(() => focusUserMenuItem(0))
}

watch(userMenuOpen, (open) => {
  if (open) nextTick(() => focusUserMenuItem(0))
})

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

<style scoped>
/* 顶栏「AI 助教 / AI 助手」入口：原为 inline 布局，
   图标按文字基线对齐导致图标中心比文字中心高 4px（实测 delta=4px）。
   改为 inline-flex + 垂直居中，让图标与文字中心线重合。 */
.ai-trigger {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  line-height: 1;
}
.ai-trigger .icon {
  flex: none;
}
</style>
