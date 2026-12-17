"""统一启动器的 Redis 启动与收尸回归守卫。

这些用例锁定“已有实例只接管、服务缺失才回退原生进程、Ctrl+C 只收本启动器创建的
进程树”三个行为，避免第二实例争用同一份 Redis 数据。
"""

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODULE_PATH = ROOT / "tools" / "ops" / "start-all.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("start_all_redis", MODULE_PATH)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


sa = _load_module()


class _ProcStub:
    def __init__(self, pid=4321, returncode=None):
        self.pid = pid
        self.returncode = returncode

    def poll(self):
        return self.returncode

    def terminate(self):
        self.returncode = 0

    def kill(self):
        self.returncode = -1

    def wait(self, timeout=None):
        return self.returncode


class _SinkStub:
    def __init__(self):
        self.lines = []

    def info(self, text):
        self.lines.append(text)

    def put(self, name, line):
        self.lines.append(f"[{name}] {line}")


def test_discover_redis_binary_uses_explicit_binary_before_home_and_path():
    """显式 REDIS_BIN 必须优先，避免 PATH 上有另一版 Redis 时悄悄换二进制。"""
    found = sa.discover_redis_binary(
        {"REDIS_BIN": "D:/runtime/redis/redis-server.exe", "REDIS_HOME": "D:/other"},
        exists=lambda p: p in {
            "D:/runtime/redis/redis-server.exe",
            "D:/other/redis-server.exe",
        },
        which=lambda name: "C:/from-path/redis-server.exe",
    )
    assert found == "D:/runtime/redis/redis-server.exe"


def test_redis_native_command_uses_config_filename_and_its_directory_as_cwd():
    """Windows Cygwin 版 redis-server 不收绝对配置路径：只传文件名，并把 cwd 设为配置目录。"""
    spec = sa.redis_native_command(
        {
            "REDIS_BIN": "D:/runtime/redis/redis-server.exe",
            "REDIS_CONF": "D:/runtime/redis/redis.conf",
            "REDIS_DATA_DIR": "D:/runtime/redis-data",
        },
        exists=lambda p: Path(p) in {
            Path("D:/runtime/redis/redis-server.exe"),
            Path("D:/runtime/redis/redis.conf"),
        },
    )
    assert spec == (
        [
            "D:/runtime/redis/redis-server.exe",
            "redis.conf",
            "--dir",
            str(Path("D:/runtime/redis-data")),
            "--pidfile",
            "",
        ],
        Path("D:/runtime/redis"),
    )


def test_ensure_redis_adopts_an_existing_listener_without_starting_another(monkeypatch):
    """6379 已在听时只接管；否则会启动第二个 Redis 并与现有实例争同一份数据。"""
    monkeypatch.setattr(sa, "port_in_use", lambda port: True)
    monkeypatch.setattr(
        sa.subprocess,
        "run",
        lambda *args, **kwargs: (_ for _ in ()).throw(AssertionError("不应启动服务")),
    )
    assert sa.ensure_dependency("redis", sa.CACHE_PORT, {}, _SinkStub()) == (True, None)


def test_ensure_redis_falls_back_to_managed_native_process(monkeypatch):
    """Windows 服务不存在时必须回退原生进程，并把 PID 交回 main 统一收尸。"""
    proc = _ProcStub(pid=2468)
    waits = iter([False, True])
    monkeypatch.setattr(sa, "port_in_use", lambda port: False)
    monkeypatch.setattr(sa, "wait_for_port", lambda port, timeout=0: next(waits))
    monkeypatch.setattr(
        sa.subprocess,
        "run",
        lambda *args, **kwargs: type("Result", (), {"returncode": 1060})(),
    )
    monkeypatch.setattr(sa, "start_native_redis", lambda env, sink: proc)
    assert sa.ensure_dependency("redis", sa.CACHE_PORT, {}, _SinkStub()) == (True, proc)


def test_cleanup_only_kills_managed_redis_and_skips_adopted_or_exited(monkeypatch):
    """Redis 也在 children 里：只收本次启动且仍存活的 PID，接管/已退出的不碰。"""
    calls = []
    monkeypatch.setattr(sa.subprocess, "run", lambda cmd, **kwargs: calls.append(cmd))
    managed = _ProcStub(pid=2468)
    sink = _SinkStub()
    sa.cleanup(
        {
            "redis": managed,
            "api": None,
            "web": _ProcStub(pid=9753, returncode=0),
        },
        sink,
    )
    assert calls == [sa.stop_command(2468)]
    assert managed.returncode == 0
    assert any("redis" in line and "2468" in line for line in sink.lines)
