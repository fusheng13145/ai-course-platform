<template>
  <div class="wb-panel">
    <div class="wb-toolbar">
      <div class="course-tab-actions">
        <div class="tabs" role="tablist" aria-label="错题视图">
          <button
            type="button"
            role="tab"
            :class="{ 'is-active': view === 'list' }"
            :aria-selected="view === 'list'"
            @click="switchView('list')"
          >
            列表
          </button>
          <button
            type="button"
            role="tab"
            :class="{ 'is-active': view === 'grouped' }"
            :aria-selected="view === 'grouped'"
            @click="switchView('grouped')"
          >
            按知识点
          </button>
          <button
            type="button"
            role="tab"
            :class="{ 'is-active': view === 'profile' }"
            :aria-selected="view === 'profile'"
            @click="switchView('profile')"
          >
            画像
          </button>
        </div>
        <select
          v-if="!props.courseId"
          v-model="courseFilter"
          class="input wb-filter"
          aria-label="按课程筛选错题"
          @change="reload"
        >
          <option :value="null">全部课程</option>
          <option v-for="course in courses" :key="course.id" :value="course.id">
            {{ course.name || course.title || '课程 ' + course.id }}
          </option>
        </select>
        <button class="btn btn-ghost btn-sm" :disabled="practiceBusy" @click="openPractice">
          生成练习
        </button>
        <button class="btn btn-ghost btn-sm" :disabled="loading" @click="load">
          {{ loading ? '刷新中…' : '刷新' }}
        </button>
      </div>
    </div>

    <div v-if="stats" class="wb-stats" role="group" aria-label="错题统计">
      <span class="stat"
        ><span class="stat-label">错题总数</span
        ><b class="stat-value">{{ stats.total ?? 0 }}</b></span
      >
      <span class="stat"
        ><span class="stat-label">待掌握</span
        ><b class="stat-value">{{ stats.unmastered ?? 0 }}</b></span
      >
      <span class="stat"
        ><span class="stat-label">已掌握</span
        ><b class="stat-value">{{ stats.mastered ?? 0 }}</b></span
      >
      <span class="stat"
        ><span class="stat-label">掌握率</span><b class="stat-value">{{ masteryText }}</b></span
      >
    </div>

    <div v-if="error" class="callout danger" role="alert">
      <span>错题本</span>
      <p>{{ error }}</p>
      <button class="btn btn-sm" :disabled="loading" @click="load">重试</button>
    </div>
    <div v-else-if="loading && !rows.length" class="empty-state compact"><b>正在加载错题…</b></div>
    <div v-else-if="!rows.length" class="empty-state compact">
      <b>{{ courseFilter == null ? '还没有错题' : '这门课没有错题' }}</b>
    </div>
    <template v-else-if="view === 'list'">
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>题目</th>
              <th>来源</th>
              <th class="num">错误次数</th>
              <th>状态</th>
              <th>时间</th>
              <th class="th-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <template v-for="row in rows" :key="row.id">
              <tr>
                <td>
                  <button
                    class="text-btn wb-stem"
                    :aria-expanded="expanded === row.id"
                    @click="toggle(row.id)"
                  >
                    {{ row.questionContent || '（题目内容缺失）' }}
                  </button>
                </td>
                <td>
                  <span class="chip chip-mute">{{ sourceText(row.sourceType) }}</span>
                </td>
                <td class="num">{{ row.practiceCount ?? 1 }}</td>
                <td>
                  <span class="chip" :class="row.mastered ? 'chip-ok' : 'chip-warn'">
                    {{ row.mastered ? '已掌握' : '待掌握' }}
                  </span>
                </td>
                <td>{{ row.createdAt || '—' }}</td>
                <td class="wb-actions">
                  <button
                    v-if="!row.mastered"
                    class="btn btn-ghost btn-sm"
                    :disabled="busyId === row.id"
                    @click="markMastered(row)"
                  >
                    标记掌握
                  </button>
                  <button
                    class="btn btn-ghost btn-sm"
                    :disabled="busyId === row.id"
                    @click="remove(row)"
                  >
                    移除
                  </button>
                </td>
              </tr>
              <tr v-if="expanded === row.id" class="wb-detail-row">
                <td colspan="6">
                  <dl class="wb-detail">
                    <dt>你的答案</dt>
                    <dd>{{ row.wrongAnswer || '—' }}</dd>
                    <dt>正确答案</dt>
                    <dd>{{ correctText(row.correctAnswer) }}</dd>
                    <dt>选项</dt>
                    <dd>{{ optionsText(row.questionOptions) }}</dd>
                    <dt>知识点</dt>
                    <dd>{{ row.knowledgePointName || '—' }}</dd>
                    <dt>解析</dt>
                    <dd>{{ row.questionAnalysis || '暂无解析' }}</dd>
                  </dl>
                </td>
              </tr>
            </template>
          </tbody>
        </table>
      </div>
      <div class="wb-pager">
        <span class="academic-note">共 {{ total }} 条</span>
        <div class="course-tab-actions">
          <button
            class="btn btn-ghost btn-sm"
            :disabled="page <= 1 || loading"
            @click="goto(page - 1)"
          >
            上一页
          </button>
          <span class="academic-note">{{ page }} / {{ totalPages || 1 }}</span>
          <button
            class="btn btn-ghost btn-sm"
            :disabled="page >= (totalPages || 1) || loading"
            @click="goto(page + 1)"
          >
            下一页
          </button>
        </div>
      </div>
    </template>

    <template v-else-if="view === 'grouped'">
      <p v-if="groupsError" class="form-error">{{ groupsError }}</p>
      <div v-else-if="groupsLoading" class="empty-state compact"><b>正在汇总知识点…</b></div>
      <div v-else-if="!groups.length" class="empty-state compact">
        <b>还没有可归类的错题</b>
      </div>
      <template v-else>
        <div class="wb-groups">
          <section v-for="group in groups" :key="group.key" class="card wb-group">
            <header class="card-head">
              <div>
                <h3>{{ group.name }}</h3>
              </div>
              <span class="chip chip-warn">{{ group.count }} 道</span>
            </header>
            <ol class="wb-group-list">
              <li v-for="q in group.questions" :key="q.id">
                <button
                  class="text-btn wb-stem"
                  :aria-expanded="expanded === q.id"
                  @click="toggle(q.id)"
                >
                  {{ q.questionContent || '（题目内容缺失）' }}
                </button>
                <span class="chip" :class="q.mastered ? 'chip-ok' : 'chip-warn'">
                  {{ q.mastered ? '已掌握' : '待掌握' }}
                </span>
                <p v-if="expanded === q.id" class="wb-practice-answer">
                  你的答案：{{ q.wrongAnswer || '—' }} · 参考答案：{{
                    correctText(q.correctAnswer)
                  }}
                  <span v-if="q.questionAnalysis"> · 解析：{{ q.questionAnalysis }}</span>
                </p>
              </li>
            </ol>
          </section>
        </div>
        <p class="academic-note">
          共 {{ groups.length }} 个知识点、{{ groupedTotal }} 道错题（服务端按数量倒序）。
        </p>
        <p v-if="allUnclassified" class="academic-note">
          当前题库的题目尚未打知识点标签，错题因此全部归入「未知知识点」；给题目补齐知识点后会自动细分。
        </p>
      </template>
    </template>

    <template v-else>
      <section v-if="diagnosisCourseId" class="wb-diagnosis">
        <div class="wb-diag-head">
          <b>图谱诊断</b>
          <button class="btn btn-ghost btn-sm" :disabled="diagnosisLoading" @click="loadDiagnosis">
            {{ diagnosisLoading ? '生成中…' : '刷新' }}
          </button>
        </div>
        <p v-if="diagnosisError" class="form-error">{{ diagnosisError }}</p>
        <div v-else-if="diagnosisLoading && !diagnosis" class="empty-state compact">
          <b>正在生成诊断…</b>
        </div>
        <div v-else-if="!diagnosis" class="empty-state compact"><b>暂无诊断结果</b></div>
        <template v-else>
          <p class="academic-note">
            已评估 {{ assessedItems.length }} 个知识点：薄弱 {{ weakItems.length }}、已掌握
            {{ proficientItems.length }}、未评估 {{ unassessedCount }}。
          </p>
          <ul v-if="weakItems.length" class="wb-diag-list">
            <li v-for="item in weakItems.slice(0, 6)" :key="item.knowledgePointId">
              <div class="wb-diag-title">
                <b>{{ item.name }}</b>
                <span class="chip chip-warn">薄弱</span>
                <span class="academic-note">{{ diagnosisScore(item) }}</span>
              </div>
              <p v-if="diagnosisCauses(item)">归因：{{ diagnosisCauses(item) }}</p>
              <p v-if="diagnosisPrereq(item)">先修：{{ diagnosisPrereq(item) }}</p>
              <p class="academic-note">
                证据 {{ item.evidenceRefs?.length || 0 }} 条 · 建议：{{ diagnosisActions(item) }}
              </p>
            </li>
          </ul>
          <div v-else class="empty-state compact"><b>暂未发现已评估的薄弱知识点</b></div>
          <p v-if="proficientItems.length" class="academic-note">
            已掌握：{{ proficientItems.map((item) => item.name).join('、') }}
          </p>
        </template>
      </section>

      <section v-if="diagnosisCourseId" class="wb-diagnosis">
        <div class="wb-diag-head">
          <b>下一步行动</b>
          <span v-if="recommendationSummary" class="academic-note">
            点击 {{ recommendationSummary.clickCount }} · 完成
            {{ recommendationSummary.completionCount }}
            <template v-if="recommendationSummary.completionRate != null">
              （{{ recommendationSummary.completionRate }}%）
            </template>
            <template v-if="recommendationSummary.masteryDelta != null">
              · 掌握度 {{ Number(recommendationSummary.masteryDelta) > 0 ? '+' : ''
              }}{{ recommendationSummary.masteryDelta }}
            </template>
            <template v-else>· 掌握度变化未采集</template>
          </span>
        </div>
        <p v-if="recommendationError" class="form-error">{{ recommendationError }}</p>
        <div
          v-else-if="recommendationLoading && !recommendations.length"
          class="empty-state compact"
        >
          <b>正在生成推荐…</b>
        </div>
        <div v-else-if="!recommendations.length" class="empty-state compact">
          <b>暂无推荐动作</b>
        </div>
        <ol v-else class="wb-diag-list">
          <li v-for="item in recommendations" :key="item.actionKey">
            <div class="wb-diag-title">
              <b>{{ item.targetName || item.actionType }}</b>
              <span class="chip chip-mute">{{
                item.actionType === 'OVERDUE_TASK'
                  ? '逾期任务'
                  : item.actionType === 'CONSOLIDATION'
                    ? '同点巩固'
                    : item.actionType === 'REVIEW_RESOURCE'
                      ? '先修资源'
                      : '变式练习'
              }}</span>
              <span class="academic-note">约 {{ item.estimatedMinutes || 10 }} 分钟</span>
              <span v-if="completedKeys.includes(item.actionKey)" class="chip chip-ok">已完成</span>
            </div>
            <p>{{ item.reason }}</p>
            <p class="academic-note">
              证据 {{ item.evidenceRefs?.length || 0 }} 条 · 完成判定：{{ item.completionRule }}
            </p>
            <div class="wb-diag-actions">
              <button
                class="btn btn-ghost btn-sm"
                :disabled="busyActionKey === item.actionKey"
                @click="markAction(item, 'CLICK')"
              >
                开始
              </button>
              <button
                class="btn btn-ghost btn-sm"
                :disabled="
                  busyActionKey === item.actionKey || completedKeys.includes(item.actionKey)
                "
                @click="markAction(item, 'COMPLETE')"
              >
                标记完成
              </button>
            </div>
          </li>
        </ol>
      </section>

      <p v-if="profileError" class="form-error">{{ profileError }}</p>
      <div v-else-if="profileLoading" class="empty-state compact"><b>正在计算掌握画像…</b></div>
      <div v-else-if="!profile.length" class="empty-state compact">
        <b>还没有可用于画像的错题</b>
      </div>
      <template v-else>
        <p class="academic-note">
          共 {{ profile.length }} 个知识点：{{ weakCount }} 个薄弱（掌握率 &lt; 50%）、{{
            attentionCount
          }}
          个需巩固。按待掌握题数倒序。
        </p>
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>知识点</th>
                <th class="num">错题</th>
                <th class="num">已掌握</th>
                <th class="num">待掌握</th>
                <th class="w-160">掌握率</th>
                <th class="w-128">级别</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in profile" :key="item.key">
                <td>{{ item.name }}</td>
                <td class="num">{{ item.totalCount }}</td>
                <td class="num">{{ item.masteredCount }}</td>
                <td class="num">{{ item.unmasteredCount }}</td>
                <td>
                  <span class="wb-bar" :class="'is-' + item.level.toLowerCase()">
                    <span :style="{ width: item.masteryRate + '%' }"></span>
                  </span>
                  <small class="academic-note">{{ item.masteryRate.toFixed(1) }}%</small>
                </td>
                <td>
                  <span class="chip" :class="levelChip(item.level)">{{
                    levelText(item.level)
                  }}</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </template>

    <Modal v-model:open="practiceOpen" title="错题练习" width="720px">
      <div class="wb-practice-bar">
        <label class="field">
          <span>题量</span>
          <select v-model.number="practiceCount" class="input wb-count">
            <option :value="5">5 题</option>
            <option :value="10">10 题</option>
            <option :value="20">20 题</option>
          </select>
        </label>
        <button class="btn btn-primary btn-sm" :disabled="practiceBusy" @click="generatePractice">
          {{ practiceBusy ? '生成中…' : '开始生成' }}
        </button>
        <p class="academic-note">从「待掌握」错题里随机抽题；当前只出题，不判分。</p>
      </div>
      <p v-if="practiceError" class="form-error">{{ practiceError }}</p>
      <div v-if="!practiceQuestions.length && !practiceError" class="empty-state compact">
        <b>{{ practiceBusy ? '正在生成…' : '还没有生成练习' }}</b>
      </div>
      <ol v-else class="wb-practice-list">
        <li v-for="(q, index) in practiceQuestions" :key="q.id || index">
          <div class="wb-practice-head">
            <b>{{ index + 1 }}. {{ q.content }}</b>
            <span class="chip chip-mute">{{ q.type || '—' }}</span>
            <span class="chip chip-mute">{{ q.difficulty || '—' }}</span>
            <button class="text-btn" @click="toggleAnswer(index)">
              {{ revealed[index] ? '收起答案' : '显示答案' }}
            </button>
          </div>
          <p v-if="q.options" class="wb-practice-options">{{ optionsText(q.options) }}</p>
          <p v-if="revealed[index]" class="wb-practice-answer">
            参考答案：{{ correctText(q.correctAnswers) }}
            <span v-if="q.explanation"> · 解析：{{ q.explanation }}</span>
          </p>
        </li>
      </ol>
      <p class="academic-note">
        已生成 {{ practiceQuestions.length }} 题（服务端从待掌握错题中随机抽取）。
      </p>
    </Modal>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import {
  generateMyWrongPractice,
  getMyKnowledgeProfile,
  getMyWrongGroups,
  getMyWrongQuestionStats,
  getMyWrongQuestions,
  markMyWrongQuestionMastered,
  removeMyWrongQuestion,
} from '@/features/assessment/api/wrongQuestion'
import Modal from '../../../design/components/Modal.vue'
import { getAllMyCourses } from '@/features/course/api/student'
import {
  getDiagnosis,
  getNextBestActions,
  getRecommendationSummary,
  recordRecommendationEvent,
  type DiagnosisItem,
  type DiagnosisResult,
  type NextBestAction,
  type RecommendationSummary,
} from '../api/diagnosis'
import { unwrap } from '@/shared/utils/response'
import { useUi } from '../../../design/composables/ui'
import { confirmWith } from '../../../design/composables/confirm'
import logger from '@/shared/utils/logger'

interface WrongRow {
  id?: number | string
  questionId?: number
  courseId?: number | null
  wrongAnswer?: string
  questionContent?: string
  questionOptions?: string
  correctAnswer?: string
  questionAnalysis?: string | null
  knowledgePointName?: string | null
  mastered?: boolean
  sourceType?: string
  practiceCount?: number
  createdAt?: string
}

const PAGE_SIZE = 10
const SOURCE_LABEL: Record<string, string> = {
  EXAM: '考试',
  HOMEWORK: '作业',
  PRACTICE: '练习',
  QUIZ: '章节测验',
}

/** 不传 courseId＝「错题集」全局页（可切课程）；传入＝课程空间内只看这一门课，筛选器隐藏。 */
const props = defineProps<{ courseId?: number | string }>()

const { toast } = useUi()
const rows = ref<WrongRow[]>([])
const courses = ref<{ id?: number | string; name?: string; title?: string }[]>([])
const courseFilter = ref<number | string | null>(props.courseId ?? null)
const page = ref(1)
const total = ref(0)
const totalPages = ref(1)
const loading = ref(false)
const error = ref('')
const expanded = ref<number | string | null>(null)
const busyId = ref<number | string | null>(null)

type ViewMode = 'list' | 'grouped' | 'profile'
const view = ref<ViewMode>('list')
interface WrongGroup {
  key: string
  name: string
  count: number
  questions: WrongRow[]
}
const groups = ref<WrongGroup[]>([])
const groupsLoading = ref(false)
const groupsError = ref('')
const groupedTotal = computed(() =>
  groups.value.reduce((sum, g) => sum + (g.questions?.length || g.count || 0), 0),
)
const allUnclassified = computed(
  () => groups.value.length === 1 && /未知|未归类/.test(groups.value[0]?.name || ''),
)

interface ProfileItem {
  key: string
  name: string
  totalCount: number
  masteredCount: number
  unmasteredCount: number
  masteryRate: number
  level: string
}
const profile = ref<ProfileItem[]>([])
const profileLoading = ref(false)
const profileError = ref('')
const diagnosis = ref<DiagnosisResult | null>(null)
const diagnosisLoading = ref(false)
const diagnosisError = ref('')
const recommendations = ref<NextBestAction[]>([])
const recommendationSummary = ref<RecommendationSummary | null>(null)
const recommendationLoading = ref(false)
const recommendationError = ref('')
const busyActionKey = ref('')
const completedKeys = ref<string[]>([])
const diagnosisCourseId = computed(() => {
  const raw = courseFilter.value ?? props.courseId ?? courses.value[0]?.id
  const id = Number(raw)
  return Number.isFinite(id) && id > 0 ? id : 0
})
const diagnosisItems = computed(() => diagnosis.value?.knowledgePoints || [])
const assessedItems = computed(() =>
  diagnosisItems.value.filter((item) => item.status !== 'UNASSESSED'),
)
const weakItems = computed(() => diagnosisItems.value.filter((item) => item.status === 'WEAK'))
const proficientItems = computed(() =>
  diagnosisItems.value.filter((item) => item.status === 'PROFICIENT'),
)
const unassessedCount = computed(
  () => diagnosisItems.value.filter((item) => item.status === 'UNASSESSED').length,
)

function diagnosisScore(item: DiagnosisItem): string {
  const score = Number(item.mastery?.score)
  return item.mastery?.answered && Number.isFinite(score)
    ? `${Math.round(score)} 分${item.mastery.level ? ' · ' + item.mastery.level : ''}`
    : '未评估'
}

function diagnosisCauses(item: DiagnosisItem): string {
  const labels = (item.errorCauses || []).map((cause) => cause.label || cause.code).filter(Boolean)
  return labels.join('、')
}

function diagnosisPrereq(item: DiagnosisItem): string {
  return (item.prerequisitePath || [])
    .map((point) => point.name)
    .filter(Boolean)
    .join(' / ')
}

function diagnosisActions(item: DiagnosisItem): string {
  return (item.recommendedActions || [])
    .map((action) => action.reason || action.action)
    .filter(Boolean)
    .join('；')
}

async function loadDiagnosis() {
  const courseId = diagnosisCourseId.value
  if (!courseId) {
    diagnosis.value = null
    return
  }
  diagnosisLoading.value = true
  diagnosisError.value = ''
  try {
    diagnosis.value = unwrap(await getDiagnosis(courseId)) || null
  } catch (err) {
    logger.error('加载图谱诊断失败', err)
    diagnosisError.value = '图谱诊断加载失败，请稍后重试'
    diagnosis.value = null
  } finally {
    diagnosisLoading.value = false
  }
}

async function loadRecommendations() {
  const courseId = diagnosisCourseId.value
  if (!courseId) {
    recommendations.value = []
    recommendationSummary.value = null
    return
  }
  recommendationLoading.value = true
  recommendationError.value = ''
  try {
    recommendations.value = unwrap(await getNextBestActions(courseId)) || []
    recommendationSummary.value =
      (unwrap(await getRecommendationSummary(courseId)) as RecommendationSummary | null) || null
    for (const item of recommendations.value.slice(0, 8)) {
      void recordRecommendationEvent({
        courseId,
        actionKey: item.actionKey,
        actionType: item.actionType,
        targetId: item.targetId,
        eventType: 'VIEW',
      }).catch((err) => logger.warn('记录推荐曝光失败', err))
    }
  } catch (err) {
    logger.error('加载下一步推荐失败', err)
    recommendationError.value = '推荐加载失败，请稍后重试'
    recommendations.value = []
  } finally {
    recommendationLoading.value = false
  }
}

async function markAction(item: NextBestAction, eventType: 'CLICK' | 'COMPLETE') {
  const courseId = diagnosisCourseId.value
  if (!courseId || !item.actionKey) return
  busyActionKey.value = item.actionKey
  try {
    const summary = unwrap(
      await recordRecommendationEvent({
        courseId,
        actionKey: item.actionKey,
        actionType: item.actionType,
        targetId: item.targetId,
        eventType,
      }),
    ) as RecommendationSummary | null
    if (summary) recommendationSummary.value = summary
    if (eventType === 'COMPLETE' && !completedKeys.value.includes(item.actionKey)) {
      completedKeys.value = [...completedKeys.value, item.actionKey]
    }
    toast(eventType === 'COMPLETE' ? '已标记完成' : '已开始，完成后请标记完成', 'ok')
  } catch (err) {
    logger.error('记录推荐事件失败', err)
    toast('记录失败，请稍后重试', 'danger')
  } finally {
    busyActionKey.value = ''
  }
}
const weakCount = computed(() => profile.value.filter((item) => item.level === 'WEAK').length)
const attentionCount = computed(
  () => profile.value.filter((item) => item.level === 'ATTENTION').length,
)

function levelText(level: string): string {
  if (level === 'GOOD') return '良好'
  if (level === 'ATTENTION') return '需巩固'
  return '薄弱'
}

function levelChip(level: string): string {
  if (level === 'GOOD') return 'chip-ok'
  if (level === 'ATTENTION') return 'chip-mute'
  return 'chip-warn'
}

async function loadGroups() {
  groupsLoading.value = true
  groupsError.value = ''
  try {
    const params: Record<string, number | string> = {}
    if (courseFilter.value != null) params.courseId = courseFilter.value
    const body = unwrap(await getMyWrongGroups(params))
    const list = Array.isArray(body)
      ? (body as {
          knowledgePointId?: number | null
          knowledgePointName?: string | null
          count?: number
          questions?: WrongRow[]
        }[])
      : []
    groups.value = list.map((g, index) => ({
      key: String(g.knowledgePointId ?? 'none-' + index),
      name: g.knowledgePointName || '未归类知识点',
      count: Number(g.count || g.questions?.length || 0),
      questions: Array.isArray(g.questions) ? g.questions : [],
    }))
  } catch (err) {
    logger.error('加载知识点分组失败', err)
    groupsError.value = '按知识点汇总失败，请稍后重试'
    groups.value = []
  } finally {
    groupsLoading.value = false
  }
}

function switchView(next: ViewMode) {
  view.value = next
  expanded.value = null
  if (next === 'grouped') void loadGroups()
  if (next === 'profile') void loadProfile()
}

async function loadProfile() {
  profileLoading.value = true
  profileError.value = ''
  void loadDiagnosis()
  void loadRecommendations()
  try {
    const params: Record<string, number | string> = {}
    if (courseFilter.value != null) params.courseId = courseFilter.value
    const body = unwrap(await getMyKnowledgeProfile(params))
    const list = Array.isArray(body)
      ? (body as {
          knowledgePointId?: number | null
          knowledgePointName?: string | null
          totalCount?: number
          masteredCount?: number
          unmasteredCount?: number
          masteryRate?: number
          level?: string
        }[])
      : []
    profile.value = list.map((item, index) => ({
      key: String(item.knowledgePointId ?? 'p-' + index),
      name: item.knowledgePointName || '未归类知识点',
      totalCount: Number(item.totalCount || 0),
      masteredCount: Number(item.masteredCount || 0),
      unmasteredCount: Number(item.unmasteredCount || 0),
      masteryRate: Number(item.masteryRate || 0),
      level: item.level || 'WEAK',
    }))
  } catch (err) {
    logger.error('加载知识点画像失败', err)
    profileError.value = '知识点画像加载失败，请稍后重试'
    profile.value = []
  } finally {
    profileLoading.value = false
  }
}

interface StatsBody {
  total?: number
  mastered?: number
  unmastered?: number
  masteryRate?: number
}
const stats = ref<StatsBody | null>(null)
const masteryText = computed(() => {
  const raw = stats.value?.masteryRate
  if (typeof raw !== 'number') return '—'
  const pct = raw <= 1 ? raw * 100 : raw
  return pct.toFixed(1) + '%'
})

interface PracticeQuestion {
  id?: number
  content?: string
  options?: string
  correctAnswers?: string
  explanation?: string | null
  type?: string
  difficulty?: string
}
const practiceOpen = ref(false)
const practiceBusy = ref(false)
const practiceError = ref('')
const practiceCount = ref(10)
const practiceQuestions = ref<PracticeQuestion[]>([])
const revealed = ref<Record<number, boolean>>({})

function openPractice() {
  practiceOpen.value = true
  practiceError.value = ''
}

async function generatePractice() {
  practiceBusy.value = true
  practiceError.value = ''
  try {
    const payload: Record<string, number> = { count: practiceCount.value }
    if (courseFilter.value != null) payload.courseId = Number(courseFilter.value)
    const body = unwrap(await generateMyWrongPractice(payload))
    practiceQuestions.value = Array.isArray(body) ? (body as PracticeQuestion[]) : []
    revealed.value = {}
    if (!practiceQuestions.value.length) {
      practiceError.value = '当前没有可练习的错题（可能已全部掌握或该课程无错题）'
    }
  } catch (err) {
    logger.error('生成错题练习失败', err)
    practiceError.value = '生成练习失败，请稍后重试'
    practiceQuestions.value = []
  } finally {
    practiceBusy.value = false
  }
}

function toggleAnswer(index: number) {
  revealed.value = { ...revealed.value, [index]: !revealed.value[index] }
}

async function loadStats() {
  try {
    const params: Record<string, number | string> = {}
    if (courseFilter.value != null) params.courseId = courseFilter.value
    stats.value = (unwrap(await getMyWrongQuestionStats(params)) || {}) as StatsBody
  } catch (err) {
    logger.error('加载错题统计失败', err)
    stats.value = null
  }
}

function sourceText(type?: string) {
  return (type && SOURCE_LABEL[type]) || type || '—'
}
function correctText(raw?: string) {
  if (!raw) return '—'
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed.join('、') : String(parsed)
  } catch {
    return raw
  }
}
function optionsText(raw?: string) {
  if (!raw) return '—'
  try {
    const parsed = JSON.parse(raw)
    if (Array.isArray(parsed)) {
      return parsed.map((item, index) => `${String.fromCharCode(65 + index)}. ${item}`).join('  ')
    }
    return String(parsed)
  } catch {
    return raw
  }
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const params: Record<string, number | string> = { page: page.value, size: PAGE_SIZE }
    if (courseFilter.value != null) params.courseId = courseFilter.value
    const body = (unwrap(await getMyWrongQuestions(params)) || {}) as {
      list?: WrongRow[]
      total?: number
      totalPages?: number
    }
    rows.value = Array.isArray(body.list) ? body.list : []
    total.value = Number(body.total || 0)
    totalPages.value = Number(body.totalPages || 1)
  } catch (err) {
    logger.error('加载错题本失败', err)
    error.value = '错题本加载失败，请稍后重试'
    rows.value = []
  } finally {
    loading.value = false
  }
}

async function loadCourses() {
  if (props.courseId != null) return
  try {
    const body = unwrap(await getAllMyCourses())
    courses.value = Array.isArray(body) ? (body as { id?: number; name?: string }[]) : []
  } catch {
    courses.value = []
  }
}

function reload() {
  page.value = 1
  expanded.value = null
  void load()
  void loadStats()
  if (view.value === 'grouped') void loadGroups()
  if (view.value === 'profile') void loadProfile()
}
function goto(target: number) {
  page.value = target
  expanded.value = null
  void load()
}
function toggle(id?: number | string) {
  const key = id ?? null
  expanded.value = expanded.value === key ? null : key
}

async function markMastered(row: WrongRow) {
  if (row.id == null) return
  busyId.value = row.id
  try {
    await markMyWrongQuestionMastered(row.id)
    row.mastered = true
    toast('已标记为掌握', 'ok')
    void loadStats()
    if (view.value === 'grouped') void loadGroups()
    if (view.value === 'profile') void loadProfile()
  } catch (err) {
    logger.error('标记掌握失败', err)
    toast('标记失败，请稍后重试', 'warn')
  } finally {
    busyId.value = null
  }
}

async function remove(row: WrongRow) {
  if (row.id == null) return
  const ok = await confirmWith(
    '移除后该题不再出现在错题本；已产生的作答记录不受影响。',
    '从错题本移除这道题？',
    { danger: true, confirmButtonText: '移除' },
  )
  if (!ok) return
  busyId.value = row.id
  try {
    await removeMyWrongQuestion(row.id)
    toast('已从错题本移除', 'ok')
    if (rows.value.length === 1 && page.value > 1) page.value -= 1
    await load()
    await loadStats()
    if (view.value === 'grouped') void loadGroups()
    if (view.value === 'profile') void loadProfile()
  } catch (err) {
    logger.error('移除错题失败', err)
    toast('移除失败，请稍后重试', 'warn')
  } finally {
    busyId.value = null
  }
}

// 课程空间内切换课程时组件被复用（同一 v-else-if 分支），筛选与分页要跟着重置
watch(
  () => props.courseId,
  (next) => {
    courseFilter.value = next ?? null
    reload()
  },
)

onMounted(() => {
  void loadCourses()
  void load()
  void loadStats()
})
</script>

<style scoped>
.wb-bar {
  display: inline-block;
  width: 96px;
  height: 6px;
  border-radius: var(--r-pill);
  background: var(--line);
  overflow: hidden;
  vertical-align: middle;
  margin-right: 6px;
}
.wb-bar > span {
  display: block;
  height: 100%;
  border-radius: var(--r-pill);
  background: var(--brand, #106f63);
}
.wb-bar.is-good > span {
  background: #2f855a;
}
.wb-bar.is-attention > span {
  background: #b7791f;
}
.wb-bar.is-weak > span {
  background: #c05621;
}
.wb-groups {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.wb-group-list {
  margin: 0;
  padding-left: 18px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.wb-group-list li {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  flex-wrap: wrap;
}
.wb-stats {
  display: flex;
  gap: 18px;
  flex-wrap: wrap;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
}
.wb-stats .stat {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.wb-stats .stat-value {
  font-size: 16px;
}
.wb-practice-bar {
  display: flex;
  align-items: flex-end;
  gap: 12px;
  flex-wrap: wrap;
}
.wb-count {
  height: 34px;
  width: 96px;
}
.wb-practice-list {
  margin: 8px 0 0;
  padding-left: 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.wb-practice-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.wb-practice-options {
  margin: 4px 0 0;
  color: var(--ink-2);
  font-size: 12px;
}
.wb-practice-answer {
  margin: 4px 0 0;
  color: var(--ink);
  font-size: 12px;
}
.wb-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.wb-filter {
  height: 34px;
  width: 180px;
  font-size: 12px;
}
.wb-stem {
  text-align: left;
  white-space: normal;
}
.wb-actions {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
.wb-pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.wb-detail {
  display: grid;
  grid-template-columns: 72px 1fr;
  gap: 4px 12px;
  margin: 0;
  font-size: 12px;
}
.wb-detail dt {
  color: var(--ink-3);
}
.wb-detail dd {
  margin: 0;
  color: var(--ink);
  white-space: pre-wrap;
}
table td.num,
table th.num {
  text-align: right;
}
.wb-diagnosis {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 14px 16px;
  margin-bottom: 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--surface);
}
.wb-diag-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.wb-diag-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.wb-diag-list li {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
}
.wb-diag-list li p {
  margin: 0;
  font-size: 13px;
}
.wb-diag-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
</style>
