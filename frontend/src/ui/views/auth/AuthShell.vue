<template>
  <Sprite />
  <div class="auth">
    <header class="av-top">
      <router-link class="av-brand" to="/">
        <BrandMark :size="28" />
        <span>云枢 AI 助教</span>
      </router-link>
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
</template>

<script setup lang="ts">
import '../../styles/app.css'
// 按钮体系在 app.css 之后注入；认证页专属规则最后注入，是登录/注册样式的唯一来源。
import '../../styles/components/buttons.css'
import '../../styles/redesign.css'
import '../../styles/foundation.css'
import '../../styles/workbench.css'
import '../../styles/auth.css'
import BrandMark from '../../components/BrandMark.vue'
import Sprite from '../../components/Sprite.vue'
import Icon from '../../components/Icon.vue'
import { useUi } from '../../composables/ui'
import { useRoot } from '../../composables/useRoot'

withDefaults(defineProps<{ wide?: boolean }>(), { wide: false })

const { theme, toggleTheme } = useUi()
useRoot(theme)
</script>
