<template>
  <div class="course-overview">
    <div v-if="loadError" class="callout danger" data-testid="overview-error">
      <span>加载失败</span>
      <p>{{ loadError }}</p>
      <button class="btn btn-sm" :disabled="loading" @click="load">重试</button>
    </div>
    <div v-else-if="empty" class="callout" data-testid="overview-empty">
      <span>暂无数据</span>
    </div>
    <div v-else-if="loading" class="empty-state compact" data-testid="overview-loading">
      <b>正在加载总览…</b>
    </div>

    <div v-if="role === 'admin'" class="callout" data-testid="overview-admin-readonly">
      <span>管理员只读</span>
    </div>

    <div class="course-facts-strip" aria-label="课程数据">
      <div v-for="fact in factStrip" :key="fact.label" class="course-fact">
        <small>{{ fact.label }}</small>
        <b
          >{{ fact.value }}<u v-if="fact.unit">{{ fact.unit }}</u></b
        >
      </div>
    </div>

    <nav v-if="role !== 'admin'" class="course-entries" aria-label="课程学习入口">
      <button
        v-for="entry in studyEntries"
        :key="entry.tab"
        class="course-entry"
        type="button"
        @click="goTab(entry.tab)"
      >
        <small>{{ entry.label }}</small>
        <b>{{ entry.value }}</b>
        <span>{{ entry.note }}</span>
      </button>
    </nav>

    <div class="course-overview-cols">
      <section v-if="role !== 'admin'" class="card course-continue">
        <div class="course-progress-row">
          <span>已发布章节</span>
          <b>{{ chapterCountText }}</b>
        </div>
        <div class="course-progress-row">
          <span>起始章节</span>
          <b>{{ firstChapter || '--' }}</b>
        </div>
        <button class="btn btn-primary" @click="goTab('chapters')">
          继续学习 <Icon name="arrow" />
        </button>
      </section>

      <section class="card course-facts-card">
        <header class="card-head">
          <div>
            <h2>课程信息</h2>
          </div>
        </header>
        <div class="mini-defs">
          <div v-for="fact in courseFacts" :key="fact.label">
            <span>{{ fact.label }}</span
            ><b>{{ fact.value }}</b>
          </div>
        </div>
      </section>
    </div>

    <section v-if="descriptionText" class="card course-description">
      <header class="card-head">
        <div>
          <h2>课程简介</h2>
        </div>
      </header>
      <p>{{ descriptionText }}</p>
    </section>

    <section v-if="chapterPreview.length" class="card course-outline">
      <header class="card-head">
        <div>
          <h2>章节导览</h2>
        </div>
        <button class="text-btn" @click="goTab('chapters')">全部章节 <Icon name="arrow" /></button>
      </header>
      <ol class="overview-outline-list">
        <li v-for="(chapter, index) in chapterPreview" :key="chapter.key">
          <NumberBadge :value="index + 1" />
          <span>{{ chapter.title }}</span>
        </li>
      </ol>
      <p v-if="chapterRemaining > 0" class="overview-outline-more">
        另有 {{ chapterRemaining }} 个章节
      </p>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import chapterApi from '@/api/chapter'
import knowledgeApi from '@/api/knowledge'
import { pickList, unwrap } from '@/utils/response'
import {
  chaptersOf,
  examsOf,
  resourcesOf,
  tasksOf,
  type LearningMap,
} from '@/utils/learningMap'
import Icon from '../../../components/Icon.vue'
import type { Role } from '../../../nav'
import { approvalLabel } from '../../../utils'
import NumberBadge from '../../../components/NumberBadge.vue'

interface CourseLike {
  name?: string
  code?: string
  semester?: string
  credits?: number | null
  category?: string
  status?: string
  approvalStatus?: string
  teacher?: string
  description?: string
}

interface ChapterRow {
  key: string
  title: string
}

const props = defineProps<{
  courseId: number
  role: Role
  course: CourseLike | null
}>()

const router = useRouter()

const loading = ref(false)
const loadError = ref('')
const empty = ref(false)
const chapterCount = ref<number | null>(null)
const chapterRows = ref<ChapterRow[]>([])
const firstChapter = ref('')
const learningMap = ref<LearningMap | null>(null)
/** 课程切换时丢弃先发后至的旧响应，避免把上一门课读数落到当前页 */
let loadToken = 0

const chapterCountText = computed(() =>
  chapterCount.value == null ? '--' : `${chapterCount.value} 节`,
)

const approvalText = computed(() =>
  props.course?.approvalStatus ? approvalLabel(props.course.approvalStatus) : '--',
)

const courseFacts = computed(() => [
  { label: '学期', value: props.course?.semester || '--' },
  { label: '课程编号', value: props.course?.code || '--' },
  { label: '学分', value: props.course?.credits == null ? '--' : String(props.course.credits) },
  { label: '课程性质', value: props.course?.category || '--' },
  { label: '授课教师', value: props.course?.teacher || '--' },
  { label: '状态', value: approvalText.value },
])

const descriptionText = computed(() => String(props.course?.description || '').trim())

const chapterPreview = computed(() => chapterRows.value.slice(0, 8))
const chapterRemaining = computed(() =>
  Math.max(0, chapterRows.value.length - chapterPreview.value.length),
)

const factStrip = computed(() => [
  {
    label: '章节',
    value: chapterCount.value ?? '--',
    unit: chapterCount.value == null ? '' : '个',
  },
  {
    label: '学分',
    value: props.course?.credits ?? '--',
    unit: props.course?.credits == null ? '' : '分',
  },
  { label: '学期', value: props.course?.semester || '--' },
  { label: '课程性质', value: props.course?.category || '--' },
])

/** 学习入口把章节、图谱、作业、考试放到同一层，避免课程空间里各自为政。 */
const studyEntries = computed(() => {
  const map = learningMap.value
  const chapterTotal = chaptersOf(map).length || chapterCount.value || 0
  return [
    {
      tab: 'chapters',
      label: '章节与资料',
      value: chapterTotal,
      note: `${resourcesOf(map).length} 份资料`,
    },
    {
      tab: 'graph',
      label: '知识图谱',
      value: chaptersOf(map).filter((chapter) => (chapter.knowledgeChapterIds ?? []).length).length,
      note: '个章节已接图谱',
    },
    { tab: 'tasks', label: '作业', value: tasksOf(map).length, note: '本章作业可从图谱节点进入' },
    { tab: 'exams', label: '考试', value: examsOf(map).length, note: '课程考试' },
  ]
})

function goTab(tab: string) {
  router.push(`/${props.role}/courses/${props.courseId}/${tab}`)
}

async function fetchChapters(): Promise<Array<Record<string, unknown>>> {
  const payload = unwrap(await chapterApi.getChapters(props.courseId))
  return pickList(payload) as Array<Record<string, unknown>>
}

async function fetchLearningMap() {
  try {
    learningMap.value = (unwrap(await knowledgeApi.getLearningMap(props.courseId)) ||
      null) as LearningMap | null
  } catch {
    learningMap.value = null
  }
}

async function load() {
  const token = ++loadToken
  loadError.value = ''
  empty.value = false
  chapterCount.value = null
  chapterRows.value = []
  firstChapter.value = ''
  learningMap.value = null
  // 管理员课程空间没有课程级数据面，只展示课程档案
  if (props.role === 'admin') return
  if (!props.courseId) {
    empty.value = true
    return
  }

  loading.value = true
  const chapterResult = await Promise.allSettled([fetchChapters()])
  if (token !== loadToken) return
  loading.value = false

  if (chapterResult[0].status === 'rejected') {
    loadError.value = '总览暂不可用：章节读数加载失败。'
    return
  }

  const chapters = chapterResult[0].value
  void fetchLearningMap()
  chapterCount.value = chapters.length
  chapterRows.value = chapters.map((row, index) => {
    const title = String(row.title ?? row.name ?? '').trim()
    return {
      key: String(row.id ?? row.chapterId ?? index),
      title: title || `第 ${index + 1} 章`,
    }
  })
  firstChapter.value = chapterRows.value[0]?.title || ''
  empty.value = chapters.length === 0 && !descriptionText.value
}

watch(() => [props.courseId, props.role] as const, load, { immediate: true })
</script>

<style scoped>
.course-overview {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.course-facts-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.course-fact {
  min-width: 0;
  padding: 16px 18px;
  border: 1px solid var(--white-line);
  border-radius: var(--r-tile);
  background: var(--glass-2);
  box-shadow: var(--sh-card);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
}

.course-fact small {
  display: block;
  color: var(--ink-3);
  font-size: 11px;
  letter-spacing: 0.1em;
}

.course-fact b {
  display: block;
  margin-top: 8px;
  overflow: hidden;
  color: var(--ink);
  font-size: 26px;
  font-weight: 700;
  letter-spacing: -0.02em;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

.course-fact b u {
  margin-left: 4px;
  color: var(--ink-3);
  font-size: 11.5px;
  font-weight: 500;
  text-decoration: none;
}

.course-entries {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.course-entry {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  padding: 14px 16px;
  border: 1px solid var(--white-line);
  border-radius: var(--r-card);
  background: var(--glass-2);
  box-shadow: var(--sh-card);
  text-align: left;
  cursor: pointer;
  transition:
    transform 0.24s ease,
    box-shadow 0.24s ease;
}

.course-entry:hover {
  transform: translateY(-2px);
  box-shadow: var(--sh-hover);
}

.course-entry small {
  color: var(--ink-3);
  font-size: 11px;
  letter-spacing: 0.08em;
}

.course-entry b {
  color: var(--ink);
  font-family: var(--font-mono);
  font-size: 22px;
  font-weight: 600;
  line-height: 1.2;
}

.course-entry span {
  color: var(--ink-3);
  font-size: 11px;
}

.course-overview-cols {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}

.course-continue {
  display: flex;
  flex-direction: column;
  gap: 0;
}

.course-progress-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 0;
  border-bottom: 1px solid var(--line);
  font-size: 12px;
  color: var(--ink-3);
}

.course-continue .course-progress-row:first-child {
  padding-top: 4px;
}

.course-progress-row b {
  overflow: hidden;
  color: var(--ink);
  font-size: 13px;
  font-weight: 600;
  text-align: right;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.course-continue .btn {
  align-self: flex-start;
  margin-top: 16px;
}

.mini-defs {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto minmax(0, 1fr);
  gap: 12px 14px;
  font-size: 12px;
}

.mini-defs span {
  color: var(--ink-3);
  white-space: nowrap;
}

.mini-defs b {
  overflow: hidden;
  color: var(--ink);
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.course-description p {
  margin: 0;
  color: var(--ink-2);
  font-size: 14px;
  line-height: 1.75;
}

.overview-outline-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  column-gap: 48px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.overview-outline-list li {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  padding: 10px 0;
  border-top: 1px solid var(--line-soft);
}

.overview-outline-list li span {
  overflow: hidden;
  color: var(--ink-2);
  font-size: 12px;
  line-height: 1.5;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.overview-outline-more {
  margin: 10px 0 0;
  color: var(--ink-3);
  font-size: 12px;
}

@media (max-width: 900px) {
  .course-entries {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .course-facts-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .course-overview-cols {
    grid-template-columns: minmax(0, 1fr);
  }
  .mini-defs {
    grid-template-columns: auto minmax(0, 1fr);
  }
  .overview-outline-list {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
