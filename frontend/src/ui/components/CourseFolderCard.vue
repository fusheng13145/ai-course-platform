<script setup lang="ts">
/**
 * 课程卡（课程档案卡）
 *
 * 保留原有数据与交互：进入课程 / 学生退选 / 章节预览（前 3 章，限流 + 缓存）。
 * 视觉改为「封面 + 档案正文」：顶部用课程色块承载缩写与课程码，正文按标题、章节、
 * 进度、操作四层排布，信息密度比旧的玻璃口袋更高，列表扫读更快。
 */
import { computed, onMounted, onUnmounted, ref } from 'vue'
import type { CourseCard } from '../data/api'
import type { Role } from '../nav'
import Icon from './Icon.vue'
import { getChapters } from '@/api/chapter'
import { unwrap } from '@/utils/response'

const props = defineProps<{
  course: CourseCard
  role: Role
  dropping?: boolean
  spotlight?: boolean
}>()

const emit = defineEmits<{
  open: [id: number]
  drop: [course: CourseCard]
  spotlight: [id: number | null]
}>()

interface Sheet {
  key: string
  no: string
  title: string
}

/** 同一个课程在列表内只拉一次章节；翻页/筛选来回切不重复打接口。 */
const sheetCache = new Map<number, Sheet[]>()
/** 并发上限：列表页一次可能十几张卡，不限流会同时打出十几个章节请求。 */
const CONCURRENCY = 3
let running = 0
const waiting: Array<() => void> = []

function takeSlot(): Promise<void> {
  if (running < CONCURRENCY) {
    running += 1
    return Promise.resolve()
  }
  return new Promise<void>((resolve) => waiting.push(resolve))
}

function releaseSlot() {
  running -= 1
  const next = waiting.shift()
  if (next) {
    running += 1
    next()
  }
}

function toSheets(courseId: number, rows: Record<string, unknown>[]): Sheet[] {
  const published = rows.filter((row) => row.isPublished !== false)
  const picked = published.slice(0, 3)
  if (!picked.length) {
    return [{ key: `${courseId}-empty`, no: '—', title: '本课程暂无章节' }]
  }
  return picked.map((row, index) => ({
    key: `${courseId}-${row.id ?? index}`,
    no: String(index + 1).padStart(2, '0'),
    title: String(row.title ?? row.name ?? '未命名章节'),
  }))
}

const sheets = ref<Sheet[]>([])
const host = ref<HTMLElement | null>(null)

const metaText = computed(() => {
  const parts = [props.course.semester, props.course.teacher].filter(Boolean) as string[]
  if (props.role !== 'student' && props.course.students)
    parts.push(`${props.course.students} 名学生`)
  return parts.join(' · ')
})

const statusText = computed(() => String(props.course.status || '').trim())
const statusVisible = computed(() => {
  const normalized = statusText.value.toUpperCase()
  return Boolean(normalized) && !['ACTIVE', 'APPROVED', '进行中', '已通过'].includes(normalized)
})
const progressText = computed(() =>
  props.course.progress === null ? '--' : `${Math.round(props.course.progress)}%`,
)

let disposed = false

async function loadSheets() {
  const courseId = props.course.id
  const cached = sheetCache.get(courseId)
  if (cached) {
    sheets.value = cached
    return
  }
  await takeSlot()
  try {
    const payload = unwrap<unknown>(await getChapters(courseId))
    const rows = Array.isArray(payload) ? (payload as Record<string, unknown>[]) : []
    const list = toSheets(courseId, rows)
    sheetCache.set(courseId, list)
    if (disposed) return
    sheets.value = list
  } catch {
    // 章节拉不到不该让整张卡变错误态：退回一页占位，其余信息照常显示。
    if (disposed) return
    sheets.value = [{ key: `${courseId}-fail`, no: '—', title: '章节暂不可用' }]
  } finally {
    releaseSlot()
  }
}

function openCard(event?: Event) {
  if (event) event.stopPropagation()
  emit('open', props.course.id)
}

onMounted(() => {
  void loadSheets()
})

onUnmounted(() => {
  disposed = true
})
</script>

<template>
  <article
    ref="host"
    class="cf cf-hit"
    :class="{ 'is-spotlight': spotlight }"
    :data-tone="course.tone"
    tabindex="0"
    :aria-label="`打开课程 ${course.name}`"
    @click="openCard()"
    @keydown.enter="openCard()"
    @mouseenter="emit('spotlight', course.id)"
    @mouseleave="emit('spotlight', null)"
    @focus="emit('spotlight', course.id)"
    @blur="emit('spotlight', null)"
  >
    <header class="cf-cover">
      <span class="cf-mark" aria-hidden="true"><Icon name="book" /></span>
      <div class="cf-heading">
        <h3 class="cf-title">{{ course.name }}</h3>
        <span v-if="metaText || course.code" class="cf-meta">
          <em v-if="course.code">{{ course.code }}</em>
          <span v-if="metaText">{{ metaText }}</span>
        </span>
      </div>
      <span v-if="statusVisible" class="cf-status" :data-status="statusText">{{ statusText }}</span>
    </header>

    <div class="cf-body">
      <ul class="cf-chapters" aria-label="课程章节预览">
        <li v-for="sheet in sheets" :key="sheet.key" :data-empty="sheet.no === '—' ? '1' : '0'">
          <em>{{ sheet.no }}</em>
          <span>{{ sheet.title }}</span>
        </li>
      </ul>

      <div class="cf-progress">
        <span>{{
          role === 'admin' ? '平均进度' : role === 'teacher' ? '班级均进度' : '学习进度'
        }}</span>
        <div class="cf-bar"><i :style="{ '--p': `${course.progress}%` }"></i></div>
        <b>{{ progressText }}</b>
      </div>

      <footer class="cf-foot">
        <span v-if="role === 'admin'" class="cf-pending">治理视图</span>
        <span v-else-if="course.pending" class="cf-pending">{{ course.pending }} 项待处理</span>
        <span v-else></span>
        <div class="cf-actions">
          <button
            v-if="role === 'student'"
            class="text-btn cf-drop"
            :disabled="dropping"
            @click.stop="emit('drop', course)"
          >
            退选
          </button>
          <button class="text-btn cf-open" @click.stop="openCard()">
            {{ role === 'admin' ? '查看' : '打开' }}
            <Icon name="arrow" />
          </button>
        </div>
      </footer>
    </div>
  </article>
</template>

<style scoped>
.cf {
  --tone: var(--tone-1);
  --tone-ink: var(--tone-1-ink);
  position: relative;
  display: flex;
  flex-direction: column;
  min-width: 0;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
  overflow: hidden;
  cursor: pointer;
  transition:
    transform 0.22s var(--ease),
    border-color 0.22s var(--ease),
    box-shadow 0.22s var(--ease);
}
.cf:nth-child(5n + 2) {
  --tone: var(--tone-2);
  --tone-ink: var(--tone-2-ink);
}
.cf:nth-child(5n + 3) {
  --tone: var(--tone-3);
  --tone-ink: var(--tone-3-ink);
}
.cf:nth-child(5n + 4) {
  --tone: var(--tone-4);
  --tone-ink: var(--tone-4-ink);
}
.cf:nth-child(5n + 5) {
  --tone: var(--tone-5);
  --tone-ink: var(--tone-5-ink);
}
.cf:hover,
.cf:focus-visible {
  transform: translateY(-2px);
  border-color: var(--line-strong);
  box-shadow: var(--sh-card-hover);
}
.cf:focus-visible {
  outline: none;
  box-shadow: var(--focus);
}
.cf.is-spotlight {
  border-color: var(--accent);
  box-shadow: inset 0 0 0 1px var(--accent-soft);
}

.cf-cover {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  min-height: 68px;
  padding: 14px 16px 12px;
  border-bottom: 1px solid var(--line-soft);
  background: var(--surface);
  color: var(--ink);
}
.cf-heading {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 2px;
}
.cf-mark {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  flex: none;
  border-radius: var(--r-sm);
  background: var(--tone);
  color: var(--tone-ink);
}
.cf-mark :deep(.icon) {
  width: 14px;
  height: 14px;
}
.cf-code {
  padding-bottom: 0;
  font-family: var(--font-mono);
  font-size: 10.5px;
  letter-spacing: 0.05em;
  color: var(--ink-4);
}
.cf-status {
  flex: none;
  max-width: 84px;
  margin-left: auto;
  padding: 0 5px;
  border: 1px solid var(--line);
  border-radius: var(--r-xs);
  background: var(--surface-2);
  color: var(--ink-3);
  font-size: 9.5px;
  font-weight: 500;
  line-height: 17px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cf-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 8px;
  padding: 14px 16px;
  min-width: 0;
}
.cf-title {
  margin: 0;
  font-size: 15.5px;
  line-height: 1.4;
  font-weight: 600;
  color: var(--ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cf-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0;
  font-size: 11.5px;
  color: var(--ink-3);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cf-meta em {
  font-style: normal;
  font-family: var(--font-mono);
  font-size: 10.5px;
  letter-spacing: 0.03em;
  color: var(--ink-4);
}
.cf-chapters {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 2px;
}
.cf-chapters li {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  height: 22px;
  color: var(--ink-2);
  font-size: 12.5px;
}
.cf-chapters em {
  flex: none;
  width: 17px;
  font-style: normal;
  font-family: var(--font-mono);
  font-size: 10.5px;
  color: var(--ink-4);
}
.cf-chapters span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cf-chapters li[data-empty='1'] {
  color: var(--ink-4);
}
.cf-progress {
  display: grid;
  grid-template-columns: auto minmax(30px, 1fr) auto;
  align-items: center;
  gap: 8px;
  margin-top: auto;
  color: var(--ink-3);
  font-size: 11.5px;
}
.cf-progress b {
  font-family: var(--font-mono);
  color: var(--ink-2);
  font-size: 12px;
  font-weight: 500;
}
.cf-bar {
  height: 3px;
  border-radius: var(--r-bar);
  background: var(--surface-3);
  overflow: hidden;
}
.cf-bar i {
  display: block;
  height: 100%;
  width: var(--p);
  border-radius: var(--r-bar);
  background: var(--accent);
  transition: width 0.5s var(--ease);
}
.cf-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 9px;
  border-top: 1px solid var(--line-soft);
}
.cf-pending {
  font-size: 11px;
  color: var(--ink-4);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cf-actions {
  display: flex;
  flex: none;
  align-items: center;
  gap: 12px;
}
.cf-actions .cf-drop,
.cf-actions .cf-open {
  height: 24px;
  padding: 0 2px;
  font-size: 12px;
}
.cf-actions .cf-open {
  color: var(--ink);
}
.cf-actions .cf-open:hover {
  color: var(--accent);
}
.cf-actions .cf-drop {
  color: var(--ink-4);
}
.cf-actions .cf-drop:hover {
  color: var(--danger);
}

@media (prefers-reduced-motion: reduce) {
  .cf,
  .cf-bar i {
    transition-duration: 0s !important;
  }
}
</style>
