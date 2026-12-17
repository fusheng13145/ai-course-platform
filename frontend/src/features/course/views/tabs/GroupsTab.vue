<template>
  <section class="groups-tab">
    <header class="course-tab-bar">
      <h2>
        分组
        <span class="chip chip-mute">{{ groups.length }} 组</span>
        <span v-if="isTeacher && board.ungroupedCount" class="chip chip-warn">
          未分组 {{ board.ungroupedCount }} 人
        </span>
      </h2>
      <div v-if="isTeacher" class="course-tab-actions">
        <button class="btn btn-ghost btn-sm" :disabled="loading" @click="autoOpen = !autoOpen">
          一键分组
        </button>
        <button class="btn btn-primary btn-sm" :disabled="loading" @click="openCreate">
          新建分组
        </button>
      </div>
    </header>

    <div v-if="loadError" class="callout danger" role="alert">
      <span>分组</span>
      <p>{{ loadError }}</p>
      <button class="btn btn-sm" @click="load">重试</button>
    </div>

    <div v-if="loading" class="empty-state compact"><b>正在加载分组…</b></div>

    <template v-else-if="!isTeacher">
      <article v-if="myGroup" class="card group-card">
        <header class="group-head">
          <div>
            <b>{{ myGroup.name }}</b>
            <p class="muted">我在这个小组 · {{ myGroup.memberCount }} 人</p>
          </div>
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
    </template>

    <template v-else>
      <form v-if="nameEditorOpen" class="card inline-form" @submit.prevent="saveName">
        <input
          v-model="groupName"
          class="input"
          maxlength="80"
          placeholder="分组名称，如 第1组"
          autofocus
        />
        <div class="inline-actions">
          <button type="button" class="btn btn-ghost btn-sm" @click="nameEditorOpen = false">
            取消
          </button>
          <button class="btn btn-primary btn-sm" :disabled="nameSaving || !groupName.trim()">
            {{ nameSaving ? '保存中…' : '保存' }}
          </button>
        </div>
        <p v-if="nameError" class="form-error" role="alert">{{ nameError }}</p>
      </form>

      <form v-if="autoOpen" class="card inline-form" @submit.prevent="runAutoAssign">
        <p class="muted">把尚未分组的学生随机分到小组；已有分组保留，组数不足自动补建。</p>
        <div class="inline-row">
          <input v-model.number="autoCount" class="input" type="number" min="1" max="50" />
          <button type="button" class="btn btn-ghost btn-sm" @click="autoOpen = false">取消</button>
          <button class="btn btn-primary btn-sm" :disabled="autoSaving">
            {{ autoSaving ? '分组中…' : '开始分组' }}
          </button>
        </div>
        <p v-if="autoError" class="form-error" role="alert">{{ autoError }}</p>
      </form>

      <div v-if="!groups.length" class="empty-state compact">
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
            <div class="group-actions">
              <button class="text-btn" @click="openMembers(group)">成员</button>
              <button class="text-btn" @click="openRename(group)">重命名</button>
              <button class="text-btn danger" @click="remove(group)">删除</button>
            </div>
          </header>

          <div v-if="group.members.length" class="group-members">
            <span v-for="member in group.members" :key="member.studentId" class="member-chip">
              {{ member.name }}
            </span>
          </div>
          <p v-else class="muted">暂无成员</p>

          <div v-if="memberTarget?.id === group.id" class="member-editor">
            <input
              v-model="memberKeyword"
              class="input"
              type="search"
              placeholder="搜索姓名 / 学号"
            />
            <div class="candidate-list">
              <label
                v-for="candidate in filteredCandidates"
                :key="candidate.studentId"
                class="candidate-row"
              >
                <input
                  type="checkbox"
                  :checked="selectedIds.includes(candidate.studentId)"
                  @change="toggleMember(candidate.studentId)"
                />
                <span>{{ candidate.name }}</span>
                <small>{{ candidate.studentNo || candidate.username }}</small>
                <span
                  v-if="candidate.groupId && candidate.groupId !== group.id"
                  class="chip chip-mute"
                >
                  已在 {{ groupNameOf(candidate.groupId) }}
                </span>
              </label>
              <p v-if="!filteredCandidates.length" class="muted">没有匹配的学生</p>
            </div>
            <div class="inline-actions">
              <span class="muted">已选 {{ selectedIds.length }} 人</span>
              <button class="btn btn-ghost btn-sm" @click="memberTarget = null">取消</button>
              <button class="btn btn-primary btn-sm" :disabled="memberSaving" @click="saveMembers">
                {{ memberSaving ? '保存中…' : '保存成员' }}
              </button>
            </div>
            <p v-if="memberError" class="form-error" role="alert">{{ memberError }}</p>
          </div>
        </article>
      </div>
    </template>
  </section>
  <CapabilityPanel
    title="分组配置与自选"
    :course-id="props.courseId"
    :action-ids="['group-config', 'group-join']"
  />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useUi } from '../../../../design/composables/ui'
import { unwrap } from '@/shared/utils/response'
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
} from '@/features/course/api/courseGroup'

const props = defineProps<{ courseId: number | string; role: string }>()
const isTeacher = computed(() => props.role === 'teacher')
const ui = useUi()

const loading = ref(false)
const loadError = ref('')
const board = reactive<GroupBoard>({ groups: [], candidates: [], ungroupedCount: 0 })
const myGroup = ref<CourseGroup | null>(null)

const nameEditorOpen = ref(false)
const nameSaving = ref(false)
const nameError = ref('')
const groupName = ref('')
const editingGroup = ref<CourseGroup | null>(null)

const autoOpen = ref(false)
const autoSaving = ref(false)
const autoError = ref('')
const autoCount = ref(4)

const memberTarget = ref<CourseGroup | null>(null)
const memberSaving = ref(false)
const memberError = ref('')
const memberKeyword = ref('')
const selectedIds = ref<number[]>([])

const groups = computed(() => board.groups)
const filteredCandidates = computed(() => {
  const keyword = memberKeyword.value.trim().toLowerCase()
  if (!keyword) return board.candidates
  return board.candidates.filter(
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
    if (isTeacher.value) {
      Object.assign(board, unwrap(await getGroupBoard(props.courseId)) as GroupBoard)
      myGroup.value = null
    } else {
      myGroup.value = (unwrap(await getMyGroup(props.courseId)) as CourseGroup | null) || null
      Object.assign(board, { groups: [], candidates: [], ungroupedCount: 0 })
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
  nameError.value = ''
  nameEditorOpen.value = true
}

function openRename(group: CourseGroup) {
  editingGroup.value = group
  groupName.value = group.name
  nameError.value = ''
  nameEditorOpen.value = true
}

async function saveName() {
  const name = groupName.value.trim()
  if (!name) {
    nameError.value = '分组名称不能为空'
    return
  }
  nameSaving.value = true
  nameError.value = ''
  try {
    if (editingGroup.value) {
      await renameGroup(props.courseId, editingGroup.value.id, name)
      ui.toast('分组已重命名')
    } else {
      await createGroup(props.courseId, name)
      ui.toast('分组已创建')
    }
    nameEditorOpen.value = false
    await load()
  } catch (error) {
    nameError.value = error instanceof Error ? error.message : '保存失败'
  } finally {
    nameSaving.value = false
  }
}

async function remove(group: CourseGroup) {
  if (!window.confirm(`删除「${group.name}」？组内学生将变为未分组，不影响选课。`)) return
  try {
    await deleteGroup(props.courseId, group.id)
    ui.toast('分组已删除')
    await load()
  } catch (error) {
    ui.toast(error instanceof Error ? error.message : '删除失败', 'danger')
  }
}

function openMembers(group: CourseGroup) {
  if (memberTarget.value?.id === group.id) {
    memberTarget.value = null
    return
  }
  memberTarget.value = group
  memberKeyword.value = ''
  selectedIds.value = group.members.map((member) => member.studentId)
  memberError.value = ''
}

function toggleMember(studentId: number) {
  selectedIds.value = selectedIds.value.includes(studentId)
    ? selectedIds.value.filter((id) => id !== studentId)
    : [...selectedIds.value, studentId]
}

async function saveMembers() {
  if (!memberTarget.value) return
  memberSaving.value = true
  memberError.value = ''
  try {
    await setGroupMembers(props.courseId, memberTarget.value.id, selectedIds.value)
    ui.toast('成员已保存')
    memberTarget.value = null
    await load()
  } catch (error) {
    memberError.value = error instanceof Error ? error.message : '保存成员失败'
  } finally {
    memberSaving.value = false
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
    Object.assign(
      board,
      unwrap(await autoAssignGroups(props.courseId, autoCount.value)) as GroupBoard,
    )
    ui.toast('随机分组完成')
    autoOpen.value = false
  } catch (error) {
    autoError.value = error instanceof Error ? error.message : '分组失败'
  } finally {
    autoSaving.value = false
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
  grid-template-columns: repeat(auto-fill, minmax(270px, 1fr));
  gap: 14px;
}
.group-card {
  display: grid;
  gap: 10px;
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
.group-actions {
  display: flex;
  gap: 10px;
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
.inline-form {
  display: grid;
  gap: 8px;
  padding: 12px 14px;
}
.inline-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.inline-row .input {
  width: 110px;
}
.inline-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
}
.member-editor {
  display: grid;
  gap: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
}
.candidate-list {
  display: grid;
  max-height: 220px;
  overflow: auto;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
}
.candidate-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 10px;
  border-bottom: 1px solid var(--line);
  font-size: 12px;
  cursor: pointer;
}
.candidate-row:last-child {
  border-bottom: 0;
}
.candidate-row input {
  accent-color: var(--accent);
}
.candidate-row small {
  color: var(--ink-3);
}
</style>
