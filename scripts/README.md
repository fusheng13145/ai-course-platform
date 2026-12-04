# scripts 索引

> 适用范围：2026-12-04。脚本的运行期数据根为项目 `data/aicourse-platform`，冷备在 `data/backups`。
> 盘点：`scripts/` 共 **61 个文件 / 1.07MB**（排除 `__pycache__`）。
> 约定：日常入口只认本页“日常入口”列出的命令；历史脚本保留可重放，不作为默认流程。

## 1. 日常入口

| 脚本 | 用途 | 备注 |
| --- | --- | --- |
| `start-all.py` | 全栈启动器判定层 | `start.bat` 薄壳调用，Linux/macOS 直接 `python scripts/start-all.py`；`all` / `backend` / `frontend` / `status` |
| `start-engines.py` | Python 引擎、Neo4j、Ollama 编排 | 由 `start-all.py` 复用，不单独作为入口 |
| `audit-stats.py` | 只读结构统计与密钥形状盘点 | 输出结构性读数，不打印凭据值 |
| `seed-demo-data.py` | 本地开发库补业务数据 | 默认 dry-run；`--apply` 才写；拒绝 prod/远程库 |
| `seed-demo-resources.py` | 补真实 DOCX 资源并写入 MinIO | 默认 dry-run；`--apply` 走教师上传接口，上传后做 SHA-256 校验 |

## 2. 数据、知识图谱与训练

| 脚本 | 用途 |
| --- | --- |
| `ingest-textbook-deepgraph.py` | 《计算机网络》真实 DOCX 安全接入 v2；默认只读盘点，显式 `--apply` 才上传并建图 |
| `extract-kg.py` | IPA 两阶段知识点抽取入口 |
| `extract-relations.py` | IREM 五类关系构建（规则召回 → LLM 判类 → 可选写库） |
| `sync-kg-to-python.py` | 以 MySQL 知识点 ID 为权威，向 kg_service 对齐推送 |
| `seed-rag-corpus.py` | 将版本控制中的 `rag_corpus.json` 重放到 RAG 引擎 |
| `backfill_question_kp.py` | 历史题目知识点回填 |
| `fine_tune_dataset.py` | 讲义/题库 → LoRA 训练样本 |
| `rag_corpus.json` | RAG 语料数据文件，不是可执行脚本 |

## 3. 运维与部署

| 脚本 | 用途 |
| --- | --- |
| `ops/mysql-backup.sh` | Compose `mysql-backup` 服务的定时全量备份入口 |
| `restore-mysql.sh` | 隔离库恢复与关键表核对 |
| `init-app-db-user.sh` | 建库时创建 `aicourse_app` 最小权限账户 |
| `verify-uploads-sha256.sh` | 上传卷抽样/逐文件 SHA-256 校验 |
| `fix-volume-owner.sh` | 存量卷属主检查；默认只检查，`--apply` 才改 |
| `generate-secrets.py` | 密钥轮换生成；只在 `.env` 更新时使用，永不回显值 |
| `build_images.sh` | Compose 镜像构建入口；本阶段 Docker 搁置，仍供 CI 使用 |

## 4. 验收、审计与取证

| 脚本 | 用途 |
| --- | --- |
| `acceptance_check.py` | 换机/发布前的端口、健康端点与必需键检查 |
| `check-deploy-readiness.py` | 部署补件汇总自检入口 |
| `check-required-env.py` | Compose 必填键与自动生成范围检查 |
| `check-https-ws-config.py` | HTTPS / Cookie / WS Origin 静态验收 |
| `audit_orphan_endpoints.py` | Controller 端点 × 前端调用痕迹扫描 |
| `check-contract-alignment.py` | Java ↔ Python 契约端点对齐 + 快照漂移检查；`--write-snapshot` 刷新 |
| `check-refactor-baseline.py` | 重构棘轮：legacy 端口引用与超大文件只许减不许增；`--write` 刷新基线 |
| `analyze_slow_sql.py` | MyBatis 慢 SQL 日志 Top-N 聚合 |
| `probe-llm-chain.py` | LLM 凭据与多条链路的真实取证 |
| `org_mapping_inventory.py` | 组织旧文本映射清单盘点（只读） |

## 5. E2E 与测试

| 路径 | 用途 |
| --- | --- |
| `run-backend-for-e2e.py` | E2E 常驻后端启动器；`functional` / `secure` 姿态不可混用 |
| `e2e/` | 全栈四件套与网络课程验收脚本 |
| `tests/` | scripts 侧 pytest；日常最小回归 `python -m pytest scripts/tests -q` |

## 6. 历史脚本（`scripts/legacy/`，保留，不作日常入口）

| 脚本 | 说明 |
| --- | --- |
| `legacy/generate-seed-data.py` | V5 种子数据生成引擎；历史 Flyway 种子来源 |
| `legacy/generate-cn-showcase-seed.py` | V6 计算机网络示范课种子生成器 |
| `legacy/migrate-uploads.py` | 历史上传目录迁移；已完成，保留可重放 |
| `seed_data_templates.py` | 仍在根目录：V5 课程语料模板，`seed-demo-data.py` 现行依赖 |

## 7. 新脚本放置约定

- 跨域入口或一次性审计放 `scripts/` 顶层，并在本页登记。
- 长驻/部署运维放 `scripts/ops/`；浏览器与全栈验收放 `scripts/e2e/`；pytest 放 `scripts/tests/`。
- 数字类结论必须带时点、口径与可重放命令；历史脚本不得被描述为当前主流程。

### 7.1 教材接入 v2 的最低用法

```powershell
# 默认 dry-run：只校验真实 OOXML、SHA-256 和 9 章，不访问网络
python scripts/ingest-textbook-deepgraph.py `
  --textbook "C:\path\to\计算机网络第八版.docx" `
  --report "data\kg-audit\computer-network\inventory.json"

# 教材在 ZIP 内时直接读取成员，不落盘解压
python scripts/ingest-textbook-deepgraph.py `
  --textbook "C:\path\to\source.zip" `
  --zip-member "source/temp/计算机网络第八版.docx" `
  --report "data\kg-audit\computer-network\inventory.json"

# 显式写入：上传真实 DOCX 二进制，核验服务端 9 章后逐章建图
python scripts/ingest-textbook-deepgraph.py `
  --textbook "C:\path\to\计算机网络第八版.docx" `
  --apply --report "data\kg-audit\computer-network\apply.json"
```

教材接入与章标题解析的最低回归：

```powershell
python -m unittest scripts/tests/test_ingest_textbook_deepgraph.py -v
python -m unittest test_chapter_parser.py -v  # 在 python-services/deepgraph_rag 下运行
```

该脚本只面向本机 loopback DeepGraph。不得用伪装成 `.docx` 的纯文本代替 Word 原件；写入前必须先完成导入前数据库与 Python 图谱备份。章标题解析会分别检查“第 1 章”和“第1章”，同一章号只采用正文跨度最大的候选，目录页标题不会被当作正文标题。

### 7.2 《计算机网络》数据资产只读盘点

```powershell
# 数据库不可用或只核对教材/独立图谱资产
python scripts/audit-computer-network-kg.py `
  --textbook-zip "C:\path\to\source.zip" `
  --textbook-member "source/temp/计算机网络第八版.docx" `
  --offline `
  --output-dir "data\kg-audit\computer-network\course-4007-offline"

# 平台对账：仅允许 127.0.0.1:3307/ai_course_platform、课程 4007
$env:MYSQL_PWD = "<从安全位置注入>"
python scripts/audit-computer-network-kg.py `
  --textbook-zip "C:\path\to\source.zip" `
  --textbook-member "source/temp/计算机网络第八版.docx" `
  --output-dir "data\kg-audit\computer-network\course-4007"

# 仅限已锁定的本机 3307 空口令开发实例；不会读取其他项目 .env
python scripts/audit-computer-network-kg.py `
  --textbook-zip "C:\path\to\source.zip" `
  --textbook-member "source/temp/计算机网络第八版.docx" `
  --allow-local-empty-password `
  --output-dir "data\kg-audit\computer-network\course-4007"
```

该工具的每条数据库查询都限制为单条 `SELECT`，不写 MySQL/Neo4j/DeepGraph，也不修改前端。输出包含 `chapter-section-knowledge-master.csv`、`quarantine-review.csv`、`teacher-review.csv`、`issues.csv` 和 `audit.json`。数据库不可达时只能使用 `--offline` 做教材与独立资产盘点，不能据此声称平台数据为空。

```powershell
python -m unittest scripts/tests/test_audit_computer_network_kg.py -v
```
