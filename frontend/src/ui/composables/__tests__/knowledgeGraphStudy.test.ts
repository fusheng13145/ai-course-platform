import { describe, expect, it } from 'vitest'
import {
  completionRateOf,
  masteryRateOf,
  studyClassOf,
  studyColorOf,
  studyLevelOf,
  studyRateOf,
  toStudyMap,
  weakPointsOf,
  weakStudentsOf,
  type StudyOverview,
} from '../knowledgeGraphStudy'

const overview: StudyOverview = {
  courseId: 4178,
  scope: 'student',
  points: [
    {
      pointId: 1,
      answered: true,
      masteryScore: 88,
      chapterCompletionRate: 75,
      practiceCompletionRate: 100,
    },
    { pointId: 2, answered: false, masteryScore: null, practiceCompletionRate: 0 },
    { pointId: 3, answered: true, masteryScore: 55, chapterCompletionRate: null },
  ],
}

describe('knowledgeGraphStudy', () => {
  it('把 points 映射成按 id 可查的 Map，避免图上逐节点 find', () => {
    const map = toStudyMap(overview)
    expect(map.get('1')?.masteryScore).toBe(88)
    expect(map.get('2')?.answered).toBe(false)
  })

  it('掌握度与完成率分开取：完成率优先章节任务点，其次练习覆盖', () => {
    const map = toStudyMap(overview)
    expect(masteryRateOf(map.get('1'))).toBe(88)
    expect(completionRateOf(map.get('1'))).toBe(75)
    expect(completionRateOf(map.get('2'))).toBe(0)
    expect(studyRateOf(map.get('3'), 'completion')).toBeNull()
  })

  it('未评估保持 unknown，不把无证据涂成 0 分', () => {
    expect(studyLevelOf(null)).toBe('unknown')
    expect(studyRateOf({ pointId: 4, answered: false, masteryScore: null }, 'mastery')).toBeNull()
    expect(studyClassOf({ pointId: 4, answered: false }, 'mastery')).toBe('is-study-unknown')
  })

  it('颜色与等级按 85/70/60 阈值分档', () => {
    expect(studyColorOf({ pointId: 5, answered: true, masteryScore: 85 }, 'mastery')).toBe(
      '#2f9e76',
    )
    expect(studyColorOf({ pointId: 6, answered: true, masteryScore: 70 }, 'mastery')).toBe(
      '#3b9ab8',
    )
    expect(studyColorOf({ pointId: 7, answered: true, masteryScore: 60 }, 'mastery')).toBe(
      '#d9a441',
    )
    expect(studyColorOf({ pointId: 8, answered: true, masteryScore: 59 }, 'mastery')).toBe(
      '#cf5b4a',
    )
  })

  it('薄弱学生只取有掌握度证据者，按分数升序并截断', () => {
    const students = [
      { studentId: 1, studentName: '甲', averageMastery: 90 },
      { studentId: 2, studentName: '乙', averageMastery: null },
      { studentId: 3, studentName: '丙', averageMastery: 40 },
      { studentId: 4, studentName: '丁', averageMastery: 70 },
    ]
    expect(weakStudentsOf(students, 2).map((student) => student.studentId)).toEqual([3, 4])
    expect(weakStudentsOf([], 5)).toEqual([])
    expect(weakStudentsOf(null, 5)).toEqual([])
  })

  it('薄弱知识点只取有掌握度证据且低于 60 分者，按分数升序并截断', () => {
    const points = [
      { pointId: 1, pointName: '甲', pointType: 'CONCEPT', answered: true, masteryScore: 20 },
      { pointId: 2, pointName: '乙', pointType: 'PRINCIPLE', answered: true, masteryScore: 59 },
      { pointId: 3, pointName: '丙', pointType: 'CONCEPT', answered: true, masteryScore: 60 },
      { pointId: 4, pointName: '丁', pointType: 'CONCEPT', answered: false, masteryScore: 10 },
      { pointId: 5, pointName: '戊', pointType: 'CONCEPT', answered: true, masteryScore: null },
      { pointId: 6, pointName: '第1章', pointType: 'CHAPTER', answered: true, masteryScore: 0 },
      { pointId: 7, pointName: '模块', pointType: 'MODULE', answered: true, masteryScore: 0 },
    ]
    expect(weakPointsOf(points, 2).map((point) => point.pointId)).toEqual([1, 2])
    expect(weakPointsOf([], 5)).toEqual([])
    expect(weakPointsOf(null, 5)).toEqual([])
  })
})
