<template>
  <Modal v-model:open="visible" title="引用与版本" width="720px">
    <div class="trace">
      <p class="trace-subject">{{ questionLabel || '题目' }}</p>

      <div class="tabs" role="tablist" aria-label="引用与版本">
        <button
          class="tab"
          :class="{ on: tab === 'usages' }"
          role="tab"
          :aria-selected="tab === 'usages'"
          @click="tab = 'usages'"
        >
          引用{{ usages ? ` · ${usages.total}` : '' }}
        </button>
        <button
          class="tab"
          :class="{ on: tab === 'versions' }"
          role="tab"
          :aria-selected="tab === 'versions'"
          @click="tab = 'versions'"
        >
          版本{{ versions.length ? ` · ${versions.length}` : '' }}
        </button>
      </div>

      <template v-if="tab === 'usages'">
        <p v-if="usages && usages.total" class="trace-note">
          共 {{ usages.total }} 处引用：作业 {{ usages.taskCount }} · 章节测验
          {{ usages.chapterQuizCount }} · 试卷 {{ usages.examPaperCount }}
        </p>
        <p v-if="loadingUsages" class="empty">正在读取引用…</p>
        <p v-else-if="loadError" class="empty">{{ loadError }}</p>
        <p v-else-if="!usages || !usages.total" class="empty">
          该题还没有被作业、章节测验或试卷引用。
        </p>
        <ul v-else class="trace-list">
          <li
            v-for="item in usages?.items ?? []"
            :key="item.sourceType + '-' + item.sourceId"
            class="trace-row"
          >
            <span class="chip" :class="sourceClass(item.sourceType)">{{
              sourceLabel(item.sourceType)
            }}</span>
            <div class="trace-main">
              <b>{{ item.sourceTitle || '未命名' }}</b>
              <span v-if="item.courseName" class="muted">{{ item.courseName }}</span>
            </div>
            <span v-if="item.detail" class="muted">{{ item.detail }}</span>
          </li>
        </ul>
      </template>

      <template v-else>
        <p v-if="loadingVersions" class="empty">正在读取版本…</p>
        <p v-else-if="loadError" class="empty">{{ loadError }}</p>
        <p v-else-if="!versions.length" class="empty">
          还没有历史版本；下一次修改会先存下当前题干。
        </p>
        <ul v-else class="trace-list">
          <li v-for="row in versions" :key="row.versionNo" class="trace-row version">
            <span class="chip chip-mute">v{{ row.versionNo }}</span>
            <div class="trace-main">
              <b>{{ row.content || '（空题干）' }}</b>
              <span class="muted">{{ formatDateTime(row.createdAt) }}</span>
            </div>
            <span v-if="row.latest" class="chip chip-ok">当前</span>
            <button v-else class="text-btn" :disabled="restoring" @click="askRestore(row)">
              恢复
            </button>
          </li>
        </ul>
        <div v-if="pending" class="restore-bar">
          <span>还原到 v{{ pending.versionNo }}？当前题干会先存成一个新版本。</span>
          <button class="btn btn-ghost btn-sm" :disabled="restoring" @click="pending = null">
            取消
          </button>
          <button class="btn btn-primary btn-sm" :disabled="restoring" @click="confirmRestore">
            {{ restoring ? '还原中…' : '确认还原' }}
          </button>
        </div>
        <p v-if="restoreError" class="trace-error">{{ restoreError }}</p>
      </template>
    </div>
  </Modal>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import Modal from '../../../design/components/Modal.vue'
import { getQuestionUsages, getQuestionVersions, restoreQuestionVersion } from '@/features/assessment/api/question'
import { unwrap } from '@/shared/utils/response'
import { formatDateTime } from '@/shared/utils/datetime'
import { useUi } from '../../../design/composables/ui'

interface UsageItem {
  sourceType: string
  sourceId: number
  sourceTitle?: string
  courseName?: string
  detail?: string
}

interface Usages {
  total: number
  taskCount: number
  chapterQuizCount: number
  examPaperCount: number
  items: UsageItem[]
}

interface VersionItem {
  versionNo: number
  createdAt?: string
  content?: string
  latest: boolean
}

const props = defineProps<{
  open: boolean
  questionId: number | null
  questionLabel?: string
}>()

const emit = defineEmits<{
  (event: 'update:open', value: boolean): void
  (event: 'restored'): void
}>()

const { toast } = useUi()

function errMsg(error: unknown, fallback: string): string {
  const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
  return message || fallback
}

const visible = computed({
  get: () => props.open,
  set: (value: boolean) => emit('update:open', value),
})

const tab = ref<'usages' | 'versions'>('usages')
const usages = ref<Usages | null>(null)
const versions = ref<VersionItem[]>([])
const loadingUsages = ref(false)
const loadingVersions = ref(false)
const loadError = ref('')
const pending = ref<VersionItem | null>(null)
const restoring = ref(false)
const restoreError = ref('')

async function loadUsages(id: number) {
  loadingUsages.value = true
  try {
    usages.value = unwrap<Usages>(await getQuestionUsages(id)) ?? null
  } catch (error) {
    loadError.value = errMsg(error, '引用读取失败')
  } finally {
    loadingUsages.value = false
  }
}

async function loadVersions(id: number) {
  loadingVersions.value = true
  try {
    versions.value = unwrap<VersionItem[]>(await getQuestionVersions(id)) ?? []
  } catch (error) {
    loadError.value = errMsg(error, '版本读取失败')
  } finally {
    loadingVersions.value = false
  }
}

function reload() {
  const id = props.questionId
  if (!id) return
  loadError.value = ''
  pending.value = null
  restoreError.value = ''
  usages.value = null
  versions.value = []
  void loadUsages(id)
  void loadVersions(id)
}

watch(
  () => [props.open, props.questionId] as const,
  ([open]) => {
    if (!open) return
    tab.value = 'usages'
    reload()
  },
  { immediate: true },
)

function askRestore(row: VersionItem) {
  pending.value = row
  restoreError.value = ''
}

async function confirmRestore() {
  const id = props.questionId
  if (!id || !pending.value) return
  restoring.value = true
  try {
    await restoreQuestionVersion(id, pending.value.versionNo)
    toast(`已还原到 v${pending.value.versionNo}`, 'ok')
    pending.value = null
    await loadVersions(id)
    emit('restored')
  } catch (error) {
    restoreError.value = errMsg(error, '还原失败')
  } finally {
    restoring.value = false
  }
}

function sourceLabel(type: string) {
  if (type === 'TASK') return '作业'
  if (type === 'CHAPTER_QUIZ') return '章节测验'
  if (type === 'EXAM_PAPER') return '试卷'
  return type
}

function sourceClass(type: string) {
  if (type === 'TASK') return 'chip-warn'
  if (type === 'CHAPTER_QUIZ') return ''
  return 'chip-mute'
}
</script>

<style scoped>
.trace {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.trace-subject {
  margin: 0;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.5;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.tabs {
  display: flex;
  gap: 6px;
  border-bottom: 1px solid var(--line);
}
.tab {
  padding: 8px 12px;
  border: 0;
  background: transparent;
  color: var(--ink-3);
  font-size: 13px;
  cursor: pointer;
  border-bottom: 2px solid transparent;
}
.tab.on {
  color: var(--accent);
  border-bottom-color: var(--accent);
  font-weight: 600;
}
.trace-note {
  margin: 0;
  color: var(--ink-3);
  font-size: 12px;
}
.trace-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.trace-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface-2);
}
.trace-row.version {
  align-items: flex-start;
}
.trace-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.trace-main b {
  font-size: 13px;
  font-weight: 500;
  color: var(--ink);
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}
.muted {
  color: var(--ink-3);
  font-size: 12px;
}
.empty {
  margin: 0;
  padding: 18px 0;
  text-align: center;
  color: var(--ink-3);
  font-size: 13px;
}
.restore-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  border: 1px solid var(--line-strong);
  border-radius: var(--r-card);
  background: var(--surface);
  font-size: 12px;
  color: var(--ink-2);
}
.restore-bar span {
  flex: 1;
}
.trace-error {
  margin: 0;
  color: var(--danger, #b42318);
  font-size: 12px;
}
</style>
