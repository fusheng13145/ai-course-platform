<template>
  <div ref="pageRoot" class="learn-page">
    <!-- 本页挂在 Shell 之外：主题属性由 useRoot 挂载，提示条与确认弹层各带一份 -->
    <Toasts />
    <ConfirmHost />
    <header class="learn-topbar">
      <div class="learn-topbar-left">
        <button class="learn-back" type="button" aria-label="返回课程" @click="backToCourse">
          <Icon name="chevron" />
          <span>返回课程</span>
        </button>
        <span class="learn-topbar-divider" aria-hidden="true"></span>
        <h1 class="learn-title">{{ payload?.chapter.title || '章节详情' }}</h1>
      </div>
      <div class="learn-topbar-right">
        <div class="learn-progress">
          <span class="learn-progress-text">已完成任务点 {{ doneCount }}/{{ taskTotal }}</span>
          <div
            class="learn-progress-bar"
            role="progressbar"
            aria-label="本章任务点完成度"
            aria-valuemin="0"
            aria-valuemax="100"
            :aria-valuenow="chapterPercent"
          >
            <i :style="{ width: `${chapterPercent}%` }"></i>
          </div>
        </div>
        <span class="learn-topbar-divider" aria-hidden="true"></span>
        <button class="btn btn-sm learn-ask" type="button" @click="askAi">
          <Icon name="sparkle" />
          问 AI
        </button>
      </div>
    </header>

    <div v-if="error" class="callout danger learn-state" role="alert">
      <span>{{ error }}</span>
      <button class="btn btn-sm" type="button" @click="load">重试</button>
    </div>
    <div v-else-if="!payload" class="learn-state learn-state-loading">
      <SkeletonBlock
        label="章节加载中"
        :lines="4"
        :height="14"
        :gap="12"
        :widths="['92%', '84%', '70%', '56%']"
      />
      <p>章节加载中…</p>
    </div>

    <div v-else class="learn-layout">
      <!--
        超星式三栏：左=章节目录（常驻），中=任务点正文，右=互动（讨论/笔记/标注）。
        目录此前是右栏的第一个页签，与互动挤在 320px 里，导致两者都放不下；
        现在目录独立成左栏，互动独占右栏。
      -->
      <aside class="learn-toc" :class="{ 'is-open': tocOpen }" aria-label="章节导航">
        <header class="learn-toc-head">
          <b>章节导航</b>
          <button
            class="learn-toc-close"
            type="button"
            aria-label="收起目录"
            @click="tocOpen = false"
          >
            <Icon name="x" />
          </button>
        </header>
        <div class="learn-toc-body">
          <LearnTocPanel
            :items="payload.items"
            :chapters="outlineChapters"
            :current-chapter-id="chapterId"
            :active-item-id="activeItemId"
            :keyword="tocKeyword"
            @update:keyword="tocKeyword = $event"
            @jump="jumpTo"
            @go-chapter="goChapter"
          />
        </div>
      </aside>

      <main class="learn-main">
        <article
          v-for="(item, index) in payload.items"
          :key="`${item.id}-${index}`"
          class="learn-block"
          :class="{ 'is-active': activeItemId === item.id }"
          :data-item-id="item.id"
        >
          <header class="learn-block-head">
            <span class="learn-block-index">{{ index + 1 }}</span>
            <Icon :name="ITEM_TYPE_ICON[item.itemType] || 'file'" cls="learn-block-icon" />
            <h2>{{ item.title }}</h2>
            <span
              v-if="item.isTaskPoint"
              class="chip"
              :class="item.completed ? 'chip-ok' : 'chip-mute'"
            >
              {{ item.completed ? '任务点已完成' : '任务点未完成' }}
            </span>
          </header>

          <template v-if="item.itemType === 'PAGE'">
            <div
              :data-item-id="item.id"
              class="learn-content"
              @mouseup="onSelect($event, item)"
              @click="onContentClick($event)"
            >
              <!-- eslint-disable-next-line vue/no-v-html -- 图文正文经 utils/sanitize 唯一入口净化（Reader 档位，剥离 style 与可交互标签），见 sanitize.ts -->
              <div class="learn-html" v-html="sanitized(item.content)"></div>
            </div>
            <footer class="learn-block-foot">
              <button
                v-if="canLearn"
                class="text-btn learn-note-btn"
                type="button"
                @click="startNote(item)"
              >
                <Icon name="plus" />
                写笔记
              </button>
            </footer>
          </template>

          <div v-else-if="item.itemType === 'VIDEO'" class="learn-media">
            <video
              v-if="isVideoItem(item) && item.resourceId"
              class="learn-video"
              :src="resourcePreviewUrl(item.resourceId)"
              controls
              preload="metadata"
              @loadedmetadata="resumeVideo(item, $event)"
              @timeupdate="onTimeUpdate(item, $event)"
              @ended="onVideoEnded(item, $event)"
            ></video>
            <p v-else class="learn-missing">视频资料已被移除或格式不支持播放</p>
          </div>

          <template v-else-if="item.itemType === 'DOCUMENT'">
            <p v-if="!item.resourceId" class="learn-missing">文档资料已被移除</p>
            <ResourceEmbed
              v-else
              :resource="{
                id: item.resourceId,
                fileName: item.fileName || undefined,
                fileType: item.fileType || undefined,
              }"
              :active="activeItemId === item.id"
            />
          </template>

          <ChapterQuizBlock
            v-else-if="item.itemType === 'QUIZ'"
            :course-id="courseId"
            :item="item"
            :role="roleKey"
            @submitted="refreshStates"
          />

          <div v-else-if="item.itemType === 'ASSIGNMENT'" class="learn-assignment">
            <div class="learn-assignment-meta">
              <span>{{ item.taskTitle || '作业' }}</span>
              <span v-if="item.dueDate">截止 {{ fmt(item.dueDate) }}</span>
              <span v-if="item.submitted">已提交</span>
              <span v-else-if="!item.taskPublished">作业暂未发布</span>
              <span v-else>未提交</span>
              <b v-if="item.submissionScore != null">{{ item.submissionScore }} 分</b>
            </div>
            <a
              v-if="canLearn && item.taskPublished && item.taskId"
              class="btn btn-sm btn-primary"
              :href="`/assignment/${item.taskId}`"
              target="_blank"
              rel="noopener noreferrer"
            >
              {{ item.submitted ? '查看 / 重做' : '去完成' }}
            </a>
          </div>

          <p v-else class="learn-missing">暂不支持的任务点类型</p>
        </article>

        <p v-if="!payload.items.length" class="learn-state">
          <b>本章暂无学习内容</b>
        </p>

        <nav class="learn-pager" aria-label="章节翻页">
          <button
            class="btn btn-ghost"
            type="button"
            :disabled="!payload.prevChapterId || isChapterLocked(payload.prevChapterId)"
            @click="goChapter(payload.prevChapterId)"
          >
            上一节
          </button>
          <button
            class="btn"
            type="button"
            :disabled="!payload.nextChapterId || isChapterLocked(payload.nextChapterId)"
            @click="goChapter(payload.nextChapterId)"
          >
            下一节
          </button>
        </nav>
      </main>

      <aside class="learn-rail" :class="{ 'is-open': railOpen }" aria-label="章节学习侧栏">
        <!-- 抽屉标题条：桌面端右栏常驻不需要标题，≤980 收成底部抽屉时才出现，
             给「关闭」一个明确落点，不再只靠浮动按钮的文案猜状态 -->
        <header class="learn-rail-head">
          <b>互动</b>
          <button
            class="learn-rail-close"
            type="button"
            aria-label="收起侧栏"
            @click="railOpen = false"
          >
            <Icon name="x" />
          </button>
        </header>
        <div class="learn-rail-tabs" role="tablist" aria-label="学习互动">
          <button
            v-for="tab in railTabs"
            :key="tab.id"
            type="button"
            role="tab"
            :aria-selected="railTab === tab.id"
            :class="{ 'is-active': railTab === tab.id }"
            @click="railTab = tab.id"
          >
            {{ tab.label }}<em v-if="tab.count">{{ tab.count }}</em>
          </button>
        </div>

        <div class="learn-rail-body">
          <DiscussionTab
            v-if="railTab === 'discussion'"
            compact
            :course-id="courseId"
            :chapter-id="chapterId"
            :role="roleKey"
          />

          <template v-else-if="railTab === 'notes'">
            <form class="learn-note-form" @submit.prevent="saveNote">
              <input
                v-model="noteForm.title"
                class="input"
                type="text"
                maxlength="100"
                placeholder="笔记标题（选填）"
                aria-label="笔记标题"
              />
              <textarea
                v-model="noteForm.content"
                class="input learn-note-input"
                rows="4"
                maxlength="5000"
                placeholder="写下笔记…"
                aria-label="笔记内容"
              ></textarea>
              <p v-if="noteError" class="form-error" role="alert">{{ noteError }}</p>
              <div class="learn-note-actions">
                <button
                  v-if="noteForm.id"
                  class="btn btn-sm btn-ghost"
                  type="button"
                  @click="resetNoteForm"
                >
                  取消
                </button>
                <button class="btn btn-sm btn-primary" type="submit" :disabled="noteSaving">
                  {{ noteSaving ? '保存中…' : noteForm.id ? '保存修改' : '保存笔记' }}
                </button>
              </div>
            </form>
            <p v-if="notesError" class="form-error" role="alert">
              {{ notesError }}
              <button class="text-btn" type="button" @click="loadNotes">重试</button>
            </p>
            <p v-else-if="!notes.length" class="learn-rail-empty"><b>还没有笔记</b></p>
            <ul v-else class="learn-note-list">
              <li v-for="note in notes" :key="note.id" class="learn-note">
                <div class="learn-note-head">
                  <b>{{ note.title || '未命名笔记' }}</b>
                  <span>{{ fmt(note.createdAt) }}</span>
                </div>
                <p class="learn-note-body">{{ note.content }}</p>
                <div class="learn-note-foot">
                  <button class="text-btn" type="button" @click="editNote(note)">编辑</button>
                  <button class="text-btn" type="button" @click="toggleFavorite(note)">
                    {{ note.favorite ? '取消收藏' : '收藏' }}
                  </button>
                  <button class="text-btn danger" type="button" @click="removeNote(note)">
                    删除
                  </button>
                </div>
              </li>
            </ul>
          </template>

          <template v-else>
            <p v-if="marksError" class="form-error" role="alert">
              {{ marksError }}
              <button class="text-btn" type="button" @click="loadAnnotations">重试</button>
            </p>
            <p v-else-if="!annotations.length" class="learn-rail-empty">
              <b>还没有标注</b>
            </p>
            <ul v-else class="learn-mark-list">
              <li
                v-for="mark in annotations"
                :key="mark.id"
                class="learn-mark"
                :class="{ 'is-focus': focusMarkId === mark.id }"
                :style="{ '--mark': markColor(mark.color) }"
              >
                <button class="learn-mark-quote" type="button" @click="locateMark(mark)">
                  {{ mark.quote }}
                </button>
                <p v-if="mark.note" class="learn-mark-note">{{ mark.note }}</p>
                <div class="learn-note-foot">
                  <span>{{ fmt(mark.createdAt) }}</span>
                  <button
                    v-if="canLearn"
                    class="text-btn danger"
                    type="button"
                    @click="removeMark(mark)"
                  >
                    删除
                  </button>
                </div>
              </li>
            </ul>
          </template>
        </div>
      </aside>
    </div>

    <div
      v-if="selection.visible"
      class="learn-annot-bar"
      :style="{ top: `${selection.top}px`, left: `${selection.left}px` }"
      role="toolbar"
      aria-label="标注工具条"
      @mousedown.prevent
    >
      <button
        v-for="color in ANNOTATION_COLORS"
        :key="color.value"
        type="button"
        class="learn-annot-swatch"
        :style="{ '--mark': markColor(color.value) }"
        :aria-label="`${color.label}标注`"
        :title="color.label"
        @click="annotate(color.value, '')"
      ></button>
      <button type="button" class="text-btn" @click="openAnnotationNote">写批注</button>
    </div>

    <Modal v-model:open="annotationModal" title="写批注" width="460px">
      <p class="learn-annot-quote">{{ pendingSelection?.quote }}</p>
      <div class="learn-annot-palette" role="radiogroup" aria-label="标注颜色">
        <button
          v-for="color in ANNOTATION_COLORS"
          :key="color.value"
          type="button"
          class="learn-annot-swatch"
          :class="{ 'is-active': annotationColor === color.value }"
          :style="{ '--mark': markColor(color.value) }"
          role="radio"
          :aria-checked="annotationColor === color.value"
          :aria-label="color.label"
          :title="color.label"
          @click="annotationColor = color.value"
        ></button>
      </div>
      <textarea
        v-model="annotationNote"
        class="input learn-note-input"
        rows="4"
        maxlength="1000"
        placeholder="写下你的批注…"
        aria-label="批注内容"
      ></textarea>
      <p v-if="annotationError" class="form-error" role="alert">{{ annotationError }}</p>
      <template #footer>
        <button class="btn btn-ghost" type="button" @click="annotationModal = false">取消</button>
        <button
          class="btn btn-primary"
          type="button"
          :disabled="annotationSaving"
          @click="annotate(annotationColor, annotationNote)"
        >
          {{ annotationSaving ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <!-- 遮罩：点空白关闭抽屉，并把背景从「还能点」变成「明确被遮挡」 -->
    <div v-if="railOpen" class="learn-rail-scrim" @click="railOpen = false"></div>
    <!-- 目录抽屉遮罩（窄屏才出现）：目录在宽屏是常驻左栏，窄屏收成左侧抽屉 -->
    <div v-if="tocOpen" class="learn-toc-scrim" @click="tocOpen = false"></div>
    <div class="learn-floaters" :class="{ 'is-locked': railOpen || tocOpen }">
      <button
        class="learn-float-btn learn-toc-toggle"
        :class="{ 'is-open': tocOpen }"
        type="button"
        :aria-expanded="tocOpen"
        :aria-label="tocOpen ? '收起目录' : '打开目录'"
        @click="tocOpen = !tocOpen"
      >
        <Icon :name="tocOpen ? 'x' : 'menu'" />
        {{ tocOpen ? '收起' : '目录' }}
      </button>
      <button
        class="learn-float-btn learn-rail-toggle"
        :class="{ 'is-open': railOpen }"
        type="button"
        :aria-expanded="railOpen"
        :aria-label="railOpen ? '收起互动栏' : '打开互动栏'"
        @click="railOpen = !railOpen"
      >
        <Icon :name="railOpen ? 'x' : 'message'" />
        {{ railOpen ? '收起' : '互动' }}
      </button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Modal from '../../../design/components/Modal.vue'
import Toasts from '../../../design/components/Toasts.vue'
import ConfirmHost from '../../../design/components/ConfirmHost.vue'
import Icon from '../../../design/components/Icon.vue'
import SkeletonBlock from '../../../design/components/SkeletonBlock.vue'
import chapterApi, { type ChapterItemProgressPayload } from '@/features/course/api/chapter'
import noteApi from '@/features/learning/api/note'
import { useUi } from '../../../design/composables/ui'
import { confirmWith } from '../../../design/composables/confirm'
import { useRoot } from '../../../design/composables/useRoot'
import { useMediaQuery } from '../../../design/composables/useMediaQuery'
import { sanitizeHtml } from '@/shared/utils/sanitize'
import { unwrap } from '@/shared/utils/response'
import { aiTutorLocation } from '@/shared/utils/aiTutor'
import {
  chapterLearnPath,
  isVideoItem,
  ITEM_TYPE_ICON,
  normalizeChapterItems,
  normalizeOutline,
  numberChapters,
  resourcePreviewUrl,
  type ChapterItemsPayload,
  type OutlineChapter,
  type OutlineItem,
} from '@/shared/utils/chapterOutline'
import {
  ANNOTATION_COLORS,
  applyAnnotationMarks,
  clearAnnotationMarks,
  selectionContext,
  type QuoteAnchor,
} from '@/features/learning/utils/textQuote'
import ChapterQuizBlock from './ChapterQuizBlock.vue'
import ResourceEmbed from './ResourceEmbed.vue'
import DiscussionTab from '../../course/views/tabs/DiscussionTab.vue'
import LearnTocPanel from './LearnTocPanel.vue'

/**
 * 沉浸式章节学习页（学习通式「章节详情」）：深色顶栏 + 任务点正文流 + 右栏（目录 / 讨论 / 笔记 / 标注）。
 * 完成判定全在服务端：图文 / 文档按可见停留时长发心跳，视频按播放进度发心跳，测验与作业以提交为准。
 */
const HEARTBEAT_MS = 15000

const route = useRoute()
const router = useRouter()
const { role, toast } = useUi()
const theme = ref<'light' | 'dark'>(localStorage.getItem('theme') === 'dark' ? 'dark' : 'light')
useRoot(theme, 'learn')

const courseId = computed(() => Number(route.params.courseId) || 0)
const chapterId = computed(() => Number(route.params.chapterId) || 0)
const routeItemId = computed(() => {
  const raw = route.params.itemId
  return raw == null || raw === '' ? null : Number(raw)
})
const roleKey = computed(() => role.value || 'student')
/** 只有学生能产生学习数据；教师 / 管理员进来看的是同一页的预览。 */
const canLearn = computed(() => roleKey.value === 'student')

/** 页面根节点：任务点块只在自身根内查找，避免全局查询捞到别的实例或页面残留节点。 */
const pageRoot = ref<HTMLElement | null>(null)
const payload = ref<ChapterItemsPayload | null>(null)
const error = ref('')
const activeItemId = ref<number | null>(null)

const outlineChapters = ref<Array<OutlineChapter & { number: string }>>([])
const railOpen = ref(false)
/** 目录抽屉（窄屏 / 中屏时目录是抽屉形态，宽屏是常驻左栏） */
const tocOpen = ref(false)
/** 右栏只剩互动：目录已独立成左栏，这里不再有 'toc' */
const railTab = ref<'discussion' | 'notes' | 'marks'>('discussion')
const tocKeyword = ref('')
/** 宽屏（>980px）互动栏是常驻右栏，只有窄屏才是抽屉 */
const isNarrow = useMediaQuery('(max-width: 980px)')

const doneCount = computed(
  () => payload.value?.items.filter((item) => item.isTaskPoint && item.completed).length || 0,
)
const taskTotal = computed(
  () => payload.value?.items.filter((item) => item.isTaskPoint).length || 0,
)
const chapterPercent = computed(() =>
  taskTotal.value ? Math.round((doneCount.value * 100) / taskTotal.value) : 0,
)

const notes = ref<Array<Record<string, unknown> & { id: number; favorite: boolean }>>([])
const notesError = ref('')
const noteError = ref('')
const noteSaving = ref(false)
const noteForm = ref({
  id: null as number | null,
  itemId: null as number | null,
  title: '',
  content: '',
})

interface AnnotationRow extends QuoteAnchor {
  id: number
  itemId: number
  note: string | null
  color: string
  createdAt?: string | null
}
const annotations = ref<AnnotationRow[]>([])
const marksError = ref('')
const focusMarkId = ref<number | null>(null)

const selection = ref({ visible: false, top: 0, left: 0 })
let pendingSelection: (QuoteAnchor & { itemId: number }) | null = null
const annotationModal = ref(false)
const annotationNote = ref('')
const annotationColor = ref('yellow')
const annotationError = ref('')
const annotationSaving = ref(false)

const railTabs = computed(() =>
  [
    { id: 'discussion' as const, label: '讨论', count: 0 },
    { id: 'notes' as const, label: '笔记', count: notes.value.length },
    { id: 'marks' as const, label: '标注', count: annotations.value.length },
    // 笔记与标注是学生本人的学习数据：教师 / 管理员进来看预览时没有这两栏
  ].filter((tab) => canLearn.value || tab.id === 'discussion'),
)

function sanitized(html: string): string {
  return sanitizeHtml(html || '')
}

function fmt(value?: unknown): string {
  if (!value) return ''
  const text = String(value).replace('T', ' ')
  return text.length > 16 ? text.slice(0, 16) : text
}

/**
 * 任务点正文容器：按 itemId 从页面根内取。
 * 不手工维护 DOM 节点表——函数式 ref 每次重渲染都会换新函数、旧 ref 被置空，
 * 那张表会被清空，划线标注在真实浏览器里同样会失效。
 */
function contentEl(itemId: number): HTMLElement | null {
  const root = pageRoot.value
  if (!root) return null
  return root.querySelector<HTMLElement>(`.learn-content[data-item-id="${itemId}"]`)
}

// ---------------------------------------------------------------- 加载

async function load() {
  if (!chapterId.value) return
  error.value = ''
  try {
    payload.value = normalizeChapterItems(unwrap(await chapterApi.getChapterItems(chapterId.value)))
    await nextTick()
    observeBlocks()
    void loadOutline()
    if (canLearn.value) {
      void loadNotes()
      void loadAnnotations()
    }
    if (routeItemId.value) await jumpToId(routeItemId.value)
  } catch (raw) {
    payload.value = null
    const status = (raw as { response?: { status?: number } })?.response?.status
    error.value = status === 403 ? '你尚未加入该课程，或本章尚未发布' : '章节加载失败，请稍后重试'
  }
}

async function loadOutline() {
  try {
    // 学生大纲带本人完成态；教师 / 管理员调学生端点会被拒（/student 仅学生可入），改读教师大纲
    const body = canLearn.value
      ? await chapterApi.getStudentOutline(courseId.value)
      : await chapterApi.getTeacherOutline(courseId.value)
    const outline = normalizeOutline(unwrap(body))
    const numbers = numberChapters(outline.chapters)
    outlineChapters.value = outline.chapters.map((chapter) => ({
      ...chapter,
      number: numbers.get(chapter.id) || '',
    }))
  } catch {
    outlineChapters.value = []
  }
}

/** 测验提交后只刷新状态，不改变滚动位置。 */
async function refreshStates() {
  const scrollY = window.scrollY
  try {
    payload.value = normalizeChapterItems(unwrap(await chapterApi.getChapterItems(chapterId.value)))
    await nextTick()
    observeBlocks()
    window.scrollTo({ top: scrollY })
  } catch {
    // 状态刷新失败不影响已显示的正文
  }
}

// ---------------------------------------------------------------- 当前任务点（停留计时依据）

let observer: IntersectionObserver | null = null
/** 各任务点块当前的可见比例。回调只带回「刚跨过阈值」的块，要自己记全量才比得出谁最可见。 */
const blockRatios = new Map<Element, number>()

function observeBlocks() {
  observer?.disconnect()
  blockRatios.clear()
  const root = pageRoot.value
  const blocks = root ? Array.from(root.querySelectorAll<HTMLElement>('.learn-block')) : []
  if (!blocks.length) {
    activeItemId.value = null
    return
  }
  activeItemId.value = Number(blocks[0].dataset.itemId)
  if (typeof IntersectionObserver === 'undefined') return
  observer = new IntersectionObserver(
    (entries) => {
      entries.forEach((entry) =>
        blockRatios.set(entry.target, entry.isIntersecting ? entry.intersectionRatio : 0),
      )
      let top: Element | undefined
      blockRatios.forEach((ratio, el) => {
        if (ratio > 0 && (!top || ratio > (blockRatios.get(top) ?? 0))) top = el
      })
      // 全部滚出视口时保持上一次的当前任务点
      if (top instanceof HTMLElement && top.dataset.itemId) {
        activeItemId.value = Number(top.dataset.itemId)
      }
    },
    { threshold: [0.15, 0.4, 0.7, 1] },
  )
  blocks.forEach((block) => observer?.observe(block))
}

// ---------------------------------------------------------------- 停留心跳（图文 / 文档）

let heartbeat: ReturnType<typeof setInterval> | null = null
let visibleSince = Date.now()
let visibleMillis = 0

function onVisibilityChange() {
  const now = Date.now()
  if (document.visibilityState === 'visible') {
    visibleSince = now
  } else {
    visibleMillis += now - visibleSince
  }
}

async function tick() {
  if (document.visibilityState !== 'visible') return
  const now = Date.now()
  visibleMillis += now - visibleSince
  visibleSince = now
  const seconds = Math.min(Math.round(visibleMillis / 1000), HEARTBEAT_MS / 1000)
  visibleMillis = 0
  if (seconds < 5) return
  const item = payload.value?.items.find((row) => row.id === activeItemId.value)
  if (!item || (item.itemType !== 'PAGE' && item.itemType !== 'DOCUMENT')) return
  await report(item, { dwellSeconds: seconds })
}

// ---------------------------------------------------------------- 进度上报

async function report(item: OutlineItem, body: ChapterItemProgressPayload) {
  if (!canLearn.value) return
  try {
    const state = unwrap(
      await chapterApi.reportItemProgress(courseId.value, item.id, body),
    ) as Record<string, unknown>
    if (!payload.value) return
    const target = payload.value.items.find((row) => row.id === item.id)
    if (!target) return
    target.completed = state.completed === true
    target.dwellSeconds = Number(state.dwellSeconds ?? target.dwellSeconds)
    target.watchedSeconds = Number(state.watchedSeconds ?? target.watchedSeconds)
    target.lastPosition = Number(state.lastPosition ?? target.lastPosition)
    target.totalDuration = Number(state.totalDuration ?? target.totalDuration)
  } catch {
    // 心跳失败不提示：下一次心跳会补上，服务端只认真实经过的时间
  }
}

// ---------------------------------------------------------------- 视频

function resumeVideo(item: OutlineItem, event: Event) {
  const video = event.target as HTMLVideoElement
  if (canLearn.value && item.lastPosition > 0 && Number.isFinite(video.duration)) {
    video.currentTime = Math.min(item.lastPosition, Math.max(0, video.duration - 2))
  }
}

let lastVideoReport = 0

function onTimeUpdate(item: OutlineItem, event: Event) {
  const video = event.target as HTMLVideoElement
  const now = Date.now()
  if (now - lastVideoReport < HEARTBEAT_MS) return
  lastVideoReport = now
  void report(item, {
    position: Math.round(video.currentTime),
    totalDuration: Number.isFinite(video.duration) ? Math.round(video.duration) : 0,
    playbackSpeed: video.playbackRate,
    ended: false,
  })
}

function onVideoEnded(item: OutlineItem, event: Event) {
  const video = event.target as HTMLVideoElement
  void report(item, {
    position: Math.round(video.currentTime),
    totalDuration: Number.isFinite(video.duration) ? Math.round(video.duration) : 0,
    playbackSpeed: video.playbackRate,
    ended: true,
  })
}

// ---------------------------------------------------------------- 笔记

function normalizeNote(raw: Record<string, unknown>) {
  return {
    ...raw,
    id: Number(raw.id),
    favorite: Number(raw.isFavorite) === 1 || raw.favorite === true,
  }
}

async function loadNotes() {
  notesError.value = ''
  try {
    const body = unwrap(
      await noteApi.getNotes({ courseId: courseId.value, chapterId: chapterId.value }),
    )
    const rows = Array.isArray(body) ? body : ((body as Record<string, unknown>)?.records ?? [])
    notes.value = (Array.isArray(rows) ? rows : []).map((row) =>
      normalizeNote(row as Record<string, unknown>),
    )
  } catch {
    notesError.value = '笔记加载失败'
  }
}

function startNote(item: OutlineItem) {
  railTab.value = 'notes'
  // 宽屏互动栏常驻右侧，开抽屉无意义；窄屏才需要把它拉出来
  if (isNarrow.value) railOpen.value = true
  resetNoteForm()
  noteForm.value.itemId = item.id
}

function resetNoteForm() {
  noteForm.value = { id: null, itemId: null, title: '', content: '' }
  noteError.value = ''
}

function editNote(note: Record<string, unknown>) {
  noteForm.value = {
    id: Number(note.id),
    itemId: Number(note.itemId) || null,
    title: String(note.title || ''),
    content: String(note.content || ''),
  }
}

async function saveNote() {
  const content = noteForm.value.content.trim()
  if (!content) {
    noteError.value = '请填写笔记内容'
    return
  }
  noteSaving.value = true
  noteError.value = ''
  try {
    // itemId 为 null 表示章节级笔记：不带这个键（带上 null 在服务端也不会清空旧值）
    const body = {
      courseId: courseId.value,
      chapterId: chapterId.value,
      ...(noteForm.value.itemId != null ? { itemId: noteForm.value.itemId } : {}),
      title: noteForm.value.title.trim() || content.slice(0, 30),
      content,
    }
    const saved = unwrap(
      noteForm.value.id
        ? await noteApi.updateNote(noteForm.value.id, { ...body, id: noteForm.value.id })
        : await noteApi.createNote(body),
    ) as Record<string, unknown>
    const row = normalizeNote(saved || {})
    if (noteForm.value.id) {
      notes.value = notes.value.map((note) => (note.id === row.id ? row : note))
    } else {
      notes.value = [row, ...notes.value]
    }
    toast('笔记已保存', 'ok')
    resetNoteForm()
  } catch {
    noteError.value = '笔记保存失败，请稍后重试'
  } finally {
    noteSaving.value = false
  }
}

async function removeNote(note: { id: number }) {
  const ok = await confirmWith('删除后不可恢复。', '删除这条笔记？', {
    danger: true,
    confirmButtonText: '删除',
  })
  if (!ok) return
  try {
    await noteApi.deleteNote(note.id)
    notes.value = notes.value.filter((row) => row.id !== note.id)
  } catch {
    noteError.value = '笔记删除失败'
  }
}

async function toggleFavorite(note: Record<string, unknown> & { id: number; favorite: boolean }) {
  try {
    await noteApi.setNoteFavorite(note.id, !note.favorite)
    note.favorite = !note.favorite
  } catch {
    noteError.value = '操作失败'
  }
}

// ---------------------------------------------------------------- 标注

function markColor(color?: string | null): string {
  switch (color) {
    case 'green':
      return 'var(--ok-soft)'
    case 'blue':
      return 'var(--accent-soft)'
    case 'pink':
      return 'var(--accent-2-soft, var(--tone-2))'
    default:
      return 'var(--warn-soft)'
  }
}

function normalizeAnnotation(raw: Record<string, unknown>): AnnotationRow {
  return {
    id: Number(raw.id),
    itemId: Number(raw.itemId),
    quote: String(raw.quote || ''),
    prefix: (raw.prefix as string) ?? null,
    suffix: (raw.suffix as string) ?? null,
    note: (raw.note as string) ?? null,
    color: String(raw.color || 'yellow'),
    createdAt: (raw.createdAt as string) ?? null,
  }
}

async function loadAnnotations() {
  marksError.value = ''
  try {
    const body = unwrap(await chapterApi.listChapterAnnotations(courseId.value, chapterId.value))
    annotations.value = (Array.isArray(body) ? body : []).map((row) =>
      normalizeAnnotation(row as Record<string, unknown>),
    )
    await nextTick()
    paintMarks()
  } catch {
    marksError.value = '标注加载失败'
  }
}

/** 给所有图文块重画高亮；图文内容变化后也要调一次。 */
function paintMarks() {
  ;(payload.value?.items || []).forEach((item) => {
    const el = contentEl(item.id)
    if (!el) return
    clearAnnotationMarks(el)
    applyAnnotationMarks(
      el,
      annotations.value.filter((mark) => mark.itemId === item.id),
    )
  })
}

/**
 * 选区矩形：Range.getBoundingClientRect 在部分环境（jsdom、老浏览器）并不存在，
 * 直接调用会抛错并中断整个划线交互；这里做能力检测，逐级退回到选区首行矩形。
 */
function selectionRect(range: Range): { top: number; left: number; width: number } {
  const target = range as Range & {
    getBoundingClientRect?: () => DOMRect
    getClientRects?: () => DOMRectList
  }
  if (typeof target.getBoundingClientRect === 'function') {
    const rect = target.getBoundingClientRect()
    return { top: rect.top, left: rect.left, width: rect.width }
  }
  const rects = typeof target.getClientRects === 'function' ? target.getClientRects() : null
  const first = rects && rects.length ? rects[0] : null
  return { top: first?.top ?? 0, left: first?.left ?? 0, width: first?.width ?? 0 }
}

function onSelect(event: MouseEvent, item: OutlineItem) {
  if (!canLearn.value || event.button !== 0) return
  const el = contentEl(item.id)
  // 局部变量不能叫 selection：会遮蔽同名 ref，浮条位置就写不到响应式状态上
  const domSelection = window.getSelection()
  if (!el || !domSelection || domSelection.isCollapsed || domSelection.rangeCount === 0) {
    hideSelectionBar()
    return
  }
  const range = domSelection.getRangeAt(0)
  if (!el.contains(range.startContainer) || !el.contains(range.endContainer)) {
    hideSelectionBar()
    return
  }
  const context = selectionContext(el, range)
  if (!context.quote) {
    hideSelectionBar()
    return
  }
  pendingSelection = { itemId: item.id, ...context }
  const rect = selectionRect(range)
  const width = 200
  selection.value = {
    visible: true,
    top: Math.max(8, rect.top - 46),
    left: Math.min(
      Math.max(8, rect.left + rect.width / 2 - width / 2),
      window.innerWidth - width - 8,
    ),
  }
}

function hideSelectionBar() {
  selection.value = { ...selection.value, visible: false }
}

function onContentClick(event: MouseEvent) {
  const target = event.target as HTMLElement
  const mark = target.closest<HTMLElement>('mark.learn-annotation-mark')
  if (!mark?.dataset.annotationId) return
  focusMarkId.value = Number(mark.dataset.annotationId)
  railTab.value = 'marks'
  if (isNarrow.value) railOpen.value = true
}

function openAnnotationNote() {
  if (!pendingSelection) return
  annotationNote.value = ''
  annotationColor.value = 'yellow'
  annotationError.value = ''
  annotationModal.value = true
}

async function annotate(color: string, note: string) {
  if (!pendingSelection) return
  annotationSaving.value = true
  annotationError.value = ''
  try {
    const saved = normalizeAnnotation(
      unwrap(
        await chapterApi.addChapterAnnotation(courseId.value, pendingSelection.itemId, {
          quote: pendingSelection.quote,
          prefix: pendingSelection.prefix || undefined,
          suffix: pendingSelection.suffix || undefined,
          color,
          note: note.trim() || undefined,
        }),
      ) as Record<string, unknown>,
    )
    annotations.value = [...annotations.value, saved]
    toast('标注已保存', 'ok')
    paintMarks()
    annotationModal.value = false
    pendingSelection = null
    hideSelectionBar()
    window.getSelection()?.removeAllRanges()
  } catch {
    annotationError.value = '标注保存失败，请稍后重试'
  } finally {
    annotationSaving.value = false
  }
}

function locateMark(mark: AnnotationRow) {
  focusMarkId.value = mark.id
  const el = contentEl(mark.itemId)
  const node = el?.querySelector<HTMLElement>(`mark[data-annotation-id="${mark.id}"]`)
  node?.scrollIntoView({ behavior: 'smooth', block: 'center' })
}

async function removeMark(mark: AnnotationRow) {
  // 纯划线一点就能重划，不必打断；带批注的划掉就没了，先确认
  if (mark.note) {
    const ok = await confirmWith(
      '这条标注带有批注，删除后会一并清除且不可恢复。',
      '删除这条标注？',
      {
        danger: true,
        confirmButtonText: '删除',
      },
    )
    if (!ok) return
  }
  try {
    await chapterApi.deleteChapterAnnotation(courseId.value, mark.id)
    annotations.value = annotations.value.filter((row) => row.id !== mark.id)
    paintMarks()
  } catch {
    marksError.value = '标注删除失败'
  }
}

// ---------------------------------------------------------------- 跳转

function backToCourse() {
  void router.push(`/${roleKey.value}/courses/${courseId.value}/chapters`)
}

function isChapterLocked(id: number | null): boolean {
  if (!id) return false
  const walk = (rows: OutlineChapter[]): boolean =>
    rows.some((chapter) => (chapter.id === id ? chapter.locked : walk(chapter.children)))
  return walk(outlineChapters.value as OutlineChapter[])
}

function goChapter(id: number | null) {
  if (id && !isChapterLocked(id)) void router.push(chapterLearnPath(courseId.value, id))
}

async function jumpToId(id: number | null) {
  if (!id) return
  const el = pageRoot.value?.querySelector<HTMLElement>(`.learn-block[data-item-id="${id}"]`)
  if (!el) return
  el.scrollIntoView({ block: 'start' })
  activeItemId.value = id
}

function jumpTo(item: OutlineItem) {
  void jumpToId(item.id)
}

function askAi() {
  const title = payload.value?.chapter.title || '本章'
  void router.push(
    aiTutorLocation(roleKey.value === 'admin' ? 'teacher' : roleKey.value, courseId.value, {
      chapterId: chapterId.value,
      ask: `请讲解「${title}」的核心知识点，并给出一个例子。`,
    }),
  )
}

// ---------------------------------------------------------------- 生命周期

function repaintAfterContent() {
  // v-html 渲染是同步的，等 DOM 更新后再画标注
  void nextTick(paintMarks)
}

watch(
  () => payload.value?.items.map((item) => `${item.id}:${item.content.length}`).join('|'),
  repaintAfterContent,
)

// 打开笔记栏 / 标注栏就重新拉一次，保证栏内是最新数据而不是进页时的快照
// 抽屉打开时背景不可滚动：否则手指在遮罩上滑动会连带滚走正文，
// 抽屉内容与正文互相「穿帮」。关闭时恢复原样。
// 两个抽屉互斥：窄屏目录与互动都是抽屉，同时打开会互相压住
watch(tocOpen, (open) => {
  if (open) railOpen.value = false
})
watch(railOpen, (open) => {
  if (open) tocOpen.value = false
})

watch([railOpen, tocOpen], ([rail, toc]) => {
  // 抽屉打开时背景不可滚动：否则手指在遮罩上滑动会连带滚走正文，
  // 抽屉内容与正文互相「穿帮」。关闭时恢复原样。
  document.body.style.overflow = rail || toc ? 'hidden' : ''
})

watch(railTab, (tab) => {
  if (!canLearn.value) return
  if (tab === 'notes') void loadNotes()
  else if (tab === 'marks') void loadAnnotations()
})

watch(
  () => [courseId.value, chapterId.value, routeItemId.value],
  () => {
    window.scrollTo({ top: 0 })
    tocOpen.value = false
    railOpen.value = false
    void load()
  },
)

onMounted(() => {
  void load()
  document.addEventListener('visibilitychange', onVisibilityChange)
  if (canLearn.value) heartbeat = setInterval(() => void tick(), HEARTBEAT_MS)
})

onBeforeUnmount(() => {
  observer?.disconnect()
  if (heartbeat) clearInterval(heartbeat)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  document.body.style.overflow = ''
})
</script>

<style scoped>
.learn-page {
  --learn-rail-w: 300px;
  --learn-toc-w: 248px;
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  background: var(--surface-2);
}
.learn-topbar {
  position: sticky;
  top: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  height: 52px;
  padding: 0 18px;
  background: var(--ink);
  color: var(--surface);
}
.learn-topbar-left,
.learn-topbar-right {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 12px;
}
/* 左侧可压缩（标题省略号），右侧固定：窄屏时先压标题，不压右侧的进度与操作 */
.learn-topbar-left {
  flex: 1 1 auto;
}
.learn-topbar-right {
  flex: none;
}
/* 进度自成一组：文字与进度条之间固定间距，与右侧操作之间用细分隔线断开 */
.learn-progress {
  display: flex;
  align-items: center;
  gap: 10px;
}
.learn-back {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 30px;
  flex: none;
  white-space: nowrap;
  padding: 0 8px 0 2px;
  border: 0;
  border-radius: var(--r-ctl);
  background: transparent;
  color: var(--surface);
  font: inherit;
  font-size: 13px;
  cursor: pointer;
}
.learn-back:hover {
  background: var(--surface-3);
}
.learn-back .icon {
  width: 12px;
  height: 12px;
}
.learn-topbar-divider {
  width: 1px;
  height: 16px;
  background: var(--line-strong);
}
.learn-page h1.learn-title {
  margin: 0;
  overflow: hidden;
  font-size: 14px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.learn-progress-text {
  font-size: 12px;
  white-space: nowrap;
}
.learn-progress-bar {
  width: 140px;
  height: 6px;
  overflow: hidden;
  border-radius: var(--r-chip);
  background: var(--surface-3);
}
.learn-progress-bar i {
  display: block;
  height: 100%;
  border-radius: var(--r-chip);
  background: var(--accent);
  transition: width 0.3s var(--ease);
}
.learn-page .btn.learn-ask {
  height: 30px;
  padding: 0 10px;
  font-size: 12px;
}
.learn-ask .icon {
  width: 13px;
  height: 13px;
}
/* 超星式三栏：左=章节目录（常驻），中=正文，右=互动。
   目录此前挤在右栏里与讨论/笔记/标注争 320px，现已独立成左栏。 */
.learn-layout {
  display: grid;
  flex: 1;
  grid-template-columns: var(--learn-toc-w) minmax(0, 1fr) var(--learn-rail-w);
  gap: 16px;
  width: 100%;
  max-width: 1560px;
  margin: 0 auto;
  padding: 16px 22px 40px;
}
.learn-toc {
  position: sticky;
  top: 68px;
  display: flex;
  flex-direction: column;
  align-self: start;
  max-height: calc(100vh - 84px);
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
}
.learn-toc-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 12px;
  border-bottom: 1px solid var(--line);
}
.learn-toc-head b {
  color: var(--ink);
  font-size: 13px;
  font-weight: 600;
}
/* 关闭键只在抽屉形态下有意义：宽屏目录是常驻列，没有「收起」这一说 */
.learn-toc-close {
  display: none;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border: 0;
  border-radius: var(--r-ctl);
  background: none;
  color: var(--ink-3);
  cursor: pointer;
}
.learn-toc-close:hover {
  background: var(--surface-2);
  color: var(--ink);
}
.learn-toc-close .icon {
  width: 14px;
  height: 14px;
}
.learn-toc-body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 12px;
}
/* 目录抽屉遮罩（窄屏） */
.learn-toc-scrim {
  display: none;
  position: fixed;
  inset: 0;
  z-index: 24;
  background: rgba(9, 12, 18, 0.44);
  backdrop-filter: blur(4px);
}
.learn-main {
  display: grid;
  min-width: 0;
  align-content: start;
  gap: 14px;
}
.learn-block {
  padding: 18px 22px;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
  box-shadow: var(--sh-card);
  transition:
    border-color 0.15s var(--ease),
    box-shadow 0.15s var(--ease);
}
.learn-block-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--line-soft);
}
.learn-block-head h2 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
}
.learn-block-index {
  display: inline-grid;
  place-items: center;
  width: 22px;
  height: 22px;
  flex: none;
  border-radius: var(--r-circle);
  background: var(--surface-2);
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: 12px;
}
.learn-block-icon {
  width: 14px;
  height: 14px;
  color: var(--ink-3);
}
.learn-content {
  position: relative;
}
.learn-html {
  color: var(--ink-2);
  font-size: 14px;
  line-height: 1.9;
}
.learn-html :deep(img) {
  max-width: 100%;
}
.learn-html :deep(mark.learn-annotation-mark) {
  padding: 0 1px;
  border-radius: var(--r-xs);
  background: var(--mark, var(--warn-soft));
  color: inherit;
}
.learn-block-foot {
  display: flex;
  justify-content: flex-end;
  margin-top: 8px;
}
.learn-note-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.learn-note-btn .icon {
  width: 12px;
  height: 12px;
}
.learn-media {
  display: grid;
}
.learn-video {
  width: 100%;
  max-height: min(66vh, 720px);
  border-radius: var(--r-ctl);
  background: var(--ink);
}
.learn-missing {
  margin: 0;
  color: var(--ink-3);
  font-size: 13px;
}
.learn-assignment {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-width: 0;
}
.learn-assignment-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  min-width: 0;
  max-width: 100%;
  color: var(--ink-2);
  font-size: 13px;
}
/* 元信息里的长文本（作业标题、截止时间）不能把 flex 容器撑破：
   flex 项默认 min-width:auto 不收缩，窄屏下会把右侧按钮挤出视口（360px 实测溢出 5px） */
.learn-assignment-meta > span,
.learn-assignment-meta > b {
  min-width: 0;
  overflow-wrap: anywhere;
}
.learn-pager {
  display: flex;
  justify-content: space-between;
  gap: 12px;
}
.learn-rail {
  position: sticky;
  top: 68px;
  display: flex;
  flex-direction: column;
  align-self: start;
  max-height: calc(100vh - 84px);
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
}
.learn-rail-tabs {
  display: flex;
  border-bottom: 1px solid var(--line);
}
.learn-rail-tabs button {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  gap: 4px;
  height: 40px;
  border: 0;
  border-bottom: 2px solid transparent;
  background: none;
  color: var(--ink-3);
  font: inherit;
  font-size: 13px;
  cursor: pointer;
}
.learn-rail-tabs button:hover {
  background: var(--surface-2);
  color: var(--ink-2);
}
.learn-rail-tabs button.is-active {
  border-bottom-color: var(--accent);
  color: var(--accent);
  font-weight: 600;
}
.learn-rail-tabs button:focus-visible,
.learn-rail-close:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: -2px;
}
.learn-rail-tabs em {
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 12px;
  font-style: normal;
}
.learn-rail-body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 12px;
}
.learn-note-form {
  display: grid;
  gap: 8px;
  margin-bottom: 12px;
}
.learn-page .input.learn-note-input {
  font-family: inherit;
  font-size: 13px;
  line-height: 1.7;
  resize: vertical;
}
.learn-note-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
.learn-note-list,
.learn-mark-list {
  display: grid;
  margin: 0;
  padding: 0;
  list-style: none;
}
.learn-note,
.learn-mark {
  padding: 10px 0;
  border-bottom: 1px solid var(--line-soft);
}
.learn-note-head {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  color: var(--ink-3);
  font-size: 12px;
}
.learn-note-head b {
  color: var(--ink);
  font-size: 13px;
}
.learn-note-body {
  margin: 6px 0;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
}
.learn-note-foot {
  display: flex;
  align-items: center;
  gap: 12px;
  color: var(--ink-3);
  font-size: 12px;
}
.learn-mark.is-focus {
  margin: 0 -8px;
  padding-left: 8px;
  padding-right: 8px;
  border-radius: var(--r-ctl);
  background: var(--surface-2);
}
.learn-mark-quote {
  display: block;
  width: 100%;
  padding: 2px 6px;
  border: 0;
  border-left: 3px solid var(--mark);
  border-radius: var(--r-xs);
  background: var(--surface-2);
  color: var(--ink-2);
  font: inherit;
  font-size: 13px;
  line-height: 1.7;
  text-align: left;
  cursor: pointer;
}
.learn-mark-quote:hover {
  color: var(--accent);
}
.learn-mark-note {
  margin: 6px 0;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.7;
}
.learn-rail-empty {
  margin: 0;
  padding: 20px 0;
  color: var(--ink-3);
  font-size: 13px;
  text-align: center;
}
.learn-state {
  display: grid;
  place-content: center;
  justify-items: center;
  gap: 10px;
  min-height: 200px;
  margin: 0;
  color: var(--ink-3);
  font-size: 13px;
}
/* 骨架屏要撑满正文宽度：百分比行宽才有参照 */
.learn-state-loading {
  width: 100%;
  max-width: 760px;
  margin: 0 auto;
}
.learn-state-loading .sk-stack {
  width: 100%;
}
.learn-annot-bar {
  position: fixed;
  z-index: 40;
  display: flex;
  align-items: center;
  gap: 6px;
  width: 200px;
  padding: 6px 8px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  box-shadow: var(--sh-pop);
  /* 划线浮条是 v-if 挂载的：用入场动画而不是过渡，才会在「出现」这一步有反馈 */
  animation: learn-annot-in 0.14s var(--ease);
}
@keyframes learn-annot-in {
  from {
    opacity: 0;
    transform: translateY(4px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}
/* 关掉动效偏好时不做位移动画 */
html[data-motion='off'] .learn-annot-bar {
  animation: none;
}
.learn-annot-swatch {
  position: relative;
  width: 20px;
  height: 20px;
  border: 1px solid var(--line);
  border-radius: var(--r-circle);
  background: var(--mark);
  cursor: pointer;
}
/* 视觉仍是 20px 的小圆点，用伪元素把可点热区扩到 32px（移动端不易点空） */
.learn-annot-swatch::after {
  content: '';
  position: absolute;
  inset: -6px;
}
.learn-annot-palette {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
}
.learn-annot-swatch.is-active,
.learn-annot-swatch:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}
.learn-annot-bar .text-btn {
  margin-left: auto;
  font-size: 12px;
}
.learn-annot-quote {
  margin: 0 0 10px;
  padding: 6px 10px;
  border-left: 3px solid var(--warn-soft);
  background: var(--surface-2);
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.7;
}
.learn-rail-head {
  display: none;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 12px;
  border-bottom: 1px solid var(--line);
}
.learn-rail-head b {
  color: var(--ink);
  font-size: 13px;
  font-weight: 600;
}
.learn-rail-close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border: 0;
  border-radius: var(--r-ctl);
  background: none;
  color: var(--ink-3);
  cursor: pointer;
}
.learn-rail-close:hover {
  background: var(--surface-2);
  color: var(--ink);
}
.learn-rail-close .icon {
  width: 14px;
  height: 14px;
}
/* 遮罩：沿用全局浮层同一套底色与模糊（app.css 的 palette-layer），不新增配色 */
.learn-rail-scrim {
  display: none;
  position: fixed;
  inset: 0;
  z-index: 24;
  background: rgba(9, 12, 18, 0.44);
  backdrop-filter: blur(4px);
}
/* 浮动入口组：目录与互动各一枚，窄屏才出现 */
.learn-floaters {
  position: fixed;
  right: 14px;
  bottom: 14px;
  z-index: 30;
  display: none;
  flex-direction: column;
  align-items: flex-end;
  gap: 8px;
}
.learn-float-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 36px;
  padding: 0 12px;
  border: 0;
  border-radius: var(--r-chip);
  background: var(--accent);
  color: var(--surface);
  font: inherit;
  font-size: 13px;
  box-shadow: var(--sh-pop);
  cursor: pointer;
}
.learn-float-btn .icon {
  width: 14px;
  height: 14px;
}
/* 窄桌面（981–1180）：三栏会把正文压到阅读宽度以下，
   这里只收窄两栏，把宽度让回正文，布局骨架不变 */
@media (min-width: 981px) and (max-width: 1180px) {
  .learn-page {
    --learn-rail-w: 260px;
    --learn-toc-w: 210px;
  }
}
/* 中屏（≤1280）：三栏并排已放不下，目录收成左侧抽屉，正文占满；
   目录内容与宽屏同一份组件，只是换了停靠位置 */
@media (max-width: 1280px) {
  .learn-layout {
    grid-template-columns: minmax(0, 1fr) var(--learn-rail-w);
  }
  .learn-toc {
    position: fixed;
    top: 0;
    bottom: 0;
    left: 0;
    z-index: 25;
    width: min(300px, 86vw);
    max-height: none;
    border-radius: 0 var(--r-card) var(--r-card) 0;
    transform: translateX(-100%);
    transition: transform 0.25s var(--ease);
  }
  .learn-toc.is-open {
    transform: none;
  }
  .learn-toc-scrim {
    display: block;
  }
  .learn-toc-close {
    display: inline-flex;
  }
  /* 目录在中屏已是抽屉：入口按钮在此就要出现（互动按钮到 ≤980 才出现） */
  .learn-floaters {
    display: flex;
  }
  .learn-toc-toggle {
    display: inline-flex;
  }
  .learn-rail-toggle {
    display: none;
  }
}
@media (max-width: 980px) {
  .learn-layout {
    grid-template-columns: minmax(0, 1fr);
    padding: 12px 14px 80px;
  }
  .learn-rail {
    position: fixed;
    /* 必须清掉桌面态的 sticky top: 68px：fixed 元素同时带 top 与 bottom 时会被钉在
       68px 处，收起态 translateY(100%) 也只下移自身高度 → 抽屉仍露出约 197px，
       正好压住正文尾部（390/360 实测） */
    top: auto;
    right: 0;
    bottom: 0;
    left: 0;
    z-index: 25;
    max-height: 70vh;
    border-radius: var(--r-card) var(--r-card) 0 0;
    transform: translateY(100%);
    transition: transform 0.25s var(--ease);
  }
  .learn-rail.is-open {
    transform: none;
  }
  .learn-rail-head {
    display: flex;
  }
  .learn-rail-scrim {
    display: block;
  }
  .learn-floaters {
    display: flex;
  }
  .learn-float-btn {
    height: 44px;
  }
  /* ≤1280 段把互动按钮关掉了（那时正文只让出右栏，互动仍常驻）；
     到 ≤980 互动也收成抽屉，入口按钮要重新出现 */
  .learn-rail-toggle {
    display: inline-flex;
  }
  /* 抽屉打开时整组浮动按钮让位：它们 z-index 高于抽屉，会压住抽屉内容 */
  .learn-floaters.is-locked {
    display: none;
  }
  /* 进度信息不能丢：横向放不下整条进度，就改成顶栏底边一条细线
     （超星移动端同样是顶部细进度线） */
  .learn-progress-bar {
    position: absolute;
    right: 0;
    bottom: 0;
    left: 0;
    width: auto;
    height: 2px;
  }
  /* 触控目标：手机上一次点不准是最常见的「操作不便」 */
  .learn-back,
  .learn-rail-tabs button {
    min-height: 40px;
  }
  /* scoped 下裸类名只会命中本组件模板内的元素：用后代选择器明确限定在本页范围内 */
  .learn-page .text-btn {
    min-height: 36px;
  }
}
/* 极窄屏（≤620）：顶栏放不下「返回课程」四个字，只留箭头（aria-label 保留语义） */
@media (max-width: 620px) {
  .learn-back span {
    display: none;
  }
  .learn-back {
    padding: 0 6px;
  }
  .learn-topbar {
    padding: 0 12px;
  }
}
</style>
