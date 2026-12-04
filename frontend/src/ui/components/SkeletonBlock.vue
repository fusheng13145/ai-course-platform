<template>
  <div
    class="sk-stack"
    :style="{ gap: `${gap}px` }"
    :role="label ? 'status' : undefined"
    :aria-label="label || undefined"
    :aria-hidden="label ? undefined : 'true'"
  >
    <span v-if="label" class="sr-only">{{ label }}</span>
    <span
      v-for="index in lines"
      :key="index"
      class="sk-line"
      :style="{ height: `${height}px`, width: widthFor(index) }"
      aria-hidden="true"
    ></span>
  </div>
</template>

<script setup lang="ts">
/**
 * 骨架屏：只画「正在取数」的结构占位，不放捏造读数。
 * 传入 label 时整组读作一条真实状态；不传则整体对读屏隐藏（成组占位里的从属块）。
 */
const props = withDefaults(
  defineProps<{
    label?: string
    lines?: number
    height?: number
    gap?: number
    widths?: string[]
  }>(),
  {
    label: '',
    lines: 3,
    height: 12,
    gap: 10,
    widths: () => ['100%', '86%', '68%'],
  },
)

function widthFor(index: number): string {
  return props.widths[(index - 1) % props.widths.length] || '100%'
}
</script>
