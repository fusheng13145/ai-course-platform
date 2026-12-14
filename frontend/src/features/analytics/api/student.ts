import request from '@/shared/api/request'
import type { ApiEnvelope, ApiData } from '@/shared/utils/response'

// 学生端学情可视化接口（按分析域切片）
// 学生端学情可视化数据（D7：学习时长趋势 / 课程薄弱度雷达 / 学习活跃热力图）
export const getVisualizationData = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/student/analytics/visualization') as Promise<ApiEnvelope<ApiData>>

export default {
  getVisualizationData,
}
