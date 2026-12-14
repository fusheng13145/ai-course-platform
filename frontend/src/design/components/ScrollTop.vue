<template>
  <Transition name="scroll-top">
    <button
      v-if="visible"
      class="scroll-top"
      type="button"
      aria-label="回到顶部"
      title="回到顶部"
      @click="toTop"
    >
      <Icon name="chevron" />
    </button>
  </Transition>
</template>

<script setup lang="ts">
import Icon from './Icon.vue'
import { prefersReducedMotion } from '../composables/useMotion'

defineProps<{ visible: boolean }>()

function toTop() {
  // 减弱动效档必须瞬时归位：不能替用户强行播放长滚动
  window.scrollTo({ top: 0, behavior: prefersReducedMotion() ? 'auto' : 'smooth' })
}
</script>

<style scoped>
.scroll-top {
  position: fixed;
  right: 22px;
  bottom: 26px;
  z-index: 900;
  display: inline-flex;
  width: 40px;
  height: 40px;
  align-items: center;
  justify-content: center;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: var(--r-pill);
  background: var(--surface);
  box-shadow: var(--sh-card-hover);
  color: var(--ink-2);
  cursor: pointer;
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
}

.scroll-top:hover {
  color: var(--accent);
  box-shadow: var(--sh-card-hover);
}

.scroll-top:focus-visible {
  outline: none;
  box-shadow: var(--focus);
}

.scroll-top .icon {
  width: 18px;
  height: 18px;
  transform: rotate(-90deg);
}

.scroll-top-enter-active,
.scroll-top-leave-active {
  transition:
    opacity 180ms ease,
    transform 180ms var(--ease-inout);
}

.scroll-top-enter-from,
.scroll-top-leave-to {
  opacity: 0;
  transform: translateY(6px);
}

@media (max-width: 760px) {
  .scroll-top {
    right: 14px;
    bottom: 16px;
    width: 38px;
    height: 38px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .scroll-top-enter-active,
  .scroll-top-leave-active {
    transition-duration: 0.01ms;
  }
}
</style>
