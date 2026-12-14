<script setup lang="ts">
/**
 * 课程卡（课程中心 / 课程库共用）
 *
 * 2026-12-06 重做（对齐学习通）：卡片只回答三件事——这是哪门课、学到哪了、怎么进去。
 * 封面图 + 课程名 + 一行元信息 + 进度条，其余（章节清单、任务点、资料数）留给课程详情页。
 *
 * 顺带去掉每张卡的章节请求：原来列表页十几张卡会同时打出十几个 /chapters 请求，
 * 只为在卡里显示三行章节名；这部分信息在详情页第一章就能看到，不值得首屏这个代价。
 */
import { computed } from 'vue'
import type { CourseCard } from '../api/index'
import type { Role } from '../../../app/navigation/nav'
import Icon from '../../../design/components/Icon.vue'
import { courseCover } from '../../../design/courseCovers'

const props = defineProps<{
  course: CourseCard
  role: Role
  dropping?: boolean
  spotlight?: boolean
  approval?: string
}>()

const emit = defineEmits<{
  open: [id: number]
  drop: [course: CourseCard]
  spotlight: [id: number | null]
}>()

const cover = computed(() => courseCover(props.course.name, props.course.code, props.course.id))

const metaText = computed(() => {
  const parts = [props.course.code, props.course.semester, props.course.teacher].filter(
    Boolean,
  ) as string[]
  return parts.join(' · ')
})

const statusText = computed(() => String(props.course.status || '').trim())
const approvalView = computed(() => {
  const raw = String(props.approval || props.course.status || '').toUpperCase()
  if (raw === 'PENDING') return { text: '待审批', cls: 'chip-warn' }
  if (raw === 'REJECTED') return { text: '已驳回', cls: 'chip-danger' }
  if (raw === 'DRAFT') return { text: '草稿', cls: 'chip-mute' }
  if (raw === 'INACTIVE') return { text: '停用', cls: 'chip-danger' }
  if (raw === 'ACTIVE' || raw === 'APPROVED') return { text: '已通过', cls: 'chip-ok' }
  return { text: statusText.value || '已通过', cls: 'chip-ok' }
})
const progressText = computed(() =>
  props.course.progress === null ? '--' : `${Math.round(props.course.progress)}%`,
)
const progressWidth = computed(() => `${Math.max(0, Math.min(100, props.course.progress || 0))}%`)

/** 卡片底部左侧只放一条"卡片没说清的信息"：学生端进度条已经表达进度，不再重复一次「学习进度」。 */
const footNote = computed(() => {
  if (props.role === 'admin') {
    return props.course.students ? `${props.course.students} 名学生` : '查看课程档案'
  }
  if (props.course.pending) return `${props.course.pending} 项待处理`
  return props.role === 'teacher' ? '班级均进度' : ''
})

function openCard(event?: Event) {
  if (event) event.stopPropagation()
  emit('open', props.course.id)
}
</script>

<template>
  <article
    class="cf"
    :class="{ 'is-spotlight': spotlight }"
    tabindex="0"
    :aria-label="`打开课程 ${course.name}`"
    @click="openCard()"
    @keydown.enter="openCard()"
    @mouseenter="emit('spotlight', course.id)"
    @mouseleave="emit('spotlight', null)"
    @focus="emit('spotlight', course.id)"
    @blur="emit('spotlight', null)"
  >
    <div class="cf-cover">
      <img :src="cover" alt="" loading="lazy" decoding="async" />
      <span v-if="role === 'admin'" class="chip cf-cover-chip" :class="approvalView.cls">
        {{ approvalView.text }}
      </span>
    </div>

    <div class="cf-body">
      <h3 class="cf-title" :title="course.name">{{ course.name }}</h3>
      <p v-if="metaText" class="cf-meta">{{ metaText }}</p>

      <div v-if="role !== 'admin'" class="cf-progress">
        <div class="track cf-track"><i :style="{ width: progressWidth }"></i></div>
        <span class="cf-pct">{{ progressText }}</span>
      </div>

      <footer class="cf-foot">
        <span v-if="footNote" class="cf-note">{{ footNote }}</span>
        <span class="cf-actions">
          <button
            v-if="role === 'student'"
            class="text-btn cf-drop"
            :disabled="dropping"
            @click.stop="emit('drop', course)"
          >
            退选
          </button>
          <button class="text-btn cf-open" @click.stop="openCard()">
            {{ role === 'admin' ? '查看' : '打开课程' }}
            <Icon name="arrow" />
          </button>
        </span>
      </footer>
    </div>
  </article>
</template>

<style scoped>
.cf {
  position: relative;
  display: flex;
  flex-direction: column;
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--white-line);
  border-radius: var(--r-tile);
  background: var(--glass-2);
  box-shadow: var(--sh-card);
  cursor: pointer;
  transition:
    border-color 0.24s ease,
    box-shadow 0.24s ease,
    background 0.18s ease;
}
.cf:hover,
.cf:focus-visible {
  border-color: var(--line-strong);
}
.cf:focus-visible {
  outline: none;
  box-shadow: var(--focus);
}
.cf.is-spotlight {
  border-color: var(--accent);
  box-shadow: inset 0 0 0 1px var(--accent-soft);
}

/* 封面：16:9，通栏贴边（卡片自己裁圆角），无 hover 缩放——这份界面不做上浮动效 */
.cf-cover {
  position: relative;
  aspect-ratio: 16 / 9;
  background: var(--surface-2);
}
.cf-cover img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
}
/* 暗色下米白底封面会亮成一块，压下去一点，和卡体对齐 */
body[data-theme='dark'] .cf-cover img {
  filter: brightness(0.86) saturate(0.9);
}
.cf-cover-chip {
  position: absolute;
  top: 8px;
  right: 8px;
}

.cf-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  padding: 8px 10px 8px;
}

.cf-title {
  margin: 0;
  overflow: hidden;
  color: var(--ink);
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.32;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cf-meta {
  margin: 2px 0 0;
  overflow: hidden;
  color: var(--ink-4);
  font-size: 10.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cf-progress {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-top: 7px;
}
/* 全局 .track 的 i 只有圆角与渐变，没有 display/height——旧卡里进度条看不见就是这个原因。
   这里补上 display:block / height:100%，并用 body 前缀压过 space.css 的 6px 轨道高度。 */
body[data-app='ui'] .cf-track {
  flex: 1;
  height: 4px;
}
body[data-app='ui'] .cf-track i {
  display: block;
  height: 100%;
}
.cf-pct {
  flex: none;
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: 10.5px;
  font-variant-numeric: tabular-nums;
}

.cf-foot {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  margin-top: auto;
  padding-top: 6px;
}
.cf-note {
  min-width: 0;
  margin-right: auto;
  overflow: hidden;
  color: var(--ink-4);
  font-size: 10.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cf-actions {
  display: flex;
  flex: none;
  align-items: center;
  gap: 9px;
}
.cf-actions .cf-drop,
.cf-actions .cf-open {
  height: 20px;
  padding: 0 2px;
  font-size: 11px;
}
.cf-actions .cf-open {
  color: var(--accent);
  font-weight: 550;
}
.cf-actions .cf-open:hover {
  color: var(--accent-strong);
}
.cf-actions .cf-drop {
  color: var(--ink-4);
}
.cf-actions .cf-drop:hover {
  color: var(--danger);
}

@media (prefers-reduced-motion: reduce) {
  .cf {
    transition-duration: 0s !important;
  }
}
</style>
