<template>
  <section class="gt">
    <header class="course-tab-bar">
      <h2>
        分组任务
        <span v-if="isTeacher" class="chip chip-mute">{{ tasks.length }}</span>
      </h2>
      <div v-if="isTeacher" class="course-tab-actions">
        <button class="btn btn-primary btn-sm" :disabled="loading" @click="startCreate">
          新建任务
        </button>
      </div>
    </header>

    <div v-if="loadError" class="callout danger" role="alert">
      <span>分组任务</span>
      <p>{{ loadError }}</p>
      <button class="btn btn-sm" @click="load">重试</button>
    </div>

    <div v-if="loading" class="empty-state compact"><b>正在加载分组任务…</b></div>

    <template v-else-if="isTeacher">
      <form v-if="composeOpen" class="card gt-form" @submit.prevent="saveTask">
        <input v-model="form.title" class="input" maxlength="200" placeholder="任务标题 *" />
        <textarea
          v-model="form.description"
          class="input gt-textarea"
          rows="3"
          maxlength="20000"
          placeholder="任务说明：小组要完成什么、交付什么"
        />
        <div class="gt-form-row">
          <label class="field">
            <span>截止时间</span>
            <input v-model="form.dueAt" class="input" type="datetime-local" />
          </label>
          <label class="field">
            <span>满分</span>
            <input v-model="form.maxScore" class="input" type="number" min="0.01" step="0.5" />
          </label>
        </div>
        <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
        <div class="gt-actions">
          <button type="button" class="btn btn-ghost btn-sm" @click="composeOpen = false">
            取消
          </button>
          <button class="btn btn-primary btn-sm" :disabled="saving || !form.title.trim()">
            {{ saving ? '保存中…' : '保存' }}
          </button>
        </div>
      </form>

      <div v-if="!tasks.length" class="empty-state compact">
        <b>还没有分组任务</b>
        <p>新建任务并发布后，各小组可以按组提交一份成果。</p>
      </div>

      <article v-for="task in tasks" :key="task.id" class="card gt-card">
        <header class="gt-head">
          <div class="gt-title">
            <span class="gt-status" :class="`s-${task.status.toLowerCase()}`">
              {{ taskLabel(task.status) }}
            </span>
            <b>{{ task.title }}</b>
          </div>
          <div class="gt-actions">
            <template v-if="task.status === 'DRAFT'">
              <button class="text-btn" @click="editTask(task)">编辑</button>
              <button class="text-btn" @click="publish(task)">发布</button>
              <button class="text-btn danger" @click="remove(task)">删除</button>
            </template>
            <template v-else>
              <button class="text-btn" @click="toggleBoard(task)">
                {{ expandedId === task.id ? '收起' : '看板' }}
              </button>
              <button v-if="task.status === 'PUBLISHED'" class="text-btn" @click="close(task)">
                结束
              </button>
            </template>
          </div>
        </header>
        <p v-if="task.description" class="gt-desc">{{ task.description }}</p>
        <div class="gt-meta">
          <span>{{ task.dueAt ? formatDateTime(task.dueAt) : '不设截止' }}</span>
          <span>满分 {{ task.maxScore }}</span>
          <span>{{ task.submittedCount }}/{{ task.groupCount }} 组已交</span>
          <span>{{ task.gradedCount }} 组已评</span>
        </div>

        <div v-if="expandedId === task.id" class="gt-board">
          <p v-if="boardError" class="form-error" role="alert">{{ boardError }}</p>
          <p v-else-if="boardLoading" class="muted">正在加载分组…</p>
          <p v-else-if="!board?.groups.length" class="muted">
            本课程还没有分组，先在「分组」页签建组。
          </p>
          <div v-for="row in board?.groups || []" :key="row.groupId" class="gt-row">
            <div class="gt-row-head">
              <b>{{ row.groupName }}</b>
              <span class="muted">{{ row.memberCount }} 人</span>
              <span class="gt-status" :class="`s-${row.status?.toLowerCase() || 'pending'}`">
                {{ subLabel(row.status) }}
              </span>
              <span v-if="row.score != null" class="gt-score">得分 {{ row.score }}</span>
            </div>
            <p v-if="row.content" class="gt-content">{{ row.content }}</p>
            <p v-else class="muted">暂无提交内容</p>
            <div v-if="row.submissionId && row.status !== 'DRAFT'" class="gt-grade">
              <input
                v-model="gradeDrafts[row.submissionId].score"
                class="input"
                type="number"
                min="0"
                step="0.5"
                placeholder="得分"
              />
              <input
                v-model="gradeDrafts[row.submissionId].feedback"
                class="input"
                maxlength="5000"
                placeholder="评语（可选）"
              />
              <button class="btn btn-sm" @click="saveGrade(row)">保存评分</button>
            </div>
          </div>
        </div>
      </article>
    </template>

    <template v-else>
      <div v-if="!studentTasks.length" class="empty-state compact">
        <b>还没有分组任务</b>
        <p>教师发布后，这里会出现任务和你们小组的提交状态。</p>
      </div>

      <article v-for="task in studentTasks" :key="task.id" class="card gt-card">
        <header class="gt-head">
          <div class="gt-title">
            <span
              class="gt-status"
              :class="`s-${task.submissionStatus?.toLowerCase() || 'pending'}`"
            >
              {{ subLabel(task.submissionStatus) }}
            </span>
            <b>{{ task.title }}</b>
          </div>
          <span v-if="task.groupName" class="chip chip-mute">{{ task.groupName }}</span>
        </header>
        <p v-if="task.description" class="gt-desc">{{ task.description }}</p>
        <div class="gt-meta">
          <span>{{ task.dueAt ? formatDateTime(task.dueAt) : '不设截止' }}</span>
          <span>满分 {{ task.maxScore }}</span>
          <span v-if="task.groupName">{{ task.memberCount }} 人小组</span>
        </div>
        <template v-if="task.groupId">
          <textarea
            v-model="drafts[task.id]"
            class="input gt-textarea"
            rows="5"
            maxlength="50000"
            :disabled="!task.canEdit"
            placeholder="写下小组的结论、分工或成果说明"
          />
          <div v-if="task.submissionStatus === 'GRADED'" class="gt-score">
            得分 {{ task.score }}
            <span v-if="task.feedback">· {{ task.feedback }}</span>
          </div>
          <div v-if="task.canEdit" class="gt-actions">
            <button
              class="btn btn-ghost btn-sm"
              :disabled="busyId === task.id"
              @click="saveDraft(task)"
            >
              {{ busyId === task.id ? '保存中…' : '保存草稿' }}
            </button>
            <button
              class="btn btn-primary btn-sm"
              :disabled="busyId === task.id || !drafts[task.id]?.trim()"
              @click="submit(task)"
            >
              提交
            </button>
          </div>
        </template>
        <p v-else class="warn-text">你还没有分组，无法提交分组任务，请联系教师。</p>
      </article>
    </template>
  </section>
  <CapabilityPanel
    title="小组作业与互评"
    :course-id="props.courseId"
    :action-ids="['task-group-mode', 'task-group-grade', 'peer-weights', 'group-attachment']"
  />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useUi } from '../../../../design/composables/ui'
import { formatDateTime } from '@/shared/utils/datetime'
import { unwrap } from '@/shared/utils/response'
import {
  closeGroupTask,
  createGroupTask,
  deleteGroupTask,
  getGroupTaskBoard,
  getManageGroupTasks,
  getStudentGroupTasks,
  gradeGroupTaskSubmission,
  publishGroupTask,
  saveGroupTaskDraft,
  submitGroupTask,
  updateGroupTask,
  type GroupTask,
  type GroupTaskBoard,
  type GroupTaskGroupRow,
  type StudentGroupTask,
} from '@/features/assessment/api/groupTask'

const props = defineProps<{ courseId: number | string; role: string }>()
const isTeacher = computed(() => props.role === 'teacher')
const ui = useUi()

const loading = ref(false)
const loadError = ref('')
const tasks = ref<GroupTask[]>([])
const studentTasks = ref<StudentGroupTask[]>([])
const drafts = reactive<Record<number, string>>({})
const busyId = ref<number | null>(null)

const composeOpen = ref(false)
const saving = ref(false)
const formError = ref('')
const editingId = ref<number | null>(null)
const form = reactive({ title: '', description: '', dueAt: '', maxScore: 100 })

const expandedId = ref<number | null>(null)
const boardLoading = ref(false)
const boardError = ref('')
const board = ref<GroupTaskBoard | null>(null)
const gradeDrafts = reactive<Record<number, { score: number | string; feedback: string }>>({})

function taskLabel(status: string) {
  return { DRAFT: '草稿', PUBLISHED: '进行中', CLOSED: '已结束' }[status] || status
}

function subLabel(status?: string | null) {
  if (!status) return '未提交'
  return { DRAFT: '草稿', SUBMITTED: '已提交', GRADED: '已评分' }[status] || status
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    if (isTeacher.value) {
      tasks.value = unwrap(await getManageGroupTasks(props.courseId)) as GroupTask[]
    } else {
      studentTasks.value = unwrap(await getStudentGroupTasks(props.courseId)) as StudentGroupTask[]
      for (const task of studentTasks.value) {
        drafts[task.id] = task.content || ''
      }
    }
  } catch (error) {
    loadError.value = error instanceof Error ? error.message : '分组任务加载失败'
  } finally {
    loading.value = false
  }
}

function startCreate() {
  editingId.value = null
  Object.assign(form, { title: '', description: '', dueAt: '', maxScore: 100 })
  formError.value = ''
  composeOpen.value = true
}

function editTask(task: GroupTask) {
  editingId.value = task.id
  Object.assign(form, {
    title: task.title,
    description: task.description || '',
    dueAt: task.dueAt ? task.dueAt.slice(0, 16) : '',
    maxScore: task.maxScore,
  })
  formError.value = ''
  composeOpen.value = true
}

async function saveTask() {
  const title = form.title.trim()
  if (!title) {
    formError.value = '任务标题不能为空'
    return
  }
  const payload = {
    title,
    description: form.description.trim() || null,
    dueAt: form.dueAt || null,
    maxScore: Number(form.maxScore),
  }
  saving.value = true
  formError.value = ''
  try {
    if (editingId.value) {
      await updateGroupTask(props.courseId, editingId.value, payload)
      ui.toast('分组任务已更新')
    } else {
      await createGroupTask(props.courseId, payload)
      ui.toast('分组任务已创建')
    }
    composeOpen.value = false
    await load()
  } catch (error) {
    formError.value = error instanceof Error ? error.message : '保存失败'
  } finally {
    saving.value = false
  }
}

async function publish(task: GroupTask) {
  try {
    await publishGroupTask(props.courseId, task.id)
    ui.toast('分组任务已发布')
    await load()
  } catch (error) {
    ui.toast(error instanceof Error ? error.message : '发布失败', 'danger')
  }
}

async function close(task: GroupTask) {
  try {
    await closeGroupTask(props.courseId, task.id)
    ui.toast('分组任务已结束')
    await load()
  } catch (error) {
    ui.toast(error instanceof Error ? error.message : '结束失败', 'danger')
  }
}

async function remove(task: GroupTask) {
  if (!window.confirm(`删除「${task.title}」？已有提交的任务不能删除。`)) return
  try {
    await deleteGroupTask(props.courseId, task.id)
    ui.toast('分组任务已删除')
    await load()
  } catch (error) {
    ui.toast(error instanceof Error ? error.message : '删除失败', 'danger')
  }
}

async function toggleBoard(task: GroupTask) {
  if (expandedId.value === task.id) {
    expandedId.value = null
    return
  }
  expandedId.value = task.id
  board.value = null
  boardError.value = ''
  boardLoading.value = true
  try {
    board.value = unwrap(await getGroupTaskBoard(props.courseId, task.id)) as GroupTaskBoard
    for (const row of board.value.groups) {
      if (row.submissionId) {
        gradeDrafts[row.submissionId] = {
          score: row.score ?? '',
          feedback: row.feedback || '',
        }
      }
    }
  } catch (error) {
    boardError.value = error instanceof Error ? error.message : '看板加载失败'
  } finally {
    boardLoading.value = false
  }
}

async function saveGrade(row: GroupTaskGroupRow) {
  if (!row.submissionId || !board.value) return
  const draft = gradeDrafts[row.submissionId]
  const score = Number(draft?.score)
  if (!Number.isFinite(score) || score < 0) {
    ui.toast('请输入有效得分', 'warn')
    return
  }
  try {
    await gradeGroupTaskSubmission(
      props.courseId,
      board.value.task.id,
      row.submissionId,
      score,
      draft.feedback.trim(),
    )
    ui.toast('评分已保存')
    if (board.value) {
      const task = board.value.task
      expandedId.value = null
      await toggleBoard(task)
    }
    await load()
  } catch (error) {
    ui.toast(error instanceof Error ? error.message : '评分失败', 'danger')
  }
}

async function saveDraft(task: StudentGroupTask) {
  busyId.value = task.id
  try {
    const next = unwrap(
      await saveGroupTaskDraft(props.courseId, task.id, drafts[task.id] || ''),
    ) as StudentGroupTask
    Object.assign(task, next)
    ui.toast('草稿已保存')
  } catch (error) {
    ui.toast(error instanceof Error ? error.message : '草稿保存失败', 'danger')
  } finally {
    busyId.value = null
  }
}

async function submit(task: StudentGroupTask) {
  const content = drafts[task.id]?.trim()
  if (!content) {
    ui.toast('提交内容不能为空', 'warn')
    return
  }
  busyId.value = task.id
  try {
    const next = unwrap(await submitGroupTask(props.courseId, task.id, content)) as StudentGroupTask
    Object.assign(task, next)
    ui.toast('分组任务已提交')
    await load()
  } catch (error) {
    ui.toast(error instanceof Error ? error.message : '提交失败', 'danger')
  } finally {
    busyId.value = null
  }
}

onMounted(load)
watch(() => props.courseId, load)
</script>

<style scoped>
.gt {
  display: grid;
  gap: 14px;
}
.gt-form,
.gt-card {
  display: grid;
  gap: 10px;
  padding: 16px;
}
.gt-form-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}
.gt-textarea {
  min-height: 80px;
  resize: vertical;
}
.gt-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
.gt-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.gt-title {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.gt-title b {
  font-size: 15px;
}
.gt-status {
  padding: 2px 8px;
  border-radius: var(--r-chip);
  background: var(--surface-2);
  color: var(--ink-3);
  font-size: 11px;
}
.gt-status.s-published,
.gt-status.s-submitted {
  background: var(--accent-soft);
  color: var(--accent);
}
.gt-status.s-graded {
  background: var(--accent-2-soft);
  color: var(--accent-2-strong);
}
.gt-desc {
  margin: 0;
  color: var(--ink-3);
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
}
.gt-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 16px;
  color: var(--ink-3);
  font-size: 12px;
}
.gt-board {
  display: grid;
  gap: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
}
.gt-row {
  display: grid;
  gap: 6px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
}
.gt-row-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.gt-row-head b {
  font-size: 13px;
}
.gt-content {
  margin: 0;
  max-height: 160px;
  overflow: auto;
  white-space: pre-wrap;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.6;
}
.gt-grade {
  display: grid;
  grid-template-columns: 90px 1fr auto;
  gap: 8px;
}
.gt-score {
  color: var(--accent-2-strong);
  font-size: 12px;
  font-weight: 600;
}
.warn-text {
  color: var(--accent-2-strong);
  font-size: 12px;
}
@media (max-width: 720px) {
  .gt-form-row,
  .gt-grade {
    grid-template-columns: 1fr;
  }
}
</style>
