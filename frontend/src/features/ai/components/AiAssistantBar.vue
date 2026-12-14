<template>
  <div class="assistant-switch">
    <button
      class="assistant-pill"
      type="button"
      aria-label="切换或配置 AI 助手"
      :aria-expanded="menuOpen ? 'true' : 'false'"
      @click="menuOpen = !menuOpen"
    >
      <span class="assistant-pill-avatar"><img :src="aiAvatar" alt="" /></span>
      <span class="assistant-pill-text">{{ assistantLabel }}</span>
      <Icon name="chevron" />
    </button>

    <div v-if="menuOpen" class="assistant-pop" role="listbox">
      <p class="assistant-pop-title">切换助手</p>
      <div v-for="item in assistants" :key="item.id" class="assistant-option-row">
        <button
          class="assistant-option"
          :class="{ 'is-active': item.id === assistant.id }"
          type="button"
          role="option"
          :aria-selected="item.id === assistant.id"
          @click="selectAssistant(item)"
        >
          <img :src="item.avatarUrl || brandMark" alt="" />
          <span>
            <b>{{ item.name }}</b>
            <small>{{ item.isDefault ? '默认 · 全课程统一' : '仅自己可见' }}</small>
          </span>
          <Icon v-if="item.id === assistant.id" name="check" />
        </button>
        <button
          v-if="item.editable"
          class="assistant-option-edit"
          type="button"
          aria-label="编辑助手"
          @click.stop="editAssistant(item)"
        >
          <Icon name="settings" />
        </button>
      </div>
      <div class="assistant-menu-actions">
        <button class="assistant-menu-action" type="button" @click="startCreateAssistant">
          <Icon name="plus" />
          <span>新建个人助手</span>
        </button>
        <button class="assistant-menu-action" type="button" @click="editCurrentAssistant">
          <Icon name="settings" />
          <span>{{ assistant.editable ? '配置当前助手' : '默认助手由管理员维护' }}</span>
        </button>
      </div>
    </div>
  </div>

  <div v-if="dialogOpen" class="assistant-modal" @click.self="closeDialog">
    <section class="assistant-dialog" role="dialog" aria-modal="true" aria-label="助手配置">
      <header class="assistant-dialog-head">
        <div>
          <b>{{ editingId ? '编辑助手' : '新建个人助手' }}</b>
          <small>配置只影响问答助手，不改课程资料与知识图谱。</small>
        </div>
        <button class="icon-btn" type="button" aria-label="关闭" @click="closeDialog">
          <Icon name="x" />
        </button>
      </header>
      <AiAssistantForm
        v-model="draft"
        :is-default="draftIsDefault"
        :saving="saving"
        @submit="saveAssistant"
        @cancel="closeDialog"
        @remove="removeAssistant"
      />
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import Icon from '../../../design/components/Icon.vue'
import AiAssistantForm from './AiAssistantForm.vue'
import brandMark from '@/design/assets/brand/brand-mark.png'
import aiApi, { type AiAssistantPayload } from '@/features/ai/api/ai'
import { pickList, unwrap } from '@/shared/utils/response'
import { useUi } from '../../../design/composables/ui'
import { confirmDanger } from '@/design/composables/dangerConfirm'

const props = defineProps<{
  courseId: number
  mode: 'teacher' | 'student'
}>()
const assistant = defineModel<AiAssistantPayload>('assistant', { required: true })
const { toast } = useUi()

const FALLBACK_ASSISTANT: AiAssistantPayload = {
  id: undefined,
  name: 'AI 助教',
  avatarUrl: null,
  persona: '耐心、严谨的课程学习助手',
  systemPrompt: '你是课程 AI 助教。回答必须准确、简洁，优先依据课程资料与知识图谱。',
  apiProvider: 'inherit',
  apiBaseUrl: null,
  apiModel: null,
  apiKey: null,
  temperature: 0.7,
  maxTokens: 2048,
  historyLimit: 20,
  apiKeyConfigured: false,
  isDefault: true,
  scope: 'DEFAULT',
  editable: false,
}

const assistants = ref<AiAssistantPayload[]>([])
const menuOpen = ref(false)
const dialogOpen = ref(false)
const editingId = ref<number | null>(null)
const saving = ref(false)
const draft = ref<AiAssistantPayload>({ ...FALLBACK_ASSISTANT })

const defaultAssistant = computed(
  () => assistants.value.find((item) => item.isDefault) || FALLBACK_ASSISTANT,
)
const isDefaultAssistant = computed(() =>
  Boolean(assistant.value.isDefault || assistant.value.scope === 'DEFAULT'),
)
const assistantLabel = computed(() => {
  const name = assistant.value.name || ''
  // 学生端沿用「AI 学习助手」称呼；一旦选中自建助手，就显示该助手自己的名字。
  if (props.mode === 'student' && isDefaultAssistant.value && (!name || name === 'AI 助教')) {
    return 'AI 学习助手'
  }
  return name || 'AI 助教'
})
const aiAvatar = computed(() => assistant.value.avatarUrl || brandMark)
const draftIsDefault = computed(() =>
  Boolean(draft.value.isDefault || draft.value.scope === 'DEFAULT'),
)

function storageKey() {
  return `ai.assistant.${props.courseId}`
}

function readStoredAssistantId(): number | null {
  try {
    const raw = window.localStorage.getItem(storageKey())
    const id = raw ? Number(raw) : NaN
    return Number.isFinite(id) && id > 0 ? id : null
  } catch {
    return null
  }
}

function storeAssistantId(id: number | null) {
  try {
    if (id && id > 0) window.localStorage.setItem(storageKey(), String(id))
    else window.localStorage.removeItem(storageKey())
  } catch {
    // 本地记忆失败不影响本轮选择
  }
}

function normalizeAssistant(row: AiAssistantPayload): AiAssistantPayload {
  return {
    ...FALLBACK_ASSISTANT,
    ...row,
    temperature: Number(row.temperature ?? 0.7),
    maxTokens: Number(row.maxTokens ?? 2048),
    historyLimit: Number(row.historyLimit ?? 20),
  }
}

async function loadAssistants() {
  try {
    const data = pickList<AiAssistantPayload>(unwrap(await aiApi.listAssistants()))
    assistants.value = data.map(normalizeAssistant)
    const stored = readStoredAssistantId()
    const storedExists = assistants.value.some((item) => item.id === stored)
    const next = storedExists ? stored : defaultAssistant.value.id || null
    selectAssistant(assistants.value.find((item) => item.id === next) || defaultAssistant.value)
  } catch (error) {
    console.error('助手列表加载失败', error)
    assistants.value = []
    assistant.value = FALLBACK_ASSISTANT
  }
}

function selectAssistant(item: AiAssistantPayload) {
  assistant.value = { ...item }
  storeAssistantId(item.id || null)
  menuOpen.value = false
}

function editAssistant(item: AiAssistantPayload) {
  if (!item.editable) {
    toast('默认助手由管理员统一维护', 'info')
    return
  }
  editingId.value = item.id || null
  draft.value = { ...item, apiKey: null, clearApiKey: false }
  dialogOpen.value = true
  menuOpen.value = false
}

function editCurrentAssistant() {
  editAssistant(assistant.value)
}

function startCreateAssistant() {
  editingId.value = null
  draft.value = {
    ...FALLBACK_ASSISTANT,
    id: undefined,
    name: '我的助手',
    avatarUrl: null,
    persona: '耐心、严谨的课程学习助手',
    systemPrompt: '你是课程 AI 助教。回答必须准确、简洁，优先依据课程资料与知识图谱。',
    isDefault: false,
    scope: 'PERSONAL',
    editable: true,
    apiKeyConfigured: false,
  }
  dialogOpen.value = true
  menuOpen.value = false
}

function closeDialog() {
  dialogOpen.value = false
  saving.value = false
}

async function saveAssistant() {
  if (saving.value) return
  saving.value = true
  try {
    const payload = { ...draft.value }
    delete payload.apiKeyConfigured
    delete payload.editable
    const saved = editingId.value
      ? unwrap<AiAssistantPayload>(await aiApi.updateAssistant(editingId.value, payload))
      : unwrap<AiAssistantPayload>(await aiApi.createAssistant(payload))
    await loadAssistants()
    if (saved?.id) {
      applySelection(saved.id)
    }
    closeDialog()
    toast('助手配置已保存', 'ok')
  } catch (error) {
    console.error('保存助手配置失败', error)
    toast('保存失败，请检查配置后重试', 'danger')
  } finally {
    saving.value = false
  }
}

async function removeAssistant() {
  const id = draft.value.id
  if (
    !id ||
    !(await confirmDanger({
      verb: '删除',
      target: '助手',
      subject: draft.value.name,
      impact: '该助手的配置将不再可用',
    }))
  )
    return
  saving.value = true
  try {
    await aiApi.deleteAssistant(id)
    dialogOpen.value = false
    await loadAssistants()
    toast('助手已删除', 'ok')
  } catch (error) {
    console.error('删除助手失败', error)
    toast('删除失败，请稍后重试', 'danger')
  } finally {
    saving.value = false
  }
}

function applySelection(id: number) {
  const item = assistants.value.find((row) => row.id === id)
  if (item) selectAssistant(item)
}

function closeOnOutside(event: MouseEvent) {
  const target = event.target as HTMLElement | null
  if (!target?.closest('.assistant-switch')) menuOpen.value = false
}

onMounted(() => {
  document.addEventListener('click', closeOnOutside)
  void loadAssistants()
})

onBeforeUnmount(() => {
  document.removeEventListener('click', closeOnOutside)
})
</script>

<style scoped>
/* 顶栏助手：只占一个胶囊，不再给输入区加一层身份条 */
.assistant-switch {
  position: relative;
  flex: none;
  z-index: 5;
}
.assistant-pill {
  display: flex;
  align-items: center;
  gap: 7px;
  height: 28px;
  min-width: 0;
  padding: 0 9px 0 5px;
  border: 1px solid var(--line);
  border-radius: var(--r-chip);
  background: var(--surface);
  color: var(--ink-2);
  font: inherit;
  font-size: 11.5px;
  cursor: pointer;
  transition:
    border-color 0.16s var(--ease),
    background 0.16s var(--ease),
    color 0.16s var(--ease);
}
.assistant-pill:hover {
  border-color: var(--line-strong);
  background: var(--surface-2);
  color: var(--ink);
}
.assistant-pill-avatar {
  width: 22px;
  height: 22px;
  flex: none;
  display: grid;
  place-items: center;
  overflow: hidden;
  border-radius: var(--r-pill);
}
.assistant-pill-avatar img {
  width: 100%;
  height: 100%;
  object-fit: contain;
}
.assistant-pill-text {
  max-width: 118px;
  overflow: hidden;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.assistant-pill > .icon {
  width: 12px;
  height: 12px;
  flex: none;
  color: var(--ink-3);
  transform: rotate(90deg);
}
.assistant-pop {
  position: absolute;
  top: calc(100% + 6px);
  right: 0;
  z-index: 31;
  width: 300px;
  max-height: min(360px, 60vh);
  overflow-y: auto;
  padding: 8px;
  border: 1px solid var(--line-strong);
  border-radius: var(--r-pop);
  background: var(--surface);
  box-shadow: none;
}
.assistant-pop-title {
  margin: 2px 6px 6px;
  color: var(--ink-4);
  font-size: 10.5px;
}
.assistant-option-row {
  display: flex;
  align-items: stretch;
  gap: 2px;
}
.assistant-option-row + .assistant-option-row {
  margin-top: 2px;
}
.assistant-option {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 8px;
  border: 1px solid transparent;
  border-radius: var(--r-xl);
  background: transparent;
  color: var(--ink);
  text-align: left;
  cursor: pointer;
}
.assistant-option:hover,
.assistant-option.is-active {
  border-color: color-mix(in srgb, var(--accent) 30%, var(--line));
  background: color-mix(in srgb, var(--accent) 7%, var(--surface));
}
.assistant-option img {
  width: 28px;
  height: 28px;
  flex: none;
  border-radius: var(--r-pill);
  object-fit: contain;
  background: var(--surface-2);
}
.assistant-option span {
  display: grid;
  gap: 1px;
  min-width: 0;
}
.assistant-option b {
  overflow: hidden;
  font-size: 12px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.assistant-option small {
  color: var(--ink-4);
  font-size: 10px;
}
.assistant-option > .icon {
  width: 14px;
  height: 14px;
  flex: none;
  color: var(--accent);
}
.assistant-option-edit {
  flex: none;
  width: 30px;
  border: 0;
  border-radius: var(--r-lg);
  background: transparent;
  color: var(--ink-3);
  cursor: pointer;
}
.assistant-option-edit:hover {
  background: var(--surface-3);
  color: var(--ink-2);
}
.assistant-option-edit .icon {
  width: 13px;
  height: 13px;
}
.assistant-menu-actions {
  display: grid;
  gap: 2px;
  margin-top: 6px;
  padding-top: 6px;
  border-top: 1px solid var(--line);
}
.assistant-menu-action {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 8px;
  border: 0;
  border-radius: var(--r-lg);
  background: transparent;
  color: var(--ink-2);
  font: inherit;
  font-size: 11.5px;
  text-align: left;
  cursor: pointer;
}
.assistant-menu-action:hover {
  background: var(--surface-2);
  color: var(--ink);
}
.assistant-menu-action .icon {
  width: 13px;
  height: 13px;
  flex: none;
  color: var(--ink-3);
}

.assistant-modal {
  position: fixed;
  inset: 0;
  z-index: 80;
  display: grid;
  place-items: center;
  padding: 24px;
  background: color-mix(in srgb, var(--ink) 32%, transparent);
}
.assistant-dialog {
  width: min(600px, 100%);
  max-height: min(88vh, 760px);
  overflow-y: auto;
  padding: 18px;
  border: 1px solid var(--line-strong);
  border-radius: var(--r-dialog);
  background: var(--surface);
  box-shadow: none;
}
.assistant-dialog-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.assistant-dialog-head > div {
  display: grid;
  gap: 3px;
}
.assistant-dialog-head b {
  color: var(--ink);
  font-size: 16px;
}
.assistant-dialog-head small {
  color: var(--ink-3);
  font-size: 11px;
  line-height: 1.5;
}

@media (max-width: 900px) {
  .assistant-pill-text {
    display: none;
  }
  .assistant-pop {
    width: min(300px, calc(100vw - 44px));
  }
  .assistant-dialog {
    padding: 16px;
  }
}
</style>
