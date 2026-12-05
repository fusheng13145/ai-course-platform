<template>
  <section class="records-tab" aria-label="学习记录">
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

    <div v-if="error" class="callout danger" role="alert">
      <span>{{ error }}</span>
      <button class="btn btn-sm" type="button" :disabled="loading" @click="refresh">重试</button>
    </div>

    <div v-else class="card">
      <header class="card-head">
        <div>
          <h2>学习记录</h2>
        </div>
      </header>
      <p v-if="!rows.length" class="records-empty"><b>还没有学习记录</b></p>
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
import chapterApi from '@/api/chapter'
import { getMyLearningRecords } from '@/api/learningRecord'
import { unwrap } from '@/utils/response'
import {
  ITEM_TYPE_LABEL,
  normalizeOutline,
  type ChapterOutline,
  type OutlineItem,
} from '@/utils/chapterOutline'

interface RecordRow {
  courseId?: number | null
  chapterId?: number | null
  actionType?: string
  duration?: number | null
  createdAt?: string
}
interface TimelineRow {
  key: string
  time: string
  kind: string
  tone: string
  title: string
  detail: string
}

const ACTION_LABEL: Record<string, string> = {
  COMPLETE: '章节完成',
  VIEW: '浏览',
  PRACTICE: '练习',
  EXAM: '考试',
}

/**
 * 学生「学习记录」页签：两路读数合成一条时间线——
 * 任务点完成（chapter_item_progress，服务端判完成的时间）与旧的学习行为记录（learning-records）。
 */
const props = defineProps<{ courseId: number }>()

const outline = ref<ChapterOutline | null>(null)
const records = ref<RecordRow[]>([])
const loading = ref(false)
const error = ref('')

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

function fmt(value: unknown): string {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 16)
}

function durationText(seconds: number): string {
  if (seconds < 60) return `${seconds} 秒`
  return `${Math.floor(seconds / 60)} 分 ${seconds % 60} 秒`
}

/** 有时间的按时间倒序在前；只有累计量、没有时间戳的行排在其后，保持大纲顺序。 */
function sortTimeline(timeline: TimelineRow[]): TimelineRow[] {
  return timeline
    .map((row, index) => ({ row, index }))
    .sort((a, b) => {
      if (a.row.time && b.row.time)
        return a.row.time < b.row.time ? 1 : a.row.time > b.row.time ? -1 : 0
      if (a.row.time) return -1
      if (b.row.time) return 1
      return a.index - b.index
    })
    .map((entry) => entry.row)
}

const rows = computed<TimelineRow[]>(() => {
  const timeline: TimelineRow[] = []
  allItems.value.forEach(({ chapterTitle, item }) => {
    const type = ITEM_TYPE_LABEL[item.itemType] || item.itemType
    const where = `${chapterTitle} · ${type}`
    if (item.completed && item.completedAt) {
      timeline.push({
        key: `done-${item.id}`,
        time: fmt(item.completedAt),
        kind: '任务点完成',
        tone: 'chip-ok',
        title: item.title,
        detail: where,
      })
    } else if (item.dwellSeconds > 0 || item.watchedSeconds > 0) {
      const video = item.itemType === 'VIDEO'
      timeline.push({
        key: `progress-${item.id}`,
        time: '',
        kind: video ? '视频观看' : '停留',
        tone: 'chip-mute',
        title: item.title,
        detail: `${durationText(video ? item.watchedSeconds : item.dwellSeconds)} · ${where}`,
      })
    }
    if (item.attemptCount > 0) {
      timeline.push({
        key: `quiz-${item.id}`,
        time: '',
        kind: '测验作答',
        tone: 'chip-mute',
        title: item.title,
        detail: `${item.attemptCount} 次${item.bestScore != null ? ` · 最高 ${item.bestScore} 分` : ''} · ${where}`,
      })
    }
  })
  records.value
    .filter((record) => Number(record.courseId) === props.courseId)
    .forEach((record, index) => {
      timeline.push({
        key: `legacy-${index}-${record.createdAt}`,
        time: fmt(record.createdAt),
        kind: ACTION_LABEL[String(record.actionType || '').toUpperCase()] || '学习',
        tone: 'chip-mute',
        title: record.duration ? `学习时长 ${record.duration} 分钟` : '学习行为',
        detail: '',
      })
    })
  return sortTimeline(timeline)
})

async function loadOutline() {
  try {
    outline.value = normalizeOutline(unwrap(await chapterApi.getStudentOutline(props.courseId)))
  } catch {
    outline.value = null
  }
}

async function loadRecords() {
  try {
    const body = unwrap(await getMyLearningRecords())
    records.value = Array.isArray(body) ? (body as RecordRow[]) : []
  } catch {
    records.value = []
  }
}

async function refresh() {
  if (!props.courseId) return
  loading.value = true
  error.value = ''
  try {
    await loadOutline()
    if (!outline.value) error.value = '学习记录加载失败，请稍后重试'
    await loadRecords()
  } finally {
    loading.value = false
  }
}

onMounted(refresh)
watch(() => props.courseId, refresh)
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
</style>
