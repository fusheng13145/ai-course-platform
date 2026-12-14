<template>
  <section class="admin-readonly">
    <section class="card table-card">
      <header class="card-head">
        <div>
          <h2>{{ label }}</h2>
        </div>
        <div class="filter-row">
          <span class="chip chip-mute">管理员只读</span>
          <span v-if="countText" class="chip chip-mute">{{ countText }}</span>
          <button class="btn btn-sm btn-ghost" :disabled="loading" @click="load">
            {{ loading ? '刷新中…' : '刷新' }}
          </button>
        </div>
      </header>

      <div v-if="error" class="callout" role="alert">
        <span>读取失败</span>
        <p>{{ error }}</p>
        <button class="btn btn-sm" :disabled="loading" @click="load">重试</button>
      </div>

      <div v-else-if="loading" class="empty-state compact"><b>正在加载…</b></div>

      <template v-else>
        <!-- 课程内容：章节 + 资源 -->
        <div v-if="tab === 'content'" class="admin-readonly-grid">
          <div>
            <h3>
              章节 <span class="chip chip-mute">{{ chapters.length }}</span>
            </h3>
            <div v-if="chapters.length" class="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>#</th>
                    <th>章节</th>
                    <th>知识点</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="(c, i) in chapters" :key="c.id">
                    <td>{{ i + 1 }}</td>
                    <td>
                      <b>{{ c.title }}</b>
                    </td>
                    <td>{{ c.knowledgePointCount ?? '—' }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div v-else class="empty-state compact"><b>暂无章节</b></div>
          </div>
          <div>
            <h3>
              资料 <span class="chip chip-mute">{{ resources.length }}</span>
            </h3>
            <div v-if="resources.length" class="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>文件</th>
                    <th>类型</th>
                    <th>大小</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="r in resources" :key="r.id">
                    <td>
                      <b>{{ r.fileName }}</b>
                    </td>
                    <td>{{ typeText(r.fileType) }}</td>
                    <td>{{ sizeText(r.fileSize) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div v-else class="empty-state compact"><b>暂无资料</b></div>
          </div>
        </div>

        <!-- 题库 -->
        <template v-else-if="tab === 'bank'">
          <div v-if="questions.length" class="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>题目</th>
                  <th>类型</th>
                  <th>难度</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="q in questions" :key="q.id">
                  <td>{{ q.stem || q.content || '—' }}</td>
                  <td>
                    <span class="chip chip-mute">{{ q.type || '—' }}</span>
                  </td>
                  <td>{{ q.difficulty || '—' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <div v-else class="empty-state compact"><b>本课程题库暂无题目</b></div>
        </template>

        <!-- 考试 -->
        <template v-else-if="tab === 'exams'">
          <div v-if="papers.length" class="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>试卷</th>
                  <th>状态</th>
                  <th>题目</th>
                  <th>总分</th>
                  <th>时长</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="p in papers" :key="p.id">
                  <td>
                    <b>{{ p.title }}</b>
                  </td>
                  <td>
                    <span class="chip chip-mute">{{ p.status || '—' }}</span>
                  </td>
                  <td>{{ p.questionCount ?? '—' }}</td>
                  <td>{{ p.totalScore ?? '—' }}</td>
                  <td>{{ p.duration ?? '—' }} 分钟</td>
                </tr>
              </tbody>
            </table>
          </div>
          <div v-else class="empty-state compact"><b>本课程暂无试卷</b></div>
        </template>

        <!-- 成绩 -->
        <template v-else-if="tab === 'grades'">
          <div class="admin-readonly-metrics">
            <span
              >成绩方案：<b>{{ policy?.name || '未设置' }}</b></span
            >
            <span
              >成绩记录：<b>{{ grades.length }}</b></span
            >
          </div>
          <div v-if="grades.length" class="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>学生</th>
                  <th>总评</th>
                  <th>构成</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="g in grades" :key="g.studentId">
                  <td>
                    <b>{{ g.studentName || '学生 #' + g.studentId }}</b>
                  </td>
                  <td>{{ g.total ?? g.finalScore ?? '—' }}</td>
                  <td>{{ componentsText(g.components) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <div v-else class="empty-state compact"><b>暂无成绩记录</b></div>
        </template>

        <!-- 知识图谱 -->
        <template v-else-if="tab === 'graph'">
          <div class="admin-readonly-metrics">
            <span
              >知识点：<b>{{ graph.nodes.length }}</b></span
            >
            <span
              >关系：<b>{{ graph.links.length }}</b></span
            >
            <span
              >类型：<b>{{ categoryText }}</b></span
            >
          </div>
          <div v-if="graph.nodes.length" class="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>知识点</th>
                  <th>类型</th>
                  <th>难度</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="n in graph.nodes.slice(0, 12)" :key="n.id">
                  <td>
                    <b>{{ n.name }}</b>
                  </td>
                  <td>{{ n.category || '—' }}</td>
                  <td>{{ n.difficultyLevel || '—' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <div v-else class="empty-state compact"><b>本课程暂无图谱数据</b></div>
        </template>

        <!-- 教学班 -->
        <template v-else-if="tab === 'classes'">
          <div v-if="classes.length" class="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>教学班</th>
                  <th>编号</th>
                  <th>状态</th>
                  <th>容量</th>
                  <th>学生</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="c in classes" :key="c.id">
                  <td>
                    <b>{{ c.name || '教学班 #' + c.id }}</b>
                  </td>
                  <td>{{ c.code || '—' }}</td>
                  <td>
                    <span class="chip chip-mute">{{ c.status || '—' }}</span>
                  </td>
                  <td>{{ c.capacity ?? '—' }}</td>
                  <td>{{ c.memberCount ?? '—' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <div v-else class="empty-state compact"><b>本课程暂无教学班</b></div>
        </template>

        <!-- AI 用量 -->
        <template v-else-if="tab === 'aiUsage'">
          <div class="admin-readonly-metrics">
            <span
              >近 {{ aiUsage?.rangeDays || 30 }} 天调用：<b>{{ courseUsage?.calls ?? 0 }}</b></span
            >
            <span
              >Token：<b>{{ courseUsage?.tokens ?? 0 }}</b></span
            >
            <span
              >平均耗时：<b>{{ courseUsage?.avgDurationMs ?? '—' }} ms</b></span
            >
            <span
              >成功率：<b>{{ percent(courseUsage?.successRate) }}</b></span
            >
          </div>
          <p class="muted">{{ aiUsage?.collectionNote || '仅统计埋点上线后的调用记录。' }}</p>
        </template>

        <div v-else class="empty-state compact"><b>该页签暂无只读视图</b></div>
      </template>
    </section>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getChapters } from '@/features/course/api/chapter'
import { getResourceList } from '@/features/resource/api/resource'
import { getQuestionList } from '@/features/assessment/api/question'
import { listByCourse } from '@/features/assessment/api/exam'
import { getCourseReport, getGradePolicy } from '@/features/assessment/api/grade'
import { getRelationGraphData } from '@/features/knowledge/api/knowledge'
import {
  getAIUsageByCourse,
  getTeachingClassMembers,
  getTeachingClassesByCourse,
} from '@/features/admin/api/admin'
import { pickList, unwrap } from '@/shared/utils/response'

interface ChapterRow {
  id: number | string
  title?: string
  knowledgePointCount?: number
}
interface ResourceRow {
  id: number | string
  fileName?: string
  fileType?: string
  fileSize?: number
}
interface QuestionRow {
  id: number | string
  stem?: string
  content?: string
  type?: string
  difficulty?: string
}
interface PaperRow {
  id: number | string
  title?: string
  status?: string
  questionCount?: number
  totalScore?: number
  duration?: number
}
interface GradeRow {
  studentId: number | string
  studentName?: string
  total?: number
  finalScore?: number
  components?: Array<{ name?: string; score?: number }>
}
interface GraphNode {
  id: number | string
  name?: string
  category?: string
  difficultyLevel?: string
}
interface GraphLink {
  source?: unknown
  target?: unknown
}
interface AiUsageCourse {
  courseId?: number | string
  calls?: number
  tokens?: number
  avgDurationMs?: number
  successRate?: number
}
interface ClassRow {
  id: number | string
  name?: string
  code?: string
  status?: string
  capacity?: number
  memberCount?: number
}

const props = defineProps<{ tab: string }>()
const route = useRoute()
const courseId = computed(() => String(route.params.id || ''))

const LABELS: Record<string, string> = {
  content: '课程内容',
  bank: '题库',
  exams: '考试',
  grades: '成绩',
  graph: '知识图谱',
  aiUsage: 'AI 用量',
  classes: '教学班',
}
const label = computed(() => LABELS[props.tab] || '课程治理')

const chapters = ref<ChapterRow[]>([])
const resources = ref<ResourceRow[]>([])
const questions = ref<QuestionRow[]>([])
const papers = ref<PaperRow[]>([])
const grades = ref<GradeRow[]>([])
const policy = ref<{ name?: string } | null>(null)
const graph = ref<{ nodes: GraphNode[]; links: GraphLink[] }>({ nodes: [], links: [] })
const aiUsage = ref<{
  rangeDays?: number
  collectionNote?: string
  courses?: AiUsageCourse[]
} | null>(null)
const classes = ref<ClassRow[]>([])

const loading = ref(false)
const error = ref('')

const courseUsage = computed(() =>
  (aiUsage.value?.courses || []).find((c) => String(c.courseId) === courseId.value),
)

const countText = computed(() => {
  if (props.tab === 'content')
    return `${chapters.value.length} 章 · ${resources.value.length} 份资料`
  if (props.tab === 'bank') return `${questions.value.length} 题`
  if (props.tab === 'exams') return `${papers.value.length} 份试卷`
  if (props.tab === 'grades') return `${grades.value.length} 条`
  if (props.tab === 'graph')
    return `${graph.value.nodes.length} 点 · ${graph.value.links.length} 边`
  if (props.tab === 'classes') return `${classes.value.length} 个教学班`
  return ''
})

const categoryText = computed(() => {
  const map = new Map<string, number>()
  for (const n of graph.value.nodes) {
    const key = n.category || '未分类'
    map.set(key, (map.get(key) || 0) + 1)
  }
  return [...map.entries()].map(([k, v]) => `${k} ${v}`).join(' / ') || '—'
})

function typeText(type?: string): string {
  if (!type) return '—'
  if (type.includes('pdf')) return 'PDF'
  if (type.includes('word') || type.includes('document')) return 'DOCX'
  if (type.includes('video')) return '视频'
  if (type.includes('image')) return '图片'
  return type.split('/').pop() || type
}

function sizeText(size?: number): string {
  if (!size) return '—'
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / 1024 / 1024).toFixed(1)} MB`
}

function percent(value?: number): string {
  if (value === undefined || value === null) return '—'
  return `${Math.round(value * 100)}%`
}

function componentsText(list?: Array<{ name?: string; score?: number }>): string {
  if (!list?.length) return '—'
  return list.map((c) => `${c.name || '项'}:${c.score ?? '—'}`).join(' / ')
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    if (props.tab === 'content') {
      const [chapterRes, resourceRes] = await Promise.all([
        getChapters(courseId.value),
        getResourceList(courseId.value),
      ])
      chapters.value = (unwrap(chapterRes) as ChapterRow[]) || []
      resources.value = (unwrap(resourceRes) as ResourceRow[]) || []
    } else if (props.tab === 'bank') {
      const res = await getQuestionList({ courseId: courseId.value, page: 1, size: 100 })
      questions.value = pickList<QuestionRow>(unwrap(res))
    } else if (props.tab === 'exams') {
      const res = await listByCourse(courseId.value, { page: 1, size: 100 })
      papers.value = pickList<PaperRow>(unwrap(res))
    } else if (props.tab === 'grades') {
      const [reportRes, policyRes] = await Promise.all([
        getCourseReport(courseId.value),
        getGradePolicy(courseId.value).catch(() => null),
      ])
      grades.value = (unwrap(reportRes) as GradeRow[]) || []
      policy.value = policyRes ? (unwrap(policyRes) as { name?: string }) : null
    } else if (props.tab === 'graph') {
      const res = await getRelationGraphData(courseId.value)
      const data = unwrap(res) as { nodes?: GraphNode[]; links?: GraphLink[] }
      graph.value = { nodes: data?.nodes || [], links: data?.links || [] }
    } else if (props.tab === 'aiUsage') {
      const res = await getAIUsageByCourse({ courseId: courseId.value })
      aiUsage.value = unwrap(res) as typeof aiUsage.value
    } else if (props.tab === 'classes') {
      const res = await getTeachingClassesByCourse(courseId.value)
      const rows = pickList<ClassRow>(unwrap(res))
      classes.value = await Promise.all(
        rows.map(async (row) => {
          const members = await getTeachingClassMembers(row.id)
            .then((r) => pickList(unwrap(r)))
            .catch(() => [])
          return { ...row, memberCount: members.length }
        }),
      )
    }
  } catch (e) {
    const err = e as { response?: { data?: { message?: string } }; message?: string }
    error.value = err?.response?.data?.message || err?.message || '读取失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

onMounted(load)
watch(() => props.tab, load)
</script>

<style scoped>
.admin-readonly-grid {
  display: grid;
  gap: 20px;
  grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
}
.admin-readonly-metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 18px;
  margin: 4px 0 12px;
  color: var(--ink-2);
}
.muted {
  color: var(--ink-3);
  font-size: 12px;
}
</style>
