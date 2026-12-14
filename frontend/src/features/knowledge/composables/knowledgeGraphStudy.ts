/**
 * 图谱学情着色：把后端逐知识点学情映射成统一的颜色与文案。
 *
 * 掌握度与完成率是两套口径，不能混算：
 * - mastery：考试成绩优先、练习其次、错题本兜底；未评估保持灰色。
 * - completion：优先章节任务点完成率，其次练习覆盖率；两者都没有也保持灰色。
 */
export type StudyMetric = 'mastery' | 'completion'

export interface PointStudy {
  pointId: number | string
  pointName?: string
  pointType?: string
  masteryScore?: number | null
  masteryLevel?: string | null
  answered?: boolean
  totalQuestions?: number
  answeredQuestions?: number
  correctQuestions?: number
  wrongQuestions?: number
  practiceCompletionRate?: number | null
  chapterCompletionRate?: number | null
  chapterId?: number | null
  chapterTitle?: string | null
  chapterTaskDone?: number | null
  chapterTaskTotal?: number | null
  answeredStudentCount?: number
  weakStudentCount?: number
  note?: string | null
}

export interface StudentStudySummary {
  studentId: number | string
  studentName?: string | null
  studentNo?: string | null
  averageMastery?: number | null
  averagePracticeCompletion?: number | null
  averageChapterCompletion?: number | null
  assessedPointCount?: number
  weakPointCount?: number
}

export interface StudyOverview {
  courseId: number | string
  scope: 'student' | 'class' | string
  studentId?: number | null
  studentName?: string | null
  points?: PointStudy[]
  students?: StudentStudySummary[]
  summary?: {
    pointCount?: number
    assessedPointCount?: number
    studentCount?: number
    averageMastery?: number | null
    averagePracticeCompletion?: number | null
    averageChapterCompletion?: number | null
  }
}

export type StudyLevel = 'excellent' | 'good' | 'pass' | 'weak' | 'unknown'

const COLORS: Record<StudyLevel, string> = {
  excellent: '#2f9e76',
  good: '#3b9ab8',
  pass: '#d9a441',
  weak: '#cf5b4a',
  unknown: '#c9d1d9',
}

export function toStudyMap(overview: StudyOverview | null | undefined): Map<string, PointStudy> {
  const map = new Map<string, PointStudy>()
  for (const point of overview?.points ?? []) {
    if (point?.pointId !== undefined && point?.pointId !== null) {
      map.set(String(point.pointId), point)
    }
  }
  return map
}

export function completionRateOf(point: PointStudy | undefined): number | null {
  if (!point) return null
  if (typeof point.chapterCompletionRate === 'number') return point.chapterCompletionRate
  if (typeof point.practiceCompletionRate === 'number') return point.practiceCompletionRate
  return null
}

export function masteryRateOf(point: PointStudy | undefined): number | null {
  if (!point || point.answered === false) return null
  return typeof point.masteryScore === 'number' ? point.masteryScore : null
}

export function studyRateOf(point: PointStudy | undefined, metric: StudyMetric): number | null {
  return metric === 'mastery' ? masteryRateOf(point) : completionRateOf(point)
}

export function studyLevelOf(rate: number | null): StudyLevel {
  if (rate === null || !Number.isFinite(rate)) return 'unknown'
  if (rate >= 85) return 'excellent'
  if (rate >= 70) return 'good'
  if (rate >= 60) return 'pass'
  return 'weak'
}

export function studyColorOf(point: PointStudy | undefined, metric: StudyMetric): string {
  return COLORS[studyLevelOf(studyRateOf(point, metric))]
}

export function studyClassOf(point: PointStudy | undefined, metric: StudyMetric): string {
  return `is-study-${studyLevelOf(studyRateOf(point, metric))}`
}

export function studyValueText(point: PointStudy | undefined, metric: StudyMetric): string {
  const rate = studyRateOf(point, metric)
  if (rate === null) return '未评估'
  return `${Math.round(rate)}%`
}

export function studyMetricLabel(metric: StudyMetric): string {
  return metric === 'mastery' ? '掌握度' : '完成率'
}

export function studyLegend(
  metric: StudyMetric,
): Array<{ level: StudyLevel; label: string; color: string }> {
  return [
    {
      level: 'excellent',
      label: metric === 'mastery' ? '优秀 ≥85' : '完成 ≥85%',
      color: COLORS.excellent,
    },
    {
      level: 'good',
      label: metric === 'mastery' ? '良好 70–84' : '完成 70–84%',
      color: COLORS.good,
    },
    {
      level: 'pass',
      label: metric === 'mastery' ? '合格 60–69' : '完成 60–69%',
      color: COLORS.pass,
    },
    { level: 'weak', label: metric === 'mastery' ? '待巩固 <60' : '完成 <60%', color: COLORS.weak },
    { level: 'unknown', label: '未评估', color: COLORS.unknown },
  ]
}

/**
 * 班级视角下按平均掌握度升序取薄弱学生，供教师直接下钻。
 * 只收有掌握度证据的学生；未评估不参与排名，避免把“没作答”误当 0 分。
 */
export function weakStudentsOf(
  students: StudentStudySummary[] | null | undefined,
  limit = 5,
): StudentStudySummary[] {
  return [...(students ?? [])]
    .filter(
      (student) =>
        typeof student.averageMastery === 'number' && Number.isFinite(student.averageMastery),
    )
    .sort(
      (left, right) =>
        (left.averageMastery as number) - (right.averageMastery as number) ||
        String(left.studentId).localeCompare(String(right.studentId), 'zh-Hans-CN'),
    )
    .slice(0, Math.max(0, limit))
}

/**
 * 学生视角下按掌握度升序取薄弱知识点，供图谱页直接跳练习。
 * 只收有掌握度证据且低于 60 分的非结构节点；未评估点不参与排名。
 */
export function weakPointsOf(points: PointStudy[] | null | undefined, limit = 5): PointStudy[] {
  return [...(points ?? [])]
    .filter(
      (point) =>
        !['CHAPTER', 'MODULE'].includes(String(point.pointType || '').toUpperCase()) &&
        point.answered !== false &&
        typeof point.masteryScore === 'number' &&
        Number.isFinite(point.masteryScore) &&
        point.masteryScore < 60,
    )
    .sort(
      (left, right) =>
        (left.masteryScore as number) - (right.masteryScore as number) ||
        String(left.pointId).localeCompare(String(right.pointId), 'zh-Hans-CN'),
    )
    .slice(0, Math.max(0, limit))
}
