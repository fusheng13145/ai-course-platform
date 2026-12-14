<template>
  <div ref="root" class="cs" :class="{ 'is-open': open }">
    <button
      class="cs-trigger"
      type="button"
      :aria-expanded="open"
      aria-haspopup="listbox"
      :aria-label="'切换课程，当前 ' + currentName"
      @click="toggle(false)"
      @keydown.down.prevent="openList"
      @keydown.enter.prevent="openList"
      @keydown.space.prevent="openList"
    >
      <span class="cs-trigger-text">{{ currentName }}</span>
      <Icon name="chevron" class="cs-caret" />
    </button>

    <!--
      面板 Teleport 到 body：侧栏（.nav-scroll / .sidenav）是横向裁剪的滚动容器，
      绝对定位的下拉会被它按侧栏宽度切断（实测课程代码行被右缘切掉）。
      改为 body 级 fixed 定位后，面板宽度与侧栏解耦。
    -->
    <Teleport to="body">
      <div
        v-if="open"
        ref="menu"
        class="cs-menu"
        role="listbox"
        aria-label="课程列表"
        :style="menuStyle"
        @keydown.down.prevent="moveFocus(1)"
        @keydown.up.prevent="moveFocus(-1)"
      >
        <button
          v-for="(course, index) in courses"
          :key="course.id"
          class="cs-item"
          :class="{ 'is-current': course.id === modelValue }"
          type="button"
          role="option"
          :aria-selected="course.id === modelValue"
          :tabindex="index === activeIndex ? 0 : -1"
          :title="course.name"
          @click="pick(course.id)"
        >
          <span class="cs-item-name">{{ course.name }}</span>
          <span v-if="course.code" class="cs-item-code">{{ course.code }}</span>
        </button>
        <p v-if="!courses.length" class="cs-empty">暂无可切换的课程</p>
      </div>
    </Teleport>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import Icon from '../../../design/components/Icon.vue'
import type { CourseCard } from '../api/index'

const props = defineProps<{
  courses: CourseCard[]
  modelValue: number
}>()
const emit = defineEmits<{ change: [string] }>()

/** 面板最小宽度：课程名与课程代码都要完整可读，不能被侧栏宽度切掉 */
const MENU_MIN_W = 268
/** 面板最大高度：超出后内部滚动，不把页面撑长 */
const MENU_MAX_H = 340

const open = ref(false)
const root = ref<HTMLElement | null>(null)
const menu = ref<HTMLElement | null>(null)
const activeIndex = ref(-1)
const pos = ref({ left: 0, top: 0, width: MENU_MIN_W, maxHeight: MENU_MAX_H, openUp: false })

const currentName = computed(
  () => props.courses.find((course) => course.id === props.modelValue)?.name || '课程',
)

const menuStyle = computed(() => ({
  left: `${pos.value.left}px`,
  top: `${pos.value.top}px`,
  width: `${pos.value.width}px`,
  maxHeight: `${pos.value.maxHeight}px`,
  transform: pos.value.openUp ? 'translateY(-100%)' : 'none',
}))

/**
 * 面板定位：以触发器为锚，宽度至少 MENU_MIN_W；
 * 下方空间不足时改为向上展开（translateY(-100%)），避免顶出视口。
 */
function place() {
  const trigger = root.value?.querySelector('.cs-trigger') as HTMLElement | null
  if (!trigger) return
  const r = trigger.getBoundingClientRect()
  const width = Math.max(MENU_MIN_W, Math.round(r.width))
  const below = window.innerHeight - r.bottom - 12
  const above = r.top - 12
  const openUp = below < 180 && above > below
  const maxHeight = Math.max(160, Math.min(MENU_MAX_H, openUp ? above : below))
  pos.value = {
    left: Math.round(Math.min(r.left, window.innerWidth - width - 12)),
    top: Math.round(openUp ? r.top - 6 : r.bottom + 6),
    width,
    maxHeight,
    openUp,
  }
}

/**
 * @param focusFirst 键盘打开时为 true：把焦点移进面板第一项；
 *                   鼠标点击时为 false：不抢走触发器焦点。
 */
function toggle(focusFirst = false) {
  if (open.value) {
    open.value = false
    return
  }
  open.value = true
  place()
  const idx = props.courses.findIndex((course) => course.id === props.modelValue)
  activeIndex.value = idx >= 0 ? idx : 0
  nextTick(() => {
    place()
    if (focusFirst) focusItem(activeIndex.value)
  })
}

function openList() {
  if (!open.value) toggle(true)
}

function pick(id: number) {
  open.value = false
  emit('change', String(id))
}

/** 键盘上下键在选项间移动焦点；到边界后停住，不循环 */
function moveFocus(step: number) {
  if (!props.courses.length) return
  const next = Math.min(props.courses.length - 1, Math.max(0, activeIndex.value + step))
  activeIndex.value = next
  focusItem(next)
}

function focusItem(index: number) {
  const items = menu.value?.querySelectorAll('.cs-item') as NodeListOf<HTMLElement> | undefined
  items?.[index]?.focus()
}

function onDocPointer(event: MouseEvent) {
  if (!open.value) return
  const target = event.target as Node
  if (root.value?.contains(target)) return
  if (menu.value?.contains(target)) return
  open.value = false
}

function onKey(event: KeyboardEvent) {
  if (!open.value) return
  if (event.key === 'Escape') {
    open.value = false
    ;(root.value?.querySelector('.cs-trigger') as HTMLElement | null)?.focus()
    return
  }
  if (event.key === 'Tab') open.value = false
}

/**
 * 页面滚动时锚点失效：直接收起，避免面板与触发器脱节。
 * 只认 window / document 自身的滚动——面板内部列表滚动（focus 定位选项时
 * 会触发）必须放过，否则刚打开就被自己关掉。
 */
function onScroll(event: Event) {
  if (!open.value) return
  const target = event.target as EventTarget | null
  // 只认 window / document 自身的滚动
  if (target && target !== (window as EventTarget) && target !== (document as EventTarget)) return
  open.value = false
}

onMounted(() => {
  document.addEventListener('pointerdown', onDocPointer)
  document.addEventListener('keydown', onKey)
  window.addEventListener('resize', onScroll)
  window.addEventListener('scroll', onScroll, true)
})
onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', onDocPointer)
  document.removeEventListener('keydown', onKey)
  window.removeEventListener('resize', onScroll)
  window.removeEventListener('scroll', onScroll, true)
})
</script>

<style scoped>
/* 课程切换：自定义下拉，替掉原生 select。
   原生 select 展开后是系统默认样式（白底方角、选项挤在一行），
   与本站的细线圆角风格完全不搭，且课程名与代码会被挤成一行。 */
.cs {
  position: relative;
  min-width: 0;
  flex: 1;
}
.cs-trigger {
  display: flex;
  width: 100%;
  min-width: 0;
  align-items: center;
  gap: 8px;
  padding: 6px 8px 6px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface-2);
  color: var(--ink);
  font: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition:
    background-color 0.15s var(--ease),
    border-color 0.15s var(--ease);
}
.cs-trigger:hover {
  background: var(--surface);
  border-color: var(--line-strong);
}
.cs-trigger:focus-visible {
  outline: none;
  box-shadow: var(--focus);
}
.cs-trigger-text {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  line-height: 1.5;
}
/* 图标与文字基线对齐：图标不参与伸缩，垂直居中 */
.cs-caret {
  width: 13px;
  height: 13px;
  flex: none;
  align-self: center;
  color: var(--ink-4);
  transition: transform 0.18s var(--ease);
}
.cs.is-open .cs-caret {
  transform: rotate(90deg);
}

/* 面板：Teleport 到 body 后用 fixed 定位（坐标由脚本写入内联 style）。
   这里只给视觉，位置/尺寸一律走 :style，避免与侧栏宽度耦合。 */
.cs-menu {
  position: fixed;
  z-index: 300;
  display: flex;
  flex-direction: column;
  gap: 2px;
  overflow-y: auto;
  padding: 6px;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
  box-shadow: var(--sh-pop);
}
.cs-item {
  display: flex;
  flex-direction: column;
  gap: 1px;
  padding: 7px 10px;
  border: 0;
  border-radius: var(--r-ctl);
  background: none;
  color: var(--ink);
  font: inherit;
  text-align: left;
  cursor: pointer;
}
.cs-item:hover {
  background: var(--accent-soft);
}
.cs-item:focus-visible {
  outline: none;
  box-shadow: var(--focus);
}
.cs-item.is-current {
  background: var(--accent-soft);
}
.cs-item-name {
  overflow: hidden;
  font-size: 13px;
  line-height: 1.45;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cs-item-code {
  overflow: hidden;
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 11px;
  line-height: 1.35;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cs-empty {
  margin: 0;
  padding: 10px;
  color: var(--ink-4);
  font-size: 12px;
  text-align: center;
}
</style>
