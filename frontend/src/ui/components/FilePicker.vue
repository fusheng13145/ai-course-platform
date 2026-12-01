<template>
  <div class="file-picker" :class="{ 'is-disabled': disabled, 'is-dragging': dragging }">
    <div v-if="compact" class="file-compact">
      <button type="button" class="btn btn-secondary" :disabled="disabled" @click="openPicker">
        <Icon name="upload" />
        {{ label || '选择文件' }}
      </button>
      <span class="file-compact-hint">{{ hint || hintText }}</span>
    </div>
    <div
      v-else
      class="file-drop"
      :class="{ 'is-dragging': dragging }"
      role="button"
      tabindex="0"
      :aria-disabled="disabled"
      aria-label="选择或拖拽文件"
      @click="openPicker"
      @keydown.enter.prevent="openPicker"
      @keydown.space.prevent="openPicker"
      @keydown.esc="dragging = false"
      @dragenter.prevent="onDragEnter"
      @dragover.prevent="onDragOver"
      @dragleave.prevent="onDragLeave"
      @drop.prevent="onDrop"
    >
      <Icon class="file-drop-icon" name="upload" />
      <p class="file-drop-main">点击或拖拽文件到此处</p>
      <p class="file-drop-hint">{{ hint || hintText }}</p>
    </div>

    <ul v-if="items.length" class="file-list">
      <li
        v-for="item in items"
        :key="item.id"
        class="file-card"
        :class="`is-${item.status || 'ready'}`"
      >
        <span class="file-card-icon"><Icon :name="iconFor(item.name)" /></span>
        <div class="file-card-meta">
          <span class="file-card-name" :title="item.name">{{ item.name }}</span>
          <span class="file-card-size">
            {{ formatSize(item.size) }}
            <template v-if="item.status === 'uploading'">
              · 上传中<template v-if="typeof item.progress === 'number'">
                {{ item.progress }}%</template
              >
            </template>
            <template v-else-if="item.status === 'done'"> · 已上传</template>
          </span>
          <span v-if="item.status === 'uploading'" class="file-card-bar">
            <i :style="{ width: `${item.progress ?? 0}%` }"></i>
          </span>
          <span v-if="item.status === 'error'" class="file-card-error">
            {{ item.message || '上传失败，可重试' }}
          </span>
        </div>
        <span v-if="item.status === 'done'" class="file-card-ok" aria-label="已上传">
          <Icon name="check" />
        </span>
        <span v-else-if="item.status === 'error'" class="file-card-ok is-error" aria-label="失败">
          <Icon name="alert" />
        </span>
        <button type="button" class="text-btn" :disabled="disabled" @click.stop="remove(item)">
          移除
        </button>
      </li>
    </ul>

    <p v-if="errorText" class="form-error" role="alert">{{ errorText }}</p>

    <input
      ref="inputRef"
      class="file-hidden"
      type="file"
      :accept="accept"
      :multiple="multiple"
      :disabled="disabled"
      @change="onChange"
    />
  </div>
</template>

<script lang="ts">
/** 文件卡片的呈现数据：由页面持有上传状态，组件只负责渲染与交互。 */
export interface PickedFile {
  id: string
  name: string
  size: number
  status?: 'ready' | 'uploading' | 'done' | 'error'
  progress?: number
  message?: string
}
</script>

<script setup lang="ts">
import { computed, ref } from 'vue'
import Icon from './Icon.vue'

const props = withDefaults(
  defineProps<{
    items?: PickedFile[]
    multiple?: boolean
    accept?: string
    maxCount?: number
    maxSizeMb?: number
    hint?: string
    label?: string
    disabled?: boolean
    compact?: boolean
  }>(),
  {
    items: () => [],
    multiple: true,
    accept: '',
    maxCount: 10,
    maxSizeMb: 50,
    hint: '',
    label: '',
    disabled: false,
    compact: false,
  },
)

const emit = defineEmits<{
  // 保留原生 change 事件透传：老页面仍可写 @change="onPick(event)"，读取 event.target.files
  (event: 'change', value: Event): void
  (event: 'pick', files: File[]): void
  (event: 'remove', item: PickedFile): void
  (event: 'reject', message: string): void
}>()

const inputRef = ref<HTMLInputElement | null>(null)
const dragging = ref(false)
const errorText = ref('')

const acceptList = computed(() =>
  props.accept
    .split(',')
    .map((part) => part.trim().toLowerCase())
    .filter(Boolean),
)

const hintText = computed(() => {
  if (props.hint) return props.hint
  const parts = [`单个 ≤${props.maxSizeMb}MB`]
  if (props.multiple) parts.push(`最多 ${props.maxCount} 个`)
  if (props.accept) parts.push(props.accept)
  return parts.join('，')
})

function openPicker() {
  if (props.disabled) return
  inputRef.value?.click()
}

function iconFor(name: string): string {
  const ext = name.split('.').pop()?.toLowerCase() ?? ''
  if (['png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp'].includes(ext)) return 'file'
  if (['mp4', 'mp3', 'wav', 'mov'].includes(ext)) return 'play'
  return 'file'
}

function formatSize(size: number): string {
  if (!Number.isFinite(size) || size <= 0) return '0 B'
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / (1024 * 1024)).toFixed(1)} MB`
}

function acceptFile(file: File): boolean {
  if (!props.accept) return true
  const ext = `.${file.name.split('.').pop()?.toLowerCase() ?? ''}`
  const mime = (file.type || '').toLowerCase()
  return acceptList.value.some((rule) => {
    if (rule.startsWith('.')) return rule === ext
    if (rule.endsWith('/*')) return mime.startsWith(rule.slice(0, -1))
    return rule === mime
  })
}

/** 返回 true 表示通过校验；失败时写错误文案并清空 input，避免选择器残留旧选择。 */
function validate(files: File[]): boolean {
  errorText.value = ''
  if (files.length > props.maxCount) {
    errorText.value = `最多上传 ${props.maxCount} 个文件`
    return false
  }
  for (const file of files) {
    if (file.size > props.maxSizeMb * 1024 * 1024) {
      errorText.value = `单个文件不超过 ${props.maxSizeMb}MB：${file.name}`
      return false
    }
    if (!acceptFile(file)) {
      errorText.value = `不支持该文件格式：${file.name}`
      return false
    }
  }
  return true
}

function onChange(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  if (!files.length) return
  if (!validate(files)) {
    input.value = ''
    emit('reject', errorText.value)
    return
  }
  emit('change', event)
  emit('pick', files)
}

function onDragEnter() {
  if (props.disabled) return
  dragging.value = true
}

function onDragOver() {
  if (props.disabled) return
  dragging.value = true
}

function onDragLeave() {
  dragging.value = false
}

function onDrop(event: DragEvent) {
  dragging.value = false
  if (props.disabled) return
  const dropped = Array.from(event.dataTransfer?.files ?? [])
  if (!dropped.length) return
  const files = props.multiple ? dropped : dropped.slice(0, 1)
  if (!validate(files)) {
    emit('reject', errorText.value)
    return
  }
  // 拖拽没有原生 change 事件：把文件灌回隐藏 input 再派发 change，老页面的 onPick(event) 无需改动
  const input = inputRef.value
  if (input) {
    const transfer = new DataTransfer()
    files.forEach((file) => transfer.items.add(file))
    input.files = transfer.files
    input.dispatchEvent(new Event('change', { bubbles: true }))
  }
}

function remove(item: PickedFile) {
  if (props.disabled) return
  emit('remove', item)
}

/** 供父组件在打开弹窗/切换目标时清空内部选择，避免重复选同一文件不触发 change。 */
function reset() {
  errorText.value = ''
  dragging.value = false
  if (inputRef.value) inputRef.value.value = ''
}

defineExpose({ reset })
</script>

<style scoped>
.file-picker {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

/* 原生控件只做无障碍入口：视觉隐藏但仍可被点击/触发 */
.file-hidden {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
  border: 0;
}

.file-drop {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 22px 16px;
  border: 1.5px dashed var(--line-strong);
  border-radius: var(--r-lg);
  background: var(--surface-2);
  color: var(--ink-3);
  text-align: center;
  cursor: pointer;
  transition:
    border-color 0.15s ease,
    background-color 0.15s ease;
}

.file-drop:hover,
.file-drop.is-dragging {
  border-color: color-mix(in srgb, var(--accent) 45%, var(--line-strong));
  background: color-mix(in srgb, var(--accent) 5%, var(--surface));
}

.file-drop:focus-visible {
  outline: none;
  border-color: var(--accent);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--accent) 26%, transparent);
}

.file-drop-icon {
  width: 22px;
  height: 22px;
  color: var(--ink-4);
}

.file-drop-main {
  margin: 0;
  color: var(--ink);
  font-size: 13px;
  font-weight: 500;
}

.file-drop-hint {
  margin: 0;
  color: var(--ink-3);
  font-size: 12px;
}

.is-disabled .file-drop {
  opacity: 0.6;
  cursor: not-allowed;
}

.file-compact {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.file-compact-hint {
  color: var(--ink-3);
  font-size: 12px;
}

.file-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.file-card {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--surface);
}

.file-card.is-error {
  border-color: var(--danger);
  background: var(--danger-soft);
}

.file-card-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border-radius: var(--r-sm);
  background: var(--surface-2);
  color: var(--ink-3);
  flex: none;
}

.file-card-icon :deep(.icon) {
  width: 16px;
  height: 16px;
}

.file-card-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  flex: 1;
}

.file-card-name {
  overflow: hidden;
  color: var(--ink);
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.file-card-size {
  color: var(--ink-3);
  font-size: 12px;
}

.file-card-bar {
  display: block;
  height: 3px;
  margin-top: 4px;
  border-radius: var(--r-pill);
  background: var(--surface-2);
  overflow: hidden;
}

.file-card-bar i {
  display: block;
  height: 100%;
  background: var(--accent);
  transition: width 0.2s ease;
}

.file-card-error {
  color: var(--danger);
  font-size: 12px;
}

.file-card-ok {
  color: var(--ok);
  flex: none;
}

.file-card-ok.is-error {
  color: var(--danger);
}

.file-card-ok :deep(.icon) {
  width: 16px;
  height: 16px;
}
</style>
