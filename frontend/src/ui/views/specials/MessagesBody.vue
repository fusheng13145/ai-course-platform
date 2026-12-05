<template>
  <section class="messages-body">
    <div v-if="error" class="callout danger" role="alert">
      <span>系统消息</span>
      <p>{{ error }}</p>
      <button class="btn btn-sm" :disabled="loading" @click="load">
        {{ loading ? '重试中…' : '重试' }}
      </button>
    </div>

    <section v-else class="card table-card">
      <header class="card-head">
        <div>
          <h2>全部消息</h2>
        </div>
        <div class="filter-row message-tools">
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
            <div class="message-main">
              <span class="message-title-row">
                <b class="message-title">{{ item.title }}</b>
                <!-- 未读状态改为「状态点主色 + 标题加粗」表达（去掉装饰性胶囊），
                     但读屏用户拿不到视觉信息，这里补一条纯读屏文本。 -->
                <span class="sr-only">{{ item.unread ? '未读' : '已读' }}</span>
              </span>
              <span class="message-content">{{ item.content || '—' }}</span>
              <small class="cell-sub">{{ formatTime(item.time) }}</small>
            </div>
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
import Icon from '../../components/Icon.vue'
import Modal from '../../components/Modal.vue'
import AnnouncementDetailModal from '../../components/AnnouncementDetailModal.vue'
import NotificationPreferenceModal from '../../components/NotificationPreferenceModal.vue'
import { useUi } from '../../composables/ui'
import { loadNotifications, type Notification } from '../../data/api'
import { markAllAsRead, markAsRead } from '@/api/notification'

const { toast } = useUi()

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

const unreadCount = computed(() => rows.value.filter((row) => row.unread).length)

function formatTime(value: string): string {
  return value ? value.replace('T', ' ').slice(0, 16) : '—'
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    rows.value = await loadNotifications(true)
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
.message-tools {
  width: auto;
  justify-content: flex-end;
  align-items: center;
  gap: 14px;
}
/* 未读计数用普通文字而非彩色胶囊：它是数据不是装饰标签，
   彩色 chip 视觉上更像按钮，与站内「身份色只用于图标与状态点」的纪律冲突 */
.message-unread-count {
  color: var(--ink-3);
  font-size: 12px;
}

/* 消息列表：站内统一的「卡片内列表行」口径——
   行与行之间只留 1px 分隔线，不给每条消息套独立卡片。
   此前组件给 .message-item 写了边框 + 圆角 + 白底 + 悬停描边，
   与站内其它列表割裂成两套观感；app.css 里的同名旧规则也已失效删除，
   现在这套样式只有这一份实现。 */
.message-list {
  display: flex;
  flex-direction: column;
}
.message-item {
  display: flex;
  width: 100%;
  align-items: flex-start;
  gap: 9px;
  padding: var(--space-3) 0;
  /* 四条边分开写：border 简写会把 border-top 一并重置，
     同一规则里再写 border-top 会被编译顺序吃掉，分隔线就整条消失。 */
  border-top: 1px solid var(--line);
  border-right: 0;
  border-bottom: 0;
  border-left: 0;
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
/* 状态点与首行标题的视觉中线对齐：
   用 flex 对齐到首行，而不是靠固定 margin-top 猜位置
   （原 margin-top: 6px 是按 12px 标题算的，换字号后就会偏）。 */
.message-dot {
  width: 5px;
  height: 5px;
  flex: none;
  align-self: flex-start;
  margin-top: 7px;
  border-radius: var(--r-circle);
  background: var(--line-strong);
}
/* 未读：状态点用主色 + 标题加粗，不靠彩色胶囊标签区分 */
.message-item.is-unread .message-dot {
  background: var(--accent);
}
.message-main {
  flex: 1;
  min-width: 0;
}
.message-title-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: baseline;
}
.message-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--ink-2);
}
.message-item.is-unread .message-title {
  color: var(--ink);
  font-weight: 600;
}
.message-content {
  display: block;
  margin: 2px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--ink-3);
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
