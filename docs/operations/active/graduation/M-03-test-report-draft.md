# 测试报告初稿

> 初稿 · 2026-12-17｜读数唯一来源：`docs/测试文档.md` §2；本文件为结题用摘录，冲突时以 `docs/测试文档.md` 为准。

## 1. 测试范围与命令

| 层 | 命令 | 覆盖 |
| --- | --- | --- |
| 后端 | `cd backend && mvn -B -o clean verify -DskipITs` | 单元、事务、ACL、契约、覆盖率、SpotBugs、ArchUnit |
| 前端静态/单测 | `npm run lint && npm run typecheck && npm run lint:api-refs && npm run test && npm run build && npm run size:gate` | 组件、composable、守卫、体积预算 |
| 浏览器 e2e | `PW_PORT=5174 npx playwright test`；`PW_PORT=5175 npx playwright test -c playwright.visual.ts` | 主链、a11y、视觉基线 5 锚点 |
| 引擎/脚本 | `python -m pytest ai-engine/tests -q`；`python -m pytest tools/tests -q` | KG/检索/微调/组合根、文档事实与卫生守卫 |
| 全栈四件套 | `run-backend-for-e2e.py functional` → 主链/深度/压力 → `secure` → 安全 | 真实登录与路由 |
| 数据质量 | `python tools/db/kg-quality-report.py` | 4178 数据包 P0/P1/P2 门禁 |

## 2. 测试结果（真实读数）

| 项 | 读数 | 日期/口径 |
| --- | --- | --- |
| 后端全量 | **5420 例 / 0 失败 / 0 错误 / 1 跳过** | 2026-12-17，`mvn -B -o clean verify -DskipITs` |
| 后端覆盖率 | LINE **90.670%** / BRANCH **77.424%** | 2026-12-17，门禁通过（详见 `测试文档.md` §2.1） |
| SpotBugs / ArchUnit | **0** / **32 例全绿** | 2026-12-17 |
| 前端单测 | **148 文件 / 1730 例通过** | 2026-12-17，含扩展能力嵌入业务页落位守卫 |
| 前端覆盖率 | lines 81.14% / branches 82.84% / functions 73.01% / statements 81.14% | 2026-12-14 最近一次，阈值 78/82/70/78 |
| 前端静态门 | lint / typecheck / lint:api-refs 0 错误 | 2026-12-17（274 源文件 / 52 模块） |
| 前端构建/体积 | 构建成功；其余功能块 **1598.28 / 1610 KB**；JS 合计 **2419.22 / 3400 KB** | 2026-12-17，`size:gate` 通过 |
| 前端 e2e | **69 passed / 0 failed** | 2026-12-14，`PW_PORT=5174`；2026-12-17 信息架构改动后未复跑 |
| 全栈主链 | **78/78** | 2026-12-14，`e2e_verify_network_course.py` |
| 全栈深度 | **55/55** | 2026-12-14，`e2e_deep_verify.py` |
| 全栈压力 | **67,767 请求 / 峰值 1,975.4 req/s / 5xx 0** | 2026-12-14，单机单实例 |
| 全栈安全 | **7/7** | 2026-12-14，`e2e_security_verify.py`（CSRF 403、登录第 5 次 429、IP 第 11 次 429） |
| Python 引擎 | **267 passed / 1 skipped**（收集 268） | 2026-12-14，`ai-engine/.venv` |
| Python 脚本与守卫 | **310 passed / 3 skipped / 15 subtests passed** | 2026-12-17 |
| 4178 图谱质量 | P0=0、P1=3 类（75/36/42）、P2=1（章节级先修边），门禁 PASS | 2026-12-17，`tools/evaluation/source/computer-network-4178/quality-report.json`（563 点/2094 关系/384 挂接） |
| 检索回归（10 题） | 召回 10/10，关键词命中 9/10（规则化近似） | 2026-12-12，`tools/calibration/retrieval-hit-eval-4178.json` |

## 3. 未覆盖/未验证项（如实声明）

1. 集成层 IT 16 例**未跑**（本机无 Docker/未接真实测试库）。
2. 无远端 CI（2026-12-03 起移除 `.github/workflows`），以上均为本地命令读数。
3. 依赖漏洞扫描（Trivy）无当前读数，不得宣称“依赖无漏洞”。
4. 无障碍仅近似控制台读数，非 axe/WCAG 合规。
5. 视觉基线只覆盖 5 个锚点页（10 张），不得称“全站无视觉回归”。
6. 压力读数为笔记本单实例，不得外推“生产可承载 N QPS”。
7. 病毒扫描仅已知特征，不剥离 Office 宏/嵌入对象（无 CDR）；Compose clamav 编排未实跑。
8. 三指标（R-K1/R-K2/R-K3）尚无真人数据（见 K-01 草稿）。
9. 2026-12-17 独立扩展能力页取消、能力嵌入业务页后，Playwright e2e/视觉基线/覆盖率未复跑；浏览器仅抽查三端面板渲染、旧入口重定向与资源推荐查询，84 个动作未逐一执行写链路。K-02 裁决脚本已修复并重生成 154 条清单（与质量报告一致），待教师签收。

## 4. 结论

在“单元/覆盖率/静态/前端/e2e/全栈功能/安全”层，本地验证全部通过；集成层、线上部署、三指标实测与人工验收尚未完成，**不构成“已具备上线能力/三指标达标”的结论**。