import { defineConfig, devices } from '@playwright/test'
import os from 'node:os'
import path from 'node:path'

// 端口可由 PW_PORT 指定：本机 5173 常被其它项目占用，而 webServer.reuseExistingServer
// 在非 CI 下为 true —— 直接跑会**静默复用那个项目**的服务，测出来的全是假缺陷。
// 默认仍为 5173（CI 与队友行为不变）；后端 CORS 白名单覆盖 5173/5174/5175。
const PORT = process.env.PW_PORT || '5173'
const BASE_URL = `http://localhost:${PORT}`

// 产物落点移出工作树：每轮流程测试会生成上千个 .playwright-artifacts 附件，
// 写在仓库里既拖慢 Windows 下的文件监听，删除时又整批堆进回收站。
// 默认落系统临时目录，需要收集产物（CI / 排查）时用 PW_OUTPUT_DIR 覆盖。
const OUTPUT_DIR = process.env.PW_OUTPUT_DIR || path.join(os.tmpdir(), 'pwc-e2e', 'flow')

// 报告同理：html reporter 每轮会重建 data/ 下上百个附件，落在仓库里每次都要先删旧报告，
// 删除动作又会整批堆进回收站。默认落临时目录，需要固定位置（CI 归档）用 PW_REPORT_DIR 覆盖。
const REPORT_DIR = process.env.PW_REPORT_DIR || path.join(os.tmpdir(), 'pwc-e2e', 'report')

export default defineConfig({
  testDir: './e2e',
  // 流程套件跑完整轮后清掉本轮测试课程与 E2E- 归档卷；CI/显式跳过时不动。
  globalTeardown: './e2e/global-teardown.ts',
  // 视觉回归有自己的 config（playwright.visual.ts）：那边 workers:1、快照进 __snapshots__、
  // 端口 5175。留在这里被扫到，流程套件就会在 5173 上跑基线并假红。
  testIgnore: /[/\\]visual[/\\]/,
  // 显式落点：落在系统临时目录（见 OUTPUT_DIR），与视觉套件的
  // test-results/visual/<轮次> 天然隔离，不再存在"先跑视觉再跑流程互相清空"的问题。
  // 仓库里的 test-results/ 只剩视觉套件的取证产物。
  outputDir: OUTPUT_DIR,
  // 只有失败用例的 trace/截图/视频落盘；通过用例的产物用完即删，不再按用例堆积空目录。
  preserveOutput: 'failures-only',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 2 : 0,
  // 本地并发收敛为 4 worker：默认(CPU 核数)在 Windows 上 10 并发易因资源竞争产生 flaky
  // （auth 重定向 / student-ai 曾出现单跑通过、并发失败）；CI 保持单 worker 稳定
  workers: process.env.CI ? 1 : 4,
  reporter: [['html', { open: 'never', outputFolder: REPORT_DIR }], ['list']],
  timeout: 30000,
  expect: {
    timeout: 10000,
  },
  use: {
    baseURL: BASE_URL,
    trace: 'on-first-retry',
    screenshot: 'only-on-failure',
    video: 'retain-on-failure',
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
    },
  ],
  webServer: {
    // CI 全栈 e2e 用 vite preview 提供已构建静态资源（更快更稳），本地默认仍用 dev server
    command: process.env.PW_WEB_SERVER_COMMAND || `npm run dev -- --port ${PORT} --strictPort`,
    url: BASE_URL,
    reuseExistingServer: !process.env.CI,
    timeout: 120000,
  },
})
