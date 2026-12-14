<template>
  <section v-if="assignments.length" class="peer-review-student">
    <div class="pr-head">
      <p class="detail-label">自评 / 互评</p>
      <span class="chip chip-mute">{{ pendingCount }} 待完成 / 共 {{ assignments.length }} 份</span>
    </div>
    <p class="detail-hint">匿名评价同学的作业；评分与评语只在教师端汇总，不改变教师给出的主分。</p>

    <article v-for="item in assignments" :key="item.id" class="pr-card">
      <header class="pr-card-head">
        <b>{{ item.isSelf ? '自我评价' : '同伴评价' }}</b>
        <span class="chip" :class="statusChip(item.status)">{{ statusText(item.status) }}</span>
      </header>
      <p v-if="item.content" class="pr-content">{{ excerpt(item.content) }}</p>
      <p v-else class="detail-hint">该提交未附文字，请查看附件。</p>
      <p v-if="item.fileUrls && item.fileUrls.length" class="pr-files">
        <a
          v-for="(url, index) in item.fileUrls"
          :key="`${item.id}-${index}`"
          :href="safeUrl(url)"
          target="_blank"
          rel="noopener noreferrer"
          class="detail-link"
          >附件 {{ index + 1 }}</a
        >
      </p>
      <div v-if="item.status === 'PENDING' && editingId === item.id" class="pr-form">
        <label class="field">
          <span>评分（0–{{ item.maxScore || 100 }}）</span>
          <input
            v-model.number="form.score"
            class="input"
            type="number"
            min="0"
            :max="item.maxScore || 100"
          />
        </label>
        <label class="field">
          <span>评语 *（至少 10 字，帮助同学改进）</span>
          <textarea v-model="form.comment" class="textarea" rows="4" maxlength="1000"></textarea>
        </label>
        <p v-if="formError" class="form-error">{{ formError }}</p>
        <div class="pr-actions">
          <button class="btn btn-ghost btn-sm" @click="editingId = null">取消</button>
          <button class="btn btn-primary btn-sm" :disabled="submitting" @click="submit(item)">
            {{ submitting ? '提交中…' : '提交评价' }}
          </button>
        </div>
      </div>
      <div v-else-if="item.status === 'SUBMITTED'" class="pr-result">
        <span
          >我的评分：<b>{{ item.score }}</b> / {{ item.maxScore }}</span
        >
        <span v-if="item.comment">评语：{{ item.comment }}</span>
      </div>
      <button v-else-if="item.status === 'PENDING'" class="btn btn-sm" @click="start(item)">
        去评价
      </button>
    </article>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import peerReviewApi, { type PeerReviewAssignment } from '@/features/assessment/api/peerReview'
import { unwrap } from '@/shared/utils/response'
import { safeUrl } from '@/shared/utils/safeUrl'
import { toast } from '../../../../design/composables/ui'

const props = defineProps<{ taskId: number }>()

const assignments = ref<PeerReviewAssignment[]>([])
const editingId = ref<number | null>(null)
const submitting = ref(false)
const formError = ref('')
const startedAt = ref(0)
const form = reactive({ score: 0, comment: '' })

const pendingCount = computed(
  () => assignments.value.filter((item) => item.status === 'PENDING').length,
)

function statusText(status: string): string {
  return status === 'SUBMITTED' ? '已提交' : status === 'VOIDED' ? '已作废' : '待评价'
}

function statusChip(status: string): string {
  return status === 'SUBMITTED' ? 'chip-ok' : status === 'VOIDED' ? 'chip-mute' : 'chip-info'
}

function excerpt(value: string): string {
  const text = value.trim()
  return text.length > 280 ? `${text.slice(0, 280)}…` : text
}

async function load() {
  try {
    assignments.value =
      unwrap<PeerReviewAssignment[]>(await peerReviewApi.listMyPeerReviews(props.taskId)) || []
  } catch {
    assignments.value = []
  }
}

function start(item: PeerReviewAssignment) {
  editingId.value = item.id
  form.score = 0
  form.comment = ''
  formError.value = ''
  startedAt.value = Date.now()
}

async function submit(item: PeerReviewAssignment) {
  const max = Number(item.maxScore ?? 100)
  const score = Number(form.score)
  if (!Number.isFinite(score) || score < 0 || score > max) {
    formError.value = `评分需在 0–${max} 之间`
    return
  }
  if (form.comment.trim().length < 10) {
    formError.value = '评语至少 10 个字，请具体说明优点与改进点'
    return
  }
  submitting.value = true
  formError.value = ''
  try {
    await peerReviewApi.submitPeerReview(props.taskId, item.id, {
      score,
      comment: form.comment.trim(),
      timeSpentSeconds: Math.max(0, Math.round((Date.now() - startedAt.value) / 1000)),
    })
    editingId.value = null
    toast('评价已提交', 'ok')
    await load()
  } catch (error) {
    formError.value = error instanceof Error ? error.message : '提交失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.peer-review-student {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid var(--line, #e5e7eb);
}
.pr-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.pr-card {
  margin-top: 10px;
  padding: 12px;
  border: 1px solid var(--line, #e5e7eb);
  border-radius: var(--r-sm);
}
.pr-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.pr-content {
  margin: 8px 0;
  color: var(--ink-2, #475569);
  white-space: pre-wrap;
}
.pr-form {
  display: grid;
  gap: 10px;
  margin-top: 10px;
}
.pr-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
.pr-result {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 8px;
  color: var(--ink-2, #475569);
}
</style>
