<template>
  <aside class="course-aside" aria-label="课程速览">
    <section v-if="focus" class="ca-focus card">
      <header class="ca-head">
        <span>继续学习</span>
        <em>{{ Math.round(focus.progress) }}%</em>
      </header>
      <div class="ca-focus-main">
        <div class="ca-focus-copy">
          <h2>{{ focus.name }}</h2>
          <p>
            <span v-if="focus.code">{{ focus.code }}</span>
            <span v-if="focus.teacher">{{ focus.teacher }}</span>
            <span v-if="focus.semester">{{ focus.semester }}</span>
          </p>
        </div>
        <ProgressRing :value="focus.progress" :size="54" compact label="课程进度" />
      </div>
      <div class="ca-focus-ticks" aria-hidden="true">
        <i v-for="n in 12" :key="n" :class="{ 'is-on': n <= focusTicks }"></i>
      </div>
      <button class="btn btn-primary btn-block ca-open" @click="emit('open', focus.id)">
        进入课程
        <Icon name="arrow" />
      </button>
    </section>

    <section class="ca-index card">
      <header class="ca-head">
        <span>课程进度</span>
        <em>{{ courses.length }}</em>
      </header>
      <div class="ca-index-list">
        <button
          v-for="(course, index) in ranked"
          :key="course.id"
          class="ca-row"
          :class="{ 'is-focus': focus?.id === course.id }"
          @mouseenter="emit('spotlight', course.id)"
          @mouseleave="emit('spotlight', null)"
          @focus="emit('spotlight', course.id)"
          @blur="emit('spotlight', null)"
          @click="emit('open', course.id)"
        >
          <span class="ca-row-no">{{ String(index + 1).padStart(2, '0') }}</span>
          <span class="ca-row-main">
            <b>{{ course.name }}</b>
            <em>{{ course.code || course.teacher || '—' }}</em>
          </span>
          <span class="ca-row-bar" aria-hidden="true">
            <i v-for="n in 8" :key="n" :class="{ 'is-on': n <= tickCount(course.progress) }"></i>
          </span>
          <span class="ca-row-pct">{{ Math.round(course.progress) }}%</span>
        </button>
      </div>
    </section>

    <section v-if="focus" class="ca-tools card">
      <header class="ca-head">
        <span>快捷入口</span>
        <em>{{ roleLabel }}</em>
      </header>
      <div class="ca-tool-grid">
        <button
          v-for="tool in tools"
          :key="tool.tab"
          class="ca-tool"
          @click="emit('openTab', focus.id, tool.tab)"
        >
          <Icon :name="tool.icon" />
          <span>{{ tool.label }}</span>
        </button>
      </div>
      <div v-if="studentTotal || pendingTotal" class="ca-tally">
        <span v-if="studentTotal"
          ><b>{{ studentTotal }}</b> 名学生</span
        >
        <span v-if="pendingTotal" class="is-attention"
          ><b>{{ pendingTotal }}</b> 待处理</span
        >
      </div>
    </section>
  </aside>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { CourseCard } from '../data/api'
import type { Role } from '../nav'
import Icon from './Icon.vue'
import ProgressRing from './ProgressRing.vue'

const props = defineProps<{
  courses: CourseCard[]
  role: Role
}>()

const emit = defineEmits<{
  open: [id: number]
  openTab: [id: number, tab: string]
  spotlight: [id: number | null]
}>()

const ranked = computed(() =>
  [...props.courses].sort((a, b) => {
    const doneA = a.progress >= 100 ? 1 : 0
    const doneB = b.progress >= 100 ? 1 : 0
    if (doneA !== doneB) return doneA - doneB
    return b.progress - a.progress
  }),
)

/** 优先推荐尚未完成的课程；全部完成时回落到第一门课程。 */
const focus = computed(
  () => ranked.value.find((course) => course.progress < 100) || ranked.value[0],
)

const focusTicks = computed(() => tickCount(focus.value?.progress ?? 0, 12))
const studentTotal = computed(() =>
  props.courses.reduce((sum, course) => sum + (course.students || 0), 0),
)
const pendingTotal = computed(() =>
  props.courses.reduce((sum, course) => sum + (course.pending || 0), 0),
)
const roleLabel = computed(() => {
  if (props.role === 'student') return '学生'
  if (props.role === 'teacher') return '教师'
  return '管理员'
})

const tools = computed(() => {
  if (props.role === 'teacher') {
    return [
      { tab: 'grading', label: '批阅', icon: 'clipboard' },
      { tab: 'chapters', label: '章节', icon: 'book' },
      { tab: 'graph', label: '图谱', icon: 'graph' },
      { tab: 'analytics', label: '分析', icon: 'chart' },
    ]
  }
  if (props.role === 'student') {
    return [
      { tab: 'chapters', label: '章节', icon: 'book' },
      { tab: 'tasks', label: '作业', icon: 'clipboard' },
      { tab: 'graph', label: '图谱', icon: 'graph' },
      { tab: 'ai', label: 'AI 助手', icon: 'sparkle' },
    ]
  }
  return [
    { tab: 'overview', label: '概览', icon: 'dashboard' },
    { tab: 'grades', label: '成绩', icon: 'award' },
    { tab: 'graph', label: '图谱', icon: 'graph' },
    { tab: 'analytics', label: '分析', icon: 'chart' },
  ]
})

function tickCount(progress: number, total = 8): number {
  const value = Number(progress)
  if (!Number.isFinite(value)) return 0
  return Math.max(0, Math.min(total, Math.round((value / 100) * total)))
}
</script>

<style scoped>
.course-aside {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 10px;
}
.ca-focus,
.ca-index,
.ca-tools {
  padding: 12px;
}
.ca-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}
.ca-head span {
  color: var(--ink-3);
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.07em;
}
.ca-head em {
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 9.5px;
  font-style: normal;
}
.ca-focus-main {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}
.ca-focus-copy {
  min-width: 0;
  flex: 1;
}
.ca-focus-copy h2 {
  margin: 0;
  overflow: hidden;
  color: var(--ink);
  font-size: 15px;
  font-weight: 600;
  line-height: 1.35;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ca-focus-copy p {
  display: flex;
  min-width: 0;
  flex-wrap: wrap;
  gap: 3px 7px;
  margin: 5px 0 0;
  color: var(--ink-3);
  font-size: 10.5px;
}
.ca-focus-copy p span + span::before {
  margin-right: 7px;
  color: var(--line-strong);
  content: '·';
}
.ca-focus-ticks {
  display: flex;
  gap: 0;
  margin: 12px 0 10px;
  overflow: hidden;
  border-radius: var(--r-bar);
}
.ca-focus-ticks i,
.ca-row-bar i {
  height: 3px;
  flex: 1;
  border-radius: var(--r-none);
  background: var(--surface-3);
}
.ca-focus-ticks i.is-on,
.ca-row-bar i.is-on {
  background: var(--accent);
}
.ca-open {
  height: 34px;
  font-size: 12px;
}
.ca-index-list {
  display: grid;
  gap: 2px;
}
.ca-row {
  display: grid;
  grid-template-columns: 18px minmax(0, 1fr) 52px 30px;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 7px 5px;
  border: 0;
  border-radius: var(--r-xs);
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition:
    background 0.14s ease,
    color 0.14s ease;
}
.ca-row:hover,
.ca-row:focus-visible,
.ca-row.is-focus {
  background: var(--accent-soft);
  outline: none;
}
.ca-row-no {
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 9px;
}
.ca-row-main {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 1px;
}
.ca-row-main b {
  overflow: hidden;
  color: var(--ink);
  font-size: 11px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ca-row-main em {
  overflow: hidden;
  color: var(--ink-4);
  font-style: normal;
  font-family: var(--font-mono);
  font-size: 9px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ca-row-bar {
  display: flex;
  gap: 0;
  overflow: hidden;
  border-radius: var(--r-bar);
}
.ca-row-bar i {
  height: 2px;
}
.ca-row-pct {
  color: var(--ink-2);
  font-family: var(--font-mono);
  font-size: 9.5px;
  text-align: right;
}
.ca-tool-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 5px;
}
.ca-tool {
  display: flex;
  min-width: 0;
  height: 34px;
  align-items: center;
  gap: 7px;
  padding: 0 8px;
  border: 1px solid var(--line);
  border-radius: var(--r-xs);
  background: var(--surface-2);
  color: var(--ink-2);
  font-size: 10.5px;
  text-align: left;
  cursor: pointer;
  transition:
    border-color 0.14s ease,
    background 0.14s ease,
    color 0.14s ease;
}
.ca-tool:hover,
.ca-tool:focus-visible {
  border-color: var(--accent);
  background: var(--accent-soft);
  color: var(--accent-strong);
  outline: none;
}
.ca-tool .icon {
  width: 14px;
  height: 14px;
  flex: none;
  color: var(--accent);
}
.ca-tally {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 12px;
  margin-top: 9px;
  padding-top: 8px;
  border-top: 1px solid var(--line-soft);
  color: var(--ink-4);
  font-size: 9.5px;
}
.ca-tally b {
  color: var(--ink-2);
  font-family: var(--font-mono);
  font-size: 10.5px;
  font-weight: 500;
}
.ca-tally .is-attention b {
  color: var(--accent);
}
@media (prefers-reduced-motion: reduce) {
  .ca-row,
  .ca-tool {
    transition-duration: 0.01ms;
  }
}
</style>
