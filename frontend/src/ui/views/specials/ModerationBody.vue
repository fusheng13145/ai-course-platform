<template>
  <section class="moderation-body">
    <p class="scope-line">
      用户举报进入待审队列；隐藏会立即从讨论读路径消失，可恢复。处置只作用于被举报回复，不自动封禁作者。
    </p>

    <div v-if="error" class="callout" role="alert">
      <span>举报队列</span>
      <p>{{ error }}</p>
      <button class="btn btn-sm" :disabled="loading" @click="load(true)">重试</button>
    </div>

    <section class="card">
      <header class="card-head">
        <div>
          <h2>讨论举报</h2>
          <p class="muted">同一回复的多条待处理举报，在首次处置后一并结案。</p>
        </div>
        <div class="search-form">
          <select v-model="status" class="input" :disabled="loading" @change="load(true)">
            <option value="PENDING">待处理</option>
            <option value="RESOLVED">已处置</option>
            <option value="DISMISSED">已忽略</option>
            <option value="">全部</option>
          </select>
          <button class="btn btn-sm btn-ghost" :disabled="loading" @click="load()">
            {{ loading ? '刷新中…' : '刷新' }}
          </button>
        </div>
      </header>

      <div v-if="rows.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th class="w-140">举报时间</th>
              <th class="w-140">举报人</th>
              <th>举报理由</th>
              <th>被举报回复</th>
              <th class="w-96">状态</th>
              <th class="w-160">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in rows" :key="String(row.id)">
              <td>{{ formatDateTime(row.createdAt) }}</td>
              <td>{{ row.reporterName || `用户 ${row.reporterId}` }}</td>
              <td class="report-reason">{{ row.reason || '未填写' }}</td>
              <td>
                <p class="report-content">{{ row.postContent || '回复已删除' }}</p>
                <small class="cell-sub">
                  {{ row.postAuthorName || `用户 ${row.postAuthorId}` }}
                  <span v-if="row.postModerationStatus === 'HIDDEN'" class="chip chip-mute"
                    >已隐藏</span
                  >
                </small>
              </td>
              <td>
                <span class="chip" :class="statusChip(row.status)">{{
                  statusLabel(row.status)
                }}</span>
                <small v-if="row.resolution" class="cell-sub">{{
                  actionLabel(row.resolution)
                }}</small>
              </td>
              <td>
                <div v-if="row.status === 'PENDING'" class="row-actions">
                  <button
                    class="btn btn-sm btn-danger"
                    :disabled="busyId === row.id"
                    @click="ask(row, 'HIDE')"
                  >
                    隐藏
                  </button>
                  <button
                    class="btn btn-sm btn-ghost"
                    :disabled="busyId === row.id"
                    @click="ask(row, 'DISMISS')"
                  >
                    忽略
                  </button>
                </div>
                <button
                  v-else-if="row.status === 'RESOLVED' && row.resolution === 'HIDE'"
                  class="btn btn-sm"
                  :disabled="busyId === row.id"
                  @click="restore(row)"
                >
                  恢复回复
                </button>
                <span v-else class="muted">—</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else-if="loading" class="empty-state compact"><b>正在加载举报队列…</b></div>
      <div v-else class="empty-state compact">
        <b>{{ status === 'PENDING' ? '暂无待处理举报' : '该状态下暂无记录' }}</b>
        <p>用户可在课程讨论的回复下提交举报。</p>
      </div>

      <footer v-if="total > PAGE_SIZE" class="pager">
        <span class="muted">共 {{ total }} 条 · 第 {{ page }}/{{ pageCount }} 页</span>
        <button class="btn btn-sm" :disabled="page <= 1 || loading" @click="go(page - 1)">
          上一页
        </button>
        <button class="btn btn-sm" :disabled="page >= pageCount || loading" @click="go(page + 1)">
          下一页
        </button>
      </footer>
    </section>

    <Modal v-model:open="confirm.open" :title="confirm.title" width="460px">
      <p class="modal-text">{{ confirm.text }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="confirm.open = false">取消</button>
        <button
          class="btn"
          :class="confirm.action === 'HIDE' ? 'btn-danger' : 'btn-primary'"
          :disabled="busyId !== null"
          @click="run()"
        >
          确定
        </button>
      </template>
    </Modal>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import Modal from '../../components/Modal.vue'
import { useUi } from '../../composables/ui'
import { applyModerationAction, applyReportAction, getModerationReports } from '@/api/admin'
import { pickList, readTotal, unwrap } from '@/utils/response'
import { formatDateTime } from '@/utils/datetime'

interface ReportRow {
  id?: number | string
  postId?: number | string
  reporterId?: number | string
  reporterName?: string | null
  reason?: string | null
  status?: string
  resolution?: string | null
  createdAt?: string
  postContent?: string | null
  postAuthorId?: number | string
  postAuthorName?: string | null
  postModerationStatus?: string | null
}

const PAGE_SIZE = 15
const { toast } = useUi()
const rows = ref<ReportRow[]>([])
const total = ref(0)
const page = ref(1)
const status = ref('PENDING')
const loading = ref(false)
const error = ref('')
const busyId = ref<number | string | null>(null)

const confirm = reactive<{
  open: boolean
  title: string
  text: string
  row: ReportRow | null
  action: 'HIDE' | 'DISMISS' | ''
}>({ open: false, title: '', text: '', row: null, action: '' })

const pageCount = computed(() => Math.max(1, Math.ceil(total.value / PAGE_SIZE)))

async function load(reset = false) {
  if (reset) page.value = 1
  loading.value = true
  error.value = ''
  try {
    const payload = unwrap(
      await getModerationReports({
        page: page.value,
        size: PAGE_SIZE,
        status: status.value || undefined,
      }),
    )
    if (!payload || typeof payload !== 'object') throw new Error('举报队列响应格式无效')
    const list = pickList<ReportRow>(payload)
    rows.value = list
    total.value = readTotal(payload, list.length)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '举报队列加载失败'
  } finally {
    loading.value = false
  }
}

function go(next: number) {
  page.value = next
  void load()
}

function ask(row: ReportRow, action: 'HIDE' | 'DISMISS') {
  confirm.open = true
  confirm.row = row
  confirm.action = action
  confirm.title = action === 'HIDE' ? '隐藏被举报回复' : '忽略该举报'
  confirm.text =
    action === 'HIDE'
      ? '隐藏后该回复立即从学生与教师的讨论读路径消失，可在“已处置”中恢复。确定继续？'
      : '忽略只结案本次举报，不改变回复内容。确定继续？'
}

async function run() {
  const row = confirm.row
  if (!row?.id || !confirm.action) return
  busyId.value = row.id
  try {
    await applyReportAction(row.id, { action: confirm.action })
    toast(confirm.action === 'HIDE' ? '已隐藏并结案' : '已忽略举报', 'ok')
    confirm.open = false
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '处置失败', 'danger')
  } finally {
    busyId.value = null
  }
}

async function restore(row: ReportRow) {
  if (!row.postId) return
  busyId.value = row.id ?? null
  try {
    await applyModerationAction('discussion-posts', row.postId, { action: 'RESTORE' })
    toast('回复已恢复', 'ok')
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '恢复失败', 'danger')
  } finally {
    busyId.value = null
  }
}

function statusLabel(value?: string): string {
  if (value === 'PENDING') return '待处理'
  if (value === 'RESOLVED') return '已处置'
  if (value === 'DISMISSED') return '已忽略'
  return value || '—'
}

function statusChip(value?: string): string {
  if (value === 'PENDING') return 'chip-warn'
  if (value === 'RESOLVED') return 'chip-ok'
  return 'chip-mute'
}

function actionLabel(value?: string | null): string {
  if (value === 'HIDE') return '已隐藏'
  if (value === 'RESTORE') return '已恢复'
  if (value === 'DISMISS') return '已忽略'
  return value || ''
}

onMounted(() => void load())
</script>

<style scoped>
.moderation-body {
  display: grid;
  gap: 16px;
}
.scope-line {
  margin: 0;
  color: var(--text-2);
}
.report-reason {
  max-width: 220px;
  white-space: pre-wrap;
  word-break: break-word;
}
.report-content {
  margin: 0 0 4px;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}
.row-actions {
  display: flex;
  gap: 6px;
}
</style>
