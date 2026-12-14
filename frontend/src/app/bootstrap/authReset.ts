/**
 * 装配期把 app 层的登录态清理能力注入 shared HTTP 层。
 *
 * 为什么不在 shared/api/request.ts 里直接 `useAuthStore()`：
 * shared 是跨域基础设施层，依赖方向必须向下（shared ← app），反向 import 会让
 * 任何复用 HTTP 层的功能都被 Pinia store 绑死，也会让 shared 的单测必须构造 app 环境。
 * 这里只在装配期注册一次回调；401 真正发生时 Pinia 已完成安装。
 */
import { setAuthResetHandler } from '@/shared/api/request'
import { useAuthStore } from '@/shared/stores/auth'

setAuthResetHandler(() => {
  useAuthStore().resetAuthState()
})
