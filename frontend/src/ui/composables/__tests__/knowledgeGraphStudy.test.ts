import { describe, expect, it } from 'vitest'
import {
  completionRateOf,
  masteryRateOf,
  studyClassOf,
  studyColorOf,
  studyLevelOf,
  studyRateOf,
  toStudyMap,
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
})
