import '@/bootstrap/apiHostEp'
// 全局主题令牌必须先于任何组件样式载入，保证全站只有一套色板/圆角/间距来源
import './ui/styles/theme.css'
import { createApp } from 'vue'
import { createPinia } from 'pinia'

import App from './App.vue'
import { createAppRouter } from './ui/router'
import { initMonitoring, captureFrontendError } from './monitoring'

// 首屏前先把 主题落到 <html data-theme>，避免暗色用户先看到一帧浅色
document.documentElement.dataset.theme = localStorage.getItem('theme') === 'dark' ? 'dark' : 'light'

const app = createApp(App)
app.use(createPinia())
app.use(createAppRouter())
initMonitoring()

app.config.errorHandler = (err, instance, info) => {
  captureFrontendError(err, info, instance?.$options?.name)
}

app.mount('#app')
