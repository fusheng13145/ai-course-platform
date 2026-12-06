<template>
  <!-- 次要操作的收口容器：一个「更多」按钮 + 弹出菜单。
       页头的按钮超过 3 个时，把低频项收进这里，标题行只留高频动作与刷新。 -->
  <div class="overflow-menu" :class="{ 'is-open': open }">
    <button
      class="btn btn-sm btn-ghost overflow-menu-trigger"
      :class="{ 'is-icon': iconOnly }"
      type="button"
      aria-haspopup="menu"
      :aria-expanded="open ? 'true' : 'false'"
      :aria-label="iconOnly ? label : undefined"
      :title="iconOnly ? label : undefined"
      :disabled="disabled"
      @click="toggle"
      @keydown.esc="close"
    >
      <template v-if="iconOnly">
        <Icon name="more" />
      </template>
      <template v-else>
        {{ label }}
        <Icon class="overflow-menu-caret" name="chevron" />
      </template>
    </button>
    <div
      v-if="open"
      class="overflow-menu-scrim"
      aria-hidden="true"
      @click="close"
    ></div>
    <div
      v-if="open"
      class="overflow-menu-panel"
      role="menu"
      :aria-label="label"
      @keydown.esc.stop="close"
    >
      <button
        v-for="item in items"
        :key="item.key"
        class="overflow-menu-item"
        :class="{ 'is-danger': item.danger }"
        type="button"
        role="menuitem"
        :disabled="item.disabled"
        @click="pick(item)"
      >
        {{ item.label }}
      </button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import Icon from './Icon.vue'

export interface OverflowMenuItem {
  key: string
  label: string
  disabled?: boolean
  danger?: boolean
  run: () => void
}

withDefaults(
  defineProps<{
    items: OverflowMenuItem[]
    label?: string
    disabled?: boolean
    /** 行内场景（列表每行一个）用三点图标，不占文字宽度 */
    iconOnly?: boolean
  }>(),
  { label: '更多', disabled: false, iconOnly: false },
)

const open = ref(false)

function toggle() {
  open.value = !open.value
}

function close() {
  open.value = false
}

function pick(item: OverflowMenuItem) {
  if (item.disabled) return
  close()
  item.run()
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') close()
}

watch(open, (value) => {
  if (value) window.addEventListener('keydown', onKeydown)
  else window.removeEventListener('keydown', onKeydown)
})

onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<style scoped>
.overflow-menu {
  position: relative;
  display: inline-flex;
}

.overflow-menu-caret {
  width: 12px;
  height: 12px;
  margin-left: 4px;
  transform: rotate(90deg);
  transition: transform 0.16s var(--ease);
}

/* 行内三点触发器：与列表行的 text-btn 同高（24px），不带边框与底色 */
.overflow-menu-trigger.is-icon {
  width: 26px;
  height: 24px;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--ink-3);
}

.overflow-menu-trigger.is-icon:hover:not(:disabled) {
  background: var(--surface-2);
  color: var(--ink);
}

.overflow-menu-trigger.is-icon :deep(.icon) {
  width: 15px;
  height: 15px;
}

.overflow-menu.is-open .overflow-menu-caret {
  transform: rotate(-90deg);
}

.overflow-menu-scrim {
  position: fixed;
  inset: 0;
  z-index: 30;
}

.overflow-menu-panel {
  position: absolute;
  top: calc(100% + 4px);
  right: 0;
  z-index: 31;
  display: flex;
  flex-direction: column;
  min-width: 148px;
  padding: 4px;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
  box-shadow: 0 12px 28px rgb(15 23 20 / 12%);
}

.overflow-menu-item {
  display: flex;
  align-items: center;
  width: 100%;
  height: 30px;
  padding: 0 10px;
  border: 0;
  border-radius: var(--r-ctl);
  background: transparent;
  color: var(--ink-2);
  font-size: 12.5px;
  text-align: left;
  cursor: pointer;
}

.overflow-menu-item:hover:not(:disabled) {
  background: var(--surface-2);
  color: var(--ink);
}

.overflow-menu-item:disabled {
  color: var(--ink-4);
  cursor: not-allowed;
}

.overflow-menu-item.is-danger {
  color: var(--danger, #b3261e);
}
</style>
