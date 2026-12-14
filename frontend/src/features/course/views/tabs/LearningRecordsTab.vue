<template>
  <section class="records-tab" aria-label="学习轨迹">
    <div v-if="summary" class="records-summary">
      <span class="stat">
        <span class="stat-label">已完成任务点</span>
        <b class="stat-value">{{ summary.done }}/{{ summary.total }}</b>
      </span>
      <span class="stat">
        <span class="stat-label">累计学习</span>
        <b class="stat-value">{{ summary.minutes }} 分钟</b>
      </span>
      <span class="stat">
        <span class="stat-label">视频观看</span>
        <b class="stat-value">{{ summary.watchedMinutes }} 分钟</b>
      </span>
      <span class="stat">
        <span class="stat-label">测验作答</span>
        <b class="stat-value">{{ summary.attempts }} 次</b>
      </span>
    </div>

    <section
      v-if="openInterventions.length"
      class="card records-intervention"
      aria-label="老师关注"
    >
      <header class="card-head">
        <div><h2>老师关注</h2></div>
      </header>
      <ul class="intervention-list">
        <li v-for="row in openInterventions" :key="row.id" class="intervention-row">
          <span class="chip" :class="row.riskLevel === 'HIGH' ? 'chip-warn' : 'chip-info'">
            {{ riskLabel(row.riskLevel) }}
          </span>
          <span class="chip chip-mute">{{ actionLabel(row.actionType) }}</span>
          <span class="intervention-note">{{ row.note || '老师关注到你的学习状态' }}</span>
          <span class="intervention-due">复核 {{ day(row.followUpAt) }}</span>
          <button
            v-if="row.actionType === 'PRACTICE'"
            class="btn btn-sm"
            type="button"
            @click="goPractice(row)"
          >
            去完成加练
          </button>
        </li>
      </ul>
    </section>

    <div v-if="error" class="callout danger" role="alert">
      <span>{{ error }}</span>
      <button class="btn btn-sm" type="button" :disabled="loading" @click="refresh">重试</button>
    </div>

    <div v-else class="card">
      <header class="card-head">
        <div>
          <h2>学习轨迹</h2>
        </div>
        <div class="records-tools">
          <input v-model="date" class="input date-input" type="date" aria-label="选择日期" />
          <button class="btn btn-sm" type="button" :disabled="exporting" @click="exportCsv">
            {{ exporting ? '导出中…' : '导出 CSV' }}
          </button>
        </div>
      </header>
      <p v-if="!rows.length" class="records-empty"><b>这一天还没有学习行为</b></p>
      <ul v-else class="records-list">
        <li v-for="row in rows" :key="row.key" class="records-row">
          <span class="records-time">{{ row.time }}</span>
          <span class="chip" :class="row.tone">{{ row.kind }}</span>
          <b class="records-title">{{ row.title }}</b>
          <span class="records-detail">{{ row.detail }}</span>
        </li>
      </ul>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import chapterApi from '@/features/course/api/chapter'
import interventionApi, { type InterventionRecord } from '@/features/analytics/api/intervention'
import {
  exportLearningTimeline,
  getLearningTimeline,
  type LearningTimelineEvent,
} from '@/features/learning/api/learningTimeline'
import { unwrap } from '@/shared/utils/response'
import { normalizeOutline, type ChapterOutline, type OutlineItem } from '@/shared/utils/chapterOutline'
import { saveBlobFile } from '@/features/resource/utils/resourceFiles'
import { useUi } from '../../../../design/composables/ui'

interface TimelineRow {
  key: string
  time: string
  kind: string
  tone: string
  title: string
  detail: string
}

const EVENT_LABEL: Record<string, string> = {
  ITEM_COMPLETE: '任务点完成',
  VIDEO_WATCH: '视频观看',
  RESOURCE_VIEW: '资料浏览',
  RESOURCE_DOWNLOAD: '资料下载',
  TASK_SUBMIT: '作业提交',
  QUIZ_SUBMIT: '测验提交',
  EXAM_START: '考试开始',
  EXAM_SUBMIT: '考试交卷',
}

/**
 * 学生「学习轨迹」页签（L1-10）：按自然日读取后端归并的八类事件，
 * 可切换日期并导出 CSV；顶部累计读数仍来自课程大纲快照。
 */
const props = defineProps<{ courseId: number }>()

const router = useRouter()
const { toast } = useUi()

const outline = ref<ChapterOutline | null>(null)
const events = ref<LearningTimelineEvent[]>([])
const interventions = ref<InterventionRecord[]>([])
const date = ref(todayLocal())
const loading = ref(false)
const exporting = ref(false)
const error = ref('')

function todayLocal(): string {
  const now = new Date()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}

const allItems = computed(() => {
  const rows: Array<{ chapterId: number; chapterTitle: string; item: OutlineItem }> = []
  const walk = (chapters: ChapterOutline['chapters']) =>
    chapters.forEach((chapter) => {
      chapter.items.forEach((item) =>
        rows.push({ chapterId: chapter.id, chapterTitle: chapter.title, item }),
      )
      walk(chapter.children)
    })
  walk(outline.value?.chapters || [])
  return rows
})

const summary = computed(() => {
  if (!outline.value) return null
  const items = allItems.value.map((row) => row.item)
  const dwell = items.reduce((sum, item) => sum + item.dwellSeconds, 0)
  const watched = items.reduce((sum, item) => sum + item.watchedSeconds, 0)
  return {
    done: outline.value.taskPointDone,
    total: outline.value.taskPointTotal,
    minutes: Math.round((dwell + watched) / 60),
    watchedMinutes: Math.round(watched / 60),
    attempts: items.reduce((sum, item) => sum + item.attemptCount, 0),
  }
})

function fmt(value?: string | null): string {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 16)
}

const rows = computed<TimelineRow[]>(() =>
  events.value.map((event, index) => ({
    key: `${index}-${event.eventType}-${event.targetType || ''}-${event.targetId ?? ''}-${event.occurredAt || ''}`,
    time: fmt(event.occurredAt),
    kind: EVENT_LABEL[event.eventType] || event.eventType,
    tone: event.eventType === 'EXAM_START' ? 'chip-mute' : 'chip-ok',
    title: event.title || '学习行为',
    detail: event.detail || '',
  })),
)

const openInterventions = computed(() => interventions.value.filter((row) => row.status === 'OPEN'))

function riskLabel(value?: string): string {
  return value === 'HIGH' ? '高风险' : value === 'MID' ? '中风险' : '低风险'
}

function actionLabel(value?: string): string {
  return value === 'PRACTICE' ? '加练' : value === 'MEETING' ? '面谈' : '提醒'
}

function day(value?: string | null): string {
  return value ? String(value).replace('T', ' ').slice(0, 10) : '—'
}

function goPractice(row: InterventionRecord) {
  router.push({
    path: `/student/courses/${props.courseId}/practice`,
    query: { intervention: String(row.id) },
  })
}

async function loadOutline() {
  try {
    outline.value = normalizeOutline(unwrap(await chapterApi.getStudentOutline(props.courseId)))
  } catch {
    outline.value = null
  }
}

async function loadTimeline() {
  try {
    const body = unwrap(await getLearningTimeline({ courseId: props.courseId, date: date.value }))
    events.value = Array.isArray(body?.events) ? body.events : []
  } catch {
    events.value = []
    throw new Error('timeline')
  }
}

async function loadInterventions() {
  try {
    const body = unwrap(await interventionApi.getMyInterventions(props.courseId))
    interventions.value = Array.isArray(body) ? body : []
  } catch {
    // 干预是附加信息，失败不回滚学习轨迹
    interventions.value = []
  }
}

async function refresh() {
  if (!props.courseId) return
  loading.value = true
  error.value = ''
  try {
    await loadOutline()
    await loadTimeline()
    await loadInterventions()
  } catch {
    error.value = '学习轨迹加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function exportCsv() {
  if (!props.courseId || exporting.value) return
  exporting.value = true
  try {
    const blob = await exportLearningTimeline({ courseId: props.courseId, date: date.value })
    saveBlobFile(blob, `学习轨迹-${date.value}.csv`)
    toast('学习轨迹已导出', 'ok')
  } catch {
    toast('导出失败，请稍后重试', 'danger')
  } finally {
    exporting.value = false
  }
}

onMounted(refresh)
watch([() => props.courseId, date], refresh)
</script>

<style scoped>
.records-tab {
  display: grid;
  gap: 14px;
}
.records-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 24px;
  padding: 12px 16px;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
}
.records-tools {
  display: flex;
  align-items: center;
  gap: 8px;
}
.date-input {
  width: 150px;
}
.stat {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
}
.stat-label {
  color: var(--ink-3);
  font-size: 12px;
}
.stat-value {
  color: var(--ink);
  font-family: var(--font-mono);
  font-size: 14px;
}
.records-list {
  display: grid;
  margin: 0;
  padding: 0 0 8px;
  list-style: none;
}
.records-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  min-height: 40px;
  padding: 6px 12px;
  border-bottom: 1px solid var(--line-soft);
  font-size: 13px;
}
.records-time {
  min-width: 124px;
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: 12px;
}
.records-title {
  color: var(--ink);
}
.records-detail {
  color: var(--ink-3);
  font-size: 12px;
}
.records-empty {
  margin: 0;
  padding: 28px 0;
  color: var(--ink-3);
  font-size: 13px;
  text-align: center;
}
.records-intervention {
  display: grid;
  gap: 8px;
}
.intervention-list {
  display: grid;
  margin: 0;
  padding: 0;
  list-style: none;
}
.intervention-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  padding: 8px 0;
  border-top: 1px solid var(--line-soft);
  font-size: 13px;
}
.intervention-note {
  flex: 1;
  min-width: 220px;
  color: var(--ink-2);
}
.intervention-due {
  color: var(--ink-3);
  font-size: 12px;
}
</style>
