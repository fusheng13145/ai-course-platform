import { computed, reactive, ref } from 'vue'
import type { ComputedRef, Ref } from 'vue'
import { overlayHost } from '@/app/bootstrap/overlayHost'
import logger from '@/shared/utils/logger'
import submissionApi from '@/features/assessment/api/submission'
import taskApi from '@/features/assessment/api/task'
import type { TaskRubricCriterion } from '@/features/assessment/api/task'
import { unwrap } from '@/shared/utils/response'
import {
  parseSubmissionData,
  type AssignmentGradeRow,
  type AssignmentQuestion,
} from '@/shared/utils/assignmentQuestions'

/**
 * 批阅域 composable（FE-14：编排层留 .vue，域逻辑进这里）。
 *
 * 职责：
 * - 提交列表状态筛选（待批集合 = SUBMITTED + RESUBMITTED，禁魔法字符串）；
 * - 批改流：openGrade → [AI 预批 runAiPreview → 建议区展示 → applyAiSuggestion 回填] → submitGrade；
 * - 退回流：openReturn（reason 必填）→ submitReturn。
 *
 * AI 建议契约（后端 F2）：aiGrade 只把建议写入 aiFeedback（评语文本）与
 * submissionData JSON（aiSuggestedScore / aiHighlights / aiSuggestions），不动 score/status。
 * 前端 parse 失败一律静默降级为「无建议」，不阻塞批改表单；教师最终确认走 POST /grade。
 */

/** Submission.status 契约（与后端枚举 name 一致） */
export type SubmissionStatus = 'SUBMITTED' | 'GRADED' | 'RETURNED' | 'RESUBMITTED'

/** 状态筛选值 */
export type GradingFilter = 'ALL' | 'PENDING' | 'GRADED' | 'RETURNED'

/** 提交记录（entity/Submission.java 的前端视角，字段按需收窄） */
export interface Submission {
  id: number
  taskId: number
  studentId: number
  studentName?: string | null
  studentNo?: string | null
  content?: string | null
  fileUrls?: string[] | string | null
  status: string
  score?: number | null
  maxScore?: number | null
  feedback?: string | null
  aiFeedback?: string | null
  submissionData?: string | null
  attemptNumber?: number | null
  isLate?: boolean | null
  submittedAt?: string | null
  gradedAt?: string | null
  returnedAt?: string | null
  [key: string]: unknown
}

/** 待批集合 = SUBMITTED + RESUBMITTED（状态契约钉死处） */
export const PENDING_STATUSES: readonly string[] = ['SUBMITTED', 'RESUBMITTED']

/** 状态 → 中文标签（展示唯一出口） */
export const SUBMISSION_STATUS_LABELS: Record<string, string> = {
  SUBMITTED: '待批改',
  RESUBMITTED: '重新提交待批改',
  GRADED: '已批改',
  RETURNED: '已退回',
}

/** 状态 → 标签色 class（与现有 tag 色板对齐：green/amber/red） */
export const SUBMISSION_STATUS_CLASSES: Record<string, string> = {
  SUBMITTED: 'amber',
  RESUBMITTED: 'amber',
  GRADED: 'green',
  RETURNED: 'red',
}

/** 筛选 chips 选项 */
export const SUBMISSION_FILTER_OPTIONS: ReadonlyArray<{ value: GradingFilter; label: string }> = [
  { value: 'ALL', label: '全部' },
  { value: 'PENDING', label: '待批阅' },
  { value: 'GRADED', label: '已批阅' },
  { value: 'RETURNED', label: '已退回' },
]

/** AI 预批建议（从 aiFeedback + submissionData 解析出的结构化视图） */
export interface AiSuggestionResult {
  /** 建议分数（submissionData.aiSuggestedScore，后端可能是字符串数字） */
  suggestedScore: number | null
  /** 亮点 */
  highlights: string
  /** 改进建议 */
  suggestions: string
  /** AI 评语（aiFeedback 字段） */
  feedback: string
  /** AI 逐字引用的学生原文片段（aiAnswerEvidence，后端证据校验通过才写入） */
  answerEvidence: string
}

export interface UseSubmissionGradingOptions {
  /** 课程 ID（宿主上下文，预留用于领域扩展与埋点） */
  courseId: Ref<number | null>
  /** 提交列表（宿主持有数据源，composable 只做派生） */
  submissions: Ref<Submission[]>
  /** 满分兜底值（row.maxScore 缺失时使用，默认 1000 与后端 GradeDTO 上限一致） */
  fallbackMaxScore?: Ref<number>
  /** 批改/退回成功后的宿主回调（刷新提交列表 / 通知 tab） */
  onGraded?: () => void | Promise<void>
}

/**
 * 解析 AI 建议失败安全：任何字段缺失/类型不符都静默降级，绝不抛异常。
 */
export function parseAiSuggestion(
  submission: Partial<Submission> | null | undefined,
): AiSuggestionResult | null {
  if (!submission) return null
  let suggestedScore: number | null = null
  let highlights = ''
  let suggestions = ''
  let answerEvidence = ''
  // submissionData 是 JSON 字符串；parse 失败静默降级（共享知识 §7-5）
  const raw = submission.submissionData
  if (typeof raw === 'string' && raw.trim()) {
    try {
      const parsed: unknown = JSON.parse(raw)
      if (parsed && typeof parsed === 'object') {
        const data = parsed as Record<string, unknown>
        const scoreValue = data.aiSuggestedScore
        if (typeof scoreValue === 'number' && Number.isFinite(scoreValue)) {
          suggestedScore = scoreValue
        } else if (typeof scoreValue === 'string' && scoreValue.trim() !== '') {
          const parsedScore = Number(scoreValue)
          if (Number.isFinite(parsedScore)) suggestedScore = parsedScore
        }
        if (typeof data.aiHighlights === 'string') highlights = data.aiHighlights
        if (typeof data.aiSuggestions === 'string') suggestions = data.aiSuggestions
        if (typeof data.aiAnswerEvidence === 'string') answerEvidence = data.aiAnswerEvidence
      }
    } catch {
      // 非 JSON 或半截 JSON：按「无结构化建议」处理
    }
  }
  const feedback = typeof submission.aiFeedback === 'string' ? submission.aiFeedback : ''
  // 连评语都没有则视为无有效建议
  if (suggestedScore == null && !feedback && !highlights && !suggestions) return null
  return { suggestedScore, highlights, suggestions, feedback, answerEvidence }
}

/** 状态标签视图（label + 色板 class），未知状态静默降级 */
export function submissionStatusView(status?: string | null): { label: string; tagClass: string } {
  const key = String(status || '').toUpperCase()
  return {
    label: SUBMISSION_STATUS_LABELS[key] || '状态未知',
    tagClass: SUBMISSION_STATUS_CLASSES[key] || '',
  }
}

/**
 * 附件字段的唯一解析出口：兼容数组、JSON 字符串与历史逗号分隔三种形态。
 */
export function submissionFileUrls(row: Pick<Submission, 'fileUrls'>): string[] {
  const value = row.fileUrls
  if (Array.isArray(value)) {
    return value.filter((item): item is string => typeof item === 'string' && Boolean(item.trim()))
  }
  if (typeof value !== 'string' || !value.trim()) return []
  try {
    const parsed: unknown = JSON.parse(value)
    if (Array.isArray(parsed)) {
      return parsed.filter(
        (item): item is string => typeof item === 'string' && Boolean(item.trim()),
      )
    }
  } catch {
    // 历史数据是逗号分隔链接，不是 JSON
  }
  return value
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean)
}

/**
 * 批阅域逻辑：状态筛选 + 批改流（含 AI 预批回填）+ 退回流。
 */
export function useSubmissionGrading(options: UseSubmissionGradingOptions) {
  const { submissions, onGraded } = options
  const fallbackMax = options.fallbackMaxScore ?? ref(1000)

  // ---- 状态筛选 ----
  const statusFilter = ref<GradingFilter>('ALL')

  const matchesFilter = (row: Submission, filter: GradingFilter): boolean => {
    if (filter === 'ALL') return true
    const status = String(row.status || '').toUpperCase()
    if (filter === 'PENDING') return PENDING_STATUSES.includes(status)
    return status === filter
  }

  const filteredSubmissions: ComputedRef<Submission[]> = computed(() =>
    submissions.value.filter((row) => matchesFilter(row, statusFilter.value)),
  )

  const pendingCount: ComputedRef<number> = computed(
    () =>
      submissions.value.filter((row) =>
        PENDING_STATUSES.includes(String(row.status || '').toUpperCase()),
      ).length,
  )

  // ---- 批改流 ----
  const gradeModal = reactive({
    visible: false,
    row: null as Submission | null,
    form: {
      score: null as number | string | null,
      feedback: '',
      /** 主观题逐题得分：questionId → 输入值；客观题仍用自动判分 */
      questionScores: {} as Record<string, number | string>,
      /** 量规分项得分：criterionId → 输入值 */
      rubricScores: {} as Record<string, number | string>,
    },
    /** 当前任务配置的评分量规；为空时沿用普通总分 / 逐题给分 */
    rubricCriteria: [] as TaskRubricCriterion[],
    aiLoading: false,
    aiResult: null as AiSuggestionResult | null,
    /** AI 润色中（教师手写评语 → 语言优化） */
    polishLoading: false,
    /** 题目化作业的题面（按 questionId 索引），批改时与学生作答逐题对照 */
    questions: [] as AssignmentQuestion[],
    get maxScore(): number {
      const value = Number(this.row?.maxScore ?? fallbackMax.value)
      return Number.isFinite(value) && value >= 0 ? value : 1000
    },
  })

  /** 逐题判分明细（题目化作业才有；纯文本提交为空数组） */
  const gradeRows: ComputedRef<AssignmentGradeRow[]> = computed(() =>
    gradeModal.row ? (parseSubmissionData(gradeModal.row.submissionData).grade?.rows ?? []) : [],
  )

  /** 是否存在主观题：有主观题时总分改为按题合计，避免总分与逐题分不一致 */
  const hasPerQuestionGrading: ComputedRef<boolean> = computed(() =>
    gradeRows.value.some((row) => row.subjective),
  )

  /** 任务配置了量规时，总分由分项合计决定，优先于逐题给分 */
  const hasRubricGrading: ComputedRef<boolean> = computed(
    () => gradeModal.rubricCriteria.length > 0,
  )

  const rubricTotal: ComputedRef<number> = computed(() =>
    gradeModal.rubricCriteria.reduce((sum, criterion) => {
      const value = Number(gradeModal.form.rubricScores[String(criterion.id)] ?? 0)
      return sum + (Number.isFinite(value) ? value : 0)
    }, 0),
  )

  /** 题面查表：questionId → 题干/选项，供逐题明细展示 */
  const gradeQuestionOf = (questionId: number): AssignmentQuestion | undefined =>
    gradeModal.questions.find((item) => Number(item.questionId) === Number(questionId))

  /** 该提交是否有可批内容（文本或附件）；空内容禁用 AI 预批（后端会抛「提交内容为空」） */
  const gradeRowHasContent = computed(() => {
    const row = gradeModal.row
    if (!row) return false
    const files = Array.isArray(row.fileUrls)
      ? row.fileUrls
      : typeof row.fileUrls === 'string' && row.fileUrls.trim()
        ? [row.fileUrls]
        : []
    return Boolean((row.content && String(row.content).trim()) || files.length > 0)
  })

  /**
   * 按题给分时，总分 = 客观题自动分 + 主观题教师输入分。
   * 输入为空的主观题按 0 计入，提交前会单独校验必填。
   */
  function recalcScoreFromQuestions(): void {
    if (!hasPerQuestionGrading.value) return
    let total = 0
    for (const row of gradeRows.value) {
      const raw = row.subjective
        ? gradeModal.form.questionScores[String(row.questionId)]
        : row.score
      if (raw === '' || raw == null) continue
      const value = Number(raw)
      if (Number.isFinite(value)) total += value
    }
    gradeModal.form.score = Math.round(total * 100) / 100
  }

  /** 校验并组装逐题得分；没有主观题时返回 null，沿用原有总分路径。 */
  function buildQuestionScores():
    | { ok: true; scores: Record<string, number>; total: number }
    | { ok: false; message: string }
    | null {
    if (!hasPerQuestionGrading.value) return null
    const scores: Record<string, number> = {}
    let total = 0
    for (const [index, row] of gradeRows.value.entries()) {
      const raw = row.subjective
        ? gradeModal.form.questionScores[String(row.questionId)]
        : row.score
      if (raw === '' || raw == null) {
        if (row.subjective) {
          return { ok: false, message: `请填写第 ${index + 1} 题得分` }
        }
        continue
      }
      const value = Number(raw)
      const full = Number(row.fullScore ?? 0)
      if (!Number.isFinite(value) || value < 0 || (full > 0 && value > full)) {
        return { ok: false, message: `第 ${index + 1} 题得分需在 0 至 ${full} 之间` }
      }
      if (row.subjective) scores[String(row.questionId)] = value
      total += value
    }
    return { ok: true, scores, total: Math.round(total * 100) / 100 }
  }

  /** 校验并组装量规分项得分；任务未配置量规时返回 null。 */
  function buildRubricScores():
    | {
        ok: true
        scores: Array<{ criterionId: number; score: number; comment?: string }>
        total: number
      }
    | { ok: false; message: string }
    | null {
    if (!hasRubricGrading.value) return null
    const scores: Array<{ criterionId: number; score: number }> = []
    let total = 0
    for (const [index, criterion] of gradeModal.rubricCriteria.entries()) {
      const raw = gradeModal.form.rubricScores[String(criterion.id)]
      if (raw === '' || raw == null) {
        return { ok: false, message: `请填写第 ${index + 1} 项「${criterion.name}」得分` }
      }
      const value = Number(raw)
      const full = Number(criterion.maxScore ?? 0)
      if (!Number.isFinite(value) || value < 0 || value > full) {
        return {
          ok: false,
          message: `「${criterion.name}」得分需在 0 至 ${full} 之间`,
        }
      }
      scores.push({ criterionId: criterion.id, score: value })
      total += value
    }
    return { ok: true, scores, total: Math.round(total * 100) / 100 }
  }

  function openGrade(row: Submission): void {
    gradeModal.row = row
    gradeModal.form.score = row.score != null ? Number(row.score) : null
    gradeModal.form.feedback = row.feedback || ''
    gradeModal.form.questionScores = {}
    gradeModal.form.rubricScores = {}
    gradeModal.rubricCriteria = []
    for (const gradeRow of gradeRows.value) {
      if (gradeRow.subjective) {
        gradeModal.form.questionScores[String(gradeRow.questionId)] =
          gradeRow.score != null ? Number(gradeRow.score) : ''
      }
    }
    // 提交时后端已自动生成 AI 批改建议：开窗即展示，教师不必先点「AI 预批」
    gradeModal.aiResult = parseAiSuggestion(row)
    gradeModal.questions = []
    gradeModal.visible = true
    void loadGradeQuestions(row.taskId)
    void loadTaskRubric(row.taskId)
  }

  /** 拉取任务量规；读取失败降级为普通总分批改，不阻断批改流程。 */
  async function loadTaskRubric(taskId: number | undefined): Promise<void> {
    if (!taskId) return
    try {
      const rows = unwrap<TaskRubricCriterion[]>(await taskApi.getTaskRubric(taskId))
      if (!gradeModal.row || Number(gradeModal.row.taskId) !== Number(taskId)) return
      gradeModal.rubricCriteria = Array.isArray(rows) ? rows : []
      const score = gradeModal.form.score
      if (gradeModal.rubricCriteria.length > 0 && score != null) {
        // 已批改过的提交：按原总分回填各分项无历史依据，仅提示教师重新逐项给分
        gradeModal.form.rubricScores = {}
      }
    } catch (error) {
      logger.warn('加载任务量规失败，批改面板退回普通总分', error)
      gradeModal.rubricCriteria = []
    }
  }

  /** 拉取本题目的题面（不含答案），失败静默降级为「只显示学生作答」。 */
  async function loadGradeQuestions(taskId: number | undefined): Promise<void> {
    if (!taskId) return
    try {
      const rows = unwrap<AssignmentQuestion[]>(await taskApi.getTaskQuestions(taskId))
      if (!gradeModal.row || Number(gradeModal.row.taskId) !== Number(taskId)) return
      gradeModal.questions = Array.isArray(rows) ? rows : []
    } catch (error) {
      logger.warn('加载作业题目失败，批改面板只显示学生作答', error)
      gradeModal.questions = []
    }
  }

  /**
   * AI 润色：对教师手写评语做语言优化，只回填文本、不落库、不改分数。
   * 最终评语仍由教师确认后随 /grade 提交。
   */
  async function polishFeedback(): Promise<void> {
    const text = String(gradeModal.form.feedback ?? '').trim()
    if (!text) {
      overlayHost().message.warning('请先填写评语，再做 AI 润色')
      return
    }
    if (gradeModal.polishLoading) return
    gradeModal.polishLoading = true
    try {
      const data = unwrap<{ result?: string }>(await submissionApi.polishFeedback(text))
      const polished = String(data?.result ?? '').trim()
      if (!polished) {
        overlayHost().message.warning('AI 未返回润色结果，请稍后重试')
        return
      }
      gradeModal.form.feedback = polished
      overlayHost().message.success('已润色，请确认后再提交批改')
    } catch (error) {
      logger.error('AI 润色失败', error)
      overlayHost().message.error('AI 润色失败，请稍后重试')
    } finally {
      gradeModal.polishLoading = false
    }
  }

  /**
   * AI 预批：调用 ai-grade 并解析建议到 aiResult；不自动改表单，不落任何分数。
   */
  async function runAiPreview(): Promise<void> {
    const row = gradeModal.row
    if (!row || gradeModal.aiLoading) return
    gradeModal.aiLoading = true
    try {
      const response = await submissionApi.aiGrade(row.id)
      const payload = unwrap<Submission>(response)
      // 预批结果回写到当前行：逐题明细与 AI 建议区都以最新提交记录为准
      if (payload && gradeModal.row?.id === row.id) {
        gradeModal.row = { ...gradeModal.row, ...payload }
      }
      const suggestion = parseAiSuggestion(payload)
      gradeModal.aiResult = suggestion
      if (suggestion) {
        overlayHost().message.success('AI 预批完成，请查看建议后采纳或修改')
      } else {
        overlayHost().message.warning('AI 预批完成，本次未产出结构化建议，请人工批改')
      }
    } catch (error) {
      logger.error('AI 预批失败', error)
      overlayHost().message.error('AI 预批失败，请稍后重试')
    } finally {
      gradeModal.aiLoading = false
    }
  }

  /** 「采纳建议」：建议分/评语一键回填表单（可再改），最终提交仍走 /grade */
  function applyAiSuggestion(): void {
    const suggestion = gradeModal.aiResult
    if (!suggestion) {
      overlayHost().message.warning('暂无 AI 建议，请先点击「AI 预批」')
      return
    }
    if (suggestion.suggestedScore != null) gradeModal.form.score = suggestion.suggestedScore
    if (suggestion.feedback) gradeModal.form.feedback = suggestion.feedback
    else if (!gradeModal.form.feedback && (suggestion.highlights || suggestion.suggestions)) {
      // 无独立评语时，用亮点/建议拼一份可编辑的底稿
      const parts = [suggestion.highlights, suggestion.suggestions].filter(Boolean)
      gradeModal.form.feedback = parts.join('\n')
    }
  }

  /**
   * 提交批改：校验分数 0~maxScore → POST /grade。
   * @returns 是否提交成功
   */
  async function submitGrade(): Promise<boolean> {
    const rubricResult = buildRubricScores()
    if (rubricResult && !rubricResult.ok) {
      overlayHost().message.warning(rubricResult.message)
      return false
    }
    const questionScoreResult = rubricResult ? null : buildQuestionScores()
    if (questionScoreResult && !questionScoreResult.ok) {
      overlayHost().message.warning(questionScoreResult.message)
      return false
    }
    let score: number
    if (rubricResult) {
      score = rubricResult.total
      gradeModal.form.score = score
    } else if (questionScoreResult) {
      score = questionScoreResult.total
      gradeModal.form.score = score
    } else {
      if (gradeModal.form.score == null || gradeModal.form.score === '') {
        overlayHost().message.warning('请填写分数')
        return false
      }
      score = Number(gradeModal.form.score)
      if (!gradeModal.row || !Number.isFinite(score)) {
        overlayHost().message.warning('请输入有效分数')
        return false
      }
    }
    const maxScore = gradeModal.maxScore
    if (score < 0 || score > maxScore) {
      overlayHost().message.warning(`分数需在 0 至 ${maxScore} 之间`)
      return false
    }
    try {
      await submissionApi.gradeSubmission(gradeModal.row!.id, {
        score,
        feedback: gradeModal.form.feedback,
        ...(rubricResult ? { rubricScores: rubricResult.scores } : {}),
        ...(questionScoreResult ? { questionScores: questionScoreResult.scores } : {}),
      })
      overlayHost().message.success('批改已提交')
      gradeModal.visible = false
      gradeModal.row = null
      gradeModal.form.score = null
      gradeModal.form.feedback = ''
      gradeModal.form.questionScores = {}
      gradeModal.form.rubricScores = {}
      gradeModal.rubricCriteria = []
      gradeModal.aiResult = null
      await onGraded?.()
      return true
    } catch (error) {
      logger.error('批改失败', error)
      overlayHost().message.error('提交批改失败，请稍后重试')
      return false
    }
  }

  // ---- 退回流 ----
  const returnModal = reactive({
    visible: false,
    row: null as Submission | null,
    form: { reason: '' },
  })

  function openReturn(row: Submission): void {
    returnModal.row = row
    returnModal.form.reason = ''
    returnModal.visible = true
  }

  /**
   * 提交退回：reason trim 后必填 → POST /return。
   * @returns 是否提交成功
   */
  async function submitReturn(): Promise<boolean> {
    if (!returnModal.row) return false
    if (!returnModal.form.reason.trim()) {
      overlayHost().message.warning('请填写退回原因')
      return false
    }
    try {
      await submissionApi.returnSubmission(returnModal.row.id, { reason: returnModal.form.reason })
      overlayHost().message.success('已退回')
      returnModal.visible = false
      returnModal.row = null
      returnModal.form.reason = ''
      await onGraded?.()
      return true
    } catch (error) {
      logger.error('退回失败', error)
      overlayHost().message.error('退回失败，请稍后重试')
      return false
    }
  }

  /** 关闭全部弹层并重置（路由切换/取消时调用） */
  function closeAll(): void {
    gradeModal.visible = false
    gradeModal.row = null
    gradeModal.form.score = null
    gradeModal.form.feedback = ''
    gradeModal.form.questionScores = {}
    gradeModal.form.rubricScores = {}
    gradeModal.rubricCriteria = []
    gradeModal.aiResult = null
    gradeModal.aiLoading = false
    gradeModal.polishLoading = false
    gradeModal.questions = []
    returnModal.visible = false
    returnModal.row = null
    returnModal.form.reason = ''
  }

  return {
    statusFilter,
    filteredSubmissions,
    pendingCount,
    gradeModal,
    gradeRowHasContent,
    gradeRows,
    hasPerQuestionGrading,
    hasRubricGrading,
    rubricTotal,
    recalcScoreFromQuestions,
    gradeQuestionOf,
    returnModal,
    openGrade,
    runAiPreview,
    applyAiSuggestion,
    polishFeedback,
    submitGrade,
    openReturn,
    submitReturn,
    closeAll,
  }
}
