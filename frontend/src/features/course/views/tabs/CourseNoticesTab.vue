<template>
  <div class="notices-tab">
    <div v-if="role === 'teacher'" class="course-tab-bar">
      <div>
        <h2>通知公告</h2>
      </div>
      <div class="course-tab-actions">
        <button class="btn btn-primary btn-sm" @click="composerOpen = !composerOpen">
          {{ composerOpen ? '收起' : '发布通知' }}
        </button>
      </div>
    </div>

    <div v-if="role === 'teacher' && composerOpen" class="card composer">
      <header class="card-head">
        <div>
          <h2>发布通知</h2>
        </div>
      </header>
      <div class="composer-body">
        <input
          v-model="form.title"
          class="input"
          placeholder="标题"
          maxlength="200"
          aria-label="通知标题"
        />
        <textarea
          v-model="form.content"
          class="input content-input"
          rows="4"
          placeholder="正文"
          aria-label="通知正文"
        ></textarea>
        <div class="composer-schedule">
          <label class="field"
            ><span>定时发布（留空立即发布）</span>
            <input v-model="form.publishAt" class="input" type="datetime-local" />
          </label>
          <label class="checkbox-field">
            <input v-model="form.pinned" type="checkbox" />
            <span>置顶公告</span>
          </label>
        </div>
        <AnnouncementAttachmentPicker v-model="form.attachments" />
        <label class="field">
          <span>关联业务（可选，通知可直接跳转）</span>
          <select v-model="form.related" class="input">
            <option value="">不关联</option>
            <option v-for="item in relatedOptions" :key="item.value" :value="item.value">
              {{ item.label }}
            </option>
          </select>
        </label>
        <div class="composer-actions">
          <span v-if="formError" class="form-error" role="alert">{{ formError }}</span>
          <button class="btn btn-primary btn-sm" :disabled="publishing" @click="publish()">
            {{ publishing ? '发布中…' : '发布' }}
          </button>
        </div>
      </div>
    </div>

    <section class="card">
      <header class="card-head">
        <div>
          <h2>
            通知记录 <span class="chip chip-mute">{{ rows.length }} 条</span>
          </h2>
        </div>
        <div class="filter-row">
          <button class="btn btn-sm btn-ghost" :disabled="loading" @click="load()">
            {{ loading ? '刷新中…' : '刷新' }}
          </button>
        </div>
      </header>

      <ul v-if="rows.length" class="notice-list">
        <li v-for="row in rows" :key="row.id">
          <button
            type="button"
            class="notice-item"
            :class="{ 'is-unread': row.unread }"
            @click="openDetail(row)"
          >
            <span class="notice-meta">
              <b class="notice-title">{{ row.title || '—' }}</b>
              <span class="notice-kind">{{ row.kind }}</span>
              <span v-if="row.announcementPinned" class="chip chip-warn">置顶</span>
              <span class="notice-time">{{ formatTime(row.time) }}</span>
            </span>
            <span class="notice-content">{{ row.content || '—' }}</span>
          </button>
          <div v-if="canManage(row)" class="notice-row-actions">
            <button class="text-btn" @click="openStats(row)">回执</button>
            <button class="text-btn" @click="openEdit(row)">编辑</button>
            <button class="text-btn" @click="togglePin(row)">
              {{ row.announcementPinned ? '取消置顶' : '置顶' }}
            </button>
            <button class="text-btn danger" @click="askWithdraw(row)">撤回</button>
          </div>
        </li>
      </ul>
      <div v-else-if="loading" class="empty-state compact">
        <b>正在加载通知公告…</b>
      </div>
      <div v-else class="empty-state compact">
        <span class="e-ico"><Icon name="bell" /></span>
        <b>{{ error || '本课程还没有通知公告' }}</b>
        <button v-if="error" class="btn btn-sm" :disabled="loading" @click="load">重试</button>
      </div>
    </section>

    <Modal :open="detailOpen" title="通知公告" width="560px" @update:open="detailOpen = $event">
      <div v-if="active" class="notice-detail">
        <h3>{{ active.title || '—' }}</h3>
        <div class="notice-detail-meta">
          <span class="chip chip-mute">{{ active.kind }}</span>
          <time>{{ formatTime(active.time) }}</time>
        </div>
        <p>{{ active.content || '—' }}</p>
        <div v-if="active.announcementAttachments?.length" class="notice-attachments">
          <h4>附件（{{ active.announcementAttachments.length }}）</h4>
          <a
            v-for="(file, index) in active.announcementAttachments"
            :key="`${file.fileUrl}-${index}`"
            class="notice-file"
            :href="downloadUrl(file.fileUrl)"
            target="_blank"
            rel="noopener noreferrer"
          >
            <span>{{ file.fileName || '附件' }}</span>
            <span class="notice-file-size">{{ formatSize(file.fileSize) }}</span>
          </a>
        </div>
      </div>
    </Modal>

    <Modal v-model:open="editOpen" title="编辑公告" width="560px">
      <div class="edit-form">
        <input v-model="editForm.title" class="input" maxlength="200" placeholder="标题" />
        <textarea
          v-model="editForm.content"
          class="input content-input"
          rows="6"
          placeholder="正文"
        ></textarea>
        <AnnouncementAttachmentPicker v-model="editForm.attachments" />
        <label class="field">
          <span>关联业务（可选，通知可直接跳转）</span>
          <select v-model="editForm.related" class="input">
            <option value="">不关联</option>
            <option v-for="item in relatedOptions" :key="item.value" :value="item.value">
              {{ item.label }}
            </option>
          </select>
        </label>
      </div>
      <p v-if="editError" class="form-error">{{ editError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="editOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="savingEdit" @click="saveEdit">
          {{ savingEdit ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <Modal v-model:open="statsOpen" title="已读回执" width="520px">
      <div v-if="statsLoading" class="empty-state compact"><b>正在统计…</b></div>
      <div v-else-if="statsError" class="empty-state compact">
        <b>{{ statsError }}</b>
        <button class="btn btn-sm" @click="loadStats">重试</button>
      </div>
      <div v-else-if="stats" class="read-stats">
        <div class="read-stats-head">
          <b>已读 {{ stats.readCount ?? 0 }} / {{ stats.audienceCount ?? 0 }}</b>
          <span class="chip chip-mute">未读 {{ stats.unreadCount ?? 0 }}</span>
        </div>
        <div class="read-stats-actions">
          <button
            class="btn btn-sm btn-primary"
            :disabled="!(stats.unreadCount ?? 0) || reminding"
            @click="remindUnread"
          >
            {{ reminding ? '提醒中…' : '一键提醒未读' }}
          </button>
          <span class="read-stats-hint">每位未读成员每天至多收到一次提醒</span>
        </div>
        <h4>未读名单</h4>
        <div v-if="stats.unreadUsers?.length" class="read-stats-names">
          <span v-for="user in stats.unreadUsers" :key="user.userId" class="chip chip-warn">
            {{ user.name || '未命名用户' }}
          </span>
        </div>
        <p v-else class="read-stats-empty">全部已读</p>
      </div>
    </Modal>

    <Modal v-model:open="withdrawOpen" title="撤回公告" width="460px">
      <p class="modal-text">
        撤回后该公告立即从课程通知与详情消失，已扇出的站内提醒也会清理。确定撤回？
      </p>
      <template #footer>
        <button class="btn btn-ghost" @click="withdrawOpen = false">取消</button>
        <button class="btn btn-danger" :disabled="withdrawing" @click="doWithdraw">
          {{ withdrawing ? '撤回中…' : '确定撤回' }}
        </button>
      </template>
    </Modal>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import Icon from '../../../../design/components/Icon.vue'
import Modal from '../../../../design/components/Modal.vue'
import AnnouncementAttachmentPicker from '../../../communication/components/AnnouncementAttachmentPicker.vue'
import { useUi } from '../../../../design/composables/ui'
import {
  markAnnouncementRead,
  listCourseAnnouncementsForAdmin,
  listMyAnnouncements,
  publishCourseAnnouncement,
  setAnnouncementPinned,
  updateAnnouncement,
  withdrawAnnouncement,
  getAnnouncementReadStats,
  remindAnnouncementUnread,
  type AnnouncementAttachment,
  type AnnouncementDetail,
  type AnnouncementReadStats,
} from '@/features/communication/api/announcement'
import taskApi from '@/features/assessment/api/task'
import examApi from '@/features/assessment/api/exam'
import { markAsRead } from '@/features/communication/api/notification'
import { loadCourseNotifications, type Notification } from '../../api/index'
import { pickList, unwrap } from '@/shared/utils/response'

/**
 * 课程内「通知公告」页签：公告是内容本体，站内通知是提醒。
 * 先合并公告与通知（公告通知去重），再允许点击查看全文；
 * 管理员走管理端按课程过滤的公告列表，避免课程页因无个人通知而空白。
 */
const props = defineProps<{ courseId: number | string; role: 'teacher' | 'student' | 'admin' }>()

const { toast } = useUi()

const rows = ref<Notification[]>([])
const loading = ref(false)
const error = ref('')
const composerOpen = ref(false)
const publishing = ref(false)
const formError = ref('')
const form = reactive({
  title: '',
  content: '',
  publishAt: '',
  pinned: false,
  related: '',
  attachments: [] as AnnouncementAttachment[],
})
const active = ref<Notification | null>(null)
const detailOpen = ref(false)
const markingId = ref<Notification['id'] | null>(null)

const editOpen = ref(false)
const editing = ref<Notification | null>(null)
const editForm = reactive({
  title: '',
  content: '',
  related: '',
  attachments: [] as AnnouncementAttachment[],
})
const editError = ref('')
const savingEdit = ref(false)
const withdrawOpen = ref(false)
const withdrawTarget = ref<Notification | null>(null)
const withdrawing = ref(false)
const statsOpen = ref(false)
const statsLoading = ref(false)
const statsError = ref('')
const stats = ref<AnnouncementReadStats | null>(null)
const statsTargetId = ref<number | null>(null)
const reminding = ref(false)

/** 可关联业务（L1-09）：仅本课程的作业与考试，值为 KIND:id，投递时拆成 relatedType/relatedId。 */
const relatedOptions = ref<{ value: string; label: string }[]>([])

async function loadRelatedOptions() {
  if (props.role !== 'teacher') return
  const [tasks, exams] = await Promise.allSettled([
    taskApi.listByCourse(Number(props.courseId), { page: 1, size: 100 }),
    examApi.listByCourse(props.courseId, { page: 1, size: 100 }),
  ])
  const options: { value: string; label: string }[] = []
  if (tasks.status === 'fulfilled') {
    const list = pickList(unwrap<unknown>(tasks.value)) as unknown as Record<string, unknown>[]
    for (const item of list) {
      if (item.id == null) continue
      options.push({ value: `TASK:${item.id}`, label: `作业 · ${String(item.title ?? item.id)}` })
    }
  }
  if (exams.status === 'fulfilled') {
    const list = pickList(unwrap<unknown>(exams.value)) as unknown as Record<string, unknown>[]
    for (const item of list) {
      if (item.id == null) continue
      options.push({ value: `EXAM:${item.id}`, label: `考试 · ${String(item.title ?? item.id)}` })
    }
  }
  relatedOptions.value = options
}

function parseRelated(value: string): {
  relatedType: 'TASK' | 'EXAM' | null
  relatedId: number | null
} {
  const [type, id] = String(value || '').split(':')
  if ((type !== 'TASK' && type !== 'EXAM') || !id) return { relatedType: null, relatedId: null }
  return { relatedType: type, relatedId: Number(id) }
}

interface AnnouncementRecord {
  id?: number | string
  courseId?: number | string
  title?: string
  content?: string
  createdAt?: string
  publisherId?: number | string | null
  status?: string
  pinned?: boolean
  publishAt?: string
  read?: boolean
  relatedType?: string | null
  relatedId?: number | string | null
  attachments?: AnnouncementDetail['attachments']
}

function formatTime(value?: string | null): string {
  return value ? String(value).slice(0, 16).replace('T', ' ') : '—'
}

function downloadUrl(url?: string): string {
  if (!url) return '#'
  return url.startsWith('/uploads/') ? `/api${url}` : url
}

function formatSize(size?: number): string {
  const value = Number(size || 0)
  if (!value) return ''
  if (value < 1024) return `${value}B`
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)}KB`
  return `${(value / 1024 / 1024).toFixed(1)}MB`
}

function errMsg(e: unknown, fallback: string): string {
  const resp = (e as { response?: { data?: { message?: string } } })?.response
  return resp?.data?.message || fallback
}

function announcementRows(list: AnnouncementRecord[]): Notification[] {
  return list
    .filter((item) => item.id != null)
    .map((item) => ({
      id: `announcement-${item.id}`,
      announcementId: Number(item.id),
      title: String(item.title ?? '课程公告'),
      content: String(item.content ?? ''),
      time: String(item.createdAt ?? ''),
      unread: props.role === 'student' && item.read === false,
      kind: '课程公告',
      type: 'ANNOUNCEMENT',
      category: 'ANNOUNCEMENT',
      actionUrl: '',
      announcementPublisherId: item.publisherId ?? null,
      announcementStatus: item.status,
      announcementPinned: item.pinned === true,
      publishAt: item.publishAt,
      announcementAttachments: item.attachments ?? [],
      announcementRelatedType: item.relatedType ?? null,
      announcementRelatedId: item.relatedId ?? null,
    }))
}

async function loadAnnouncements(): Promise<Notification[]> {
  if (props.role === 'admin') {
    const payload = unwrap<unknown>(await listCourseAnnouncementsForAdmin(props.courseId))
    return announcementRows(pickList(payload) as unknown as AnnouncementRecord[])
  }
  const payload = unwrap<unknown>(await listMyAnnouncements({ page: 1, size: 100 }))
  return announcementRows(
    (pickList(payload) as unknown as AnnouncementRecord[]).filter(
      (item) => String(item.courseId) === String(props.courseId),
    ),
  )
}

function mergeRows(notifications: Notification[], announcements: Notification[]): Notification[] {
  const coveredIds = new Set(
    notifications.map((row) => row.announcementId).filter((id): id is number => id != null),
  )
  const coveredKeys = new Set(
    notifications
      .filter((row) => row.type === 'ANNOUNCEMENT')
      .map((row) => `${row.title}|${row.time}|${row.content}`),
  )
  const announcementById = new Map<number, Notification>()
  for (const row of announcements) {
    if (row.announcementId != null) announcementById.set(row.announcementId, row)
  }
  const merged = notifications.map((row) => {
    const latest = row.announcementId != null ? announcementById.get(row.announcementId) : undefined
    if (!latest) return row
    return {
      ...row,
      title: latest.title,
      content: latest.content,
      time: latest.time,
      unread: latest.unread,
      announcementStatus: latest.announcementStatus,
      announcementPinned: latest.announcementPinned,
      publishAt: latest.publishAt,
      announcementAttachments: latest.announcementAttachments,
      announcementRelatedType: latest.announcementRelatedType,
      announcementRelatedId: latest.announcementRelatedId,
    }
  })
  const extra = announcements.filter(
    (row) =>
      (row.announcementId == null || !coveredIds.has(row.announcementId)) &&
      !coveredKeys.has(`${row.title}|${row.time}|${row.content}`),
  )
  return [...merged, ...extra].sort((a, b) => String(b.time).localeCompare(String(a.time)))
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [notificationResult, announcementResult] = await Promise.allSettled([
      loadCourseNotifications(props.courseId, true),
      loadAnnouncements(),
    ])
    if (notificationResult.status === 'rejected' && announcementResult.status === 'rejected') {
      throw notificationResult.reason
    }
    const notifications = notificationResult.status === 'fulfilled' ? notificationResult.value : []
    const announcements = announcementResult.status === 'fulfilled' ? announcementResult.value : []
    rows.value = mergeRows(notifications, announcements)
  } catch (e) {
    rows.value = []
    error.value = errMsg(e, '通知公告加载失败')
  } finally {
    loading.value = false
  }
}

async function openDetail(row: Notification) {
  active.value = row
  detailOpen.value = true
  if (row.announcementId != null) {
    markAnnouncementRead(row.announcementId)
      .then(() => {
        row.unread = false
      })
      .catch(() => {
        // 已读是辅助状态：失败不阻断阅读。
      })
  }
  if (!row.unread || typeof row.id !== 'number' || markingId.value !== null) return
  markingId.value = row.id
  try {
    await markAsRead(row.id)
    row.unread = false
  } catch {
    toast('标记已读失败，请重试', 'danger')
  } finally {
    markingId.value = null
  }
}

async function publish() {
  if (publishing.value) return
  formError.value = ''
  if (!form.title.trim()) {
    formError.value = '标题不能为空'
    return
  }
  if (!form.content.trim()) {
    formError.value = '正文不能为空'
    return
  }
  publishing.value = true
  const scheduled = Boolean(form.publishAt)
  const related = parseRelated(form.related)
  try {
    await publishCourseAnnouncement(props.courseId, {
      title: form.title.trim(),
      content: form.content.trim(),
      publishAt: form.publishAt || undefined,
      pinned: form.pinned,
      attachments: form.attachments.length ? form.attachments : undefined,
      relatedType: related.relatedType,
      relatedId: related.relatedId,
    })
    form.title = ''
    form.content = ''
    form.publishAt = ''
    form.pinned = false
    form.related = ''
    form.attachments = []
    toast(scheduled ? '课程公告已排期，到点自动发布' : '课程通知已发布', 'ok')
    await load()
  } catch (e) {
    toast(errMsg(e, '发布失败，请稍后重试'), 'danger')
  } finally {
    publishing.value = false
  }
}

function canManage(row: Notification): boolean {
  return (
    props.role === 'teacher' && row.announcementId != null && row.announcementStatus !== 'WITHDRAWN'
  )
}

/** 打开已读回执：只对公告本体（announcementId 非空）可用。 */
function openStats(row: Notification) {
  if (row.announcementId == null) return
  statsTargetId.value = row.announcementId
  stats.value = null
  statsError.value = ''
  statsOpen.value = true
  loadStats()
}

async function loadStats() {
  if (statsTargetId.value == null) return
  statsLoading.value = true
  statsError.value = ''
  try {
    stats.value =
      unwrap<AnnouncementReadStats>(await getAnnouncementReadStats(statsTargetId.value)) ?? null
  } catch (e) {
    statsError.value = errMsg(e, '回执加载失败')
  } finally {
    statsLoading.value = false
  }
}

function openEdit(row: Notification) {
  editing.value = row
  editForm.title = row.title
  editForm.content = row.content
  editForm.related =
    row.announcementRelatedType && row.announcementRelatedId != null
      ? `${row.announcementRelatedType}:${row.announcementRelatedId}`
      : ''
  editForm.attachments = [...(row.announcementAttachments ?? [])]
  editError.value = ''
  editOpen.value = true
}

async function saveEdit() {
  if (editing.value?.announcementId == null) return
  if (!editForm.title.trim() || !editForm.content.trim()) {
    editError.value = '标题与正文必填'
    return
  }
  savingEdit.value = true
  editError.value = ''
  const related = parseRelated(editForm.related)
  try {
    await updateAnnouncement(editing.value.announcementId, {
      title: editForm.title.trim(),
      content: editForm.content.trim(),
      attachments: editForm.attachments,
      relatedType: related.relatedType,
      relatedId: related.relatedId,
    })
    toast('公告已保存', 'ok')
    editOpen.value = false
    await load()
  } catch (e) {
    editError.value = errMsg(e, '保存失败')
  } finally {
    savingEdit.value = false
  }
}

async function togglePin(row: Notification) {
  if (row.announcementId == null) return
  try {
    await setAnnouncementPinned(row.announcementId, !row.announcementPinned)
    toast(row.announcementPinned ? '已取消置顶' : '已置顶', 'ok')
    await load()
  } catch (e) {
    toast(errMsg(e, '置顶操作失败'), 'danger')
  }
}

function askWithdraw(row: Notification) {
  withdrawTarget.value = row
  withdrawOpen.value = true
}

async function doWithdraw() {
  if (withdrawTarget.value?.announcementId == null) return
  withdrawing.value = true
  try {
    await withdrawAnnouncement(withdrawTarget.value.announcementId)
    toast('公告已撤回', 'ok')
    withdrawOpen.value = false
    await load()
  } catch (e) {
    toast(errMsg(e, '撤回失败'), 'danger')
  } finally {
    withdrawing.value = false
  }
}

async function remindUnread() {
  if (statsTargetId.value == null || reminding.value) return
  reminding.value = true
  try {
    const result = unwrap<{ notifiedCount?: number; alreadyReminded?: boolean }>(
      await remindAnnouncementUnread(statsTargetId.value),
    )
    if (result?.alreadyReminded) {
      toast('今天已提醒过未读成员，明天可再次提醒', 'ok')
    } else {
      toast(`已提醒 ${result?.notifiedCount ?? 0} 位未读成员`, 'ok')
    }
  } catch (e) {
    toast(errMsg(e, '提醒发送失败'), 'danger')
  } finally {
    reminding.value = false
  }
}

onMounted(() => {
  void load()
  void loadRelatedOptions()
})
</script>

<style scoped>
.notices-tab {
  display: grid;
  gap: 12px;
}
.course-tab-bar {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
}
.composer-body {
  display: grid;
  gap: 8px;
}
.content-input {
  resize: vertical;
}
.composer-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
}
.form-error {
  color: var(--danger, var(--danger));
  font-size: 12px;
}
.notice-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 8px;
}
.notice-item {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--surface);
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
  display: grid;
  gap: 4px;
}
.notice-item:hover {
  border-color: var(--line-strong);
}
.notice-row-actions {
  display: flex;
  gap: 12px;
  padding: 2px 4px 6px;
}
.composer-schedule {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 12px;
  align-items: end;
}
.checkbox-field {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-bottom: 9px;
  font-size: 13px;
  color: var(--ink-2);
}
.edit-form {
  display: grid;
  gap: 12px;
}
.notice-item.is-unread {
  border-color: var(--line-strong);
  background: var(--surface-2);
}
.notice-meta {
  display: flex;
  align-items: center;
  gap: 8px;
}
.notice-title {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 14px;
}
.notice-kind {
  flex: none;
  color: var(--ink-3);
  font-size: 12px;
}
.notice-time {
  flex: none;
  margin-left: auto;
  color: var(--ink-3);
  font-size: 12px;
}
.notice-content {
  margin: 0;
  color: var(--ink-2);
  font-size: 14px;
  line-height: 1.7;
  white-space: pre-wrap;
  overflow: hidden;
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
.notice-detail {
  display: grid;
  gap: 12px;
}
.notice-detail h3 {
  margin: 0;
  font-size: 15px;
}
.notice-detail-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--ink-2);
  font-size: 12px;
}
.notice-detail p {
  margin: 0;
  font-size: 14px;
  line-height: 1.8;
  white-space: pre-wrap;
}
.notice-attachments {
  display: grid;
  gap: 8px;
  padding-top: 10px;
  border-top: 1px solid var(--line);
}
.notice-attachments h4 {
  margin: 0;
  font-size: 13px;
  color: var(--ink-2);
}
.notice-file {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
  color: inherit;
  text-decoration: none;
  font-size: 13px;
}
.notice-file span:first-child {
  min-width: 0;
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.notice-file-size {
  flex: none;
  color: var(--ink-3);
  font-size: 12px;
}
.read-stats {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.read-stats-head {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 14px;
}
.read-stats h4 {
  margin: 0;
  font-size: 13px;
  color: var(--ink-2);
}
.read-stats-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.read-stats-hint {
  color: var(--ink-3);
  font-size: 12px;
}
.read-stats-names {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  max-height: 220px;
  overflow: auto;
}
.read-stats-empty {
  margin: 0;
  color: var(--ink-3);
  font-size: 13px;
}
</style>
