"""统一启动器的 MySQL 端口与原生托管回归守卫。

真实踩坑：`.env` 的 JDBC 已改到 3307，启动器却固定探 3306，于是状态显示全绿而后端
连接的 3307 不可用。这些用例锁住端口解析、数据目录推导、无破坏初始化和进程交接。
"""

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODULE_PATH = ROOT / "tools" / "ops" / "start-all.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("start_all_mysql", MODULE_PATH)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


sa = _load_module()


class _ProcStub:
    def __init__(self, pid=43210):
        self.pid = pid
        self.returncode = None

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


def test_db_port_follows_the_jdbc_url_used_by_the_backend():
    env = {
        "SPRING_DATASOURCE_URL": (
            "jdbc:mysql://127.0.0.1:3307/ai_course_platform"
            "?useSSL=false&serverTimezone=Asia/Shanghai"
        )
    }
    assert sa.db_port(env) == 3307


def test_db_port_supports_ipv6_jdbc_and_falls_back_safely():
    assert sa.db_port({"SPRING_DATASOURCE_URL": "jdbc:mysql://[::1]:3407/db"}) == 3407
    assert sa.db_port({"SPRING_DATASOURCE_URL": "not-a-jdbc-url", "MYSQL_PORT": "3310"}) == 3310
    assert sa.db_port({"MYSQL_PORT": "invalid"}) == sa.DEFAULT_DB_PORT
    assert sa.db_port({}) == sa.DEFAULT_DB_PORT


def test_mysql_data_dir_prefers_explicit_then_aicourse_runtime_root():
    assert sa.mysql_data_dir({"MYSQL_DATA_DIR": "D:/db/mysql3307"}, 3307) == Path("D:/db/mysql3307")
    derived = sa.mysql_data_dir({"AICOURSE_DATA_DIR": "D:/runtime/data"}, 3307)
    assert derived == Path("D:/runtime/data/mysql3307-data")


def test_mysql_native_command_uses_explicit_binary_and_port(tmp_path):
    data = tmp_path / "mysql3307-data"
    (data / "mysql").mkdir(parents=True)
    binary = str(tmp_path / "mysqld.exe")
    (tmp_path / "mysqld.exe").write_bytes(b"")
    spec = sa.mysql_native_command(
        {"MYSQL_BIN": binary, "MYSQL_DATA_DIR": str(data)},
        3307,
        exists=lambda p: Path(p).is_file(),
    )
    assert spec is not None
    cmd, cwd = spec
    assert cmd[0] == binary
    assert "--no-defaults" in cmd
    assert f"--datadir={data}" in cmd
    assert "--port=3307" in cmd
    assert cwd == sa.ROOT


def test_mysql_native_command_refuses_an_uninitialized_data_dir(tmp_path):
    data = tmp_path / "empty"
    data.mkdir()
    binary = tmp_path / "mysqld.exe"
    binary.write_bytes(b"")
    assert sa.mysql_native_command(
        {"MYSQL_BIN": str(binary), "MYSQL_DATA_DIR": str(data)},
        3307,
        exists=lambda p: Path(p).is_file(),
    ) is None


def test_custom_mysql_port_skips_default_service_and_returns_managed_process(monkeypatch):
    proc = _ProcStub()
    monkeypatch.setattr(sa, "port_in_use", lambda port: False)
    monkeypatch.setattr(sa, "wait_for_port", lambda port, timeout=0: True)
    monkeypatch.setattr(
        sa,
        "start_native_mysql",
        lambda env, port, sink: proc if port == 3307 else None,
    )
    monkeypatch.setattr(
        sa.subprocess,
        "run",
        lambda *args, **kwargs: (_ for _ in ()).throw(AssertionError("自定义口不应启动系统服务")),
    )
    assert sa.ensure_dependency("mysql", 3307, {}, _SinkStub()) == (True, proc)
