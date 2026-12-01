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

    <section class="card">
      <header class="card-head">
        <div>
          <h2>按课程分布</h2>
        </div>
        <span class="chip">{{ rows.length }} 门课</span>
      </header>

      <div v-if="loading" class="empty-state compact">
        <b>正在加载学情…</b>
      </div>
      <div v-else-if="error" class="empty-state compact">
        <b>{{ error }}</b>
        <button class="btn btn-ghost" @click="load">重试</button>
      </div>
      <div v-else-if="rows.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>课程</th>
              <th class="w-96">学生</th>
              <th class="w-96">平均进度</th>
              <th class="w-96">完成率</th>
              <th class="w-96">待批阅</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in rows" :key="row.courseId" class="analytics-row">
              <td>
                <RouterLink class="analytics-course" :to="`/teacher/courses/${row.courseId}`">
                  {{ row.name }}
                </RouterLink>
                <small v-if="row.code" class="analytics-code">{{ row.code }}</small>
              </td>
              <td>{{ row.studentCount }} 人</td>
              <td>{{ formatPercent(row.avgProgress) }}</td>
              <td>{{ formatPercent(row.completionRate) }}</td>
              <td>{{ row.pendingGrading }} 份</td>
            </tr>
          </tbody>
          <tfoot>
            <tr>
              <td>合计</td>
              <td>{{ totalStudents }} 人</td>
              <td>—</td>
              <td>—</td>
              <td>{{ totalPending }} 份</td>
            </tr>
          </tfoot>
        </table>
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
import PageHead from '../../components/PageHead.vue'
import Stat from '../../components/Stat.vue'
import teacherApi from '@/api/teacher'
import { unwrap } from '@/utils/response'
import type { Metric } from '../../nav'

interface CourseRow {
  courseId: number
  name: string
  code: string
  studentCount: number
  avgProgress: number
  completionRate: number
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
      completionRate: Number(card.completionRate) || 0,
      pendingGrading: Number(card.pendingGrading) || 0,
    }))
})

const totalStudents = computed(() => rows.value.reduce((sum, row) => sum + row.studentCount, 0))
const totalPending = computed(() => rows.value.reduce((sum, row) => sum + row.pendingGrading, 0))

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
  return `${Number(value).toFixed(1)}%`
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const data = unwrap<TeacherDashboard>(await teacherApi.getTeacherDashboard())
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
.analytics-course {
  color: var(--ink);
  font-weight: 500;
  text-decoration: none;
}

.analytics-course:hover {
  color: var(--accent);
  text-decoration: underline;
}

.analytics-code {
  margin-left: 8px;
  color: var(--ink-3);
}

.empty-state {
  align-items: flex-start;
  gap: 8px;
}

.table-wrap tfoot td {
  border-top: 1px solid var(--line);
  color: var(--ink-2);
  font-weight: 500;
}
</style>
