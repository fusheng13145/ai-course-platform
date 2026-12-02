<template>
  <div class="ticker" :aria-label="label">
    <div class="ticker-window">
      <div class="ticker-track" :style="{ '--ticker-duration': `${duration}s` }">
        <span v-for="(item, index) in doubled" :key="`${index}-${item}`" class="ticker-item">
          <i aria-hidden="true"></i>
          {{ item }}
        </span>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    items: string[]
    label?: string
    duration?: number
  }>(),
  { label: '平台能力索引', duration: 24 },
)

/** 复制一组用于无缝滚动；第二组对读屏隐藏，避免重复朗读。 */
const doubled = computed(() => [...props.items, ...props.items])
</script>

<style scoped>
.ticker {
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface-2);
}
.ticker-window {
  overflow: hidden;
  white-space: nowrap;
}
.ticker-track {
  display: inline-flex;
  min-width: max-content;
  animation: ticker-shift var(--ticker-duration, 24s) linear infinite;
}
.ticker:hover .ticker-track,
.ticker:focus-within .ticker-track {
  animation-play-state: paused;
}
.ticker-item {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 8px 14px;
  border-right: 1px solid var(--line-soft);
  color: var(--ink-3);
  font-family: var(--font-mono);
  font-size: 10.5px;
  letter-spacing: 0.02em;
}
.ticker-item i {
  width: 4px;
  height: 4px;
  border-radius: var(--r-circle);
  background: var(--accent);
  opacity: 0.65;
}
@keyframes ticker-shift {
  to {
    transform: translateX(-50%);
  }
}
@media (prefers-reduced-motion: reduce) {
  .ticker-track {
    animation: none;
  }
  .ticker-window {
    overflow-x: auto;
  }
}
</style>
