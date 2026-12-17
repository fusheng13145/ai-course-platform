<template>
  <Modal
    :open="open"
    :title="resource?.fileName ? `预览 · ${resource.fileName}` : '资源预览'"
    width="min(1100px, 94vw)"
    @update:open="emit('update:open', $event)"
  >
    <blockquote v-if="snippet?.trim()" class="preview-cite">
      <span
        >引用片段<template v-if="locatorText"> · {{ locatorText }}</template></span
      >
      <p>{{ snippet }}</p>
    </blockquote>
    <div class="preview-shell">
      <div v-if="loading" class="preview-state">
        <span class="preview-spinner" aria-hidden="true"></span>
        <b>正在加载预览…</b>
      </div>

      <div v-else-if="error" class="preview-state is-error" role="alert">
        <b>无法预览这份资料</b>
        <p>{{ error }}</p>
        <button class="btn btn-ghost btn-sm" @click="retry">重试</button>
      </div>

      <template v-else-if="objectUrl || frameHtml !== null">
        <img
          v-if="kind === 'image'"
          class="preview-image"
          :src="objectUrl"
          :alt="resource?.fileName"
        />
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
        <iframe
          v-else
          class="preview-frame"
          :src="objectUrl"
          :title="resource?.fileName || '资源预览'"
        />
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
import { computed, ref, watch } from 'vue'
import Modal from '../../../design/components/Modal.vue'
import { downloadResourceFile } from '@/features/resource/utils/resourceFiles'
import { useUi } from '../../../design/composables/ui'
import {
  useResourcePreview,
  type PreviewResource,
} from '../../resource/composables/useResourcePreview'

const props = defineProps<{
  open: boolean
  resource: PreviewResource | null
  /** 从 AI 引用打开时置顶命中的原文片段，省去在整份资料里翻找。 */
  snippet?: string
  locator?: {
    page?: number | null
    charStart?: number
    charEnd?: number
    chunkNo?: number
    precise?: boolean
  }
}>()
const emit = defineEmits<{ 'update:open': [value: boolean] }>()

const locatorText = computed(() => {
  const l = props.locator
  if (!l) return ''
  if (l.page != null) return `第 ${l.page} 页`
  if (l.charStart != null && l.charEnd != null)
    return l.precise ? `第 ${l.charStart}–${l.charEnd} 字` : `第 ${l.chunkNo ?? 1} 段`
  return l.chunkNo != null ? `第 ${l.chunkNo} 段` : ''
})
const ui = useUi()
// 取数与类型识别在 useResourcePreview（章节学习页内嵌同一份）
const { loading, error, objectUrl, frameHtml, kind, load, reset } = useResourcePreview()
const previewEndpoint = computed(() =>
  props.resource?.id ? `/api/resources/${props.resource.id}/preview` : '',
)

const downloading = ref(false)

/** 模板里的 @click 会带上 MouseEvent，不能直接绑 load(resource) */
function retry() {
  void load(props.resource)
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
      void load(props.resource)
    } else {
      reset()
    }
  },
  { immediate: true },
)
</script>

<style scoped>
.preview-shell {
  min-height: 420px;
  display: grid;
}

.preview-cite {
  margin: 0 0 12px;
  padding: 10px 12px;
  border-left: 2px solid var(--accent);
  border-radius: var(--r-sm);
  background: var(--glass-ctl);
}

.preview-cite span {
  color: var(--ink-3);
  font-size: 11px;
}

.preview-cite p {
  max-height: 108px;
  margin: 4px 0 0;
  overflow: auto;
  color: var(--ink);
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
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
