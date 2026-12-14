<template>
  <section class="grades-body">
    <div class="stat-grid kpi-grid">
      <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" role="admin" />
    </div>

    <section class="card table-card">
      <header class="card-head">
        <div>
          <h2>
            成绩概览（按课程） <span class="chip chip-mute">{{ rows.length }} 门</span>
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
              <th class="w-140">平均总评</th>
              <th class="w-96">预警（&lt;60）</th>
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
                    <i
                      :class="scoreTone(row.avgFinalScore)"
                      :style="{ width: `${clampScore(row.avgFinalScore)}%` }"
                    />
                  </span>
                  <b>{{ formatScore(row.avgFinalScore) }}</b>
                </div>
              </td>
              <td>
                <span
                  class="chip"
                  :class="Number(row.atRiskCount) > 0 ? 'chip-warn' : 'chip-mute'"
                  >{{ row.atRiskCount }}</span
                >
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else-if="loading" class="empty-state compact"><b>正在加载…</b></div>
      <div v-else class="empty-state compact"><b>暂无在册课程</b></div>
    </section>

    <section class="card table-card">
      <header class="card-head">
        <div>
          <h2>学习预警名单</h2>
        </div>
        <div class="filter-row class-tools">
          <select
            v-model="groupBy"
            class="input filter-select"
            aria-label="预警分组维度"
            @change="loadRisk"
          >
            <option value="course">按课程</option>
            <option value="adminClass">按行政班</option>
            <option value="teachingClass">按教学班</option>
          </select>
        </div>
      </header>
      <div v-if="riskRows.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>分组</th>
              <th class="w-96">总人数</th>
              <th class="w-96">预警人数</th>
              <th class="w-96">预警率</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(row, index) in riskRows" :key="String(index)">
              <td>
                <b>{{ row.group }}</b>
              </td>
              <td>{{ row.total }}</td>
              <td>{{ row.atRisk }}</td>
              <td>
                <div class="meter-cell">
                  <span class="meter-track">
                    <i
                      :class="rateTone(row.atRisk, row.total)"
                      :style="{ width: `${riskRatePct(row.atRisk, row.total)}%` }"
                    />
                  </span>
                  <b>{{ riskRateText(row.atRisk, row.total) }}</b>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else-if="loading" class="empty-state compact"><b>正在加载预警…</b></div>
      <div v-else class="empty-state compact"><b>暂无预警数据</b></div>
    </section>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import Stat from '../../../design/components/Stat.vue'
import request from '@/shared/api/request'
import { useUi } from '../../../design/composables/ui'
import { pickList, unwrap } from '@/shared/utils/response'
import type { Metric } from '../../../app/navigation/nav'

interface SummaryRow {
  courseId?: number | string
  courseName?: string
  courseCode?: string
  studentCount?: number
  avgFinalScore?: number | null
  atRiskCount?: number
}

interface RiskRow {
  group?: string
  total?: number
  atRisk?: number
}

const { toast } = useUi()
const rows = ref<SummaryRow[]>([])
const riskRows = ref<RiskRow[]>([])
const riskTotals = ref({ loaded: false, students: 0, atRisk: 0 })
const loading = ref(false)
const groupBy = ref('course')

const totals = computed(() => {
  let students = 0
  let atRisk = 0
  let scoreSum = 0
  let scoreWeight = 0
  for (const row of rows.value) {
    const count = Number(row.studentCount) || 0
    students += count
    atRisk += Number(row.atRiskCount) || 0
    if (row.avgFinalScore != null && Number.isFinite(Number(row.avgFinalScore))) {
      scoreSum += Number(row.avgFinalScore) * count
      scoreWeight += count
    }
  }
  return { students, atRisk, avgScore: scoreWeight ? scoreSum / scoreWeight : null }
})

const metrics = computed<Metric[]>(() => [
  { label: '在册课程', value: rows.value.length, unit: '门', note: '在册课程', icon: 'building' },
  {
    label: '在学人次',
    value: riskTotals.value.loaded ? riskTotals.value.students : totals.value.students,
    unit: '人',
    note: '在读学生',
    icon: 'users',
    tone: 'ok',
  },
  {
    label: '加权平均总评',
    value: totals.value.avgScore == null ? '—' : totals.value.avgScore.toFixed(1),
    note: '按在学人数加权',
    icon: 'award',
  },
  {
    label: '预警人数',
    value: riskTotals.value.loaded ? riskTotals.value.atRisk : totals.value.atRisk,
    unit: '人',
    note: '总评<60 或进度<40%',
    icon: 'shield',
    tone:
      (riskTotals.value.loaded ? riskTotals.value.atRisk : totals.value.atRisk) > 0
        ? 'warn'
        : undefined,
  },
])

function formatScore(value: unknown): string {
  if (value == null || value === '') return '—'
  const number = Number(value)
  return Number.isFinite(number) ? number.toFixed(1) : '—'
}

function clampScore(value: unknown): number {
  const number = Number(value)
  if (!Number.isFinite(number)) return 0
  return Math.min(100, Math.max(0, number))
}

function scoreTone(value: unknown): string {
  const number = Number(value)
  if (!Number.isFinite(number)) return 'is-mute'
  if (number < 60) return 'is-danger'
  if (number < 75) return 'is-warn'
  return 'is-ok'
}

function riskRatePct(atRisk: unknown, total: unknown): number {
  const count = Number(total)
  const risk = Number(atRisk)
  if (!Number.isFinite(count) || count <= 0 || !Number.isFinite(risk)) return 0
  return Math.min(100, Math.max(0, Math.round((risk * 100) / count)))
}

function riskRateText(atRisk: unknown, total: unknown): string {
  const count = Number(total)
  if (!Number.isFinite(count) || count <= 0) return '—'
  return `${riskRatePct(atRisk, total)}%`
}

function rateTone(atRisk: unknown, total: unknown): string {
  const count = Number(total)
  if (!Number.isFinite(count) || count <= 0) return 'is-mute'
  const pct = riskRatePct(atRisk, total)
  if (pct <= 0) return 'is-mute'
  if (pct >= 20) return 'is-danger'
  return 'is-warn'
}

async function load() {
  loading.value = true
  try {
    rows.value = pickList<SummaryRow>(unwrap(await request.get('/analytics/teaching-summary')))
  } catch (error) {
    const err = error as { response?: { data?: { message?: string } } }
    toast(err?.response?.data?.message || '成绩概览加载失败', 'danger')
  } finally {
    loading.value = false
  }
}

async function loadRisk() {
  try {
    const payload = unwrap(
      await request.get('/analytics/at-risk/students', { params: { groupBy: groupBy.value } }),
    ) as { totalStudents?: number; atRiskCount?: number }
    riskRows.value = pickList<RiskRow>(payload)
    riskTotals.value = {
      loaded: true,
      students: Number(payload.totalStudents) || 0,
      atRisk: Number(payload.atRiskCount) || 0,
    }
  } catch (error) {
    const err = error as { response?: { data?: { message?: string } } }
    toast(err?.response?.data?.message || '预警数据加载失败', 'danger')
  }
}

onMounted(() => {
  void load()
  void loadRisk()
})
</script>

<style scoped>
.grades-body {
  display: grid;
  gap: 14px;
}
.class-tools {
  width: auto;
  justify-content: flex-end;
}
.filter-select {
  width: 140px;
  height: 30px;
}
</style>
