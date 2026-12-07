<template>
  <section class="groups-tab">
    <header class="course-tab-bar">
      <div>
        <h2>
          分组
          <span class="chip chip-mute">{{ groups.length }} 组</span>
          <span v-if="role === 'teacher' && board.ungroupedCount" class="chip chip-warn">
            未分组 {{ board.ungroupedCount }} 人
          </span>
        </h2>
      </div>
      <div v-if="role === 'teacher'" class="course-tab-actions">
        <button class="btn btn-ghost btn-sm" :disabled="loading" @click="autoOpen = true">
          一键分组
        </button>
        <button class="btn btn-primary btn-sm" :disabled="loading" @click="openCreate">
          新建分组
        </button>
        <button class="icon-btn" :disabled="loading" title="刷新" aria-label="刷新" @click="load">
          <Icon name="refresh" />
        </button>
      </div>
    </header>

    <div v-if="loadError" class="callout danger" role="alert">
      <span>分组</span>
      <p>{{ loadError }}</p>
      <button class="btn btn-sm" :disabled="loading" @click="load">重试</button>
    </div>

    <div v-if="loading" class="empty-state compact"><b>正在加载分组…</b></div>

    <div v-else-if="role === 'student'" class="student-group-wrap">
      <article v-if="myGroup" class="card group-card student-group">
        <header class="group-head">
          <div>
            <b>{{ myGroup.name }}</b>
            <p class="muted">我在这个小组</p>
          </div>
          <span class="chip chip-mute">{{ myGroup.memberCount }} 人</span>
        </header>
        <div class="group-members">
          <span v-for="member in myGroup.members" :key="member.studentId" class="member-chip">
            {{ member.name }}
          </span>
        </div>
      </article>
      <div v-else class="empty-state compact">
        <b>尚未分组</b>
        <p>教师完成分组后，这里会显示你的小组和成员。</p>
      </div>
    </div>

    <div v-else-if="!groups.length" class="empty-state compact">
      <b>本课程还没有分组</b>
      <p>新建分组，或按组数一键把未分组学生随机分配。</p>
    </div>

    <div v-else class="group-grid">
      <article v-for="group in groups" :key="group.id" class="card group-card">
        <header class="group-head">
          <div>
            <b>{{ group.name }}</b>
            <p class="muted">{{ group.memberCount }} 人</p>
          </div>
          <span class="chip chip-mute">#{{ group.sortOrder }}</span>
        </header>
        <div v-if="group.members.length" class="group-members">
          <span v-for="member in group.members" :key="member.studentId" class="member-chip">
            {{ member.name }}
            <small v-if="member.studentNo">{{ member.studentNo }}</small>
          </span>
        </div>
        <p v-else class="muted group-empty">暂无成员</p>
        <footer class="group-actions">
          <button class="text-btn" @click="openMembers(group)">管理成员</button>
          <button class="text-btn" @click="openRename(group)">重命名</button>
          <button class="text-btn danger" @click="openDelete(group)">删除</button>
        </footer>
      </article>
    </div>

    <Modal
      v-model:open="editorOpen"
      :title="editingGroup ? '重命名分组' : '新建分组'"
      width="460px"
      :close-on-backdrop="false"
    >
      <label class="field">
        <span>分组名称 *</span>
        <input
          v-model="groupName"
          class="input"
          maxlength="80"
          placeholder="如 第1组"
          @keyup.enter="saveGroup"
        />
      </label>
      <p v-if="editorError" class="form-error" role="alert">{{ editorError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="editorSaving" @click="editorOpen = false">
          取消
        </button>
        <button
          class="btn btn-primary"
          :disabled="editorSaving || !groupName.trim()"
          @click="saveGroup"
        >
          {{ editorSaving ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <Modal
      v-model:open="membersOpen"
      :title="`管理成员 · ${memberTarget?.name || ''}`"
      width="640px"
      :close-on-backdrop="false"
    >
      <div class="member-picker-head">
        <input
          v-model="memberKeyword"
          class="input search-input"
          type="search"
          placeholder="搜索姓名 / 学号"
          aria-label="搜索学生"
        />
        <span class="muted">已选 {{ selectedIds.length }} 人</span>
      </div>
      <div v-if="filteredCandidates.length" class="candidate-list">
        <label
          v-for="candidate in filteredCandidates"
          :key="candidate.studentId"
          class="candidate-row"
          :class="{ 'is-checked': selectedIds.includes(candidate.studentId) }"
        >
          <input
            type="checkbox"
            :checked="selectedIds.includes(candidate.studentId)"
            @change="toggleMember(candidate.studentId)"
          />
          <span class="candidate-name">{{ candidate.name }}</span>
          <small>{{ candidate.studentNo || candidate.username }}</small>
          <span
            v-if="candidate.groupId && candidate.groupId !== memberTarget?.id"
            class="chip chip-mute"
          >
            已在 {{ groupNameOf(candidate.groupId) }}
          </span>
        </label>
      </div>
      <div v-else class="empty-state compact">
        <b>{{ memberKeyword.trim() ? '没有匹配的学生' : '课程暂无在读学生' }}</b>
      </div>
      <p v-if="membersError" class="form-error" role="alert">{{ membersError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="membersSaving" @click="membersOpen = false">
          取消
        </button>
        <button class="btn btn-primary" :disabled="membersSaving" @click="saveMembers">
          {{ membersSaving ? '保存中…' : '保存成员' }}
        </button>
      </template>
    </Modal>

    <Modal v-model:open="autoOpen" title="一键随机分组" width="480px" :close-on-backdrop="false">
      <p class="modal-text">
        把尚未分组的学生随机分配到小组；已有分组和已分好的学生不会变动，组数不足时会自动补建。
      </p>
      <label class="field">
        <span>分组数量 *</span>
        <input v-model.number="autoCount" class="input" type="number" min="1" max="50" />
      </label>
      <p v-if="autoError" class="form-error" role="alert">{{ autoError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="autoSaving" @click="autoOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="autoSaving" @click="runAutoAssign">
          {{ autoSaving ? '分组中…' : '开始分组' }}
        </button>
      </template>
    </Modal>

    <Modal v-model:open="deleteOpen" title="删除分组" width="440px" :close-on-backdrop="false">
      <p class="modal-text">
        删除「{{ deleteTarget?.name }}」后，组内学生变为未分组；不会影响学生选课。
      </p>
      <p v-if="deleteError" class="form-error" role="alert">{{ deleteError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="deleteSaving" @click="deleteOpen = false">
          取消
        </button>
        <button class="btn btn-danger" :disabled="deleteSaving" @click="confirmDelete">
          {{ deleteSaving ? '删除中…' : '确认删除' }}
        </button>
      </template>
    </Modal>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import Modal from '../../../components/Modal.vue'
import Icon from '../../../components/Icon.vue'
import { useUi } from '../../../composables/ui'
import { unwrap } from '@/utils/response'
import {
  autoAssignGroups,
  createGroup,
  deleteGroup,
  getGroupBoard,
  getMyGroup,
  renameGroup,
  setGroupMembers,
  type CourseGroup,
  type GroupBoard,
} from '@/api/courseGroup'

const props = defineProps<{ courseId: number | string; role: string }>()

const ui = useUi()
const loading = ref(false)
const loadError = ref('')
const board = ref<GroupBoard>({ groups: [], candidates: [], ungroupedCount: 0 })
const myGroup = ref<CourseGroup | null>(null)

const groups = computed(() => board.value.groups)

const editorOpen = ref(false)
const editorSaving = ref(false)
const editorError = ref('')
const groupName = ref('')
const editingGroup = ref<CourseGroup | null>(null)

const membersOpen = ref(false)
const membersSaving = ref(false)
const membersError = ref('')
const memberTarget = ref<CourseGroup | null>(null)
const memberKeyword = ref('')
const selectedIds = ref<number[]>([])

const autoOpen = ref(false)
const autoSaving = ref(false)
const autoError = ref('')
const autoCount = ref(4)

const deleteOpen = ref(false)
const deleteSaving = ref(false)
const deleteError = ref('')
const deleteTarget = ref<CourseGroup | null>(null)

const filteredCandidates = computed(() => {
  const keyword = memberKeyword.value.trim().toLowerCase()
  const rows = board.value.candidates || []
  if (!keyword) return rows
  return rows.filter(
    (row) =>
      row.name?.toLowerCase().includes(keyword) ||
      row.studentNo?.toLowerCase().includes(keyword) ||
      row.username?.toLowerCase().includes(keyword),
  )
})

function groupNameOf(groupId?: number | null) {
  return groups.value.find((group) => group.id === groupId)?.name || '其他组'
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    if (props.role === 'student') {
      const body = unwrap(await getMyGroup(props.courseId)) as CourseGroup | null
      myGroup.value = body || null
      board.value = { groups: body ? [body] : [], candidates: [], ungroupedCount: 0 }
    } else {
      board.value = unwrap(await getGroupBoard(props.courseId)) as GroupBoard
      myGroup.value = null
    }
  } catch (error) {
    loadError.value = error instanceof Error ? error.message : '分组加载失败'
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingGroup.value = null
  groupName.value = ''
  editorError.value = ''
  editorOpen.value = true
}

function openRename(group: CourseGroup) {
  editingGroup.value = group
  groupName.value = group.name
  editorError.value = ''
  editorOpen.value = true
}

async function saveGroup() {
  const name = groupName.value.trim()
  if (!name) {
    editorError.value = '分组名称不能为空'
    return
  }
  editorSaving.value = true
  editorError.value = ''
  try {
    if (editingGroup.value) {
      await renameGroup(props.courseId, editingGroup.value.id, name)
      ui.toast('分组已重命名')
    } else {
      await createGroup(props.courseId, name)
      ui.toast('分组已创建')
    }
    editorOpen.value = false
    await load()
  } catch (error) {
    editorError.value = error instanceof Error ? error.message : '保存失败'
  } finally {
    editorSaving.value = false
  }
}

function openMembers(group: CourseGroup) {
  memberTarget.value = group
  memberKeyword.value = ''
  selectedIds.value = group.members.map((member) => member.studentId)
  membersError.value = ''
  membersOpen.value = true
}

function toggleMember(studentId: number) {
  if (selectedIds.value.includes(studentId)) {
    selectedIds.value = selectedIds.value.filter((id) => id !== studentId)
  } else {
    selectedIds.value = [...selectedIds.value, studentId]
  }
}

async function saveMembers() {
  if (!memberTarget.value) return
  membersSaving.value = true
  membersError.value = ''
  try {
    await setGroupMembers(props.courseId, memberTarget.value.id, selectedIds.value)
    ui.toast('成员已保存')
    membersOpen.value = false
    await load()
  } catch (error) {
    membersError.value = error instanceof Error ? error.message : '保存成员失败'
  } finally {
    membersSaving.value = false
  }
}

async function runAutoAssign() {
  if (!autoCount.value || autoCount.value < 1 || autoCount.value > 50) {
    autoError.value = '分组数量需在 1 到 50 之间'
    return
  }
  autoSaving.value = true
  autoError.value = ''
  try {
    board.value = unwrap(await autoAssignGroups(props.courseId, autoCount.value)) as GroupBoard
    ui.toast('随机分组完成')
    autoOpen.value = false
  } catch (error) {
    autoError.value = error instanceof Error ? error.message : '分组失败'
  } finally {
    autoSaving.value = false
  }
}

function openDelete(group: CourseGroup) {
  deleteTarget.value = group
  deleteError.value = ''
  deleteOpen.value = true
}

async function confirmDelete() {
  if (!deleteTarget.value) return
  deleteSaving.value = true
  deleteError.value = ''
  try {
    await deleteGroup(props.courseId, deleteTarget.value.id)
    ui.toast('分组已删除')
    deleteOpen.value = false
    await load()
  } catch (error) {
    deleteError.value = error instanceof Error ? error.message : '删除失败'
  } finally {
    deleteSaving.value = false
  }
}

onMounted(load)
watch(() => props.courseId, load)
</script>

<style scoped>
.groups-tab {
  display: grid;
  gap: 16px;
}
.group-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 14px;
}
.group-card {
  display: grid;
  gap: 12px;
  padding: 16px;
}
.group-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}
.group-head b {
  font-size: 15px;
}
.group-head p {
  margin: 4px 0 0;
  font-size: 12px;
}
.group-members {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.member-chip {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  padding: 3px 8px;
  border-radius: var(--r-chip);
  background: var(--surface-2);
  font-size: 12px;
}
.member-chip small {
  color: var(--ink-3);
  font-size: 11px;
}
.group-empty {
  font-size: 12px;
}
.group-actions {
  display: flex;
  gap: 12px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
}
.student-group-wrap {
  max-width: 720px;
}
.student-group {
  gap: 14px;
}
.member-picker-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
}
.candidate-list {
  max-height: 340px;
  overflow: auto;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
}
.candidate-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-bottom: 1px solid var(--line);
  cursor: pointer;
}
.candidate-row:last-child {
  border-bottom: 0;
}
.candidate-row.is-checked {
  background: var(--accent-soft);
}
.candidate-row input {
  accent-color: var(--accent);
}
.candidate-name {
  font-size: 13px;
}
.candidate-row small {
  color: var(--ink-3);
  font-size: 12px;
}
</style>
