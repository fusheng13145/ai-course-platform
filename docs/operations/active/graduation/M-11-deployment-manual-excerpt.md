# 部署手册（裁剪稿）

> 初稿 · 2026-12-17｜完整版见 `docs/部署文档.md`。本裁剪稿只覆盖本机 Windows 原生部署（本项目不用 Docker）。

## 1. 运行环境

| 组件 | 端口 | 说明 |
| --- | --- | --- |
| 前端 Vite | 5173 | 必须用 `localhost` 访问（只绑 `[::1]`） |
| 后端 API | 8080（e2e 并行 8081） | Spring Boot 3.5 / Java 21 |
| EngineHub | 8600 | 单进程承载 `/api/v1/graph`、`/rag`、`/deepgraph`、`/fine-tune` |
| MySQL | 3306 | 库 `ai_course_platform`，迁移 Flyway |
| Redis | 6379 | 必选依赖 |
| Neo4j | 7687（bolt）/ 7474（HTTP） | 图谱持久化，Python 引擎 bolt 访问 |
| MinIO | 9000 / 9001 | 原生进程，bucket `aicourse-uploads` |
| Ollama | 11434 | 开发替代（嵌入 `nomic-embed-text`、对话候选 `deepseek-r1:8b`） |

## 2. 一键启动

```bat
start.bat              :: 全栈单窗口（依赖自愈 + 各服务 + 日志）
start.bat backend      :: 除前端外全量后端栈
start.bat frontend     :: 只起 Vite
start.bat status       :: 只报服务状态
```

Linux/macOS：`python tools/ops/start-all.py {all|backend|frontend|status}`。8080 被占用时设 `API_PORT=8081`。
启动脚本 `.bat` 必须纯 ASCII + CRLF。

## 3. 配置与密钥

- 配置只在 `.env`（模板 `.env.example`），永不打印/提交密钥值；状态只看 `python tools/ci/audit-stats.py`。
- 对话模型生产以云端 OpenAI 兼容 API 为主线（DeepSeek 需有效额度），本地 Ollama 仅开发替代。
- 关键开关：`RAG_PROVIDER=python`（默认，调 EngineHub）或 `java`（纯 LLM 回退）；`FILE_SCAN_ENABLED` 默认 true（测试可关）。

## 4. 常见问题

| 现象 | 处理 |
| --- | --- |
| 登录后大面积 403/429 | 后端需 `RATELIMIT_LOGIN_LIMIT=200` 启动（e2e） |
| `/ask` 只出 EXTRACTIVE | DeepSeek 额度 401/402，降级；非代码问题 |
| 图谱端口无响应 | 确认 EngineHub :8600 与 Neo4j 服务 `neo4j` 已启动 |
| 问答无检索结果 | 检查 :8600 可达、课程 4178 语料已加载 |

## 5. 上线状态（不可宣称）

目标环境上线闭环（E-01 起栈、E-03 备份异地、E-04 告警演练）**尚未完成**；本系统目前只在本机单实例验证，不得宣称“已具备上线能力”。Compose 编排（`deploy/docker-compose.yml`）未在目标环境实跑。