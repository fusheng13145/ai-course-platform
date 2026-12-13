# deploy · 容器化部署包

> 本项目当前**全程使用本机原生进程**（`start.bat` / `scripts/start-all.py`），不使用 Docker。
> 本目录只保存“万一要容器化”时的全部编排、监控与密钥资产，平时不参与启动。

---

## 1. 目录与文件用途

| 路径 | 用途 |
| --- | --- |
| `docker-compose.yml` | 主编排。基础设施（mysql / redis / minio / clamav）+ 应用（backend / frontend / engine-hub / neo4j）+ 可选运维（mysql-backup）与监控（prometheus / node-exporter / alertmanager / grafana / loki / promtail），按 profile 分层启停。 |
| `docker-compose.ghcr.yml` | 覆盖层：把三个自建镜像改成 `ghcr.io/<owner>/<repo>/<svc>:<tag>`，用于拉取预构建镜像而不是本地构建。只在镜像已手动推送后可用。 |
| `env.production.template` | 生产环境变量模板（域名、HTTPS/Cookie/CSRF、必填口令占位）。`scripts/check-deploy-readiness.py` 会检查它仍含占位、未被真实值覆盖。复制为 `deploy/env.production` 后填写，**不入库**。 |
| `secrets/.gitkeep` | 保证 `secrets/` 目录在 Git 中存在；其余内容被 `.gitignore` 排除。 |
| `secrets/actuator_basic_password` | 本机文件式密钥：Prometheus 抓取后端 Actuator 的 Basic Auth 口令。内容为口令本身、**末尾不能换行**；由 `docker-compose.yml` 顶层 `secrets:` 挂到 `/run/secrets/`。 |
| `secrets/alertmanager_smtp_password` | 本机文件式密钥：Alertmanager 邮件通道的 SMTP 授权码，同样末尾不能换行。 |
| `monitoring/prometheus/prometheus.yml` | Prometheus 抓取配置（backend、node-exporter、prometheus 自身等 job）。 |
| `monitoring/prometheus/alert_rules.yml` | 告警规则（9 组 14 条；阈值依据见 `calibration/ALERT_CALIBRATION_REPORT.md`）。 |
| `monitoring/prometheus/alertmanager.yml` | Alertmanager 路由与接收端（webhook / 邮件）；webhook 仍是占位，生产需改真实地址。 |
| `monitoring/grafana/provisioning/datasources/datasource.yml` | Grafana 数据源：Prometheus + Loki。 |
| `monitoring/grafana/provisioning/dashboards/dashboard.yml` | Grafana 面板供应器：从本目录加载 JSON 面板。 |
| `monitoring/grafana/provisioning/dashboards/aicourse-backend.json` | 后端总览面板（35 个 panel / 4 个 row）。 |
| `monitoring/loki/loki-config.yaml` | Loki 单机存储与保留配置。 |
| `monitoring/loki/promtail-config.yaml` | Promtail 采集配置：经 Docker socket 读取 backend 容器日志并送 Loki。 |

`monitoring/` 原先在仓库根目录，2026-12-13 随 Docker 资产一并收进本包；Compose 内的挂载路径仍写 `./monitoring/...`，因为编排文件现在就在本目录。

---

## 2. 启用方式（仓库根执行）

```bash
# 0) 准备根目录 .env（本目录不会自动读取 ../.env，必须显式 --env-file）
cp .env.example .env

# 1) 只起基础设施 + 应用（backend / frontend；engine-hub 需再叠 --profile python）
docker compose --env-file .env -f deploy/docker-compose.yml --profile full up -d --build

# 2) 叠加监控 / 备份
docker compose --env-file .env -f deploy/docker-compose.yml --profile full --profile monitor up -d --build
docker compose --env-file .env -f deploy/docker-compose.yml --profile full --profile ops up -d --build

# 3) 只校验插值与语法（不需要启动容器）
docker compose --env-file .env -f deploy/docker-compose.yml config -q
```

预构建镜像路径：

```bash
export GHCR_REPO=ghcr.io/<owner>/<repo>
export IMAGE_TAG=v1.5.0
docker compose --env-file .env -f deploy/docker-compose.yml -f deploy/docker-compose.ghcr.yml pull
docker compose --env-file .env -f deploy/docker-compose.yml -f deploy/docker-compose.ghcr.yml up -d --no-build
```

> Compose 以“第一个 `-f` 文件所在目录”为项目目录，因此本文件里的相对路径都按 `deploy/` 解析：构建上下文是 `../backend` / `../frontend` / `../python-services`，脚本挂载是 `../scripts/...`，监控与密钥是 `./monitoring/...` / `./secrets/...`。

---

## 3. 不在本目录的 Docker 文件（有意保留在原位）

| 路径 | 用途 | 为什么不搬进 deploy |
| --- | --- | --- |
| `backend/Dockerfile` + `backend/.dockerignore` | 后端镜像（Maven 构建 → JRE 运行，UID 10001） | Docker 的 `.dockerignore` 只从**构建上下文根目录**读取；`COPY pom.xml` / `COPY src` 也相对上下文。搬到 `deploy/` 会同时破坏忽略规则与复制路径。 |
| `frontend/Dockerfile` + `frontend/.dockerignore` | 前端镜像（Vite 构建 → nginx 运行） | 同上；运行期配置 `frontend/nginx.conf` 也被 Dockerfile 复制。 |
| `python-services/deploy/Dockerfile.hub` + `python-services/deploy/requirements/` | EngineHub 单口镜像（:8600，承载 KG / DeepGraph+RAG / LoRA） | 构建上下文仍是 `python-services/`；镜像只 COPY `src/aicourse_engine` 包，依赖清单统一在 `deploy/requirements/`（`hub.txt` 用 `-r` 引用同目录五份清单）。Compose 已用 `dockerfile: deploy/Dockerfile.hub` 指向它。 |

`python-services/{kg_service,fine_tune_service,engine_hub,deepgraph_rag}/` 旧目录不再承载运行代码；`Dockerfile*` 与 `requirements*.txt` 已迁入 `python-services/deploy/`，剩余目录只保留既有 `.venv` 与运行数据（C4 收口时只删除跟踪文件，不动物理数据）。

---

## 4. 维护约定

- 新增/改名监控配置时，同步改 `docker-compose.yml` 的挂载；`scripts/audit-stats.py` 依赖 `deploy/monitoring/...` 统计告警组与 Grafana 面板。
- 生产密钥只放 `deploy/secrets/` 或 `ACTUATOR_BASIC_PASSWORD_FILE` / `ALERTMANAGER_SMTP_PASSWORD_FILE` 指向的外部路径；永不打印、不提交、不贴对话。
- 本包未在目标环境 `up` 验证，不得把“配置齐备”表述为“已具备上线能力”。
