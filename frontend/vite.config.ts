import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'
import Components from 'unplugin-vue-components/vite'

export default defineConfig(({ mode }) => ({
  plugins: [vue(), Components({})],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  // Vue 编译期能力开关：全仓组件均为 <script setup> / Composition API，
  // 关闭 Options API 运行时与生产 devtools 后，vue-vendor 可剔除对应分支。
  define: {
    __VUE_OPTIONS_API__: false,
    __VUE_PROD_DEVTOOLS__: false,
  },
  // 依赖预构建：显式列出全部重依赖，避免懒加载路由首次打开时
  // 触发 Vite 运行时"发现新依赖 → 重新预构建 → 强制整页刷新"的问题
  // （症状：切换标签页卡顿数秒后页面自动 reload，且路由跳转丢失）
  optimizeDeps: {
    include: ['vue', 'vue-router', 'pinia', 'axios', 'dompurify'],
  },
  server: {
    port: 5173,
    strictPort: true,
    // 安全默认：仅监听本机回环（localhost），不把 dev server 暴露到整个局域网。
    // 原因：dev server 同时挂着 /api 代理，host:true 会绑定到 0.0.0.0，
    // 在不可信网络（公共 Wi-Fi / 共享办公网）下等同把本机后端接口对外开放。
    // 需要真机或局域网联调时显式开启：VITE_DEV_HOST=true npm run dev
    host: process.env.VITE_DEV_HOST === 'true',
    // 热更新配置
    hmr: {
      overlay: true, // 显示错误遮罩层
    },
    // 预热高频页面模块，降低首次导航延迟
    warmup: {
      clientFiles: ['./src/app/main.ts', './src/app/App.vue'],
    },
    proxy: {
      '/api': {
        // 本地后端监听 8080；冲突时可用 VITE_PROXY_TARGET 指向其他端口（如
        // http://127.0.0.1:8081），缺省行为不变（2026-11-09 视觉 V4 批：8080 被
        // 其他课程作业后端占用期间的并行端口方案）。env 值缺 /api 后缀时自动补齐。
        target: (() => {
          const t = process.env.VITE_PROXY_TARGET || 'http://127.0.0.1:8080/api'
          return /\/api\/?$/.test(t) ? t.replace(/\/$/, '') : `${t.replace(/\/$/, '')}/api`
        })(),
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, ''),
        // 必须开启：/api/ws 是 WebSocket 端点（实时通知 + 考试实时通道，握手见后端
        // WebSocketConfig）。缺 ws 时 dev/preview 不转发 upgrade 请求，浏览器握手必然失败，
        // 前端只能退避重连 5 次后彻底放弃 —— 登录后的实时功能在本机从未真正可用。
        ws: true,
      },
    },
    // 注意：不要开启 watch.usePolling —— 100ms 全量轮询数千文件会拖垮 dev server，
    // Windows 下 Vite 原生文件事件工作正常，无需轮询
  },
  // 生产构建剥离 console/debugger：确保线上产物无调试输出（安全/性能/专业度），
  // 与 src/utils/logger.js 的环境门控形成纵深防御。仅在 production 模式生效，dev 不受影响。
  esbuild: {
    drop: mode === 'production' ? ['console', 'debugger'] : [],
  },
  // 优化构建
  build: {
    // 大 chunk 警告阈值保持 1MB（图表/表格类库天然较大）
    chunkSizeWarningLimit: 1024,
    // 体积回收（2026-12-07）：关闭 Vite 的 JS modulepreload 依赖注入。
    // 只移除懒加载 chunk 的 <link rel=modulepreload> 依赖提示与辅助分支，不改业务代码；
    // CSS 依赖仍由动态导入包装加载。代价是懒加载路由首次进入少一次并行预取，
    // 换回约 7.38KB 余量（othersTotal 1419.93 → 1412.55）。
    modulePreload: false,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes('node_modules')) {
            // 仅保留真实依赖的独立分块。历史上引用的 exceljs / pdfjs-dist / jspdf /
            // marked / markdown 均不在 package.json 内，属死配置（分支永不命中），已删除；
            // html2canvas 同类（FE-11：全仓零引用，依赖已卸载），分支随之删除。
            if (id.includes('xlsx')) return 'xlsx'
            if (id.includes('dompurify')) return 'dompurify'
            // echarts（知识图谱页层次树/章节图谱，2026-11-22 集成 DeepGraph 原型视图时引入，
            // 按需注册 TreeChart/GraphChart；体积门禁 scripts/check-bundle-size.cjs 有独立预算 900KB）
            if (id.includes('echarts')) return 'echarts'
            if (id.includes('vue') || id.includes('pinia') || id.includes('vue-router'))
              return 'vue-vendor'
            if (id.includes('axios')) return 'axios'
            // 其余 node_modules 归入 vendor，避免单一巨块
            return 'vendor'
          }
        },
      },
    },
  },
}))
