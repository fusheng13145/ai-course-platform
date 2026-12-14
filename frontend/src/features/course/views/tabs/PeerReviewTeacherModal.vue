<template>
  <Modal :open="open" :title="`自评 / 互评 · ${taskTitle}`" width="860px" @update:open="close">
    <div v-if="loading" class="empty-state compact"><b>正在加载互评配置…</b></div>
    <template v-else>
      <p v-if="error" class="callout danger">{{ error }}</p>

      <section class="pr-section">
        <div class="pr-row">
          <label class="tasks-check">
            <input v-model="config.enabled" type="checkbox" />
            启用自评 / 互评（默认关闭，不影响教师主分）
          </label>
          <span class="chip chip-mute">匿名互评</span>
        </div>
        <div class="pr-grid">
          <label class="field">
            <span>自评权重 %</span>
            <input
              v-model.number="config.selfWeight"
              class="input"
              type="number"
              min="0"
              max="100"
            />
          </label>
          <label class="field">
            <span>互评权重 %</span>
            <input
              v-model.number="config.peerWeight"
              class="input"
              type="number"
              min="0"
              max="100"
            />
          </label>
          <label class="field">
            <span>教师权重 %（自动）</span>
            <input :value="teacherWeight" class="input" type="number" readonly />
          </label>
          <label class="field">
            <span>每人评几份</span>
            <input
              v-model.number="config.reviewerCount"
              class="input"
              type="number"
              min="1"
              max="5"
            />
          </label>
        </div>
        <div class="pr-actions">
          <button class="btn btn-sm" :disabled="saving" @click="save">
            {{ saving ? '保存中…' : '保存配置' }}
          </button>
          <button class="btn btn-sm btn-primary" :disabled="generating" @click="generate">
            {{ generating ? '分配中…' : '截止后分配' }}
          </button>
          <button class="btn btn-sm" :disabled="clearing" @click="clearAll">
            {{ clearing ? '清空中…' : '清空配置与分派' }}
          </button>
          <span class="detail-hint"
            >分配按固定种子确定，同一作业重复分配结果一致；已有评价时不覆盖。</span
          >
        </div>
      </section>

      <section v-if="summary" class="pr-section">
        <div class="pr-row">
          <b>形成性汇总</b>
          <span class="detail-hint">
            已提交 {{ summary.submittedAssignments }} / {{ summary.totalAssignments }} · 待评
            {{ summary.pendingAssignments }} · 作废 {{ summary.voidedAssignments }} · 异常
            {{ summary.flaggedAssignments }}
          </span>
        </div>
        <p class="detail-hint">
          互评分 = 有效互评中位数 × 参与率 {{ summary.participationRate }}%；加权参考 = 教师
          {{ summary.teacherWeight }}% + 自评 {{ summary.selfWeight }}% + 互评
          {{ summary.peerWeight }}%。仅作参考，不改写成绩。
        </p>
        <div v-if="summary.items.length" class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>学生</th>
                <th>教师分</th>
                <th>自评分</th>
                <th>互评分</th>
                <th>加权参考</th>
                <th>异常</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in summary.items" :key="item.submissionId">
                <td>{{ item.studentName || `提交 #${item.submissionId}` }}</td>
                <td>{{ fmt(item.teacherScore) }}</td>
                <td>{{ fmt(item.selfScore) }}</td>
                <td>{{ fmt(item.peerScore) }}</td>
                <td>{{ fmt(item.weightedScore) }}</td>
                <td>{{ item.flagCount || 0 }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="detail-hint">暂无已提交的作业，分配后这里会出现汇总。</p>
      </section>

      <section class="pr-section">
        <div class="pr-row">
          <b>分派明细</b>
          <span class="detail-hint">共 {{ assignments.length }} 条</span>
        </div>
        <div v-if="assignments.length" class="table-wrap pr-table">
          <table>
            <thead>
              <tr>
                <th>评价人</th>
                <th>被评人</th>
                <th>类型</th>
                <th>状态</th>
                <th>分数</th>
                <th>异常</th>
                <th class="th-actions">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in assignments" :key="item.id">
                <td>{{ item.reviewerName }}</td>
                <td>{{ item.submitterName }}</td>
                <td>{{ item.isSelf ? '自评' : '互评' }}</td>
                <td>
                  <span class="chip" :class="statusChip(item.status)">{{
                    statusText(item.status)
                  }}</span>
                </td>
                <td>{{ fmt(item.score) }}</td>
                <td>
                  <span v-if="item.flags && item.flags.length" class="chip chip-warn">
                    {{ item.flags.map((flag) => flag.flagType).join(' / ') }}
                  </span>
                  <span v-else>—</span>
                </td>
                <td class="td-actions">
                  <button
                    v-if="item.status !== 'VOIDED'"
                    class="text-btn danger"
                    @click="voidItem(item)"
                  >
                    作废
                  </button>
                  <span v-else class="detail-hint">{{ item.comment || '—' }}</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="detail-hint">尚未分配。保存启用配置并在截止后点击「截止后分配」。</p>
      </section>
    </template>
    <template #footer>
      <button class="btn btn-ghost" @click="close">关闭</button>
    </template>
  </Modal>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import Modal from '../../../../design/components/Modal.vue'
import peerReviewApi, {
  type PeerReviewAssignment,
  type PeerReviewConfig,
  type PeerReviewSummary,
} from '@/features/assessment/api/peerReview'
import { unwrap } from '@/shared/utils/response'
import { toast } from '../../../../design/composables/ui'

const props = defineProps<{
  open: boolean
  taskId: number
  taskTitle: string
}>()
const emit = defineEmits<{ (event: 'update:open', value: boolean): void }>()

const config = reactive<PeerReviewConfig>({
  taskId: 0,
  enabled: false,
  selfWeight: 0,
  peerWeight: 10,
  teacherWeight: 90,
  reviewerCount: 2,
  anonymous: true,
})
const assignments = ref<PeerReviewAssignment[]>([])
const summary = ref<PeerReviewSummary | null>(null)
const loading = ref(false)
const saving = ref(false)
const generating = ref(false)
const clearing = ref(false)
const error = ref('')

const teacherWeight = computed(() =>
  Math.max(0, 100 - Number(config.selfWeight || 0) - Number(config.peerWeight || 0)),
)

function fmt(value?: number | null): string {
  return value == null ? '—' : String(value)
}

function statusText(status: string): string {
  return status === 'SUBMITTED' ? '已提交' : status === 'VOIDED' ? '已作废' : '待评价'
}

function statusChip(status: string): string {
  return status === 'SUBMITTED' ? 'chip-ok' : status === 'VOIDED' ? 'chip-mute' : 'chip-info'
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [cfg, rows, stat] = await Promise.all([
      peerReviewApi.getPeerReviewConfig(props.taskId),
      peerReviewApi.listPeerReviewAssignments(props.taskId),
      peerReviewApi.getPeerReviewSummary(props.taskId),
    ])
    Object.assign(config, unwrap<PeerReviewConfig>(cfg))
    assignments.value = unwrap<PeerReviewAssignment[]>(rows) || []
    summary.value = unwrap<PeerReviewSummary>(stat) || null
  } catch (err) {
    error.value = err instanceof Error ? err.message : '加载失败'
  } finally {
    loading.value = false
  }
}

async function save() {
  const self = Number(config.selfWeight || 0)
  const peer = Number(config.peerWeight || 0)
  if (self < 0 || peer < 0 || self + peer > 100) {
    error.value = '自评与互评权重合计不能超过 100%'
    return
  }
  if (config.enabled && self + peer <= 0) {
    error.value = '启用互评时，自评或互评权重至少一项大于 0'
    return
  }
  saving.value = true
  error.value = ''
  try {
    const updated = unwrap<PeerReviewConfig>(
      await peerReviewApi.savePeerReviewConfig(props.taskId, {
        enabled: config.enabled,
        selfWeight: self,
        peerWeight: peer,
        reviewerCount: Number(config.reviewerCount || 2),
      }),
    )
    Object.assign(config, updated)
    toast('互评配置已保存', 'ok')
  } catch (err) {
    error.value = err instanceof Error ? err.message : '保存失败'
  } finally {
    saving.value = false
  }
}

async function generate() {
  generating.value = true
  error.value = ''
  try {
    const count = unwrap<number>(await peerReviewApi.generatePeerReview(props.taskId))
    toast(`已分配 ${count} 条评价`, 'ok')
    await load()
  } catch (err) {
    error.value = err instanceof Error ? err.message : '分配失败'
  } finally {
    generating.value = false
  }
}

async function clearAll() {
  if (!window.confirm('清空该作业的互评配置与全部分派？已有学生提交评价时会被拒绝。')) return
  clearing.value = true
  error.value = ''
  try {
    const count = unwrap<number>(await peerReviewApi.clearPeerReview(props.taskId))
    toast(`已清空 ${count} 条分派`, 'ok')
    await load()
  } catch (err) {
    error.value = err instanceof Error ? err.message : '清空失败'
  } finally {
    clearing.value = false
  }
}

async function voidItem(item: PeerReviewAssignment) {
  const reason = window.prompt('作废原因（必填）')?.trim()
  if (!reason) return
  try {
    await peerReviewApi.voidPeerReviewAssignment(props.taskId, item.id, reason)
    toast('已作废，汇总将自动排除', 'ok')
    await load()
  } catch (err) {
    error.value = err instanceof Error ? err.message : '作废失败'
  }
}

function close() {
  emit('update:open', false)
}

watch(
  () => props.open,
  (value) => {
    if (value) load()
  },
  { immediate: true },
)
</script>

<style scoped>
.pr-section {
  margin-top: 16px;
}
.pr-section + .pr-section {
  padding-top: 14px;
  border-top: 1px solid var(--line, #e5e7eb);
}
.pr-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}
.pr-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}
.pr-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}
.pr-table {
  max-height: 280px;
  overflow: auto;
}
</style>
