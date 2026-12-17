<template>
  <section class="analytics">
    <div class="course-tab-bar">
      <div>
        <h2>学情分析</h2>
      </div>
      <div class="course-tab-actions">
        <select
          v-if="!courseId"
          v-model.number="picked"
          class="input course-pick"
          aria-label="选择课程"
        >
          <option :value="0">选择课程</option>
          <option v-for="course in courses" :key="course.id" :value="Number(course.id)">
            {{ course.name || course.title }}
          </option>
        </select>
        <button class="icon-btn" :disabled="loading" title="刷新" aria-label="刷新" @click="load">
          <Icon name="refresh" />
        </button>
      </div>
    </div>

    <div v-if="loadError" class="callout">
      <span>数据可用性</span>
      <p>{{ loadError }}</p>
    </div>

    <div v-if="loading && !metrics.length" class="empty-state compact">
      <b>正在加载课程指标…</b>
    </div>
    <div v-else-if="metrics.length" class="stat-grid kpi-grid">
      <Stat v-for="metric in metrics" :key="metric.label" :metric="metric" role="teacher" />
    </div>

    <div class="analytics-grid">
      <section class="card">
        <header class="card-head">
          <div>
            <h2>
              分数段分布 <span class="chip chip-mute">{{ extra.count ?? 0 }} 人</span>
            </h2>
          </div>
        </header>
        <div v-if="buckets.length" class="bar-chart">
          <div
            v-for="bucket in buckets"
            :key="bucket.range"
            class="bar-col"
            :class="{ 'is-peak': bucket.count > 0 && bucket.count === peakCount }"
          >
            <span class="bar-val">
              {{ bucket.count }}<em>{{ bucket.pct }}%</em>
            </span>
            <span class="bar-track">
              <i class="bar" :style="{ '--v': `${bucket.pct}%` }"></i>
            </span>
            <span class="bar-label">{{ bucket.range }}</span>
          </div>
        </div>
        <div v-else-if="histError" class="empty-state compact">
          <b>成绩分布未能加载</b>
        </div>
        <div v-else class="empty-state compact">
          <b>尚无人成绩可统计</b>
        </div>
      </section>

      <section class="card">
        <header class="card-head">
          <div>
            <h2>
              及格与优秀
              <span v-if="extra.count" class="chip chip-mute">{{ extra.count }} 人</span>
            </h2>
          </div>
        </header>
        <ul v-if="extra.count" class="rate-list">
          <li>
            <span class="r-label">及格率（≥60）</span>
            <span class="r-track"><i :style="{ width: `${passRatePct}%` }" /></span>
            <b class="r-num">{{ rateText(passRate) }}</b>
          </li>
          <li>
            <span class="r-label">优秀率（≥90）</span>
            <span class="r-track r-track--ok"
              ><i :style="{ width: `${excellentRatePct}%` }"
            /></span>
            <b class="r-num">{{ rateText(excellentRate) }}</b>
          </li>
        </ul>
        <dl v-if="extra.count" class="score-summary">
          <div>
            <dt>平均分</dt>
            <dd>{{ formatScore(extra.avgScore) }}</dd>
          </div>
          <div>
            <dt>最高分</dt>
            <dd>{{ formatScore(extra.maxScore) }}</dd>
          </div>
          <div>
            <dt>最低分</dt>
            <dd>{{ formatScore(extra.minScore) }}</dd>
          </div>
        </dl>
        <div v-if="!extra.count" class="empty-state compact">
          <b>暂无成绩样本</b>
        </div>
      </section>
    </div>

    <InterventionPanel
      v-if="props.courseId || picked"
      :course-id="Number(props.courseId || picked)"
    />
  </section>
  <CapabilityPanel
    v-if="props.courseId || picked"
    title="课程运行报告与预警"
    :course-id="Number(props.courseId || picked)"
    :action-ids="['report-create', 'report-list', 'report-xlsx', 'class-profile', 'thresholds']"
  />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, onMounted, ref, watch } from 'vue'
import Stat from '../../../../design/components/Stat.vue'
import Icon from '../../../../design/components/Icon.vue'
import InterventionPanel from './InterventionPanel.vue'
import { useUi } from '../../../../design/composables/ui'
import analyticsApi from '@/features/analytics/api/analytics'
import { getAllMyCourses } from '@/features/course/api/course'
import logger from '@/shared/utils/logger'
import type { Metric } from '../../../../app/navigation/nav'

const BUCKET_ORDER = [
  '0-59（不及格）',
  '60-69（及格）',
  '70-79（中等）',
  '80-89（良好）',
  '90-100（优秀）',
]

interface Bucket {
  range: string
  count: number
  pct: number
}

interface ExtraStats {
  count?: number
  avgScore?: number | null
  maxScore?: number | null
  minScore?: number | null
}

interface HistogramPayload {
  total?: number
  distribution?: Record<string, number>
  passRate?: number | null
  excellentRate?: number | null
  average?: number | null
  maxScore?: number | null
  minScore?: number | null
}

const props = defineProps<{ courseId?: number }>()
const { toast } = useUi()

const loading = ref(false)
const metrics = ref<Metric[]>([])
const buckets = ref<Bucket[]>([])
const extra = ref<ExtraStats>({})
const passRate = ref<number | null>(null)
const excellentRate = ref<number | null>(null)
const histError = ref(false)
const loadError = ref('')
const picked = ref(0)
const courses = ref<{ id: number | string; name?: string; title?: string }[]>([])

const passRatePct = computed(() => toPct(passRate.value))
const excellentRatePct = computed(() => toPct(excellentRate.value))
const peakCount = computed(() => Math.max(0, ...buckets.value.map((bucket) => bucket.count)))

function toPct(value: number | null): number {
  if (value === null || value === undefined) return 0
  const number = Number(value)
  if (!Number.isFinite(number)) return 0
  return number >= 0 && number <= 1.0001 ? Math.round(number * 100) : Math.round(number)
}

function display(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  return String(value)
}

/** 分数统一一位小数，避免 83.446 这类原始浮点直接上屏 */
function formatScore(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  const number = Number(value)
  return Number.isFinite(number) ? number.toFixed(1) : String(value)
}

function pctValue(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  return `${toPct(Number(value))}%`
}

/** 无样本或读数不可用时不谎报 0% */
function rateText(value: number | null): string {
  if (histError.value || value === null || !extra.value.count) return '—'
  return `${toPct(value)}%`
}

async function load() {
  const target = props.courseId || picked.value
  if (!target) {
    metrics.value = []
    buckets.value = []
    extra.value = {}
    passRate.value = null
    excellentRate.value = null
    histError.value = false
    loadError.value = ''
    return
  }
  loading.value = true
  loadError.value = ''
  histError.value = false
  const notices: string[] = []
  // 两路端点相互独立：任一路失败不得拖垮另一路，也不得把失败伪装成 0 值
  const [courseRes, histRes] = await Promise.allSettled([
    analyticsApi.getCourseAnalytics(target),
    analyticsApi.getGradeHistogram(target),
  ])

  if (courseRes.status === 'fulfilled') {
    const body = courseRes.value as { data?: Record<string, unknown> }
    const a = (body?.data ?? body ?? {}) as Record<string, unknown>
    metrics.value = [
      {
        label: '选课学生',
        value: display(a.enrollmentCount ?? 0),
        unit: '人',
        note: '课程级',
        icon: 'users',
      },
      {
        label: '平均分',
        value: formatScore(a.averageScore),
        unit: '分',
        note: '已录入成绩',
        icon: 'chart',
        tone: 'warn',
      },
      {
        label: '平均进度',
        value: pctValue(a.averageProgress),
        note: '章节完成度口径',
        icon: 'check',
        tone: 'ok',
      },
    ]
  } else {
    logger.error('加载课程指标失败', courseRes.reason)
    metrics.value = []
    notices.push('课程指标未能加载。')
  }

  if (histRes.status === 'fulfilled') {
    const body = histRes.value as { data?: HistogramPayload }
    const h = (body?.data ?? body ?? {}) as HistogramPayload
    const total = Number(h.total) || 0
    buckets.value =
      total > 0
        ? BUCKET_ORDER.map((range) => ({
            range,
            count: Number(h.distribution?.[range] ?? 0),
            pct: 0,
          })).map((bucket) => ({
            ...bucket,
            pct: Math.round((bucket.count / Math.max(1, total)) * 100),
          }))
        : []
    passRate.value = h.passRate ?? 0
    excellentRate.value = h.excellentRate ?? 0
    extra.value =
      total > 0
        ? { count: total, avgScore: h.average, maxScore: h.maxScore, minScore: h.minScore }
        : {}
  } else {
    logger.error('加载成绩分布失败', histRes.reason)
    buckets.value = []
    extra.value = {}
    passRate.value = null
    excellentRate.value = null
    histError.value = true
    notices.push('成绩分布未能加载。')
  }

  loadError.value = notices.join('')
  if (notices.length) toast('部分学情读数不可用', 'warn')
  loading.value = false
}

watch(() => props.courseId, load, { immediate: true })
watch(picked, load)

async function loadCourses() {
  try {
    courses.value = (await getAllMyCourses()) as typeof courses.value
  } catch (error) {
    logger.error('加载教师课程失败', error)
    courses.value = []
  }
}

// 全局「学情分析」页没有课程上下文，需要自带课程选择器
onMounted(() => {
  if (!props.courseId) void loadCourses()
})
</script>

<style scoped>
.analytics {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.analytics-grid {
  display: grid;
  grid-template-columns: 1.4fr 1fr;
  gap: 14px;
}
.analytics-grid > .card {
  display: flex;
  flex-direction: column;
}
.bar-chart {
  display: flex;
  align-items: stretch;
  gap: 14px;
  height: 210px;
  padding: 10px 6px 0;
  border-bottom: 1px solid var(--line);
}
.bar-col {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  height: 100%;
  min-width: 0;
}
.bar-track {
  flex: 1;
  width: 100%;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  min-height: 0;
}
.bar-col .bar {
  width: 100%;
  max-width: 46px;
  height: var(--v, 0%);
  min-height: 2px;
  border-radius: var(--r-chip) var(--r-chip) 0 0;
  background: var(--accent);
  transition: opacity 0.15s ease;
}
.bar-col:hover .bar {
  opacity: 0.7;
}
.bar-col.is-peak .bar {
  background: var(--accent-strong);
}
.bar-val {
  display: flex;
  align-items: baseline;
  gap: 4px;
  font-family: var(--font-display);
  font-size: 14px;
  color: var(--ink-2);
  font-variant-numeric: tabular-nums;
}
.bar-val em {
  color: var(--ink-4);
  font-family: var(--font-body);
  font-size: 10px;
  font-style: normal;
}
.bar-label {
  font-size: 12px;
  color: var(--ink-3);
  text-align: center;
}
.bar-col.is-peak .bar-label {
  color: var(--ink);
  font-weight: 600;
}
.rate-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.rate-list li {
  display: grid;
  grid-template-columns: 1fr;
  gap: 6px;
}
.r-label {
  font-size: 12px;
  color: var(--ink-2);
}
.r-track {
  height: 10px;
  border-radius: var(--r-ctl);
  background: var(--surface-3);
  overflow: hidden;
}
.r-track i {
  display: block;
  height: 100%;
  background: var(--accent);
  border-radius: inherit;
  transition: width 0.3s var(--ease);
}
.r-track--ok {
  background: var(--ok-soft);
}
.r-track--ok i {
  background: var(--ok);
}
.r-num {
  font-family: var(--font-display);
  font-size: 18px;
}
.score-summary {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin: auto 0 0;
  padding: 14px 0 0;
  border-top: 1px solid var(--line-soft);
}
.score-summary div {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}
.score-summary dt {
  color: var(--ink-4);
  font-size: 10.5px;
}
.score-summary dd {
  margin: 0;
  color: var(--ink);
  font-family: var(--font-display);
  font-size: 18px;
  font-variant-numeric: tabular-nums;
}
@media (max-width: 1100px) {
  .analytics-grid {
    grid-template-columns: 1fr;
  }
}
</style>
