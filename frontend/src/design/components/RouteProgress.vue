<template>
  <div v-if="visible" class="route-progress" aria-hidden="true" data-testid="route-progress">
    <span class="route-progress-bar" :style="{ transform: `scaleX(${value})` }"></span>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { loadingPending } from '@/shared/utils/loadingIndicator'

/**
 * 顶部加载条：真实反映「路由导航 + 在途请求」的挂起计数。
 * 140ms 延迟出现，避免快速跳转时闪一下；归零后补满再淡出。
 */
const visible = ref(false)
const value = ref(0.08)
let showTimer = 0
let hideTimer = 0
let tickTimer = 0

function startTicking() {
  window.clearInterval(tickTimer)
  tickTimer = window.setInterval(() => {
    if (value.value >= 0.92) return
    value.value += (0.92 - value.value) * 0.16
  }, 180)
}

function stopTicking() {
  window.clearInterval(tickTimer)
  tickTimer = 0
}

watch(
  loadingPending,
  (count) => {
    window.clearTimeout(showTimer)
    window.clearTimeout(hideTimer)
    if (count > 0) {
      if (visible.value) return
      showTimer = window.setTimeout(() => {
        if (loadingPending.value <= 0) return
        value.value = 0.08
        visible.value = true
        startTicking()
      }, 140)
      return
    }
    if (!visible.value) return
    stopTicking()
    value.value = 1
    hideTimer = window.setTimeout(() => {
      visible.value = false
      value.value = 0.08
    }, 220)
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  window.clearTimeout(showTimer)
  window.clearTimeout(hideTimer)
  stopTicking()
})
</script>
