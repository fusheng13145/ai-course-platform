<template>
  <section class="module">
    <PageHead title="学情分析">
      <template #actions>
        <button class="btn btn-ghost" :disabled="loading" @click="load">
          {{ loading ? '加载中…' : '刷新' }}
        </button>
      </template>
    </PageHead>

    <div class="stat-grid kpi-grid">
      <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" role="teacher" />
    </div>

    <section class="card analytics-card">
      <header class="card-head">
        <div>
          <h2>
            课程学情 <span class="chip chip-mute">{{ rows.length }} 门课</span>
          </h2>
        </div>
      </header>

      <div v-if="loading" class="empty-state compact">
        <b>正在加载学情…</b>
      </div>
      <div v-else-if="error" class="empty-state compact">
        <b>{{ error }}</b>
        <button class="btn btn-ghost" @click="load">重试</button>
      </div>
      <div v-else-if="rows.length" class="an-list">
        <div class="an-head" aria-hidden="true">
          <span>课程</span>
          <span>学生</span>
          <span>平均章节完成度</span>
          <span>待批阅</span>
        </div>
        <div v-for="row in rows" :key="row.courseId" class="an-row">
          <div class="an-course">
            <RouterLink class="analytics-course" :to="`/teacher/courses/${row.courseId}`">
              {{ row.name }}
            </RouterLink>
            <small v-if="row.code" class="analytics-code">{{ row.code }}</small>
          </div>
          <span class="an-num">{{ row.studentCount }} 人</span>
          <div class="an-progress">
            <span class="an-track">
              <i :style="{ width: `${clampPct(row.avgProgress)}%` }" />
            </span>
            <b>{{ formatPercent(row.avgProgress) }}</b>
          </div>
          <span class="an-pending" :class="{ 'is-hot': row.pendingGrading > 0 }">
            {{ row.pendingGrading }} 份
          </span>
        </div>
        <footer class="an-foot">
          <span>合计 {{ totalStudents }} 人</span>
          <span>加权平均进度 {{ formatPercent(weightedProgress) }}</span>
          <span>{{ totalPending }} 份待批阅</span>
        </footer>
      </div>
      <div v-else class="empty-state compact">
        <b>还没有可统计的课程</b>
      </div>
    </section>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import PageHead from '../../../design/components/PageHead.vue'
import Stat from '../../../design/components/Stat.vue'
import analyticsTeacherApi from '@/features/analytics/api/teacher'
import { unwrap } from '@/shared/utils/response'
import type { Metric } from '../../../app/navigation/nav'

interface CourseRow {
  courseId: number
  name: string
  code: string
  studentCount: number
  avgProgress: number
  pendingGrading: number
}

interface TeacherDashboard {
  courseCount?: number
  studentCount?: number
  pendingGrading?: number
  avgScore?: number
  courseCards?: Array<Record<string, unknown>>
  /** 后端聚合异常时回填的兜底形态：带 error 的读数不可信 */
  error?: string
}

const dashboard = ref<TeacherDashboard | null>(null)
const loading = ref(false)
const error = ref('')

// 与首页同源：/teacher/dashboard 的 courseCards 由 getMyCourseSummaries 逐课聚合，
// 因此「合计」一定等于首页的 studentCount（同一批选课记录），不另立口径。
const rows = computed<CourseRow[]>(() => {
  const cards = dashboard.value?.courseCards
  if (!Array.isArray(cards)) return []
  return cards
    .filter((card) => card && typeof card === 'object')
    .map((card) => ({
      courseId: Number(card.courseId) || 0,
      name: String(card.name ?? `课程 #${card.courseId ?? ''}`),
      code: String(card.code ?? ''),
      studentCount: Number(card.studentCount) || 0,
      avgProgress: Number(card.avgProgress) || 0,
      pendingGrading: Number(card.pendingGrading) || 0,
    }))
})

const totalStudents = computed(() => rows.value.reduce((sum, row) => sum + row.studentCount, 0))
const totalPending = computed(() => rows.value.reduce((sum, row) => sum + row.pendingGrading, 0))
/** 课程均值的加权回填：按学生数加权，避免 60 人课与 1 人课同权 */
const weightedProgress = computed(() => {
  if (!totalStudents.value) return 0
  const total = rows.value.reduce((sum, row) => sum + row.avgProgress * row.studentCount, 0)
  return total / totalStudents.value
})

const metrics = computed<Metric[]>(() => {
  const data = dashboard.value
  return [
    {
      label: '学生',
      value: typeof data?.studentCount === 'number' ? data.studentCount : totalStudents.value,
      unit: '人',
      icon: 'users',
    },
    {
      label: '课程',
      value: typeof data?.courseCount === 'number' ? data.courseCount : rows.value.length,
      unit: '门',
      icon: 'book',
    },
    {
      label: '作业均分',
      value: Number(data?.avgScore ?? 0).toFixed(1),
      icon: 'chart',
      tone: 'info',
    },
    {
      label: '待批阅',
      value: typeof data?.pendingGrading === 'number' ? data.pendingGrading : totalPending.value,
      unit: '份',
      icon: 'check',
      tone: 'warn',
    },
  ]
})

function formatPercent(value: number): string {
  const number = Number(value)
  return Number.isFinite(number) ? `${number.toFixed(1)}%` : '—'
}

function clampPct(value: number): number {
  const number = Number(value)
  if (!Number.isFinite(number)) return 0
  return Math.min(100, Math.max(0, number))
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const data = unwrap<TeacherDashboard>(await analyticsTeacherApi.getTeacherDashboard())
    if (!data || typeof data !== 'object' || data.error) {
      dashboard.value = null
      error.value = '学情数据加载失败'
      return
    }
    dashboard.value = data
  } catch {
    dashboard.value = null
    error.value = '学情数据加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.analytics-card {
  overflow: hidden;
}

.an-head,
.an-row {
  display: grid;
  grid-template-columns: minmax(0, 1.6fr) 88px minmax(180px, 1fr) 88px;
  align-items: center;
  gap: 14px;
  padding: 0 18px;
}

.an-head {
  height: 34px;
  border-bottom: 1px solid var(--line-soft);
  color: var(--ink-4);
  font-size: 10.5px;
  letter-spacing: 0.04em;
}

.an-row {
  min-height: 52px;
  border-bottom: 1px solid var(--line-soft);
}

.an-row:last-of-type {
  border-bottom: 0;
}

.an-row:hover {
  background: var(--glass-wash);
}

.an-course {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}

.analytics-course {
  color: var(--ink);
  font-size: var(--fs-compact);
  font-weight: 550;
  text-decoration: none;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.analytics-course:hover {
  color: var(--accent);
  text-decoration: underline;
}

.analytics-code {
  flex: none;
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 10.5px;
}

.an-num {
  color: var(--ink-2);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.an-progress {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.an-track {
  flex: 1;
  height: 6px;
  border-radius: var(--r-chip);
  background: var(--surface-3);
  overflow: hidden;
}

.an-track i {
  display: block;
  height: 100%;
  border-radius: var(--r-chip);
  background: var(--accent);
}

.an-progress b {
  flex: none;
  width: 46px;
  color: var(--ink-2);
  font-size: 11.5px;
  font-weight: 550;
  font-variant-numeric: tabular-nums;
  text-align: right;
}

.an-pending {
  justify-self: start;
  color: var(--ink-3);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.an-pending.is-hot {
  color: var(--accent-2-strong);
  font-weight: 600;
}

.an-foot {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 20px;
  padding: 12px 18px;
  border-top: 1px solid var(--line-soft);
  color: var(--ink-3);
  font-size: 11.5px;
  font-variant-numeric: tabular-nums;
}

@media (max-width: 760px) {
  .an-head {
    display: none;
  }

  .an-row {
    grid-template-columns: minmax(0, 1fr) auto;
    grid-template-areas:
      'course pending'
      'progress progress';
    gap: 8px 12px;
    padding: 12px 16px;
  }

  .an-course {
    grid-area: course;
  }

  .an-num {
    display: none;
  }

  .an-progress {
    grid-area: progress;
  }

  .an-pending {
    grid-area: pending;
    justify-self: end;
  }
}
</style>


