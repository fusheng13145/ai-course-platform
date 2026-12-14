<template>
  <div ref="rootRef" class="chapter-select">
    <button
      class="chapter-trigger"
      type="button"
      :aria-label="ariaLabel"
      aria-haspopup="listbox"
      :aria-expanded="open ? 'true' : 'false'"
      :title="currentOption?.path || placeholder"
      @click="open = !open"
    >
      <span class="chapter-trigger-text">{{ currentOption?.name || placeholder }}</span>
      <Icon name="chevron" />
    </button>

    <div v-if="open" class="chapter-panel" role="listbox" :aria-label="ariaLabel">
      <button
        class="chapter-all"
        :class="{ 'is-active': !currentOption }"
        type="button"
        role="option"
        :aria-selected="!currentOption"
        @click="choose(null)"
      >
        <span>{{ placeholder }}</span>
        <small>{{ options.length }} 节</small>
      </button>
      <ul class="chapter-tree-list">
        <li v-for="row in visibleRows" :key="`${row.option.id}-${row.depth}`">
          <div
            class="chapter-tree-row"
            :class="{ 'is-active': isActive(row.option), 'is-section': row.depth > 1 }"
            :style="{ paddingLeft: `${6 + (row.depth - 1) * 14}px` }"
          >
            <button
              v-if="row.hasChildren"
              class="chapter-fold"
              type="button"
              :aria-label="row.expanded ? `收起${row.option.name}` : `展开${row.option.name}`"
              @click.stop="toggle(row.option.id)"
            >
              <Icon name="chevron" :class="{ 'is-open': row.expanded }" />
            </button>
            <span v-else class="chapter-fold-spacer" aria-hidden="true"></span>
            <button
              class="chapter-pick"
              type="button"
              role="option"
              :aria-selected="isActive(row.option)"
              :title="row.option.path"
              @click="choose(row.option)"
            >
              <span>{{ row.option.name }}</span>
              <small v-if="row.option.members">{{ row.option.members }} 实体</small>
            </button>
          </div>
        </li>
      </ul>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import Icon from '../../../design/components/Icon.vue'
import type { KnowledgeChapterOption } from '../../knowledge/composables/knowledgeGraphView'

const props = withDefaults(
  defineProps<{
    options: KnowledgeChapterOption[]
    modelValue?: string | number | null
    placeholder?: string
    ariaLabel?: string
  }>(),
  { modelValue: '', placeholder: '全部章节', ariaLabel: '选择章节' },
)
const emit = defineEmits<{ 'update:modelValue': [string] }>()

interface ChapterBranch {
  option: KnowledgeChapterOption
  children: ChapterBranch[]
}

interface ChapterRow {
  option: KnowledgeChapterOption
  depth: number
  hasChildren: boolean
  expanded: boolean
}

const rootRef = ref<HTMLElement | null>(null)
const open = ref(false)
/** 章默认展开、显示一级小节；更深层默认折叠，避免一次列出全部小节。 */
const expanded = ref<Set<string>>(new Set())

const branches = computed<ChapterBranch[]>(() => {
  const roots: ChapterBranch[] = []
  const stack: ChapterBranch[] = []
  for (const option of props.options) {
    const branch: ChapterBranch = { option, children: [] }
    while (stack.length && stack[stack.length - 1].option.depth >= option.depth) stack.pop()
    const parent = stack[stack.length - 1]
    if (parent) parent.children.push(branch)
    else roots.push(branch)
    stack.push(branch)
  }
  return roots
})

const currentOption = computed(() => {
  const key = String(props.modelValue ?? '')
  return props.options.find((option) => String(option.id) === key) || null
})

const visibleRows = computed<ChapterRow[]>(() => {
  const rows: ChapterRow[] = []
  const visit = (branch: ChapterBranch) => {
    const key = String(branch.option.id)
    const isExpanded = expanded.value.has(key)
    rows.push({
      option: branch.option,
      depth: branch.option.depth,
      hasChildren: branch.children.length > 0,
      expanded: isExpanded,
    })
    if (!isExpanded) return
    for (const child of branch.children) visit(child)
  }
  for (const root of branches.value) visit(root)
  return rows
})

function defaultExpanded(): Set<string> {
  const next = new Set<string>()
  for (const option of props.options) {
    if (option.depth === 1) next.add(String(option.id))
  }
  // 选中项太深时把祖先展开，重新打开面板能看到当前项。
  let parentId = currentOption.value?.parentId
  const byId = new Map(props.options.map((option) => [String(option.id), option]))
  while (parentId !== undefined && parentId !== null) {
    const key = String(parentId)
    if (next.has(key)) break
    next.add(key)
    parentId = byId.get(key)?.parentId
  }
  return next
}

watch(
  () => [props.options, props.modelValue] as const,
  () => {
    expanded.value = defaultExpanded()
  },
  { immediate: true },
)

function isActive(option: KnowledgeChapterOption): boolean {
  return String(option.id) === String(props.modelValue ?? '')
}

function toggle(id: number | string) {
  const key = String(id)
  const next = new Set(expanded.value)
  if (next.has(key)) next.delete(key)
  else next.add(key)
  expanded.value = next
}

function choose(option: KnowledgeChapterOption | null) {
  emit('update:modelValue', option ? String(option.id) : '')
  open.value = false
}

function closeOnOutside(event: MouseEvent) {
  const target = event.target as Node | null
  if (!target || !rootRef.value?.contains(target)) open.value = false
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') open.value = false
}

watch(open, (value) => {
  if (value) window.addEventListener('keydown', onKeydown)
  else window.removeEventListener('keydown', onKeydown)
})

onMounted(() => document.addEventListener('click', closeOnOutside))
onBeforeUnmount(() => {
  document.removeEventListener('click', closeOnOutside)
  window.removeEventListener('keydown', onKeydown)
})
</script>

<style scoped>
.chapter-select {
  position: relative;
  min-width: 0;
}
.chapter-trigger {
  display: flex;
  align-items: center;
  gap: 6px;
  min-height: 32px;
  min-width: 132px;
  max-width: 210px;
  padding: 5px 9px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  color: var(--ink);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}
.chapter-trigger:hover {
  border-color: var(--line-strong);
}
.chapter-trigger-text {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.chapter-trigger .icon {
  width: 12px;
  height: 12px;
  flex: none;
  margin-left: auto;
  color: var(--ink-3);
  transform: rotate(90deg);
}
.chapter-panel {
  position: absolute;
  top: calc(100% + 6px);
  left: 0;
  z-index: 40;
  width: 300px;
  max-height: 340px;
  overflow-y: auto;
  padding: 6px;
  border: 1px solid var(--line-strong);
  border-radius: var(--r-pop);
  background: var(--surface);
}
.chapter-all {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px;
  border: 0;
  border-radius: var(--r-lg);
  background: transparent;
  color: var(--ink-2);
  font: inherit;
  font-size: 12px;
  text-align: left;
  cursor: pointer;
}
.chapter-all:hover,
.chapter-all.is-active {
  background: var(--accent-soft);
  color: var(--accent);
}
.chapter-all small {
  color: var(--ink-4);
  font-size: 10.5px;
}
.chapter-tree-list {
  margin: 2px 0 0;
  padding: 0;
  list-style: none;
}
.chapter-tree-row {
  display: flex;
  align-items: center;
  gap: 2px;
  border-radius: var(--r-lg);
}
.chapter-tree-row:hover {
  background: var(--surface-2);
}
.chapter-tree-row.is-active {
  background: var(--accent-soft);
}
.chapter-fold,
.chapter-fold-spacer {
  flex: none;
  width: 22px;
  height: 26px;
}
.chapter-fold {
  display: grid;
  place-items: center;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--ink-3);
  cursor: pointer;
}
.chapter-fold .icon {
  width: 11px;
  height: 11px;
  transition: transform 0.16s var(--ease);
}
.chapter-fold .icon.is-open {
  transform: rotate(90deg);
}
.chapter-pick {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  height: 26px;
  padding: 0 8px 0 2px;
  border: 0;
  border-radius: var(--r-lg);
  background: transparent;
  color: var(--ink-2);
  font: inherit;
  font-size: 12px;
  text-align: left;
  cursor: pointer;
}
.chapter-tree-row.is-section .chapter-pick {
  font-size: 11.5px;
  color: var(--ink-3);
}
.chapter-tree-row.is-active .chapter-pick {
  color: var(--accent);
  font-weight: 600;
}
.chapter-pick span {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.chapter-pick small {
  flex: none;
  color: var(--ink-4);
  font-size: 10px;
}
</style>
