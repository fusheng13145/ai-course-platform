#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""附录 B 统计口径审计脚本（可复跑）。

用途：把《项目手册》附录 B「统计口径权威总表」的核心数据点从源码实测出来，
避免手册数字与仓库实际结构漂移（历史上多次出现两套数字）。

用法：
    python tools/ci/audit-stats.py            # 打印审计表
    python tools/ci/audit-stats.py --json     # 输出 JSON（供脚本消费）

口径原则：
  - 每一行都注明口径（文件计数 / 正则计数 / 严格 CREATE TABLE 行计数 / CREATE TABLE 表名去重），
    与手册口径列一一对应；当前库表数看「全迁移去重」行，
    「index.sql 落后迁移的表数」为 0 表示全量初始化脚本已与迁移对齐（2026-10-17 DR-61 回补后）；
    V1 仍为 48 张（Flyway 校验和冻结、不可回改），不能拿它当当前库表数；
  - 只做静态计数，不做「运行期识别」，故与运行期数字（如实际 @RestController 数）可能略有差异；
  - 计数路径全部相对仓库根，脚本可在任意 CWD 下运行。
"""
from __future__ import annotations

import argparse
import glob
import json
import os
import re
import subprocess
import sys

CREDENTIAL_KEY_RE = re.compile(r"(?:^|_)(?:PASSWORD|SECRET|API_KEY|TOKEN)$")


def credential_keys(mapping) -> list[str]:
    """筛出**凭据类**键名（以 _PASSWORD / _SECRET / _API_KEY / _TOKEN 结尾）。

    DR-83 的判据只该作用在这些键上：`NEO4J_URI`、`MODEL` 之类标识符出现在历史里不构成泄露，
    把它们计入会让"轮换成功后应为无"永远达不到，读数因此被忽略——那比没有判据更糟。
    """
    return sorted(k for k in mapping if CREDENTIAL_KEY_RE.search(k))


def keys_equal_to_history(current: dict, history: dict) -> list[str]:
    """返回「当前值曾在 git 历史里出现过」的键名（DR-83 的机械判据，只报键名绝不报值）。

    为什么要有这一行：F-02 长期写"git 历史擦除 + 密钥轮换已完成"，而实测含 `.env` 的提交仍在
    `origin/main` 祖先链上、其中 `NEO4J_PASSWORD` **就是现在在用的值**。"已轮换"若没有判据，
    就永远是一句不可证伪的话——本函数把它变成可复跑读数：轮换成功后该行应变为「无」。
    """
    hits = []
    for key in sorted(current):
        v = (current[key] or "").strip()
        if not v:
            continue  # 空值/纯空白不参与：历史里的空键不构成复用
        if any(v == (old or "").strip() for old in history.get(key, [])):
            hits.append(key)
    return hits


ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
BACK = os.path.join(ROOT, "backend")
FRONT = os.path.join(ROOT, "frontend")


def walk_files(path: str, pred=None) -> list[str]:
    out = []
    for d, _, fs in os.walk(path):
        for f in fs:
            if pred is None or pred(f):
                out.append(os.path.join(d, f))
    return out


def read(path: str) -> str:
    with open(path, encoding="utf-8", errors="replace") as f:
        return f.read()


def read_source(path: str, label: str) -> str:
    """读「结构统计的唯一源文件」，文件不存在时给出可读诊断而不是 FileNotFoundError。

    为什么要有这一条：2026-11-04 前端从 `src/v2` 迁到 `src/ui` 后，本脚本仍硬编码
    `src/router/index.ts`，于是每次跑都抛裸 FileNotFoundError——读者只会看到栈，
    看不出「是源文件搬家了」还是「计数口径坏了」。结构源一旦迁移，这里必须**显式失败并点名**，
    不允许静默返回 0（静默 0 会让手册数字无声变假）。
    """
    if not os.path.exists(path):
        try:
            rel = os.path.relpath(path, ROOT).replace("\\", "/")
        except ValueError:
            # Windows：源路径与仓库不在同一盘符时 relpath 无法相对化（CI 的 windows runner 上
            # pytest tmp_path 在 C:、仓库在 D:）。退回绝对路径，让原始诊断照常给出，
            # 而不是被「格式化报错路径」这一步的 ValueError 顶掉。
            rel = str(path).replace("\\", "/")
        raise SystemExit(
            f"[audit-stats] 统计源缺失：{label}\n"
            f"  期望路径：{rel}\n"
            f"  处理方式：若该文件确已迁移，请更新本脚本 audit() 中的源路径后重跑；\n"
            f"            不要用 0 或空结果代替（那会让手册读数静默失真）。"
        )
    return read(path)


# 前端路由源：当前唯一入口是 `src/app/router.ts`（`src/router/index.ts` 与 `src/ui/router.ts` 为历史候选）。
# 保留候选列表只为让「又搬了一次家」时仍能报出可读诊断，而不是猜一个路径。
FRONT_ROUTE_SOURCES = ["src/app/router.ts", "src/router/index.ts", "src/ui/router.ts"]


def strip_comment_lines(text: str) -> str:
    """按行剔注释：整行注释丢弃；注释收尾符 `*/` 后若还挂着代码（`*/  @PostMapping(...)`），
    保留该代码段——否则行上的注解会被静默漏计。本函数是全部注解计数的唯一口径入口。"""
    kept = []
    for line in text.splitlines():
        s = line.strip()
        if not s.startswith(("//", "/*", "*")):
            kept.append(line)
            continue
        if s.startswith("//"):
            continue
        tail = s.split("*/", 1)[1] if "*/" in s else ""
        if tail.strip():
            kept.append(tail.strip())
    return "\n".join(kept)


def create_table_names(text: str) -> set:
    """行首 CREATE TABLE 的表名集合；跳过 -- 注释行，避免脚注里的「CREATE TABLE」被误计。"""
    names = set()
    for line in text.splitlines():
        if line.lstrip().startswith("--"):
            continue
        m = re.match(r"\s*CREATE TABLE\s+(?:IF NOT EXISTS\s+)?`?(\w+)`?", line, re.I)
        if m:
            names.add(m.group(1).lower())
    return names


def count_annotations(base: str, ann: str) -> int:
    total = 0
    for p in walk_files(base, lambda f: f.endswith(".java")):
        total += len(re.findall(re.escape(ann), strip_comment_lines(read(p))))
    return total


def count_annotations_in_files(paths: list[str], ann: str) -> int:
    """按显式文件集计注解：B4 迁移后 Controller 不再集中在一个目录。"""
    total = 0
    for p in paths:
        total += len(re.findall(re.escape(ann), strip_comment_lines(read(p))))
    return total


# ---------------- 文档事实块：数字只写一处 ----------------
# 目的：结构计数、迁移清单、默认运行布局这些「代码一变就会失真」的事实，不由人抄进文档，
# 而由本脚本生成唯一一处；其余文档只写引用。手改生成块会被 tools/tests/test_doc_facts.py 拦下。
DOC_BLOCK_BEGIN = "<!-- audit:facts:begin -->"
DOC_BLOCK_END = "<!-- audit:facts:end -->"
FACTS_DOC = os.path.join("docs", "项目手册.md")

# 口径需对齐的开关：application.yaml 的 `${KEY:缺省}` 与 .env.example 的显式值。
# 二者的差异**不一定错**（安全兜底 vs 开发模板），但必须显式登记，不允许无声漂移。
SWITCH_KEYS = [
    "KG_ENABLED", "RAG_ENABLED", "RAG_PROVIDER", "DG_RAG_ENABLED",
    "FT_ENABLED", "MINIO_ENABLED", "FILE_SCAN_ENABLED",
    "CSRF_ENABLED", "DEMO_ACCOUNTS_ENABLED",
]


def parse_start_all_ports(root: str) -> dict:
    """从启动器源码解析端口表，避免本脚本再维护一份端口清单（两套必然分叉）。"""
    text = read(os.path.join(root, "tools", "ops", "start-all.py"))
    m = re.search(r"(?m)^PORTS\s*=\s*\{([^}]*)\}", text)
    if not m:
        raise SystemExit(
            "[audit-stats] 未能从 tools/ops/start-all.py 解析 PORTS。\n"
            "  处理方式：启动器端口定义已改写法时，更新本函数；不要在本脚本里另写一份端口表。"
        )
    return {k: int(v) for k, v in re.findall(r'"(\w+)"\s*:\s*(\d+)', m.group(1))}


def parse_env_values(path: str) -> dict:
    """`.env.example` 的未注释键值（只读值用于口径比对，凭据门禁仍走 env_strength）。"""
    if not os.path.exists(path):
        return {}
    out = {}
    for m in re.finditer(r"(?m)^([A-Z0-9_]+)=(.*)$", read(path)):
        out.setdefault(m.group(1), m.group(2).strip())
    return out


def parse_yaml_defaults(path: str) -> dict:
    """`${KEY:default}` 中的缺省值；同一键出现多个不同缺省时用 `|` 拼接暴露内部冲突。"""
    out: dict = {}
    for m in re.finditer(r"\$\{([A-Z0-9_]+):([^}]*)\}", read(path)):
        out.setdefault(m.group(1), set()).add(m.group(2).strip())
    return {k: "|".join(sorted(v)) for k, v in out.items()}


def config_divergences(root: str) -> dict:
    yaml_defaults = parse_yaml_defaults(os.path.join(root, "backend/src/main/resources/application.yaml"))
    env = parse_env_values(os.path.join(root, ".env.example"))
    out = {}
    for key in SWITCH_KEYS:
        y, e = yaml_defaults.get(key), env.get(key)
        if y is None or e is None:
            continue
        if y != e:
            out[key] = {"yaml": y, "example": e}
    return out


def migration_versions(mig_files: list) -> list:
    out = []
    for p in mig_files:
        m = re.match(r"V(\d+)__", os.path.basename(p))
        if m:
            out.append(int(m.group(1)))
    return sorted(out)


def migration_gaps(versions: list) -> list:
    if not versions:
        return []
    seen = set(versions)
    return [v for v in range(1, max(versions) + 1) if v not in seen]


def effective_tables(mig_files: list) -> tuple:
    """按版本顺序执行 CREATE/DROP，得到迁移链终态表集合与退役表集合。

    不能直接数 `CREATE TABLE`：V29 已 `DROP TABLE classrooms`，而 V1 的
    `DROP TABLE IF EXISTS` 是幂等重建前置语句（此时集合为空，不会误记为退役）。
    """
    ordered = sorted(mig_files, key=lambda p: int(re.match(r"V(\d+)__", os.path.basename(p)).group(1)))
    live, retired = set(), set()
    for p in ordered:
        for line in read(p).splitlines():
            s = line.strip()
            if s.startswith("--"):
                continue
            mc = re.match(r"CREATE TABLE\s+(?:IF NOT EXISTS\s+)?`?(\w+)`?", s, re.I)
            if mc:
                name = mc.group(1).lower()
                live.add(name)
                retired.discard(name)
                continue
            md = re.match(r"DROP TABLE\s+(?:IF EXISTS\s+)?`?(\w+)`?", s, re.I)
            if md and md.group(1).lower() in live:
                name = md.group(1).lower()
                live.discard(name)
                retired.add(name)
    return live, retired


def render_facts_block(d: dict) -> str:
    lines = [
        DOC_BLOCK_BEGIN,
        "<!-- 本块由 `python tools/ci/audit-stats.py --write-docs` 生成，禁止手改；"
        "手改会被 `pytest tools/tests/test_doc_facts.py` 拦下。 -->",
        "| 项 | 当前值 |",
        "| --- | --- |",
        f"| 后端 main Java | **{d['backend_main_java']}** |",
        f"| 后端 test Java | **{d['backend_test_java']}** |",
        f"| Controller 文件 | **{d['controller_files']}** |",
        f"| 方法级 HTTP 映射 | **{d['http_ops_total']}**（GET {d['http_get']} / POST {d['http_post']} "
        f"/ PUT {d['http_put']} / DELETE {d['http_delete']} / PATCH {d['http_patch']}） |",
        f"| 数据表（迁移链静态：创建−退役） | **{d['tables_effective']}**"
        f"（退役：{d['tables_retired_by_migrations']}） |",
        f"| Flyway 结构迁移 / 演示种子 | **{d['flyway_migrations']} / {d['flyway_demo_seeds']}**"
        f"（最高 {d['migration_latest_version']}；空洞 {d['migration_version_gaps']}） |",
        f"| 前端 `.vue` / `.test.ts` | **{d['frontend_vue']} / {d['frontend_test_ts']}** |",
        f"| Playwright spec | **{d['frontend_e2e_specs']}** |",
        f"| docs Markdown | **{d['docs_markdown']}** |",
        f"| 默认运行布局 | EngineHub **:{d['runtime_default_port']}** 单口"
        f"（三能力 kg / retrieval（corpus+docgraph）/ fine-tune；全量端口 {d['runtime_ports']}） |",
        DOC_BLOCK_END,
    ]
    return "\n".join(lines)


def replace_facts_block(text: str, block: str):
    """返回替换后的全文；找不到成对标记时返回 None（绝不猜位置插入）。"""
    b, e = text.find(DOC_BLOCK_BEGIN), text.find(DOC_BLOCK_END)
    if b < 0 or e < 0 or e < b:
        return None
    return text[:b] + block + text[e + len(DOC_BLOCK_END):]


def audit() -> dict:
    d: dict = {}

    # ---------------- 后端结构 ----------------
    d["backend_main_java"] = len(walk_files(os.path.join(BACK, "src/main/java"), lambda f: f.endswith(".java")))
    d["backend_test_java"] = len(walk_files(os.path.join(BACK, "src/test/java"), lambda f: f.endswith(".java")))
    d["controller_files"] = len(walk_files(os.path.join(BACK, "src/main/java/com/aicourse"), lambda f: f.endswith("Controller.java")))
    java_root = os.path.join(BACK, "src/main/java/com/aicourse")
    # B4 后领域服务/组件/实现分散在各域 domain/，Mapper 在 infrastructure/，实体在 model/。
    # 计数只认语义后缀与 @TableName，不再锚定已删除的 service/mapper/entity 顶层目录。
    service_files = walk_files(java_root, lambda f: f.endswith("Service.java"))
    d["service_top_java"] = len([p for p in service_files if "interface " in read(p)])
    component_files = walk_files(java_root, lambda f: f.endswith("Component.java"))
    d["service_component_java"] = len(component_files)
    d["service_component_domains"] = len({
        os.path.relpath(p, java_root).split(os.sep)[0] for p in component_files
    })
    d["service_impl_java"] = len(walk_files(java_root, lambda f: f.endswith("ServiceImpl.java")))
    d["mapper_java"] = len(walk_files(java_root, lambda f: f.endswith("Mapper.java")))
    ent_files = [p for p in walk_files(java_root, lambda f: f.endswith(".java"))
                 if "@TableName" in read(p)]
    d["entity_java"] = len(ent_files)
    d["entity_java_excl_enum"] = len([p for p in ent_files
                                      if not re.search(r"\b(enum|interface)\b", read(p))])
    d["dto_star_dto_java"] = len(walk_files(java_root, lambda f: f.endswith("DTO.java")))
    d["vo_star_vo_java"] = len(walk_files(java_root, lambda f: f.endswith("VO.java")))

    # ---------------- 数据表（严格 CREATE TABLE 行计数） ----------------
    index_sql = read(os.path.join(BACK, "src/main/resources/index.sql"))
    v1_sql = read(os.path.join(BACK, "src/main/resources/db/migration/V1__init_schema.sql"))
    d["tables_index_sql"] = len(re.findall(r"(?im)^\s*CREATE TABLE", index_sql))
    d["tables_v1_sql"] = len(re.findall(r"(?im)^\s*CREATE TABLE", v1_sql))
    # 迁移脚本按目录分层（DR-18①：db/migration 进生产，db/seed-demo 演示种子生产排除）
    mig_files = walk_files(os.path.join(BACK, "src/main/resources/db/migration"), lambda f: f.endswith(".sql"))
    d["flyway_migrations"] = len(mig_files)
    d["flyway_demo_seeds"] = len(walk_files(os.path.join(BACK, "src/main/resources/db/seed-demo"), lambda f: f.endswith(".sql")))
    # 全迁移去重表名：V8+ 新表不在 index.sql/V1 内，仅比 index.sql↔V1 会把「48」当成当前库表数
    mig_tables = set()
    for p in mig_files:
        mig_tables |= create_table_names(read(p))
    d["tables_migrations_distinct"] = len(mig_tables)
    index_lag = sorted(mig_tables - create_table_names(index_sql))
    d["tables_index_sql_lag"] = len(index_lag)
    d["tables_index_sql_missing_list"] = ",".join(index_lag) or "-"

    # 迁移链终态与版本连续性：缺号必须能被看见（当前 V5/V6 为历史删除、V7/V22 从未启用）
    versions = migration_versions(mig_files)
    d["migration_latest_version"] = f"V{max(versions)}" if versions else "-"
    d["migration_version_gaps"] = ",".join(f"V{v}" for v in migration_gaps(versions)) or "无"
    live_tables, retired_tables = effective_tables(mig_files)
    d["tables_effective"] = len(live_tables)
    d["tables_retired_by_migrations"] = ",".join(sorted(retired_tables)) or "无"

    # ---------------- 注解计数 ----------------
    base = os.path.join(BACK, "src/main/java")
    d["op_operation"] = count_annotations(base, "@Operation")
    d["op_valid"] = count_annotations(base, "@Valid")
    d["op_transactional"] = count_annotations(base, "@Transactional")
    d["op_preauthorize"] = count_annotations(base, "@PreAuthorize")
    d["op_tag"] = count_annotations(base, "@Tag")
    d["op_exception_handler"] = count_annotations(base, "@ExceptionHandler")
    d["op_deprecated"] = count_annotations(base, "@Deprecated")

    # ---------------- 方法级 HTTP 操作计数 ----------------
    # 口径：全包 `*Controller.java`（B4 后 Controller 按域分散在 <domain>/api，不能再锚 controller/ 目录），
    # 经 strip_comment_lines（唯一剔注释入口，含「`*/` 后挂代码」修正——468→469 的漏计正来自此）。
    # 这是手册 §15 / B.1「方法级 HTTP 操作」唯一权威来源，不得再用行首锚定的手 grep 复算。
    java_base = os.path.join(base, "com/aicourse")
    controller_src = walk_files(java_base, lambda f: f.endswith("Controller.java"))
    verbs = {"GET": "@GetMapping", "POST": "@PostMapping", "PUT": "@PutMapping",
             "DELETE": "@DeleteMapping", "PATCH": "@PatchMapping"}
    counts = {v: count_annotations_in_files(controller_src, a) for v, a in verbs.items()}
    for verb, n in counts.items():
        d["http_" + verb.lower()] = n
    d["http_ops_total"] = sum(counts.values())
    d["http_class_level_mapping"] = count_annotations_in_files(controller_src, "@RequestMapping")

    # ---------------- 前端结构 ----------------
    d["frontend_vue"] = len(walk_files(os.path.join(FRONT, "src"), lambda f: f.endswith(".vue")))
    d["frontend_test_ts"] = len(walk_files(os.path.join(FRONT, "src"), lambda f: f.endswith(".test.ts")))
    d["frontend_test_js"] = len(walk_files(os.path.join(FRONT, "src"), lambda f: f.endswith(".test.js")))
    api_files = [
        *glob.glob(os.path.join(FRONT, "src/shared/api/*.ts")),
        *glob.glob(os.path.join(FRONT, "src/features/*/api/*.ts")),
    ]
    d["frontend_api_modules"] = len(
        [f for f in api_files if not f.endswith(".test.ts") and "__tests__" not in f]
    )
    # 路由条数：口径仍是「`path:` 后接引号的字面量」，与手册「前端路由 path: 条数」一一对应；
    # TS 类型签名 `path: string,` 因冒号后不是引号而天然不计入。
    route_src = next(
        (os.path.join(FRONT, p) for p in FRONT_ROUTE_SOURCES if os.path.exists(os.path.join(FRONT, p))),
        os.path.join(FRONT, FRONT_ROUTE_SOURCES[0]),
    )
    d["frontend_routes"] = len(re.findall(r"\bpath:\s*['\"`]", read_source(route_src, "前端路由表")))
    d["frontend_route_source"] = os.path.relpath(route_src, ROOT).replace("\\", "/")
    d["frontend_e2e_specs"] = len(glob.glob(os.path.join(FRONT, "e2e/**/*.spec.ts"), recursive=True))

    # ---------------- 文档与运行拓扑（生成块的事实来源） ----------------
    d["docs_markdown"] = len(walk_files(os.path.join(ROOT, "docs"), lambda f: f.endswith(".md")))
    ports = parse_start_all_ports(ROOT)
    d["runtime_ports"] = ",".join(f"{k}:{v}" for k, v in ports.items())
    d["runtime_default_port"] = ports.get("hub", "-")

    # ---------------- 开关口径分歧（yaml 缺省 vs .env.example） ----------------
    diverged = config_divergences(ROOT)
    d["env_config_divergence_keys"] = ",".join(sorted(diverged)) or "无"
    d["env_config_divergences"] = ",".join(
        f"{k}(yaml={v['yaml']}/example={v['example']})" for k, v in sorted(diverged.items())
    ) or "无"

    # ---------------- CI / 监控 ----------------
    d["ci_workflow_files"] = len(glob.glob(os.path.join(ROOT, ".github/workflows/*.yml")))
    ci_path = os.path.join(ROOT, ".github/workflows/ci.yml")
    ci = read(ci_path) if os.path.exists(ci_path) else ""
    # 作业键口径：jobs: 之后的顶层缩进 2 空格的键
    jobs_block = ci.split("\njobs:", 1)[1] if "\njobs:" in ci else ""
    d["ci_jobs"] = len(re.findall(r"(?m)^  ([A-Za-z][\w-]*):\s*$", jobs_block))

    alerts = read(os.path.join(ROOT, "deploy/monitoring/prometheus/alert_rules.yml"))
    d["alert_groups"] = len(re.findall(r"(?m)^\s*-\s*name:", alerts))
    d["alert_rules"] = len(re.findall(r"(?m)^\s*-\s*alert:", alerts))

    # Grafana 面板（含 row 内嵌 panels）
    dash = os.path.join(ROOT, "deploy/monitoring/grafana/provisioning/dashboards/aicourse-backend.json")
    if os.path.exists(dash):
        g = json.loads(read(dash))
        total = 0
        rows = 0
        for p in g.get("panels", []):
            if p.get("type") == "row":
                rows += 1
                total += len(p.get("panels", []))
            else:
                total += 1
        d["grafana_panels"] = total
        d["grafana_rows"] = rows

    # ---------------- 类型门禁基线 ----------------
    base_file = os.path.join(FRONT, "scripts/typecheck-baseline.json")
    if os.path.exists(base_file):
        bl = json.loads(read(base_file))
        d["typecheck_baseline_errors"] = bl.get("errors")
        d["typecheck_baseline_files"] = bl.get("files")

    # ---------------- 环境变量键位核对（只取键名，绝不读值） ----------------
    # 口径：未注释的 `KEY=` 行，按键名去重；缺失 = example 有而本机 .env 没有。
    # 手册 §24.1 的「N 个键」与 §29 的 .env 补齐项都以本行为准，不再用 ad-hoc grep 计数。
    def env_keys(name: str) -> set:
        p = os.path.join(ROOT, name)
        if not os.path.exists(p):
            return set()
        return {m.group(1) for m in re.finditer(r"(?m)^([A-Z0-9_]+)=", read(p))}

    example_keys = env_keys(".env.example")
    local_keys = env_keys(".env")
    d["env_example_keys"] = len(example_keys)
    d["env_local_keys"] = len(local_keys)
    d["env_local_missing_count"] = len(example_keys - local_keys)
    d["env_local_missing_keys"] = ",".join(sorted(example_keys - local_keys)) or "无"
    d["env_local_extra_keys"] = ",".join(sorted(local_keys - example_keys)) or "无"
    d["env_local_key_names"] = ",".join(sorted(local_keys)) or "无"

    # ---------------- .env 口令强度自检（手册 §29 项 1/2/5/9 的机器判据） -------------
    # 刻意**只输出派生判定**（长度、是否等于已知占位串、留空/未设），绝不在 stdout 或返回值里
    # 出现值本身或其任何前缀——密钥不落终端是本项目既有纪律（start-all.py 的 backend_env 同源）。
    # 长度/格式判据**一律取自仓库既有文档或代码**，本文件不自创标准；无据可引的键只判「非空 + 非占位串」：
    #   MYSQL_ROOT_PASSWORD  ≥16        ← .env.example:23「要求：至少 16 位」
    #   JWT_SECRET            ≥32 字节  ← JwtUtils 的 Keys.hmacShaKeyFor 下限（不足则 jjwt 拒启）
    #   APP_ADMIN_INITIAL_PASSWORD 8–32 ← PasswordPolicy.java（由 AdminSeedPasswordInitializer 启动期强制）；
    #                                     四类字符那半条由 generate-secrets.py 保证，本行不重复判
    #   GRAFANA/APP_ACTUATOR_BASIC/NEO4J/REDIS/DEEPSEEK 无文档化长度下限 → 仅判非空非占位；
    #                                     留空在本项目**是有语义的**（fail-closed / 跳过注入 / 回落内存图），
    #                                     故"留空"只标 EMPTY 不算 FAIL，由 §29 逐项决定何时必须填。
    STRENGTH_RULES = [
        ("MYSQL_ROOT_PASSWORD", 16, None, False),
        ("JWT_SECRET", 32, None, True),
        ("APP_ADMIN_INITIAL_PASSWORD", 8, 32, False),
        ("GRAFANA_ADMIN_PASSWORD", None, None, False),
        ("APP_ACTUATOR_BASIC_PASSWORD", None, None, False),
        ("NEO4J_PASSWORD", None, None, False),
        ("REDIS_PASSWORD", None, None, False),
        ("DEEPSEEK_API_KEY", None, None, False),
    ]
    # 占位/历史值形态（原提取自 .gitleaks.toml allowlist；该文件 2026-12-04 删除后内联，判据不变）
    PLACEHOLDER_PATTERNS = [
        "ci-test-password-8f3k",
        "ci-build-only-password-9f2k1m8x",
        "ci-build-only-redis-7q4w2e9r",
        "ci-build-only-jwt-secret-0123456789abcdef0123456789abcdef",
        "ci-e2e-jwt-secret-0123456789abcdef0123456789abcdef",
        "ci-test-neo4j-8f3k",
        "eval-nightly-pw-7c2k",
        "eval-nightly-jwt-secret-0123456789abcdef0123456789abcdef",
        "REDACTED",
        r"oZQ-[A-Za-z0-9_-]{40,}",
        "your_strong_mysql_password",
        "your_jwt_secret_key_change_me_at_least_32_chars",
        "your_strong_redis_password",
        "your_strong_monitor_password",
        "your_strong_grafana_password",
        "sk-your-deepseek-api-key",
        "your-smtp-auth-code",
        r"your-email@qq\.com",
        r"your-domain\.example\.com",
        "CHANGE_ME_SET_A_STRONG_ADMIN_PASSWORD",
        "ChangeMe_Admin_pw1!",
        "your_strong_admin_password_ChangeMe1!",
        r"09d25e094faa6ca255[0-9a-f]{8,}",
        r"NEO4J_AUTH=neo4j/1234",
    ]
    placeholders = [re.compile(p) for p in PLACEHOLDER_PATTERNS]

    def local_value_map(name: str) -> dict:
        p = os.path.join(ROOT, name)
        if not os.path.exists(p):
            return {}
        out = {}
        for m in re.finditer(r"(?m)^([A-Z0-9_]+)=(.*)$", read(p)):
            out.setdefault(m.group(1), m.group(2))
        return out

    vals = local_value_map(".env")
    verdicts = []
    for key, minlen, maxlen, by_bytes in STRENGTH_RULES:
        if key not in vals:
            verdicts.append(f"{key}=未设键(FAIL)")
            continue
        v = vals[key].strip()
        if not v:
            verdicts.append(f"{key}=EMPTY")
            continue
        if any(px.search(v) for px in placeholders):
            verdicts.append(f"{key}=占位串(FAIL)")
            continue
        size = len(v.encode("utf-8")) if by_bytes else len(v)
        if minlen is not None and size < minlen:
            verdicts.append(f"{key}=短于{minlen}(FAIL,{size})")
        elif maxlen is not None and size > maxlen:
            verdicts.append(f"{key}=长于{maxlen}(FAIL,{size})")
        else:
            verdicts.append(f"{key}=OK({size})")
    d["env_strength"] = " ".join(verdicts)
    d["env_strength_fail_count"] = sum(1 for x in verdicts if "FAIL" in x)

    # ---------------- 现用密钥是否仍等于 git 历史里出现过的值（DR-83） ----------------
    # 只比对、只输出键名。判据源是 `git log --all -- .env` 的每个历史版本，
    # 因此"把文件移出版本库"不会被误判成"历史已清"（172ae55 正是这种半治理）。
    def history_values(name: str) -> dict:
        out: dict = {}
        try:
            listing = subprocess.run(["git", "log", "--all", "--format=%H", "--", name],
                                     cwd=ROOT, capture_output=True, text=True,
                                     encoding="utf-8", errors="replace")
        except OSError:
            return out
        if listing.returncode != 0:
            return out
        for sha in listing.stdout.split():
            shown = subprocess.run(["git", "show", f"{sha}:{name}"], cwd=ROOT,
                                   capture_output=True, text=True,
                                   encoding="utf-8", errors="replace")
            if shown.returncode != 0:
                continue  # 该提交里没有此文件（新增前/删除后）
            for m in re.finditer(r"(?m)^([A-Z0-9_]+)=(.*)$", shown.stdout):
                out.setdefault(m.group(1), []).append(m.group(2))
        return out

    cred_vals = {k: vals[k] for k in credential_keys(vals)}
    reused = keys_equal_to_history(cred_vals, history_values(".env"))
    d["env_reused_from_history"] = ",".join(reused) or "无"
    d["env_reused_from_history_count"] = len(reused)

    # example 键的「消费者存在性」：DR-63 的推广——键被列出不等于会被读取。
    # 口径：在代码/配置类文件（排除 md、模板自身、归档与构建产物）的
    # **非注释行**里找键名；零命中即该键无任何消费者（填了也无效）。
    CONSUMER_EXTS = {".yml", ".yaml", ".java", ".py", ".ts", ".js", ".cjs", ".mjs",
                     ".sh", ".bat", ".hcl", ".sql", ".properties", ".toml", ".conf"}
    CONSUMER_SKIP = {".git", "node_modules", "target", "dist", "venv", ".venv",
                     "__pycache__", "data", ".workbuddy", "archive", "docs", "外部资料"}
    COMMENT_PREFIX = ("#", "//", "*", "rem ", "::", "--", "/*")

    def consumers(key: str) -> int:
        pat = re.compile(r"\b" + key + r"\b")
        return sum(1 for _, line in CONSUMER_LINES if pat.search(line))

    def collect_consumer_lines():
        """一次遍历收齐所有消费者候选文件的非注释行，避免逐键全仓扫描。"""
        out = []
        for dirpath, dirnames, filenames in os.walk(ROOT):
            dirnames[:] = [x for x in dirnames
                           if x not in CONSUMER_SKIP and not x.startswith(".")]
            for fn in filenames:
                if os.path.splitext(fn)[1] not in CONSUMER_EXTS:
                    continue
                if fn in (".env", ".env.example"):
                    continue
                p = os.path.join(dirpath, fn)
                try:
                    text = read(p)
                except (OSError, UnicodeDecodeError):
                    continue
                for line in text.splitlines():
                    s = line.strip()
                    if s and not s.startswith(COMMENT_PREFIX):
                        out.append((p, line))
        return out

    CONSUMER_LINES = collect_consumer_lines()
    dead = sorted(k for k in example_keys if consumers(k) == 0)
    d["env_example_dead_keys"] = ",".join(dead) or "无"
    d["env_example_dead_count"] = len(dead)

    # ---------------- SpotBugs 门禁状态 ----------------
    pom = read(os.path.join(BACK, "pom.xml"))
    m = re.search(r"<failOnError>(true|false)</failOnError>", pom)
    d["spotbugs_fail_on_error"] = m.group(1) if m else "未配置"

    return d


LABELS = {
    "backend_main_java": "后端 main .java（文件计数）",
    "backend_test_java": "后端 test .java（文件计数）",
    "controller_files": "`*Controller.java`（全包）",
    "service_top_java": "领域服务接口 `*Service.java`（全包）",
    "service_component_java": "领域组件 `*Component.java`（全包）",
    "service_component_domains": "含领域组件的域数",
    "service_impl_java": "领域服务实现 `*ServiceImpl.java`（全包）",
    "mapper_java": "`*Mapper.java`（全包）",
    "entity_java": "`@TableName` 实体（全包，文件计数）",
    "entity_java_excl_enum": "entity/ 实体类（排除 enum/interface）",
    "dto_star_dto_java": "dto/ *DTO.java",
    "vo_star_vo_java": "vo/ *VO.java",
    "tables_index_sql": "数据表（index.sql 严格 CREATE TABLE）",
    "tables_v1_sql": "数据表（V1 迁移严格 CREATE TABLE）",
    "tables_migrations_distinct": "数据表（全迁移 CREATE TABLE 去重＝当前库表数）",
    "tables_index_sql_lag": "index.sql 落后迁移的表数",
    "tables_index_sql_missing_list": "index.sql 缺失表名",
    "flyway_migrations": "Flyway 结构迁移脚本数（db/migration，进生产）",
    "flyway_demo_seeds": "Flyway 演示种子脚本数（db/seed-demo，生产排除）",
    "op_operation": "@Operation（源码计数，排除注释行）",
    "op_valid": "@Valid（源码计数，排除注释行）",
    "op_transactional": "@Transactional（源码计数，排除注释行）",
    "op_preauthorize": "@PreAuthorize（源码计数，排除注释行）",
    "op_tag": "@Tag（源码计数，排除注释行）",
    "op_exception_handler": "@ExceptionHandler（源码计数，排除注释行）",
    "op_deprecated": "@Deprecated（源码计数，排除注释行）",
    "http_get": "方法级 HTTP 操作：GET（@GetMapping，全包 Controller）",
    "http_post": "方法级 HTTP 操作：POST（@PostMapping，全包 Controller）",
    "http_put": "方法级 HTTP 操作：PUT（@PutMapping，全包 Controller）",
    "http_delete": "方法级 HTTP 操作：DELETE（@DeleteMapping，全包 Controller）",
    "http_patch": "方法级 HTTP 操作：PATCH（@PatchMapping，全包 Controller）",
    "http_ops_total": "**方法级 HTTP 操作合计**（手册 §15 / B.1 权威来源）",
    "http_class_level_mapping": "类级 @RequestMapping（全包 Controller 内出现次数）",
    "frontend_vue": "前端 .vue（文件计数）",
    "frontend_test_ts": "前端 .test.ts",
    "frontend_test_js": "前端 .test.js（应为 0）",
    "frontend_api_modules": "前端 api/ 模块 .ts（含 test 则口径不同）",
    "frontend_routes": "前端路由 path: 条数",
    "frontend_route_source": "前端路由统计源（相对仓库根）",
    "frontend_e2e_specs": "Playwright e2e spec 文件数",
    "docs_markdown": "docs/ Markdown 文件数",
    "runtime_ports": "启动器端口表（源：tools/ops/start-all.py PORTS）",
    "runtime_default_port": "默认运行布局端口（hub 单口）",
    "migration_latest_version": "最高迁移版本号",
    "migration_version_gaps": "迁移版本空洞（缺号 ≠ 丢失，须登记原因）",
    "tables_effective": "迁移链终态表数（创建−退役，静态口径）",
    "tables_retired_by_migrations": "迁移链中已退役的表",
    "env_config_divergence_keys": "yaml 缺省与 .env.example 不一致的开关键",
    "env_config_divergences": "开关口径分歧明细（须在 test_doc_facts.py 登记）",
    "ci_workflow_files": "GitHub Actions 工作流文件数（2026-12-03 起应为 0）",
    "ci_jobs": "ci.yml 作业数（工作流已移除则为 0）",
    "alert_groups": "告警规则组数",
    "alert_rules": "告警规则条数",
    "grafana_panels": "Grafana 面板数",
    "grafana_rows": "Grafana row 分组数",
    "typecheck_baseline_errors": "类型门禁基线错误数",
    "typecheck_baseline_files": "类型门禁基线文件数",
    "env_example_keys": ".env.example 生效键数（未注释、去重）",
    "env_local_keys": "本机 .env 键数（仅计数，不读值）",
    "env_local_missing_count": "本机 .env 相对 example 缺失键数",
    "env_local_missing_keys": "本机 .env 缺失的键名",
    "env_local_extra_keys": "本机 .env 独有（example 无）的键名",
    "env_local_key_names": "本机 .env 已有键名（仅键名，用于补齐时判重）",
    "env_example_dead_count": "example 中无任何代码消费者的键数",
    "env_example_dead_keys": "example 中无任何代码消费者的键名",
    "env_strength": "本机 .env 口令强度判定（只出派生结论，不含值）",
    "env_strength_fail_count": "本机 .env 强度不合格项数（占位串或短于下限）",
    "env_reused_from_history": "仍等于 git 历史值的 .env **凭据类**键名（DR-83；轮换成功后应为「无」）",
    "env_reused_from_history_count": "仍等于 git 历史值的 .env 凭据类键数（判据源：git log --all -- .env 各历史版本）",
    "spotbugs_fail_on_error": "SpotBugs failOnError",
}


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", action="store_true", help="输出 JSON")
    ap.add_argument("--write-docs", action="store_true",
                    help="把事实块写回 docs/项目手册.md（唯一可写入口）")
    ap.add_argument("--check-docs", action="store_true",
                    help="校验文档事实块是否过期；过期返回 1")
    args = ap.parse_args()

    d = audit()

    if args.write_docs or args.check_docs:
        path = os.path.join(ROOT, FACTS_DOC)
        text = read(path)
        block = render_facts_block(d)
        updated = replace_facts_block(text, block)
        if updated is None:
            print(f"[audit-stats] {FACTS_DOC} 缺少成对标记：{DOC_BLOCK_BEGIN} / {DOC_BLOCK_END}")
            return 1
        if args.write_docs:
            if updated == text:
                print(f"[audit-stats] 事实块已是最新：{FACTS_DOC}")
            else:
                with open(path, "w", encoding="utf-8", newline="\n") as f:
                    f.write(updated)
                print(f"[audit-stats] 事实块已更新：{FACTS_DOC}")
            return 0
        if updated != text:
            print(f"[audit-stats] 事实块过期：{FACTS_DOC}")
            print("  处理方式：python tools/ci/audit-stats.py --write-docs")
            return 1
        print(f"[audit-stats] 事实块与读数一致：{FACTS_DOC}")
        return 0

    if args.json:
        print(json.dumps(d, ensure_ascii=False, indent=2))
        return 0

    width = max(len(LABELS.get(k, k)) for k in d)
    print("=" * (width + 12))
    print("附录 B 统计口径审计（实测）")
    print("=" * (width + 12))
    for k in LABELS:
        if k in d:
            print("%-*s  %s" % (width, LABELS[k], d[k]))
    for k in d:
        if k not in LABELS:
            print("%-*s  %s" % (width, k, d[k]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
