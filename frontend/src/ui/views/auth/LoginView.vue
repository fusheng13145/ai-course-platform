<template>
  <AuthShell>
    <template #form>
      <header class="av-form-head">
        <h2>用户登录</h2>
        <router-link class="av-head-link" to="/register">创建账号</router-link>
      </header>

      <form class="av-form" @submit.prevent="submit">
        <label class="av-field">
          <span>用户名</span>
          <div class="av-control">
            <Icon name="user" cls="av-control-icon" />
            <input
              v-model="form.username"
              class="av-input"
              name="username"
              autocomplete="username"
              placeholder="用户名 / 邮箱"
              :disabled="submitting"
            />
          </div>
        </label>
        <label class="av-field">
          <span>密码</span>
          <div class="av-control has-action">
            <Icon name="lock" cls="av-control-icon" />
            <input
              ref="passwordInput"
              v-model="form.password"
              class="av-input"
              :type="showPassword ? 'text' : 'password'"
              name="password"
              autocomplete="current-password"
              placeholder="密码"
              :disabled="submitting"
              @keydown="syncCaps"
              @keyup="syncCaps"
              @blur="capsOn = false"
            />
            <button
              class="av-reveal"
              type="button"
              :aria-label="showPassword ? '隐藏密码' : '显示密码'"
              @click="showPassword = !showPassword"
            >
              {{ showPassword ? '隐藏' : '显示' }}
            </button>
          </div>
        </label>
        <div class="av-row">
          <label class="av-check">
            <input v-model="form.remember" type="checkbox" />
            <span class="av-check-box" aria-hidden="true"></span>
            <span>记住我</span>
          </label>
          <router-link class="av-link" to="/forgot-password">忘记密码？</router-link>
        </div>
        <p v-if="error" class="av-error" role="alert">{{ error }}</p>
        <button class="btn btn-primary btn-block av-submit" type="submit" :disabled="submitting">
          {{ submitting ? '登录中…' : '登录' }}
        </button>
      </form>
    </template>

    <template #meta>
      <div class="av-login-meta">
        <div v-if="capsOn" class="av-meta-head">
          <span class="av-meta-caps">大写锁定已开启</span>
        </div>
        <div class="av-key-hints">
          <span><kbd>Enter</kbd>登录</span>
          <span><kbd>Tab</kbd>切换字段</span>
          <span><kbd>Ctrl K</kbd>命令面板</span>
        </div>
        <button v-if="lastAccount" class="av-last-account" @click="useLastAccount">
          <Icon name="clock" />
          <span>上次登录</span>
          <b>{{ maskedAccount }}</b>
          <em>填入</em>
        </button>
        <AuthSessionFacts />
      </div>
    </template>
  </AuthShell>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { isSafeInternalRedirect } from '@/utils/redirect'
import AuthShell from './AuthShell.vue'
import AuthSessionFacts from '../../components/AuthSessionFacts.vue'
import Icon from '../../components/Icon.vue'
import { clearCourses } from '../../data/api'
import { useUi } from '../../composables/ui'
import { ROLE_HOME, type Role } from '../../types'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const { toast } = useUi()

const form = reactive({ username: '', password: '', remember: false })
const submitting = ref(false)
const showPassword = ref(false)
const error = ref('')
const capsOn = ref(false)
const passwordInput = ref<HTMLInputElement | null>(null)
const LAST_ACCOUNT_KEY = 'ys:last-account'
const lastAccount = ref('')

function readLastAccount(): string {
  try {
    return localStorage.getItem(LAST_ACCOUNT_KEY) || ''
  } catch {
    return ''
  }
}

function rememberAccount(value: string) {
  try {
    localStorage.setItem(LAST_ACCOUNT_KEY, value)
  } catch {
    /* 隐私模式写入失败不影响登录 */
  }
}

function maskAccount(value: string): string {
  if (!value) return ''
  const at = value.indexOf('@')
  if (at > 1) return `${value.slice(0, 2)}***${value.slice(at)}`
  if (value.length <= 3) return `${value[0]}**`
  return `${value.slice(0, 2)}***${value.slice(-1)}`
}
const maskedAccount = computed(() => maskAccount(lastAccount.value))

function syncCaps(event: KeyboardEvent) {
  capsOn.value = Boolean(event.getModifierState?.('CapsLock'))
}

async function useLastAccount() {
  if (!lastAccount.value) return
  form.username = lastAccount.value
  capsOn.value = false
  await nextTick()
  passwordInput.value?.focus()
}

function home(): string {
  const role = String(auth.effectiveRole || auth.userRole || 'STUDENT').toLowerCase()
  return ROLE_HOME[role as Role] || ROLE_HOME.student
}

function targetAfterAuth(): string {
  const raw = route.query.redirect
  const value = String(raw || '')
  if (
    isSafeInternalRedirect(raw) &&
    value.startsWith('/') &&
    !value.startsWith('/login') &&
    !value.startsWith('/register')
  ) {
    return value
  }
  return home()
}

async function submit() {
  if (submitting.value) return
  if (!form.username.trim() || !form.password) {
    error.value = '请输入用户名和密码'
    return
  }
  submitting.value = true
  error.value = ''
  try {
    await auth.login({
      username: form.username.trim(),
      password: form.password,
      remember: form.remember,
      rememberMe: form.remember,
    })
    clearCourses()
    rememberAccount(form.username.trim())
    toast('登录成功', 'ok')
    await router.replace(targetAfterAuth())
  } catch (err) {
    error.value =
      (err as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      '登录失败，请检查用户名和密码'
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  lastAccount.value = readLastAccount()
  if (auth.isLoggedIn) router.replace(targetAfterAuth())
})
</script>

<style scoped>
.av-login-meta {
  display: grid;
  gap: 8px;
  margin-top: 20px;
  padding-top: 12px;
  border-top: 1px solid var(--line-soft);
}
.av-meta-head {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}
.av-meta-caps {
  color: var(--accent-strong);
  font-size: 10px;
  font-weight: 600;
}
.av-key-hints {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  color: var(--ink-4);
  font-size: 9.5px;
}
.av-key-hints span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
.av-key-hints kbd {
  display: inline-flex;
  height: 17px;
  align-items: center;
  padding: 0 5px;
  border: 1px solid var(--line);
  border-radius: var(--r-chip);
  background: var(--surface-2);
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: 8.5px;
  font-weight: 500;
}
.av-last-account {
  display: flex;
  min-width: 0;
  height: 34px;
  align-items: center;
  gap: 7px;
  padding: 0 9px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface-2);
  color: var(--ink-3);
  font-size: 10px;
  text-align: left;
  cursor: pointer;
  transition:
    border-color 0.14s ease,
    background 0.14s ease;
}
.av-last-account:hover,
.av-last-account:focus-visible {
  border-color: var(--accent);
  background: var(--accent-soft);
  outline: none;
}
.av-last-account .icon {
  width: 13px;
  height: 13px;
  flex: none;
  color: var(--ink-3);
}
.av-last-account b {
  overflow: hidden;
  color: var(--ink-2);
  font-family: var(--font-mono);
  font-size: 10px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.av-last-account em {
  margin-left: auto;
  color: var(--accent-strong);
  font-size: 9.5px;
  font-style: normal;
}
@media (prefers-reduced-motion: reduce) {
  .av-last-account {
    transition-duration: 0.01ms;
  }
}
</style>
