<template>
  <Modal :open="open" title="未提交名单" width="min(560px, 92vw)" @update:open="onToggle">
    <div v-if="loading" class="empty-state compact">
      <b>正在加载未提交名单…</b>
    </div>
    <div v-else-if="error" class="empty-state compact">
      <b>{{ error }}</b>
      <button class="text-btn" @click="load">重试</button>
    </div>
    <div v-else-if="!rows.length" class="empty-state compact">
      <span class="e-ico"><Icon name="check" /></span>
      <b>该作业没有未提交学生</b>
    </div>
    <ul v-else class="unsubmitted-list">
      <li v-for="row in rows" :key="row.studentId">
        <b>{{ row.fullName || row.username || `学生 #${row.studentId}` }}</b>
        <small>{{ row.studentNo || row.username || '' }}</small>
      </li>
    </ul>
    <template #footer>
      <span v-if="rows.length" class="unsubmitted-count">共 {{ rows.length }} 人未提交</span>
      <button class="btn btn-ghost" @click="onToggle(false)">关闭</button>
      <button class="btn btn-primary" :disabled="reminding || !rows.length" @click="remindAll">
        {{ reminding ? '发送中…' : '一键催交' }}
      </button>
    </template>
  </Modal>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import Modal from '../../../../design/components/Modal.vue'
import Icon from '../../../../design/components/Icon.vue'
import submissionApi from '@/features/assessment/api/submission'
import { unwrap } from '@/shared/utils/response'
import { useUi } from '../../../../design/composables/ui'

interface UnsubmittedStudent {
  studentId: number
  username?: string
  fullName?: string
  studentNo?: string
}

const props = defineProps<{ open: boolean; taskId: number | null }>()
const emit = defineEmits<{ (e: 'update:open', value: boolean): void }>()
const ui = useUi()

const loading = ref(false)
const reminding = ref(false)
const error = ref('')
const rows = ref<UnsubmittedStudent[]>([])

/** 每次打开都重新取，避免任务切换后看到旧名单。 */
async function load() {
  const taskId = props.taskId
  if (taskId == null) return
  loading.value = true
  error.value = ''
  rows.value = []
  try {
    const list = unwrap<UnsubmittedStudent[]>(await submissionApi.getUnsubmitted(taskId))
    rows.value = Array.isArray(list) ? list : []
  } catch (e) {
    error.value = (e as { message?: string })?.message || '未提交名单加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

/** 一键催交：给当前任务所有未提交学生发系统通知；后端已有计数与文案。 */
async function remindAll() {
  const taskId = props.taskId
  if (taskId == null || reminding.value) return
  const count = rows.value.length
  if (!count) {
    ui.toast('该作业没有未提交学生', 'ok')
    return
  }
  if (!window.confirm(`向 ${count} 名未提交学生发送催交通知？`)) return
  reminding.value = true
  try {
    const result = unwrap<{ count?: number }>(await submissionApi.remindUnsubmitted(taskId))
    const sent = result?.count ?? count
    ui.toast(sent > 0 ? `已向 ${sent} 名学生发送催交通知` : '没有未提交的学生', 'ok')
    emit('update:open', false)
  } catch (e) {
    ui.toast((e as { message?: string })?.message || '催交失败，请稍后重试', 'danger')
  } finally {
    reminding.value = false
  }
}

function onToggle(value: boolean) {
  emit('update:open', value)
}

watch(
  () => props.open,
  (value) => {
    if (value) void load()
    else {
      error.value = ''
      rows.value = []
    }
  },
)

watch(
  () => props.taskId,
  () => {
    if (props.open) void load()
  },
)
</script>

<style scoped>
.unsubmitted-list {
  list-style: none;
  margin: 0;
  padding: 0;
  max-height: 360px;
  overflow: auto;
}
.unsubmitted-list li {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 2px;
  border-bottom: 1px solid var(--line-soft);
}
.unsubmitted-list li:last-child {
  border-bottom: 0;
}
.unsubmitted-list small {
  color: var(--ink-4);
}
.unsubmitted-count {
  margin-right: auto;
  color: var(--ink-4);
  font-size: 12px;
}
</style>
