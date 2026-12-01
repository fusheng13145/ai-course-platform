<template>
  <section class="module">
    <PageHead title="待批阅">
      <template #actions>
        <button class="btn btn-ghost" :disabled="loading" @click="load">
          {{ loading ? '加载中…' : '刷新' }}
        </button>
      </template>
    </PageHead>

    <div class="stat-grid kpi-grid">
      <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" role="teacher" />
    </div>

    <section v-if="groups.length" class="pending-groups">
      <article v-for="group in groups" :key="group.courseId" class="card pending-group">
        <header class="card-head">
          <div>
            <h2>{{ group.courseName }}</h2>
          </div>
          <span class="chip chip-warn">{{ group.total }} 份待批</span>
        </header>
        <ul class="pending-list">
          <li v-for="item in group.items" :key="item.taskId">
            <button class="pending-row" @click="openTask(item)">
              <span class="pending-main">
                <b>{{ item.taskTitle }}</b>
                <small>
                  {{ item.taskType || '作业' }} · 截止
                  {{ item.dueDate ? formatDate(item.dueDate) : '未设置' }}
                </small>
              </span>
              <Icon name="arrow" />
            </button>
          </li>
        </ul>
      </article>
    </section>

    <div v-else-if="loading" class="empty-state compact">
      <b>正在加载待批阅…</b>
    </div>
    <div v-else class="empty-state compact">
      <span class="e-ico"><Icon name="check" /></span>
      <b>当前没有待批阅的提交</b>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import PageHead from '../../components/PageHead.vue'
import Stat from '../../components/Stat.vue'
import Icon from '../../components/Icon.vue'
import { useUi } from '../../composables/ui'
import taskApi from '@/api/task'
import { unwrap } from '@/utils/response'
import type { Metric } from '../../nav'

interface PendingItem {
  courseId: number
  courseName?: string
  taskId: number
  taskTitle?: string
  taskType?: string
  dueDate?: string
  pendingCount: number
}

interface PendingGroup {
  courseId: number
  courseName: string
  total: number
  items: PendingItem[]
}

const router = useRouter()
const ui = useUi()
const items = ref<PendingItem[]>([])
const loading = ref(false)

const groups = computed<PendingGroup[]>(() => {
  const buckets = new Map<number, PendingGroup>()
  for (const item of items.value) {
    const bucket = buckets.get(item.courseId) ?? {
      courseId: item.courseId,
      courseName: item.courseName || `课程 #${item.courseId}`,
      total: 0,
      items: [],
    }
    bucket.items.push(item)
    bucket.total += Number(item.pendingCount) || 0
    buckets.set(item.courseId, bucket)
  }
  return [...buckets.values()]
})

const metrics = computed<Metric[]>(() => {
  const total = groups.value.reduce((sum, group) => sum + group.total, 0)
  return [
    { label: '待批阅', value: total, unit: '份', icon: 'check', tone: 'warn' },
    { label: '涉及课程', value: groups.value.length, unit: '门', icon: 'book' },
    { label: '涉及作业', value: items.value.length, unit: '个', icon: 'file' },
  ]
})

function formatDate(value: string): string {
  return String(value).replace('T', ' ').slice(0, 16)
}

function openTask(item: PendingItem) {
  void router.push({
    path: `/teacher/courses/${item.courseId}/grading`,
    query: { taskId: String(item.taskId) },
  })
}

async function load() {
  loading.value = true
  try {
    const rows = unwrap<PendingItem[]>(await taskApi.getPendingGradingSummary())
    items.value = Array.isArray(rows) ? rows : []
  } catch {
    ui.toast('待批阅加载失败，请稍后重试', 'danger')
    items.value = []
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.pending-groups {
  display: grid;
  gap: 16px;
}
.pending-list {
  display: grid;
  gap: 4px;
  list-style: none;
  margin: 0;
  padding: 0;
}
.pending-row {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  padding: 10px 12px;
  border: 1px solid transparent;
  border-radius: var(--r-md);
  background: none;
  color: inherit;
  text-align: left;
  cursor: pointer;
  transition:
    background-color 0.15s,
    border-color 0.15s;
}
.pending-row:hover,
.pending-row:focus-visible {
  border-color: var(--line);
  background: var(--surface-2);
  outline: none;
}
.pending-main {
  display: grid;
  flex: 1 1 auto;
  gap: 2px;
  min-width: 0;
}
.pending-main b {
  font-weight: 600;
}
.pending-main small {
  color: var(--ink-3);
}
.pending-row .icon {
  width: 15px;
  height: 15px;
  color: var(--ink-4);
}
</style>
