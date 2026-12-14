<template>
  <a
    v-if="metric.to"
    :href="metric.to"
    class="stat stat-link"
    :class="metric.tone ? `stat-${metric.tone}` : ''"
    :aria-label="`${metric.label} ${metric.value}${metric.unit || ''}，查看详情`"
    @click="onClick"
    @keydown.space.prevent="navigate"
  >
    <div class="stat-top">
      <span class="stat-label">{{ metric.label }}</span>
      <span class="stat-icon"><Icon :name="metric.icon || 'chart'" /></span>
    </div>
    <div class="stat-main">
      <div class="stat-value">
        {{ metric.value }}<small v-if="metric.unit">{{ metric.unit }}</small>
      </div>
    </div>
    <div class="stat-note">{{ metric.note || '' }}</div>
    <Icon class="stat-arrow" name="arrow" />
  </a>
  <article v-else class="stat" :class="metric.tone ? `stat-${metric.tone}` : ''">
    <div class="stat-top">
      <span class="stat-label">{{ metric.label }}</span>
      <span class="stat-icon"><Icon :name="metric.icon || 'chart'" /></span>
    </div>
    <div class="stat-main">
      <div class="stat-value">
        {{ metric.value }}<small v-if="metric.unit">{{ metric.unit }}</small>
      </div>
    </div>
    <div class="stat-note">{{ metric.note || '' }}</div>
  </article>
</template>

<script setup lang="ts">
import { useRouter } from 'vue-router'
import Icon from './Icon.vue'
import type { Metric } from '../../app/navigation/nav'
import type { Role } from '../../app/navigation/nav'

const props = defineProps<{ metric: Metric; role: Role }>()
const router = useRouter()

// 用原生 <a href> 承载链接语义（中键/右键菜单可用），只在无修饰键的主键点击时走 SPA 跳转。
// 不依赖全局注册 RouterLink：单测里多数文件按需 mock vue-router，显式引用会踩到缺失导出。
function onClick(event: MouseEvent) {
  if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || event.button !== 0) return
  navigate(event)
}

// 键盘：Enter 由 <a> 原生触发 click；空格按 F-01 额外支持。
function navigate(event?: Event) {
  const to = props.metric.to
  if (!to) return
  event?.preventDefault()
  void router.push(to)
}
</script>
