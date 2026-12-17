<template>
  <Sprite />
  <div class="err">
    <header class="ev-top">
      <a class="ev-brand" href="/" aria-label="云枢 AI 助教">
        <BrandMark :size="30" />
        <b>云枢 AI 助教</b>
      </a>
      <button
        class="icon-btn"
        :aria-label="theme === 'dark' ? '切换到浅色模式' : '切换到深色模式'"
        @click="toggleTheme"
      >
        <Icon :name="theme === 'dark' ? 'sun' : 'moon'" />
      </button>
    </header>

    <main class="ev-main">
      <section class="ev-card">
        <h1>{{ code }}</h1>
        <h2>{{ copy }}</h2>
        <p v-if="code === '503'" class="ev-status" role="status">{{ statusText }}</p>
        <div class="ev-actions">
          <button
            v-if="code === '503'"
            class="btn btn-primary"
            :disabled="checking"
            @click="checkNow"
          >
            {{ checking ? '检测中…' : '立即重试' }}
          </button>
          <button v-else class="btn btn-primary" @click="goHome">返回工作台</button>
          <button v-if="code === '503'" class="btn btn-ghost" @click="goHome">返回工作台</button>
          <router-link class="text-btn" to="/login">返回登录页</router-link>
        </div>
      </section>
    </main>

    <footer class="ev-foot">
      <span>© 2026 云枢 AI 助教</span>
    </footer>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/shared/stores/auth'
import { setProbeSilence } from '@/shared/api/request'
import { safeRedirectTarget } from '@/shared/utils/redirect'
// 独立页样式层同样由 main.ts 规范链承担，避免 404/503 退回旧蓝色主题
import Sprite from '../../design/components/Sprite.vue'
import Icon from '../../design/components/Icon.vue'
import BrandMark from '../../design/components/BrandMark.vue'
import { useUi } from '../../design/composables/ui'
import { useRoot } from '../../design/composables/useRoot'
import { ROLE_HOME, type Role } from '../navigation/types'

const POLL_INTERVAL_MS = 3000
const MAX_POLLS = 40

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const { theme, toggleTheme } = useUi()
useRoot(theme)

const code = computed(() => String(route.meta.errorCode || '404'))
const copy = computed(() => {
  if (code.value === '403') return '没有访问权限'
  if (code.value === '503') return '服务暂时不可用'
  return '页面不存在'
})

const redirectTarget = computed(() => safeRedirectTarget(route.query.redirect))

const checking = ref(false)
const polls = ref(0)
const exhausted = ref(false)
let timer: number | undefined

const statusText = computed(() => {
  if (exhausted.value) return '仍未连接到后端服务，请确认服务已启动。'
  return checking.value ? '正在重试…' : `正在等待服务（已检测 ${polls.value} 次）`
})

function home(): string {
  const role = String(auth.effectiveRole || auth.userRole || 'student').toLowerCase()
  return ROLE_HOME[role as Role] || ROLE_HOME.student
}

function goHome() {
  router.push(auth.isLoggedIn ? home() : '/login')
}

function stopTimer() {
  if (timer) {
    window.clearInterval(timer)
    timer = undefined
  }
}

async function probe() {
  if (checking.value) return
  checking.value = true
  try {
    const verdict = await auth.fetchPermissions()
    if (verdict === 'ok') {
      await router.replace(redirectTarget.value || home())
      return
    }
    if (verdict === 'expired') {
      await router.replace({
        path: '/login',
        query: { redirect: redirectTarget.value || undefined },
      })
      return
    }
    polls.value += 1
    if (polls.value >= MAX_POLLS) {
      exhausted.value = true
      stopTimer()
    }
  } finally {
    checking.value = false
  }
}

function checkNow() {
  exhausted.value = false
  polls.value = 0
  probe().then(() => {
    if (!exhausted.value) {
      stopTimer()
      timer = window.setInterval(probe, POLL_INTERVAL_MS)
    }
  })
}

onMounted(() => {
  if (code.value === '403') {
    // 403 页本身不要求登录，若本地仍有登录态（含登录后被旧 redirect 带回 /403），
    // 必须向服务端确认会话：有效就回角色首页，失效就去登录页，
    // 避免 Cookie 已失效或角色已确认时仍滞留在这张错误页。
    if (!auth.isLoggedIn) return
    auth.fetchPermissions().then((verdict) => {
      if (verdict === 'ok') {
        const target = auth.getDefaultRoute()
        if (target && target !== '/403' && target !== '/login') router.replace(target)
      } else if (verdict === 'expired') {
        router.replace('/login')
      }
    })
    return
  }
  if (code.value !== '503') return
  setProbeSilence(true)
  if (auth.permissionsLoaded) {
    router.replace(redirectTarget.value || home())
    return
  }
  timer = window.setInterval(probe, POLL_INTERVAL_MS)
})

onBeforeUnmount(() => {
  stopTimer()
  setProbeSilence(false)
})
</script>

<style scoped>
.err {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  gap: 22px;
  padding: 22px clamp(18px, 4vw, 56px) 26px;
  background: transparent;
  color: var(--ink);
}
.ev-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
}
.ev-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  color: inherit;
  text-decoration: none;
  font-size: 14px;
}
.ev-main {
  flex: 1;
  display: grid;
  place-items: center;
  padding: 20px 0;
}
/* 与登录卡同口径：玻璃面板 + white-line 边 + r-xl + 悬浮档影 */
.ev-card {
  width: min(440px, 100%);
  padding: clamp(30px, 5vw, 46px) clamp(24px, 4vw, 40px);
  border: 1px solid var(--white-line);
  border-radius: var(--r-xl);
  background: var(--glass-2);
  box-shadow: var(--sh-card-hover);
  backdrop-filter: blur(22px) saturate(1.06);
  -webkit-backdrop-filter: blur(22px) saturate(1.06);
  text-align: center;
  animation: page-enter 280ms var(--ease) backwards;
}
.ev-card h1 {
  margin: 0;
  font-family: var(--font-display);
  font-size: clamp(48px, 7vw, 64px);
  font-weight: 700;
  line-height: 1;
  letter-spacing: -0.045em;
  color: var(--accent);
}
.ev-card h2 {
  margin: 12px 0 0;
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: 600;
}
.ev-status {
  display: inline-block;
  margin: 16px 0 0;
  padding: 8px 14px;
  border: 1px solid var(--white-line);
  border-radius: var(--r-ctl);
  background: var(--glass-wash);
  font-size: 12px;
  color: var(--ink-3);
}
.ev-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  align-items: center;
  gap: 10px;
  margin-top: 24px;
}
.ev-foot {
  display: flex;
  justify-content: center;
  font-size: 12px;
  color: var(--ink-3);
}
@media (max-width: 520px) {
  .err {
    padding: 16px 14px 20px;
  }
  .ev-card {
    padding: 24px 18px;
  }
}
</style>
