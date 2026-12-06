<script setup lang="ts">
/**
 * 课程卡（课程中心）
 *
 * 结构对齐 Direction C demo：学科标 + 课程编号/名称 + 进度百分比，元信息一行，
 * 章节预览三行，进度条与页脚动作。交互保留：进入课程 / 学生退选 / 章节预览（限流 + 缓存）。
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
  approval?: string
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
  const parts = [props.course.teacher, props.course.semester].filter(Boolean) as string[]
  // 管理员卡片底部已显示学生数，元信息行不再重复
  if (props.role !== 'admin' && props.course.students) parts.push(`${props.course.students} 名学生`)
  return parts.join(' · ')
})

const statusText = computed(() => String(props.course.status || '').trim())
const approvalView = computed(() => {
  const raw = String(props.approval || props.course.status || '').toUpperCase()
  if (raw === 'PENDING') return { text: '待审批', cls: 'chip-warn' }
  if (raw === 'REJECTED') return { text: '已驳回', cls: 'chip-danger' }
  if (raw === 'DRAFT') return { text: '草稿', cls: 'chip-mute' }
  if (raw === 'INACTIVE') return { text: '停用', cls: 'chip-danger' }
  if (raw === 'ACTIVE' || raw === 'APPROVED') return { text: '已通过', cls: 'chip-ok' }
  return { text: statusText.value || '已通过', cls: 'chip-ok' }
})
const progressText = computed(() =>
  props.course.progress === null ? '--' : `${Math.round(props.course.progress)}%`,
)
const progressWidth = computed(() => `${Math.max(0, Math.min(100, props.course.progress || 0))}%`)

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
    tabindex="0"
    :aria-label="`打开课程 ${course.name}`"
    @click="openCard()"
    @keydown.enter="openCard()"
    @mouseenter="emit('spotlight', course.id)"
    @mouseleave="emit('spotlight', null)"
    @focus="emit('spotlight', course.id)"
    @blur="emit('spotlight', null)"
  >
    <header class="cc-top">
      <span class="cc-mark" aria-hidden="true"><Icon name="book" /></span>
      <div class="cc-heading">
        <span class="cc-code">{{ course.code || '—' }}</span>
        <h3 class="cf-title cc-name">{{ course.name }}</h3>
      </div>
      <span v-if="role === 'admin'" class="chip" :class="approvalView.cls">
        {{ approvalView.text }}
      </span>
      <span v-else class="cc-pct">{{ progressText }}</span>
    </header>

    <p v-if="metaText" class="cc-meta">{{ metaText }}</p>

    <ul class="cf-chapters" aria-label="课程章节预览">
      <li v-for="sheet in sheets" :key="sheet.key" :data-empty="sheet.no === '—' ? '1' : '0'">
        <em>{{ sheet.no }}</em>
        <span>{{ sheet.title }}</span>
      </li>
    </ul>

    <div v-if="role !== 'admin' || course.progress > 0" class="track cc-track">
      <i :style="{ width: progressWidth }"></i>
    </div>

    <footer class="cc-foot">
      <span v-if="role === 'admin'" class="cf-pending">
        {{ course.students ? `${course.students} 名学生` : '查看课程档案' }}
      </span>
      <span v-else-if="course.pending" class="cf-pending">{{ course.pending }} 项待处理</span>
      <span v-else class="cf-pending"
        >{{ progressText }} · {{ role === 'teacher' ? '班级均进度' : '学习进度' }}</span
      >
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
          {{ role === 'admin' ? '查看' : '打开课程' }}
          <Icon name="arrow" />
        </button>
      </div>
    </footer>
  </article>
</template>

<style scoped>
.cf {
  position: relative;
  display: flex;
  flex-direction: column;
  min-width: 0;
  padding: 18px;
  border: 1px solid var(--white-line);
  border-radius: var(--r-tile);
  background: var(--glass-2);
  box-shadow: var(--sh-card);
  cursor: pointer;
  transition:
    transform 0.24s var(--ease),
    border-color 0.24s ease,
    box-shadow 0.24s ease,
    background 0.18s ease;
}
.cf:hover,
.cf:focus-visible {
  transform: translateY(-3px);
  border-color: var(--white-line-2);
  background: var(--glass-ctl-hover);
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

.cc-top {
  display: flex;
  align-items: center;
  gap: 10px;
}
.cc-mark {
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  flex: none;
  border-radius: var(--r-sm);
  background: var(--accent-soft);
  color: var(--accent);
}
.cc-mark :deep(.icon) {
  width: 15px;
  height: 15px;
}
.cc-heading {
  min-width: 0;
  flex: 1;
}
.cc-code {
  display: block;
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 10.5px;
  letter-spacing: 0.1em;
}
.cc-name {
  margin: 3px 0 0;
  overflow: hidden;
  color: var(--ink);
  /* 2026-12-06 删除 font-size:15px：本类与 .cf-title 同在 <h3 class="cf-title cc-name"> 上，
     而 body[data-app='ui'] .cf-title（0,2,1）特异性高于 scoped 的 .cc-name[data-v-*]（0,2,0），
     15px 从未生效（实测 16px）。字号统一由 .cf-title 的 16px 提供，此处只留布局与截断。 */
  font-weight: 650;
  line-height: 1.35;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cc-pct {
  flex: none;
  margin-left: auto;
  color: var(--accent);
  font-size: var(--fs-compact);
  font-weight: 650;
}

.cc-meta {
  margin: 10px 0 0;
  overflow: hidden;
  color: var(--ink-3);
  font-size: 11.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cf-chapters {
  list-style: none;
  margin: 14px 0 0;
  padding: 0;
  display: grid;
  gap: 6px;
}
.cf-chapters li {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  color: var(--ink-2);
  font-size: 11.5px;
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

.cc-track {
  margin-top: 16px;
  height: 6px;
}

.cc-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 14px;
  padding-top: 13px;
  border-top: 1px solid var(--line);
}
.cf-pending {
  overflow: hidden;
  color: var(--ink-4);
  font-size: 11.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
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
  font-size: 11.5px;
}
.cf-actions .cf-open {
  color: var(--accent);
  font-weight: 550;
}
.cf-actions .cf-open:hover {
  color: var(--accent-strong);
}
.cf-actions .cf-drop {
  color: var(--ink-4);
}
.cf-actions .cf-drop:hover {
  color: var(--danger);
}

@media (prefers-reduced-motion: reduce) {
  .cf {
    transition-duration: 0s !important;
  }
}
</style>
