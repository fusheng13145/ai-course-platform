<script setup lang="ts">
/**
 * 课程卡（玻璃口袋版）
 *
 * 视觉来自用户提供的 Glass Folder 参考实现，只取「材质 + 张口 + 页卡扇形」三层：
 * - 背板用课程色系（--tone-N）做斜向渐变 + SVG 噪点，代替参考实现里的 canvas 程序化艺术
 *   （那套 domain-warp fBm 每张要算 510×408，课程一多首屏就涩，视觉收益不成比例）。
 * - 前袋是 backdrop-filter 毛玻璃，hover 时轻微 rotateX 张口。
 * - 页卡是该课程的前 3 个章节（真实数据，GET /chapters/course/{id}），
 *   未 hover 时全部藏在前袋后面，hover 才抽出来扇形展开。
 *
 * 交互上刻意不抢点击：点前袋仍然进课程空间，和改动前一致；页卡是 aria-hidden 的纯展示层。
 */
import { computed, onMounted, onUnmounted, ref } from 'vue'
import type { CourseCard } from '../data/api'
import type { Role } from '../nav'
import { getChapters } from '@/api/chapter'
import { unwrap } from '@/utils/response'

const props = defineProps<{
  course: CourseCard
  role: Role
  dropping?: boolean
}>()

const emit = defineEmits<{
  open: [id: number]
  drop: [course: CourseCard]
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
const hovered = ref(false)
const host = ref<HTMLElement | null>(null)

const metaText = computed(() => {
  const parts = [props.course.semester, props.course.teacher].filter(Boolean) as string[]
  if (props.role !== 'student' && props.course.students)
    parts.push(`${props.course.students} 名学生`)
  return parts.join(' · ')
})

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

let frame = 0
let px = 0
let py = 0

function writeTilt() {
  frame = 0
  const node = host.value
  if (!node) return
  node.style.setProperty('--cf-px', px.toFixed(3))
  node.style.setProperty('--cf-py', py.toFixed(3))
}

function onEnter() {
  hovered.value = true
}

function onLeave() {
  hovered.value = false
  px = 0
  py = 0
  if (!frame) frame = requestAnimationFrame(writeTilt)
}

function onMove(event: PointerEvent) {
  // 触屏没有 hover 语义，视差只会让手指拖动时画面抖，直接跳过。
  if (event.pointerType === 'touch') return
  const node = host.value
  if (!node) return
  const bounds = node.getBoundingClientRect()
  if (!bounds.width || !bounds.height) return
  px = ((event.clientX - bounds.left) / bounds.width) * 2 - 1
  py = ((event.clientY - bounds.top) / bounds.height) * 2 - 1
  if (!frame) frame = requestAnimationFrame(writeTilt)
}

onMounted(() => {
  void loadSheets()
})

onUnmounted(() => {
  disposed = true
  if (frame) cancelAnimationFrame(frame)
})
</script>

<template>
  <article
    ref="host"
    class="cf"
    :data-tone="course.tone"
    :class="{ 'cf--open': hovered }"
    @pointerenter="onEnter"
    @pointermove="onMove"
    @pointerleave="onLeave"
  >
    <div class="cf-back" aria-hidden="true">
      <span class="cf-noise"></span>
      <span class="cf-glow"></span>
    </div>

    <div class="cf-sheets" aria-hidden="true">
      <div
        v-for="(sheet, index) in sheets"
        :key="sheet.key"
        class="cf-sheet"
        :data-empty="sheet.no === '—' ? '1' : '0'"
        :style="{ '--i': index }"
      >
        <span class="cf-sheet-no">{{ sheet.no }}</span>
        <span class="cf-sheet-title">{{ sheet.title }}</span>
      </div>
    </div>

    <div class="cf-pad" aria-hidden="true">
      <span class="cf-short">{{ course.short }}</span>
    </div>

    <div class="cf-front">
      <span class="cf-tint" aria-hidden="true"></span>
      <span class="cf-spec" aria-hidden="true"></span>

      <h3 class="cf-title">{{ course.name }}</h3>
      <p v-if="metaText" class="cf-meta">{{ metaText }}</p>

      <div class="cf-bar"><i :style="{ '--p': `${course.progress}%` }"></i></div>

      <div class="cf-foot">
        <div class="cf-actions">
          <button
            v-if="role === 'student'"
            class="btn btn-sm btn-ghost"
            :disabled="dropping"
            @click="emit('drop', course)"
          >
            退选
          </button>
          <button class="btn btn-sm" @click="emit('open', course.id)">
            {{ role === 'admin' ? '查看治理' : '进入课程' }}
          </button>
        </div>
      </div>

      <button
        class="cf-hit"
        type="button"
        :aria-label="`打开课程 ${course.name}`"
        @click="emit('open', course.id)"
      ></button>
    </div>
  </article>
</template>

<style scoped>
.cf {
  --cf-px: 0;
  --cf-py: 0;
  --cf-ease: cubic-bezier(0.2, 0.8, 0.2, 1);
  --cf-spring: cubic-bezier(0.2, 0.8, 0.2, 1);
  --cf-pad-h: 44px;
  position: relative;
  display: flex;
  flex-direction: column;
  min-height: calc(var(--cf-pad-h) + 132px);
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
  isolation: isolate;
  overflow: visible;
  transition:
    border-color 0.2s var(--cf-ease),
    box-shadow 0.2s var(--cf-ease);
}

.cf:hover,
.cf:focus-within {
  z-index: 5;
  border-color: var(--line-strong);
  box-shadow: var(--sh-card-hover);
}

/* 背板：单色卡片底，不再使用课程色渐变与噪点 */
.cf-back {
  position: absolute;
  inset: 0;
  z-index: 0;
  border-radius: var(--r-card);
  overflow: hidden;
  background: var(--surface);
}
.cf[data-tone] {
  --tone: var(--tone-1);
  --tone-ink: var(--tone-1-ink);
}
.cf-noise,
.cf-glow,
.cf-tint,
.cf-spec {
  display: none;
}

/* 露出区：课程缩写，浅灰底与主色文字 */
.cf-pad {
  position: absolute;
  left: 0;
  right: 0;
  top: 0;
  height: var(--cf-pad-h);
  z-index: 2;
  display: flex;
  align-items: flex-start;
  padding: 9px 14px 0;
  font-family: var(--font-mono);
  font-size: 9px;
  letter-spacing: 0.08em;
  color: var(--tone-1-ink);
  background: var(--surface-2);
  border-bottom: 1px solid var(--line);
  border-radius: var(--r-card) var(--r-card) 0 0;
  opacity: 0.95;
}
.cf--open .cf-pad {
  opacity: 0.6;
}

/* 页卡：白色纸页，细描边，轻投影 */
.cf-sheets {
  position: absolute;
  left: 50%;
  top: 8px;
  z-index: 1;
  width: 216px;
  margin-left: -108px;
  height: 0;
  pointer-events: none;
}
.cf-sheet {
  position: absolute;
  left: 0;
  top: 0;
  width: 216px;
  height: 62px;
  box-sizing: border-box;
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 0 12px 0 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
  background: var(--surface);
  box-shadow: var(--sh-card-hover);
  color: var(--ink);
  transform-origin: 50% 100%;
  transform: translate(calc((var(--i) - 1) * 6px), calc(40px + var(--i) * 3px)) scale(0.97);
  opacity: 0;
  transition:
    transform 0.45s var(--cf-spring) calc(var(--i) * 40ms),
    opacity 0.3s var(--cf-ease) calc(var(--i) * 25ms);
}
.cf-sheet::before {
  content: '';
  flex: none;
  width: 3px;
  height: 26px;
  border-radius: var(--r-xs);
  background: var(--accent);
  opacity: 0.55;
}
.cf--open .cf-sheet {
  opacity: 1;
  transform: translate(calc((var(--i) - 1) * 46px + var(--cf-px) * 3px), calc(-18px + var(--i) * -6px))
    scale(1);
}
.cf-sheet-no {
  flex: none;
  font-family: var(--font-mono);
  font-size: 9px;
  letter-spacing: 0.06em;
  color: var(--ink-4);
}
.cf-sheet-title {
  min-width: 0;
  font-size: 11px;
  line-height: 1.3;
  font-weight: 500;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
}
.cf-sheet[data-empty='1'] {
  background: var(--surface-2);
  border-style: dashed;
  box-shadow: none;
}
.cf-sheet[data-empty='1'] .cf-sheet-title {
  color: var(--ink-4);
  font-weight: 400;
}

body[data-theme='dark'] .cf-sheet {
  background: var(--surface-2);
  color: var(--ink);
  border-color: var(--line);
  box-shadow: var(--sh-card-hover);
}
body[data-theme='dark'] .cf-sheet-no {
  color: var(--ink-4);
}
body[data-theme='dark'] .cf-sheet[data-empty='1'] {
  background: var(--surface-2);
  border-color: var(--line);
}
body[data-theme='dark'] .cf-sheet[data-empty='1'] .cf-sheet-title {
  color: var(--ink-4);
}

/* 前袋：不透明卡片面，取消毛玻璃与高光 */
.cf-front {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 3;
  top: var(--cf-pad-h);
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: 11px 13px 12px;
  border-radius: 0 0 var(--r-card) var(--r-card);
  overflow: hidden;
  background: var(--surface);
  box-shadow: none;
  transform: none;
  transition: background 0.2s var(--cf-ease);
}
.cf--open .cf-front {
  background: var(--surface-2);
}

.cf-title {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.35;
  font-weight: 600;
  color: var(--ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cf-meta {
  margin: 0;
  font-size: 11px;
  color: var(--ink-3);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cf-bar {
  height: 3px;
  margin: 3px 0 2px;
  border-radius: var(--r-chip);
  background: var(--surface-3);
  overflow: hidden;
}
.cf-bar i {
  display: block;
  height: 100%;
  width: var(--p);
  border-radius: var(--r-chip);
  background: var(--accent);
  transition: width 0.5s var(--cf-ease);
}
.cf-foot {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
  margin-top: auto;
  font-size: 12px;
  color: var(--ink-3);
}
.cf-actions {
  display: flex;
  gap: 5px;
}
.cf-hit {
  all: unset;
  position: absolute;
  inset: 0;
  z-index: 0;
  cursor: pointer;
}
.cf-hit:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: -2px;
  border-radius: var(--r-card);
}
.cf-title,
.cf-meta,
.cf-bar,
.cf-foot {
  position: relative;
  z-index: 1;
  pointer-events: none;
}
.cf-foot .btn {
  pointer-events: auto;
}

@media (prefers-reduced-motion: reduce) {
  .cf-back,
  .cf-sheet,
  .cf-front,
  .cf-pad {
    transition-duration: 0s !important;
    transition-delay: 0s !important;
  }
}
</style>

