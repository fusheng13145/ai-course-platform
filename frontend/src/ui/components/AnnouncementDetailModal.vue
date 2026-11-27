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
        <span>{{ detail.publisherRole || '发布人' }}<template v-if="detail.publisherId"> #{{ detail.publisherId }}</template></span>
        <time>{{ formatTime(detail.createdAt) }}</time>
      </div>
      <p class="ann-content">{{ detail.content || '—' }}</p>
    </article>
    <div v-else class="ann-detail-state">公告不存在或已被删除</div>
  </Modal>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import Modal from './Modal.vue'
import { getAnnouncementDetail, type AnnouncementDetail } from '@/api/announcement'
import { unwrap } from '@/utils/response'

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

async function load() {
  if (!props.announcementId) return
  loading.value = true
  error.value = ''
  try {
    const res = await getAnnouncementDetail(props.announcementId)
    detail.value = (unwrap<AnnouncementDetail>(res) as AnnouncementDetail) || null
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
.ann-detail-state {
  padding: 18px 0;
  color: var(--ink-2);
  font-size: 13px;
}
.ann-detail-state.is-error {
  color: var(--danger);
}
</style>
