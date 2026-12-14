<template>
  <section class="points-tab" aria-label="课程任务">
    <div v-if="outline" class="points-progress">
      <span class="points-progress-label">
        已完成任务点：<b>{{ outline.taskPointDone }}/{{ outline.taskPointTotal }}</b>
      </span>
      <div
        class="points-progress-bar"
        role="progressbar"
        aria-label="任务点完成度"
        aria-valuemin="0"
        aria-valuemax="100"
        :aria-valuenow="outline.completionPercent"
      >
        <i :style="{ width: `${outline.completionPercent}%` }"></i>
      </div>
    </div>

    <div v-if="error" class="callout danger" role="alert">
      <span>{{ error }}</span>
      <button class="btn btn-sm" type="button" :disabled="loading" @click="load">重试</button>
    </div>

    <div v-else-if="outline" class="card">
      <header class="card-head">
        <div>
          <h2>任务</h2>
        </div>
        <div class="course-tab-actions">
          <div class="tabs" role="tablist" aria-label="任务筛选">
            <button
              v-for="option in FILTERS"
              :key="option.value"
              type="button"
              role="tab"
              :class="{ 'is-active': filter === option.value }"
              :aria-selected="filter === option.value"
              @click="filter = option.value"
            >
              {{ option.label }}
            </button>
          </div>
        </div>
      </header>

      <p v-if="!rows.length" class="points-empty">
        <b>{{
          filter === 'pending'
            ? '没有待完成的任务点'
            : filter === 'done'
              ? '还没有完成的任务点'
              : '本课程还没有任务点'
        }}</b>
      </p>
      <ul v-else class="points-list">
        <li v-for="row in rows" :key="`${row.chapter.id}-${row.item.id}`">
          <button class="points-row" type="button" @click="open(row)">
            <span class="points-dot" :class="{ 'is-done': row.item.completed }" aria-hidden="true">
              <Icon v-if="row.item.completed" name="check" />
            </span>
            <span class="points-chapter">{{ row.chapter.title }}</span>
            <b class="points-title">{{ row.item.title }}</b>
            <span class="chip chip-mute">{{
              ITEM_TYPE_LABEL[row.item.itemType] || row.item.itemType
            }}</span>
            <span class="points-cond">{{ completionCondition(row.item) }}</span>
            <span class="points-state">{{ row.item.completed ? '已完成' : '去完成' }}</span>
          </button>
        </li>
      </ul>
    </div>
    <p v-else-if="loading" class="points-empty">任务加载中…</p>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import chapterApi from '@/features/course/api/chapter'
import Icon from '../../../../design/components/Icon.vue'
import { unwrap } from '@/shared/utils/response'
import {
  chapterLearnPath,
  completionCondition,
  flattenTaskPoints,
  ITEM_TYPE_LABEL,
  normalizeOutline,
  numberChapters,
  type ChapterOutline,
  type OutlineChapter,
  type OutlineItem,
} from '@/shared/utils/chapterOutline'

/** 学生「任务」页签：全课程任务点清单（学习通式），与目录页同一份大纲读数。 */
const FILTERS = [
  { value: 'all', label: '全部' },
  { value: 'pending', label: '未完成' },
  { value: 'done', label: '已完成' },
] as const

const props = defineProps<{ courseId: number }>()
const router = useRouter()

const outline = ref<ChapterOutline | null>(null)
const loading = ref(false)
const error = ref('')
const filter = ref<'all' | 'pending' | 'done'>('all')

const rows = computed(() => {
  const numbers = numberChapters(outline.value?.chapters || [])
  return flattenTaskPoints(outline.value?.chapters || [], numbers).filter((row) => {
    if (filter.value === 'pending') return !row.item.completed
    if (filter.value === 'done') return row.item.completed
    return true
  })
})

function open(row: { chapter: OutlineChapter; item: OutlineItem }) {
  void router.push(chapterLearnPath(props.courseId, row.chapter.id, row.item.id))
}

async function load() {
  if (!props.courseId) return
  loading.value = true
  error.value = ''
  try {
    outline.value = normalizeOutline(unwrap(await chapterApi.getStudentOutline(props.courseId)))
  } catch {
    outline.value = null
    error.value = '任务加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

onMounted(load)
watch(() => props.courseId, load)
</script>

<style scoped>
.points-tab {
  display: grid;
  gap: 14px;
}
.points-progress {
  display: grid;
  grid-template-columns: auto minmax(160px, 420px);
  align-items: center;
  gap: 12px;
}
.points-progress-label {
  color: var(--ink-2);
  font-size: 13px;
  white-space: nowrap;
}
.points-progress-label b {
  color: var(--ink);
  font-family: var(--font-mono);
}
.points-progress-bar {
  height: 6px;
  overflow: hidden;
  border-radius: var(--r-chip);
  background: var(--surface-3);
}
.points-progress-bar i {
  display: block;
  height: 100%;
  border-radius: var(--r-chip);
  background: var(--accent);
}
.points-list {
  display: grid;
  margin: 0;
  padding: 0 0 8px;
  list-style: none;
}
.points-row {
  display: flex;
  width: 100%;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  min-height: 42px;
  padding: 6px 12px;
  border: 0;
  border-bottom: 1px solid var(--line-soft);
  background: none;
  color: var(--ink-2);
  font: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
}
.points-row:hover {
  background: var(--surface-2);
  color: var(--ink);
}
.points-row:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: -2px;
}
.points-dot {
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
.points-dot.is-done {
  border-color: var(--ok);
  background: var(--ok);
}
.points-dot .icon {
  width: 10px;
  height: 10px;
}
.points-chapter {
  max-width: 160px;
  overflow: hidden;
  color: var(--ink-3);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.points-title {
  min-width: 0;
  color: var(--ink);
}
.points-cond {
  color: var(--ink-3);
  font-size: 12px;
}
.points-state {
  margin-left: auto;
  color: var(--accent);
  font-size: 12px;
}
.points-empty {
  margin: 0;
  padding: 28px 0;
  color: var(--ink-3);
  font-size: 13px;
  text-align: center;
}
@media (max-width: 720px) {
  .points-progress {
    grid-template-columns: 1fr;
    gap: 8px;
  }
}
</style>
