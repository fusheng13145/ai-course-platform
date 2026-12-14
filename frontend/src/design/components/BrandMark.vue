<template>
  <span
    class="brand-mark brand-mark--logo"
    :style="{ width: `${size}px`, height: `${size}px` }"
    aria-hidden="true"
  >
    <img class="brand-mark-on-light" :src="brandMarkOnLight" alt="" />
    <img class="brand-mark-on-dark" :src="brandMarkOnDark" alt="" />
  </span>
</template>

<script setup lang="ts">
import brandMarkOnLight from '@/design/assets/brand/brand-mark.png'
import brandMarkOnDark from '@/design/assets/brand/brand-mark-inverse.png'

withDefaults(defineProps<{ size?: number }>(), { size: 30 })
</script>
