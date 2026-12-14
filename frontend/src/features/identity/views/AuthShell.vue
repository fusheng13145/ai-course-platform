<template>
  <Sprite />
  <div class="auth" :class="{ 'is-wide': wide }">
    <aside class="av-brandside">
      <router-link class="av-brandside-brand" to="/">
        <BrandMark :size="30" />
        <b>云枢</b>
        <span>AI 教学台</span>
      </router-link>

      <div class="av-brandside-copy">
        <h2>让每一次提问<br />都有<em>出处</em>。</h2>
        <p>基于课程知识图谱与检索增强生成，回答附带章节来源；证据不足时直接说不知道。</p>
        <ul class="av-brandside-points">
          <li>知识图谱定位薄弱点</li>
          <li>RAG 检索命中再作答</li>
          <li>教师课程空间与学情联动</li>
        </ul>
      </div>

      <div class="av-brandside-status">
        <!-- 旧三引擎端口已退役，KG / RAG / 微调统一由 EngineHub :8600 承载 -->
        <span><i></i>EngineHub 8600</span>
        <span><i></i>KG + RAG</span>
        <span><i></i>Neo4j 7687</span>
      </div>
    </aside>

    <div class="av-pane">
      <main class="av-main">
        <section class="av-card" :class="{ 'av-card-wide': wide }">
          <button
            class="av-card-theme"
            type="button"
            :aria-label="theme === 'dark' ? '切换到浅色模式' : '切换到深色模式'"
            :aria-pressed="theme === 'dark'"
            :title="theme === 'dark' ? '切换到浅色模式' : '切换到深色模式'"
            @click="toggleTheme"
          >
            <Icon :name="theme === 'dark' ? 'sun' : 'moon'" />
          </button>
          <slot />
        </section>
      </main>

      <footer class="av-foot">
        <router-link to="/agreement">用户协议</router-link>
        <span aria-hidden="true">·</span>
        <router-link to="/privacy">隐私政策</router-link>
        <span aria-hidden="true">·</span>
        <em>© 2026 云枢 AI 助教</em>
      </footer>
    </div>
  </div>
</template>

<script setup lang="ts">
// 认证页样式层由 main.ts 规范链单点注入（auth.css 介于 workbench 与 space 之间）；
// 此处不得再 import 层内 css——SPA 跳转下晚到文件会翻盘同优先级规则。
import BrandMark from '../../../design/components/BrandMark.vue'
import Sprite from '../../../design/components/Sprite.vue'
import Icon from '../../../design/components/Icon.vue'
import { useUi } from '../../../design/composables/ui'
import { useRoot } from '../../../design/composables/useRoot'

withDefaults(defineProps<{ wide?: boolean }>(), { wide: false })

const { theme, toggleTheme } = useUi()
useRoot(theme)
</script>
