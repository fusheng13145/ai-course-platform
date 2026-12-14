<template>
  <!-- 学生视图：课程作业列表 + 详情 + 真实提交（数据源 GET /tasks?courseId + GET /submissions） -->
  <section v-if="isStudent" class="tasks">
    <div class="course-tab-bar">
      <div>
        <h2>
          课程作业 <span class="chip chip-mute">{{ studentRows.length }} 项</span>
        </h2>
      </div>
      <div class="course-tab-actions">
        <button
          class="icon-btn"
          :disabled="studentLoading"
          title="刷新"
          aria-label="刷新"
          @click="loadStudent"
        >
          <Icon name="refresh" />
        </button>
      </div>
    </div>

    <div v-if="studentError" class="callout danger">
      <span>加载失败</span>
      <p>{{ studentError }}</p>
      <button class="btn btn-sm" @click="loadStudent">重试</button>
    </div>

    <section class="card table-card">
      <div v-if="studentRows.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>作业</th>
              <th class="w-140">状态</th>
              <th class="w-220">截止时间</th>
              <th class="w-140">得分</th>
              <th class="w-140">重做</th>
              <th class="w-140 th-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in studentRows" :key="row.taskId">
              <td>
                <b class="t-title">{{ row.title }}</b>
                <p v-if="row.description" class="t-sub">{{ excerpt(row.description) }}</p>
              </td>
              <td>
                <span class="chip" :class="row.chip">{{ row.statusLabel }}</span>
              </td>
              <td>{{ fmtDue(row.dueDate) }}</td>
              <td>{{ scoreText(row) }}</td>
              <td>
                <button
                  v-if="canSubmitRow(row)"
                  class="text-btn"
                  :title="row.submission ? '基于上次作答重新提交' : '提交本次作业'"
                  @click="openStudentDetail(row)"
                >
                  {{ row.submission ? '重新提交' : '提交作业' }}
                </button>
                <span v-else class="t-sub">—</span>
              </td>
              <td class="td-actions">
                <button class="text-btn" @click="openStudentDetail(row)">查看详情</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else-if="studentLoading" class="empty-state compact"><b>正在加载作业…</b></div>
      <div v-else-if="!studentError" class="empty-state compact">
        <span class="e-ico"><Icon name="check" /></span>
        <b>本课程暂无已发布作业</b>
      </div>
      <div v-else class="empty-state compact"><b>作业列表未能加载</b></div>
    </section>

    <Modal
      v-model:open="studentDetailOpen"
      :title="studentDetail?.title || '作业详情'"
      width="680px"
    >
      <div v-if="studentDetailLoading" class="empty-state compact"><b>正在加载作业详情…</b></div>
      <template v-else-if="studentDetail">
        <p v-if="studentDetailError" class="callout danger">{{ studentDetailError }}</p>
        <p class="detail-meta">
          <span class="chip" :class="studentDetail.chip">{{ studentDetail.statusLabel }}</span>
          <span>截止 {{ fmtDue(studentDetail.dueDate) }}</span>
          <span v-if="studentDetail.maxScore != null">满分 {{ studentDetail.maxScore }}</span>
        </p>
        <p v-if="studentDetail.description" class="detail-body">{{ studentDetail.description }}</p>
        <p v-if="studentDetail.requirements" class="detail-body">
          <span class="detail-label">作业要求：</span>{{ studentDetail.requirements }}
        </p>
        <p v-if="studentDetail.attachmentUrl" class="detail-body">
          <span class="detail-label">作业附件：</span>
          <a
            v-if="safeUrl(studentDetail.attachmentUrl)"
            :href="safeUrl(studentDetail.attachmentUrl)"
            target="_blank"
            rel="noopener noreferrer"
            class="detail-link"
            >下载附件</a
          >
          <span v-else>附件地址不可用</span>
        </p>

        <div v-if="studentDetailSubmission" class="submission-box">
          <p class="detail-label">我的提交</p>
          <p class="detail-body">
            得分：<b>{{ studentDetailSubmission.score ?? '—' }}</b>
            <span v-if="studentDetailSubmission.maxScore != null">
              / {{ studentDetailSubmission.maxScore }}</span
            >
          </p>
          <p v-if="studentDetailSubmission.content" class="detail-body">
            <span class="detail-label">作答：</span>{{ studentDetailSubmission.content }}
          </p>
          <p v-if="studentDetailSubmission.fileUrls.length" class="detail-body">
            <span class="detail-label">附件：</span>
            <a
              v-for="(url, index) in studentDetailSubmission.fileUrls"
              :key="url"
              :href="safeUrl(url)"
              target="_blank"
              rel="noopener noreferrer"
              class="detail-link"
              >附件 {{ index + 1 }}</a
            >
          </p>
          <p v-if="studentDetailSubmission.feedback" class="detail-body">
            <span class="detail-label">教师评语：</span>{{ studentDetailSubmission.feedback }}
          </p>
          <p v-if="attemptHint" class="detail-body detail-hint">{{ attemptHint }}</p>
        </div>

        <PeerReviewStudentPanel v-if="studentDetail?.taskId" :task-id="studentDetail.taskId" />

        <div v-if="canSubmitDetail" ref="submitBoxRef" class="submit-box">
          <label class="field span-2">
            <span>作答内容</span>
            <textarea
              v-model="studentForm.content"
              class="textarea"
              rows="5"
              maxlength="50000"
              placeholder="填写你的作答内容…"
              :disabled="studentSubmitting"
            ></textarea>
          </label>
          <div class="field span-2">
            <span>附件（可选）</span>
            <FilePicker
              :items="studentAttachmentItems"
              :multiple="true"
              :max-count="10"
              :max-size-mb="50"
              :disabled="studentUploading || studentSubmitting"
              hint="PDF / Word / 图片等，单个 ≤50MB，最多 10 个"
              @change="onStudentFileChange"
              @remove="removeStudentAttachmentItem"
            />
          </div>
          <p v-if="studentFormError" class="form-error">{{ studentFormError }}</p>
        </div>
        <p v-else class="detail-body detail-hint">{{ submitBlockedHint }}</p>
      </template>
      <template #footer>
        <button class="btn btn-ghost" @click="studentDetailOpen = false">关闭</button>
        <button
          v-if="canSubmitDetail"
          class="btn btn-primary"
          :disabled="studentSubmitting || studentUploading"
          @click="submitStudent"
        >
          {{ studentSubmitting ? '提交中…' : hasSubmittedDetail ? '重新提交作业' : '提交作业' }}
        </button>
      </template>
    </Modal>
  </section>

  <!-- 教师视图：任务管理（行为保持不变） -->
  <section v-else class="tasks">
    <div class="course-tab-bar">
      <div>
        <h2>
          课程任务 <span class="chip chip-mute">{{ total }} 项</span>
        </h2>
      </div>
      <div class="course-tab-actions">
        <button class="icon-btn" :disabled="loading" title="刷新" aria-label="刷新" @click="load">
          <Icon name="refresh" />
        </button>
        <button class="btn btn-primary" @click="openCreate">新建任务</button>
      </div>
    </div>

    <div v-if="loadError" class="callout">
      <span>加载失败</span>
      <p>{{ loadError }}</p>
    </div>

    <section class="card table-card">
      <div v-if="pagedTasks.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>标题</th>
              <th class="w-96">类型</th>
              <th class="w-96">发布状态</th>
              <th class="w-220">截止日期</th>
              <th class="w-140">关联章节</th>
              <th class="w-260 th-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(row, index) in pagedTasks" :key="rowKey(row, index)">
              <td>
                <b class="t-title">{{ row.title }}</b>
              </td>
              <td>
                <span class="chip chip-info">{{ row.taskType || '—' }}</span>
              </td>
              <td>
                <span class="chip" :class="row.isPublished ? 'chip-ok' : 'chip-mute'">
                  {{ row.isPublished ? '已发布' : '草稿' }}
                </span>
              </td>
              <td>{{ fmtDue(row.dueDate) }}</td>
              <td>{{ chapterLabel(row.chapterId) }}</td>
              <td>
                <div class="row-actions">
                  <button v-if="row.isPublished" class="text-btn" @click="openUnsubmitted(row)">
                    未交名单
                  </button>
                  <button class="text-btn" @click="togglePublish(row)">
                    {{ row.isPublished ? '取消发布' : '发布' }}
                  </button>
                  <button class="text-btn" @click="openEdit(row)">编辑</button>
                  <button class="text-btn" @click="openRubric(row)">量规</button>
                  <button class="text-btn" @click="openExtend(row)">延长</button>
                  <button v-if="row.isPublished" class="text-btn" @click="openPeerReview(row)">
                    互评
                  </button>
                  <button class="text-btn danger" @click="askRemove(row)">删除</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else-if="loading" class="empty-state compact"><b>正在加载任务…</b></div>
      <div v-else class="empty-state compact">
        <span class="e-ico"><Icon name="check" /></span>
        <b>{{ loadError ? '任务列表未能加载' : '暂无任务' }}</b>
      </div>

      <footer v-if="tasks.length" class="card-foot">
        <span>第 {{ page }} / {{ pageCount }} 页 · 共 {{ total }} 项</span>
        <div class="pager">
          <select v-model.number="size" class="input page-size" aria-label="每页条数">
            <option :value="10">10 / 页</option>
            <option :value="20">20 / 页</option>
            <option :value="50">50 / 页</option>
          </select>
          <button class="btn btn-sm" :disabled="page <= 1" @click="go(-1)">上一页</button>
          <button class="btn btn-sm" :disabled="page >= pageCount" @click="go(1)">下一页</button>
        </div>
      </footer>
    </section>

    <!-- 新建 / 编辑 -->
    <Modal v-model:open="dialogOpen" :title="editingId ? '编辑任务' : '新建任务'" width="720px">
      <div class="form-grid">
        <label class="field span-2">
          <span>标题 *</span>
          <input v-model="form.title" class="input" maxlength="80" placeholder="请输入任务标题" />
        </label>
        <label class="field">
          <span>类型</span>
          <select v-model="form.taskType" class="input">
            <option v-for="type in TASK_TYPES" :key="type" :value="type">{{ type }}</option>
          </select>
        </label>
        <label class="field">
          <span>开始时间</span>
          <input v-model="form.startDate" class="input" type="datetime-local" />
        </label>
        <label class="field">
          <span>截止日期 *</span>
          <input v-model="form.dueDate" class="input" type="datetime-local" />
        </label>
        <label class="field span-2">
          <span>关联章节</span>
          <select v-model="form.chapterId" class="input">
            <option :value="null">未关联</option>
            <option v-for="chapter in chapters" :key="chapter.id" :value="chapter.id">
              {{ chapter.title || `章节 #${chapter.id}` }}
            </option>
          </select>
        </label>
        <label class="field span-2">
          <span>提交格式</span>
          <input
            v-model="form.submissionFormat"
            class="input"
            placeholder="允许的文件后缀，如 PDF,DOCX；含 TEXT 表示可在线作答；留空不限"
          />
        </label>
        <div class="field span-2">
          <label class="tasks-check">
            <input v-model="form.allowLate" type="checkbox" />
            允许逾期提交（关闭后过了截止时间即无法提交）
          </label>
        </div>
        <label class="field">
          <span>分数公布时间</span>
          <input v-model="form.scoreVisibleAt" class="input" type="datetime-local" />
        </label>
        <label class="field">
          <span>答案公布时间</span>
          <input v-model="form.answerVisibleAt" class="input" type="datetime-local" />
        </label>
        <p class="field span-2 tasks-hint">
          留空表示批改/判分后立即可见；设置后学生只能看到自己的作答。
        </p>
        <label class="field">
          <span>及格分</span>
          <input
            v-model="form.passScore"
            class="input"
            type="number"
            min="0"
            step="0.5"
            placeholder="留空不自动打回"
          />
        </label>
        <label class="field span-2">
          <span>描述</span>
          <textarea
            v-model="form.description"
            class="textarea"
            rows="3"
            placeholder="任务说明（可选）"
          ></textarea>
        </label>
        <div class="field span-2">
          <TaskQuestionPicker v-model="form.questionIds" :course-id="props.courseId" />
        </div>
      </div>
      <p v-if="formError" class="form-error">{{ formError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="dialogOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="saving" @click="save">
          {{ saving ? '保存中…' : editingId ? '保存' : '创建' }}
        </button>
      </template>
    </Modal>

    <!-- 延长截止 -->
    <Modal v-model:open="extendOpen" title="延长截止日期" width="460px">
      <div class="form-grid">
        <label class="field span-2">
          <span>新截止时间 *</span>
          <input v-model="extendForm.newDueDate" class="input" type="datetime-local" />
        </label>
        <label class="field span-2">
          <span>原因</span>
          <textarea
            v-model="extendForm.reason"
            class="textarea"
            rows="3"
            placeholder="延长截止的原因（可选）"
          ></textarea>
        </label>
      </div>
      <p v-if="extendError" class="form-error">{{ extendError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="extendOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="saving" @click="saveExtend">确定延长</button>
      </template>
    </Modal>

    <!-- 评分量规 -->
    <Modal v-model:open="rubricOpen" title="评分量规" width="560px">
      <div class="form-grid">
        <label class="field span-2">
          <span>分项（每行：名称 | 满分 | 说明）</span>
          <textarea
            v-model="rubricText"
            class="textarea"
            rows="6"
            placeholder="论点 | 40 | 观点明确、覆盖关键要点&#10;论证 | 60 | 逻辑完整、证据充分"
          ></textarea>
        </label>
        <p class="field span-2 tasks-hint">
          分项满分合计必须等于任务满分 {{ rubricTask?.maxScore ?? 100 }}；留空保存会清除量规。
        </p>
      </div>
      <p v-if="rubricError" class="form-error">{{ rubricError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="rubricOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="rubricBusy" @click="saveRubric">
          {{ rubricBusy ? '保存中…' : '保存量规' }}
        </button>
      </template>
    </Modal>

    <!-- 删除确认 -->
    <Modal v-model:open="unsubmittedOpen" title="未交名单" width="560px">
      <p v-if="unsubmittedTask" class="modal-hint">
        {{ unsubmittedTask.title }} · {{ unsubmittedRows.length }} 人未提交
      </p>
      <p v-if="unsubmittedError" class="form-error">{{ unsubmittedError }}</p>
      <p v-if="unsubmittedLoading" class="hint">加载中…</p>
      <div v-else-if="unsubmittedRows.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>账号</th>
              <th>姓名</th>
              <th>学号</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in unsubmittedRows" :key="row.studentId">
              <td>{{ row.username }}</td>
              <td>{{ row.fullName || '—' }}</td>
              <td>{{ row.studentNo || '—' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="hint">无未交学生</p>
      <template #footer>
        <button class="btn btn-ghost" @click="unsubmittedOpen = false">关闭</button>
        <button
          class="btn btn-primary"
          :disabled="reminding || unsubmittedLoading || !unsubmittedRows.length"
          @click="remindAllUnsubmitted"
        >
          {{ reminding ? '发送中…' : '一键催交' }}
        </button>
      </template>
    </Modal>

    <PeerReviewTeacherModal
      v-if="peerTask"
      v-model:open="peerOpen"
      :task-id="peerTask.id"
      :task-title="peerTask.title || '作业'"
    />

    <Modal v-model:open="confirm.open" title="删除任务" width="460px">
      <p class="modal-text">{{ confirmText }}</p>
      <p class="modal-hint">将一并移除该任务的附件、提交记录与学生成绩，且无法恢复。</p>
      <template #footer>
        <button class="btn btn-ghost" @click="confirm.open = false">取消</button>
        <button class="btn btn-danger" :disabled="confirm.busy" @click="runRemove">确定删除</button>
      </template>
    </Modal>
  </section>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import Modal from '../../../../design/components/Modal.vue'
import TaskQuestionPicker from './TaskQuestionPicker.vue'
import PeerReviewTeacherModal from './PeerReviewTeacherModal.vue'
import PeerReviewStudentPanel from './PeerReviewStudentPanel.vue'
import Icon from '../../../../design/components/Icon.vue'
import FilePicker from '../../../../design/components/FilePicker.vue'
import type { PickedFile } from '../../../../design/components/FilePicker.vue'
import { useUi } from '../../../../design/composables/ui'
import type { Role } from '../../../../app/navigation/nav'
import taskApi from '@/features/assessment/api/task'
import chapterApi from '@/features/course/api/chapter'
import submissionApi from '@/features/assessment/api/submission'
import assessmentStudentApi from '@/features/assessment/api/student'
import commonApi from '@/shared/api/common'
import { unwrap, pickList } from '@/shared/utils/response'
import { safeUrl } from '@/shared/utils/safeUrl'
import logger from '@/shared/utils/logger'

interface TaskRow {
  id: number
  title?: string
  taskType?: string
  description?: string
  dueDate?: string
  startDate?: string
  scoreVisibleAt?: string
  answerVisibleAt?: string
  passScore?: number | string | null
  chapterId?: number | null
  isPublished?: boolean
  [key: string]: unknown
}

const TASK_TYPES = ['视频', '测验', '作业', '文档', '讨论']

const props = withDefaults(defineProps<{ courseId: number; role?: Role }>(), { role: 'teacher' })
const { toast } = useUi()
const router = useRouter()

const isStudent = computed(() => props.role === 'student')

/* ==================== 学生作业（真实接口） ==================== */

type StudentStatus =
  'NOT_SUBMITTED' | 'OVERDUE' | 'SUBMITTED' | 'RESUBMITTED' | 'GRADED' | 'RETURNED'

const STUDENT_STATUS_LABEL: Record<StudentStatus, string> = {
  NOT_SUBMITTED: '待完成',
  OVERDUE: '逾期',
  SUBMITTED: '已提交待批改',
  RESUBMITTED: '重新提交待批改',
  GRADED: '已完成',
  RETURNED: '已退回待重交',
}

const STUDENT_STATUS_CHIP: Record<StudentStatus, string> = {
  NOT_SUBMITTED: 'chip-warn',
  OVERDUE: 'chip-danger',
  SUBMITTED: 'chip-info',
  RESUBMITTED: 'chip-info',
  GRADED: 'chip-ok',
  RETURNED: 'chip-danger',
}

/** 后端 Submission.status 的可识别值；未提交由前端合成 NOT_SUBMITTED。 */
const SUBMISSION_STATUSES: StudentStatus[] = ['SUBMITTED', 'RESUBMITTED', 'GRADED', 'RETURNED']

interface StudentSubmissionView {
  id: number
  status: string
  score: number | null
  maxScore: number | null
  feedback: string | null
  content: string | null
  fileUrls: string[]
  submittedAt: string | null
  /** 第几次提交（submissions.attempt_number）；用于剩余可提交次数判断 */
  attemptNumber: number | null
}

interface StudentAssignmentRow {
  taskId: number
  title: string
  taskType: string
  description: string
  requirements: string
  attachmentUrl: string
  dueDate: string
  maxScore: number | null
  /** 允许的最大提交次数；0 / null = 不限（与后端 SubmissionWriteComponent 同口径） */
  maxSubmissions: number | null
  /** 后端提交校验为 Boolean.TRUE.equals(isPublished)，null 不能按已发布处理 */
  isPublished: boolean
  status: StudentStatus
  statusLabel: string
  chip: string
  submission: StudentSubmissionView | null
}

/** 测验 / 视频 / 文档 / 讨论任务不在「课程作业」的文本 + 附件提交链路内 */
const NON_SUBMISSION_TASK_TYPES = new Set([
  'QUIZ',
  '测验',
  'VIDEO',
  '视频',
  'DOC',
  'DOCUMENT',
  'READING',
  '文档',
  'DISCUSSION',
  '讨论',
])

function isSubmissionTaskType(value: unknown): boolean {
  return !NON_SUBMISSION_TASK_TYPES.has(
    String(value ?? '')
      .trim()
      .toUpperCase(),
  )
}

const studentRows = ref<StudentAssignmentRow[]>([])
const studentLoading = ref(false)
const studentError = ref('')

const studentDetailOpen = ref(false)
const studentDetailLoading = ref(false)
const studentDetailError = ref('')
const submitBoxRef = ref<HTMLElement | null>(null)
const studentDetail = ref<StudentAssignmentRow | null>(null)
const studentDetailSubmission = ref<StudentSubmissionView | null>(null)
const studentForm = reactive({ content: '', fileUrls: [] as string[] })
const studentFormError = ref('')
const studentSubmitting = ref(false)
const studentUploading = ref(false)

/** 旧端 useStudentAssignments 同口径：fileUrls 可能是 JSON 数组串 / 逗号分隔 / 数组 */
function normalizeAttachmentUrls(value: unknown): string[] {
  if (Array.isArray(value))
    return value.filter((item): item is string => typeof item === 'string' && item.trim() !== '')
  if (typeof value !== 'string' || !value.trim()) return []
  const raw = value.trim()
  try {
    const parsed: unknown = JSON.parse(raw)
    if (Array.isArray(parsed))
      return parsed.filter((item): item is string => typeof item === 'string' && item.trim() !== '')
  } catch {
    // 历史数据为逗号分隔 URL，非 JSON
  }
  return raw
    .split(',')
    .map((url) => url.trim())
    .filter(Boolean)
}

function toStudentSubmission(raw: Record<string, unknown> | null): StudentSubmissionView | null {
  if (!raw) return null
  return {
    id: Number(raw.id),
    status: String(raw.status ?? '').toUpperCase(),
    score: raw.score == null ? null : Number(raw.score),
    maxScore: raw.maxScore == null ? null : Number(raw.maxScore),
    feedback: (raw.feedback as string | null) ?? null,
    content: (raw.content as string | null) ?? null,
    fileUrls: normalizeAttachmentUrls(raw.fileUrls),
    submittedAt: (raw.submittedAt as string | null) ?? null,
    attemptNumber: raw.attemptNumber == null ? null : Number(raw.attemptNumber),
  }
}

function latestSubmissionOf(
  rows: Record<string, unknown>[],
  taskId: number,
): Record<string, unknown> | null {
  const matched = rows.filter((row) => String(row.taskId ?? '') === String(taskId))
  if (!matched.length) return null
  return matched.reduce((latest, row) =>
    Number(row.attemptNumber ?? 0) >= Number(latest.attemptNumber ?? 0) ? row : latest,
  )
}

function isOverdue(dueDate: string): boolean {
  if (!dueDate) return false
  const time = new Date(dueDate.replace(' ', 'T')).getTime()
  return Number.isFinite(time) && time < Date.now()
}

function toStudentRow(
  task: Record<string, unknown>,
  submissionRaw: Record<string, unknown> | null,
): StudentAssignmentRow {
  const taskId = Number(task.id)
  const submission = toStudentSubmission(submissionRaw)
  const rawStatus = submission?.status || ''
  let status: StudentStatus = 'NOT_SUBMITTED'
  if (SUBMISSION_STATUSES.includes(rawStatus as StudentStatus)) {
    status = rawStatus as StudentStatus
  }
  const dueDate = String(task.dueDate ?? task.deadline ?? '')
  if (status === 'NOT_SUBMITTED' && isOverdue(dueDate)) status = 'OVERDUE'
  return {
    taskId,
    title: String(task.title ?? `作业 #${taskId}`),
    taskType: String(task.taskType ?? ''),
    description: String(task.description ?? ''),
    requirements: String(task.requirements ?? ''),
    attachmentUrl: String(task.attachmentUrl ?? ''),
    dueDate,
    maxScore: task.maxScore == null ? null : Number(task.maxScore),
    maxSubmissions: task.maxSubmissions == null ? null : Number(task.maxSubmissions),
    isPublished: task.isPublished === true,
    status,
    statusLabel: STUDENT_STATUS_LABEL[status],
    chip: STUDENT_STATUS_CHIP[status],
    submission,
  }
}

async function loadStudent() {
  if (!props.courseId) {
    studentRows.value = []
    return
  }
  studentLoading.value = true
  studentError.value = ''
  try {
    // 任务列表与我的提交分开取：旧端 CduAssignmentTab 同口径（task + submission 聚合出状态）
    const [taskRows, submissions] = await Promise.all([
      taskApi.getAllTasks({ courseId: props.courseId }),
      submissionApi.getAllMySubmissions(),
    ])
    const taskList = (Array.isArray(taskRows) ? taskRows : []) as Record<string, unknown>[]
    const submissionList = (Array.isArray(submissions) ? submissions : []) as Record<
      string,
      unknown
    >[]
    studentRows.value = taskList
      // 后端提交校验为 Boolean.TRUE.equals(isPublished)：null / 缺失都不算已发布。
      // 测验 / 视频 / 文档 / 讨论任务另走学习中心或考试入口，不出现在文本 + 附件提交表单里。
      .filter((task) => task.isPublished === true && isSubmissionTaskType(task.taskType))
      .map((task) => toStudentRow(task, latestSubmissionOf(submissionList, Number(task.id))))
      .sort((a, b) => {
        const rank = (row: StudentAssignmentRow) =>
          row.status === 'GRADED' || row.status === 'SUBMITTED' ? 1 : 0
        const byRank = rank(a) - rank(b)
        if (byRank !== 0) return byRank
        return String(a.dueDate).localeCompare(String(b.dueDate))
      })
  } catch (error) {
    logger.error('加载学生作业列表失败', error)
    studentRows.value = []
    studentError.value = '作业列表加载失败，请检查网络后重试'
  } finally {
    studentLoading.value = false
  }
}

function excerpt(value: string): string {
  const text = String(value || '')
    .replace(/\s+/g, ' ')
    .trim()
  return text.length > 60 ? `${text.slice(0, 60)}…` : text
}

function scoreText(row: StudentAssignmentRow): string {
  const score = row.submission?.score
  if (score == null) return '—'
  const max = row.submission?.maxScore ?? row.maxScore
  return max == null ? String(score) : `${score} / ${max}`
}

/** 附件链接安全化：实现已上提到 utils/safeUrl（F-3），口径一字未改——仅放行 http(s)，非法值返回空串 */

/** 已正式提交的次数：前端只拿到最新一次，用 attemptNumber 代表 */
function usedAttempts(detail: StudentAssignmentRow): number {
  return Number(detail.submission?.attemptNumber ?? 0) || 0
}

/** 是否已达任务配置的提交上限；maxSubmissions 为 0 / null 表示不限次数 */
function submissionLimitReached(detail: StudentAssignmentRow): boolean {
  const max = Number(detail.maxSubmissions ?? 0)
  return Number.isFinite(max) && max > 0 && usedAttempts(detail) >= max
}

/** 列表行是否可提交 / 重做（与详情同一口径） */
function canSubmitRow(row: StudentAssignmentRow): boolean {
  if (!row.isPublished || !isSubmissionTaskType(row.taskType)) return false
  return !submissionLimitReached(row)
}

/**
 * 详情是否允许提交 / 重做。
 * <p>后端 SubmissionWriteComponent 只按 maxSubmissions 限制次数（0=不限），不会因为
 * SUBMITTED / GRADED 状态拒绝；每次提交 attempt_number 递增并保留历次记录，逾期也只是
 * 按 late_penalty_per_day 扣分。原先这里只放行 NOT_SUBMITTED / OVERDUE / RETURNED，
 * 导致学生提交或批改后永久无法重做（与考试重考同类问题）。</p>
 */
const canSubmitDetail = computed(() => {
  const detail = studentDetail.value
  return detail ? canSubmitRow(detail) : false
})

/** 详情里是否已有提交：决定按钮写「提交作业」还是「重新提交作业」 */
const hasSubmittedDetail = computed(() => Boolean(studentDetail.value?.submission))

/** 提交次数提示：配置了上限报 x / max，不限次数时只报已提交数 */
const attemptHint = computed(() => {
  const detail = studentDetail.value
  if (!detail) return ''
  const used = usedAttempts(detail)
  const max = Number(detail.maxSubmissions ?? 0)
  if (max > 0) return `已提交 ${used} / ${max} 次`
  return used > 0 ? `已提交 ${used} 次，可继续重新提交` : ''
})

/** 不可提交时的原因说明 */
const submitBlockedHint = computed(() => {
  const detail = studentDetail.value
  if (detail && submissionLimitReached(detail)) {
    return `已达到最大提交次数（${detail.maxSubmissions} 次），无法再次提交。`
  }
  return '该作业当前不可再提交；如需补交请联系任课教师。'
})

async function fetchStudentDetail(taskId: number) {
  const response = await assessmentStudentApi.getAssignmentDetail(taskId)
  return unwrap<{ assignment?: Record<string, unknown>; submission?: Record<string, unknown> }>(
    response,
  )
}

/**
 * 作业详情与提交已迁移到独立全屏页（/assignment/:taskId）。
 * 用新标签页打开，列表页保留；保留函数名以兼容既有调用点。
 */
function openStudentDetail(row: StudentAssignmentRow) {
  const { href } = router.resolve(`/assignment/${row.taskId}`)
  window.open(href, '_blank', 'noopener,noreferrer')
}

interface AttachmentMeta {
  id: string
  name: string
  size: number
  status: 'uploading' | 'done' | 'error'
  url?: string
  message?: string
}

const studentAttachmentMeta = ref<AttachmentMeta[]>([])
const studentAttachmentItems = computed<PickedFile[]>(() =>
  studentAttachmentMeta.value.map((item) => ({
    id: item.id,
    name: item.name,
    size: item.size,
    status: item.status,
    message: item.message,
  })),
)

async function onStudentFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const files = input.files ? Array.from(input.files) : []
  input.value = ''
  if (!files.length) return
  studentUploading.value = true
  studentFormError.value = ''
  try {
    for (const file of files) {
      const meta: AttachmentMeta = {
        id: `${file.name}-${file.size}-${Date.now()}`,
        name: file.name,
        size: file.size,
        status: 'uploading',
      }
      studentAttachmentMeta.value.push(meta)
      try {
        const res = await commonApi.uploadFile(file)
        const data = unwrap<Record<string, string> | string>(res)
        const url = typeof data === 'string' ? data : String(data?.url || data?.fileUrl || '')
        if (url) {
          studentForm.fileUrls.push(url)
          meta.url = url
          meta.status = 'done'
        } else {
          meta.status = 'error'
          meta.message = '服务端未返回文件地址'
        }
      } catch (error) {
        meta.status = 'error'
        meta.message = '上传失败，可移除后重试'
        throw error
      }
    }
  } catch (error) {
    logger.error('附件上传失败', error)
    studentFormError.value = '附件上传失败，请重试（已上传的附件仍保留）'
  } finally {
    studentUploading.value = false
  }
}

function removeStudentAttachment(url: string) {
  studentForm.fileUrls = studentForm.fileUrls.filter((item) => item !== url)
  studentAttachmentMeta.value = studentAttachmentMeta.value.filter((item) => item.url !== url)
}

function removeStudentAttachmentItem(item: PickedFile) {
  const meta = studentAttachmentMeta.value.find((entry) => entry.id === item.id)
  studentAttachmentMeta.value = studentAttachmentMeta.value.filter((entry) => entry.id !== item.id)
  if (meta?.url) removeStudentAttachment(meta.url)
}

/** 提交成功后立刻用响应（或本地兜底）落定已提交态，不等待列表/详情刷新 */
function applySubmittedSubmission(
  taskId: number,
  response: unknown,
  fallback: { content: string; fileUrls: string[]; isResubmission: boolean },
) {
  const raw = unwrap<Record<string, unknown>>(response)
  const parsed = raw && typeof raw === 'object' && raw.id != null ? toStudentSubmission(raw) : null
  let submission: StudentSubmissionView
  if (parsed && SUBMISSION_STATUSES.includes(parsed.status as StudentStatus)) {
    submission = parsed
    if (!submission.content) submission.content = fallback.content
  } else {
    const status: StudentStatus = fallback.isResubmission ? 'RESUBMITTED' : 'SUBMITTED'
    submission = {
      id: parsed?.id ?? 0,
      status,
      score: null,
      maxScore: studentDetail.value?.maxScore ?? null,
      feedback: null,
      content: fallback.content,
      fileUrls: fallback.fileUrls,
      submittedAt: new Date().toISOString(),
      attemptNumber: (studentDetail.value?.submission?.attemptNumber ?? 0) + 1,
    }
  }
  const status = submission.status as StudentStatus
  const apply = (row: StudentAssignmentRow) => {
    row.status = status
    row.statusLabel = STUDENT_STATUS_LABEL[status]
    row.chip = STUDENT_STATUS_CHIP[status]
    row.submission = submission
  }
  if (studentDetail.value?.taskId === taskId) {
    apply(studentDetail.value)
    studentDetailSubmission.value = submission
    studentForm.content = ''
    studentForm.fileUrls = []
  }
  const row = studentRows.value.find((item) => item.taskId === taskId)
  if (row) apply(row)
}

async function refreshStudentAfterSubmit(taskId: number) {
  await loadStudent()
  const refreshed = studentRows.value.find((row) => row.taskId === taskId)
  if (refreshed && studentDetail.value?.taskId === taskId) {
    // 刷新不得把刚确认的提交态退回「待完成」（后端读取可能延迟）
    if (refreshed.status !== 'NOT_SUBMITTED' && refreshed.status !== 'OVERDUE') {
      studentDetail.value = { ...refreshed }
      studentDetailSubmission.value = refreshed.submission
      studentForm.content = ''
      studentForm.fileUrls = []
    }
  }
  try {
    const body = await fetchStudentDetail(taskId)
    if (body?.assignment && studentDetail.value?.taskId === taskId) {
      const merged = toStudentRow(body.assignment, body.submission ?? null)
      if (merged.status !== 'NOT_SUBMITTED' && merged.status !== 'OVERDUE') {
        Object.assign(studentDetail.value, merged)
        studentDetailSubmission.value = merged.submission
        studentForm.content = ''
        studentForm.fileUrls = []
      }
    }
  } catch (error) {
    logger.warn('提交后刷新作业详情失败', error)
  }
}

async function submitStudent() {
  const detail = studentDetail.value
  if (!detail || studentSubmitting.value) return
  const content = studentForm.content.trim()
  const fileUrls = [...studentForm.fileUrls]
  if (!content && !fileUrls.length) {
    studentFormError.value = '请填写作答内容或上传附件'
    return
  }
  const isResubmission = Boolean(studentDetailSubmission.value)
  studentSubmitting.value = true
  studentFormError.value = ''
  try {
    // 旧端 CduAssignmentTab 同口径：POST /submissions 白名单 DTO —— { taskId, content, fileUrls }
    const response = await submissionApi.submitTask(detail.taskId, {
      content,
      fileUrls,
    })
    toast(isResubmission ? '已重新提交，等待教师批改' : '提交成功，等待教师批改', 'ok')
    // 提交已成功：先按响应落定已提交态，后续刷新失败也不会留下可重复提交的表单
    applySubmittedSubmission(detail.taskId, response, { content, fileUrls, isResubmission })
    await refreshStudentAfterSubmit(detail.taskId)
  } catch (error) {
    logger.error('作业提交失败', error)
    // 失败保留表单与已上传附件，允许直接重试
    studentFormError.value = '提交失败，请稍后重试（已保留填写内容）'
  } finally {
    studentSubmitting.value = false
  }
}

/* ==================== 教师任务管理（行为不变） ==================== */

const tasks = ref<TaskRow[]>([])
const chapters = ref<{ id: number; title?: string }[]>([])
const loading = ref(false)
const loadError = ref('')
const page = ref(1)
const size = ref(10)

const dialogOpen = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formError = ref('')
const form = reactive({
  title: '',
  taskType: '作业',
  description: '',
  dueDate: '',
  startDate: '',
  chapterId: null as number | null,
  questionIds: [] as number[],
  allowLate: true,
  scoreVisibleAt: '',
  answerVisibleAt: '',
  passScore: '' as number | string | null,
  submissionFormat: '',
})

const extendOpen = ref(false)
const extendId = ref<number | null>(null)
const extendError = ref('')
const extendForm = reactive({ newDueDate: '', reason: '' })

const rubricOpen = ref(false)
const rubricId = ref<number | null>(null)
const rubricTask = ref<TaskRow | null>(null)
const rubricText = ref('')
const rubricBusy = ref(false)
const rubricError = ref('')

/* ---- 自评 / 互评（L0-05） ---- */
const peerOpen = ref(false)
const peerTask = ref<TaskRow | null>(null)

function openPeerReview(row: TaskRow) {
  peerTask.value = row
  peerOpen.value = true
}

const confirm = reactive({ open: false, row: null as TaskRow | null, busy: false })

/* ---- 未交名单 + 一键催交 ---- */
const unsubmittedOpen = ref(false)
const unsubmittedLoading = ref(false)
const unsubmittedError = ref('')
const unsubmittedTask = ref<TaskRow | null>(null)
const unsubmittedRows = ref<
  { studentId: number; username: string; fullName: string; studentNo: string }[]
>([])
const reminding = ref(false)

/** 打开某任务的未交名单（教师） */
async function openUnsubmitted(row: TaskRow) {
  unsubmittedTask.value = row
  unsubmittedRows.value = []
  unsubmittedError.value = ''
  unsubmittedOpen.value = true
  unsubmittedLoading.value = true
  try {
    const rows = unwrap<Record<string, unknown>[]>(await submissionApi.getUnsubmitted(row.id)) ?? []
    unsubmittedRows.value = rows as typeof unsubmittedRows.value
  } catch (error) {
    logger.error('加载未交名单失败', error)
    unsubmittedError.value = '未交名单加载失败，请稍后重试'
  } finally {
    unsubmittedLoading.value = false
  }
}

/** 一键催交：给名单里的学生批量发送系统通知 */
async function remindAllUnsubmitted() {
  const task = unsubmittedTask.value
  if (!task || reminding.value) return
  reminding.value = true
  unsubmittedError.value = ''
  try {
    const data =
      unwrap<Record<string, unknown>>(await submissionApi.remindUnsubmitted(task.id)) ?? {}
    const count = Number(data.count ?? unsubmittedRows.value.length)
    toast(
      count > 0 ? `已向 ${count} 名学生发送催交通知` : '没有需要催交的学生',
      count > 0 ? 'ok' : 'info',
    )
  } catch (error) {
    logger.error('发送催交通知失败', error)
    unsubmittedError.value = '催交通知发送失败，请稍后重试'
  } finally {
    reminding.value = false
  }
}

const total = computed(() => tasks.value.length)
const pageCount = computed(() => Math.max(1, Math.ceil(total.value / size.value)))
const pagedTasks = computed(() =>
  tasks.value.slice((page.value - 1) * size.value, page.value * size.value),
)
const confirmText = computed(() => `确定删除任务「${confirm.row?.title || ''}」？`)

function rowKey(row: { id?: number }, index: number): string {
  return String(row.id ?? index)
}

function chapterLabel(chapterId?: number | null): string {
  if (!chapterId) return '未关联'
  const chapter = chapters.value.find((item) => Number(item.id) === Number(chapterId))
  return chapter?.title ? chapter.title : `章节 #${chapterId}`
}

/** datetime-local 给的是 YYYY-MM-DDTHH:mm，后端契约要 YYYY-MM-DD HH:mm:ss */
function toBackendDate(value: string): string | null {
  if (!value) return null
  const normalized = value.replace('T', ' ')
  return normalized.length === 16 ? `${normalized}:00` : normalized
}

/** extend-deadline 走 LocalDateTime.parse，只收 ISO-8601（空格格式会被判 400） */
function toIsoDateTime(value: string): string | null {
  if (!value) return null
  return value.length === 16 ? `${value}:00` : value
}

function fmtDue(value?: string): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 16)
}

async function load() {
  if (!props.courseId) return
  loading.value = true
  loadError.value = ''
  try {
    const response = await taskApi.getAllTasks({ courseId: props.courseId })
    tasks.value = Array.isArray(response) ? (response as TaskRow[]) : []
    if (page.value > pageCount.value) page.value = 1
  } catch (error) {
    logger.error('加载任务列表失败', error)
    tasks.value = []
    loadError.value = '任务列表加载失败，请检查网络后重试'
  } finally {
    loading.value = false
  }
}

async function loadChapters() {
  if (!props.courseId) return
  try {
    const body = unwrap(await chapterApi.getChapters(props.courseId))
    const rows = pickList<{ id: number; title?: string }>(body)
    chapters.value = rows
  } catch (error) {
    logger.error('加载章节列表失败', error)
    chapters.value = []
  }
}

function go(step: number) {
  page.value = Math.min(pageCount.value, Math.max(1, page.value + step))
}

function resetForm() {
  form.title = ''
  form.taskType = '作业'
  form.description = ''
  form.dueDate = ''
  form.startDate = ''
  form.scoreVisibleAt = ''
  form.answerVisibleAt = ''
  form.passScore = ''
  form.chapterId = null
  form.questionIds = []
  form.allowLate = true
  form.submissionFormat = ''
  editingId.value = null
}

function openCreate() {
  formError.value = ''
  dialogMode.value = 'create'
  resetForm()
  dialogOpen.value = true
}

function openEdit(row: TaskRow) {
  formError.value = ''
  dialogMode.value = 'edit'
  editingId.value = row.id
  form.title = row.title || ''
  form.taskType = row.taskType || '作业'
  form.description = row.description || ''
  form.dueDate = (row.dueDate || '').slice(0, 16).replace(' ', 'T')
  form.startDate = (row.startDate || '').slice(0, 16).replace(' ', 'T')
  form.scoreVisibleAt = (row.scoreVisibleAt || '').slice(0, 16).replace(' ', 'T')
  form.answerVisibleAt = (row.answerVisibleAt || '').slice(0, 16).replace(' ', 'T')
  form.passScore = row.passScore ?? ''
  form.chapterId = row.chapterId || null
  form.questionIds = Array.isArray(row.questionIds) ? row.questionIds.map(Number) : []
  form.allowLate = row.allowLate !== false
  form.submissionFormat = String(row.submissionFormat ?? '')
  dialogOpen.value = true
}

async function save() {
  if (!form.title.trim()) {
    formError.value = '请填写任务标题'
    return
  }
  saving.value = true
  try {
    const payload = {
      courseId: props.courseId,
      title: form.title.trim(),
      taskType: form.taskType,
      description: form.description,
      dueDate: toBackendDate(form.dueDate),
      startDate: toBackendDate(form.startDate),
      scoreVisibleAt: toBackendDate(form.scoreVisibleAt),
      answerVisibleAt: toBackendDate(form.answerVisibleAt),
      passScore: form.passScore === '' || form.passScore === null ? null : Number(form.passScore),
      chapterId: form.chapterId || null,
      questionIds: [...form.questionIds],
      allowLate: form.allowLate,
      submissionFormat: form.submissionFormat.trim(),
    }
    if (dialogMode.value === 'create') {
      await taskApi.createTask(payload)
      toast('任务已创建', 'ok')
    } else {
      await taskApi.updateTask(editingId.value as number, payload)
      toast('任务已更新', 'ok')
    }
    dialogOpen.value = false
    await load()
  } catch (error) {
    formError.value = '保存失败，请稍后重试'
    logger.error('保存任务失败', error)
  } finally {
    saving.value = false
  }
}

async function togglePublish(row: TaskRow) {
  try {
    await taskApi.publishTask(row.id)
    toast(row.isPublished ? '已取消发布' : '已发布', 'ok')
    await load()
  } catch (error) {
    toast('切换发布状态失败', 'danger')
    logger.error('切换发布状态失败', error)
  }
}

function openExtend(row: TaskRow) {
  extendError.value = ''
  extendId.value = row.id
  extendForm.newDueDate = ''
  extendForm.reason = ''
  extendOpen.value = true
}

async function openRubric(row: TaskRow) {
  rubricError.value = ''
  rubricId.value = row.id
  rubricTask.value = row
  rubricText.value = ''
  rubricOpen.value = true
  try {
    const rows = unwrap<Array<Record<string, unknown>>>(await taskApi.getTaskRubric(row.id))
    rubricText.value = (Array.isArray(rows) ? rows : [])
      .map((item) =>
        [String(item.name ?? ''), Number(item.maxScore ?? 0), String(item.description ?? '')]
          .join(' | ')
          .trim(),
      )
      .join('\n')
  } catch {
    rubricError.value = '量规读取失败，可重新填写后保存'
  }
}

function parseRubricRows(): Array<{ name: string; maxScore: number; description: string }> | null {
  const lines = rubricText.value
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean)
  const rows: Array<{ name: string; maxScore: number; description: string }> = []
  for (const [index, line] of lines.entries()) {
    const parts = line.split('|').map((part) => part.trim())
    const name = parts[0] || ''
    const maxScore = Number(parts[1])
    if (!name) {
      rubricError.value = `第 ${index + 1} 行缺少分项名称`
      return null
    }
    if (!Number.isFinite(maxScore) || maxScore <= 0) {
      rubricError.value = `第 ${index + 1} 行满分必须是大于 0 的数字`
      return null
    }
    rows.push({ name, maxScore, description: parts.slice(2).join(' | ') })
  }
  return rows
}

async function saveRubric() {
  const rows = parseRubricRows()
  if (rows == null) return
  const taskMax = Number(rubricTask.value?.maxScore ?? 100)
  const total = rows.reduce((sum, row) => sum + row.maxScore, 0)
  if (rows.length > 0 && Math.abs(total - taskMax) > 0.001) {
    rubricError.value = `分项合计 ${total} 必须等于任务满分 ${taskMax}`
    return
  }
  rubricBusy.value = true
  rubricError.value = ''
  try {
    await taskApi.saveTaskRubric(
      rubricId.value as number,
      rows.map((row, index) => ({
        ...row,
        sortOrder: index,
      })),
    )
    toast(rows.length ? '评分量规已保存' : '评分量规已清除', 'ok')
    rubricOpen.value = false
  } catch (error) {
    rubricError.value = error instanceof Error ? error.message : '保存失败，请重试'
  } finally {
    rubricBusy.value = false
  }
}

async function saveExtend() {
  if (!extendForm.newDueDate) {
    extendError.value = '请选择新的截止日期'
    return
  }
  saving.value = true
  try {
    await taskApi.extendDeadline(extendId.value as number, {
      newDueDate: toIsoDateTime(extendForm.newDueDate) as string,
      reason: extendForm.reason,
    })
    toast('截止日期已延长', 'ok')
    extendOpen.value = false
    await load()
  } catch (error) {
    extendError.value = '延长失败，请稍后重试'
    logger.error('延长截止失败', error)
  } finally {
    saving.value = false
  }
}

function askRemove(row: TaskRow) {
  confirm.row = row
  confirm.open = true
}

async function runRemove() {
  if (!confirm.row) return
  confirm.busy = true
  try {
    await taskApi.deleteTask(confirm.row.id)
    toast('已删除', 'ok')
    confirm.open = false
    confirm.row = null
    await load()
  } catch (error) {
    toast('删除失败', 'danger')
    logger.error('删除任务失败', error)
  } finally {
    confirm.busy = false
  }
}

watch(
  [() => props.courseId, isStudent],
  () => {
    page.value = 1
    if (isStudent.value) {
      void loadStudent()
    } else {
      void load()
      void loadChapters()
    }
  },
  { immediate: true },
)
</script>

<style scoped>
.tasks {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
/* 「操作」表头由全局 th.th-actions 居中，单元格也要居中才能对齐 */
.td-actions {
  text-align: center;
}
.t-title {
  display: block;
  max-width: 320px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 550;
}
.t-sub {
  margin: 3px 0 0;
  max-width: 360px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12px;
  color: var(--ink-3);
}
.page-size {
  height: 30px;
  width: auto;
  font-size: 12px;
}
.detail-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  margin: 0 0 10px;
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-3);
}
.callout.danger {
  border-left-color: var(--danger);
}
.callout.danger > span {
  color: var(--danger);
}
.detail-body {
  margin: 6px 0;
  font-size: 12px;
  line-height: 1.8;
  color: var(--ink-2);
}
.detail-label {
  font-weight: 600;
  color: var(--ink-2);
}
.detail-hint {
  color: var(--ink-3);
}
.detail-link {
  margin-right: 10px;
  color: var(--accent);
  text-decoration: underline;
  text-underline-offset: 2px;
}
.submission-box {
  margin: 12px 0;
  padding: 10px 12px;
  border: 1px dashed var(--line-strong);
  border-radius: var(--r-card);
  background: var(--surface-2);
}
.submit-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 14px;
}
.tasks-check {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--ink-2);
  cursor: pointer;
}

.tasks-hint {
  margin: 0;
  color: var(--ink-3);
  font-size: 12px;
}
</style>
