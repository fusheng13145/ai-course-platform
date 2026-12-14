<template>
  <AuthShell wide>
    <h1 class="av-title">创建账号</h1>

    <form class="av-form" @submit.prevent="submit">
      <div class="av-grid2">
        <div class="av-field">
          <label class="av-label" for="register-username">用户名</label>
          <div class="av-control">
            <Icon name="user" cls="av-control-icon" />
            <input
              id="register-username"
              v-model="form.username"
              class="av-input"
              name="username"
              autocomplete="username"
              placeholder="3–20 位字母 / 数字 / 下划线"
              :disabled="submitting"
            />
          </div>
        </div>
        <div class="av-field">
          <label class="av-label" for="register-fullname">姓名</label>
          <div class="av-control">
            <Icon name="user" cls="av-control-icon" />
            <input
              id="register-fullname"
              v-model="form.fullName"
              class="av-input"
              name="fullName"
              autocomplete="name"
              placeholder="真实姓名"
              :disabled="submitting"
            />
          </div>
        </div>
      </div>

      <div class="av-field">
        <label class="av-label" for="register-email">邮箱</label>
        <div class="av-code-row">
          <div class="av-control">
            <Icon name="message" cls="av-control-icon" />
            <input
              id="register-email"
              v-model="form.email"
              class="av-input"
              type="email"
              name="email"
              autocomplete="email"
              placeholder="用于接收验证码"
              :disabled="submitting"
            />
          </div>
          <button
            class="av-code-btn"
            type="button"
            :disabled="sending || cooldown > 0 || submitting"
            @click="sendCode"
          >
            {{ sending ? '发送中…' : cooldown > 0 ? `${cooldown}s` : '发送验证码' }}
          </button>
        </div>
      </div>

      <div class="av-grid2">
        <div class="av-field">
          <label class="av-label" for="register-code">验证码</label>
          <div class="av-control">
            <Icon name="shield" cls="av-control-icon" />
            <input
              id="register-code"
              v-model="form.code"
              class="av-input"
              name="code"
              inputmode="numeric"
              autocomplete="one-time-code"
              placeholder="6 位数字"
              :disabled="submitting"
            />
          </div>
        </div>
        <div class="av-field">
          <label class="av-label" for="register-phone">手机号（可选）</label>
          <div class="av-control">
            <Icon name="message" cls="av-control-icon" />
            <input
              id="register-phone"
              v-model="form.phone"
              class="av-input"
              name="phone"
              autocomplete="tel"
              placeholder="11 位手机号"
              :disabled="submitting"
            />
          </div>
        </div>
      </div>

      <div class="av-grid2">
        <div class="av-field">
          <label class="av-label" for="register-password">密码</label>
          <div class="av-control has-action">
            <Icon name="lock" cls="av-control-icon" />
            <input
              id="register-password"
              v-model="form.password"
              class="av-input"
              :type="showPassword ? 'text' : 'password'"
              name="password"
              autocomplete="new-password"
              placeholder="6–30 位，字母 + 数字"
              :disabled="submitting"
            />
            <button
              class="av-reveal"
              type="button"
              :aria-label="showPassword ? '隐藏密码' : '显示密码'"
              :title="showPassword ? '隐藏密码' : '显示密码'"
              @click="showPassword = !showPassword"
            >
              <Icon :name="showPassword ? 'eye-off' : 'eye'" />
            </button>
          </div>
        </div>
        <div class="av-field">
          <label class="av-label" for="register-confirm">确认密码</label>
          <div class="av-control">
            <Icon name="lock" cls="av-control-icon" />
            <input
              id="register-confirm"
              v-model="form.confirm"
              class="av-input"
              type="password"
              name="confirm-password"
              autocomplete="new-password"
              placeholder="再输入一次"
              :disabled="submitting"
            />
          </div>
        </div>
      </div>

      <div class="av-strength" :data-level="strength.level" aria-label="密码强度">
        <div class="av-strength-ticks" aria-hidden="true">
          <i v-for="n in 4" :key="n" :class="{ 'is-on': n <= strength.level }"></i>
        </div>
        <b aria-live="polite">密码强度 · {{ strength.label }}</b>
      </div>

      <label class="av-check av-agree">
        <input v-model="form.agree" type="checkbox" />
        <span>
          我已阅读并同意
          <router-link class="av-link" to="/agreement" target="_blank">用户服务协议</router-link>
          与
          <router-link class="av-link" to="/privacy" target="_blank">隐私政策</router-link>
        </span>
      </label>

      <p v-if="error" class="av-error" role="alert">{{ error }}</p>

      <button class="btn btn-primary btn-block av-submit" type="submit" :disabled="submitting">
        {{ submitting ? '注册中…' : '注册' }}
      </button>
    </form>

    <p class="av-switch">已有账号？<router-link to="/login">返回登录</router-link></p>
  </AuthShell>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/app/stores/auth'
import authApi from '@/features/identity/api/auth'
import { isSafeInternalRedirect } from '@/shared/utils/redirect'
import AuthShell from './AuthShell.vue'
import Icon from '../../../design/components/Icon.vue'
import { clearCourses } from '../../course/api/index'
import { useUi } from '../../../design/composables/ui'
import { ROLE_HOME, type Role } from '../../../app/navigation/types'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const { toast } = useUi()

const form = reactive({
  username: '',
  fullName: '',
  email: '',
  code: '',
  phone: '',
  password: '',
  confirm: '',
  agree: false,
})
const submitting = ref(false)
const sending = ref(false)
const cooldown = ref(0)
const showPassword = ref(false)
const error = ref('')
let timer: number | undefined

const passwordLengthOk = computed(() => form.password.length >= 6 && form.password.length <= 30)
const passwordMixOk = computed(() => /[a-zA-Z]/.test(form.password) && /\d/.test(form.password))
const strength = computed(() => {
  if (!form.password) return { level: 0, label: '—' }
  let level = 0
  if (passwordLengthOk.value) level += 1
  if (passwordMixOk.value) level += 1
  if (form.password.length >= 10) level += 1
  if (/[^a-zA-Z0-9]/.test(form.password)) level += 1
  const labels = ['—', '基础', '可用', '较强', '很强']
  return { level, label: labels[level] }
})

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

function emailValid(value: string): boolean {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value.trim())
}

async function sendCode() {
  if (sending.value || cooldown.value > 0) return
  if (!emailValid(form.email)) {
    error.value = '请先填写有效邮箱'
    return
  }
  sending.value = true
  error.value = ''
  try {
    await authApi.sendVerificationCode({ email: form.email.trim(), type: 'REGISTER' })
    toast('验证码已发送，请查收邮箱', 'ok')
    cooldown.value = 60
    timer = window.setInterval(() => {
      cooldown.value -= 1
      if (cooldown.value <= 0 && timer) {
        window.clearInterval(timer)
        timer = undefined
      }
    }, 1000)
  } catch (err) {
    error.value =
      (err as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      '验证码发送失败，请稍后重试'
  } finally {
    sending.value = false
  }
}

function validate(): string {
  if (!/^[a-zA-Z0-9_]{3,20}$/.test(form.username.trim()))
    return '用户名需 3–20 位字母、数字或下划线'
  if (!form.fullName.trim()) return '请输入姓名'
  if (!emailValid(form.email)) return '请输入有效邮箱'
  if (!/^\d{6}$/.test(form.code.trim())) return '请输入 6 位验证码'
  if (form.phone.trim() && !/^1[3-9]\d{9}$/.test(form.phone.trim())) return '手机号格式不正确'
  if (form.password.length < 6 || form.password.length > 30) return '密码长度需在 6–30 位'
  if (!/^(?=.*[a-zA-Z])(?=.*\d).+$/.test(form.password)) return '密码必须同时包含字母和数字'
  if (form.password !== form.confirm) return '两次密码不一致'
  if (!form.agree) return '请阅读并同意用户协议和隐私政策'
  return ''
}

async function submit() {
  if (submitting.value) return
  const message = validate()
  if (message) {
    error.value = message
    return
  }
  submitting.value = true
  error.value = ''
  try {
    const result = await auth.register({
      username: form.username.trim(),
      fullName: form.fullName.trim(),
      email: form.email.trim(),
      code: form.code.trim(),
      phone: form.phone.trim() || undefined,
      password: form.password,
      confirmPassword: form.confirm,
      role: 'STUDENT',
      agreement: true,
    })
    if (!result?.success) {
      error.value = '注册响应未建立登录态，请稍后重试或联系管理员'
      return
    }
    clearCourses()
    toast('注册成功', 'ok')
    await router.replace(targetAfterAuth())
  } catch (err) {
    error.value =
      (err as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      '注册失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  if (auth.isLoggedIn) router.replace(targetAfterAuth())
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
</script>
