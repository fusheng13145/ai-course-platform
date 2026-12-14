<template>
  <div v-if="open" class="ccd-layer" @click.self="close">
    <aside class="ccd" role="dialog" aria-modal="true" :aria-label="`${itemTitle} 完成明细`">
      <header class="ccd-head">
        <div>
          <h2>完成明细</h2>
          <p class="ccd-meta">{{ itemTitle }}</p>
        </div>
        <button class="icon-btn" type="button" aria-label="关闭完成明细" @click="close">
          <Icon name="x" />
        </button>
      </header>

      <div v-if="loadError" class="callout danger" role="alert">
        <span>加载失败</span>
        <button class="btn btn-sm" type="button" @click="load">重试</button>
      </div>

      <template v-else>
        <div class="ccd-summary">
          <span
            ><b>{{ completedCount }}</b> / {{ studentCount }} 人完成</span
          >
          <span class="ccd-summary-mute">进行中 {{ inProgressCount }}</span>
        </div>

        <div class="ccd-tools">
          <div class="ccd-filters" role="group" aria-label="按状态筛选">
            <button
              v-for="filter in FILTERS"
              :key="filter.value"
              class="chip"
              :class="status === filter.value ? 'chip-ok' : 'chip-mute'"
              type="button"
              :aria-pressed="status === filter.value"
              @click="setStatus(filter.value)"
            >
              {{ filter.label }}
            </button>
          </div>
          <input
            v-model="keyword"
            class="input ccd-search"
            type="search"
            placeholder="搜索学号或姓名"
            aria-label="搜索学号或姓名"
          />
          <button class="btn btn-sm" type="button" :disabled="exporting" @click="exportCsv">
            {{ exporting ? '导出中…' : '导出 CSV' }}
          </button>
        </div>

        <p v-if="loading && !rows.length" class="ccd-empty">名单加载中…</p>
        <p v-else-if="!studentCount" class="ccd-empty"><b>本课程还没有在读学生</b></p>
        <p v-else-if="!visibleRows.length" class="ccd-empty">
          <b>{{ emptyText }}</b>
        </p>
        <div v-else class="ccd-table-wrap">
          <table class="ccd-table">
            <thead>
              <tr>
                <th scope="col">学号</th>
                <th scope="col">姓名</th>
                <th scope="col">状态</th>
                <th scope="col" class="ccd-num">有效秒</th>
                <th scope="col">最近学习</th>
                <th scope="col">完成时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in visibleRows" :key="row.studentId">
                <td>{{ row.studentNo }}</td>
                <td>{{ row.name }}</td>
                <td>
                  <span class="chip" :class="STATUS_CHIP[row.status]">{{
                    STATUS_LABEL[row.status]
                  }}</span>
                </td>
                <td class="ccd-num">{{ row.effectiveSeconds }}</td>
                <td>{{ timeText(row.lastActiveAt) }}</td>
                <td>{{ timeText(row.completedAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </aside>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import Icon from '../../../../design/components/Icon.vue'
import chapterApi, { type CompletionStatus } from '@/features/course/api/chapter'
import { unwrap } from '@/shared/utils/response'
import { saveBlobFile } from '@/features/resource/utils/resourceFiles'
import { useUi } from '../../../../design/composables/ui'

type StatusFilter = CompletionStatus | 'ALL'

interface CompletionRow {
  studentId: number
  studentNo: string
  name: string
  status: CompletionStatus
  effectiveSeconds: number
  lastActiveAt?: string | null
  completedAt?: string | null
}

interface CompletionDetail {
  studentCount: number
  completedCount: number
  inProgressCount: number
  rows: CompletionRow[]
}

const props = defineProps<{
  open: boolean
  itemId: number | null
  itemTitle: string
}>()
const emit = defineEmits<{ (event: 'update:open', value: boolean): void }>()

const { toast } = useUi()
const FILTERS: Array<{ value: StatusFilter; label: string }> = [
  { value: 'ALL', label: '全部' },
  { value: 'COMPLETED', label: '已完成' },
  { value: 'IN_PROGRESS', label: '进行中' },
  { value: 'NOT_STARTED', label: '未开始' },
]
const STATUS_LABEL: Record<CompletionStatus, string> = {
  COMPLETED: '已完成',
  IN_PROGRESS: '进行中',
  NOT_STARTED: '未开始',
}
const STATUS_CHIP: Record<CompletionStatus, string> = {
  COMPLETED: 'chip-ok',
  IN_PROGRESS: 'chip-warn',
  NOT_STARTED: 'chip-mute',
}

const loading = ref(false)
const exporting = ref(false)
const loadError = ref('')
const status = ref<StatusFilter>('ALL')
const keyword = ref('')
const studentCount = ref(0)
const completedCount = ref(0)
const inProgressCount = ref(0)
const rows = ref<CompletionRow[]>([])

const visibleRows = computed(() => {
  const needle = keyword.value.trim().toLowerCase()
  if (!needle) return rows.value
  return rows.value.filter(
    (row) =>
      row.studentNo.toLowerCase().includes(needle) || row.name.toLowerCase().includes(needle),
  )
})

const emptyText = computed(() => {
  if (keyword.value.trim()) return '没有匹配的学生'
  if (status.value === 'COMPLETED') return '还没有人完成'
  if (status.value === 'IN_PROGRESS') return '没有进行中的学生'
  if (status.value === 'NOT_STARTED') return '所有学生都已开始学习'
  return '没有符合条件的学生'
})

function close(): void {
  emit('update:open', false)
}

function setStatus(value: StatusFilter): void {
  if (status.value === value) return
  status.value = value
  void load()
}

/** 服务端返回的本地日期时间（yyyy-MM-dd HH:mm 由后端格式化，这里只做展示兜底） */
function timeText(value?: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 16)
}

async function load(): Promise<void> {
  if (!props.itemId) return
  loading.value = true
  loadError.value = ''
  try {
    const detail = unwrap(await chapterApi.getItemCompletionDetail(props.itemId, status.value)) as
      CompletionDetail | undefined
    studentCount.value = detail?.studentCount ?? 0
    completedCount.value = detail?.completedCount ?? 0
    inProgressCount.value = detail?.inProgressCount ?? 0
    rows.value = detail?.rows ?? []
  } catch {
    loadError.value = '名单没有取到，请重试'
  } finally {
    loading.value = false
  }
}

async function exportCsv(): Promise<void> {
  if (!props.itemId || exporting.value) return
  exporting.value = true
  try {
    const blob = await chapterApi.exportItemCompletionDetail(props.itemId, status.value)
    saveBlobFile(blob, `${props.itemTitle || '任务点'}-完成明细.csv`)
    toast('完成明细已导出', 'ok')
  } catch {
    toast('导出失败，请稍后重试', 'danger')
  } finally {
    exporting.value = false
  }
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape' && props.open) close()
}

watch(
  () => [props.open, props.itemId],
  ([open]) => {
    if (!open) return
    status.value = 'ALL'
    keyword.value = ''
    void load()
  },
  { immediate: true },
)

watch(
  () => props.open,
  (open) => {
    if (open) window.addEventListener('keydown', onKeydown)
    else window.removeEventListener('keydown', onKeydown)
  },
)
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<style scoped>
.ccd-layer {
  position: fixed;
  inset: 0;
  z-index: 40;
  display: flex;
  justify-content: flex-end;
  background: rgba(16, 24, 40, 0.28);
}
.ccd {
  display: flex;
  flex-direction: column;
  width: min(720px, 100vw);
  height: 100%;
  padding: 20px 22px;
  gap: 14px;
  overflow: auto;
  background: var(--surface);
  border-left: 1px solid var(--line);
  box-shadow: var(--sh-pop);
}
.ccd-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.ccd-head h2 {
  margin: 0;
  font-size: 22px;
  font-weight: 600;
}
.ccd-meta {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--ink-3);
  word-break: break-all;
}
.ccd-summary {
  display: flex;
  align-items: baseline;
  gap: 12px;
  font-size: 14px;
}
.ccd-summary b {
  font-size: 22px;
  font-weight: 600;
}
.ccd-summary-mute {
  color: var(--ink-3);
  font-size: 13px;
}
.ccd-tools {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.ccd-filters {
  display: flex;
  gap: 6px;
}
.ccd-filters .chip {
  cursor: pointer;
}
.ccd-search {
  flex: 1 1 160px;
  min-width: 120px;
}
.ccd-empty {
  margin: 24px 0;
  text-align: center;
  color: var(--ink-3);
  font-size: 14px;
}
.ccd-table-wrap {
  overflow: auto;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
}
.ccd-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}
.ccd-table th,
.ccd-table td {
  padding: 8px 12px;
  text-align: left;
  border-bottom: 1px solid var(--line);
  white-space: nowrap;
}
.ccd-table th {
  font-weight: 500;
  color: var(--ink-3);
  background: var(--surface-2);
}
.ccd-table tbody tr:last-child td {
  border-bottom: none;
}
.ccd-num {
  text-align: right;
  font-variant-numeric: tabular-nums;
}
</style>
