<template>
  <section class="messages-body">
    <div v-if="error" class="callout danger" role="alert">
      <span>系统消息</span>
      <p>{{ error }}</p>
      <button class="btn btn-sm" :disabled="loading" @click="load">
        {{ loading ? '重试中…' : '重试' }}
      </button>
    </div>

    <section v-else class="card messages-card">
      <!--
        卡内标题行：不用 .card-head（历史层给它留了纯白底，
        与玻璃卡片并排会出现「白块 + 玻璃」两层质地）。
        改为自己写标题行，与个人中心等卡内分组标题同一口径。
      -->
      <header class="messages-head">
        <h2>全部消息</h2>
        <div class="messages-tools">
          <span v-if="unreadCount" class="message-unread-count">{{ unreadCount }} 条未读</span>
          <button class="text-btn" :disabled="loading" @click="preferenceOpen = true">
            免打扰设置
          </button>
          <button
            class="btn btn-sm mark-all-btn"
            :disabled="!unreadCount || allMarking || loading"
            @click="markAll"
          >
            {{ allMarking ? '处理中…' : '全部已读' }}
          </button>
        </div>
      </header>

      <div v-if="loading && !rows.length" class="empty-state compact">
        <b>正在加载通知…</b>
      </div>

      <ul v-else-if="rows.length" class="message-list">
        <li v-for="(item, index) in rows" :key="item.id" :class="{ 'is-first': index === 0 }">
          <button
            type="button"
            class="message-item"
            :class="{ 'is-unread': item.unread }"
            @click="openDetail(item)"
          >
            <span class="message-dot" aria-hidden="true"></span>
            <span class="message-body">
              <span class="message-title-row">
                <b class="message-title">{{ item.title }}</b>
                <!-- 未读状态改为「状态点主色 + 标题加粗」表达（去掉装饰性胶囊），
                     但读屏用户拿不到视觉信息，这里补一条纯读屏文本。 -->
                <span class="sr-only">{{ item.unread ? '未读' : '已读' }}</span>
              </span>
              <small class="message-content">{{ item.content || '—' }}</small>
            </span>
            <time class="message-time">{{ formatTime(item.time) }}</time>
          </button>
        </li>
      </ul>

      <div v-else class="empty-state compact">
        <span class="e-ico"><Icon name="bell" /></span>
        <b>暂无消息</b>
      </div>
    </section>

    <Modal
      :open="detailOpen && !announcementId"
      title="系统消息"
      width="560px"
      @update:open="detailOpen = $event"
    >
      <div v-if="active" class="message-detail">
        <h3>{{ active.title }}</h3>
        <div class="message-detail-meta">
          <span class="chip chip-mute">{{ active.kind }}</span>
          <time>{{ formatTime(active.time) }}</time>
        </div>
        <p>{{ active.content || '—' }}</p>
        <button v-if="targetUrl" class="btn btn-sm btn-primary" @click="goTarget">前往处理</button>
      </div>
    </Modal>

    <AnnouncementDetailModal v-model:open="announcementOpen" :announcement-id="announcementId" />

    <NotificationPreferenceModal
      v-model:open="preferenceOpen"
      @saved="toast('免打扰设置已保存', 'ok')"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import Icon from '../../../design/components/Icon.vue'
import Modal from '../../../design/components/Modal.vue'
import AnnouncementDetailModal from '../components/AnnouncementDetailModal.vue'
import NotificationPreferenceModal from '../components/NotificationPreferenceModal.vue'
import { useUi } from '../../../design/composables/ui'
import { loadNotifications, type Notification } from '../../course/api/index'
import { markAllAsRead, getUnreadCount, markAsRead } from '@/features/communication/api/notification'

const { toast, role, unread } = useUi()
const router = useRouter()

const rows = ref<Notification[]>([])
const loading = ref(false)
const error = ref('')
const markingId = ref<Notification['id'] | null>(null)
const allMarking = ref(false)
const active = ref<Notification | null>(null)
const detailOpen = ref(false)
const announcementId = ref<number | string | null>(null)
const announcementOpen = ref(false)
const preferenceOpen = ref(false)

const unreadCount = computed(() => unread.value)

/**
 * 公告/业务通知的跳转目标（L1-09）：后端给的是学生页签路径，
 * 教师账号在教师课程页签同样有 tasks / exams，把 /student/ 改写为 /teacher/。
 */
const targetUrl = computed(() => {
  const url = String(active.value?.actionUrl || '')
  if (!url || url === '/notifications') return ''
  if (role.value === 'teacher' && url.startsWith('/student/')) {
    return url.replace('/student/', '/teacher/')
  }
  return url
})

function goTarget() {
  if (!targetUrl.value) return
  detailOpen.value = false
  void router.push(targetUrl.value)
}

function formatTime(value: string): string {
  return value ? value.replace('T', ' ').slice(0, 16) : '—'
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    rows.value = await loadNotifications(true)
    try {
      const total = Number((await getUnreadCount())?.data)
      if (Number.isFinite(total)) unread.value = Math.max(0, total)
    } catch {
      if (!unread.value) unread.value = rows.value.filter((row) => row.unread).length
    }
  } catch {
    rows.value = []
    error.value = '消息加载失败，请重试'
  } finally {
    loading.value = false
  }
}

async function markRead(item: Notification, quiet = false) {
  if (!item.unread || markingId.value !== null || allMarking.value) return
  markingId.value = item.id
  try {
    await markAsRead(item.id)
    item.unread = false
    unread.value = Math.max(0, unread.value - 1)
    if (!quiet) toast('已标记为已读', 'ok')
  } catch {
    toast('标记已读失败，请重试', 'danger')
  } finally {
    markingId.value = null
  }
}

async function openDetail(item: Notification) {
  active.value = item
  // 公告类通知只带摘要/链接，必须回到公告详情读取全文；其余通知继续用轻量弹窗。
  if (item.announcementId) {
    announcementId.value = item.announcementId
    announcementOpen.value = true
  } else {
    detailOpen.value = true
  }
  await markRead(item, true)
}

async function markAll() {
  if (!unreadCount.value || allMarking.value || markingId.value !== null) return
  allMarking.value = true
  try {
    await markAllAsRead()
    rows.value = rows.value.map((row) => ({ ...row, unread: false }))
    unread.value = 0
    toast('全部消息已标记为已读', 'ok')
  } catch {
    toast('全部已读失败，请重试', 'danger')
  } finally {
    allMarking.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.messages-body {
  display: grid;
  gap: 14px;
}
.callout.danger {
  border-left-color: var(--danger);
}
.callout.danger > span {
  color: var(--danger);
}
/* 卡内标题行：与卡内分组标题同一口径（不用 .card-head 的纯白底块） */
.messages-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 12px;
}
.messages-head h2 {
  margin: 0;
  color: var(--ink);
  font-size: 13px;
  font-weight: 650;
  line-height: 1.3;
}
.messages-tools {
  display: flex;
  flex: none;
  align-items: center;
  gap: 14px;
}
/* 窄屏：标题行与右侧操作换行（.main 是 overflow:clip，
   挤在一行会被裁掉而不是撑出滚动条）。 */
@media (max-width: 900px) {
  .messages-head {
    flex-wrap: wrap;
    row-gap: 8px;
  }
  .messages-tools {
    flex-wrap: wrap;
    row-gap: 6px;
  }
  /* 时间从右侧列挪到正文下方：窄屏右侧留给正文，
     否则正文可用宽度被时间列吃掉一半。 */
  .message-item {
    flex-wrap: wrap;
  }
  .message-time {
    order: 3;
    width: 100%;
    padding-left: 15px;
  }
}
/* 未读计数用普通文字而非彩色胶囊：它是数据不是装饰标签，
   彩色 chip 视觉上更像按钮，与站内「身份色只用于图标与状态点」的纪律冲突 */
.message-unread-count {
  color: var(--ink-3);
  font-size: 12px;
}

/* 消息列表：完全对齐站内主区列表范式（参照工作台的待办队列 / 最近动态）：
   左侧状态点 + 标题（未读加粗）/ 副文本，右侧时间；
   行间用 --line-soft 细分隔线（不是 --line，主区列表一律用 soft），
   标题 12px / 副文本 10.5px（站内主区列表字号口径）。
   此前组件给每条消息套了独立卡片（边框 + 圆角 + 白底 + 悬停描边），
   与站内其它列表割裂成两套观感，现已统一。 */
.message-list {
  margin: 0;
  padding: 0;
  list-style: none;
}
.message-item {
  display: flex;
  width: 100%;
  align-items: flex-start;
  gap: 10px;
  min-height: 46px;
  padding: 9px 0;
  border: 0;
  border-top: 1px solid var(--line-soft);
  background: none;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition: background-color var(--dur-fast) ease;
}
/* 首行无分隔线：判据挂在 <li> 上（.is-first）。
   不能用 .message-item:first-child —— 按钮是每个 <li> 的唯一子元素，
   :first-child 对每一行都成立，结果所有行的分隔线都会消失。 */
.message-list > li.is-first .message-item {
  border-top: 0;
}
.message-item:hover {
  background: var(--surface-2);
}
/* 状态点与首行标题的视觉中线对齐 */
.message-dot {
  width: 5px;
  height: 5px;
  flex: none;
  align-self: flex-start;
  margin-top: 8px;
  border-radius: var(--r-circle);
  background: var(--line-strong);
}
/* 未读：状态点用主色 + 标题加粗，不靠彩色胶囊标签区分 */
.message-item.is-unread .message-dot {
  background: var(--accent);
}
.message-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.message-title-row {
  display: flex;
  min-width: 0;
  align-items: baseline;
  gap: 8px;
}
.message-title {
  overflow: hidden;
  color: var(--ink-2);
  font-size: 13px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.message-item.is-unread .message-title {
  color: var(--ink);
  font-weight: 600;
}
.message-content {
  display: block;
  color: var(--ink-4);
  font-size: 12px;
  line-height: 1.6;
  /* 正文允许换行：消息正文是完整信息，截断成省略号等于丢内容
     （站内通知抽屉的 .notif-main small 同样是可换行的） */
  overflow-wrap: anywhere;
}
.message-time {
  flex: none;
  color: var(--ink-4);
  font-size: 11px;
  white-space: nowrap;
}
.message-detail {
  display: grid;
  gap: 12px;
}
.message-detail h3 {
  margin: 0;
  font-size: 14px;
}
.message-detail-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--ink-2);
  font-size: 12px;
}
.message-detail p {
  margin: 0;
  font-size: 14px;
  line-height: 1.8;
  white-space: pre-wrap;
}
</style>
