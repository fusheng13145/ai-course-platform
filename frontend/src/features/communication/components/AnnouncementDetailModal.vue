<template>
  <Modal :open="open" title="公告详情" width="620px" @update:open="emit('update:open', $event)">
    <div v-if="loading" class="ann-detail-state">正在加载公告…</div>
    <div v-else-if="error" class="ann-detail-state is-error">
      <p>{{ error }}</p>
      <button class="btn btn-sm" @click="load">重试</button>
    </div>
    <article v-else-if="detail" class="ann-detail">
      <h2>{{ detail.title || '无标题公告' }}</h2>
      <div class="ann-meta">
        <span class="chip chip-mute">{{ audienceLabel }}</span>
        <span
          >{{ detail.publisherRole || '发布人'
          }}<template v-if="detail.publisherId"> #{{ detail.publisherId }}</template></span
        >
        <time>{{ formatTime(detail.createdAt) }}</time>
      </div>
      <p class="ann-content">{{ detail.content || '—' }}</p>
      <div v-if="detail.attachments?.length" class="ann-attachments">
        <h3>附件（{{ detail.attachments.length }}）</h3>
        <a
          v-for="(file, index) in detail.attachments"
          :key="`${file.fileUrl}-${index}`"
          class="ann-file"
          :href="downloadUrl(file.fileUrl)"
          target="_blank"
          rel="noopener noreferrer"
        >
          <span>{{ file.fileName || '附件' }}</span>
          <span class="ann-file-size">{{ formatSize(file.fileSize) }}</span>
        </a>
      </div>
    </article>
    <div v-else class="ann-detail-state">公告不存在或已被删除</div>
  </Modal>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import Modal from '../../../design/components/Modal.vue'
import {
  getAnnouncementDetail,
  markAnnouncementRead,
  type AnnouncementDetail,
} from '@/features/communication/api/announcement'
import { unwrap } from '@/shared/utils/response'

const props = defineProps<{
  open: boolean
  announcementId: number | string | null
}>()
const emit = defineEmits<{ (e: 'update:open', value: boolean): void }>()

const detail = ref<AnnouncementDetail | null>(null)
const loading = ref(false)
const error = ref('')

const audienceLabel = computed(() => {
  const d = detail.value
  if (!d) return '公告'
  if (d.courseId) return `课程公告 #${d.courseId}`
  if (d.teachingClassId) return `教学班公告 #${d.teachingClassId}`
  if (d.adminClassId) return `行政班公告 #${d.adminClassId}`
  return '公告'
})

function formatTime(value?: string): string {
  return value ? value.replace('T', ' ').slice(0, 16) : '—'
}

function downloadUrl(url?: string): string {
  if (!url) return '#'
  return url.startsWith('/uploads/') ? `/api${url}` : url
}

function formatSize(size?: number): string {
  const value = Number(size || 0)
  if (!value) return ''
  if (value < 1024) return `${value}B`
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)}KB`
  return `${(value / 1024 / 1024).toFixed(1)}MB`
}

async function load() {
  if (!props.announcementId) return
  loading.value = true
  error.value = ''
  try {
    const res = await getAnnouncementDetail(props.announcementId)
    detail.value = (unwrap<AnnouncementDetail>(res) as AnnouncementDetail) || null
    if (props.announcementId && typeof markAnnouncementRead === 'function') {
      Promise.resolve(markAnnouncementRead(props.announcementId)).catch(() => {
        // 已读是辅助状态：失败不阻断阅读，下次打开会重试。
      })
    }
  } catch {
    detail.value = null
    error.value = '公告详情加载失败，可能已撤回或无权查看'
  } finally {
    loading.value = false
  }
}

watch(
  () => [props.open, props.announcementId] as const,
  ([open, id]) => {
    if (open && id) {
      detail.value = null
      load()
    }
  },
  { immediate: true },
)
</script>

<style scoped>
.ann-detail {
  display: grid;
  gap: 14px;
}
.ann-detail h2 {
  margin: 0;
  font-size: 18px;
  line-height: 1.4;
}
.ann-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  color: var(--ink-2);
  font-size: 12px;
}
.ann-content {
  margin: 0;
  font-size: 14px;
  line-height: 1.9;
  white-space: pre-wrap;
  word-break: break-word;
}
.ann-attachments {
  display: grid;
  gap: 8px;
  padding-top: 4px;
  border-top: 1px solid var(--line);
}
.ann-attachments h3 {
  margin: 0;
  font-size: 13px;
  color: var(--ink-2);
}
.ann-file {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
  color: inherit;
  text-decoration: none;
  font-size: 13px;
}
.ann-file:hover {
  border-color: var(--line-strong);
}
.ann-file span:first-child {
  min-width: 0;
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ann-file-size {
  flex: none;
  color: var(--ink-3);
  font-size: 12px;
}
.ann-detail-state {
  padding: 18px 0;
  color: var(--ink-2);
  font-size: 13px;
}
.ann-detail-state.is-error {
  color: var(--danger);
}
</style>
