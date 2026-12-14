import { spawnSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

/**
 * 流程 e2e 全局清场：删掉本轮创建的测试课程、定义与 `E2E-` 取证卷。
 *
 * <p>为什么放在 teardown：`core.spec` 的开考/续考一旦产生 exam_sessions，
 * 业务层只允许归档（409），这些归档卷会永久回流到教师收件箱与成绩页。
 * 每轮手工跑 cleanup 脚本既容易忘，也会把脏数据留在真实课程 4178 上。</p>
 *
 * <p>边界：CI 没有本地数据库，直接跳过；`PW_SKIP_E2E_CLEANUP=1` 供排查时保留现场。
 * 清理失败只告警不抛错——清场不是测试断言，不能把绿测变红。</p>
 */
export default async function globalTeardown(): Promise<void> {
  if (process.env.CI || process.env.PW_SKIP_E2E_CLEANUP === '1') {
    return
  }

  const script = fileURLToPath(new URL('../../scripts/e2e/cleanup_test_data.py', import.meta.url))
  const repoRoot = fileURLToPath(new URL('../..', import.meta.url))
  const python = process.env.PW_PYTHON || 'python'

  const result = spawnSync(python, [script], {
    cwd: repoRoot,
    stdio: 'inherit',
    timeout: 120_000,
    env: process.env,
  })

  if (result.error) {
    console.warn(`[e2e-teardown] 清理未执行：${result.error.message}`)
  } else if (result.status !== 0) {
    console.warn(`[e2e-teardown] 清理退出码 ${result.status}，请检查数据库连接或脚本输出`)
  }
}
