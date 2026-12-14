<template>
  <section class="module signin-page">
    <header class="signin-head">
      <button class="text-btn" type="button" @click="goBack">← 返回学习首页</button>
      <span class="chip" :class="statusChip">{{ statusText }}</span>
    </header>

    <div v-if="loading" class="card signin-card">
      <div class="state-box"><b>正在加载签到…</b></div>
    </div>

    <div v-else-if="error" class="card signin-card">
      <div class="state-box is-error" role="alert">
        <b>签到信息未能加载</b>
        <p>{{ error }}</p>
        <button class="btn btn-ghost btn-sm" @click="load">重试</button>
      </div>
    </div>

    <template v-else-if="detail">
      <div class="card signin-card">
        <div class="signin-ico" :class="{ 'is-done': detail.signed }" aria-hidden="true">
          {{ detail.signed ? '✓' : '签' }}
        </div>
        <h1>{{ detail.title || `签到 #${detail.id}` }}</h1>
        <p class="signin-sub">
          {{ typeText }} · 课程 {{ detail.courseId }}
          <template v-if="detail.durationMinutes">
            · 限时 {{ detail.durationMinutes }} 分钟
          </template>
        </p>

        <dl class="signin-meta">
          <div>
            <dt>签到状态</dt>
            <dd>{{ statusText }}</dd>
          </div>
          <div>
            <dt>开始时间</dt>
            <dd>{{ formatTime(detail.startedAt) }}</dd>
          </div>
          <div>
            <dt>结束时间</dt>
            <dd>{{ formatTime(detail.closedAt) }}</dd>
          </div>
        </dl>

        <div v-if="detail.signed" class="callout success" role="status">
          <b>你已完成签到</b>
          <p>签到时间：{{ formatTime(detail.signTime) }}</p>
        </div>

        <div v-else-if="detail.status !== 'ONGOING'" class="callout" role="status">
          <b>{{ detail.status === 'PENDING' ? '签到尚未开始' : '签到已结束' }}</b>
          <p>
            {{
              detail.status === 'PENDING'
                ? '等待教师开始签到。'
                : '本次签到已关闭，无法补签；如有异议请联系任课教师。'
            }}
          </p>
        </div>

        <div v-else class="signin-action">
          <label v-if="needsCode" class="field">
            <span>{{
              detail.type === 'QR' ? '扫描教师二维码后输入签到码' : '请输入教师下发的签到码'
            }}</span>
            <input v-model.trim="code" class="input" maxlength="32" placeholder="签到码" />
          </label>

          <label v-if="detail.type === 'GESTURE'" class="field">
            <span>请输入教师展示的手势</span>
            <input v-model.trim="gesture" class="input" maxlength="32" placeholder="手势" />
          </label>

          <p v-if="detail.type === 'LOCATION'" class="hint">
            定位签到需要浏览器授权位置；平台只记录本次签到所需的经纬度<span
              v-if="detail.locationRadiusMeters"
              >，并校验是否在 {{ detail.locationRadiusMeters }} 米范围内</span
            >。
          </p>

          <p v-if="actionError" class="form-error">{{ actionError }}</p>
          <button class="btn btn-primary signin-btn" :disabled="submitting" @click="submit">
            {{ submitting ? '签到中…' : '立即签到' }}
          </button>
        </div>
      </div>

      <button class="btn btn-ghost btn-sm refresh-btn" type="button" @click="load">
        刷新签到状态
      </button>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import interactionApi from '@/features/communication/api/interaction'
import { unwrap } from '@/shared/utils/response'
import { useUi } from '../../../design/composables/ui'

interface SignInDetail {
  id: number | string
  courseId: number
  chapterId?: number | null
  title?: string
  type?: string
  status?: string
  durationMinutes?: number | null
  locationRadiusMeters?: number | null
  startedAt?: string | null
  closedAt?: string | null
  signed?: boolean
  signTime?: string | null
}

const route = useRoute()
const router = useRouter()
const ui = useUi()
const detail = ref<SignInDetail | null>(null)
const loading = ref(false)
const error = ref('')
const actionError = ref('')
const submitting = ref(false)
const code = ref('')
const gesture = ref('')

const signInId = computed(() => String(route.params.id || ''))

const needsCode = computed(() => ['QR', 'CODE'].includes(String(detail.value?.type || '')))

const statusText = computed(() => {
  if (detail.value?.signed) return '已签到'
  const raw = String(detail.value?.status || '').toUpperCase()
  if (raw === 'ONGOING') return '进行中'
  if (raw === 'PENDING') return '未开始'
  if (raw === 'CLOSED') return '已结束'
  return '状态未知'
})

const statusChip = computed(() => {
  if (detail.value?.signed) return 'chip-ok'
  if (String(detail.value?.status || '').toUpperCase() === 'ONGOING') return 'chip-warn'
  return 'chip-mute'
})

const typeText = computed(() => {
  const raw = String(detail.value?.type || 'NORMAL').toUpperCase()
  return (
    {
      NORMAL: '普通签到',
      QR: '二维码签到',
      CODE: '签到码签到',
      GESTURE: '手势签到',
      LOCATION: '定位签到',
    }[raw] || '课堂签到'
  )
})

function formatTime(value?: string | null): string {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

function goBack() {
  router.push('/student/home')
}

async function load() {
  if (!signInId.value) {
    error.value = '缺少签到 ID'
    return
  }
  loading.value = true
  error.value = ''
  try {
    detail.value = unwrap(
      await interactionApi.getStudentSignInDetail(signInId.value),
    ) as SignInDetail
  } catch (raw) {
    detail.value = null
    const message = (raw as Error)?.message
    error.value = message?.includes('未选')
      ? '你尚未加入该课程，无法查看这次签到。'
      : '签到信息加载失败，请稍后重试。'
  } finally {
    loading.value = false
  }
}

function currentPosition(): Promise<{ latitude: number; longitude: number }> {
  return new Promise((resolve, reject) => {
    if (!navigator.geolocation) {
      reject(new Error('当前浏览器不支持定位签到'))
      return
    }
    navigator.geolocation.getCurrentPosition(
      (position) =>
        resolve({
          latitude: position.coords.latitude,
          longitude: position.coords.longitude,
        }),
      () => reject(new Error('定位失败：请允许浏览器获取位置后重试')),
      { enableHighAccuracy: true, timeout: 10000, maximumAge: 0 },
    )
  })
}

async function submit() {
  if (!detail.value || submitting.value) return
  actionError.value = ''
  const type = String(detail.value.type || 'NORMAL').toUpperCase()
  if (needsCode.value && !code.value) {
    actionError.value = '请输入签到码'
    return
  }
  if (type === 'GESTURE' && !gesture.value) {
    actionError.value = '请输入教师展示的手势'
    return
  }

  submitting.value = true
  try {
    const payload: Record<string, unknown> = {}
    if (needsCode.value) payload.submittedCode = code.value
    if (type === 'GESTURE') payload.submittedGesture = gesture.value
    if (type === 'LOCATION') {
      const position = await currentPosition()
      payload.latitude = position.latitude
      payload.longitude = position.longitude
    }
    await interactionApi.signIn(detail.value.id, payload)
    ui.toast('签到成功', 'ok')
    await load()
  } catch (raw) {
    actionError.value = (raw as Error)?.message || '签到失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.signin-page {
  max-width: 720px;
  margin: 0 auto;
}

.signin-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 14px;
}

.signin-card {
  padding: clamp(22px, 4vw, 38px);
  text-align: center;
}

.signin-ico {
  width: 64px;
  height: 64px;
  margin: 0 auto 16px;
  display: grid;
  place-items: center;
  border-radius: var(--r-lg);
  font-size: 26px;
  font-weight: 800;
  color: #4f6ef7;
  background: #edf2ff;
}

.signin-ico.is-done {
  color: #12805c;
  background: #e8f8f1;
}

.signin-card h1 {
  margin: 0;
  font-size: 20px;
  line-height: 1.35;
}

.signin-sub {
  margin: 8px 0 20px;
  color: var(--muted, #64748b);
  font-size: 13px;
}

.signin-meta {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin: 0 0 22px;
  text-align: left;
}

.signin-meta div {
  padding: 10px 12px;
  border-radius: var(--r-md);
  background: var(--surface-soft, #f7f9fd);
}

.signin-meta dt {
  color: var(--muted, #64748b);
  font-size: 12px;
}

.signin-meta dd {
  margin: 3px 0 0;
  color: var(--text-strong, #0f172a);
  font-size: 13px;
  font-weight: 600;
}

.signin-action {
  text-align: left;
}

.signin-action .field {
  margin-bottom: 14px;
}

.signin-btn {
  width: 100%;
  min-height: 46px;
  font-size: 15px;
}

.signin-tip {
  margin: 10px 0 0;
  color: var(--muted, #64748b);
  font-size: 12px;
  text-align: center;
}

.refresh-btn {
  margin-top: 12px;
}

.state-box {
  padding: 32px 0;
  color: var(--muted, #64748b);
}

.state-box.is-error b {
  color: var(--danger, #b42318);
}

.state-box p {
  margin: 8px 0 14px;
}

@media (max-width: 640px) {
  .signin-meta {
    grid-template-columns: 1fr;
  }
}
</style>
