import { reactive, watch } from 'vue'
import type { Ref } from 'vue'
import { checkPlagiarism, getPlagiarismResult } from '@/features/assessment/api/submission'
import { unwrap } from '@/shared/utils/response'
import type { Toast } from '@/design/composables/ui'

/**
 * 批阅页查重读数（2026-11-07 P3 批次：查重结果进批阅页）。
 *
 * <p>此前页面上的查重读数是写死的「未发现异常」假读数；现按选中提交懒加载真实结果
 * （GET /submissions/{id}/plagiarism），教师也可手动触发检测（POST check-plagiarism，
 * 同学任务内逐对比对）。后端「无记录 / 执行中 / 已完成」三态均如实展示，不编造结论。</p>
 */
export function usePlagiarismCheck(options: {
  selectedId: Ref<number | null>
  toast: (message: string, tone?: Toast['tone']) => void
}) {
  const plagiarism = reactive<{
    loading: boolean
    checking: boolean
    detailOpen: boolean
    percent: number | null
    result: Record<string, unknown> | null
    matches: Array<Record<string, unknown>>
  }>({
    loading: false,
    checking: false,
    detailOpen: false,
    percent: null,
    result: null,
    matches: [],
  })

  async function loadPlagiarism(submissionId: number) {
    plagiarism.loading = true
    plagiarism.result = null
    plagiarism.matches = []
    plagiarism.percent = null
    plagiarism.detailOpen = false
    try {
      const payload = unwrap<Record<string, unknown>>(await getPlagiarismResult(submissionId))
      if (payload && typeof payload === 'object' && 'checkId' in payload) {
        // 任务执行中：如实显示状态，不伪装成已完成
        plagiarism.percent = null
        plagiarism.result = {
          status: payload.status,
          resultSummary: '查重任务正在执行中，稍后刷新查看',
        }
        return
      }
      if (payload && typeof payload === 'object' && Object.keys(payload).length > 0) {
        plagiarism.result = payload
        const score = payload.similarityScore ?? payload.similarity_score
        plagiarism.percent = score == null ? null : Math.round(Number(score) * 100)
        plagiarism.matches = Array.isArray(payload.matches)
          ? (payload.matches as Array<Record<string, unknown>>)
          : []
      }
    } catch {
      // 无记录/失败都落在「未检测」态，由教师手动触发；不弹错误打断批阅流
      plagiarism.result = null
    } finally {
      plagiarism.loading = false
    }
  }

  async function runPlagiarismCheck() {
    const submissionId = options.selectedId.value
    if (submissionId == null || plagiarism.checking) return
    plagiarism.checking = true
    try {
      const payload = unwrap<Record<string, unknown>>(await checkPlagiarism(submissionId))
      plagiarism.result = payload && typeof payload === 'object' ? payload : null
      const score = plagiarism.result?.similarityScore ?? plagiarism.result?.similarity_score
      plagiarism.percent = score == null ? null : Math.round(Number(score) * 100)
      plagiarism.matches = Array.isArray(plagiarism.result?.matches)
        ? (plagiarism.result?.matches as Array<Record<string, unknown>>)
        : []
      plagiarism.detailOpen = true
      options.toast('查重检测完成', 'ok')
    } catch (error) {
      options.toast(
        (error as { response?: { data?: { message?: string } } })?.response?.data?.message ||
          '查重检测失败，请稍后重试',
        'danger',
      )
    } finally {
      plagiarism.checking = false
    }
  }

  function formatPercent(value: unknown): string {
    const num = Number(value)
    if (Number.isNaN(num)) return '—'
    return `${Math.round(num <= 1 ? num * 100 : num)}%`
  }

  watch(
    () => options.selectedId.value,
    (id) => {
      if (id != null) void loadPlagiarism(id)
    },
  )

  return { plagiarism, loadPlagiarism, runPlagiarismCheck, formatPercent }
}
