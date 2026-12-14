<template>
  <div class="resource-embed">
    <div v-if="loading" class="embed-state" aria-live="polite">正在加载资料…</div>

    <div v-else-if="error" class="embed-state is-error" role="alert">
      <span>{{ error }}</span>
      <button class="btn btn-sm btn-ghost" type="button" @click="load">重试</button>
    </div>

    <template v-else-if="objectUrl || frameHtml !== null">
      <img
        v-if="kind === 'image'"
        class="embed-image"
        :src="objectUrl"
        :alt="resource?.fileName || '资料'"
      />
      <audio v-else-if="kind === 'audio'" class="embed-audio" :src="objectUrl" controls />
      <iframe
        v-else-if="kind === 'html'"
        class="embed-frame"
        :srcdoc="frameHtml || ''"
        :title="resource?.fileName || '资料'"
        sandbox=""
      />
      <iframe
        v-else-if="kind === 'pdf'"
        class="embed-frame"
        :src="endpoint"
        :title="resource?.fileName || '资料'"
      />
      <iframe
        v-else
        class="embed-frame"
        :src="objectUrl"
        :title="resource?.fileName || '资料'"
        sandbox=""
      />
    </template>
    <p v-else class="embed-state">
      <b>这份资料无法在页内显示</b>
      <button class="btn btn-sm" type="button" :disabled="downloading" @click="download">
        {{ downloading ? '下载中…' : '下载原文件' }}
      </button>
    </p>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useUi } from '../../../design/composables/ui'
import { useResourcePreview, type PreviewResource } from '../../resource/composables/useResourcePreview'
import { downloadResourceFile } from '@/features/resource/utils/resourceFiles'

/** 章节学习页里的文档任务点：与预览弹窗同一套取数与类型识别，嵌在正文流里。 */
const props = defineProps<{ resource: PreviewResource | null; active: boolean }>()
const ui = useUi()
const {
  loading,
  error,
  objectUrl,
  frameHtml,
  kind,
  load: loadPreview,
  reset,
} = useResourcePreview()
const endpoint = computed(() => `/api/resources/${props.resource?.id ?? ''}/preview`)
const downloading = ref(false)

async function load() {
  await loadPreview(props.resource)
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

// 进入视口才取数（整份 Blob 不便宜），滚出视口即释放对象 URL
watch(
  () => [props.active, props.resource?.id] as const,
  ([active]) => {
    if (active) void load()
    else reset()
  },
  { immediate: true },
)
</script>

<style scoped>
.resource-embed {
  display: grid;
  min-height: 180px;
}
.embed-state {
  display: grid;
  place-content: center;
  justify-items: center;
  gap: 10px;
  min-height: 180px;
  margin: 0;
  color: var(--ink-3);
  font-size: 13px;
  text-align: center;
}
.embed-state.is-error {
  color: var(--danger, var(--accent-2));
}
.embed-frame {
  width: 100%;
  height: min(70vh, 760px);
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
}
.embed-image {
  display: block;
  max-width: 100%;
  max-height: min(70vh, 760px);
  margin: 0 auto;
  border-radius: var(--r-ctl);
}
.embed-audio {
  width: 100%;
}
</style>
