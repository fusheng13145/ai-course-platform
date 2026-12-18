<template>
  <div v-if="notifOpen" class="notif-layer" @click.self="notifOpen = false">
    <aside class="notif-drawer" role="dialog" aria-modal="true" aria-label="通知">
      <header>
        <div>
          <h2>
            通知 <span>{{ unread }}</span>
          </h2>
        </div>
        <button class="icon-btn" aria-label="关闭通知" @click="notifOpen = false">
          <Icon name="x" />
        </button>
      </header>
      <div class="notif-tools">
        <button class="text-btn" :disabled="marking || !rows.length" @click="markAllRead">
          {{ marking ? '处理中…' : '全部已读' }}
        </button>
      </div>
      <p v-if="loadError" class="notif-empty">{{ loadError }}</p>
      <p v-else-if="!rows.length" class="notif-empty">暂无通知</p>
      <ul v-else class="notif-list">
        <li v-for="(item, index) in rows" :key="index">
          <button
            type="button"
            class="notif-item"
            :class="{ 'is-unread': item.unread }"
            @click="openItem(item)"
          >
            <span class="notif-item-dot"></span>
            <span class="notif-main">
              <b>{{ item.title }}</b>
              <small>{{ item.meta }}</small>
            </span>
            <time>{{ item.time }}</time>
          </button>
        </li>
      </ul>
      <button class="btn btn-ghost btn-block" @click="openCenter">打开系统消息</button>
    </aside>
  </div>

  <AnnouncementDetailModal v-model:open="announcementOpen" :announcement-id="announcementId" />
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import Icon from '../../../design/components/Icon.vue'
import AnnouncementDetailModal from './AnnouncementDetailModal.vue'
import { useUi } from '../../../design/composables/ui'
import { loadNotifications } from '../../course/api/index'
import { getNotificationsSince, getUnreadCount, markAllAsRead, markAsRead } from '@/features/communication/api/notification'
import { on } from '@/shared/utils/websocket'

interface Row {
  id: number | string
  title: string
  meta: string
  time: string
  unread: boolean
  announcementId?: number
  actionUrl?: string
}

const { role, notifOpen, unread, toast } = useUi()
const router = useRouter()
const live = ref<Row[]>([])
const loadError = ref('')
const marking = ref(false)
const announcementId = ref<number | null>(null)
const announcementOpen = ref(false)

const rows = computed<Row[]>(() => live.value)
// 已见最大通知 id：WS 断线期间漏掉的消息，下次打开抽屉用 /notifications/since 补齐。
let lastSeenId = 0
let replaying = false
let unsubscribe: (() => void) | null = null

interface ApiNotificationLike {
  id?: number | string
  title?: string
  content?: string
  time?: string
  createdAt?: string
  unread?: boolean
  isRead?: boolean
  kind?: string
  announcementId?: number
  relatedId?: number
  relatedType?: string
  actionUrl?: string
}

function toRow(raw: ApiNotificationLike): Row {
  const isAnnouncement = raw.relatedType === 'ANNOUNCEMENT'
  return {
    id: raw.id ?? '',
    title: raw.title || '',
    meta: raw.content || raw.kind || '',
    time: raw.time || raw.createdAt || '',
    // 列表接口给 unread，/since 原始通知给 isRead；两者都缺省按未读展示。
    unread: raw.unread ?? (raw.isRead === undefined ? true : raw.isRead === false),
    announcementId: raw.announcementId ?? (isAnnouncement ? raw.relatedId : undefined),
    actionUrl: raw.actionUrl,
  }
}

function rememberId(id: number | string) {
  const numeric = Number(id)
  if (Number.isFinite(numeric)) lastSeenId = Math.max(lastSeenId, numeric)
}

async function replaySince() {
  if (replaying || lastSeenId <= 0) return
  replaying = true
  try {
    const cursor = (await getNotificationsSince(lastSeenId, 50)).data
    for (const item of cursor.notifications as unknown as ApiNotificationLike[]) {
      const id = Number(item.id)
      if (live.value.some((row) => Number(row.id) === id)) continue
      rememberId(item.id ?? 0)
      live.value.unshift(toRow(item))
      if (item.isRead === false || item.unread === true) unread.value += 1
    }
    lastSeenId = Math.max(lastSeenId, Number(cursor.latestId) || lastSeenId)
  } catch {
    // 补拉失败不阻断抽屉使用：下一次打开会重试，仍以服务端列表为准
  } finally {
    replaying = false
  }
}

async function refreshUnreadCount() {
  try {
    const total = Number((await getUnreadCount())?.data)
    if (Number.isFinite(total)) unread.value = Math.max(0, total)
  } catch {
    // 计数接口失败时保留当前值，不阻断通知列表使用
  }
}

watch(
  () => notifOpen.value,
  (open) => {
    if (open) {
      void (async () => {
        await replaySince()
        await refreshUnreadCount()
      })()
    }
  },
)

onMounted(async () => {
  try {
    const list = await loadNotifications(true)
    live.value = list.map((item) => {
      rememberId(item.id)
      return toRow(item)
    })
    unread.value = live.value.filter((item) => item.unread).length
  } catch {
    live.value = []
    unread.value = 0
    loadError.value = '通知加载失败，请重试'
  }
  // 未读总数以服务端为准（首屏列表只有 20 条，不能拿当前页条数当全局总数）。
  await refreshUnreadCount()
  // 在线推送即时进列表；断线由上面的 /since 游标兜底。
  unsubscribe = on('notification.new', (data) => {
    const id = Number((data as { id?: number | string }).id)
    if (!Number.isFinite(id) || live.value.some((row) => Number(row.id) === id)) return
    rememberId(id)
    live.value.unshift(toRow(data as ApiNotificationLike))
    unread.value += 1
  })
})

onUnmounted(() => {
  unsubscribe?.()
  unsubscribe = null
})

async function markAllRead() {
  if (!live.value.length || marking.value) return
  marking.value = true
  try {
    await markAllAsRead()
    live.value = live.value.map((item) => ({ ...item, unread: false }))
    unread.value = 0
    toast('全部通知已标记为已读', 'ok')
  } catch {
    toast('全部已读失败，请重试', 'danger')
  } finally {
    marking.value = false
  }
}

async function openItem(item: Row) {
  if (item.unread) {
    try {
      await markAsRead(item.id)
      item.unread = false
      unread.value = Math.max(0, unread.value - 1)
    } catch {
      // 已读失败不阻断查看详情，下一次打开抽屉会回到真实未读态
    }
  }
  if (item.announcementId) {
    notifOpen.value = false
    announcementId.value = item.announcementId
    announcementOpen.value = true
    return
  }
  notifOpen.value = false
  if (item.actionUrl) {
    router.push(item.actionUrl)
  } else {
    router.push(`/${role.value}/messages`)
  }
}

function openCenter() {
  notifOpen.value = false
  router.push(`/${role.value}/messages`)
}
</script>
