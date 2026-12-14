<template>
  <span
    class="progress-ring"
    :class="{ 'is-compact': compact }"
    :style="{ '--ring-size': `${size}px` }"
  >
    <svg
      class="progress-ring-svg"
      viewBox="0 0 100 100"
      role="progressbar"
      :aria-label="label"
      aria-valuemin="0"
      aria-valuemax="100"
      :aria-valuenow="rounded"
    >
      <circle class="progress-ring-track" cx="50" cy="50" r="42" />
      <circle
        class="progress-ring-value"
        cx="50"
        cy="50"
        r="42"
        :style="{ strokeDashoffset: offset }"
      />
    </svg>
    <span class="progress-ring-label">
      <b>{{ rounded }}</b>
      <small>%</small>
    </span>
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    value: number | null | undefined
    size?: number
    label?: string
    compact?: boolean
  }>(),
  { size: 58, label: '进度', compact: false },
)

const clamped = computed(() => {
  const n = Number(props.value)
  if (!Number.isFinite(n)) return 0
  return Math.max(0, Math.min(100, n))
})
const rounded = computed(() => Math.round(clamped.value))
/** 圆周长 2πr，r=42；进度弧按比例留出缺口。 */
const offset = computed(() => 264 * (1 - clamped.value / 100))
</script>

<style scoped>
.progress-ring {
  position: relative;
  display: inline-grid;
  width: var(--ring-size);
  height: var(--ring-size);
  flex: none;
  place-items: center;
}
.progress-ring-svg {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}
.progress-ring-track,
.progress-ring-value {
  fill: none;
  stroke-width: 8;
}
.progress-ring-track {
  stroke: var(--surface-3);
}
.progress-ring-value {
  stroke: var(--accent);
  stroke-linecap: butt;
  stroke-dasharray: 264;
  transition: stroke-dashoffset 0.45s var(--ease);
}
.progress-ring-label {
  display: inline-flex;
  align-items: baseline;
  gap: 1px;
  color: var(--ink);
  font-family: var(--font-mono);
  font-size: calc(var(--ring-size) * 0.25);
  line-height: 1;
}
.progress-ring-label b {
  font-weight: 600;
}
.progress-ring-label small {
  color: var(--ink-3);
  font-size: 0.55em;
}
.progress-ring.is-compact .progress-ring-label {
  font-size: calc(var(--ring-size) * 0.3);
}
.progress-ring.is-compact .progress-ring-track,
.progress-ring.is-compact .progress-ring-value {
  stroke-width: 7;
}

@media (prefers-reduced-motion: reduce) {
  .progress-ring-value {
    transition-duration: 0.01ms;
  }
}
</style>
