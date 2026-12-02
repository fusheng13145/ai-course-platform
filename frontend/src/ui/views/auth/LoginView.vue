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
              v-model="form.password"
              class="av-input"
              :type="showPassword ? 'text' : 'password'"
              name="password"
              autocomplete="current-password"
              placeholder="密码"
              :disabled="submitting"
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
  </AuthShell>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { isSafeInternalRedirect } from '@/utils/redirect'
import AuthShell from './AuthShell.vue'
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
  if (auth.isLoggedIn) router.replace(targetAfterAuth())
})
</script>
