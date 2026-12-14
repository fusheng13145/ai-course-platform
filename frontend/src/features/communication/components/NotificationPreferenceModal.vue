<template>
  <Modal
    :open="open"
    title="通知免打扰设置"
    width="460px"
    @update:open="emit('update:open', $event)"
  >
    <p class="pref-hint">关闭后不再生成该类站内消息；课程、公告与作业页面仍可正常查看。</p>
    <div v-if="loading" class="pref-state">正在读取设置…</div>
    <div v-else class="pref-list">
      <label v-for="item in items" :key="item.key" class="pref-row">
        <span class="pref-copy">
          <b>{{ item.label }}</b>
          <small>{{ item.hint }}</small>
        </span>
        <input
          v-model="form[item.key]"
          class="pref-switch"
          type="checkbox"
          :aria-label="item.label"
        />
      </label>
    </div>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>
    <template #footer>
      <button class="btn btn-sm" :disabled="saving" @click="emit('update:open', false)">
        取消
      </button>
      <button class="btn btn-primary btn-sm" :disabled="loading || saving" @click="save">
        {{ saving ? '保存中…' : '保存' }}
      </button>
    </template>
  </Modal>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import Modal from '../../../design/components/Modal.vue'
import {
  getNotificationPreferences,
  updateNotificationPreferences,
  type NotificationPreferences,
} from '@/features/communication/api/notification'
import { unwrap } from '@/shared/utils/response'

type PreferenceKey = 'assignmentEnabled' | 'courseEnabled' | 'announcementEnabled'

const props = defineProps<{ open: boolean }>()
const emit = defineEmits<{
  'update:open': [value: boolean]
  saved: []
}>()

const items: { key: PreferenceKey; label: string; hint: string }[] = [
  { key: 'assignmentEnabled', label: '作业提醒', hint: '作业发布、截止与批阅结果' },
  { key: 'courseEnabled', label: '课程提醒', hint: '课程更新与课程内事件' },
  { key: 'announcementEnabled', label: '公告提醒', hint: '新公告与公告撤回提醒' },
]

const form = reactive<Record<PreferenceKey, boolean>>({
  assignmentEnabled: true,
  courseEnabled: true,
  announcementEnabled: true,
})
const loading = ref(false)
const saving = ref(false)
const error = ref('')

function applyPreferences(preferences?: NotificationPreferences | null) {
  form.assignmentEnabled = preferences?.assignmentEnabled !== false
  form.courseEnabled = preferences?.courseEnabled !== false
  form.announcementEnabled = preferences?.announcementEnabled !== false
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await getNotificationPreferences()
    applyPreferences(unwrap<NotificationPreferences>(res))
  } catch {
    applyPreferences(null)
    error.value = '读取设置失败，已按全部开启显示'
  } finally {
    loading.value = false
  }
}

async function save() {
  saving.value = true
  error.value = ''
  try {
    const res = await updateNotificationPreferences({ ...form })
    applyPreferences(unwrap<NotificationPreferences>(res))
    emit('saved')
    emit('update:open', false)
  } catch {
    error.value = '保存失败，请稍后重试'
  } finally {
    saving.value = false
  }
}

watch(
  () => props.open,
  (open) => {
    if (open) load()
  },
  { immediate: true },
)
</script>

<style scoped>
.pref-hint {
  margin: 0 0 14px;
  color: var(--ink-3);
  font-size: 13px;
  line-height: 1.6;
}
.pref-state {
  padding: 16px 0;
  color: var(--ink-3);
  font-size: 13px;
}
.pref-list {
  display: grid;
  gap: 10px;
}
.pref-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
}
.pref-copy {
  display: grid;
  gap: 3px;
  min-width: 0;
}
.pref-copy b {
  font-size: 14px;
}
.pref-copy small {
  color: var(--ink-3);
  font-size: 12px;
}
.pref-switch {
  width: 18px;
  height: 18px;
  flex: none;
  accent-color: var(--accent);
}
</style>
