<template>
  <!--
    章节导航面板（超星式「左栏目录」）：
    本章任务点 + 全部章节两段。本组件是目录的唯一实现——
    桌面三栏时挂在左栏常驻，窄屏时同一份组件被搬进抽屉，不另写一套。
  -->
  <div class="toc-panel">
    <input
      :value="keyword"
      type="search"
      class="input toc-search"
      placeholder="搜索本章任务点"
      aria-label="搜索本章任务点"
      @input="onKeyword"
    />
    <ul class="toc-list">
      <li v-for="row in rows" :key="`${row.item.id}-${row.index}`">
        <button
          type="button"
          class="toc-row"
          :class="{ 'is-active': activeItemId === row.item.id }"
          @click="emit('jump', row.item)"
        >
          <span
            class="toc-dot"
            :class="{ 'is-task': row.item.isTaskPoint, 'is-done': row.item.completed }"
            aria-hidden="true"
          >
            <Icon v-if="row.item.completed" name="check" />
          </span>
          <span class="toc-title">{{ row.item.title }}</span>
          <em v-if="row.item.isTaskPoint">{{
            row.item.completed ? '完成' : completionCondition(row.item)
          }}</em>
        </button>
      </li>
      <li v-if="!rows.length" class="toc-empty">
        {{ keyword.trim() ? '没有匹配的任务点' : '本章暂无任务点' }}
      </li>
    </ul>

    <h3 class="toc-sub">全部章节</h3>
    <ul class="toc-list">
      <li v-for="chapter in chapters" :key="chapter.id">
        <button
          type="button"
          class="toc-row"
          :class="{ 'is-current': chapter.id === currentChapterId, 'is-locked': chapter.locked }"
          :disabled="chapter.locked"
          @click="!chapter.locked && emit('goChapter', chapter.id)"
        >
          <span class="toc-number">{{ chapter.number }}</span>
          <span class="toc-title">{{ chapter.title }}</span>
          <em v-if="chapter.locked">待解锁</em>
          <em v-else-if="chapter.taskPointTotal"
            >{{ chapter.taskPointDone }}/{{ chapter.taskPointTotal }}</em
          >
        </button>
      </li>
    </ul>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import Icon from '../../../design/components/Icon.vue'
import { completionCondition, type OutlineChapter, type OutlineItem } from '@/shared/utils/chapterOutline'

const props = defineProps<{
  /** 本章任务点 */
  items: OutlineItem[]
  /** 课程全部章节（带序号） */
  chapters: Array<OutlineChapter & { number: string }>
  /** 当前所在章节 */
  currentChapterId: number
  /** 当前任务点 */
  activeItemId: number | null
  /** 任务点搜索关键词 */
  keyword: string
}>()

const emit = defineEmits<{
  jump: [OutlineItem]
  goChapter: [number]
  'update:keyword': [string]
}>()

/** 关键词过滤本章任务点：命中标题才保留（大小写不敏感） */
const rows = computed(() => {
  const needle = props.keyword.trim().toLowerCase()
  return props.items
    .map((item, index) => ({ item, index }))
    .filter(({ item }) => !needle || item.title.toLowerCase().includes(needle))
})

function onKeyword(event: Event) {
  emit('update:keyword', (event.target as HTMLInputElement).value)
}
</script>

<style scoped>
.toc-panel {
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.input.toc-search {
  height: 32px;
  margin-bottom: 8px;
  font-size: 13px;
}
.toc-list {
  margin: 0;
  padding: 0;
  list-style: none;
}
.toc-empty {
  padding: 6px 8px;
  color: var(--ink-4);
  font-size: 12px;
}
.toc-row {
  display: flex;
  width: 100%;
  align-items: center;
  gap: 8px;
  min-height: 36px;
  padding: 4px 8px;
  border: 0;
  border-radius: var(--r-ctl);
  background: none;
  color: var(--ink-2);
  font: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
}
.toc-row:hover,
.toc-row.is-active {
  background: var(--accent-soft);
  color: var(--ink);
}
.toc-row.is-current {
  font-weight: 600;
}
.toc-row.is-locked {
  color: var(--ink-3);
  cursor: not-allowed;
}
.toc-dot {
  display: grid;
  place-items: center;
  width: 16px;
  height: 16px;
  flex: none;
  border: 1.5px solid var(--line-strong);
  border-radius: var(--r-circle);
  background: var(--surface);
  color: var(--surface);
}
.toc-dot.is-task {
  border-color: var(--ink-4);
}
.toc-dot.is-done {
  border-color: var(--ok);
  background: var(--ok);
}
.toc-dot .icon {
  width: 10px;
  height: 10px;
}
.toc-number {
  width: 20px;
  flex: none;
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: 12px;
}
.toc-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.toc-row em {
  color: var(--ink-3);
  font-size: 12px;
  font-style: normal;
  white-space: nowrap;
}
.toc-sub {
  margin: 14px 0 4px;
  padding: 0 8px;
  color: var(--ink-3);
  font-size: 12px;
  font-weight: 600;
}
</style>
