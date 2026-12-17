<template>
  <section class="outline-tab" aria-label="课程目录">
    <div v-if="outline" class="outline-progress">
      <span class="outline-progress-label">
        已完成任务点：<b>{{ outline.taskPointDone }}/{{ outline.taskPointTotal }}</b>
      </span>
      <div
        class="outline-progress-bar"
        role="progressbar"
        aria-label="任务点完成度"
        aria-valuemin="0"
        aria-valuemax="100"
        :aria-valuenow="outline.completionPercent"
      >
        <i :style="{ width: `${outline.completionPercent}%` }"></i>
      </div>
      <label class="outline-search">
        <Icon name="search" />
        <span class="sr-only">搜索章节或任务点</span>
        <input
          v-model="keyword"
          type="search"
          placeholder="搜索章节或任务点"
          aria-label="搜索章节或任务点"
        />
      </label>
    </div>

    <section
      v-if="hasPointContext"
      id="reader-resources"
      ref="resourcesAnchor"
      class="card point-context"
      aria-label="当前知识点学习上下文"
    >
      <div v-if="pointContext" class="point-context-head">
        <div>
          <span class="point-context-kicker">当前知识点</span>
          <h2>
            {{
              pointContext.knowledgePoint?.name ||
              `知识点 #${pointContext.knowledgePoint?.id ?? pointId}`
            }}
          </h2>
          <small v-if="pointContext.chapterPath?.length">
            {{ pointContext.chapterPath.join(' / ') }}
          </small>
        </div>
        <span
          v-if="pointContext.mastery"
          class="chip"
          :class="pointContext.mastery.answered ? 'chip-ok' : 'chip-mute'"
          :title="pointContext.mastery.note || ''"
        >
          我的掌握度 {{ masteryText(pointContext.mastery) }}
        </span>
      </div>

      <p v-if="pointContextLoading" class="point-context-state">正在加载知识点学习上下文…</p>
      <div v-else-if="pointContextError" class="callout danger" role="alert">
        <span>{{ pointContextError }}</span>
        <button class="btn btn-sm" type="button" @click="loadPointContext">重试</button>
      </div>

      <template v-if="pointContext">
        <p v-if="pointContext.textbookEvidence" class="point-evidence">
          <b>教材证据</b>
          {{ pointContext.textbookEvidence }}
        </p>
        <div class="point-context-actions">
          <button
            class="btn btn-sm btn-primary"
            type="button"
            :disabled="!pointContext.chapterId"
            @click="openTextbook"
          >
            读教材
          </button>
          <button
            class="btn btn-sm btn-ghost"
            type="button"
            @click="showPointResources = !showPointResources"
          >
            看资料（{{ pointResources.length }}）
          </button>
          <button
            class="btn btn-sm btn-ghost"
            type="button"
            :disabled="!pointContext.practiceQuestionCount"
            :title="
              pointContext.practiceQuestionCount
                ? `打开 ${pointContext.practiceQuestionCount} 道关联题目`
                : '当前知识点暂无题目'
            "
            @click="openPractice"
          >
            做练习（{{ pointContext.practiceQuestionCount || 0 }}）
          </button>
          <button class="btn btn-sm btn-ghost" type="button" @click="openAi">问 AI 讲解</button>
        </div>

        <ul v-if="showPointResources" class="point-resource-list">
          <li v-for="resource in pointResources" :key="resource.id">
            <a :href="resourcePreviewUrl(resource.id)" target="_blank" rel="noopener noreferrer">
              {{ resource.fileName || `资料 #${resource.id}` }}
            </a>
          </li>
          <li v-if="!pointResources.length" class="point-resource-empty">
            当前知识点暂无关联资料。
          </li>
        </ul>
      </template>
    </section>

    <div v-if="error" class="callout danger" role="alert">
      <span>{{ error }}</span>
      <button class="btn btn-sm" :disabled="loading" @click="load">重试</button>
    </div>

    <div v-else-if="outline" class="card outline-panel">
      <header class="card-head outline-head">
        <h2>目录</h2>
        <div class="course-tab-actions">
          <button class="btn btn-sm btn-ghost" @click="setAllCollapsed(!allCollapsed)">
            {{ allCollapsed ? '展开全部章节' : '收起全部章节' }}
          </button>
          <button
            class="btn btn-sm btn-primary"
            :disabled="!continueTarget"
            @click="continueLearning"
          >
            继续学习
          </button>
        </div>
      </header>

      <p v-if="!rows.length" class="outline-empty">
        <b>{{ keyword.trim() ? '没有匹配的章节或任务点' : '本课程还没有章节' }}</b>
      </p>
      <ul v-else class="outline-list">
        <li
          v-for="row in rows"
          :key="row.key"
          class="outline-row"
          :class="{
            'is-chapter': row.kind === 'chapter',
            'is-item': row.kind === 'item',
            'is-point-chapter':
              row.kind === 'chapter' && row.chapter.id === pointContext?.chapterId,
          }"
          :style="{ '--depth': row.depth }"
        >
          <div v-if="row.kind === 'chapter'" class="outline-chapter-row">
            <button
              class="outline-caret"
              type="button"
              :aria-expanded="isOpen(row.chapter.id)"
              :aria-label="`${isOpen(row.chapter.id) ? '收起' : '展开'}${row.chapter.title}`"
              @click="toggle(row.chapter.id)"
            >
              <Icon name="chevron" />
            </button>
            <button class="outline-chapter-title" type="button" @click="toggle(row.chapter.id)">
              <span class="outline-number">{{ row.number }}</span>
              <b>{{ row.chapter.title }}</b>
              <span v-if="row.chapter.taskPointTotal" class="outline-chapter-meta">
                {{ row.chapter.taskPointDone }}/{{ row.chapter.taskPointTotal }}
              </span>
              <span v-else-if="row.chapter.allDone" class="chip chip-ok">已完成</span>
            </button>
            <button
              class="btn btn-sm btn-ghost outline-enter"
              type="button"
              @click="openChapter(row.chapter)"
            >
              进入
            </button>
          </div>
          <button
            v-else
            class="outline-item"
            type="button"
            :class="{ 'is-done': row.item.completed }"
            @click="openItem(row)"
          >
            <span
              class="outline-dot"
              :class="{ 'is-task': row.item.isTaskPoint, 'is-done': row.item.completed }"
              aria-hidden="true"
            >
              <Icon v-if="row.item.completed" name="check" />
            </span>
            <Icon :name="ITEM_TYPE_ICON[row.item.itemType] || 'file'" cls="outline-item-icon" />
            <span class="outline-item-title">{{ row.item.title }}</span>
            <span v-if="row.item.isTaskPoint" class="chip chip-mute">
              {{ ITEM_TYPE_LABEL[row.item.itemType] || row.item.itemType }}
            </span>
          </button>
        </li>
      </ul>
    </div>
    <p v-else-if="loading" class="outline-empty">目录加载中…</p>
  </section>
  <CapabilityPanel
    title="章节解锁状态"
    :course-id="props.courseId"
    :action-ids="['chapter-access']"
  />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import chapterApi from '@/features/course/api/chapter'
import knowledgeApi from '@/features/knowledge/api/knowledge'
import Icon from '../../../../design/components/Icon.vue'
import { aiTutorLocation } from '@/shared/utils/aiTutor'
import { unwrap } from '@/shared/utils/response'
import {
  chapterLearnPath,
  filterOutline,
  firstPending,
  ITEM_TYPE_ICON,
  ITEM_TYPE_LABEL,
  normalizeOutline,
  numberChapters,
  resourcePreviewUrl,
  type ChapterOutline,
  type OutlineChapter,
  type OutlineItem,
} from '@/shared/utils/chapterOutline'

interface PointMastery {
  score?: number | string | null
  level?: string
  answered?: boolean
  note?: string
}

interface PointResource {
  id: number | string
  fileName?: string
}

interface StudyContext {
  courseId: number
  knowledgePoint?: { id: number; name?: string }
  textbookEvidence?: string
  chapterId?: number | null
  chapterPath?: string[]
  resources?: PointResource[]
  practiceQuestionCount?: number
  mastery?: PointMastery
}

/**
 * 学生课程目录（学习通式）：顶部「已完成任务点 x/y」+ 进度条 + 搜索，下面是章节 / 任务点两级目录。
 * 完成态来自服务端（chapter_item_progress），这里只负责展示与跳转。
 *
 * 从知识图谱带 point 深链进入时，在其上方展示单知识点学习上下文；
 * 正文仍在 /learn 沉浸式学习页完成，避免维护第二套章节正文阅读器。
 */
const props = defineProps<{
  courseId: number
  pointId?: number | string | null
}>()
const route = useRoute()
const router = useRouter()

const outline = ref<ChapterOutline | null>(null)
const loading = ref(false)
const error = ref('')
const keyword = ref('')
/** 收起状态的章节 ID；不在集合里的章节一律展开 */
const collapsed = ref<Set<number>>(new Set())

const pointContext = ref<StudyContext | null>(null)
const pointContextLoading = ref(false)
const pointContextError = ref('')
const showPointResources = ref(false)
const resourcesAnchor = ref<HTMLElement | null>(null)
let pointContextRequest = 0

const hasPointContext = computed(
  () => Boolean(props.pointId) || pointContextLoading.value || Boolean(pointContextError.value),
)
const pointResources = computed(() => pointContext.value?.resources ?? [])

type Row =
  | { kind: 'chapter'; key: string; chapter: OutlineChapter; depth: number; number: string }
  | {
      kind: 'item'
      key: string
      item: OutlineItem
      chapter: OutlineChapter
      depth: number
      number: string
    }

const numbers = computed(() => numberChapters(outline.value?.chapters || []))
const searching = computed(() => Boolean(keyword.value.trim()))

/** 平铺成渲染行：章节行后紧跟它的任务点，子章节排在父章任务点之后。 */
const rows = computed<Row[]>(() => {
  const source = outline.value ? filterOutline(outline.value.chapters, keyword.value) : []
  const result: Row[] = []
  const walk = (chapters: OutlineChapter[], depth: number) => {
    chapters.forEach((chapter) => {
      const number = numbers.value.get(chapter.id) || ''
      result.push({ kind: 'chapter', key: `c${chapter.id}`, chapter, depth, number })
      if (isOpen(chapter.id)) {
        chapter.items.forEach((item) =>
          result.push({ kind: 'item', key: `i${item.id}`, item, chapter, depth, number }),
        )
      }
      walk(chapter.children, depth + 1)
    })
  }
  walk(source, 0)
  return result
})

const continueTarget = computed(() => firstPending(outline.value?.chapters || []))

function everyChapter(chapters: OutlineChapter[], visit: (chapter: OutlineChapter) => void) {
  chapters.forEach((chapter) => {
    visit(chapter)
    everyChapter(chapter.children, visit)
  })
}

const allCollapsed = computed(() => {
  const chapters = outline.value?.chapters || []
  if (!chapters.length) return false
  let closed = 0
  let total = 0
  everyChapter(chapters, (chapter) => {
    total += 1
    if (collapsed.value.has(chapter.id)) closed += 1
  })
  return closed === total
})

function isOpen(chapterId: number): boolean {
  return searching.value || !collapsed.value.has(chapterId)
}

function toggle(chapterId: number) {
  const next = new Set(collapsed.value)
  if (next.has(chapterId)) next.delete(chapterId)
  else next.add(chapterId)
  collapsed.value = next
}

function setAllCollapsed(value: boolean) {
  const next = new Set<number>()
  if (value) everyChapter(outline.value?.chapters || [], (chapter) => next.add(chapter.id))
  collapsed.value = next
}

function masteryText(mastery: PointMastery): string {
  const score = Number(mastery.score)
  if (mastery.answered && Number.isFinite(score)) {
    return `${Math.round(score)} 分${mastery.level ? ` · ${mastery.level}` : ''}`
  }
  return mastery.level || mastery.note || '未评估'
}

async function loadPointContext() {
  const requestId = ++pointContextRequest
  pointContext.value = null
  pointContextError.value = ''
  showPointResources.value = false
  const pointId = Number(props.pointId)
  if (!props.pointId || !Number.isFinite(pointId) || pointId <= 0) {
    pointContextLoading.value = false
    return
  }

  pointContextLoading.value = true
  try {
    const raw = (unwrap(await knowledgeApi.getStudyContext(pointId)) || null) as StudyContext | null
    if (requestId !== pointContextRequest) return
    if (!raw || Number(raw.courseId) !== props.courseId) {
      throw new Error('知识点不属于当前课程')
    }
    pointContext.value = raw
  } catch {
    if (requestId !== pointContextRequest) return
    pointContextError.value = '当前知识点的教材、资料与练习上下文加载失败，请稍后重试。'
  } finally {
    if (requestId === pointContextRequest) {
      pointContextLoading.value = false
      await revealResourcesFromHash()
    }
  }
}

async function revealResourcesFromHash() {
  if (route.hash !== '#reader-resources') return
  showPointResources.value = true
  await nextTick()
  const anchor = resourcesAnchor.value
  if (typeof anchor?.scrollIntoView === 'function') {
    anchor.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }
}

function openTextbook() {
  const chapterId = Number(pointContext.value?.chapterId)
  if (!Number.isFinite(chapterId) || chapterId <= 0) return
  void router.push(chapterLearnPath(props.courseId, chapterId))
}

function openPractice() {
  const pointId = pointContext.value?.knowledgePoint?.id
  if (!pointId || !pointContext.value?.practiceQuestionCount) return
  void router.push({
    path: `/student/courses/${props.courseId}/practice`,
    query: { point: String(pointId) },
  })
}

function openAi() {
  const point = pointContext.value?.knowledgePoint
  if (!point) return
  const chapterId = Number(pointContext.value?.chapterId)
  void router.push(
    aiTutorLocation('student', props.courseId, {
      chapterId: Number.isFinite(chapterId) ? chapterId : undefined,
      knowledgePointId: point.id,
      ask: `请讲解「${point.name || `知识点 #${point.id}`}」的核心概念，并结合教材证据与先修知识给出一个例子。`,
    }),
  )
}

/** 落点的章节取目录树上它所在的章节，不依赖任务点出参自带的 chapterId。 */
function openItem(row: Extract<Row, { kind: 'item' }>) {
  void router.push(chapterLearnPath(props.courseId, row.chapter.id, row.item.id))
}

function openChapter(chapter: OutlineChapter) {
  void router.push(chapterLearnPath(props.courseId, chapter.id))
}

function continueLearning() {
  const target = continueTarget.value
  if (target) void router.push(chapterLearnPath(props.courseId, target.chapterId, target.itemId))
}

async function load() {
  if (!props.courseId) return
  loading.value = true
  error.value = ''
  try {
    outline.value = normalizeOutline(unwrap(await chapterApi.getStudentOutline(props.courseId)))
  } catch {
    outline.value = null
    error.value = '目录加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void load()
  void loadPointContext()
})
watch(() => props.courseId, load)
watch(() => props.pointId, loadPointContext)
watch(
  () => route.hash,
  () => void revealResourcesFromHash(),
)
</script>

<style scoped>
.outline-tab {
  display: grid;
  gap: 14px;
}
.outline-progress {
  display: grid;
  grid-template-columns: auto minmax(120px, 1fr) minmax(180px, 260px);
  align-items: center;
  gap: 12px;
}
.outline-progress-label {
  color: var(--ink-2);
  font-size: 13px;
  white-space: nowrap;
}
.outline-progress-label b {
  color: var(--ink);
  font-family: var(--font-mono);
}
.outline-progress-bar {
  height: 6px;
  overflow: hidden;
  border-radius: var(--r-chip);
  background: var(--surface-3);
}
.outline-progress-bar i {
  display: block;
  height: 100%;
  border-radius: var(--r-chip);
  background: var(--accent);
  transition: width 0.3s var(--ease);
}
.outline-search {
  display: flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  color: var(--ink-3);
}
.outline-search:focus-within {
  border-color: var(--accent);
}
.outline-search .icon {
  width: 14px;
  height: 14px;
  flex: none;
}
.outline-search input {
  width: 100%;
  min-width: 0;
  border: 0;
  outline: none;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: 13px;
}
.point-context {
  display: grid;
  gap: 12px;
  padding: 16px;
  border: 1px solid color-mix(in srgb, var(--accent) 24%, var(--line));
  background: color-mix(in srgb, var(--accent-soft) 58%, var(--surface));
}
.point-context-head,
.point-context-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}
.point-context-head h2 {
  margin: 3px 0 0;
  font-size: 18px;
}
.point-context-head small {
  display: block;
  margin-top: 4px;
  color: var(--ink-3);
}
.point-context-kicker {
  color: var(--accent);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
}
.point-context-state,
.point-evidence {
  margin: 0;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.75;
}
.point-evidence b {
  margin-right: 6px;
  color: var(--ink);
}
.point-context-actions {
  justify-content: flex-start;
}
.point-resource-list {
  display: grid;
  gap: 6px;
  margin: 0;
  padding: 10px 12px;
  border-radius: var(--r-ctl);
  background: var(--surface);
  list-style: none;
}
.point-resource-list a {
  color: var(--accent);
  font-size: 13px;
  text-decoration: none;
}
.point-resource-list a:hover {
  text-decoration: underline;
}
.point-resource-empty {
  color: var(--ink-3);
  font-size: 12px;
}
.outline-head h2 {
  margin: 0;
}
.outline-list {
  margin: 0;
  padding: 0 0 8px;
  list-style: none;
}
.outline-row {
  --depth: 0;
}
.outline-row.is-point-chapter {
  background: color-mix(in srgb, var(--accent-soft) 48%, transparent);
}
.outline-chapter-row {
  display: flex;
  align-items: center;
  gap: 4px;
  padding-left: calc(var(--depth) * 18px);
  border-bottom: 1px solid var(--line-soft);
}
.outline-caret {
  display: grid;
  place-items: center;
  width: 28px;
  height: 32px;
  flex: none;
  border: 0;
  background: none;
  color: var(--ink-3);
  cursor: pointer;
}
.outline-caret .icon {
  width: 12px;
  height: 12px;
  transform: rotate(90deg);
  transition: transform 0.18s var(--ease);
}
.outline-caret[aria-expanded='true'] .icon {
  transform: rotate(-90deg);
}
.outline-chapter-title {
  display: flex;
  flex: 1;
  min-width: 0;
  align-items: center;
  gap: 8px;
  height: 44px;
  padding: 0 6px;
  border: 0;
  background: none;
  color: var(--ink);
  font: inherit;
  font-size: 14px;
  text-align: left;
  cursor: pointer;
}
.outline-chapter-title:hover b {
  color: var(--accent);
}
.outline-number {
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: 13px;
}
.outline-chapter-meta {
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: 12px;
}
.outline-enter {
  height: 28px;
  padding: 0 8px;
  font-size: 12px;
}
.outline-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 40px;
  padding: 0 12px 0 calc(var(--depth) * 18px + 34px);
  border: 0;
  border-bottom: 1px dashed var(--line);
  background: none;
  color: var(--ink-2);
  font: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
}
.outline-item:hover {
  background: var(--surface-2);
  color: var(--ink);
}
.outline-item:focus-visible,
.outline-chapter-title:focus-visible,
.outline-caret:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: -2px;
}
.outline-dot {
  display: grid;
  place-items: center;
  width: 16px;
  height: 16px;
  flex: none;
  border: 1.5px solid var(--line-strong);
  border-radius: var(--r-circle);
  background: var(--surface);
  color: var(--surface);
}
.outline-dot.is-task {
  border-color: var(--ink-4);
}
.outline-dot.is-done {
  border-color: var(--ok);
  background: var(--ok);
}
.outline-dot .icon {
  width: 10px;
  height: 10px;
}
.outline-item-icon {
  width: 14px;
  height: 14px;
  flex: none;
  color: var(--ink-3);
}
.outline-item-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.outline-empty {
  margin: 0;
  padding: 28px 0;
  color: var(--ink-3);
  font-size: 13px;
  text-align: center;
}
@media (max-width: 900px) {
  .outline-progress {
    grid-template-columns: 1fr;
    gap: 8px;
  }
}
</style>
