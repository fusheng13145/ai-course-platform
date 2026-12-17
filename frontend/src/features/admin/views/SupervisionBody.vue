<template>
  <section class="supervision-body">
    <div class="tabs page-tabs" role="tablist" aria-label="教学监督">
      <button
        class="btn btn-sm"
        :class="{ 'is-active': activeTab === 'summary' }"
        role="tab"
        :aria-selected="activeTab === 'summary'"
        @click="activeTab = 'summary'"
      >
        课程运行
      </button>
      <button
        class="btn btn-sm"
        :class="{ 'is-active': activeTab === 'analytics' }"
        role="tab"
        :aria-selected="activeTab === 'analytics'"
        data-testid="supervision-analytics-tab"
        @click="activeTab = 'analytics'"
      >
        数据分析
      </button>
      <button
        class="btn btn-sm"
        :class="{ 'is-active': activeTab === 'campus' }"
        role="tab"
        :aria-selected="activeTab === 'campus'"
        data-testid="supervision-campus-tab"
        @click="openCampus"
      >
        校级大屏
      </button>
    </div>

    <template v-if="activeTab === 'summary'">
      <div class="stat-grid kpi-grid">
        <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" role="admin" />
      </div>
      <section class="card table-card">
        <header class="card-head">
          <div>
            <h2>
              课程运行总览 <span class="chip chip-mute">{{ rows.length }} 门</span>
            </h2>
          </div>
          <div class="filter-row class-tools">
            <button class="btn btn-sm" :disabled="loading" @click="load">
              {{ loading ? '刷新中…' : '刷新' }}
            </button>
          </div>
        </header>
        <div v-if="rows.length" class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>课程</th>
                <th class="w-96">在学</th>
                <th class="w-140">平均进度</th>
                <th class="w-96">进行中考试</th>
                <th class="w-96">待批阅</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="String(row.courseId)">
                <td>
                  <b>{{ row.courseName }}</b
                  ><small class="cell-sub">{{ row.courseCode || '' }}</small>
                </td>
                <td>{{ row.studentCount }}</td>
                <td>
                  <div class="meter-cell">
                    <span class="meter-track">
                      <i :style="{ width: `${clampProgress(row.avgProgress)}%` }" />
                    </span>
                    <b>{{ formatProgress(row.avgProgress) }}</b>
                  </div>
                </td>
                <td>
                  <span
                    class="chip"
                    :class="Number(row.activeExams) > 0 ? 'chip-warn' : 'chip-mute'"
                    >{{ row.activeExams }}</span
                  >
                </td>
                <td>
                  <span
                    class="chip"
                    :class="Number(row.pendingGrading) > 0 ? 'chip-warn' : 'chip-mute'"
                    >{{ row.pendingGrading }}</span
                  >
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else-if="loading" class="empty-state compact"><b>正在加载…</b></div>
        <div v-else class="empty-state compact"><b>暂无在册课程</b></div>
      </section>
    </template>

    <AdminAnalyticsPanel v-else-if="activeTab === 'analytics'" />

    <template v-else>
      <div class="stat-grid kpi-grid">
        <Stat v-for="metric in campusMetrics" :key="metric.label" :metric="metric" role="admin" />
      </div>
      <section class="card table-card">
        <header class="card-head">
          <div>
            <h2>
              学院下钻 <span class="chip chip-mute">{{ campusColleges.length }} 个学院</span>
            </h2>
          </div>
          <div class="filter-row class-tools">
            <button class="btn btn-sm" :disabled="campusLoading" @click="loadCampus(true)">
              {{ campusLoading ? '刷新中…' : '刷新' }}
            </button>
          </div>
        </header>
        <div v-if="campusColleges.length" class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>学院</th>
                <th>课程</th>
                <th>选课</th>
                <th>7 日活动</th>
                <th>课程明细</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="col in campusColleges" :key="String(col.collegeId)">
                <td>{{ col.collegeName }}</td>
                <td>{{ col.courseCount }}</td>
                <td>{{ col.studentCount }}</td>
                <td>{{ col.weekActivityCount }}</td>
                <td>
                  <span v-for="c in col.courses" :key="String(c.course_id)" class="chip chip-mute">
                    {{ c.name }}（{{ c.students }}）
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else-if="campusLoading" class="empty-state compact"><b>正在加载…</b></div>
        <div v-else class="empty-state compact"><b>暂无学院数据</b></div>
      </section>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import Stat from '../../../design/components/Stat.vue'
import { useUi } from '../../../design/composables/ui'
import AdminAnalyticsPanel from '../../analytics/components/AdminAnalyticsPanel.vue'
import request from '@/shared/api/request'
import { pickList, unwrap } from '@/shared/utils/response'
import type { Metric } from '../../../app/navigation/nav'

interface SummaryRow {
  courseId?: number | string
  courseName?: string
  courseCode?: string
  studentCount?: number
  avgProgress?: number | null
  activeExams?: number
  pendingGrading?: number
}

const { toast } = useUi()
const activeTab = ref<'summary' | 'analytics' | 'campus'>('summary')
const rows = ref<SummaryRow[]>([])
const loading = ref(false)
const campusLoading = ref(false)
interface CampusCourse {
  course_id?: number
  name?: string
  students?: number
}
interface CampusCollege {
  collegeId?: number
  collegeName?: string
  courseCount?: number
  studentCount?: number
  weekActivityCount?: number
  courses?: CampusCourse[]
}
const campus = ref<{
  courseCount?: number
  studentEnrollments?: number
  aiCalls24h?: number
} | null>(null)
const campusColleges = ref<CampusCollege[]>([])
const campusMetrics = computed<Metric[]>(() => [
  {
    label: '启用课程',
    value: campus.value?.courseCount ?? 0,
    unit: '门',
    note: '全校在用',
    icon: 'building',
  },
  {
    label: '选课人次',
    value: campus.value?.studentEnrollments ?? 0,
    unit: '人次',
    note: '有效选课',
    icon: 'users',
    tone: 'ok',
  },
  {
    label: '近 24 小时 AI 调用',
    value: campus.value?.aiCalls24h ?? 0,
    unit: '次',
    note: '全站',
    icon: 'chart',
    tone: 'info',
  },
])

const metrics = computed<Metric[]>(() => [
  { label: '在册课程', value: rows.value.length, unit: '门', note: '在用课程', icon: 'building' },
  {
    label: '在学总人次',
    value: rows.value.reduce((sum, row) => sum + Number(row.studentCount || 0), 0),
    unit: '人',
    note: '在读学生',
    icon: 'users',
    tone: 'ok',
  },
  {
    label: '进行中考试',
    value: rows.value.reduce((sum, row) => sum + Number(row.activeExams || 0), 0),
    unit: '场',
    note: '开考中',
    icon: 'chart',
    tone: 'warn',
  },
  {
    label: '待批阅提交',
    value: rows.value.reduce((sum, row) => sum + Number(row.pendingGrading || 0), 0),
    unit: '份',
    note: '待批阅',
    icon: 'layers',
    tone: 'info',
  },
])

function clampProgress(value: unknown): number {
  const number = Number(value)
  if (!Number.isFinite(number)) return 0
  return Math.min(100, Math.max(0, number))
}

function formatProgress(value: unknown): string {
  if (value == null || value === '') return '—'
  const number = Number(value)
  return Number.isFinite(number) ? `${number.toFixed(1)}%` : '—'
}

async function load() {
  loading.value = true
  try {
    rows.value = pickList<SummaryRow>(unwrap(await request.get('/analytics/teaching-summary')))
  } catch (error) {
    const err = error as { response?: { data?: { message?: string } } }
    toast(err?.response?.data?.message || '教学总览加载失败', 'danger')
  } finally {
    loading.value = false
  }
}

async function loadCampus(refresh = false) {
  campusLoading.value = true
  try {
    const data = unwrap(
      await request.get('/admin/dashboard/campus', { params: refresh ? { refresh: true } : {} }),
    )
    const payload = (data || {}) as Record<string, unknown>
    campus.value = payload as {
      courseCount?: number
      studentEnrollments?: number
      aiCalls24h?: number
    }
    campusColleges.value = (payload.colleges || []) as CampusCollege[]
  } catch (error) {
    const err = error as { response?: { data?: { message?: string } } }
    toast(err?.response?.data?.message || '校级大屏加载失败', 'danger')
  } finally {
    campusLoading.value = false
  }
}

function openCampus() {
  activeTab.value = 'campus'
  if (!campus.value) void loadCampus()
}

onMounted(() => void load())
</script>

<style scoped>
.supervision-body {
  display: grid;
  gap: 14px;
}
.class-tools {
  width: auto;
  justify-content: flex-end;
}
</style>
