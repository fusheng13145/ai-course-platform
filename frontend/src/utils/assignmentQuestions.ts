/**
 * 题目化作业的共享读数口径（学生作答页 / 教师布置页 / 批改页共用一份，避免三处各写一套）。
 *
 * <p>契约来源：后端 {@code AssignmentQuestionComponent}
 * （取题 {@code GET /tasks/{id}/questions}、判分明细 {@code submissions.submission_data.questionGrade}）。
 * 题型取值是题库实库的大写枚举（SINGLE_CHOICE / MULTIPLE_CHOICE / TRUE_FALSE / FILL_BLANK / ESSAY），
 * 与 {@code constants/questionTypes.ts} 一致。</p>
 */

/** 作答页拿到的题目（不含正确答案与解析） */
export interface AssignmentQuestion {
  questionId: number
  type: string
  content: string
  /** 选项原始 JSON 文本（题库 options 列存 JSON 数组文本） */
  options: string | null
  score: number | string | null
  difficulty: string | null
  /** 知识点原始 JSON 文本（题库 knowledge_points 列存 JSON 数组文本） */
  knowledgePoints: string | null
  /** 是否主观题（不自动判分，等教师批改） */
  subjective: boolean
}

/** 判分明细行（提交后回看） */
export interface AssignmentGradeRow {
  questionId: number
  type?: string
  studentAnswer: string
  subjective: boolean
  graded: boolean
  correct?: boolean
  score?: number | string | null
  fullScore?: number | string | null
  /** 仅答错时下发 */
  correctAnswer?: string
  explanation?: string | null
  knowledgePoints?: string | null
}

export interface AssignmentGrade {
  rows: AssignmentGradeRow[]
  objectiveScore: number | null
  fullScore: number | null
  correct: number
  objectiveCount: number
  autoFinalized: boolean
}

/** 题型归一后的五种作答形态 */
export type QuestionKind = 'single' | 'multiple' | 'judge' | 'fill' | 'essay'

const LETTERS = 'ABCDEFGH'

/** 题型归一：大小写、下划线与连字符差异一律抹平。 */
export function kindOf(type?: string | null, hasOptions = true): QuestionKind {
  const key = String(type || '')
    .trim()
    .toUpperCase()
    .replace(/[-_\s]/g, '')
  switch (key) {
    case 'SINGLE':
    case 'SINGLECHOICE':
      return 'single'
    case 'MULTIPLE':
    case 'MULTIPLECHOICE':
      return 'multiple'
    case 'JUDGE':
    case 'TRUEFALSE':
      return 'judge'
    case 'BLANK':
    case 'FILL':
    case 'FILLBLANK':
      return 'fill'
    case 'ESSAY':
    case 'SHORTANSWER':
    case 'SUBJECTIVE':
      return 'essay'
    default:
      // 题型不认识：带选项按单选，没选项只能填空
      return hasOptions ? 'single' : 'fill'
  }
}

export function kindLabel(kind: QuestionKind): string {
  switch (kind) {
    case 'single':
      return '单选题'
    case 'multiple':
      return '多选题'
    case 'judge':
      return '判断题'
    case 'fill':
      return '填空题'
    default:
      return '简答题'
  }
}

/** 题目 → 作答形态：有没有选项决定「不认识题型」时落单选还是填空。 */
export function questionKind(
  question: Pick<AssignmentQuestion, 'type' | 'options'>,
): QuestionKind {
  return kindOf(question.type, parseOptions(question.options).length > 0)
}

/** 解析题库 options 列（JSON 数组文本；历史数据按换行兜底）。 */
export function parseOptions(raw?: string | null): string[] {
  const text = String(raw ?? '').trim()
  if (!text) return []
  if (text.startsWith('[')) {
    try {
      const parsed: unknown = JSON.parse(text)
      if (Array.isArray(parsed)) {
        return parsed.map((item) => String(item).trim()).filter(Boolean)
      }
    } catch {
      /* 落到换行兜底 */
    }
  }
  return text
    .split(/\r?\n/)
    .map((item) => item.trim())
    .filter(Boolean)
}

/** 选项视图：判断题固定「对 / 错」，其余按字母编号并剥掉题干里已有的 "A." 前缀。 */
export function optionList(question: Pick<AssignmentQuestion, 'type' | 'options'>): Array<{
  key: string
  text: string
}> {
  if (kindOf(question.type, parseOptions(question.options).length > 0) === 'judge') {
    return [
      { key: '对', text: '正确' },
      { key: '错', text: '错误' },
    ]
  }
  return parseOptions(question.options).map((text, index) => ({
    key: LETTERS[index] || String(index + 1),
    text: text.replace(/^[A-Ha-h][.、．:：]\s*/, ''),
  }))
}

/** 知识点标签（题库 knowledge_points 存 JSON 数组文本，兼容逗号分隔）。 */
export function parseKnowledgePoints(raw?: string | null): string[] {
  const text = String(raw ?? '').trim()
  if (!text) return []
  if (text.startsWith('[')) {
    try {
      const parsed: unknown = JSON.parse(text)
      if (Array.isArray(parsed)) {
        return parsed
          .map((item) => String(item).trim())
          .filter(Boolean)
      }
    } catch {
      /* 落到分隔符兜底 */
    }
  }
  return text
    .split(/[,，;；]/)
    .map((item) => item.trim())
    .filter(Boolean)
}

const JUDGE_TOKENS: Record<string, string> = {
  true: '对',
  t: '对',
  正确: '对',
  对: '对',
  是: '对',
  '1': '对',
  false: '错',
  f: '错',
  错误: '错',
  错: '错',
  否: '错',
  '0': '错',
}

/** 判分口径与后端一致：多选按逗号连接，判断题把中英文写法统一成「对 / 错」。 */
export function displayAnswer(value?: string | null): string {
  const raw = String(value ?? '').trim()
  if (!raw) return ''
  return raw
    .split(',')
    .map((part) => {
      const token = part.trim()
      return JUDGE_TOKENS[token.toLowerCase()] || JUDGE_TOKENS[token] || token
    })
    .join(',')
}

/** 分数读数：非数字一律落 0，避免 NaN 进模板。 */
export function scoreText(value: unknown): string {
  const parsed = Number(value)
  return Number.isFinite(parsed) ? String(Math.round(parsed * 100) / 100) : '0'
}

/**
 * 解析提交记录里的 submissionData，取出按题作答与判分明细。
 * 任何字段缺失 / 非 JSON 一律降级为「无判分数据」，绝不抛异常。
 */
export function parseSubmissionData(raw?: string | null): {
  answers: Record<string, string>
  grade: AssignmentGrade | null
} {
  const empty = { answers: {} as Record<string, string>, grade: null }
  const text = String(raw ?? '').trim()
  if (!text) return empty
  try {
    const parsed: unknown = JSON.parse(text)
    if (!parsed || typeof parsed !== 'object') return empty
    const data = parsed as Record<string, unknown>
    const answers: Record<string, string> = {}
    if (data.answers && typeof data.answers === 'object') {
      for (const [key, value] of Object.entries(data.answers as Record<string, unknown>)) {
        answers[String(key)] = String(value ?? '')
      }
    }
    const gradeRaw = data.questionGrade
    if (!gradeRaw || typeof gradeRaw !== 'object') return { answers, grade: null }
    const grade = gradeRaw as Record<string, unknown>
    const rows = Array.isArray(grade.rows) ? (grade.rows as AssignmentGradeRow[]) : []
    return {
      answers,
      grade: {
        rows,
        objectiveScore: grade.objectiveScore == null ? null : Number(grade.objectiveScore),
        fullScore: grade.fullScore == null ? null : Number(grade.fullScore),
        correct: Number(grade.correct ?? 0) || 0,
        objectiveCount: Number(grade.objectiveCount ?? 0) || 0,
        autoFinalized: grade.autoFinalized === true,
      },
    }
  } catch {
    return empty
  }
}
