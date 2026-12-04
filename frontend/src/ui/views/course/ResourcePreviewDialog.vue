<template>
  <Modal
    :open="open"
    :title="resource?.fileName ? `预览 · ${resource.fileName}` : '资源预览'"
    width="min(1100px, 94vw)"
    @update:open="emit('update:open', $event)"
  >
    <div class="preview-shell">
      <div v-if="loading" class="preview-state">
        <span class="preview-spinner" aria-hidden="true"></span>
        <b>正在加载预览…</b>
      </div>

      <div v-else-if="error" class="preview-state is-error" role="alert">
        <b>无法预览这份资料</b>
        <p>{{ error }}</p>
        <button class="btn btn-ghost btn-sm" @click="load">重试</button>
      </div>

      <template v-else-if="objectUrl || frameHtml !== null">
        <img v-if="kind === 'image'" class="preview-image" :src="objectUrl" :alt="resource?.fileName" />
        <video v-else-if="kind === 'video'" class="preview-media" :src="objectUrl" controls />
        <audio v-else-if="kind === 'audio'" class="preview-audio" :src="objectUrl" controls />
        <iframe
          v-else-if="kind === 'html'"
          class="preview-frame"
          :srcdoc="frameHtml || ''"
          :title="resource?.fileName || '资源预览'"
          sandbox=""
        />
        <iframe
          v-else-if="kind === 'pdf'"
          class="preview-frame"
          :src="previewEndpoint"
          :title="resource?.fileName || '资源预览'"
        />
        <iframe v-else class="preview-frame" :src="objectUrl" :title="resource?.fileName || '资源预览'" />
      </template>
    </div>

    <template #footer>
      <span v-if="resource?.fileName" class="preview-foot-name" :title="resource.fileName">
        {{ resource.fileName }}
      </span>
      <button class="btn btn-ghost" @click="emit('update:open', false)">关闭</button>
      <button class="btn btn-primary" :disabled="downloading" @click="download">
        {{ downloading ? '下载中…' : '下载原文件' }}
      </button>
    </template>
  </Modal>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import Modal from '../../components/Modal.vue'
import resourceApi from '@/api/resource'
import { downloadResourceFile } from '../../utils'
import { useUi } from '../../composables/ui'

interface PreviewResource {
  id: number | string
  fileName?: string
  fileType?: string
}

const props = defineProps<{
  open: boolean
  resource: PreviewResource | null
}>()
const emit = defineEmits<{ 'update:open': [value: boolean] }>()
const ui = useUi()
const previewEndpoint = computed(() =>
  props.resource?.id ? `/api/resources/${props.resource.id}/preview` : '',
)

const loading = ref(false)
const error = ref('')
const objectUrl = ref('')
const frameHtml = ref<string | null>(null)
const kind = ref<'image' | 'video' | 'audio' | 'html' | 'pdf' | 'frame'>('frame')
const downloading = ref(false)
let requestSeq = 0

function revoke() {
  if (objectUrl.value) {
    URL.revokeObjectURL(objectUrl.value)
    objectUrl.value = ''
  }
  frameHtml.value = null
}

function fileKind(blob: Blob, fileName = ''): typeof kind.value {
  if (blob.type.startsWith('image/')) return 'image'
  if (blob.type.startsWith('video/')) return 'video'
  if (blob.type.startsWith('audio/')) return 'audio'
  if (blob.type.startsWith('text/html')) return 'html'
  if (blob.type === 'application/pdf') return 'pdf'
  const ext = fileName.split('.').pop()?.toLowerCase() || ''
  if (['png', 'jpg', 'jpeg', 'gif', 'bmp', 'webp'].includes(ext)) return 'image'
  if (['mp4', 'webm', 'mov'].includes(ext)) return 'video'
  if (['mp3', 'wav', 'ogg'].includes(ext)) return 'audio'
  if (ext === 'pdf') return 'pdf'
  return 'frame'
}

async function errorMessage(raw: unknown): Promise<string> {
  const body = (raw as { response?: { data?: unknown } })?.response?.data
  if (body instanceof Blob) {
    try {
      const text = await body.text()
      const parsed = JSON.parse(text) as { message?: string }
      if (parsed?.message) return parsed.message
    } catch {
      // 非 JSON 错误体按通用文案处理
    }
  }
  return '文件可能已被移除、你没有该课程的访问权限，或该格式暂不支持站内预览。'
}

async function load() {
  const resource = props.resource
  if (!resource?.id) return
  const seq = ++requestSeq
  revoke()
  loading.value = true
  error.value = ''
  try {
    const blob = (await resourceApi.previewResource(resource.id)) as unknown as Blob
    if (seq !== requestSeq) return
    // 后端 415/422 在部分浏览器会以 Blob 形式进入成功路径；按类型兜底成错误。
    if (blob.type.includes('application/json')) {
      const text = await blob.text()
      const parsed = JSON.parse(text) as { message?: string }
      throw new Error(parsed?.message || '该文件暂不支持站内预览')
    }
    kind.value = fileKind(blob, resource.fileName)
    if (kind.value === 'html') {
      frameHtml.value = await blob.text()
    } else {
      objectUrl.value = URL.createObjectURL(blob)
    }
  } catch (raw) {
    if (seq !== requestSeq) return
    error.value = await errorMessage(raw)
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

async function download() {
  if (!props.resource?.id || downloading.value) return
  downloading.value = true
  try {
    await downloadResourceFile(props.resource.id, props.resource.fileName)
  } catch {
    ui.toast('资源下载失败（可能未选该课或文件已移除）', 'danger')
  } finally {
    downloading.value = false
  }
}

watch(
  () => [props.open, props.resource?.id] as const,
  ([open]) => {
    if (open) {
      void load()
    } else {
      requestSeq++
      revoke()
      error.value = ''
      loading.value = false
    }
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  requestSeq++
  revoke()
})
</script>

<style scoped>
.preview-shell {
  min-height: 420px;
  display: grid;
}

.preview-state {
  place-self: center;
  text-align: center;
  color: var(--muted, #64748b);
  padding: 42px 18px;
}

.preview-state b {
  display: block;
  color: var(--text-strong, #0f172a);
  margin: 12px 0 6px;
}

.preview-state.is-error b {
  color: var(--danger, #b42318);
}

.preview-state p {
  margin: 0 0 14px;
  max-width: 460px;
  line-height: 1.7;
}

.preview-spinner {
  width: 26px;
  height: 26px;
  margin: 0 auto;
  display: block;
  border-radius: var(--r-circle);
  border: 3px solid #dbe6fb;
  border-top-color: #4f6ef7;
  animation: preview-spin 0.8s linear infinite;
}

@keyframes preview-spin {
  to {
    transform: rotate(360deg);
  }
}

.preview-frame {
  width: 100%;
  height: min(68vh, 760px);
  border: 1px solid var(--line, #e2e8f0);
  border-radius: var(--r-md);
  background: #fff;
}

.preview-image {
  display: block;
  max-width: 100%;
  max-height: min(68vh, 760px);
  margin: 0 auto;
  border-radius: var(--r-md);
}

.preview-media {
  width: 100%;
  max-height: min(68vh, 760px);
  border-radius: var(--r-md);
  background: #0f172a;
}

.preview-audio {
  width: 100%;
  margin: 34px auto;
}

.preview-foot-name {
  margin-right: auto;
  max-width: 56%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--muted, #64748b);
  font-size: 12px;
}

@media (max-width: 767px) {
  .preview-shell {
    min-height: 320px;
  }

  .preview-frame {
    height: 60vh;
  }
}
</style>
