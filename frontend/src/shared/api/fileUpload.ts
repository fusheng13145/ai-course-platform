import request from './request'
import { type ApiEnvelope, type ApiData } from '@/shared/utils/response'

// 上传会话列表（管理员监控）
export const listSessions = (): Promise<ApiEnvelope<ApiData>> =>
  request.get('/upload-sessions') as Promise<ApiEnvelope<ApiData>>
// 创建上传会话
export const createSession = (data: Record<string, unknown>): Promise<ApiEnvelope<ApiData>> =>
  request.post('/upload-sessions', data) as Promise<ApiEnvelope<ApiData>>
/**
 * 上传单个分片。index 为 0 基序号，须小于会话声明的 totalChunks；
 * formData 需含字段 file（分片字节），可另带 md5 字段由服务端实算比对。
 * 同一序号重传覆盖旧片，不会重复推进进度。
 */
export const uploadChunk = (
  sessionId: number | string,
  index: number | string,
  formData: unknown,
): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/upload-sessions/${sessionId}/chunks/${index}`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  }) as Promise<ApiEnvelope<ApiData>>
/** 合并该会话已落盘的全部分片；缺片时后端返回 400 并列出缺失索引，不产出半成品 */
export const mergeChunks = (sessionId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.post(`/upload-sessions/${sessionId}/merge`) as Promise<ApiEnvelope<ApiData>>
// 上传进度（uploaded/total/percentage/status/missingIndexes，均取自服务端磁盘真值）
export const getProgress = (sessionId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.get(`/upload-sessions/${sessionId}/progress`) as Promise<ApiEnvelope<ApiData>>
// 取消上传
export const cancelUpload = (sessionId: number | string): Promise<ApiEnvelope<ApiData>> =>
  request.delete(`/upload-sessions/${sessionId}/cancel`) as Promise<ApiEnvelope<ApiData>>

/**
 * 默认导出对象：模块/组件配置与导出内容
 */
export default {
  listSessions,
  createSession,
  uploadChunk,
  mergeChunks,
  getProgress,
  cancelUpload,
}
