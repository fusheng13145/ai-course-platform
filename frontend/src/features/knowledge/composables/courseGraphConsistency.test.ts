import { describe, expect, it } from 'vitest'
import { evaluateCourseGraphConsistency } from './courseGraphConsistency'

const base = {
  dbNodes: 172,
  dbEdges: 434,
  engineMode: 'ENGINE',
  engineNodes: 172,
  engineEdges: 434,
  lifecycleMode: 'ENGINE',
  totalCandidates: 40,
  indexedManaged: 40,
  staleCount: 0,
  missingCount: 0,
}

describe('evaluateCourseGraphConsistency', () => {
  it('MySQL 与引擎图谱计数一致且语料无 stale/missing 时通过', () => {
    const result = evaluateCourseGraphConsistency(base)
    expect(result.ok).toBe(true)
    expect(result.checks.map((item) => [item.key, item.ok])).toEqual([
      ['graph', true],
      ['lifecycle', true],
    ])
  })

  it('引擎节点数不一致时判失败并给出双方计数', () => {
    const result = evaluateCourseGraphConsistency({ ...base, engineNodes: 171 })
    expect(result.ok).toBe(false)
    expect(result.checks[0].ok).toBe(false)
    expect(result.checks[0].detail).toContain('172/434')
    expect(result.checks[0].detail).toContain('171/434')
  })

  it('引擎降级 LOCAL 时即使计数相等也不通过', () => {
    const result = evaluateCourseGraphConsistency({ ...base, engineMode: 'LOCAL' })
    expect(result.ok).toBe(false)
    expect(result.checks[0].ok).toBe(false)
  })

  it('语料存在 stale 或索引数落后时判失败', () => {
    expect(evaluateCourseGraphConsistency({ ...base, staleCount: 1 }).ok).toBe(false)
    expect(evaluateCourseGraphConsistency({ ...base, missingCount: 1 }).ok).toBe(false)
    expect(
      evaluateCourseGraphConsistency({ ...base, totalCandidates: 41, indexedManaged: 40 }).ok,
    ).toBe(false)
  })

  it('语料引擎不可用时判失败', () => {
    const result = evaluateCourseGraphConsistency({ ...base, lifecycleMode: 'UNAVAILABLE' })
    expect(result.ok).toBe(false)
    expect(result.checks[1].ok).toBe(false)
    expect(result.checks[1].detail).toContain('UNAVAILABLE')
  })
})
