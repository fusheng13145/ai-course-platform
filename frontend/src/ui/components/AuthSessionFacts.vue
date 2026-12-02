<template>
  <section class="session-facts" aria-label="会话约束">
    <header class="session-head">
      <span>会话</span>
      <em>本机</em>
    </header>
    <div class="session-list">
      <div v-for="item in items" :key="item.label" class="session-row">
        <Icon :name="item.icon" />
        <span>{{ item.label }}</span>
        <b>{{ item.value }}</b>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import Icon from './Icon.vue'

const items = [
  { label: '登录令牌', value: '仅内存', icon: 'shield' },
  { label: '跳转范围', value: '站内', icon: 'lock' },
  { label: '记住我', value: '决定持久化', icon: 'clock' },
]
</script>

<style scoped>
.session-facts {
  display: grid;
  gap: 5px;
  padding: 9px 10px;
  border: 1px solid var(--line-soft);
  border-radius: var(--r-ctl);
  background: var(--surface-2);
}
.session-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: var(--ink-4);
  font-size: 9px;
  letter-spacing: 0.07em;
}
.session-head em {
  font-family: var(--font-mono);
  font-style: normal;
}
.session-list {
  display: grid;
  gap: 1px;
}
.session-row {
  display: grid;
  grid-template-columns: 13px minmax(0, 1fr) auto;
  align-items: center;
  gap: 7px;
  min-height: 21px;
  color: var(--ink-3);
  font-size: 9.5px;
}
.session-row .icon {
  width: 12px;
  height: 12px;
  color: var(--ink-4);
}
.session-row b {
  color: var(--ink-2);
  font-family: var(--font-mono);
  font-size: 9px;
  font-weight: 500;
}
</style>
