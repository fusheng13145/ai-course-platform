"""引擎在册状态与完整启动就绪判定。

单独成模块是为了让唯一启动器只保留编排流程；这里的规则同时被启动器与
专项守卫测试复用，不允许在别处复制第二份。
"""

SERVICE_ORDER = ("ollama", "minio", "neo4j", "hub", "api", "web")


def engine_flags(eng, in_use, ports: dict) -> dict:
    """起后端那一刻现探引擎在册状态。

    绝不能复用启动器开场时的快照：冷启动时引擎必然还在起来，照旧快照注入
    `KG_ENABLED`/`RAG_ENABLED` 就等于把“要重启后端才切 mode=ENGINE”固化进
    一键脚本。legacy 退役后只有 hub 一个口：四能力先读 `/health` 的 services[]，
    再对 KG 做一次真实功能探针；模块可加载但图谱查询失败时必须置 False。
    """
    hub_up = bool(in_use(ports["hub"]))
    capability_ready = {}
    if hub_up:
        body = eng.http_json(eng.probe_url("hub"))
        if isinstance(body, dict):
            for item in body.get("services") or []:
                capability_ready[item.get("capability")] = bool(item.get("ready"))
    kg_ready = hub_up and capability_ready.get("kg", False)
    if kg_ready:
        kg_ready = eng.graph_healthy(eng.probe("kg"))
    return {
        "kg": kg_ready,
        "deepgraph": hub_up and capability_ready.get("deepgraph", False),
        "rag": hub_up and capability_ready.get("rag", False),
        "hub": hub_up,
    }


def startup_required_services(want: dict) -> list:
    """本次配置真正需要就绪的服务；显式不需要的 Ollama/MinIO 不算失败。"""
    return [name for name in SERVICE_ORDER if want.get(name)]


def startup_ready(status: dict, want: dict, *, kg_healthy: bool = True) -> bool:
    """完整启动必须同时满足服务在册和图谱功能探针通过。"""
    if want.get("hub") and not kg_healthy:
        return False
    return all(bool(status.get(name)) for name in startup_required_services(want))


def startup_failures(status: dict, want: dict, *, kg_healthy: bool = True) -> list:
    failures = [
        name for name in startup_required_services(want) if not status.get(name)
    ]
    if want.get("hub") and not kg_healthy:
        failures.append("kg")
    return failures
