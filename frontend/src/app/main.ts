import '@/app/bootstrap/apiHostEp'
import '@/app/bootstrap/authReset'
// 全局主题令牌必须先于任何组件样式载入，保证全站只有一套色板/圆角/间距来源
import '../design/styles/theme.css'
// 样式层规范链唯一注入点：theme → app → buttons → redesign → foundation →
// workbench → auth → space → motion。层间靠同优先级覆写实现"最终层收口"，
// 注入顺序曾散落在各组件里，SPA 跳转会让晚到的层翻盘（登录页偶发不居中即此根因）；
// 收敛到 main.ts 后，层序与导航路径无关。组件不得再自带本链内样式导入。
import '../design/styles/app.css'
import '../design/styles/components/buttons.css'
import '../design/styles/redesign.css'
import '../design/styles/foundation.css'
import '../design/styles/workbench.css'
import '../design/styles/auth.css'
import '../design/styles/space.css'
import '../design/styles/motion.css'
import { createApp } from 'vue'
import { createPinia } from 'pinia'

import App from './App.vue'
import { createAppRouter } from './router'
import { initMonitoring, captureFrontendError } from './monitoring/index'
import { initMotionProfile } from '../design/composables/useMotion'
import { registerServiceWorker } from './bootstrap/pwa'

// 首屏前先把 主题落到 <html data-theme>，避免暗色用户先看到一帧浅色
document.documentElement.dataset.theme = localStorage.getItem('theme') === 'dark' ? 'dark' : 'light'
// 动效档位同样在首屏前确定：CSS 以 html[data-motion] 为唯一降级入口
initMotionProfile()

const app = createApp(App)
app.use(createPinia())
app.use(createAppRouter())
initMonitoring()

app.config.errorHandler = (err, instance, info) => {
  captureFrontendError(err, info, instance?.$options?.name)
}

app.mount('#app')
registerServiceWorker()
