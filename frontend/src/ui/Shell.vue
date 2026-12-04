<template>
  <Sprite />
  <a class="skip-link" href="#main">跳到主要内容</a>
  <div class="shell" :class="{ 'is-scrolled': scrolled }">
    <Topbar />
    <div class="layout">
      <Sidebar />
      <main id="main" class="main" tabindex="-1">
        <div ref="mainInner" class="main-inner is-page-enter">
          <router-view />
        </div>
      </main>
    </div>
  </div>
  <div class="nav-scrim" aria-hidden="true" @click="mobileNavOpen = false"></div>
  <Palette />
  <NotifDrawer />
  <Toasts />
  <ConfirmHost />
  <ScrollTop :visible="deepScrolled" />
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
// 样式层由 main.ts 规范链单点注入；此处不得再 import 层内 css，避免顺序分叉
import Sprite from './components/Sprite.vue'
import Topbar from './components/Topbar.vue'
import Sidebar from './components/Sidebar.vue'
import Palette from './components/Palette.vue'
import NotifDrawer from './components/NotifDrawer.vue'
import Toasts from './components/Toasts.vue'
import ConfirmHost from './components/ConfirmHost.vue'
import ScrollTop from './components/ScrollTop.vue'
import { useUi } from './composables/ui'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const {
  theme,
  sidebarCollapsed,
  mobileNavOpen,
  paletteOpen,
  notifOpen,
  userMenuOpen,
  setCourseContext,
} = useUi()
const auth = useAuthStore()

const mainInner = ref<HTMLElement | null>(null)
const scrolled = ref(false)
const deepScrolled = ref(false)
let scrollRaf = 0

function onScroll() {
  if (scrollRaf) return
  scrollRaf = window.requestAnimationFrame(() => {
    scrollRaf = 0
    const y = window.scrollY || document.documentElement.scrollTop || 0
    scrolled.value = y > 8
    deepScrolled.value = y > 520
  })
}

/** 重放页级入场：只重启 CSS 动画，不重建路由组件（课程页签切换不丢状态）。 */
function replayPageEnter() {
  const el = mainInner.value
  if (!el) return
  el.classList.remove('is-page-enter')
  void el.offsetWidth
  el.classList.add('is-page-enter')
}

const BODY_CLASSES = ['is-collapsed', 'nav-open', 'course-mode', 'overlay-open']

function syncChrome() {
  const body = document.body
  const html = document.documentElement
  const courseMode = Boolean(route.meta.courseSpace)
  html.dataset.ui = '1'
  html.dataset.uiTheme = theme.value
  body.dataset.app = 'ui'
  body.dataset.style = 'record'
  body.dataset.theme = theme.value
  body.dataset.context = courseMode ? 'course' : 'global'
  body.dataset.role = String(auth.effectiveRole || auth.userRole || '').toLowerCase()
  body.classList.toggle('is-collapsed', sidebarCollapsed.value)
  body.classList.toggle('nav-open', mobileNavOpen.value)
  body.classList.toggle('course-mode', courseMode)
  body.classList.toggle('overlay-open', paletteOpen.value || notifOpen.value)
}

function cleanupChrome() {
  const body = document.body
  const html = document.documentElement
  delete html.dataset.ui
  delete html.dataset.uiTheme
  delete body.dataset.app
  delete body.dataset.style
  delete body.dataset.theme
  delete body.dataset.context
  BODY_CLASSES.forEach((name) => body.classList.remove(name))
}

onMounted(() => {
  syncChrome()
  window.addEventListener('scroll', onScroll, { passive: true })
  onScroll()
})
onBeforeUnmount(() => {
  cleanupChrome()
  window.removeEventListener('scroll', onScroll)
  if (scrollRaf) window.cancelAnimationFrame(scrollRaf)
})

watch([theme, sidebarCollapsed, mobileNavOpen, paletteOpen, notifOpen], syncChrome)
watch(
  () => route.fullPath,
  () => {
    mobileNavOpen.value = false
    paletteOpen.value = false
    notifOpen.value = false
    userMenuOpen.value = false
    if (!route.meta.courseSpace) setCourseContext(null)
    window.scrollTo({ top: 0 })
    syncChrome()
    replayPageEnter()
  },
)
</script>
