#!/usr/bin/env bash
# =============================================================================
# AI Course Platform - 可复现镜像构建命令（挂账清单第 7 项）
#
# 本机（Windows，无 Docker daemon）无法执行本脚本；以下命令已固化进
# 原 .github/workflows/ci.yml 的 "Docker Images Build" 作业（工作流已于 2026-12-03 移除）。
# 本机未构建、未验证，不得把本脚本的存在当成“镜像已构建通过”。
#
# 构建范围（deploy/docker-compose.yml 中带 build: 的三个服务）：
#   - backend      （Spring Boot，Java 21，profile: full）
#   - frontend     （Vite 构建 + nginx 运行，profile: full）
#   - engine-hub   （Python 四能力单口 :8600，profile: python）
#
# 用法（在仓库根目录、有 Docker 且 .env 已填六个必填键的机器上）：
#   ./tools/ops/build_images.sh
#   ./tools/ops/build_images.sh --no-pull      # 不预拉基础镜像
#
# 说明：compose 的 ${VAR:?} 插值要求 .env（或环境变量）齐全；脚本先做静态检查，
#       缺键时直接失败，避免构建到一半才报错。
# =============================================================================
set -euo pipefail

NO_PULL=0
while [ $# -gt 0 ]; do
    case "$1" in
        --no-pull) NO_PULL=1 ;;
        -h|--help) sed -n '2,30p' "$0"; exit 0 ;;
        *) echo "[ERROR] 未知参数：$1" >&2; exit 1 ;;
    esac
    shift
done

REPO_ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$REPO_ROOT"

command -v docker >/dev/null 2>&1 || {
    echo "[ERROR] docker CLI 不可用；本机无 Docker 时请交由 CI 执行。" >&2
    exit 1
}

if [ -f .env ]; then
    # shellcheck disable=SC1091
    set -a; . ./.env; set +a
fi

for key in MYSQL_ROOT_PASSWORD REDIS_PASSWORD JWT_SECRET APP_ADMIN_INITIAL_PASSWORD NEO4J_PASSWORD GRAFANA_ADMIN_PASSWORD; do
    eval "value=\${$key:-}"
    if [ -z "$value" ]; then
        echo "[ERROR] 缺少必填键 $key；先运行 tools/ci/check-required-env.py" >&2
        exit 1
    fi
done

echo "[1/3] 校验 compose 插值"
docker compose -f deploy/docker-compose.yml config -q

# backend/frontend 在 profiles: ["full"]，engine-hub 在 profiles: ["python"]；
# 只写 --profile python 会跳过 backend/frontend，必须两个 profile 同时启用。
echo "[2/3] 构建 backend / frontend / engine-hub"
if [ "$NO_PULL" -eq 0 ]; then
    docker compose -f deploy/docker-compose.yml --profile full --profile python build --pull
else
    docker compose -f deploy/docker-compose.yml --profile full --profile python build
fi

echo "[3/3] 本机构建产物"
docker image ls --format '{{.Repository}}:{{.Tag}}\t{{.ID}}\t{{.Size}}' | grep -E 'backend|frontend|engine-hub' || true

echo "[DONE] 构建命令执行完毕。原 CI Docker 作业已于 2026-12-03 移除，镜像构建以本机命令为准。"
