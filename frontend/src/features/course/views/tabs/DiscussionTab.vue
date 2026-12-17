<template>
  <section class="discussion" :class="{ 'is-compact': compact }">
    <div v-if="!compact" class="course-tab-bar">
      <div>
        <h2>
          课程讨论 <span class="chip chip-mute">{{ topicsTotal }} 个话题</span>
        </h2>
      </div>
      <div class="course-tab-actions">
        <button
          class="icon-btn"
          :disabled="loading"
          title="刷新"
          aria-label="刷新"
          @click="loadTopics"
        >
          <Icon name="refresh" />
        </button>
        <button class="btn btn-primary" @click="openCreate">发起话题</button>
      </div>
    </div>

    <div v-if="loadError" class="callout">
      <span>加载失败</span>
      <p>{{ loadError }}</p>
    </div>

    <div v-if="isStudent && !compact && (myStats || myStatsError)" class="topic-stats">
      <template v-if="myStats">
        <span class="chip chip-info">
          参与分 {{ myStats.participationScore ?? '—' }} ·
          {{ myStats.participatedTopicCount ?? 0 }}/{{ myStats.topicCount ?? 0 }} 话题
        </span>
        <span class="chip chip-info">
          质量分 {{ myStats.qualityScore ?? '未评分' }} · {{ myStats.scoredPostCount ?? 0 }}/{{
            myStats.postCount ?? 0
          }}
          条已评分
        </span>
        <span
          v-for="component in myStats.gradeComponents"
          :key="component.key || component.name"
          class="chip chip-mute"
        >
          {{ component.name || component.key }} {{ component.weight ?? 0 }}% ·
          {{ component.score ?? '未评分' }}
        </span>
        <span v-if="!myStats.gradeComponents?.length" class="chip chip-mute">未计入成绩方案</span>
      </template>
      <span v-else class="chip chip-warn">
        讨论得分未能加载 <button class="text-btn" @click="loadMyStats">重试</button>
      </span>
    </div>

    <section class="card">
      <header class="card-head">
        <div>
          <h2>{{ chapterFilter ? '本章讨论' : '话题列表' }}</h2>
        </div>
        <div class="filter-row">
          <input
            v-if="!compact"
            v-model="filter.keyword"
            class="input filter-search"
            type="search"
            placeholder="搜索标题或正文…"
            @keyup.enter="searchTopics"
          />
          <button v-if="!compact" class="btn btn-sm" @click="searchTopics">查询</button>
          <button v-else class="btn btn-sm btn-primary" @click="openCreate">发起话题</button>
        </div>
      </header>

      <div class="discussion-scope">
        <button
          v-for="item in scopeOptions"
          :key="item.value"
          class="chip chip-filter"
          :class="{ 'is-active': scope === item.value }"
          @click="setScope(item.value)"
        >
          {{ item.label }}
        </button>
        <button
          class="chip chip-filter"
          :class="{ 'is-active': essenceOnly }"
          @click="toggleEssence"
        >
          精华
        </button>
        <button
          v-for="item in sortOptions"
          :key="item.value"
          class="chip chip-filter"
          :class="{ 'is-active': sort === item.value }"
          @click="setSort(item.value)"
        >
          {{ item.label }}
        </button>
        <select
          v-if="!lockedChapter && chapterOptions.length"
          v-model="chapterScope"
          class="input discussion-chapter-pick"
          aria-label="按章节筛选"
          @change="searchTopics"
        >
          <option value="">全部章节</option>
          <option v-for="chapter in chapterOptions" :key="chapter.id" :value="chapter.id">
            {{ chapter.title }}
          </option>
        </select>
      </div>

      <div v-if="canGovern && stats" class="topic-stats">
        <span class="chip chip-mute">话题 {{ stats.topicCount ?? 0 }}</span>
        <span class="chip chip-mute">回复 {{ stats.postCount ?? 0 }}</span>
        <span class="chip chip-mute">参与 {{ stats.participantCount ?? 0 }} 人</span>
        <span v-if="stats.unrepliedTopicCount" class="chip chip-warn">
          未回复 {{ stats.unrepliedTopicCount }}
        </span>
        <span v-if="stats.scoredPostCount" class="chip chip-accent">
          已评分 {{ stats.scoredPostCount }} · 均分 {{ stats.averageScore }}
        </span>
      </div>

      <ul v-if="topics.length" class="topic-list">
        <li v-for="(topic, index) in topics" :key="rowKey(topic, index)" class="topic-item">
          <span class="topic-avatar" aria-hidden="true">{{ avatarOf(topic) }}</span>
          <div class="topic-main" @click="openDetail(topic)">
            <div class="topic-title-line">
              <span v-if="topic.pinned" class="chip chip-accent">置顶</span>
              <span v-if="topic.essence" class="chip chip-essence">精华</span>
              <span v-if="topic.type === 'QA'" class="chip chip-mute">问答</span>
              <span v-if="topic.closed" class="chip chip-mute">已关闭</span>
              <b class="topic-title">{{ topic.title || '（无标题）' }}</b>
            </div>
            <p class="topic-excerpt">{{ excerpt(topic.content) }}</p>
            <div class="topic-meta">
              <span>{{ topic.authorName || '匿名用户' }}</span>
              <span>{{ fmt(topic.createdAt) || '—' }}</span>
              <span>回复 {{ topic.replyCount ?? 0 }}</span>
              <span>浏览 {{ topic.viewCount ?? 0 }}</span>
            </div>
          </div>
          <button class="text-btn" @click="openDetail(topic)">进入话题</button>
        </li>
      </ul>
      <div v-else-if="loading" class="empty-state compact"><b>正在加载话题…</b></div>
      <div v-else class="empty-state compact">
        <span class="e-ico"><Icon name="message" /></span>
        <b>{{ loadError ? '话题列表未能加载' : '暂无讨论话题' }}</b>
      </div>
      <footer v-if="topicsTotal > 0" class="topic-pager">
        <button class="btn btn-sm" :disabled="page <= 1 || loading" @click="turnPage(page - 1)">
          上一页
        </button>
        <span>第 {{ page }} / {{ pageCount }} 页 · 共 {{ topicsTotal }} 个话题</span>
        <button
          class="btn btn-sm"
          :disabled="page >= pageCount || loading"
          @click="turnPage(page + 1)"
        >
          下一页
        </button>
      </footer>
    </section>

    <!-- 发起话题 -->
    <Modal v-model:open="createOpen" title="发起话题" width="600px">
      <div class="form-grid">
        <label class="field span-2">
          <span>标题 *</span>
          <input
            v-model="createForm.title"
            class="input"
            maxlength="100"
            placeholder="一句话说明讨论什么"
          />
        </label>
        <label class="field">
          <span>类型</span>
          <select v-model="createForm.type" class="input">
            <option value="NORMAL">讨论</option>
            <option value="QA">问答</option>
          </select>
        </label>
        <label class="field">
          <span>所属章节</span>
          <select v-model="createForm.chapterId" class="input">
            <option value="">不关联章节</option>
            <option v-for="chapter in chapterOptions" :key="chapter.id" :value="chapter.id">
              {{ chapter.title }}
            </option>
          </select>
        </label>
        <label class="field span-2">
          <span>正文 *</span>
          <textarea
            v-model="createForm.content"
            class="textarea"
            rows="5"
            placeholder="补充背景与你的观点"
          ></textarea>
        </label>
        <label class="field span-2 discussion-anon">
          <input v-model="createForm.anonymous" type="checkbox" />
          <span>匿名发布</span>
        </label>
      </div>
      <p v-if="formError" class="form-error">{{ formError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="createOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="saving" @click="createTopic">
          {{ saving ? '发布中…' : '发布话题' }}
        </button>
      </template>
    </Modal>

    <!-- 话题详情 -->
    <Modal v-model:open="detailOpen" :title="detail.title || '话题详情'" width="760px">
      <div v-if="canManageTopic(detail)" class="thread-actions">
        <span class="chip" :class="detail.pinned ? 'chip-accent' : 'chip-mute'">
          {{ detail.pinned ? '已置顶' : '未置顶' }}
        </span>
        <button class="text-btn" @click="togglePin">
          {{ detail.pinned ? '取消置顶' : '置顶' }}
        </button>
        <button v-if="canGovern" class="text-btn" @click="toggleTopicEssence">
          {{ detail.essence ? '取消精华' : '设为精华' }}
        </button>
        <button class="text-btn" @click="askToggleClose">
          {{ detail.closed ? '重新打开' : '关闭话题' }}
        </button>
        <button class="text-btn danger" @click="askDeleteTopic">删除话题</button>
      </div>
      <div v-else-if="detail.pinned || detail.essence || detail.closed" class="thread-badges">
        <span v-if="detail.pinned" class="chip chip-accent">置顶</span>
        <span v-if="detail.essence" class="chip chip-essence">精华</span>
        <span v-if="detail.closed" class="chip chip-mute">话题已关闭</span>
      </div>
      <p class="topic-byline">
        {{ detail.authorName || '匿名用户' }} · {{ fmt(detail.createdAt) || '—' }} · 浏览
        {{ detail.viewCount ?? 0 }}
      </p>
      <p v-if="detail.content" class="topic-body">{{ detail.content }}</p>

      <div v-if="detailLoading" class="empty-state compact"><b>正在加载回复…</b></div>
      <ul v-else-if="threadRows.length" class="post-list">
        <li
          v-for="item in threadRows"
          :key="rowKey(item.post, item.post.floor ?? 0)"
          class="post-item"
          :class="{ 'is-nested': item.depth > 0 }"
          :style="{ marginLeft: `${Math.min(item.depth, 3) * 18}px` }"
        >
          <div class="post-head">
            <b>{{ item.post.authorName || item.post.author || '匿名' }}</b>
            <span v-if="item.post.floor" class="chip chip-floor">#{{ item.post.floor }}</span>
            <span v-if="item.depth > 0" class="post-parent">
              回复 {{ item.parentFloor ? `#${item.parentFloor}` : '上一层' }}
            </span>
            <span v-if="item.post.score != null" class="chip chip-accent">
              {{ item.post.score }} 分
            </span>
            <span class="post-time">{{ fmt(item.post.createdAt) }}</span>
          </div>
          <p class="post-content">{{ item.post.content }}</p>
          <div class="post-foot">
            <button class="text-btn" @click="likePost(item.post)">
              {{ item.post.liked ? '取消点赞' : '点赞' }} {{ item.post.likeCount ?? 0 }}
            </button>
            <button v-if="!detail.closed" class="text-btn" @click="replyTo(item.post)">回复</button>
            <button
              v-if="
                !detail.closed && item.post.authorId && Number(item.post.authorId) !== currentUserId
              "
              class="text-btn"
              @click="toggleMention(item.post)"
            >
              {{ isMentioned(item.post) ? '取消提及' : '提及' }}
            </button>
            <button
              v-if="canDeletePost(item.post)"
              class="text-btn danger"
              @click="askDeletePost(item.post)"
            >
              删除
            </button>
            <button v-if="canGovern" class="text-btn" @click="openScore(item.post)">
              {{ item.post.score != null ? '改分' : '评分' }}
            </button>
            <button v-if="!isAuthor(item.post)" class="text-btn" @click="openReport(item.post)">
              举报
            </button>
          </div>
        </li>
      </ul>
      <div v-else class="empty-state compact"><b>还没有回复</b></div>

      <div v-if="replyTarget" class="reply-target">
        <span
          >正在回复 #{{ replyTarget.floor ?? '—' }}
          {{ replyTarget.authorName || replyTarget.author || '匿名' }}</span
        >
        <button class="text-btn" @click="cancelReply">取消</button>
      </div>
      <label class="field span-2 reply-field">
        <span>回复{{ replyTarget ? '该层' : '话题' }}</span>
        <textarea
          ref="replyBox"
          v-model="replyText"
          class="textarea"
          rows="3"
          :disabled="detail.closed"
          :placeholder="detail.closed ? '话题已关闭，不能继续回复' : replyPlaceholder"
        ></textarea>
      </label>
      <details v-if="mentionCandidates.length" class="mention-picker">
        <summary>@ 提及（选填，仅本话题参与者）</summary>
        <div class="mention-chips">
          <button
            v-for="candidate in mentionCandidates"
            :key="candidate.id"
            class="chip chip-filter"
            :class="{ 'is-active': selectedMentionIds.includes(candidate.id) }"
            @click="toggleCandidate(candidate.id)"
          >
            {{ candidate.label }}
          </button>
        </div>
      </details>
      <p v-if="selectedMentionIds.length" class="mention-hint">
        已选择 {{ selectedMentionIds.length }} 人，发表回复后会发送 @ 提醒
      </p>
      <p v-if="detailError" class="form-error">{{ detailError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="detailOpen = false">关闭</button>
        <button
          class="btn btn-primary"
          :disabled="replyLoading || detail.closed"
          @click="sendReply"
        >
          {{ replyLoading ? '发送中…' : '发表回复' }}
        </button>
      </template>
    </Modal>

    <!-- 教师评分（V51） -->
    <Modal v-model:open="scoreOpen" title="回复评分" width="420px">
      <p class="modal-hint">
        评分
        0-100，作为成绩方案「讨论质量」来源的均分；是否计入总评与权重由任课教师在「成绩方案」中配置，未评分不按
        0。
      </p>
      <label class="field span-2">
        <span>分数 *</span>
        <input v-model="scoreValue" class="input" type="number" min="0" max="100" step="1" />
      </label>
      <p v-if="scoreError" class="form-error">{{ scoreError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="scoreOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="scoring" @click="submitScore">
          {{ scoring ? '保存中…' : '保存评分' }}
        </button>
      </template>
    </Modal>

    <!-- 举报回复（阶段 2-④） -->
    <Modal v-model:open="reportOpen" title="举报回复" width="460px">
      <p class="modal-hint">举报将进入管理员审核队列；请如实填写理由，恶意举报可能影响账号使用。</p>
      <label class="field span-2">
        <span>举报理由（选填，最多 500 字）</span>
        <textarea
          v-model="reportReason"
          class="textarea"
          rows="3"
          maxlength="500"
          placeholder="例如：人身攻击、广告引流、与课程无关"
        ></textarea>
      </label>
      <p v-if="reportError" class="form-error">{{ reportError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="reportOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="reportSaving" @click="submitReport">
          {{ reportSaving ? '提交中…' : '提交举报' }}
        </button>
      </template>
    </Modal>

    <!-- 确认（关闭话题 / 删除回复） -->
    <Modal v-model:open="confirm.open" :title="confirm.title" width="460px">
      <p class="modal-text">{{ confirm.text }}</p>
      <p v-if="confirm.note" class="modal-hint">{{ confirm.note }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="confirm.open = false">取消</button>
        <button class="btn btn-danger" :disabled="confirm.busy" @click="runConfirm">确定</button>
      </template>
    </Modal>
  </section>
  <CapabilityPanel
    title="讨论管理"
    :course-id="props.courseId"
    :action-ids="['discussion-accept', 'wordcloud', 'rules-get', 'rules-set', 'rules-check']"
  />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, nextTick, reactive, ref, watch } from 'vue'
import Modal from '../../../../design/components/Modal.vue'
import Icon from '../../../../design/components/Icon.vue'
import { useUi } from '../../../../design/composables/ui'
import type { Role } from '../../../../app/navigation/nav'
import { useAuthStore } from '@/shared/stores/auth'
import discussionApi, {
  getCourseStats,
  getMyStats,
  normalizeDiscussionPost,
  normalizeDiscussionTopic,
  scorePost,
  type CourseDiscussionStats,
  type DiscussionLikeResult,
  type MyDiscussionStats,
} from '@/features/communication/api/discussion'
import chapterApi from '@/features/course/api/chapter'
import { pickList, readTotal, unwrap } from '@/shared/utils/response'
import { buildDiscussionThread } from '@/features/course/utils/discussionThread'
import logger from '@/shared/utils/logger'

interface Row {
  id?: number | string
  title?: string
  content?: string
  authorId?: number | string
  authorName?: string
  author?: string
  createdAt?: string
  replyCount?: number
  likeCount?: number
  pinned?: boolean
  essence?: boolean
  closed?: boolean
  liked?: boolean
  floor?: number
  parentId?: number | string | null
  mentionUserIds?: number[] | null
  [key: string]: unknown
}

interface MentionCandidate {
  id: number
  label: string
}

const props = withDefaults(
  defineProps<{
    courseId: number
    role?: Role
    /** 嵌在章节学习页右栏时：去掉页头，只看本章，发起的话题默认挂到本章 */
    compact?: boolean
    /** 锁定章节：传入后列表只显示该章话题，且不提供章节切换 */
    chapterId?: number | string | null
    /** 深链：进入后直接打开该话题（课程页签用 ?topic= 传入） */
    topicId?: number | string | null
  }>(),
  { role: 'teacher', compact: false, chapterId: null, topicId: null },
)
const { toast } = useUi()
const auth = useAuthStore()
const currentUserId = computed(() => Number(auth.userId) || null)
/** 学生本人讨论得分：只在学生课程页签展示（学习页右栏空间不足）。 */
const isStudent = computed(() => props.role === 'student')
/** 置顶 / 关闭 / 加精 / 删除他人内容：本课程教师或管理员。 */
const canGovern = computed(() => props.role === 'teacher' || props.role === 'admin')
function isAuthor(row: Row): boolean {
  return currentUserId.value != null && Number(row.authorId) === currentUserId.value
}
function canManageTopic(row: Row): boolean {
  return canGovern.value || isAuthor(row)
}
function canDeletePost(post: Row): boolean {
  return canGovern.value || isAuthor(post)
}
function avatarOf(topic: Row): string {
  return String(topic.authorName || '匿').slice(0, 1)
}

const topics = ref<Row[]>([])
const loading = ref(false)
const loadError = ref('')
const filter = reactive({ keyword: '' })
type ScopeKey = '' | 'MINE' | 'PARTICIPATED' | 'TEACHER'
const scope = ref<ScopeKey>('')
const essenceOnly = ref(false)
const sort = ref<'' | 'HOT' | 'UNREPLIED'>('')
const scopeOptions = [
  { value: '', label: '全部' },
  { value: 'MINE', label: '我的话题' },
  { value: 'PARTICIPATED', label: '我参与' },
  { value: 'TEACHER', label: '教师' },
] as const
const sortOptions = [
  { value: 'HOT', label: '最热' },
  { value: 'UNREPLIED', label: '未回复' },
] as const
const page = ref(1)
const size = 20
const topicsTotal = ref(0)
const pageCount = computed(() => Math.max(1, Math.ceil(topicsTotal.value / size)))
const stats = ref<CourseDiscussionStats | null>(null)
const myStats = ref<MyDiscussionStats | null>(null)
const myStatsError = ref(false)
const scoreOpen = ref(false)
const scoring = ref(false)
const scoreError = ref('')
const scoreTarget = ref<Row | null>(null)
const scoreValue = ref('')

const lockedChapter = computed(() => props.chapterId != null && props.chapterId !== '')
const chapterScope = ref<number | string>('')
/** 列表的章节过滤：学习页右栏锁定本章，课程页签里由下拉切换 */
const chapterFilter = computed(() => (lockedChapter.value ? props.chapterId : chapterScope.value))
const chapterOptions = ref<Array<{ id: number | string; title: string }>>([])

const createOpen = ref(false)
const saving = ref(false)
const formError = ref('')
const createForm = reactive({
  title: '',
  content: '',
  type: 'NORMAL',
  anonymous: false,
  chapterId: '' as '' | number,
})

const detailOpen = ref(false)
const detailLoading = ref(false)
const detailError = ref('')
const detail = reactive<Row>({})
const posts = ref<Row[]>([])
const currentTopicId = ref<number | string | null>(null)
const replyText = ref('')
const replyLoading = ref(false)
const replyBox = ref<HTMLTextAreaElement | null>(null)
const replyTarget = ref<Row | null>(null)
const selectedMentionIds = ref<number[]>([])
const replyPlaceholder = computed(() =>
  detail.closed
    ? '话题已关闭，不能继续回复'
    : replyTarget.value
      ? `回复 #${replyTarget.value.floor ?? '—'} ${replyTarget.value.authorName || replyTarget.value.author || ''}`
      : '写下你的看法',
)

/** 后端平铺回复 → 楼中楼展示；父回复已隐藏/不存在时按顶层兜底。 */
const threadRows = computed(() => buildDiscussionThread(posts.value))

/** 提及候选：本话题楼主与已回复者。避开当前用户，后端仍会二次校验课程成员。 */
const mentionCandidates = computed<MentionCandidate[]>(() => {
  const seen = new Set<number>()
  const result: MentionCandidate[] = []
  const push = (id: unknown, name: unknown, labelPrefix: string) => {
    const numeric = Number(id)
    if (!Number.isFinite(numeric) || numeric === currentUserId.value || seen.has(numeric)) return
    seen.add(numeric)
    result.push({
      id: numeric,
      label: `${labelPrefix}${String(name || '匿名')}`,
    })
  }
  push(detail.authorId ?? detail.creatorId, detail.authorName || detail.author, '楼主 ')
  for (const post of posts.value) {
    push(post.authorId, post.authorName || post.author, post.floor ? `#${post.floor} ` : '')
  }
  return result
})

const reportOpen = ref(false)
const reportPostId = ref<number | string | null>(null)
const reportReason = ref('')
const reportSaving = ref(false)
const reportError = ref('')

const confirm = reactive({
  open: false,
  title: '确认',
  text: '',
  note: '',
  busy: false,
  action: null as null | (() => Promise<void>),
})

function rowKey(row: Row, index: number): string {
  return String(row.id ?? index)
}

function excerpt(value?: string): string {
  const text = String(value || '')
    .replace(/\s+/g, ' ')
    .trim()
  if (!text) return '（无正文）'
  return text.length > 90 ? `${text.slice(0, 90)}…` : text
}

function fmt(value?: string): string {
  if (!value) return ''
  const date = new Date(String(value))
  if (Number.isNaN(date.getTime())) return String(value)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(
    date.getHours(),
  )}:${pad(date.getMinutes())}`
}

async function loadTopics() {
  if (!props.courseId) return
  loading.value = true
  loadError.value = ''
  try {
    const params: {
      keyword?: string
      page: number
      size: number
      scope?: 'MINE' | 'PARTICIPATED' | 'TEACHER'
      essence?: boolean
      sort?: string
      chapterId?: number | string
    } = { page: page.value, size }
    if (filter.keyword.trim()) params.keyword = filter.keyword.trim()
    if (scope.value) params.scope = scope.value
    if (essenceOnly.value) params.essence = true
    if (sort.value) params.sort = sort.value
    if (chapterFilter.value) params.chapterId = chapterFilter.value
    const body = unwrap(await discussionApi.getTopics(props.courseId, params))
    const rows = pickList<Row>(body).map(
      (row) => normalizeDiscussionTopic(row as DiscussionTopic) as unknown as Row,
    )
    topics.value = rows
    topicsTotal.value = readTotal(body, rows.length)
    if (canGovern.value) void loadStats()
  } catch (error) {
    logger.error('加载话题列表失败', error)
    topics.value = []
    topicsTotal.value = 0
    loadError.value = '话题列表加载失败，请检查网络后重试'
  } finally {
    loading.value = false
  }
}

function searchTopics() {
  page.value = 1
  void loadTopics()
}

function setScope(value: ScopeKey) {
  if (scope.value === value) return
  scope.value = value
  searchTopics()
}

function toggleEssence() {
  essenceOnly.value = !essenceOnly.value
  searchTopics()
}

/** 最热 / 未回复是单选开关：再点一次回到默认（最新回复在前）。 */
function setSort(value: 'HOT' | 'UNREPLIED') {
  sort.value = sort.value === value ? '' : value
  searchTopics()
}

/** 章节下拉的选项：只列已发布章节；接口返回平铺或两级树都能吃。 */
/** 教师端统计条：失败不打扰列表（统计是辅助读数）。 */
async function loadStats() {
  if (!props.courseId || !canGovern.value) return
  try {
    stats.value = unwrap<CourseDiscussionStats>(await getCourseStats(props.courseId)) ?? null
  } catch {
    stats.value = null
  }
}

/** 学生本人讨论得分：失败只标记本地错误，不影响话题列表。 */
async function loadMyStats() {
  if (!props.courseId || !isStudent.value) return
  myStatsError.value = false
  try {
    myStats.value = unwrap<MyDiscussionStats>(await getMyStats(props.courseId)) ?? null
  } catch (error) {
    logger.error('加载讨论得分失败', error)
    myStats.value = null
    myStatsError.value = true
  }
}

function openScore(post: Row) {
  scoreTarget.value = post
  scoreValue.value = post.score != null ? String(post.score) : ''
  scoreError.value = ''
  scoreOpen.value = true
}

async function submitScore() {
  if (scoring.value || !scoreTarget.value?.id) return
  const value = Number(scoreValue.value)
  if (!Number.isFinite(value) || value < 0 || value > 100) {
    scoreError.value = '分数需在 0-100 之间'
    return
  }
  scoring.value = true
  scoreError.value = ''
  try {
    const body = unwrap(await scorePost(scoreTarget.value.id, value))
    const updated = (body ?? {}) as Record<string, unknown>
    if (updated.score != null) scoreTarget.value.score = Number(updated.score)
    scoreOpen.value = false
    toast('评分已保存', 'ok')
    void loadStats()
  } catch (error) {
    scoreError.value = error instanceof Error ? error.message : '评分失败，请重试'
  } finally {
    scoring.value = false
  }
}

async function loadChapters() {
  try {
    const body = unwrap(await chapterApi.getChapters(props.courseId))
    const options: Array<{ id: number | string; title: string }> = []
    const walk = (rows: Array<Record<string, unknown>>) =>
      rows.forEach((row) => {
        if (row.isPublished === false) return
        options.push({ id: Number(row.id), title: String(row.title || `章节 ${row.id}`) })
        if (Array.isArray(row.children)) walk(row.children as Array<Record<string, unknown>>)
      })
    walk(pickList<Record<string, unknown>>(body))
    chapterOptions.value = options
  } catch {
    chapterOptions.value = []
  }
}

function turnPage(next: number) {
  const target = Math.min(Math.max(1, next), pageCount.value)
  if (target === page.value) return
  page.value = target
  void loadTopics()
}

function openCreate() {
  formError.value = ''
  createForm.title = ''
  createForm.content = ''
  createForm.type = 'NORMAL'
  createForm.anonymous = false
  createForm.chapterId = lockedChapter.value ? Number(props.chapterId) : ''
  createOpen.value = true
}

async function createTopic() {
  if (!createForm.title.trim() || !createForm.content.trim()) {
    formError.value = '请填写标题与正文'
    return
  }
  saving.value = true
  try {
    await discussionApi.createTopic({
      courseId: props.courseId,
      title: createForm.title.trim(),
      content: createForm.content.trim(),
      type: createForm.type,
      anonymous: createForm.anonymous || undefined,
      chapterId: createForm.chapterId === '' ? undefined : createForm.chapterId,
    })
    toast('话题已发布', 'ok')
    createOpen.value = false
    // 列表正按别的章节筛选时，新话题会被滤掉；把筛选切到它所属的章节，让人看得到刚发的内容
    if (!lockedChapter.value && createForm.chapterId !== '')
      chapterScope.value = createForm.chapterId
    page.value = 1
    await loadTopics()
    if (isStudent.value) void loadMyStats()
  } catch (error) {
    formError.value = '发布失败，请稍后重试'
    logger.error('发布话题失败', error)
  } finally {
    saving.value = false
  }
}

async function openDetail(topic: Row) {
  currentTopicId.value = topic.id as number | string
  Object.assign(detail, topic)
  detailError.value = ''
  posts.value = []
  replyText.value = ''
  replyTarget.value = null
  selectedMentionIds.value = []
  detailOpen.value = true
  detailLoading.value = true
  try {
    const body = unwrap(await discussionApi.getTopicDetail(topic.id as number | string)) as {
      topic?: Row
      posts?: unknown
    }
    if (body?.topic) Object.assign(detail, normalizeDiscussionTopic(body.topic as DiscussionTopic))
    posts.value = pickList<Row>(body?.posts).map(
      (row) => normalizeDiscussionPost(row as DiscussionPost) as unknown as Row,
    )
  } catch (error) {
    logger.error('加载话题详情失败', error)
    detailError.value = '话题详情加载失败，请稍后重试'
  } finally {
    detailLoading.value = false
  }
}

async function sendReply() {
  if (!replyText.value.trim()) {
    detailError.value = '请输入回复内容'
    return
  }
  replyLoading.value = true
  detailError.value = ''
  try {
    await discussionApi.replyTopic(currentTopicId.value as number | string, {
      content: replyText.value.trim(),
      parentId: replyTarget.value?.id ?? null,
      mentionUserIds: selectedMentionIds.value,
    })
    toast('回复成功', 'ok')
    replyText.value = ''
    replyTarget.value = null
    selectedMentionIds.value = []
    await openDetail({ id: currentTopicId.value } as Row)
    if (isStudent.value) void loadMyStats()
  } catch (error) {
    detailError.value = '回复失败，请稍后重试'
    logger.error('回复话题失败', error)
  } finally {
    replyLoading.value = false
  }
}

function replyTo(post: Row) {
  replyTarget.value = post
  replyText.value = ''
  selectedMentionIds.value = []
  detailError.value = ''
  void nextTick(() => replyBox.value?.focus())
}

function cancelReply() {
  replyTarget.value = null
}

function isMentioned(post: Row): boolean {
  return selectedMentionIds.value.includes(Number(post.authorId))
}

function toggleCandidate(userId: number) {
  const index = selectedMentionIds.value.indexOf(userId)
  if (index >= 0) {
    selectedMentionIds.value.splice(index, 1)
  } else {
    selectedMentionIds.value.push(userId)
  }
}

function toggleMention(post: Row) {
  const userId = Number(post.authorId)
  if (Number.isFinite(userId) && userId !== currentUserId.value) toggleCandidate(userId)
}

async function likePost(post: Row) {
  try {
    const result = unwrap(
      await discussionApi.likePost(post.id as number | string),
    ) as unknown as DiscussionLikeResult
    post.liked = result.liked
    post.likeCount = result.likeCount ?? post.likeCount
    toast(result.liked ? '已点赞' : '已取消点赞', 'ok')
  } catch (error) {
    toast('点赞失败', 'danger')
    logger.error('点赞失败', error)
  }
}

async function togglePin() {
  if (!currentTopicId.value) return
  try {
    const next = !detail.pinned
    await discussionApi.pinTopic(currentTopicId.value, next)
    detail.pinned = next
    toast(next ? '已置顶' : '已取消置顶', 'ok')
    await loadTopics()
  } catch (error) {
    toast('置顶操作失败', 'danger')
    logger.error('置顶操作失败', error)
  }
}

async function toggleTopicEssence() {
  if (!currentTopicId.value) return
  try {
    const next = !detail.essence
    await discussionApi.markEssence(currentTopicId.value, next)
    detail.essence = next
    toast(next ? '已设为精华' : '已取消精华', 'ok')
    await loadTopics()
  } catch (error) {
    toast('精华操作失败', 'danger')
    logger.error('精华操作失败', error)
  }
}

function askDeleteTopic() {
  confirm.title = '删除话题'
  confirm.text = '确定删除整个话题？话题下的全部回复与点赞将一并清除，且不可恢复。'
  confirm.note = '仅话题作者、本课程教师或管理员可删除'
  confirm.action = async () => {
    try {
      await discussionApi.deleteTopic(currentTopicId.value as number | string)
      toast('话题已删除', 'ok')
      confirm.open = false
      detailOpen.value = false
      await loadTopics()
    } catch (error) {
      toast('删除话题失败', 'danger')
      logger.error('删除话题失败', error)
    }
  }
  confirm.open = true
}

function askToggleClose() {
  confirm.title = detail.closed ? '重新打开话题' : '关闭话题'
  confirm.text = detail.closed
    ? '重新打开后学生可以继续回复。'
    : '关闭后学生将无法继续回复，已有回复仍可查看。'
  confirm.note = '话题状态可随时切换'
  confirm.action = async () => {
    try {
      // 关闭与重开是两个端点：重开必须真的落到服务端，不能只翻转本地状态
      if (detail.closed) {
        await discussionApi.reopenTopic(currentTopicId.value as number | string)
      } else {
        await discussionApi.closeTopic(currentTopicId.value as number | string)
      }
      detail.closed = !detail.closed
      toast(detail.closed ? '话题已关闭' : '话题已重新打开', 'ok')
      confirm.open = false
      await loadTopics()
    } catch (error) {
      toast('操作失败', 'danger')
      logger.error('关闭话题失败', error)
    }
  }
  confirm.open = true
}

function openReport(post: Row) {
  reportPostId.value = post.id ?? null
  reportReason.value = ''
  reportError.value = ''
  reportOpen.value = true
}

async function submitReport() {
  if (reportPostId.value == null) return
  reportSaving.value = true
  reportError.value = ''
  try {
    const reason = reportReason.value.trim()
    await discussionApi.reportPost(reportPostId.value, reason || undefined)
    toast('举报已提交，等待管理员处理', 'ok')
    reportOpen.value = false
  } catch (error) {
    reportError.value = error instanceof Error ? error.message : '举报提交失败'
  } finally {
    reportSaving.value = false
  }
}

function askDeletePost(post: Row) {
  confirm.title = '删除回复'
  confirm.text = '确定删除这条回复？删除后不可恢复。'
  confirm.note = ''
  confirm.action = async () => {
    try {
      await discussionApi.deletePost(post.id as number | string)
      toast('已删除', 'ok')
      confirm.open = false
      await openDetail({ id: currentTopicId.value } as Row)
    } catch (error) {
      toast('删除失败', 'danger')
      logger.error('删除帖子失败', error)
    }
  }
  confirm.open = true
}

async function runConfirm() {
  if (!confirm.action) return
  confirm.busy = true
  try {
    await confirm.action()
    confirm.action = null
  } finally {
    confirm.busy = false
  }
}

watch(
  () => [props.courseId, props.chapterId],
  () => {
    page.value = 1
    void loadTopics()
    if (isStudent.value) void loadMyStats()
  },
  { immediate: true },
)
void loadChapters()
watch(
  () => props.topicId,
  (id) => {
    if (id != null && id !== '') void openDetail({ id } as Row)
  },
  { immediate: true },
)
</script>

<style scoped>
.discussion {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.filter-search {
  height: 34px;
  width: 220px;
}
.topic-list,
.post-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.topic-pager {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 12px;
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-3);
}
.topic-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--surface-2);
}
.topic-avatar {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  flex: none;
  margin-top: 2px;
  border-radius: var(--r-circle);
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 13px;
  font-weight: 600;
}
.discussion-chapter-pick {
  width: auto;
  min-width: 120px;
  height: 26px;
  padding: 0 8px;
  font-size: 12px;
}
.discussion-anon {
  flex-direction: row;
  align-items: center;
  gap: 8px;
}
.discussion-anon input {
  width: auto;
}
.topic-byline {
  margin: 0 0 10px;
  color: var(--ink-3);
  font-size: 12px;
}
.discussion.is-compact {
  gap: 0;
}
.discussion.is-compact .card {
  padding: 0;
  border: 0;
  box-shadow: none;
  background: transparent;
}
.topic-main {
  flex: 1;
  min-width: 0;
  cursor: pointer;
}
.topic-title-line {
  display: flex;
  align-items: center;
  gap: 6px;
}
.topic-title {
  font-size: 14px;
  font-weight: 600;
}
.topic-excerpt {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-2);
}
.discussion-scope {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.chip-essence {
  color: var(--warn);
  background: var(--warn-soft);
  border-color: color-mix(in srgb, var(--warn) 32%, transparent);
}
.chip-floor {
  color: var(--ink-3);
  border-color: var(--line);
  background: transparent;
}
.post-item.is-nested {
  border-left: 2px solid var(--accent);
  background: var(--surface-2);
}
.post-parent {
  font-size: 12px;
  color: var(--ink-3);
}
.reply-target {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 14px;
  padding: 8px 10px;
  border: 1px dashed var(--line);
  border-radius: var(--r-md);
  font-size: 12px;
  color: var(--ink-2);
}
.mention-picker {
  margin-top: 8px;
  font-size: 12px;
}
.mention-picker summary {
  cursor: pointer;
  color: var(--ink-2);
}
.mention-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}
.mention-hint {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--ink-3);
}
.topic-stats {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.topic-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 6px;
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-3);
}
.thread-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.thread-badges {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.topic-body {
  margin: 0 0 14px;
  font-size: 14px;
  line-height: 1.8;
  color: var(--ink-2);
}
.post-item {
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--surface-2);
}
.post-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
}
.post-head b {
  font-size: 12px;
}
.post-time {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-3);
}
.post-content {
  margin: 5px 0 6px;
  font-size: 12px;
  line-height: 1.7;
}
.post-foot {
  display: flex;
  gap: 12px;
}
.reply-field {
  margin-top: 14px;
}
</style>
