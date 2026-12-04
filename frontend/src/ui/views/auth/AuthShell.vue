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
        <span><i></i>RAG 8501</span>
        <span><i></i>KG 8001</span>
        <span><i></i>Neo4j 7687</span>
      </div>
    </aside>

    <div class="av-pane">
      <header class="av-top">
        <button
          class="icon-btn"
          :aria-label="theme === 'dark' ? '切换到浅色模式' : '切换到深色模式'"
          :aria-pressed="theme === 'dark'"
          @click="toggleTheme"
        >
          <Icon :name="theme === 'dark' ? 'sun' : 'moon'" />
        </button>
      </header>

      <main class="av-main">
        <section class="av-card" :class="{ 'av-card-wide': wide }">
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
import '../../styles/app.css'
// 按钮体系在 app.css 之后注入；认证页专属规则最后注入，是登录/注册样式的唯一来源。
import '../../styles/components/buttons.css'
import '../../styles/redesign.css'
import '../../styles/foundation.css'
import '../../styles/workbench.css'
import '../../styles/auth.css'
// 雾面空间最终视觉层：只改形与层次，认证页布局规则全部集中在此层的 av-brandside / av-pane。
import '../../styles/space.css'
import BrandMark from '../../components/BrandMark.vue'
import Sprite from '../../components/Sprite.vue'
import Icon from '../../components/Icon.vue'
import { useUi } from '../../composables/ui'
import { useRoot } from '../../composables/useRoot'

withDefaults(defineProps<{ wide?: boolean }>(), { wide: false })

const { theme, toggleTheme } = useUi()
useRoot(theme)
</script>
