<template>
  <aside class="av-brief" aria-label="课程、知识图谱与学习反馈">
    <div class="av-console">
      <span class="av-console-state"><i aria-hidden="true"></i>身份入口</span>
      <span class="av-console-clock">{{ clock }}</span>
    </div>

    <div class="av-brief-stage">
      <div class="av-brief-hero">
        <div class="av-visual" aria-hidden="true">
          <svg class="av-curve" viewBox="0 0 440 400" preserveAspectRatio="none">
            <path
              d="M170 -20C200 10 225 35 250 60C285 120 315 190 350 260C370 300 330 340 295 380"
            />
          </svg>
          <span class="av-node av-node-a" :class="{ 'is-lit': activeNode === 'a' }">
            <Icon name="book" /><b>课程</b>
          </span>
          <span class="av-node av-node-b" :class="{ 'is-lit': activeNode === 'b' }">
            <Icon name="graph" /><b>知识图谱</b>
          </span>
          <span class="av-node av-node-c" :class="{ 'is-lit': activeNode === 'c' }">
            <Icon name="target" /><b>学习反馈</b>
          </span>
        </div>

        <div class="av-brief-copy">
          <h2>课程、图谱与反馈，<br />在同一条工作线上</h2>
          <ul class="av-points">
            <li>课程内容统一管理</li>
            <li>学习数据实时反馈</li>
            <li>教学过程协同追踪</li>
          </ul>
        </div>
      </div>

      <div class="av-brief-lower">
        <div class="av-mod-grid" role="group" aria-label="平台模块">
          <button
            v-for="(item, index) in modules"
            :key="item.key"
            class="av-mod"
            :class="{ 'is-active': activeModule === item.key }"
            :aria-pressed="activeModule === item.key"
            @mouseenter="activeModule = item.key"
            @focus="activeModule = item.key"
            @click="activeModule = item.key"
          >
            <span class="av-mod-top">
              <Icon :name="item.icon" />
              <b>{{ item.label }}</b>
              <em>{{ String(index + 1).padStart(2, '0') }}</em>
            </span>
            <span class="av-mod-detail">{{ item.detail }}</span>
          </button>
        </div>

        <div class="av-role-grid" aria-label="账号角色">
          <div v-for="role in roles" :key="role.name" class="av-role">
            <b>{{ role.name }}</b>
            <span>{{ role.scope }}</span>
          </div>
        </div>

        <div class="av-signal">
          <span class="av-signal-label">索引</span>
          <TickerBar :items="signalItems" label="平台模块索引" :duration="26" />
        </div>
      </div>
    </div>
  </aside>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import Icon from '../../components/Icon.vue'
import TickerBar from '../../components/TickerBar.vue'

const modules = [
  { key: 'course', label: '课程与章节', detail: '课程 · 章节 · 资料', icon: 'book', node: 'a' },
  {
    key: 'assessment',
    label: '作业与考试',
    detail: '提交 · 批阅 · 成绩',
    icon: 'clipboard',
    node: 'c',
  },
  { key: 'graph', label: '知识图谱', detail: '知识点 · 关系 · 路径', icon: 'graph', node: 'b' },
  { key: 'ai', label: 'AI 助手', detail: '知识库 · 问答 · 诊断', icon: 'sparkle', node: 'c' },
]

const roles = [
  { name: '学生', scope: '课程学习 · 作业考试 · AI 问答' },
  { name: '教师', scope: '教学班 · 批阅 · 成绩' },
  { name: '管理员', scope: '课程治理 · 权限 · 审计' },
]

const signalItems = [
  '课程 · 章节 · 资料',
  '作业 · 考试 · 评分',
  '图谱 · 路径 · 诊断',
  '知识库 · 问答 · 检索',
  '教学班 · 学生 · 通知',
]

const activeModule = ref('course')
const activeNode = computed(
  () => modules.find((item) => item.key === activeModule.value)?.node || 'a',
)

const now = ref(new Date())
const clock = computed(() =>
  now.value.toLocaleTimeString('zh-CN', {
    hour12: false,
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }),
)
let timer: number | undefined

onMounted(() => {
  timer = window.setInterval(() => {
    now.value = new Date()
  }, 1000)
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<style scoped>
.av-console {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
  padding-bottom: 9px;
  border-bottom: 1px solid var(--line-soft);
}
.av-console-state {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: var(--ink-3);
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.08em;
}
.av-console-state i {
  width: 5px;
  height: 5px;
  border-radius: var(--r-circle);
  background: var(--accent);
}
.av-console-clock {
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 10px;
  letter-spacing: 0.05em;
}
.av-brief-stage {
  display: flex;
  min-height: 0;
  flex: 1;
  flex-direction: column;
}
.av-brief-hero {
  position: relative;
  min-height: 232px;
  flex: 1 1 auto;
}
.av-brief-lower {
  display: flex;
  flex: none;
  flex-direction: column;
  gap: 9px;
  margin-top: 14px;
}
.av-mod-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 7px;
}
.av-mod {
  display: flex;
  min-width: 0;
  height: 58px;
  flex-direction: column;
  justify-content: center;
  gap: 3px;
  padding: 8px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  text-align: left;
  cursor: pointer;
  transition:
    border-color 0.15s ease,
    background 0.15s ease;
}
.av-mod:hover,
.av-mod:focus-visible,
.av-mod.is-active {
  border-color: var(--accent);
  background: var(--accent-soft);
  outline: none;
}
.av-mod-top {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 7px;
}
.av-mod-top .icon {
  width: 14px;
  height: 14px;
  flex: none;
  color: var(--accent);
}
.av-mod-top b {
  overflow: hidden;
  color: var(--ink);
  font-size: 11.5px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.av-mod-top em {
  margin-left: auto;
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 8.5px;
  font-style: normal;
}
.av-mod-detail {
  overflow: hidden;
  padding-left: 21px;
  color: var(--ink-4);
  font-size: 9.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.av-role-grid {
  display: grid;
  gap: 1px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  overflow: hidden;
  background: var(--line-soft);
}
.av-role {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 10px;
  background: var(--surface);
}
.av-role b {
  flex: none;
  min-width: 34px;
  color: var(--ink-2);
  font-size: 10.5px;
  font-weight: 600;
}
.av-role span {
  overflow: hidden;
  color: var(--ink-4);
  font-size: 9.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.av-signal {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 7px;
}
.av-signal-label {
  flex: none;
  color: var(--ink-4);
  font-family: var(--font-mono);
  font-size: 9px;
  letter-spacing: 0.07em;
}
.av-signal :deep(.ticker) {
  min-width: 0;
  flex: 1;
}
@media (prefers-reduced-motion: reduce) {
  .av-mod {
    transition-duration: 0.01ms;
  }
}
</style>
