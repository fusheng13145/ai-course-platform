<template>
  <Modal :open="open" title="AI 建图工作台" width="980px" mobile-full @update:open="onOpenChange">
    <div class="ke">
      <section class="ke-source">
        <div class="ke-source-head">
          <div>
            <b>教材 / 大纲</b>
            <span class="ke-hint">粘贴章节文本，先出候选，再由你逐条确认入库</span>
          </div>
          <div class="ke-source-actions">
            <span v-if="restored" class="chip chip-mute">已恢复草稿</span>
            <button class="text-btn" type="button" @click="clearDraftAndState">清空</button>
            <label class="text-btn ke-file">
              导入 .txt / .md
              <input type="file" accept=".txt,.md,text/plain,text/markdown" @change="onFile" />
            </label>
          </div>
        </div>
        <textarea
          v-model="sourceText"
          class="input ke-textarea"
          maxlength="20000"
          placeholder="例如：第三章 数据链路层……"
          aria-label="待抽取的教材或大纲文本"
        ></textarea>
        <div class="ke-source-foot">
          <span>{{ sourceText.length }}/20000</span>
          <button class="btn btn-primary" type="button" :disabled="previewing" @click="preview">
            {{ previewing ? '抽取中…' : '生成候选' }}
          </button>
        </div>
      </section>

      <p v-if="error" class="form-error">{{ error }}</p>
      <p v-if="done" class="ke-done">{{ done }}</p>

      <section v-if="previewData" class="ke-result">
        <header class="ke-result-head">
          <div class="ke-summary">
            <span
              >候选 {{ previewData.nodes.length }} 点 /
              {{ previewData.relations.length }} 关系</span
            >
            <span class="chip chip-mute">新增 {{ previewData.newNodeCount }}</span>
            <span class="chip chip-mute">已存在 {{ previewData.existingNodeCount }}</span>
            <span class="chip chip-mute">可入库关系 {{ previewData.validRelationCount }}</span>
          </div>
          <span class="ke-hint">默认只勾选新增节点与有效、不重复关系</span>
        </header>

        <div class="ke-columns">
          <section class="ke-list" aria-label="候选知识点">
            <header class="ke-list-head">
              <b>知识点</b>
              <button type="button" class="text-btn" @click="selectAllNodes">全选可新增</button>
            </header>
            <div
              v-for="node in previewData.nodes"
              :key="`kn-${node.name}`"
              class="ke-row"
              :class="{ 'is-disabled': node.existing }"
            >
              <label class="ke-row-toggle">
                <input
                  type="checkbox"
                  :checked="selectedNodes.includes(node.name)"
                  :disabled="node.existing"
                  @change="toggleNode(node.name)"
                />
                <span class="ke-row-main">
                  <b>{{ node.name }}</b>
                  <template v-if="node.existing">
                    <em>{{ typeLabel(node.type) }}</em>
                    <small v-if="node.content">{{ node.content }}</small>
                  </template>
                </span>
              </label>
              <span v-if="!node.existing" class="ke-node-edit">
                <select v-model="node.type" class="input ke-edit-type" aria-label="知识点类型">
                  <option v-for="option in TYPE_OPTIONS" :key="option.value" :value="option.value">
                    {{ option.label }}
                  </option>
                </select>
                <input
                  v-model="node.content"
                  class="input ke-edit-content"
                  maxlength="1000"
                  placeholder="补充说明（可选）"
                  aria-label="知识点说明"
                />
              </span>
              <span v-if="node.existing" class="chip chip-mute">已存在</span>
            </div>
            <p v-if="!previewData.nodes.length" class="ke-empty">没有识别到知识点。</p>
          </section>

          <section class="ke-list" aria-label="候选关系">
            <header class="ke-list-head">
              <b>关系</b>
              <button type="button" class="text-btn" @click="selectAllRelations">全选可用</button>
            </header>
            <label
              v-for="relation in previewData.relations"
              :key="`kr-${extractionRelationKey(relation)}`"
              class="ke-row"
              :class="{ 'is-disabled': !relation.valid || relation.duplicate }"
            >
              <input
                type="checkbox"
                :checked="selectedRelations.includes(extractionRelationKey(relation))"
                :disabled="!relation.valid || relation.duplicate"
                @change="toggleRelation(relation)"
              />
              <span class="ke-row-main">
                <b>{{ relation.source }} → {{ relation.target }}</b>
                <em>{{ relationLabel(relation.relationType) }}</em>
                <small v-if="relation.note">{{ relation.note }}</small>
              </span>
              <span v-if="relation.duplicate" class="chip chip-mute">已有</span>
            </label>
            <p v-if="!previewData.relations.length" class="ke-empty">没有识别到关系。</p>
          </section>
        </div>

        <footer class="ke-apply">
          <label class="ke-chapter">
            <span>挂到章节</span>
            <select v-model="chapterId" class="kg-select">
              <option value="">不挂章节</option>
              <option
                v-for="chapter in chapters"
                :key="`ch-${chapter.id}`"
                :value="String(chapter.id)"
              >
                {{ chapter.label }}
              </option>
            </select>
          </label>
          <span class="ke-hint"
            >将写入 {{ payload.nodes.length }} 点 / {{ payload.relations.length }} 关系</span
          >
          <button
            class="btn btn-primary"
            type="button"
            :disabled="applying || (!payload.nodes.length && !payload.relations.length)"
            @click="apply"
          >
            {{ applying ? '入库中…' : '确认入库' }}
          </button>
        </footer>
      </section>

      <div v-else class="ke-empty-state">
        <b>先粘贴一段教材或大纲</b>
        <span>生成候选后，可逐条勾选，只把确认过的内容写进课程图谱。</span>
      </div>
    </div>
  </Modal>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import Modal from '../../../../design/components/Modal.vue'
import knowledgeApi from '@/features/knowledge/api/knowledge'
import { unwrap } from '@/shared/utils/response'
import {
  buildExtractionApplyPayload,
  extractionRelationKey,
  parseExtractionDraft,
  type ExtractionDraft,
  type ExtractionPreview,
  type ExtractionRelation,
} from '../../../knowledge/composables/knowledgeExtraction'

const props = withDefaults(
  defineProps<{
    open: boolean
    courseId: number | string
    chapters?: Array<{ id: number | string; label: string }>
  }>(),
  { chapters: () => [] },
)

const emit = defineEmits<{
  (event: 'update:open', value: boolean): void
  (event: 'applied', result: Record<string, unknown>): void
}>()

const sourceText = ref('')
const previewData = ref<ExtractionPreview | null>(null)
const selectedNodes = ref<string[]>([])
const selectedRelations = ref<string[]>([])
const chapterId = ref('')
const previewing = ref(false)
const applying = ref(false)
const applied = ref(false)
const restored = ref(false)
const error = ref('')
const done = ref('')
const draftKey = computed(() => `kg-extraction-draft:v1:${props.courseId}`)
let saveTimer: number | undefined

const payload = computed(() =>
  buildExtractionApplyPayload(
    previewData.value ?? {
      courseId: props.courseId,
      rawNodeCount: 0,
      rawRelationCount: 0,
      newNodeCount: 0,
      existingNodeCount: 0,
      validRelationCount: 0,
      invalidRelationCount: 0,
      nodes: [],
      relations: [],
    },
    selectedNodes.value,
    selectedRelations.value,
    chapterId.value || null,
  ),
)

const TYPE_LABELS: Record<string, string> = {
  CONCEPT: '概念',
  PRINCIPLE: '原理',
  METHOD: '方法',
  FACT: '事实',
}

const TYPE_OPTIONS = Object.entries(TYPE_LABELS).map(([value, label]) => ({ value, label }))

const RELATION_LABELS: Record<string, string> = {
  PREREQUISITE: '前置知识',
  CONTAINS: '包含',
  RELATED: '相关',
  FOLLOW_UP: '后续知识',
  BELONGS_TO: '属于',
  CONTAINS_CHAPTER: '包含章节',
}

function typeLabel(type?: string): string {
  return (type && TYPE_LABELS[type]) || type || '概念'
}

function relationLabel(type: string): string {
  return RELATION_LABELS[type] || type
}

function resetState() {
  sourceText.value = ''
  previewData.value = null
  selectedNodes.value = []
  selectedRelations.value = []
  chapterId.value = ''
  previewing.value = false
  applying.value = false
  applied.value = false
  restored.value = false
  error.value = ''
  done.value = ''
}

function clearDraft() {
  try {
    localStorage.removeItem(draftKey.value)
  } catch {
    /* 隐私模式下 localStorage 可能不可用，草稿只是增强能力。 */
  }
}

function saveDraft() {
  if (!props.open || applied.value || (!sourceText.value.trim() && !previewData.value)) return
  const draft: ExtractionDraft = {
    version: 1,
    courseId: String(props.courseId),
    sourceText: sourceText.value,
    preview: previewData.value,
    selectedNodes: selectedNodes.value,
    selectedRelations: selectedRelations.value,
    chapterId: chapterId.value,
  }
  try {
    localStorage.setItem(draftKey.value, JSON.stringify(draft))
  } catch {
    /* 配额不足或隐私模式：不影响当前会话。 */
  }
}

function restoreDraft() {
  let raw: string | null = null
  try {
    raw = localStorage.getItem(draftKey.value)
  } catch {
    return
  }
  const draft = parseExtractionDraft(raw, props.courseId)
  if (!draft) return
  sourceText.value = draft.sourceText
  previewData.value = draft.preview
  chapterId.value = draft.chapterId
  if (draft.preview) {
    const availableNodes = new Set(
      draft.preview.nodes.filter((node) => !node.existing).map((node) => node.name),
    )
    const availableRelations = new Set(
      draft.preview.relations
        .filter((relation) => relation.valid && !relation.duplicate)
        .map((relation) => extractionRelationKey(relation)),
    )
    selectedNodes.value = draft.selectedNodes.filter((name) => availableNodes.has(name))
    selectedRelations.value = draft.selectedRelations.filter((key) => availableRelations.has(key))
  }
  restored.value = true
}

function clearDraftAndState() {
  clearDraft()
  resetState()
}

function onOpenChange(open: boolean) {
  if (!open) {
    if (saveTimer !== undefined) window.clearTimeout(saveTimer)
    saveDraft()
    resetState()
  }
  emit('update:open', open)
}

watch([sourceText, previewData, selectedNodes, selectedRelations, chapterId], () => {
  if (!props.open || applied.value) return
  if (saveTimer !== undefined) window.clearTimeout(saveTimer)
  saveTimer = window.setTimeout(saveDraft, 400)
})

watch(
  () => props.open,
  (open) => {
    if (open) restoreDraft()
  },
)

onMounted(() => {
  if (props.open) restoreDraft()
})

onBeforeUnmount(() => {
  if (saveTimer !== undefined) window.clearTimeout(saveTimer)
  saveDraft()
})

async function onFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  const text = await file.text()
  sourceText.value = text.slice(0, 20000)
  input.value = ''
}

async function preview() {
  const content = sourceText.value.trim()
  if (content.length < 20) {
    error.value = '至少粘贴 20 个字，才能抽出有价值的候选。'
    return
  }
  previewing.value = true
  error.value = ''
  done.value = ''
  previewData.value = null
  applied.value = false
  restored.value = false
  try {
    const body = (unwrap(
      await knowledgeApi.previewKnowledgeExtraction({
        courseId: props.courseId,
        content,
      }),
    ) || null) as ExtractionPreview | null
    if (!props.open) return
    previewData.value = body
    if (!body) {
      error.value = 'AI 没有返回候选，请换一段文本重试。'
      return
    }
    selectedNodes.value = body.nodes.filter((node) => !node.existing).map((node) => node.name)
    selectedRelations.value = body.relations
      .filter((relation) => relation.valid && !relation.duplicate)
      .map((relation) => extractionRelationKey(relation))
  } catch (e) {
    error.value = e instanceof Error ? e.message : '抽取失败，请稍后重试。'
  } finally {
    previewing.value = false
  }
}

function toggleNode(name: string) {
  selectedNodes.value = selectedNodes.value.includes(name)
    ? selectedNodes.value.filter((item) => item !== name)
    : [...selectedNodes.value, name]
}

function toggleRelation(relation: ExtractionRelation) {
  const key = extractionRelationKey(relation)
  selectedRelations.value = selectedRelations.value.includes(key)
    ? selectedRelations.value.filter((item) => item !== key)
    : [...selectedRelations.value, key]
}

function selectAllNodes() {
  if (!previewData.value) return
  selectedNodes.value = previewData.value.nodes
    .filter((node) => !node.existing)
    .map((node) => node.name)
}

function selectAllRelations() {
  if (!previewData.value) return
  selectedRelations.value = previewData.value.relations
    .filter((relation) => relation.valid && !relation.duplicate)
    .map((relation) => extractionRelationKey(relation))
}

async function apply() {
  if (!payload.value.nodes.length && !payload.value.relations.length) return
  applying.value = true
  error.value = ''
  try {
    const result = (unwrap(
      await knowledgeApi.applyKnowledgeExtraction(
        payload.value as unknown as Record<string, unknown>,
      ),
    ) || {}) as Record<string, unknown>
    const createdNodes = Number(result.createdNodes ?? 0)
    const createdRelations = Number(result.createdRelations ?? 0)
    const chapterBindings = Number(result.chapterBindings ?? 0)
    done.value = `已入库：新增 ${createdNodes} 个知识点、${createdRelations} 条关系${
      chapterBindings ? `，并挂到章节 ${chapterBindings} 次` : ''
    }。`
    applied.value = true
    clearDraft()
    emit('applied', result)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '入库失败，请稍后重试。'
  } finally {
    applying.value = false
  }
}
</script>

<style scoped>
.ke {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.ke-source {
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  padding: 12px;
  background: var(--surface-2);
}
.ke-source-head,
.ke-source-foot,
.ke-result-head,
.ke-list-head,
.ke-apply {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.ke-source-head b,
.ke-list-head b {
  color: var(--ink);
}
.ke-source-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  justify-content: flex-end;
}
.ke-hint {
  color: var(--ink-3);
  font-size: 12px;
}
.ke-file input {
  display: none;
}
.ke-textarea {
  width: 100%;
  min-height: 150px;
  margin-top: 10px;
  resize: vertical;
  line-height: 1.65;
}
.ke-source-foot {
  margin-top: 8px;
  color: var(--ink-3);
  font-size: 12px;
}
.ke-result {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.ke-summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--ink-2);
}
.ke-columns {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 12px;
}
.ke-list {
  min-width: 0;
  max-height: 390px;
  overflow: auto;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  padding: 10px;
  background: var(--surface);
}
.ke-list-head {
  margin-bottom: 8px;
}
.ke-row {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 8px;
  padding: 8px;
  border-radius: var(--r-sm);
}
.ke-row:hover {
  background: var(--surface-2);
}
.ke-row.is-disabled {
  opacity: 0.72;
}
.ke-row-toggle {
  display: flex;
  flex: 1;
  min-width: 0;
  align-items: flex-start;
  gap: 8px;
  cursor: pointer;
}
.ke-row.is-disabled .ke-row-toggle {
  cursor: default;
}
.ke-row input[type='checkbox'] {
  margin-top: 3px;
}
.ke-row-main {
  display: flex;
  flex: 1;
  min-width: 0;
  flex-direction: column;
  gap: 2px;
}
.ke-row-main b {
  color: var(--ink);
  font-size: 13px;
  overflow-wrap: anywhere;
}
.ke-row-main em {
  color: var(--accent);
  font-size: 12px;
  font-style: normal;
}
.ke-row-main small {
  color: var(--ink-3);
  font-size: 12px;
  line-height: 1.5;
  overflow-wrap: anywhere;
}
.ke-node-edit {
  display: flex;
  flex: 0 0 100%;
  gap: 6px;
  margin-left: 24px;
}
.ke-edit-type {
  flex: 0 0 88px;
  min-width: 0;
}
.ke-edit-content {
  flex: 1;
  min-width: 0;
}
.ke-empty,
.ke-empty-state {
  color: var(--ink-3);
  font-size: 13px;
}
.ke-empty-state {
  display: flex;
  flex-direction: column;
  gap: 4px;
  align-items: center;
  padding: 28px 12px;
  border: 1px dashed var(--line);
  border-radius: var(--r-md);
}
.ke-empty-state b {
  color: var(--ink-2);
}
.ke-apply {
  flex-wrap: wrap;
  border-top: 1px solid var(--line);
  padding-top: 12px;
}
.ke-chapter {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--ink-2);
}
.ke-done {
  margin: 0;
  padding: 8px 10px;
  border-radius: var(--r-sm);
  background: var(--success-soft, #eaf7f1);
  color: var(--success, #1f7a5c);
  font-size: 13px;
}
@media (max-width: 767px) {
  .ke-columns {
    grid-template-columns: 1fr;
  }
  .ke-list {
    max-height: 260px;
  }
}
</style>
