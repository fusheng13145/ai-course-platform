<template>
  <div class="reader-layout" :class="{ 'is-focus': focusMode }">
    <aside class="card chapter-rail">
      <header class="card-head">
        <div>
          <h2>章节</h2>
        </div>
        <span class="chip chip-info">{{ chapters.length }} 节</span>
      </header>
      <div class="chapter-list">
        <button
          v-for="chapter in chapters"
          :key="chapter.id"
          class="chapter-item"
          :class="{ 'is-active': chapter.id === activeId, 'is-child': chapter.depth > 0 }"
          @click="selectChapter(chapter.id)"
        >
          <span>
            <b>{{ chapter.title }}</b>
            <small>{{ chapter.meta }}</small>
          </span>
          <span class="chapter-state chip" :class="chapter.published ? 'chip-ok' : 'chip-mute'">
            {{ chapter.published ? '已发布' : '草稿' }}
          </span>
        </button>
        <p v-if="!chapters.length" class="empty-note">该课程还没有章节。</p>
      </div>
      <p v-if="sourceNote" class="hint">{{ sourceNote }}</p>
    </aside>

    <article class="card reader-panel">
      <div class="reader-head-row">
        <nav class="breadcrumb-line">课程 / {{ activeChapter?.title || '章节' }}</nav>
        <button
          class="btn btn-sm btn-ghost reader-focus-btn"
          type="button"
          @click="focusMode = !focusMode"
        >
          {{ focusMode ? '退出专注' : '专注模式' }}
        </button>
      </div>
      <h2 class="reader-title">{{ activeChapter?.title || '章节内容' }}</h2>
      <div class="reader-meta">
        <span>{{ activeChapter?.meta || '课程讲义' }}</span>
        <span>{{ chapters.length }} 个章节</span>
        <span>{{ activeChapter?.published ? '已发布' : '草稿' }}</span>
      </div>
      <!-- eslint-disable-next-line vue/no-v-html -- 章节正文经 utils/sanitize 的显式白名单（排除 style 属性），唯一入口见 sanitize.ts -->
      <div v-if="activeChapter?.html" class="reader-content" v-html="activeChapter.html"></div>
      <template v-else>
        <p v-if="activeChapter?.loading">章节正文加载中…</p>
        <p v-else>本章节暂无正文。</p>
      </template>
      <div class="reader-actions">
        <button class="btn btn-ghost" @click="step(-1)">上一节</button>
        <button class="btn btn-ghost" :disabled="!activeChapter" @click="openAi">问 AI 本章</button>
        <button
          class="btn btn-primary"
          :class="{ 'is-done': activeDone }"
          :disabled="!activeChapter || marking || activeDone"
          @click="markDone"
        >
          {{ activeDone ? '已完成' : marking ? '提交中…' : '标记完成' }}
        </button>
      </div>

      <!-- 课程资源：PRD §3.1「章节树、资源预览/下载」的学生侧落点。
           接口与教师端同一份（GET /resources/course/{id}），学生能下载的前提是已选课，
           未选课时后端返回 403 —— 这里如实提示，不假装资源不存在。 -->
      <section class="reader-resources" aria-label="本章学习内容">
        <header class="res-head">
          <h3>
            本章资料 <span class="chip chip-mute">{{ chapterResources.length }} 个</span>
          </h3>
          <button
            class="btn btn-sm btn-ghost"
            :disabled="resourceLoading"
            @click="refreshResources"
          >
            {{ resourceLoading ? '刷新中…' : '刷新' }}
          </button>
        </header>

        <div v-if="resourceError" class="callout danger" role="alert">
          <span>课程资源</span>
          <p>{{ resourceError }}</p>
          <button class="btn btn-sm" :disabled="resourceLoading" @click="loadResources">
            重试
          </button>
        </div>

        <ul v-else-if="chapterResources.length" class="res-list">
          <li v-for="row in chapterResources" :key="row.id">
            <button
              class="res-name res-link"
              type="button"
              :title="`预览 ${row.fileName || '未命名资源'}`"
              @click="openPreview(row)"
            >
              {{ row.fileName || '未命名资源' }}
            </button>
            <small class="res-meta">{{ formatUploadTime(row.uploadTime) }}</small>
            <span class="res-actions">
              <button class="text-btn" @click="openPreview(row)">预览</button>
              <button class="text-btn" :disabled="downloadingId === row.id" @click="download(row)">
                {{ downloadingId === row.id ? '下载中…' : '下载' }}
              </button>
            </span>
          </li>
        </ul>

        <p v-else-if="resourceLoading" class="empty-note">正在加载本章资料…</p>
        <p v-else class="empty-note">本章暂无资料。</p>

        <template v-if="courseLevelResources.length">
          <h4 class="res-subhead">课程资料（未归章节）</h4>
          <ul class="res-list">
            <li v-for="row in courseLevelResources" :key="`course-${row.id}`">
              <button class="res-name res-link" type="button" @click="openPreview(row)">
                {{ row.fileName || '未命名资源' }}
              </button>
              <small class="res-meta">{{ formatUploadTime(row.uploadTime) }}</small>
              <span class="res-actions">
                <button class="text-btn" @click="openPreview(row)">预览</button>
                <button class="text-btn" @click="download(row)">下载</button>
              </span>
            </li>
          </ul>
        </template>

        <header class="res-head res-head--sub">
          <h3>
            本章作业 <span class="chip chip-mute">{{ chapterTasks.length }} 项</span>
          </h3>
          <button class="btn btn-sm btn-ghost" @click="goTasks">全部作业</button>
        </header>
        <ul v-if="chapterTasks.length" class="res-list">
          <li v-for="task in chapterTasks" :key="`task-${task.id}`">
            <button class="res-name res-link" type="button" @click="goTasks">
              {{ task.title || '未命名作业' }}
            </button>
            <small class="res-meta">截止 {{ formatDue(task.dueDate) }}</small>
          </li>
        </ul>
        <p v-else class="empty-note">本章暂无作业。</p>
      </section>
    </article>

    <aside class="card toc-panel reader-side">
      <section class="reader-assoc">
        <h2>关联知识</h2>
        <p>资料 {{ chapterResources.length }} · 作业 {{ chapterTasks.length }}</p>
        <button class="btn btn-sm" type="button" @click="openGraph">查看本章图谱</button>
        <button class="btn btn-sm btn-ghost reader-assoc-second" type="button" @click="goTasks">
          查看本章作业
        </button>
      </section>
      <h2>本节目录</h2>
      <!-- F-4：目录项原本是无 href 语义的 javascript:void(0) 链接——键盘可达性与
           CSP 收紧两头都不成立，改为真 <button>（外观由本组件 scoped 样式承接，
           全局 .toc-panel a 规则不再匹配任何东西） -->
      <button
        v-for="chapter in chapters.slice(0, 8)"
        :key="chapter.id"
        type="button"
        class="toc-link"
        @click="selectChapter(chapter.id)"
      >
        {{ chapter.title }}
      </button>
    </aside>

    <ResourcePreviewDialog v-model:open="previewOpen" :resource="previewRow" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import chapterApi from '@/api/chapter'
import learningRecordApi from '@/api/learningRecord'
import resourceApi from '@/api/resource'
import knowledgeApi from '@/api/knowledge'
import { sanitizeHtml } from '@/utils/sanitize'
import { pickList, unwrap } from '@/utils/response'
import {
  descendantChapterIds,
  formatDue,
  resourcesInChapters,
  tasksInChapters,
  unboundResources,
  type LearningMap,
} from '@/utils/learningMap'
import { aiTutorLocation } from '@/utils/aiTutor'
import { useUi } from '../../../composables/ui'
import { downloadResourceFile } from '../../../utils'
import ResourcePreviewDialog from '../ResourcePreviewDialog.vue'

interface ChapterRow {
  id: number
  title: string
  meta: string
  published: boolean
  html: string
  loading: boolean
  depth: number
}

const props = defineProps<{ courseId: number }>()
const ui = useUi()
const router = useRouter()
const chapters = ref<ChapterRow[]>([])
const activeId = ref<number | null>(null)
const sourceNote = ref('')
const focusMode = ref(false)

function openGraph() {
  const chapter = activeChapter.value
  const target = learningMap.value?.chapters?.find(
    (item) => String(item.id) === String(chapter?.id),
  )
  const chapterNodeId = target?.knowledgeChapterIds?.[0]
  router.push(
    chapterNodeId
      ? `/student/courses/${props.courseId}/graph?chapter=${chapterNodeId}`
      : `/student/courses/${props.courseId}/graph`,
  )
}

function goTasks() {
  router.push(`/student/courses/${props.courseId}/tasks`)
}

/** 本章 → AI：带上章节上下文，回答可直接引用本章资料与作业。 */
function openAi() {
  const chapter = activeChapter.value
  if (!chapter) return
  router.push(
    aiTutorLocation('student', props.courseId, {
      chapterId: chapter.id,
      ask: `请讲解「${chapter.title}」的核心知识点，并给出一个例子。`,
    }),
  )
}

function refreshResources() {
  void loadResources()
  void loadLearningMap()
}

interface ResourceRow {
  id: number | string
  fileName?: string
  chapterId?: number | string | null
  uploadTime?: string | null
}

/** 预览/下载只需要 id 与文件名；章节聚合结果与课程资源列表都适配这一形态。 */
interface ResourceTarget {
  id: number | string
  fileName?: string
  fileType?: string
}

const resources = ref<ResourceRow[]>([])
const resourceLoading = ref(false)
const resourceError = ref('')
const downloadingId = ref<ResourceRow['id'] | null>(null)
const previewOpen = ref(false)
const previewRow = ref<ResourceTarget | null>(null)
const learningMap = ref<LearningMap | null>(null)

/** 本章（含子章节）资料；学习地图不可用时退回按 chapterId 过滤的旧口径。 */
const chapterResources = computed(() => {
  const chapter = activeChapter.value
  if (!chapter) return []
  const map = learningMap.value
  if (!map) {
    return resources.value.filter((row) => String(row.chapterId ?? '') === String(chapter.id))
  }
  const scope = descendantChapterIds(map.chapters ?? [], chapter.id)
  return resourcesInChapters(map, scope)
})

/** 课程级资料：未归章节的既有文件，放在本章资料下方，避免学生误以为资源丢失。 */
const courseLevelResources = computed(() => {
  const bound = new Set(chapterResources.value.map((row) => String(row.id)))
  const source = learningMap.value
    ? unboundResources(learningMap.value)
    : resources.value.filter((row) => row.chapterId == null)
  return source.filter((row) => !bound.has(String(row.id)))
})

const chapterTasks = computed(() => {
  const chapter = activeChapter.value
  const map = learningMap.value
  if (!chapter || !map) return []
  return tasksInChapters(map, descendantChapterIds(map.chapters ?? [], chapter.id))
})

/** 已完成章节：由 POST /learning-records 的成功回执与挂载时的读数共同维护 */
const doneChapterIds = ref(new Set<number>())
const marking = ref(false)

const activeChapter = computed(
  () => chapters.value.find((item) => item.id === activeId.value) || chapters.value[0],
)

const activeIndex = computed(() =>
  chapters.value.findIndex((item) => item.id === activeChapter.value?.id),
)

const activeDone = computed(() => doneChapterIds.value.has(activeChapter.value?.id ?? -1))

function flatten(rows: Array<Record<string, unknown>>, depth = 0): ChapterRow[] {
  const result: ChapterRow[] = []
  rows.forEach((row, index) => {
    const taskCount = Number(row.taskCount ?? 0)
    result.push({
      id: Number(row.id ?? `${depth}-${index}`),
      title: String(row.title ?? `第 ${index + 1} 章`),
      meta:
        depth > 0
          ? '子章节'
          : taskCount
            ? `${taskCount} 个任务点`
            : row.completionRate != null
              ? `完成度 ${row.completionRate}%`
              : '章节',
      published: row.isPublished !== false,
      html: row.content ? sanitizeHtml(String(row.content)) : '',
      loading: false,
      depth,
    })
    const children = row.children
    if (Array.isArray(children) && children.length) {
      result.push(...flatten(children as Array<Record<string, unknown>>, depth + 1))
    }
  })
  return result
}

async function ensureContent(chapter?: ChapterRow) {
  if (!chapter || chapter.html || chapter.loading) return
  chapter.loading = true
  try {
    const payload = unwrap(await chapterApi.getChapterById(chapter.id)) as Record<string, unknown>
    const content = payload?.content
    if (content) chapter.html = sanitizeHtml(String(content))
  } catch {
    ui.toast('章节正文加载失败，请稍后重试', 'danger')
  } finally {
    chapter.loading = false
  }
}

function selectChapter(id: number) {
  activeId.value = id
  ensureContent(chapters.value.find((item) => item.id === id))
}

function step(delta: number) {
  const next = chapters.value[activeIndex.value + delta]
  if (next) selectChapter(next.id)
}

function markDone() {
  const chapter = activeChapter.value
  if (!chapter || marking.value || doneChapterIds.value.has(chapter.id)) return
  const chapterId = chapter.id
  marking.value = true
  // 与旧端 useStudentCourseDetail#markChapterComplete 同口径：章节级 COMPLETE 记录，
  // 字段仅 courseId / chapterId / actionType / duration，不臆造 progress
  learningRecordApi
    .createLearningRecord({
      courseId: props.courseId,
      chapterId,
      actionType: 'COMPLETE',
      duration: 0,
    })
    .then(() => {
      doneChapterIds.value = new Set(doneChapterIds.value).add(chapterId)
      ui.toast('本章已标记完成', 'ok')
    })
    .catch(() => {
      ui.toast('标记完成失败，请稍后重试', 'danger')
    })
    .finally(() => {
      marking.value = false
    })
}

/**
 * 已完成章节的读数：GET /learning-records 返回当前用户全部学习记录，
 * 章节完成态是本课程下 actionType=COMPLETE 的 chapterId 集合。
 * 读数失败只影响「已完成」标记，不影响阅读正文与提交，故静默降级。
 */
async function loadCompletedChapters() {
  try {
    const payload = unwrap(await learningRecordApi.getMyLearningRecords())
    const done = new Set(doneChapterIds.value)
    pickList<Record<string, unknown>>(payload).forEach((row) => {
      if (String(row.actionType ?? '').toUpperCase() !== 'COMPLETE') return
      if (Number(row.courseId) !== props.courseId) return
      const chapterId = Number(row.chapterId)
      if (Number.isFinite(chapterId) && chapterId > 0) done.add(chapterId)
    })
    doneChapterIds.value = done
  } catch {
    // 读数不可达时保持「未完成」态：按钮仍可提交，不冒充已完成
  }
}

/**
 * 课程资源读数：与教师端同一端点（GET /resources/course/{id}）。
 * 空数组＝确实没有资源；非数组＝响应形状变了，按失败态呈现，不把"读不到"画成"没有"。
 */
async function loadResources() {
  if (!props.courseId) return
  resourceLoading.value = true
  resourceError.value = ''
  try {
    const body = unwrap(await resourceApi.getResourceList(props.courseId))
    if (!Array.isArray(body)) throw new Error('资源列表响应格式无效')
    resources.value = body as ResourceRow[]
  } catch (error) {
    resources.value = []
    resourceError.value = '课程资源加载失败，请稍后重试'
    ui.toast('课程资源加载失败', 'danger')
    void error
  } finally {
    resourceLoading.value = false
  }
}

/** 学习地图给「本章资料/本章作业/本章图谱」提供统一归属；失败时退回课程级列表。 */
async function loadLearningMap() {
  if (!props.courseId) return
  try {
    learningMap.value = (unwrap(await knowledgeApi.getLearningMap(props.courseId)) ||
      null) as LearningMap | null
  } catch {
    learningMap.value = null
  }
}

function formatUploadTime(value?: string | null): string {
  if (!value) return '上传时间未知'
  return String(value).replace('T', ' ').slice(0, 16)
}

function openPreview(row: ResourceTarget) {
  previewRow.value = row
  previewOpen.value = true
}

async function download(row: ResourceTarget) {
  if (downloadingId.value === row.id) return
  downloadingId.value = row.id
  try {
    await downloadResourceFile(row.id, row.fileName)
  } catch {
    ui.toast('资源下载失败（可能未选该课或文件已移除），请稍后重试', 'danger')
  } finally {
    downloadingId.value = null
  }
}

onMounted(async () => {
  void loadCompletedChapters()
  void loadResources()
  void loadLearningMap()
  try {
    const payload = unwrap(await chapterApi.getChapters(props.courseId))
    chapters.value = flatten(pickList(payload) as Array<Record<string, unknown>>)
    activeId.value = chapters.value[0]?.id ?? null
    await ensureContent(chapters.value[0])
  } catch {
    chapters.value = []
    sourceNote.value = '章节接口不可达：请刷新重试；多次失败请确认课程是否仍对本人开放。'
  }
})
</script>

<style scoped>
.reader-head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.reader-focus-btn {
  flex: 0 0 auto;
}
.reader-assoc {
  padding-bottom: 16px;
  margin-bottom: 16px;
  border-bottom: 1px solid var(--line);
}
.reader-assoc p {
  margin: 8px 0 10px;
  color: var(--ink-3);
  font-size: 12px;
  line-height: 1.7;
}
.reader-assoc .btn {
  width: 100%;
}
.reader-assoc-second {
  margin-top: 8px;
}
.res-head--sub {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid var(--line);
}
.res-subhead {
  margin: 14px 0 6px;
  color: var(--ink-3);
  font-size: 12px;
  font-weight: 600;
}
@media (min-width: 981px) {
  .reader-layout.is-focus {
    grid-template-columns: minmax(0, 1fr);
    width: 100%;
    max-width: 960px;
    margin: 0 auto;
  }
  .reader-layout.is-focus > .chapter-rail,
  .reader-layout.is-focus > .reader-side {
    display: none;
  }
}
.empty-note {
  margin: 12px 0;
  font-size: 12px;
  color: var(--ink-3);
}
.reader-content {
  font-size: 14px;
  line-height: 1.9;
  color: var(--ink-2);
}
.reader-actions .btn:disabled {
  cursor: default;
  opacity: 0.7;
  transform: none;
}
.reader-actions .btn.is-done {
  background: var(--ok-soft);
  border-color: transparent;
  color: var(--ok);
}
.res-link {
  border: 0;
  padding: 0;
  background: none;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
}
.res-link:hover,
.res-link:focus-visible {
  color: var(--accent);
  text-decoration: underline;
}
.res-actions {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-left: 6px;
}
.chapter-item.is-child {
  padding-left: 20px;
}
/* F-4：目录项由 <a href="javascript:void(0)"> 改为 <button>，
   外观逐条承接 record.css 里 body[data-app="ui"] .toc-panel a 那组规则
   （display:block / padding:6px 0 / 下边框 / 9.5px / --ink-2），
   并补上按钮 UA 默认样式的复位（浏览器不继承字体、自带边框与底色）。
   全局规则此后匹配不到任何元素，视觉结果与改前一致。 */
.toc-panel .toc-link {
  display: block;
  width: 100%;
  padding: 6px 0;
  border: 0;
  border-bottom: 1px solid var(--line);
  background: none;
  font-family: inherit;
  font-size: 12px;
  line-height: inherit;
  color: var(--ink-2);
  text-align: left;
  cursor: pointer;
}
.toc-panel .toc-link:hover {
  color: var(--accent);
}
.toc-panel .toc-link:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 1px;
}
</style>
