import { onBeforeUnmount, ref } from 'vue'
import resourceApi from '@/features/resource/api/resource'

export type PreviewKind = 'image' | 'video' | 'audio' | 'html' | 'pdf' | 'frame'

export interface PreviewResource {
  id: number | string
  fileName?: string
  fileType?: string
}

/**
 * 资源站内预览的取数与类型识别（V46 起由预览弹窗与章节学习页内嵌共用）。
 *
 * 取回的是整份文件 Blob：PDF 交给浏览器内置阅读器（直接走同源 Cookie 鉴权的预览地址），
 * HTML / 服务端渲染出来的 Office 文档放进 `sandbox=""` 的 iframe，其余按图片 / 音视频 / 兜底帧展示。
 * 类型判定只此一份，两个消费方不再各写一套。
 */
export function useResourcePreview() {
  const loading = ref(false)
  const error = ref('')
  const objectUrl = ref('')
  const frameHtml = ref<string | null>(null)
  const kind = ref<PreviewKind>('frame')
  let requestSeq = 0

  function revoke() {
    if (objectUrl.value) {
      URL.revokeObjectURL(objectUrl.value)
      objectUrl.value = ''
    }
    frameHtml.value = null
  }

  /** 清空到初始态（关闭弹窗 / 切换资源时调用）。 */
  function reset() {
    requestSeq++
    revoke()
    error.value = ''
    loading.value = false
  }

  function fileKind(blob: Blob, fileName = ''): PreviewKind {
    if (blob.type.startsWith('image/')) return 'image'
    if (blob.type.startsWith('video/')) return 'video'
    if (blob.type.startsWith('audio/')) return 'audio'
    if (blob.type.startsWith('text/html')) return 'html'
    if (blob.type === 'application/pdf') return 'pdf'
    const ext = fileName.split('.').pop()?.toLowerCase() || ''
    if (['png', 'jpg', 'jpeg', 'gif', 'bmp', 'webp'].includes(ext)) return 'image'
    if (['mp4', 'webm', 'mov'].includes(ext)) return 'video'
    if (['mp3', 'wav', 'ogg'].includes(ext)) return 'audio'
    if (ext === 'pdf') return 'pdf'
    return 'frame'
  }

  async function errorMessage(raw: unknown): Promise<string> {
    const body = (raw as { response?: { data?: unknown } })?.response?.data
    if (body instanceof Blob) {
      try {
        const text = await body.text()
        const parsed = JSON.parse(text) as { message?: string }
        if (parsed?.message) return parsed.message
      } catch {
        // 非 JSON 错误体按通用文案处理
      }
    }
    return '文件可能已被移除、你没有该课程的访问权限，或该格式暂不支持站内预览。'
  }

  async function load(resource: PreviewResource | null) {
    if (!resource?.id) return
    const seq = ++requestSeq
    revoke()
    loading.value = true
    error.value = ''
    try {
      const blob = (await resourceApi.previewResource(resource.id)) as unknown as Blob
      if (seq !== requestSeq) return
      // 后端 415/422 在部分浏览器会以 Blob 形式进入成功路径；按类型兜底成错误。
      if (blob.type.includes('application/json')) {
        const text = await blob.text()
        const parsed = JSON.parse(text) as { message?: string }
        throw new Error(parsed?.message || '该文件暂不支持站内预览')
      }
      kind.value = fileKind(blob, resource.fileName)
      if (kind.value === 'html') {
        frameHtml.value = await blob.text()
      } else {
        objectUrl.value = URL.createObjectURL(blob)
      }
    } catch (raw) {
      if (seq !== requestSeq) return
      error.value = await errorMessage(raw)
    } finally {
      if (seq === requestSeq) loading.value = false
    }
  }

  function previewEndpoint(resource: PreviewResource | null): string {
    return resource?.id ? `/api/resources/${resource.id}/preview` : ''
  }

  onBeforeUnmount(reset)

  return { loading, error, objectUrl, frameHtml, kind, load, reset, previewEndpoint }
}
