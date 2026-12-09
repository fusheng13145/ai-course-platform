<template>
  <section class="sa">
    <header class="sa-top">
      <div class="sa-top-left">
        <button
          class="sa-icon-btn"
          :aria-label="historyOpen ? '收起对话历史' : '展开对话历史'"
          :aria-expanded="historyOpen"
          @click="historyOpen = !historyOpen"
        >
          <Icon name="menu" />
        </button>
        <span class="sa-orb" aria-hidden="true">
          <img :src="brandMark" alt="" />
        </span>
        <div class="sa-title">
          <strong>{{ assistantName }}</strong>
          <small>{{ scopeLabel }}</small>
        </div>
      </div>
      <div class="sa-top-actions">
        <label class="sa-scope">
          <span class="sr-only">选择问答范围</span>
          <select
            class="input"
            :value="scopeId"
            @change="changeScope(($event.target as HTMLSelectElement).value)"
          >
            <option value="0">通用问答</option>
            <option v-for="course in courses" :key="course.id" :value="course.id">
              {{ course.name }}
            </option>
          </select>
        </label>
        <button class="btn btn-ghost btn-sm" @click="newChat">
          <Icon name="plus" />
          新对话
        </button>
      </div>
    </header>

    <div class="sa-workspace">
      <aside
        class="sa-history"
        :class="{ 'is-open': historyOpen }"
        :inert="!historyOpen"
        aria-label="对话历史"
      >
        <div class="sa-side-head">
          <span>历史对话</span>
          <span>{{ sessions.length }}</span>
        </div>
        <div class="sa-side-list">
          <div
            v-for="session in sessions"
            :key="session.id"
            class="sa-session"
            :class="{ 'is-active': session.id === activeId }"
          >
            <form
              v-if="editingSessionId === session.id"
              class="sa-session-edit"
              @submit.prevent="saveRename(session)"
            >
              <input
                v-model="editingTitle"
                class="input"
                maxlength="60"
                aria-label="会话标题"
                @keydown.esc="cancelRename"
              />
              <button
                class="icon-btn"
                type="submit"
                aria-label="保存标题"
                :disabled="sessionBusyId === session.id"
              >
                <Icon name="check" />
              </button>
              <button class="icon-btn" type="button" aria-label="取消改名" @click="cancelRename">
                <Icon name="x" />
              </button>
            </form>
            <template v-else>
              <button class="sa-session-main" @click="openSession(session)">
                <strong>{{ session.title }}</strong>
                <small> {{ session.courseLabel }} · {{ session.time }} </small>
              </button>
              <details
                class="sa-session-menu"
                data-session-menu
                @toggle="placeSessionMenu"
                @click.stop
              >
                <summary class="icon-btn" aria-label="会话操作"><Icon name="more" /></summary>
                <div class="sa-session-pop">
                  <button type="button" @click="startRename(session)">重命名</button>
                  <button type="button" class="is-danger" @click="removeSession(session)">
                    删除
                  </button>
                </div>
              </details>
            </template>
          </div>
          <div v-if="!sessions.length" class="sa-side-empty">还没有历史对话</div>
        </div>
      </aside>

      <button
        v-if="historyOpen"
        class="sa-scrim"
        aria-label="关闭对话历史"
        @click="historyOpen = false"
      ></button>

      <main class="sa-main">
        <div ref="streamRef" class="sa-stream" @scroll="onScroll">
          <div v-if="sessionLoading" class="sa-loading">
            <span class="sa-dot"></span><span class="sa-dot"></span><span class="sa-dot"></span>
            <span>正在加载对话…</span>
          </div>

          <div v-else class="sa-turns">
            <article v-if="!messages.length" class="sa-turn sa-turn-ai">
              <span class="sa-avatar ai" aria-hidden="true">
                <img :src="brandMark" alt="" />
              </span>
              <div class="sa-bubble">
                <p class="sa-text">{{ greetingText }}</p>
              </div>
            </article>
            <article
              v-for="(message, index) in messages"
              :key="index"
              :class="['sa-turn', `sa-turn-${message.role}`]"
            >
              <span v-if="message.role === 'ai'" class="sa-avatar ai" aria-hidden="true">
                <img :src="brandMark" alt="" />
              </span>
              <div class="sa-bubble">
                <div v-if="message.content" class="sa-text">
                  <AiMarkdown v-if="message.role === 'ai'" :text="message.content" />
                  <template v-else>{{ message.content }}</template>
                  <span v-if="message.streaming" class="sa-caret"></span>
                </div>
                <div v-if="message.streaming && !message.content" class="sa-thinking">
                  <span class="sa-dot"></span><span class="sa-dot"></span
                  ><span class="sa-dot"></span>
                  <span>{{ scopeId ? '正在思考并调用知识图谱…' : '正在思考…' }}</span>
                </div>
                <div v-if="message.failed" class="sa-fail">
                  <span>{{ message.failure || '回答失败，请稍后重试。' }}</span>
                  <button class="text-btn" @click="retry(index)">重试</button>
                </div>
                <div v-if="message.sources?.length" class="sa-sources">
                  <button
                    v-for="(source, sourceIndex) in message.sources"
                    :key="sourceIndex"
                    class="sa-source"
                    @click="openSource(source)"
                  >
                    <span class="sa-source-no" aria-hidden="true">{{ sourceIndex + 1 }}</span>
                    <span class="sa-source-copy">
                      <b>{{ source.documentName || `资料 ${sourceIndex + 1}` }}</b>
                      <span v-if="source.snippet">{{ source.snippet }}</span>
                    </span>
                    <span v-if="source.relevanceScore != null" class="sa-source-score">
                      {{ formatScore(source.relevanceScore) }}
                    </span>
                  </button>
                </div>
                <div
                  v-if="
                    message.role === 'ai' &&
                    !message.streaming &&
                    message.content &&
                    isLastMessage(index)
                  "
                  class="sa-actions"
                >
                  <span v-if="message.stopped" class="sa-stopped">已停止生成</span>
                  <button class="sa-action" @click="copyMessage(message)">复制</button>
                  <button class="sa-action" @click="regenerate(index)">重新生成</button>
                </div>
              </div>
              <span v-if="message.role === 'user'" class="sa-avatar user" aria-hidden="true">{{
                userInitial
              }}</span>
            </article>
          </div>
        </div>

        <button
          v-if="!atBottom && !sessionLoading"
          class="sa-jump"
          aria-label="回到底部"
          @click="scrollToEnd(true)"
        >
          <Icon name="arrow" />
        </button>

        <div class="sa-composer-wrap">
          <div class="sa-composer">
            <textarea
              ref="inputRef"
              v-model="input"
              rows="1"
              maxlength="2000"
              aria-label="向 AI 助教提问"
              :placeholder="
                scopeId ? '围绕当前课程提问，Shift + Enter 换行…' : '输入问题，Shift + Enter 换行…'
              "
              @input="autosize"
              @keydown="onKeydown"
            ></textarea>
            <button
              v-if="!sending"
              class="sa-send"
              :disabled="!canSend"
              aria-label="发送"
              @click="send()"
            >
              <Icon name="arrow" />
            </button>
            <button v-else class="sa-send sa-stop" aria-label="停止生成" @click="stopStream">
              <span class="sa-stop-square" aria-hidden="true"></span>
            </button>
          </div>
        </div>
      </main>

      <aside class="sa-context" aria-label="会话信息">
        <section class="sa-context-block">
          <header>
            <div>
              <h2>本次会话</h2>
            </div>
            <span class="sa-context-count">{{ roundCount }} 轮</span>
          </header>
          <dl class="sa-stat-list">
            <div>
              <dt>引用片段</dt>
              <dd>{{ latestSources.length }}</dd>
            </div>
            <div>
              <dt>知识点</dt>
              <dd>{{ overview.totalPoints ?? '—' }}</dd>
            </div>
            <div>
              <dt>关系</dt>
              <dd>{{ overview.totalRelations ?? '—' }}</dd>
            </div>
            <div>
              <dt>生成模式</dt>
              <dd>{{ scopeId ? 'RAG + 图谱' : '通用问答' }}</dd>
            </div>
          </dl>
        </section>

        <section class="sa-context-block">
          <header>
            <div>
              <h2>可以这样问</h2>
            </div>
          </header>
          <div class="sa-ask-list">
            <button
              v-for="item in suggestions"
              :key="item"
              class="sa-ask"
              :disabled="sending"
              @click="send(item)"
            >
              <span>{{ item }}</span>
              <Icon name="arrow" />
            </button>
          </div>
        </section>

        <section class="sa-context-block">
          <header>
            <div>
              <h2>知识库</h2>
            </div>
            <button v-if="scopedCourse" class="text-btn" @click="goGraph">打开图谱</button>
          </header>
          <dl class="sa-stat-list">
            <div>
              <dt>覆盖率</dt>
              <dd>{{ coverageText }}</dd>
            </div>
            <div>
              <dt>知识点</dt>
              <dd>{{ overview.totalPoints ?? '—' }}</dd>
            </div>
            <div>
              <dt>关系</dt>
              <dd>{{ overview.totalRelations ?? '—' }}</dd>
            </div>
          </dl>
          <div v-if="!scopedCourse" class="sa-context-empty">选择课程后显示知识库规模</div>
        </section>
      </aside>
    </div>
    <ResourcePreviewDialog
      v-model:open="previewOpen"
      :resource="previewResource"
      :snippet="previewSnippet"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Icon from '../../components/Icon.vue'
import AiMarkdown from '../../components/AiMarkdown.vue'
import { useUi } from '../../composables/ui'
import { getCourses, type CourseCard } from '../../data/api'
import aiApi, { type QaSourcePayload } from '@/api/ai'
import knowledgeApi from '@/api/knowledge'
import resourceApi from '@/api/resource'
import ResourcePreviewDialog from '../course/ResourcePreviewDialog.vue'
import brandMark from '@/assets/brand-mark.png'
import { pickList, unwrap } from '@/utils/response'
import { confirmDanger } from '@/utils/dangerConfirm'
import { useAuthStore } from '@/stores/auth'
import logger from '@/utils/logger'

type Dict = Record<string, unknown>

interface Message {
  role: 'user' | 'ai'
  content: string
  sources?: QaSourcePayload[]
  streaming?: boolean
  failed?: boolean
  stopped?: boolean
  retryText?: string
  failure?: string
}

interface Session {
  id: string
  title: string
  courseId: number | null
  courseLabel: string
  updatedAt: number
  time: string
  messages: Message[]
  remote: boolean
  loaded: boolean
}

const route = useRoute()
const router = useRouter()
const { toast } = useUi()
const auth = useAuthStore()

const courses = ref<CourseCard[]>([])
const sessions = ref<Session[]>([])
const editingSessionId = ref('')
const editingTitle = ref('')
const sessionBusyId = ref('')
const messages = ref<Message[]>([])
const input = ref('')
const inputRef = ref<HTMLTextAreaElement | null>(null)
const streamRef = ref<HTMLElement | null>(null)
const scopeId = ref(0)
const activeId = ref('')
const assistantName = ref('AI 助教')
const sessionId = ref('')
const sessionLoading = ref(false)
const sending = ref(false)
const historyOpen = ref(false)
const atBottom = ref(true)
const activeReply = ref<Message | null>(null)
const overview = ref<{
  totalPoints: number | null
  totalRelations: number | null
  coverageRate: number | null
}>({
  totalPoints: null,
  totalRelations: null,
  coverageRate: null,
})
let streamController: AbortController | null = null
let loadSeq = 0

const scopedCourse = computed(
  () => courses.value.find((course) => course.id === scopeId.value) || null,
)
const scopeLabel = computed(() => scopedCourse.value?.name || '通用问答')
const userInitial = computed(() => (auth.userName || '我').trim().slice(0, 1) || '我')
const canSend = computed(
  () => Boolean(input.value.trim()) && !sending.value && !sessionLoading.value,
)
const coverageText = computed(() => {
  const rate = overview.value.coverageRate
  return rate === null ? '—' : `${Math.round(rate * 100)}%`
})
const roundCount = computed(
  () => messages.value.filter((message) => message.role === 'user').length,
)
const greetingText = computed(() =>
  scopeId.value
    ? `我是《${scopeLabel.value}》的${assistantName.value}。回答会标注来自哪一章节；如果知识库中没有依据，我会直接说明，不编造内容。`
    : `我是${assistantName.value}。先在右上角选择课程，回答会标注章节来源；找不到依据时会直接说明，不编造内容。`,
)

const suggestions = computed(() =>
  scopeId.value
    ? [
        `帮我梳理《${scopeLabel.value}》这一章的核心知识点`,
        '这个知识点和哪些前置知识有关？',
        '用一道例题说明这个概念怎么用',
        '帮我制定本周的复习顺序',
      ]
    : [
        '解释一下什么是知识图谱增强的 RAG',
        '怎么根据错题安排复习顺序？',
        '帮我区分概念理解和题型训练',
        '给我一份 30 分钟的复习计划',
      ],
)

const latestSources = computed(() => {
  const lastAi = [...messages.value].reverse().find((message) => message.role === 'ai')
  return lastAi?.sources || []
})

const previewOpen = ref(false)
const previewResource = ref<{ id: number | string; fileName?: string } | null>(null)
const previewSnippet = ref('')
let resourceCourseId = 0
let resourceCache: Array<{ id: number | string; fileName?: string }> = []

/** 知识库文档名带 [资源]/[章节]/[课程简介] 前缀，只有 [资源] 能映射到可预览文件。 */
async function resolveResource(documentName: string) {
  if (!scopeId.value) return null
  if (resourceCourseId !== scopeId.value) {
    resourceCache = pickList<{ id: number | string; fileName?: string }>(
      unwrap(await resourceApi.getResourceList(scopeId.value)),
    ).filter((item) => item?.id != null)
    resourceCourseId = scopeId.value
  }
  const name = documentName.replace(/^\[(资源|章节|课程简介)\]\s*/, '').trim()
  return resourceCache.find((item) => String(item.fileName || '').trim() === name) || null
}

function isDict(value: unknown): value is Dict {
  return Boolean(value) && typeof value === 'object' && !Array.isArray(value)
}
function str(value: unknown, fallback = ''): string {
  if (value === null || value === undefined) return fallback
  const text = String(value).trim()
  return text || fallback
}
function toTime(stamp: number): string {
  const start = new Date()
  start.setHours(0, 0, 0, 0)
  if (stamp >= start.getTime()) {
    return new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit' }).format(stamp)
  }
  if (stamp >= start.getTime() - 86_400_000) return '昨天'
  return new Intl.DateTimeFormat('zh-CN', { month: 'numeric', day: 'numeric' }).format(stamp)
}
function courseName(id: number | null): string {
  return courses.value.find((course) => course.id === id)?.name || '通用问答'
}
function formatScore(value: number): string {
  const score = Number(value)
  if (!Number.isFinite(score)) return ''
  return score <= 1 ? score.toFixed(2) : String(Math.round(score))
}

function normalizeSession(row: Dict): Session | null {
  const id = str(row.sessionId ?? row.id)
  if (!id) return null
  const courseId = Number(row.courseId) || null
  const updatedAt = Date.parse(str(row.updatedAt ?? row.createdAt)) || Date.now()
  return {
    id,
    title: str(row.title, '未命名对话'),
    courseId,
    courseLabel: courseName(courseId),
    updatedAt,
    time: toTime(updatedAt),
    messages: [],
    remote: true,
    loaded: false,
  }
}

async function loadCourses() {
  try {
    courses.value = await getCourses('student')
    const fromQuery = Number(route.query.courseId)
    if (fromQuery && courses.value.some((course) => course.id === fromQuery)) {
      scopeId.value = fromQuery
    } else if (scopeId.value && !courses.value.some((course) => course.id === scopeId.value)) {
      scopeId.value = 0
    }
  } catch (error) {
    logger.error('加载课程列表失败', error)
  }
}

async function loadSessions() {
  try {
    const body = unwrap(await aiApi.getSessions())
    const payload = unwrap(body)
    const rows = pickList(payload)
    sessions.value = rows
      .filter(isDict)
      .map(normalizeSession)
      .filter((row): row is Session => Boolean(row))
      .sort((a, b) => b.updatedAt - a.updatedAt)
  } catch (error) {
    logger.error('加载对话历史失败', error)
  }
}

async function loadOverview() {
  overview.value = { totalPoints: null, totalRelations: null, coverageRate: null }
  if (!scopeId.value) return
  try {
    const body = (unwrap(unwrap(await knowledgeApi.getKnowledgeOverview(scopeId.value))) ||
      {}) as Dict
    const n = (value: unknown): number | null => {
      const parsed = Number(value)
      return Number.isFinite(parsed) ? parsed : null
    }
    overview.value = {
      totalPoints: n(body.totalPoints),
      totalRelations: n(body.totalRelations),
      coverageRate: n(body.coverageRate),
    }
  } catch (error) {
    logger.error('加载课程图谱概览失败', error)
  }
}

function autosize() {
  const element = inputRef.value
  if (!element) return
  element.style.height = 'auto'
  const max = 22 * 6 + 20
  element.style.height = `${Math.min(element.scrollHeight, max)}px`
  element.style.overflowY = element.scrollHeight > max ? 'auto' : 'hidden'
}

function scrollToEnd(force = false) {
  return nextTick().then(() => {
    const element = streamRef.value
    if (!element) return
    if (!force && !atBottom.value) return
    element.scrollTop = element.scrollHeight
  })
}

function onScroll() {
  const element = streamRef.value
  if (!element) return
  atBottom.value = element.scrollHeight - element.scrollTop - element.clientHeight < 80
}

function onKeydown(event: KeyboardEvent) {
  if (event.key !== 'Enter' || event.shiftKey) return
  if (event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  void send()
}

function abortStream() {
  streamController?.abort()
  streamController = null
  activeReply.value = null
  sending.value = false
}

/** 用户主动停止：保留已生成内容并标记“已停止”，不按失败处理。 */
function stopStream() {
  const reply = activeReply.value
  streamController?.abort()
  streamController = null
  activeReply.value = null
  sending.value = false
  if (!reply) return
  reply.streaming = false
  if (reply.content.trim()) {
    reply.stopped = true
    ensureSession()
  } else {
    const index = messages.value.indexOf(reply)
    if (index >= 0) messages.value.splice(index, 1)
  }
  void scrollToEnd()
}

async function copyMessage(message: Message) {
  try {
    await navigator.clipboard.writeText(message.content)
    toast('已复制回答', 'ok')
  } catch {
    toast('复制失败，请手动选择文本', 'info')
  }
}

function regenerate(index: number) {
  if (sending.value) return
  const question = [...messages.value.slice(0, index)]
    .reverse()
    .find((message) => message.role === 'user')?.content
  if (!question) return
  messages.value.splice(index, 1)
  void requestAnswer(question)
}

/** 只有末尾回答可重新生成；中间回答被替换会与后续对话顺序错位。 */
function isLastMessage(index: number): boolean {
  return index === messages.value.length - 1
}

function newChat() {
  abortStream()
  loadSeq += 1
  messages.value = []
  activeId.value = ''
  sessionId.value = ''
  sessionLoading.value = false
  input.value = ''
  atBottom.value = true
  void nextTick(() => {
    inputRef.value?.focus()
    autosize()
  })
  historyOpen.value = false
}

function changeScope(value: string) {
  const id = Number(value) || 0
  if (id === scopeId.value) return
  scopeId.value = id
  resourceCourseId = 0
  resourceCache = []
  newChat()
  void loadOverview()
  if (id) {
    router.replace({ query: { ...route.query, courseId: String(id) } })
  } else {
    const next = { ...route.query }
    delete next.courseId
    router.replace({ query: next })
  }
}

function ensureSession() {
  if (!sessionId.value) return
  let current = sessions.value.find((item) => item.id === sessionId.value)
  if (!current) {
    const now = Date.now()
    current = {
      id: sessionId.value,
      title: '',
      courseId: scopeId.value || null,
      courseLabel: scopeLabel.value,
      updatedAt: now,
      time: toTime(now),
      messages: [],
      remote: false,
      loaded: true,
    }
    sessions.value.unshift(current)
  }
  activeId.value = sessionId.value
  current.messages = messages.value.map((message) => ({ ...message }))
  current.updatedAt = Date.now()
  current.time = toTime(current.updatedAt)
  const firstUser = messages.value.find((message) => message.role === 'user')
  if (!current.title && firstUser) {
    const text = firstUser.content.replace(/\s+/g, ' ')
    current.title = text.length > 20 ? `${text.slice(0, 20)}…` : text
  }
}

function startRename(session: Session) {
  editingSessionId.value = session.id
  editingTitle.value = session.title
  void nextTick(() => {
    const input = document.querySelector<HTMLInputElement>('.sa-session-edit .input')
    input?.focus()
    input?.select()
  })
}

/** 侧栏可滚动：贴近底部的操作菜单要向上展开，否则会被滚动容器裁掉。 */
function placeSessionMenu(event: Event) {
  const details = event.currentTarget as HTMLDetailsElement
  if (!details.open) return
  const summary = details.querySelector('summary')
  const list = details.closest('.sa-side-list')
  if (!summary || !list) return
  const summaryRect = summary.getBoundingClientRect()
  const listRect = list.getBoundingClientRect()
  details.classList.toggle('is-menu-up', summaryRect.bottom + 88 > listRect.bottom)
  list.querySelectorAll<HTMLDetailsElement>('details[data-session-menu][open]').forEach((item) => {
    if (item !== details) item.open = false
  })
}

function cancelRename() {
  editingSessionId.value = ''
  editingTitle.value = ''
}

async function saveRename(session: Session) {
  const title = editingTitle.value.trim()
  if (!title) {
    toast('会话标题不能为空', 'warn')
    return
  }
  if (title === session.title) {
    cancelRename()
    return
  }
  if (sessionBusyId.value) return
  sessionBusyId.value = session.id
  try {
    await aiApi.renameSession(session.id, title)
    session.title = title
    cancelRename()
    toast('已重命名', 'ok')
  } catch (error) {
    logger.error('重命名会话失败', error)
    toast('重命名失败', 'danger')
  } finally {
    sessionBusyId.value = ''
  }
}

async function removeSession(session: Session) {
  if (sessionBusyId.value) return
  const ok = await confirmDanger({
    verb: '删除',
    target: '对话',
    subject: session.title,
    impact: '该对话会从历史列表移除，消息记录将一并隐藏',
  })
  if (!ok) return
  sessionBusyId.value = session.id
  try {
    await aiApi.deleteSession(session.id)
    sessions.value = sessions.value.filter((item) => item.id !== session.id)
    if (activeId.value === session.id) newChat()
    toast('已删除对话', 'ok')
  } catch (error) {
    logger.error('删除会话失败', error)
    toast('删除失败', 'danger')
  } finally {
    sessionBusyId.value = ''
  }
}

async function openSession(session: Session) {
  if (session.id === activeId.value) {
    historyOpen.value = false
    return
  }
  abortStream()
  activeId.value = session.id
  sessionId.value = session.id
  scopeId.value = session.courseId || 0
  historyOpen.value = false
  if (!session.loaded) {
    const seq = ++loadSeq
    sessionLoading.value = true
    messages.value = []
    try {
      const body = unwrap(await aiApi.getSessionDetail(session.id))
      const detail = unwrap(body) as Dict
      const rawMessages = Array.isArray(detail.messages) ? detail.messages : []
      const restored = rawMessages
        .filter(isDict)
        .map((message) => ({
          role: message.role === 'assistant' ? ('ai' as const) : ('user' as const),
          content: str(message.content),
        }))
        .filter((message) => message.content)
      session.messages = restored
      session.loaded = true
      if (str(detail.title)) session.title = str(detail.title)
      if (seq === loadSeq) messages.value = restored.map((message) => ({ ...message }))
    } catch (error) {
      logger.error('加载对话详情失败', error)
      if (seq === loadSeq) {
        toast('对话内容加载失败，请稍后重试', 'danger')
        messages.value = []
      }
    } finally {
      if (seq === loadSeq) sessionLoading.value = false
    }
  } else {
    messages.value = session.messages.map((message) => ({ ...message }))
    sessionLoading.value = false
  }
  await loadOverview()
  void scrollToEnd(true)
}

async function send(preset?: string) {
  const text = (preset ?? input.value).trim()
  if (!text || sending.value || sessionLoading.value) return
  messages.value.push({ role: 'user', content: text })
  input.value = ''
  atBottom.value = true
  void nextTick(autosize)
  await scrollToEnd(true)
  await requestAnswer(text)
}

function failureText(error: unknown): string {
  const message = (error as { message?: unknown })?.message
  if (typeof message === 'string') {
    const matched = message.match(/^SSE 请求失败:\s*HTTP \d+\s*-\s*(.+)$/)
    if (matched?.[1]?.trim()) return matched[1].trim()
  }
  return '回答失败，请稍后重试。'
}

async function requestAnswer(text: string) {
  sending.value = true
  messages.value.push({
    role: 'ai',
    content: '',
    streaming: true,
    retryText: text,
  })
  const reply = messages.value[messages.value.length - 1]
  activeReply.value = reply
  await scrollToEnd(true)
  const params: {
    question: string
    courseId?: number
    sessionId?: string
  } = { question: text }
  if (scopeId.value) params.courseId = scopeId.value
  if (sessionId.value) params.sessionId = sessionId.value

  streamController = aiApi.qaStream(params, {
    onSession: (id) => {
      sessionId.value = String(id)
      ensureSession()
    },
    onToken: (token) => {
      if (activeReply.value !== reply) return
      reply.content += token
      void scrollToEnd()
    },
    onSources: (sources) => {
      if (activeReply.value !== reply) return
      reply.sources = sources
    },
    onDone: () => {
      if (activeReply.value !== reply) return
      reply.streaming = false
      if (!reply.content.trim()) {
        reply.failed = true
        reply.failure = '回答失败，请稍后重试。'
      } else {
        ensureSession()
      }
      sending.value = false
      activeReply.value = null
      streamController = null
      void scrollToEnd()
    },
    onError: (error) => {
      if (activeReply.value !== reply) return
      logger.error('AI 助教回答失败', error)
      reply.streaming = false
      reply.failed = true
      reply.failure = failureText(error)
      sending.value = false
      activeReply.value = null
      streamController = null
      void scrollToEnd()
    },
  })
}

function retry(index: number) {
  const target = messages.value[index]
  if (!target?.retryText || sending.value) return
  messages.value.splice(index, 1)
  void requestAnswer(target.retryText)
}

async function openSource(source: QaSourcePayload) {
  if (!scopeId.value) {
    toast('先选择课程，再打开引用资料', 'info')
    return
  }
  const documentName = String(source.documentName || '')
  if (documentName.startsWith('[资源]')) {
    try {
      const resource = await resolveResource(documentName)
      if (resource) {
        previewSnippet.value = String(source.snippet || '')
        previewResource.value = resource
        previewOpen.value = true
        return
      }
    } catch (error) {
      logger.error('打开引用资料失败', error)
    }
  }
  router.push(`/student/courses/${scopeId.value}/graph`)
}

function goGraph() {
  router.push(scopeId.value ? `/student/courses/${scopeId.value}/graph` : '/student/courses')
}

watch(
  messages,
  () => {
    if (activeId.value) ensureSession()
  },
  { deep: true },
)

function closeSessionMenus(event: MouseEvent) {
  const target = event.target as HTMLElement | null
  if (target?.closest('details[data-session-menu]')) return
  document
    .querySelectorAll<HTMLDetailsElement>('details[data-session-menu][open]')
    .forEach((item) => {
      item.open = false
    })
}

async function loadAssistantName() {
  try {
    const list = unwrap<Array<{ name?: string; isDefault?: boolean | number; scope?: string }>>(
      await aiApi.listAssistants(),
    )
    const fallback = list?.find((item) => item.isDefault || item.scope === 'DEFAULT')
    if (fallback?.name) assistantName.value = fallback.name
  } catch {
    // 读取失败时保留「AI 助教」与平台 Logo，不影响问答主链路
  }
}

onMounted(async () => {
  document.addEventListener('click', closeSessionMenus)
  await loadCourses()
  await loadSessions()
  void loadAssistantName()
  void loadOverview()
  void nextTick(autosize)
})

onBeforeUnmount(() => {
  document.removeEventListener('click', closeSessionMenus)
  abortStream()
})
</script>

<style scoped>
.sa {
  display: flex;
  flex-direction: column;
  height: calc(100dvh - var(--header-h) - 48px);
  min-height: 560px;
  border: 1px solid var(--white-line, var(--line));
  border-radius: var(--r-xl);
  background: var(--glass-2, var(--surface));
  box-shadow: var(--sh-card);
  overflow: hidden;
}
.sa-top {
  flex: none;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: 14px 18px;
  border-bottom: 1px solid var(--line-soft, var(--line));
}
.sa-top-left,
.sa-top-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
}
.sa-icon-btn {
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  border: 1px solid transparent;
  border-radius: var(--r-ctl);
  background: transparent;
  color: var(--ink-3);
  cursor: pointer;
}
.sa-icon-btn:hover {
  background: var(--surface-2);
  color: var(--ink);
}
.sa-icon-btn .icon {
  width: 16px;
  height: 16px;
}
.sa-orb {
  flex: none;
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border-radius: var(--r-sm);
  background: var(--surface);
  color: #fff;
  box-shadow: 0 6px 16px rgba(16, 111, 99, 0.16);
}
.sa-orb img {
  width: 22px;
  height: 22px;
  object-fit: contain;
}
.sa-orb .icon {
  width: 17px;
  height: 17px;
}
.sa-title {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.sa-title strong {
  color: var(--ink);
  font-size: var(--fs-body);
  font-weight: 600;
}
.sa-title small {
  overflow: hidden;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sa-scope select {
  width: 190px;
}
.sa-workspace {
  position: relative;
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  overflow: hidden;
}
.sa-history {
  position: absolute;
  top: 0;
  bottom: 0;
  left: 0;
  z-index: 30;
  width: 280px;
  display: flex;
  flex-direction: column;
  border-right: 1px solid var(--white-line, var(--line));
  background: var(--glass-3, var(--surface));
  box-shadow: var(--sh-pop);
  backdrop-filter: blur(22px) saturate(1.05);
  transform: translateX(-102%);
  transition: transform var(--dur-move) var(--ease-inout);
}
.sa-history.is-open {
  transform: none;
}
.sa-side-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding: var(--space-3);
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.sa-side-head span:first-child {
  color: var(--ink-2);
  font-weight: 600;
}
.sa-side-list {
  min-height: 0;
  overflow-y: auto;
  padding: 0 var(--space-2) var(--space-3);
  scrollbar-width: thin;
}
.sa-session {
  position: relative;
  width: 100%;
  border: 1px solid transparent;
  border-radius: var(--r-ctl);
}
.sa-session-main {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: var(--space-2) 30px var(--space-2) var(--space-2);
  border: 0;
  border-radius: var(--r-ctl);
  background: transparent;
  text-align: left;
  cursor: pointer;
}
.sa-session:hover {
  background: var(--glass-wash, var(--surface-2));
}
.sa-session.is-active {
  border-color: var(--white-line, var(--line));
  background: var(--glass-ctl-hover, var(--surface));
  box-shadow: var(--sh-card);
}
.sa-session-menu {
  position: absolute;
  top: 4px;
  right: 4px;
}
.sa-session-menu summary {
  display: grid;
  place-items: center;
  list-style: none;
  cursor: pointer;
}
.sa-session-menu summary::-webkit-details-marker {
  display: none;
}
.sa-session-pop {
  position: absolute;
  top: calc(100% + 2px);
  right: 0;
  z-index: 20;
  min-width: 96px;
  display: flex;
  flex-direction: column;
  padding: 4px;
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
  background: var(--surface);
  box-shadow: var(--sh-card);
}
.sa-session-menu.is-menu-up .sa-session-pop {
  top: auto;
  bottom: calc(100% + 2px);
}
.sa-session-pop button {
  padding: 6px 8px;
  border: 0;
  border-radius: var(--r-xs);
  background: transparent;
  color: var(--ink);
  font-size: var(--fs-meta);
  text-align: left;
  cursor: pointer;
}
.sa-session-pop button:hover {
  background: var(--surface-2);
}
.sa-session-pop .is-danger {
  color: var(--danger);
}
.sa-session-edit {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: var(--space-2);
}
.sa-session-edit .input {
  min-width: 0;
  flex: 1;
}
.sa-session strong {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  color: var(--ink);
  font-size: var(--fs-body);
  font-weight: 600;
  line-height: 1.35;
}
.sa-session small {
  overflow: hidden;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sa-side-empty {
  padding: var(--space-3);
  color: var(--ink-3);
  font-size: var(--fs-meta);
  line-height: 1.7;
}
.sa-main {
  position: relative;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: transparent;
}
.sa-stream {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow-y: auto;
  padding: var(--space-5) var(--space-6) var(--space-3);
  scrollbar-width: thin;
}
.sa-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  margin: auto;
  padding: var(--space-6);
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.sa-loading span:last-child {
  margin-left: 4px;
}
.sa-turns {
  max-width: 760px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}
.sa-turn {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
}
.sa-turn-user {
  justify-content: flex-end;
}
.sa-avatar {
  flex: none;
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  border-radius: var(--r-circle);
  background: var(--surface-2);
  color: var(--ink-3);
  font-size: var(--fs-meta);
  font-weight: 600;
}
.sa-avatar.ai {
  background: var(--surface);
  color: var(--ink-3);
}
.sa-avatar.ai img {
  width: 20px;
  height: 20px;
  object-fit: contain;
}
.sa-avatar.user {
  background: linear-gradient(150deg, #f0d9bd, #dcb78c);
  color: #5c4022;
}
.sa-avatar .icon {
  width: 14px;
  height: 14px;
}
.sa-bubble {
  min-width: 0;
  max-width: 78%;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.sa-turn-ai .sa-bubble {
  padding: 12px 14px;
  border: 1px solid var(--white-line, var(--line));
  border-radius: var(--r-xs) var(--r-bubble) var(--r-bubble) var(--r-bubble);
  background: var(--glass-2, var(--surface));
  box-shadow: var(--sh-card);
}
.sa-turn-user .sa-bubble {
  align-items: flex-end;
}
.sa-text {
  margin: 0;
  color: var(--ink);
  font-size: 14px;
  line-height: 1.75;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.sa-turn-user .sa-text {
  padding: 10px 14px;
  border-radius: var(--r-bubble) var(--r-bubble) 6px var(--r-bubble);
  background: linear-gradient(160deg, #178578, #0c5c52);
  color: #fff;
  box-shadow: 0 8px 20px rgba(16, 111, 99, 0.22);
}
.sa-turn-ai .sa-text {
  white-space: normal;
}
.sa-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  margin-top: 8px;
}
.sa-action {
  border: 0;
  background: transparent;
  padding: 2px 6px;
  border-radius: var(--r-sm);
  color: var(--ink-3);
  font-size: 12px;
  cursor: pointer;
}
.sa-action:hover {
  background: var(--glass-ctl);
  color: var(--ink);
}
.sa-stopped {
  color: var(--ink-3);
  font-size: 12px;
}
.sa-caret {
  display: inline-block;
  width: 2px;
  height: 1.05em;
  margin-left: 2px;
  vertical-align: -0.15em;
  background: var(--ai);
  animation: saCaret 0.9s step-end infinite;
}
@keyframes saCaret {
  50% {
    opacity: 0;
  }
}
.sa-thinking {
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.sa-thinking span:last-child {
  margin-left: 4px;
}
.sa-dot {
  width: 4px;
  height: 4px;
  border-radius: var(--r-circle);
  background: var(--ink-3);
  animation: saDot 1.1s infinite ease-in-out;
}
.sa-dot:nth-child(2) {
  animation-delay: 0.16s;
}
.sa-dot:nth-child(3) {
  animation-delay: 0.32s;
}
@keyframes saDot {
  0%,
  70%,
  100% {
    opacity: 0.28;
    transform: translateY(0);
  }
  35% {
    opacity: 1;
    transform: translateY(-2px);
  }
}
.sa-fail {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  color: var(--ink-2);
  font-size: var(--fs-meta);
}
.sa-sources {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}
.sa-source {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 11px;
  border: 1px solid rgba(16, 111, 99, 0.12);
  border-radius: var(--r-sm);
  background: var(--accent-soft);
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-fast) ease;
}
.sa-source:hover {
  background: color-mix(in srgb, var(--accent) 12%, transparent);
}
.sa-source-no {
  flex: none;
  width: 18px;
  height: 18px;
  display: grid;
  place-items: center;
  border-radius: var(--r-xs);
  background: var(--glass-ctl-hover, #fff);
  color: var(--accent);
  font-size: 10px;
  font-weight: 700;
}
.sa-source-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.sa-source-score {
  margin-left: auto;
  flex: none;
  color: var(--accent);
  font-size: 11px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.sa-source b {
  color: var(--ink-2);
  font-size: var(--fs-meta);
  font-weight: 600;
}
.sa-source-copy > span {
  display: -webkit-box;
  overflow: hidden;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  line-height: 1.55;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
.sa-composer-wrap {
  flex: none;
  padding: var(--space-2) var(--space-6) var(--space-3);
  background: transparent;
}
.sa-composer-note {
  max-width: 760px;
  margin: 0 auto var(--space-2);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.sa-composer {
  max-width: 760px;
  margin: 0 auto;
  display: flex;
  align-items: flex-end;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-2) var(--space-2) var(--space-4);
  border: 1px solid color-mix(in srgb, var(--accent) 30%, var(--line-strong));
  border-radius: var(--r-composer);
  background: linear-gradient(
    180deg,
    color-mix(in srgb, var(--surface) 96%, white) 0%,
    color-mix(in srgb, var(--surface-2) 82%, var(--surface) 18%) 100%
  );
  box-shadow:
    inset 0 1px 0 color-mix(in srgb, white 82%, transparent),
    inset 0 -1px 0 color-mix(in srgb, var(--ink) 6%, transparent),
    0 0 0 1px color-mix(in srgb, var(--accent) 6%, transparent),
    0 18px 38px -20px color-mix(in srgb, var(--ink) 40%, transparent),
    0 6px 16px -10px color-mix(in srgb, var(--ink) 16%, transparent);
  backdrop-filter: blur(18px) saturate(1.04);
  transition:
    border-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
}
.sa-composer:focus-within {
  border-color: var(--accent);
  box-shadow:
    inset 0 1px 0 color-mix(in srgb, white 82%, transparent),
    inset 0 -1px 0 color-mix(in srgb, var(--accent) 8%, transparent),
    0 0 0 3px color-mix(in srgb, var(--accent) 14%, transparent),
    0 18px 36px -18px color-mix(in srgb, var(--accent) 34%, transparent);
}
/* 压住全局 body[data-app='ui'] textarea 的边框/底色，避免输入区再套一层灰框 */
body[data-app='ui'][data-style] .sa-composer textarea {
  flex: 1;
  min-width: 0;
  min-height: 0;
  max-height: 152px;
  padding: var(--space-2) 0;
  border: 0;
  border-radius: var(--r-none);
  background: transparent;
  box-shadow: none;
  color: var(--ink);
  font: inherit;
  font-size: 14px;
  line-height: 22px;
  resize: none;
  outline: none;
}
body[data-app='ui'][data-style] .sa-composer textarea:focus,
body[data-app='ui'][data-style] .sa-composer textarea:focus-visible {
  border: 0;
  outline: none;
  box-shadow: none;
}
.sa-composer textarea::placeholder {
  color: var(--ink-4);
}
.sa-send {
  flex: none;
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border: 0;
  border-radius: var(--r-sm);
  background: linear-gradient(160deg, #178578, #0c5c52);
  color: #fff;
  cursor: pointer;
  box-shadow: 0 6px 16px rgba(16, 111, 99, 0.26);
}
.sa-send:disabled {
  background: var(--surface-3);
  color: var(--ink-4);
}
.sa-send .icon {
  width: 14px;
  height: 14px;
  transform: rotate(-45deg);
}
.sa-stop {
  background: var(--surface-3);
  box-shadow: none;
}
.sa-stop-square {
  width: 11px;
  height: 11px;
  border-radius: var(--r-xs);
  background: var(--ink);
}
.sa-jump {
  position: absolute;
  right: 24px;
  bottom: 92px;
  z-index: 3;
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border: 1px solid var(--line);
  border-radius: var(--r-circle);
  background: var(--glass-panel);
  color: var(--ink-2);
  cursor: pointer;
  box-shadow: var(--shadow-1);
}
.sa-jump .icon {
  width: 14px;
  height: 14px;
  transform: rotate(90deg);
}
.sa-note {
  max-width: 760px;
  margin: var(--space-2) auto 0;
  color: var(--ink-4);
  font-size: var(--fs-meta);
  text-align: center;
}
.sa-context {
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border-left: 1px solid var(--line-soft, var(--line));
  background: transparent;
  overflow-y: auto;
}
.sa-context-block {
  padding: var(--space-4);
  border-bottom: 1px solid var(--line-soft, var(--line));
}
.sa-context-block header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}
.sa-context-block h2 {
  margin: 0;
  color: var(--ink);
  font-size: var(--fs-body);
  font-weight: 600;
}
.sa-context-block p {
  margin: var(--space-1) 0 0;
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.sa-context-count {
  min-width: 22px;
  height: 20px;
  display: grid;
  place-items: center;
  border-radius: var(--r-chip);
  background: var(--surface-3);
  color: var(--ink-2);
  font-size: var(--fs-meta);
}
.sa-stat-list {
  display: grid;
  gap: 10px;
  margin: 0;
}
.sa-stat-list div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-size: 12px;
}
.sa-stat-list dt {
  color: var(--ink-3);
}
.sa-stat-list dd {
  margin: 0;
  color: var(--ink);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.sa-context-empty {
  color: var(--ink-3);
  font-size: var(--fs-meta);
  line-height: 1.7;
}
.sa-ask-list {
  display: grid;
  gap: 4px;
}
.sa-ask {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  padding: 10px;
  border: 0;
  border-radius: var(--r-sm);
  background: transparent;
  color: var(--ink-2);
  font-size: 12px;
  line-height: 1.6;
  text-align: left;
  cursor: pointer;
}
.sa-ask:hover {
  background: var(--glass-wash, var(--surface-2));
  color: var(--ink);
}
.sa-ask .icon {
  width: 13px;
  height: 13px;
  margin-left: auto;
  flex: none;
  color: var(--ink-4);
}
.sa-ask:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.sa-scrim {
  position: absolute;
  inset: 0;
  z-index: 20;
  border: 0;
  background: color-mix(in srgb, var(--ink) 28%, transparent);
  backdrop-filter: blur(2px);
}
@media (max-width: 1120px) {
  .sa-workspace {
    grid-template-columns: minmax(0, 1fr);
  }
  .sa-context {
    display: none;
  }
}
@media (max-width: 980px) {
  .sa {
    height: calc(100dvh - var(--header-h) - 24px);
    min-height: 480px;
  }
  .sa-history {
    width: 260px;
  }
  .sa-stream {
    padding: var(--space-4);
  }
  .sa-composer-wrap {
    padding: var(--space-2) var(--space-4) var(--space-3);
  }
  .sa-bubble {
    max-width: 84%;
  }
  .sa-top {
    align-items: flex-start;
    flex-direction: column;
  }
  .sa-top-actions {
    width: 100%;
  }
  .sa-scope {
    flex: 1;
  }
  .sa-scope select {
    width: 100%;
  }
}
@media (prefers-reduced-motion: reduce) {
  .sa-history,
  .sa-composer {
    transition: none;
  }
  .sa-dot,
  .sa-caret {
    animation: none;
  }
}
</style>
