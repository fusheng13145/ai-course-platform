<template>
  <Sprite />
  <div class="auth">
    <aside class="av-rail-frame">
      <router-link class="av-brand" to="/">
        <BrandMark :size="32" />
        <span class="av-brand-text">
          <b>云枢 AI 助教</b>
        </span>
      </router-link>

      <AuthAside />
    </aside>

    <main class="av-main" :class="{ 'av-main-wide': wide }">
      <header class="av-main-top">
        <router-link class="av-main-brand" to="/">
          <BrandMark :size="24" />
          <b>云枢 AI 助教</b>
        </router-link>
        <button
          class="icon-btn av-theme"
          :aria-label="theme === 'dark' ? '切换到浅色模式' : '切换到深色模式'"
          :aria-pressed="theme === 'dark'"
          @click="toggleTheme"
        >
          <Icon :name="theme === 'dark' ? 'sun' : 'moon'" />
        </button>
      </header>

      <div class="av-auth-stack">
        <section class="av-card" :class="{ 'av-card-wide': wide }">
          <section class="av-panel">
            <slot name="form" />
          </section>
        </section>
        <div class="av-auth-meta">
          <slot name="meta" />
        </div>
      </div>
    </main>

    <footer class="av-page-foot">
      <router-link to="/agreement">用户协议</router-link>
      <span class="av-page-dot" aria-hidden="true">·</span>
      <router-link to="/privacy">隐私政策</router-link>
      <span class="av-page-dot" aria-hidden="true">·</span>
      <em>© 2026 云枢 AI 助教</em>
    </footer>
  </div>
</template>

<script setup lang="ts">
import '../../styles/app.css'
// 按钮体系在 app.css 之后注入，再由 redesign/v5/v6 设计层做最终视觉收口
import '../../styles/components/buttons.css'
import '../../styles/redesign.css'
import '../../styles/v5.css'
import '../../styles/v6.css'
import AuthAside from './AuthAside.vue'
import BrandMark from '../../components/BrandMark.vue'
import Sprite from '../../components/Sprite.vue'
import Icon from '../../components/Icon.vue'
import { useUi } from '../../composables/ui'
import { useRoot } from '../../composables/useRoot'

withDefaults(defineProps<{ wide?: boolean }>(), { wide: false })

const { theme, toggleTheme } = useUi()
useRoot(theme)
</script>
