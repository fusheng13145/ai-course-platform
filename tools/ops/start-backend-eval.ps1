# 以「评测姿态」重启本机后端：读 .env 进进程环境（不打印任何值），
# 并把 AI 日配额抬到评测需要的量级（默认 100 次/日、20 万 token/日 会直接把 100 题批量打成 429）。
# 该姿态只用于评测，不作为生产配置；重启回默认姿态用 start-all.py backend 即可。
# 用法：powershell -File tools/ops/start-backend-eval.ps1

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
Set-Location $root

$envFile = Join-Path $root '.env'
if (-not (Test-Path $envFile)) { throw '.env 不存在' }
foreach ($line in Get-Content $envFile -Encoding UTF8) {
    $t = $line.Trim()
    if (-not $t -or $t.StartsWith('#') -or -not $t.Contains('=')) { continue }
    $k, $v = $t.Split('=', 2)
    [Environment]::SetEnvironmentVariable($k.Trim(), $v.Trim().Trim('"').Trim("'"), 'Process')
}

$env:AI_QUOTA_DAILY_REQUEST_LIMIT = '3000'
$env:AI_QUOTA_DAILY_TOKEN_BUDGET = '50000000'

# 与 tools/ops/start-all.py 同口径：四个能力（KG/检索/文档图/微调）现在都在 hub :8600 单口。
# .env 里 KG_BASE_URL/RAG_BASE_URL/FT_BASE_URL 仍是 2026-12-04 退役的 8001/8501/8003，
# 启动器会强制覆盖，但不经启动器直接 java -jar 时会打到死端口（实测 /rag/retrieve 全 UNAVAILABLE）。
$hubBase = 'http://localhost:8600'
$env:KG_BASE_URL = $hubBase
$env:RAG_BASE_URL = $hubBase
$env:DG_RAG_BASE_URL = $hubBase
$env:FT_BASE_URL = $hubBase

# 与 tools/ops/start-all.py 同口径：应用连接串只认 SPRING_DATASOURCE_*，
# .env 里存的是 MYSQL_APP_PASSWORD / MYSQL_ROOT_PASSWORD，必须在这里转一次。
if (-not $env:SPRING_DATASOURCE_PASSWORD) {
    $env:SPRING_DATASOURCE_PASSWORD = if ($env:MYSQL_APP_PASSWORD) { $env:MYSQL_APP_PASSWORD } else { $env:MYSQL_ROOT_PASSWORD }
}
if (-not $env:SPRING_DATASOURCE_USERNAME) { $env:SPRING_DATASOURCE_USERNAME = 'aicourse_app' }
if (-not $env:SPRING_DATASOURCE_URL) {
    $env:SPRING_DATASOURCE_URL = 'jdbc:mysql://localhost:3306/ai_course_platform?useSSL=true&requireSSL=true&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8&useUnicode=true'
}

$jar = Join-Path $root 'backend\target\backend-0.0.1-SNAPSHOT.jar'
if (-not (Test-Path $jar)) { throw "找不到 $jar，先跑 mvn package -DskipTests" }

$listener = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue |
    Select-Object -ExpandProperty OwningProcess -Unique
if ($listener) { $listener | ForEach-Object { Stop-Process -Id $_ -Force } ; Start-Sleep -Seconds 2 }

$log = Join-Path $root 'logs\test-runs\20261218-backend-eval-quota.out.log'
# 工作目录必须在 backend/：Sentinel 会把限流/降级规则落成相对路径 ./sentinel-rules，
# 从仓库根启动会在根目录长出运行期目录（tools/tests/test_workspace_hygiene.py 直接判红）。
Set-Location (Join-Path $root 'backend')
Start-Process -FilePath 'java' -ArgumentList @('-jar', $jar, '--server.port=8080') `
    -RedirectStandardOutput $log `
    -RedirectStandardError ($log -replace '\.out\.log$', '.err.log') `
    -WindowStyle Hidden
Set-Location $root
'已按评测姿态启动（8080），日志：' + $log