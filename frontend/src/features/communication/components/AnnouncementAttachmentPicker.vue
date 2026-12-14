<template>
  <div class="ann-attachment-picker">
    <div v-if="modelValue.length" class="attach-list">
      <div
        v-for="(item, index) in modelValue"
        :key="`${item.fileUrl}-${index}`"
        class="attach-item"
      >
        <span class="attach-name" :title="item.fileName">{{ item.fileName || '附件' }}</span>
        <span class="attach-size">{{ formatSize(item.fileSize) }}</span>
        <a
          v-if="item.fileUrl"
          class="attach-link"
          :href="downloadUrl(item.fileUrl)"
          target="_blank"
          rel="noopener noreferrer"
          >下载</a
        >
        <button type="button" class="attach-remove" :disabled="disabled" @click="remove(index)">
          移除
        </button>
      </div>
    </div>
    <div class="attach-actions">
      <button
        type="button"
        class="btn btn-sm"
        :disabled="disabled || uploading || full"
        @click="pick"
      >
        {{ uploading ? '上传中…' : '添加附件' }}
      </button>
      <span class="attach-hint">支持文档/图片/压缩包，单个 ≤50MB，最多 {{ max }} 个</span>
      <input ref="inputRef" class="attach-input" type="file" multiple @change="onFiles" />
    </div>
    <p v-if="error" class="attach-error">{{ error }}</p>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import commonApi from '@/shared/api/common'
import { unwrap } from '@/shared/utils/response'
import type { AnnouncementAttachment } from '@/features/communication/api/announcement'

const props = withDefaults(
  defineProps<{
    modelValue: AnnouncementAttachment[]
    max?: number
    disabled?: boolean
  }>(),
  { max: 5, disabled: false },
)
const emit = defineEmits<{ (e: 'update:modelValue', value: AnnouncementAttachment[]): void }>()

const inputRef = ref<HTMLInputElement | null>(null)
const uploading = ref(false)
const error = ref('')
const full = computed(() => props.modelValue.length >= props.max)

function pick() {
  if (props.disabled || uploading.value) return
  error.value = ''
  inputRef.value?.click()
}

async function onFiles(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  if (!files.length) return
  const remain = props.max - props.modelValue.length
  if (files.length > remain) {
    error.value = `最多还能添加 ${remain} 个附件`
    return
  }
  uploading.value = true
  error.value = ''
  try {
    const uploaded: AnnouncementAttachment[] = []
    for (const file of files) {
      const res = await commonApi.uploadFile(file)
      const data = unwrap<{ url?: string; fileName?: string; size?: string }>(res)
      if (!data?.url) throw new Error('上传结果缺少地址')
      uploaded.push({
        fileName: data.fileName || file.name,
        fileUrl: data.url,
        fileSize: Number(data.size || file.size),
      })
    }
    emit('update:modelValue', [...props.modelValue, ...uploaded])
  } catch (e) {
    const message = (e as { response?: { data?: { message?: string } } })?.response?.data?.message
    error.value = message || '附件上传失败，请重试'
  } finally {
    uploading.value = false
  }
}

function remove(index: number) {
  emit(
    'update:modelValue',
    props.modelValue.filter((_, i) => i !== index),
  )
}

function downloadUrl(url: string): string {
  if (url.startsWith('/uploads/')) return `/api${url}`
  return url
}

function formatSize(size?: number): string {
  const value = Number(size || 0)
  if (!value) return ''
  if (value < 1024) return `${value}B`
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)}KB`
  return `${(value / 1024 / 1024).toFixed(1)}MB`
}
</script>

<style scoped>
.ann-attachment-picker {
  display: grid;
  gap: 8px;
}
.attach-list {
  display: grid;
  gap: 6px;
}
.attach-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
  background: var(--surface-2);
  font-size: 12px;
}
.attach-name {
  min-width: 0;
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.attach-size {
  flex: none;
  color: var(--ink-3);
}
.attach-link,
.attach-remove {
  flex: none;
  border: 0;
  background: none;
  color: var(--accent);
  cursor: pointer;
  font: inherit;
  padding: 0;
}
.attach-remove {
  color: var(--danger);
}
.attach-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}
.attach-hint {
  color: var(--ink-3);
  font-size: 12px;
}
.attach-input {
  display: none;
}
.attach-error {
  margin: 0;
  color: var(--danger);
  font-size: 12px;
}
</style>
