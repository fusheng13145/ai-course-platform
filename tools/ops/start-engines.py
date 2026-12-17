#!/usr/bin/env python3
"""
一键拉起后端引擎全链：Neo4j(7687) -> EngineHub(8600，单口承载 KG / 检索 / LoRA)，再交给 start.bat backend 起 Java。
==========================================================================================================
为什么需要它：手册 §18.5 把引擎启动写成五条手工 cmd 步骤，三个坑各自都能把演示判成"AI 没接上"：
  1) Python 引擎**只读进程环境、不读 `.env`**（DR-39，全文无 dotenv），所以
     `NEO4J_URI` / `DEEPSEEK_API_KEY` / `HF_HUB_OFFLINE` 必须由启动器导出；
  2) 后端只在**启动那一刻**探测引擎端口，引擎后起则要重启后端才切 `mode=ENGINE`；
  3) 缺 `HF_HUB_OFFLINE=1` 时 sentence-transformers 会联网向 HF 校验版本，本机无外网通道时
     **不报错而是挂死**，表现为 Java 侧 60s 后返"AI 服务暂时不可用"且 sources 为空。

**legacy 分离布局已于 2026-12-04 退役**：8001 / 8501 / 8003 三个独立进程不再是可选项，
`ENGINE_LAYOUT` 开关已删除。唯一形态是 EngineHub :8600 单口，按原始 path 前缀承载
`/api/v1/graph`、`/api/v1/deepgraph`、`/api/v1/rag`、`/api/v1/fine-tune` 四套契约前缀。
`kg` / `retrieval` / `ft` 是三能力视图；`deepgraph` / `rag` 作为旧前缀别名仍解析到 hub 这**一个进程**。

本脚本刻意**只补没在跑的东西**：已经在监听的端口一律不重启（双实例共用一套 MySQL/Redis
却各自计限流、日志分叉，DR-36 实测），也不会杀任何进程。缺依赖（如 Neo4j 安装位找不到）
只上报、不自行安装——本阶段 Docker 搁置，缺件一律回项目主（§17）。

用法（仓库根执行）：
    python tools\\ops\\start-engines.py            # 拉起缺的，打印每个服务的真实判定
    python tools\\ops\\start-engines.py --status   # 只探不看、不起任何进程
    python tools\\ops\\start-engines.py --only kg               # 能力名统一解析到 hub
    python tools\\ops\\start-engines.py --only deepgraph rag    # 旧前缀别名，同样解析到 hub
    python tools\\ops\\start-engines.py --reseed 1 4007   # 起完再灌 KG 图与 RAG 语料（幂等）

守卫测试：`python -m pytest tools/tests -q`（决策逻辑；起进程与等端口由真跑取证）。
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

for _s in (sys.stdout, sys.stderr):
    try:
        _s.reconfigure(encoding="utf-8", errors="replace")
    except Exception:  # pragma: no cover - 极老的运行时，不影响判定
        pass

ROOT = Path(__file__).resolve().parents[2]
# 【2026-12-04 legacy 拓扑退役】唯一形态是 EngineHub :8600：一个进程承载
# KG / 检索 / LoRA。8001 / 8501 / 8003 与 `ENGINE_LAYOUT` 开关已删除，
# 不再保留"看起来一样"的第二套启动路径（AGENTS §4.3）。
# `kg` / `retrieval` / `ft` 是能力视图；`--only deepgraph|rag` 作为旧前缀别名仍解析到 hub。
HUB_PORT = 8600
HUB_SERVICE = "hub"
ORDER = ("neo4j", HUB_SERVICE)
PORTS = {"neo4j": 7687, HUB_SERVICE: HUB_PORT}
HUB_CAPABILITIES = ("kg", "retrieval", "ft")
# `--only` 兼容旧前缀别名：deepgraph / rag 都指向同一个检索能力（hub 进程）。
CAPABILITY_ALIASES = {
    "kg": HUB_SERVICE,
    "retrieval": HUB_SERVICE,
    "ft": HUB_SERVICE,
    "deepgraph": HUB_SERVICE,
    "rag": HUB_SERVICE,
}
# hub 需要三套重依赖同装：解释器只在引擎自有 venv 里找。
# 旧 `python-services` 回滚目录已删除，不得再把候选指回去。
HUB_VENV_CANDIDATES = (
    "ai-engine/.venv",
)
HUB_REQUIRED_MODULES = ("requests", "numpy", "torch", "faiss")

# Neo4j 是仓库外的本机单机安装（§18.5）。首选 .env 的 NEO4J_HOME，其次本机已知路径；
# 都不存在则只上报，不猜路径、不装东西。
# 候选按平台排列：Windows 是本机 zip 单机版；Linux 只列常见安装位。
# 生产/容器编排不经过这里（compose 的 neo4j 用镜像自带进程，见 deploy/docker-compose.yml）；
# 都找不到时只上报，不猜路径、不装东西。
DEFAULT_NEO4J_HOMES = (
    r"D:\neo4j-community-5.26.12",  # Windows 本机（zip 单机版，必须 neo4j.bat console）
    "/opt/neo4j",                   # Linux 官方 tarball 常见位
    "/usr/local/neo4j",
    "/var/lib/neo4j",
)

DEFAULT_EMBED_MODEL = "BAAI/bge-small-zh-v1.5"
# 工作目录是包根 `ai-engine/src`；uvicorn 从该目录直接 import aicourse_ai。
SERVICE_DIRS = {HUB_SERVICE: "ai-engine/src"}
# hub 一个进程挂载四套前缀（/api/v1/graph|deepgraph|rag|fine-tune），是唯一入口。
APP_MODULES = {HUB_SERVICE: "aicourse_ai.main:app"}
LOG_DIR = ROOT / "logs"

# DR-63：引擎进程没有 dotenv，只调 os.getenv（kg_store.py:36/312-323、rag_engine.py:101-634）。
# 因此「写在 .env 里」不等于「会生效」——只有在下面这份名单里的键才会被导出到子进程。
# 名单先按能力分列（与各能力实际读取的键一一对应），再在末尾合并为 hub 一份并集；
# 未配置（缺失或空串）的键不导出，让引擎用自身默认。
_CAPABILITY_EXPORTS = {
    # 服务间内部认证（2026-11-10 V8 批）：kg/rag 的中间件在 INTERNAL_API_KEY 非空时校验
    # X-Internal-Key——启动器必须透传，否则 .env 配了钥匙、引擎却收不到（DR-63 同型盲区，
    # tools/tests/test_start_engines.py 的导出名单护栏已钉住该漂移）。
    "kg": ("INTERNAL_API_KEY", "NEO4J_USERNAME", "NEO4J_PASSWORD", "NEO4J_DATABASE",
           "PROJECT_NAMESPACE", "KG_BACKEND", "AICOURSE_ENGINE_DATA_DIR"),
    # LoRA 微调（原 8003，现 hub 内）。键名依据 lora_service.py / lora_engine.py / ft_llm.py
    # 的 os.getenv 实读点；DR-63 同型盲区——不导出则 .env 里配了也不生效。
    # **故意不导出 FT_ENGINE_READY**：它是 CI 用的「不启动训练线程」开关，生产误配成 1
    # 会让 /start 静默不训练，属于最不该被 .env 顺带打开的一类键。
    "ft": (
        "PROJECT_NAMESPACE",
        "FT_DATA_DIR",
        "FT_DEFAULT_BASE_MODEL",
        "FT_MODEL_MAP",
        "FT_DEVICE",
        "FT_TRAIN_STEPS",
        "FT_ALLOW_DOWNLOAD",
        "FT_PUBLIC_BASE",
        "FT_CORPUS_DIR",
        "FT_CORPUS_JSON",
        "FT_LLM_PROVIDER",
        "INTERNAL_API_KEY",
        "AI_PROVIDER",
        "OLLAMA_BASE_URL",
        "OLLAMA_MODEL",
        "OLLAMA_THINK",
        "FT_OLLAMA_BASE_URL",
        "FT_OLLAMA_MODEL",
        "FT_OLLAMA_TIMEOUT",
        "HF_HOME",
        "HF_HUB_CACHE",
    ),
    # `rag` 不再是独立能力项（8002 已退役）：知识库旋钮并入下面的 "deepgraph"
    # （同一进程的两套路由），`--only rag` 由 CAPABILITY_ALIASES 解析到 hub。

    # deepgraph_rag（原 8501，现 hub 内）。键名依据引擎 config.py / llm_client.py /
    # neo4j_handler.py 的 os.getenv 实读点（DR-63 同型：不导出则 .env 配了也不生效）。
    # DEEPSEEK_API_KEY 走 api_key 通道（见 engine_env），占位值一律不转；
    # CROSS_ENCODER_MODEL 允许用平台缓存的中文重排模型覆盖默认英文模型。
    "deepgraph": (
        "DG_DATA_DIR",
        "DEEPGRAPH_DATA_DIR",
        "LLM_PROVIDER",
        "MODEL",
        "DEEPSEEK_MODEL",
        "OLLAMA_API_URL",
        "OLLAMA_BASE_URL",
        "NEO4J_URI",
        "NEO4J_USERNAME",
        "NEO4J_PASSWORD",
        "NEO4J_DATABASE",
        "PROJECT_NAMESPACE",
        # 课程知识图谱桥接目标（2026-11-22）：抽取三元组/层次树并入 kg_service 课程图谱
        "KG_BASE_URL",
        "DG_KG_SYNC",
        # 大文档嵌入批处理垫片的批大小（api_server 运行期兼容层）
        "DG_EMBED_BATCH",
        # 知识库（原 8002 rag_service）的旋钮：3B-2 收敛后这些键由**同一进程**读取，
        # 因此必须并进本名单。少一个键＝hub 里的知识库静默回落引擎默认值（能力降级）。
        "DEEPSEEK_BASE_URL",
        "RAG_EMBED_MODEL",
        "RAG_DATA_DIR",
        "RAG_CHUNK_SIZE",
        "RAG_CHUNK_OVERLAP",
        "RAG_GRAPH_ENABLED",
        "RAG_HYDE_ENABLED",
        "RAG_HYDE_TIMEOUT",
        "RAG_HYDE_ALLOW_OLLAMA",
        "RAG_HYDE_CACHE_MAX",
        "RAG_HYDE_CACHE_TTL",
        "RAG_HYDE_FAIL_THRESHOLD",
        "RAG_HYDE_FAIL_COOLDOWN",
        "RAG_SEARCH_CACHE_MAX",
        "RAG_SEARCH_CACHE_TTL",
        "RAG_RERANK_ENABLED",
        "RAG_RERANK_MODEL",
        "RAG_RERANK_POOL",
        "RAG_RERANK_MAX_LENGTH",
        # 适配器身份/限流/上传（阶段4）：不导出则 .env 配置对 hub 不生效
        "DG_INTERNAL_AUTH_MODE",
        "DG_RATE_LIMIT_PER_MINUTE",
        "DG_MAX_UPLOAD_BYTES",
        "CROSS_ENCODER_MODEL",
        "HF_ENDPOINT",
        "HF_HOME",
        "HF_HUB_CACHE",
        "INTERNAL_API_KEY",
    ),
}

# hub 是三个引擎同进程：导出名单必须是**三家并集**。少导出一个键，该能力就会静默回落到
# 引擎默认值（例：INTERNAL_API_KEY 漏了 = 内部认证形同关闭；HF_HUB_OFFLINE 漏了 = 无外网挂死），
# 与批次 3B-2「8002 并入 8501 时 15 个 RAG_* 键必须并入导出名单」同一条教训。
ENGINE_EXPORTS = {
    HUB_SERVICE: tuple(dict.fromkeys(
        [key for service in _CAPABILITY_EXPORTS.values() for key in service]
    ))
}

NEO4J_START_TIMEOUT = 120.0
ENGINE_START_TIMEOUT = 60.0


# ------------------------------------------------------------------ 纯判定


def parse_env(text: str) -> dict:
    """.env 文本 -> dict（跳过注释与空行，去首尾空白与成对引号）。"""
    parsed = {}
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.partition("=")
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
            value = value[1:-1]
        parsed[key.strip()] = value
    return parsed


def effective_api_key(value) -> str | None:
    """只有形如 `sk-…` **且全 ASCII** 的值才算真密钥；占位串/含备注的值一律按未配置处理。

    DR-38 管"看着像占位串"，DR-82 管"粘了中文备注"：后者能过前缀检查，却会在引擎写
    Authorization 头时抛 UnicodeEncodeError，而旧代码整段吞掉该异常，表现为"AI 恒为抽取式"
    且无从定位。在启动器这一层就拒绝，比让请求在运行时静默失败更可诊断。
    """
    if not value:
        return None
    stripped = str(value).strip()
    if not stripped.startswith("sk-"):
        return None
    return stripped if stripped.isascii() else None


def default_exists(path: str) -> bool:
    return Path(path).is_dir()


def default_file_exists(path: str) -> bool:
    """解释器是**文件**，不能用上面的 `is_dir()` 判（那样 venv 永远判成不存在）。"""
    return Path(path).is_file()


def discover_neo4j_home(env: dict, exists=default_exists) -> str | None:
    """定位 Neo4j 安装目录。写了 NEO4J_HOME 但目录不存在时**不回落到默认位**——
    静默换库会让图谱对不上，必须显式失败并上报。"""
    configured = (env.get("NEO4J_HOME") or "").strip()
    if configured:
        return configured if exists(configured) else None
    for candidate in DEFAULT_NEO4J_HOMES:
        if exists(candidate):
            return candidate
    return None


def hf_hub_dir(env: dict) -> str:
    hf_home = (env.get("HF_HOME") or "").strip()
    if hf_home:
        return str(Path(hf_home) / "hub")
    return str(Path.home() / ".cache" / "huggingface" / "hub")


def model_snapshot_dir(hub: str, model_name: str) -> str:
    """HF 缓存的目录名规则：models--<org>--<repo>（本机实测 models--BAAI--bge-small-zh-v1.5）。"""
    return str(Path(hub) / f"models--{model_name.replace('/', '--')}")


def offline_flags(env: dict, exists=default_exists) -> dict:
    """模型已在本地缓存才设离线位；缓存缺失时保持在线，否则新机器首轮嵌入直接报错而不去下载。"""
    model = (env.get("RAG_EMBED_MODEL") or DEFAULT_EMBED_MODEL).strip()
    snapshot = model_snapshot_dir(hf_hub_dir(env), model)
    if not exists(snapshot):
        return {}
    return {"HF_HUB_OFFLINE": "1", "TRANSFORMERS_OFFLINE": "1"}


def should_start(enabled_flag) -> bool:
    """.env 里显式写 false/0/no 一律优先（与 start-all.py 的 backend_env() 同口径）。"""
    if enabled_flag is None:
        return True
    return str(enabled_flag).strip().lower() not in ("false", "0", "no", "off")


def plan(status: dict, want: dict, order: tuple = None) -> list:
    """按依赖顺序返回"该起但还没在跑"的服务；已在跑的绝不重启。

    唯一顺序是 ORDER = (neo4j, hub)。保留 `order` 参数只为让调用方/测试显式传参，
    默认值仍走同一份 ORDER，不存在第二套顺序表。
    """
    order = ORDER if order is None else order
    return [name for name in order if want.get(name, True) and not status.get(name)]


def engine_env(base: dict, *, neo4j_uri=None, api_key=None, offline=None, dotenv=None) -> dict:
    """引擎不读 .env，所以导出必须在这里完成。

    hub 一个进程同时读三套能力的键：密钥/离线位/kg 图库地址与能力开关都要给到，
    否则只有一部分能力正常（少一个键＝静默回落引擎默认值）。
    dotenv 是启动器解析出的 .env 读数（DR-63）：名单内的键由它显式导出，
    否则 .env 里配了也只会静默回落引擎默认值。
    """
    env = dict(base)
    env.pop("DEEPSEEK_API_KEY", None)
    env.pop("NEO4J_URI", None)
    source = dotenv or {}
    for key in ENGINE_EXPORTS[HUB_SERVICE]:
        value = source.get(key)
        if value is not None and str(value).strip():
            env[key] = str(value).strip()
    # 生成层 llm_client.call_llm 需要 DeepSeek 密钥（LLM_PROVIDER=deepseek 时）；
    # 占位值不转（effective_api_key 已过滤）。
    # 离线位同样必须转：本进程内含知识库的 sentence-transformers / Cross-Encoder，
    # 缺 HF_HUB_OFFLINE 时无外网会挂死（§18.5 同型）。
    if api_key:
        env["DEEPSEEK_API_KEY"] = api_key
    env.update(offline or {})
    if neo4j_uri:
        env["NEO4J_URI"] = neo4j_uri
    # 能力开关下发：显式 false 的引擎在 hub 内不 import（省 torch 与模型内存），
    # 并在 /health 里标 skipped=true——「跳过」可见，不伪装成健康。
    skip = [
        capability
        for capability, flag in (
            ("kg", "KG_ENABLED"),
            ("deepgraph", "DG_RAG_ENABLED"),
            ("ft", "FT_ENABLED"),
        )
        if not should_start(source.get(flag))
    ]
    if skip:
        env["ENGINE_HUB_SKIP"] = ",".join(skip)
    return env


def hub_deps_ok(python_exe: str, *, timeout: int = 60) -> bool:
    """真跑一次 import 判定该解释器能否承载 hub 三能力。

    只判 `.venv` 目录存在会误选 `kg_service\\.venv`（没有 requests/numpy/torch），
    结果端口在听、`/health` 也 200，但 KG/DeepGraph/知识库全部 import 失败后静默降级——
    这类假绿只能靠「导入实测」挡住。subprocess 每次多花几秒，但只在 hub 启动时跑一次。
    """
    code = "import " + ",".join(HUB_REQUIRED_MODULES)
    try:
        proc = subprocess.run(
            [python_exe, "-c", code],
            capture_output=True, text=True, timeout=timeout,
        )
        return proc.returncode == 0
    except (OSError, subprocess.SubprocessError):
        return False


def venv_python(service: str, *, root: Path = ROOT, exists=default_file_exists,
                probe_hub=None) -> str | None:
    """hub 的 venv 解释器；不存在返回 None，由调用方回落当前解释器。

    为什么不能直接用 `sys.executable`：重依赖（sentence-transformers / torch / faiss）
    只在引擎自己的 `ai-engine/.venv` 里声明，而启动器通常由另一套 Python 跑。
    用缺包的解释器起 hub，三套能力会因缺包 import 失败——端口在听、健康检查也 200，
    但检索永远是空/占位，这类失败没有任何报错，只能靠解释器路径本身钉住。
    venv 缺失是**如实上报**的降级，不是静默换解释器。

    legacy 分离布局退役后，只有 hub 一个进程有解释器选择；传能力名是调用错误，
    直接抛 ValueError，避免又长出一套「每个能力各找 venv」的旧路径。
    """
    if service != HUB_SERVICE:
        raise ValueError(f"引擎已收敛为 {HUB_SERVICE} 单进程，不存在 {service} 的 venv")
    parts = ("Scripts", "python.exe") if os.name == "nt" else ("bin", "python")
    # hub 没有自己的 venv 时，必须落到「三套重依赖都装齐的那个」：
    # 用系统解释器起 hub 会让 torch/faiss/jieba 全部 import 失败 -> 三能力齐降级且不报错。
    probe = probe_hub or hub_deps_ok
    skipped = []
    for candidate_dir in HUB_VENV_CANDIDATES:
        candidate = root / candidate_dir / parts[0] / parts[1]
        if not exists(str(candidate)):
            continue
        if probe(str(candidate)):
            return str(candidate)
        skipped.append(candidate_dir)
    if skipped:
        print(f"[WARN] hub 候选 venv 缺依赖已跳过：{', '.join(skipped)}"
              f"（需要 {'/'.join(HUB_REQUIRED_MODULES)}），回落启动器解释器")
    return None


def engine_python(service: str) -> str:
    """两个启动器共用的解释器选择：优先服务自己的 venv，缺失才回落当前解释器。

    放在这里而不是各启动器各写一份：`start-engines.py` 与 `start-all.py` 都构造 uvicorn
    命令，两处一旦分叉就会出现「一键启动用系统解释器、单起引擎用 venv」这种只在一半
    路径上成立的假绿（本仓已因同类分叉吃过 DR-36 的教训）。
    """
    return venv_python(service) or sys.executable


def uvicorn_command(module: str, port: int, python_exe=None) -> list:
    """用 `python_exe` 起 uvicorn（缺省为当前解释器），只绑 127.0.0.1——两个引擎都无鉴权，
    绑 0.0.0.0 等于把图谱写接口开放到局域网。"""
    return [
        python_exe or sys.executable,
        "-m",
        "uvicorn",
        module,
        "--host",
        "127.0.0.1",
        "--port",
        str(port),
    ]


def probe_url(service: str) -> str:
    """能力探针统一走 hub :8600 的原始 path 前缀；单口后不存在第二组端口。

    hub 自带的 `/health` 是聚合读（四能力状态在 body.services[]），
    各能力的 `/health` 仍保留原路径，用于状态页给出更细的读数。
    """
    if service == HUB_SERVICE:
        return f"http://127.0.0.1:{HUB_PORT}/health"
    paths = {
        "kg": "/api/v1/graph/health",
        # 知识库探针用 documents 而非 /health：状态页要顺带给出语料条数，
        # 该路由一直存在且返回列表，比只看 200 更有信息量。
        "rag": "/api/v1/rag/documents",
        "deepgraph": "/api/v1/deepgraph/health",
        "ft": "/api/v1/fine-tune/health",
    }
    if service in paths:
        return f"http://127.0.0.1:{HUB_PORT}{paths[service]}"
    return "http://127.0.0.1:7474"


def neo4j_bin(home: str) -> Path:
    """Neo4j 启动脚本：Windows 是 `bin\\neo4j.bat`，Linux/macOS 是无扩展名的 `bin/neo4j`。
    写死 `.bat` 的旧版本在非 Windows 上必然找不到文件，Linux 启动器因此不可用（E-01 残项）。"""
    return Path(home) / "bin" / ("neo4j.bat" if os.name == "nt" else "neo4j")


def neo4j_launch_command(home: str) -> list:
    """只能用 console：zip 单机版没装成服务，`neo4j start` 会直接报
    "Neo4j service is not installed / Unable to start"（2026-10-10 真跑实测）。
    console 在前台跑，关窗即停——与引擎窗口同一姿态。子命令两平台同名。"""
    return [str(neo4j_bin(home)), "console"]


def engine_ready(port_up: bool, health) -> bool:
    """端口在监听不足以判就绪：uvicorn 先绑口、后装载路由与模型，此时间探针拿不到响应。"""
    return bool(port_up) and health is not None


def graph_backend(health) -> str:
    """把 /graph/health 的 backend 读成可展示的事实；拿不到响应只能说 unknown，不粉饰成 neo4j。"""
    if isinstance(health, dict) and health.get("backend"):
        return str(health["backend"])
    return "unknown"


def graph_healthy(health) -> bool:
    """图谱模块"已加载"不等于图谱"能用"。

    hub 的 `/health` 只说明 kg_service 模块 import 成功；Neo4j 凭据错误时模块仍是
    ready，但 `/api/v1/graph/health` 会返回 503。后端开关和状态页都必须以后者为准，
    否则用户看到全绿，第一次查询图谱才失败。
    """
    return isinstance(health, dict) and str(health.get("status") or "").lower() == "ok"


# ------------------------------------------------------------------- IO 层


def is_port_listening(port: int, host: str = "127.0.0.1", timeout: float = 0.35) -> bool:
    import socket

    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.settimeout(timeout)
        return sock.connect_ex((host, port)) == 0


def wait_until(check, *, timeout: float, interval: float = 1.0, sleep=time.sleep, now=time.monotonic):
    start = now()
    while True:
        if check():
            return True
        if now() - start >= timeout:
            return False
        sleep(interval)


def http_json(url: str, timeout: float = 2.0):
    try:
        with urllib.request.urlopen(url, timeout=timeout) as resp:
            if resp.status != 200:
                return None
            return json.loads(resp.read().decode("utf-8"))
    except Exception:
        return None


def spawn_detached(cmd: list, cwd: Path, env: dict, log_path: Path | None = None) -> subprocess.Popen:
    """新窗口里跑 uvicorn，日志留在窗口内可滚；父脚本退出后进程继续存活。"""
    flags = 0
    if os.name == "nt":
        flags = getattr(subprocess, "CREATE_NEW_CONSOLE", 0)
        popen = subprocess.Popen(cmd, cwd=str(cwd), env=env, creationflags=flags)
    else:  # pragma: no cover - 本机为 Windows，这里只是不炸
        handle = open(log_path, "ab") if log_path else subprocess.DEVNULL
        popen = subprocess.Popen(cmd, cwd=str(cwd), env=env, stdout=handle, stderr=handle)
    time.sleep(1.0)  # 让窗口起来；真正的判定等端口
    return popen


def start_neo4j(home: str, env: dict) -> bool:
    launcher = neo4j_bin(home)
    if not launcher.exists():
        print(f"[FAIL] 找不到 {launcher}（平台 {os.name}）")
        return False
    spawn_detached(neo4j_launch_command(home), Path(home), env)
    return wait_until(lambda: is_port_listening(PORTS["neo4j"]), timeout=NEO4J_START_TIMEOUT)


def probe(service: str):
    return http_json(probe_url(service), timeout=3.0)


def wait_for_engine(service: str, *, timeout: float = ENGINE_START_TIMEOUT) -> bool:
    return wait_until(lambda: engine_ready(is_port_listening(PORTS[service]), probe(service)),
                      timeout=timeout)


def start_engine(service: str, env: dict) -> bool:
    workdir = ROOT / SERVICE_DIRS[service]
    if not workdir.is_dir():
        print(f"[FAIL] 服务目录不存在：{workdir}")
        return False
    own_python = venv_python(service)
    if own_python is None:
        print(f"[WARN] {service} 没有自己的 .venv，回落当前解释器 {sys.executable}"
              "（重依赖缺失时会静默降级，请在服务目录建 venv 后重跑）")
    python_exe = engine_python(service)
    print(f"[INFO] {service} 解释器：{python_exe}")
    cmd = uvicorn_command(APP_MODULES[service], PORTS[service], python_exe)
    log_path = LOG_DIR / f"{service}-engine.log"
    log_path.parent.mkdir(parents=True, exist_ok=True)
    spawn_detached(cmd, workdir, env, log_path)
    return wait_for_engine(service)


# ------------------------------------------------------------------ 状态与主流程


def engine_data_root(env: dict) -> str:
    """统一根的派生规则：未显式配置引擎根时，落在 `AICOURSE_DATA_DIR/engine`。

    为什么必须在这里派生：后端、MinIO、上传与引擎是同一套部署，运行数据只应有一个根。
    只让引擎读自己的默认 `ai-engine/data` 会让同一台机器出现第二个数据根，备份与迁移
    必然漏一侧。显式 `AICOURSE_ENGINE_DATA_DIR` 永远优先；相对路径按仓库根解析，
    不能按 `ai-engine/src` 的工作目录解析，否则会落到包目录里。
    """
    explicit = (env.get("AICOURSE_ENGINE_DATA_DIR") or "").strip()
    if explicit:
        return explicit
    app_root = (env.get("AICOURSE_DATA_DIR") or "").strip()
    if not app_root:
        return ""
    root = Path(app_root).expanduser()
    if not root.is_absolute():
        root = ROOT / root
    return str(root / "engine")


def merged_env() -> dict:
    env = dict(os.environ)
    dotenv = ROOT / ".env"
    if dotenv.exists():
        env.update(parse_env(dotenv.read_text(encoding="utf-8", errors="replace")))
    derived = engine_data_root(env)
    if derived:
        env["AICOURSE_ENGINE_DATA_DIR"] = derived
    return env


def status_snapshot() -> dict:
    return {name: is_port_listening(port) for name, port in PORTS.items()}


def hub_service_item(capability: str):
    """从 hub `/health` 的 services[] 取单个能力的就绪/跳过读数；取不到返回 None。"""
    body = probe(HUB_SERVICE)
    if not isinstance(body, dict):
        return None
    for item in body.get("services") or []:
        if item.get("capability") == capability:
            return item
    return None


def describe(service: str, up: bool) -> str:
    if not up:
        return "DOWN"
    if service == "neo4j":
        return "UP (端口在监听)"
    if service == HUB_SERVICE:
        body = probe(HUB_SERVICE)
        if not isinstance(body, dict):
            return "UP (端口在监听，/health 未响应)"
        parts = []
        for item in body.get("services") or []:
            capability = item.get("capability")
            if item.get("skipped"):
                parts.append(f"{capability}:跳过")
            elif item.get("ready") and capability == "kg" and not graph_healthy(probe("kg")):
                parts.append("kg:降级（图谱健康检查失败）")
            else:
                parts.append(f"{capability}:{'ok' if item.get('ready') else '降级'}")
        return f"UP ({'，'.join(parts)})"
    # 能力视图：先看 hub 是否真的加载了该能力（skip ≠ 降级，加载失败要如实报错），
    # 再给该能力自己的细读数——避免"端口在听就报 UP"的假绿。
    item = hub_service_item(service)
    if item is None:
        return "UP (hub /health 未上报该能力)"
    if item.get("skipped"):
        return "SKIP (hub 内未加载，见 ENGINE_HUB_SKIP)"
    if not item.get("ready"):
        return f"DOWN (hub 内加载失败：{item.get('error') or '未知错误'})"
    if service == "kg":
        health = probe("kg")
        if not graph_healthy(health):
            return "DOWN (图谱健康检查失败：/api/v1/graph/health 未返 status=ok)"
        return f"UP (backend={graph_backend(health)})"
    if service == "retrieval":
        corpus = probe("rag")
        graph = probe("deepgraph")
        if corpus is None and graph is None:
            return "UP (端口在监听，检索端点未响应)"
        parts = []
        if isinstance(corpus, dict):
            items = corpus.get("documents")
            if isinstance(items, list):
                parts.append(f"语料文档数={len(items)}")
        elif isinstance(corpus, list):
            parts.append(f"语料文档数={len(corpus)}")
        if isinstance(graph, dict):
            engine = graph.get("engine") or {}
            parts.append(f"provider={engine.get('provider') or '?'}")
            docs_count = graph.get("documents_count")
            parts.append(f"文档图文档数={docs_count if docs_count is not None else '?'}")
            loaded = graph.get("pipelines_loaded") or []
            parts.append(f"已加载管道={loaded or '无'}")
        return f"UP ({'，'.join(parts)})" if parts else "UP"
    if service == "rag":
        docs = probe("rag")
        if docs is None:
            return "UP (端口在监听，/api/v1/rag/documents 未响应)"
        items = docs.get("documents") if isinstance(docs, dict) else docs
        count = len(items) if isinstance(items, list) else "?"
        return f"UP (语料文档数={count})"
    if service == "ft":
        body = probe("ft")
        if not isinstance(body, dict):
            return "UP (端口在监听，/api/v1/fine-tune/health 未响应)"
        # engine_available=false 是**如实读数**（重依赖缺失或懒加载失败），不粉饰成可用
        ready = "true" if body.get("engine_available") else "false"
        missing = body.get("deps_missing") or []
        tail = f"，缺 {','.join(map(str, missing))}" if missing else ""
        device = body.get("device") or "?"
        return f"UP (engine_available={ready}，device={device}{tail})"
    if service == "deepgraph":
        body = probe("deepgraph")
        if not isinstance(body, dict):
            return "UP (端口在监听，/api/v1/deepgraph/health 未响应)"
        engine = body.get("engine") or {}
        provider = engine.get("provider") or "?"
        neo4j = (body.get("neo4j") or {}).get("reachable")
        courses = body.get("courses_indexed") or []
        docs_count = body.get("documents_count")
        loaded = body.get("pipelines_loaded") or []
        return (f"UP (provider={provider}，neo4j={'up' if neo4j else 'down'}，"
                f"文档图课程={courses or '无'}，文档数={docs_count if docs_count is not None else '?'}，"
                f"已加载管道={loaded or '无'})")
    return "UP"


def run_reseed(courses: list) -> None:
    args = [sys.executable, str(ROOT / "tools" / "db" / "sync-kg-to-python.py")] + courses
    print(f"$ {' '.join(args)}")
    subprocess.run(args, cwd=str(ROOT), check=False)
    args = [sys.executable, str(ROOT / "tools" / "db" / "seed-rag-corpus.py")] + courses
    print(f"$ {' '.join(args)}")
    subprocess.run(args, cwd=str(ROOT), check=False)


def main(argv=None) -> int:
    argv = list(sys.argv[1:] if argv is None else argv)
    # None = 未显式指定 --only，稍后按布局补齐；显式才收窄
    only = None
    courses: list[str] = []
    reseed = False
    status_only = False

    idx = 0
    while idx < len(argv):
        token = argv[idx]
        if token == "--status":
            status_only = True
        elif token == "--reseed":
            reseed = True
        elif token == "--only":
            idx += 1
            only = []
            while idx < len(argv) and not argv[idx].startswith("--"):
                only.append(argv[idx])
                idx += 1
            idx -= 1
        elif token.lstrip("-").isdigit():
            courses.append(token)
        idx += 1

    env = merged_env()
    engine_root = (env.get("AICOURSE_ENGINE_DATA_DIR") or "").strip()
    if engine_root:
        try:
            engine_root.encode("ascii")
        except UnicodeEncodeError:
            print("[WARN] 引擎数据根含非 ASCII 字符，文档图 FAISS 会回退到用户目录第二数据根；"
                  "请在 .env 将 AICOURSE_ENGINE_DATA_DIR 指向纯 ASCII 目录")
    status = status_snapshot()
    # `--only` 接受能力名或进程名：kg/retrieval/ft 与旧别名 deepgraph/rag 都解析到 hub。
    requested = [CAPABILITY_ALIASES.get(name, name) for name in (only or ORDER)]
    only = [name for name in requested if name in ORDER] or list(ORDER)

    if status_only:
        print("[布局] hub 单口（legacy 分离布局已退役：8001/8501/8003 不再启动）")
        for name in ORDER:
            print(f"{name:6s} port {PORTS[name]}: {describe(name, status[name])}")
        for capability in HUB_CAPABILITIES:
            print(f"{capability:6s} port {HUB_PORT}（hub 能力）: "
                  f"{describe(capability, status[HUB_SERVICE])}")
        return 0

    neo4j_home = discover_neo4j_home(env)
    # hub 只需一个进程：任一能力开启即拉起（具体加载哪些由 ENGINE_HUB_SKIP 下发）
    capabilities = (
        should_start(env.get("KG_ENABLED")),
        should_start(env.get("DG_RAG_ENABLED")),
        should_start(env.get("FT_ENABLED")),
    )
    want = {
        "neo4j": should_start(env.get("NEO4J_ENABLED")) and bool(neo4j_home),
        HUB_SERVICE: any(capabilities),
    }
    want = {name: want.get(name, False) and name in only for name in ORDER}
    todo = plan(status, want, ORDER)

    api_key = effective_api_key(env.get("DEEPSEEK_API_KEY"))
    offline = offline_flags(env)
    uri = (env.get("KG_NEO4J_URI") or env.get("NEO4J_URI") or "bolt://127.0.0.1:7687").strip()

    print("=" * 60)
    print(" AI Course Platform - engines (Neo4j / Engine Hub :8600 承载 KG+检索+LoRA)")
    print("=" * 60)
    if not todo:
        print("[OK] 引擎端口都已在监听，本次不重复拉起任何进程（hub :8600 单口）。")
    for name in todo:
        if name == "neo4j":
            print(f"[..] 启动 Neo4j：{neo4j_home}")
            ok = start_neo4j(neo4j_home, env)
        else:
            exported = engine_env(
                os.environ,
                neo4j_uri=uri,
                api_key=api_key,
                offline=offline,
                dotenv=env,
            )
            print(f"[..] 启动 ENGINE HUB 引擎（:{PORTS[name]}，新窗口，日志在窗口内）")
            ok = start_engine(name, exported)
        print(f"[{'OK' if ok else 'FAIL'}] {name} {'已监听' if ok else '未在预期时间内监听'}")

    final = status_snapshot()
    if want["neo4j"] and not neo4j_home and HUB_SERVICE in only:
        print(
            "[WARN] 找不到 Neo4j 安装目录（.env 的 NEO4J_HOME 或已知位："
            f"{' / '.join(DEFAULT_NEO4J_HOMES)}）。KG 会回落内存图，重启即丢。"
            " 请把 NEO4J_HOME=<安装目录> 写进 .env；本机没有图库请回项目主，不要拉容器（§17）。"
        )
    provider = env.get("AI_PROVIDER") or os.getenv("AI_PROVIDER", "deepseek")
    if provider.strip().lower() in ("ollama", "local"):
        print(f"[INFO] 生成后端为本地 Ollama（{env.get('OLLAMA_MODEL') or 'qwen2.5:7b-instruct'}），"
              "无需 DEEPSEEK_API_KEY；Ollama 不可用时 RAG 仍按抽取式降级。")
    elif api_key is None:
        print("[WARN] DEEPSEEK_API_KEY 未配置或形如占位串 -> RAG 恒为抽取式回答（§40），不阻塞启动。")
    if offline:
        print("[OK]   嵌入模型已在本机缓存 -> 导出 HF_HUB_OFFLINE=1（缺这一步会让检索挂死，§18.5）")
    else:
        print("[INFO] 嵌入模型未缓存 -> 不设离线位，首次检索会尝试下载模型（需外网）。")

    print("-" * 60)
    for name in ORDER:
        print(f"{name:6s} :{PORTS[name]}  {describe(name, final[name])}")
    for capability in HUB_CAPABILITIES:
        print(f"{capability:6s} :{HUB_PORT}  {describe(capability, final[HUB_SERVICE])}")
    print("-" * 60)

    if is_port_listening(8080) and todo:
        print(
            "[WARN] 后端已在跑而引擎刚起：Java 只在启动那一刻探测引擎，"
            "需重启 start.bat backend 才会切到 mode=ENGINE。"
        )
    if final[HUB_SERVICE] and not final["neo4j"]:
        print("[INFO] Neo4j 端口未起 -> KG 只能是内存图或尚未初始化，见上一行 backend 判定")
    kg_backend = graph_backend(probe("kg")) if final[HUB_SERVICE] else "down"
    if kg_backend == "memory":
        hint = "（Neo4j 本次刚起，KG 是更早起的进程，需关掉它的窗口重跑 start-engines.py 才会接上图库）" if "neo4j" in todo else ""
        print(f"[WARN] KG 走的是内存图{hint} -> 图谱重启即丢，接上后重跑 python tools\\db\\sync-kg-to-python.py 1 4007")
    if reseed:
        run_reseed(courses or ["1", "4007"])
    elif final.get(HUB_SERVICE):
        docs = probe("rag")
        items = docs.get("documents") if isinstance(docs, dict) else docs
        if isinstance(items, list) and not items:
            print("[INFO] RAG 语料为空 -> 问答会返「AI 服务暂时不可用」。重放：python tools\\db\\seed-rag-corpus.py")

    wanted = [name for name in ORDER if name != "neo4j" and want.get(name)]
    missing = [name for name in wanted if not final.get(name)]
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main())
