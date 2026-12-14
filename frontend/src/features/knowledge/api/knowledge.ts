import request from '../../../shared/api/request'
import { type ApiEnvelope, type ApiData } from '@/shared/utils/response'

// 后端 KnowledgeController @RequestMapping("/knowledge")，知识点端点合并为 /knowledge/points
export const getKnowledgePoints = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get('/knowledge/points', { params: { courseId } }) as Promise<ApiEnvelope<ApiData>>
/**
 * 单个知识点详情（含 description / estimatedTime，图谱节点负载不含这两个字段）
 */
export const getKnowledgePointById = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/points/${id}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 createKnowledgePoint：创建/新增数据
 */
export const createKnowledgePoint = (
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post('/knowledge/points', data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 updateKnowledgePoint：更新数据
 */
export const updateKnowledgePoint = (
  id: number | string,
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/knowledge/points/${id}`, data) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 deleteKnowledgePoint：删除数据
 */
export const deleteKnowledgePoint = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/knowledge/points/${id}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 addRelation：创建/新增数据
 */
export const addRelation = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/knowledge/relations', data) as Promise<ApiEnvelope<ApiData>>

// 知识点增强 API
export const getTree = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/points/tree/${courseId}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 getChildren：获取/查询数据
 */
export const getChildren = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/points/${id}/children`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 getPrerequisites：获取/查询数据
 */
export const getPrerequisites = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/points/${id}/prerequisites`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 getSubsequent：获取/查询数据
 */
export const getSubsequent = (id: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/points/${id}/successors`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 getMastery：获取/查询数据
 */
export const getMastery = (
  pointId: number | string,
  userId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/points/${pointId}/mastery/${userId}`) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 getPrerequisiteGuard：图谱先修约束（L0-03）
 */
export const getPrerequisiteGuard = (
  pointId: number | string,
  userId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/points/${pointId}/prerequisite-guard`, {
    params: { userId },
  }) as Promise<ApiEnvelope<ApiData>>
/**
 * 导出函数 getRootPoints：获取/查询数据
 */
export const getRootPoints = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/points/root/${courseId}`) as Promise<ApiEnvelope<ApiData>>

// 知识图谱增强 API（对应后端 KnowledgeController 端点，重构时曾缺失，2026-08-30 补回）
/**
 * 知识图谱概览统计（GET /knowledge/overview）
 * @param {number} courseId 可选，按课程过滤
 */
export const getKnowledgeOverview = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get('/knowledge/overview', { params: { courseId } }) as Promise<ApiEnvelope<ApiData>>
/**
 * AI 抽取知识点与关系（POST /knowledge/extract，教师/管理员权限）
 * @param {{courseId: number, content: string}} data 课程内容
 */
export const extractKnowledgePoints = (
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post('/knowledge/extract', data) as Promise<ApiEnvelope<ApiData>>
/**
 * AI 建图预览（POST /knowledge/extract/preview，教师/管理员权限）
 * 只返回候选节点/关系与 existing/valid/duplicate 标记，不落库。
 */
export const previewKnowledgeExtraction = (
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post('/knowledge/extract/preview', data) as Promise<ApiEnvelope<ApiData>>
/**
 * AI 建图确认落库（POST /knowledge/extract/apply，教师/管理员权限）
 * 只写入选中的新节点/关系；可选 chapterId 把节点挂到章节。
 */
export const applyKnowledgeExtraction = (
  data: Record<string, unknown>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post('/knowledge/extract/apply', data) as Promise<ApiEnvelope<ApiData>>
/**
 * 课程知识图谱可视化图数据（GET /knowledge/relations/graph/{courseId}，nodes + links）
 * @param {number} courseId 课程ID
 */
export const getRelationGraphData = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/relations/graph/${courseId}`) as Promise<ApiEnvelope<ApiData>>

/**
 * 课程学习地图（GET /knowledge/course/{courseId}/learning-map）
 * 一次取回章节、章节↔知识点映射、资料、作业与考试，供章节工作台与图谱节点详情共用。
 */
export const getLearningMap = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/course/${courseId}/learning-map`) as Promise<ApiEnvelope<ApiData>>

/**
 * 课程图谱学情总览（GET /knowledge/course/{courseId}/study-overview）
 * 一次返回逐知识点掌握度、练习覆盖率与章节任务完成率；学生看自己，
 * 教师/管理员可传 studentId 看指定学生，不传则取班级聚合。
 */
export const getStudyOverview = (
  courseId: number | string,
  studentId?: number | string | null,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/course/${courseId}/study-overview`, {
    params: studentId === undefined || studentId === null || studentId === '' ? {} : { studentId },
  }) as Promise<ApiEnvelope<ApiData>>

/**
 * 单知识点学习上下文。
 * 聚合教材证据、平台章节、本章资料、关联练习数、掌握度和先修/后继，
 * 供图谱节点直接进入「读教材 → 看资料 → 做练习 → 问 AI」闭环。
 */
export const getStudyContext = (pointId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/points/${pointId}/study-context`) as Promise<ApiEnvelope<ApiData>>

/**
 * 学习路径规划（POST /knowledge/path/plan）
 * 知识点最优学习路径（BFS 多跳）。后端在图谱引擎（EngineHub :8600）未启用/不可达时，
 * 由消费侧本地 BFS 兜底（基于 knowledge_point_relations 无向邻接），始终返回真实路径数据。
 * @param {number} sourceId 起点知识点ID
 * @param {number} targetId 目标知识点ID
 * @param {number} [maxHops] 最大搜索跳数（可选，缺省由后端取默认）
 * @returns {Promise} 信封 { code, message, data: KnowledgePathPlanVO }
 */
export const planLearningPath = (
  sourceId: number | string,
  targetId: number | string,
  maxHops?: unknown,
): Promise<ApiEnvelope<ApiData>> =>
  request.post('/knowledge/path/plan', { sourceId, targetId, maxHops }) as Promise<
    ApiEnvelope<ApiData>
  >

/**
 * 知识图谱摄取：把课程知识点/关系同步至图谱引擎（POST /knowledge/ingest，教师/管理员权限）
 * <p>引擎未接入/不可达时后端返回消费侧本地确认（data.mode=LOCAL），端点始终可用，
 * 与 planLearningPath 同款降级策略。</p>
 * @param {number} courseId 归属课程
 * @returns {Promise} 信封 { code, message, data: { mode, note, syncedPoints, ... } }
 */
export const ingestKnowledgeGraph = (courseId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post('/knowledge/ingest', null, { params: { courseId } }) as Promise<ApiEnvelope<ApiData>>

/**
 * 获取课程知识子图（GET /knowledge/subgraph/{courseId}，教师/管理员权限）
 * <p>引擎未接入时后端返回消费侧 MySQL 直读结果（data.mode=LOCAL），端点始终可用。</p>
 * @param {number} courseId 归属课程
 * @param {number} [maxHops] 子图最大跳数（可选，缺省由后端取默认）
 * @returns {Promise} 信封 { code, message, data: { mode, note, nodes[], edges[] } }
 */
export const getKnowledgeSubGraph = (
  courseId: number | string,
  maxHops?: unknown,
): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/subgraph/${courseId}`, { params: { maxHops } }) as Promise<
    ApiEnvelope<ApiData>
  >

/**
 * Excel 批量导入知识点（后端 TeacherController POST /teacher/knowledge-points/import-excel）
 *
 * <p>父知识点以名称引用；同课程同名称视为重复并跳过。</p>
 *
 * @param {number} courseId 归属课程
 * @param {File}   file     .xlsx 文件对象
 */
export const importKnowledgePointsExcel = (
  courseId: number | string,
  file: Blob,
): Promise<ApiEnvelope<ApiData>> => {
  const formData = new FormData()
  formData.append('file', file)
  return request.post(
    `/teacher/knowledge-points/import-excel?courseId=${courseId}`,
    formData,
  ) as Promise<ApiEnvelope<ApiData>>
}

/**
 * 查询知识点显式挂接的课程资源。
 *
 * @param {number|string} pointId 知识点 ID
 */
export const getPointResources = (pointId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/knowledge/points/${pointId}/resources`) as Promise<ApiEnvelope<ApiData>>

/**
 * 教师批量绑定知识点资源；重复绑定由后端跳过。
 *
 * @param {number|string} pointId 知识点 ID
 * @param {Array<number|string>} resourceIds 资源 ID 列表
 */
export const bindPointResources = (
  pointId: number | string,
  resourceIds: Array<number | string>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/knowledge/points/${pointId}/resources`, { resourceIds }) as Promise<
    ApiEnvelope<ApiData>
  >

/**
 * 教师解绑单个知识点资源。
 *
 * @param {number|string} pointId 知识点 ID
 * @param {number|string} resourceId 资源 ID
 */
export const unbindPointResource = (
  pointId: number | string,
  resourceId: number | string,
): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/knowledge/points/${pointId}/resources/${resourceId}`) as Promise<
    ApiEnvelope<ApiData>
  >

/**
 * 教师批量解绑知识点资源；返回实际删除的条数（没挂过的资源不计入）。
 *
 * @param {number|string} pointId 知识点 ID
 * @param {Array<number|string>} resourceIds 资源 ID 列表
 */
export const unbindPointResources = (
  pointId: number | string,
  resourceIds: Array<number | string>,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/knowledge/points/${pointId}/resources/unbind`, { resourceIds }) as Promise<
    ApiEnvelope<ApiData>
  >

/**
 * 资源侧查询该资源挂接的知识点。
 *
 * @param {number|string} resourceId 资源 ID
 */
export const getResourcePoints = (resourceId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/resources/${resourceId}/knowledge-points`) as Promise<ApiEnvelope<ApiData>>

/**
 * 资源侧整组替换挂接知识点；空数组表示解绑全部。
 *
 * @param {number|string} resourceId 资源 ID
 * @param {Array<number|string>} knowledgePointIds 知识点 ID 列表
 */
export const replaceResourcePoints = (
  resourceId: number | string,
  knowledgePointIds: Array<number | string>,
): Promise<ApiEnvelope<ApiData>> =>
  request.put(`/resources/${resourceId}/knowledge-points`, { knowledgePointIds }) as Promise<
    ApiEnvelope<ApiData>
  >

/**
 * 默认导出对象：模块/组件配置与导出内容
 */
export default {
  getKnowledgePoints,
  getKnowledgePointById,
  createKnowledgePoint,
  updateKnowledgePoint,
  deleteKnowledgePoint,
  addRelation,
  getTree,
  getChildren,
  getPrerequisites,
  getSubsequent,
  getMastery,
  getPrerequisiteGuard,
  getRootPoints,
  getKnowledgeOverview,
  extractKnowledgePoints,
  previewKnowledgeExtraction,
  applyKnowledgeExtraction,
  getRelationGraphData,
  getLearningMap,
  getStudyOverview,
  getStudyContext,
  planLearningPath,
  getPointResources,
  bindPointResources,
  unbindPointResource,
  unbindPointResources,
  getResourcePoints,
  replaceResourcePoints,
  ingestKnowledgeGraph,
  getKnowledgeSubGraph,
  importKnowledgePointsExcel,
}
