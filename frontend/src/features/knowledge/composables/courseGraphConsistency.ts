export interface CourseGraphConsistencyInput {
  dbNodes: number
  dbEdges: number
  engineMode: string
  engineNodes: number
  engineEdges: number
  lifecycleMode: string
  totalCandidates: number
  indexedManaged: number
  staleCount: number
  missingCount: number
}

export interface CourseGraphConsistencyCheck {
  key: 'graph' | 'lifecycle'
  ok: boolean
  detail: string
}

export interface CourseGraphConsistencyResult {
  ok: boolean
  dbNodes: number
  dbEdges: number
  engineNodes: number
  engineEdges: number
  totalCandidates: number
  indexedManaged: number
  staleCount: number
  missingCount: number
  checks: CourseGraphConsistencyCheck[]
}

/**
 * 课程图谱与语料一致性判定（纯函数，供图谱页校验按钮与单测共用）。
 *
 * 口径与 `tools/course/pipeline.py` 的 verify 对齐：
 * - 图谱：引擎模式必须为 ENGINE，且节点/关系边数与 MySQL 消费侧完全相等；
 * - 语料：生命周期模式必须是 ENGINE，indexedManaged === totalCandidates，stale/missing 均为 0。
 */
export function evaluateCourseGraphConsistency(
  input: CourseGraphConsistencyInput,
): CourseGraphConsistencyResult {
  const graphOk =
    input.engineMode === 'ENGINE' &&
    input.dbNodes === input.engineNodes &&
    input.dbEdges === input.engineEdges
  const lifecycleOk =
    input.lifecycleMode === 'ENGINE' &&
    input.staleCount === 0 &&
    input.missingCount === 0 &&
    input.indexedManaged === input.totalCandidates
  const graphDetail = graphOk
    ? `${input.dbNodes} 点 / ${input.dbEdges} 边`
    : `MySQL ${input.dbNodes}/${input.dbEdges} · 引擎 ${input.engineMode || '未知'} ${input.engineNodes}/${input.engineEdges}`
  const lifecycleDetail = lifecycleOk
    ? `已索引 ${input.indexedManaged}/${input.totalCandidates} 篇`
    : `${input.lifecycleMode || '未知'} ${input.indexedManaged}/${input.totalCandidates} · 过期 ${input.staleCount} · 缺失 ${input.missingCount}`
  return {
    ok: graphOk && lifecycleOk,
    dbNodes: input.dbNodes,
    dbEdges: input.dbEdges,
    engineNodes: input.engineNodes,
    engineEdges: input.engineEdges,
    totalCandidates: input.totalCandidates,
    indexedManaged: input.indexedManaged,
    staleCount: input.staleCount,
    missingCount: input.missingCount,
    checks: [
      { key: 'graph', ok: graphOk, detail: graphDetail },
      { key: 'lifecycle', ok: lifecycleOk, detail: lifecycleDetail },
    ],
  }
}
