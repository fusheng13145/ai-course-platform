# -*- coding: utf-8 -*-
"""演练专用只读检查：当前 ai.provider 与最近 AI 调用日志（不打印任何凭据）。"""

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def main() -> None:
    spec = importlib.util.spec_from_file_location("q", ROOT / "tools" / "ops" / "ai-trace-query.py")
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    conn = module.connect(module.load_env())
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT config_key, config_value FROM system_configs WHERE config_key = 'ai.provider'")
            print("provider cfg:", cur.fetchall())
            cur.execute(
                "SELECT scene, provider, model, success, fallback_used, LEFT(COALESCE(error_msg,''),60), created_at"
                " FROM ai_call_logs ORDER BY id DESC LIMIT 4"
            )
            for row in cur.fetchall():
                print(row)
    finally:
        conn.close()


if __name__ == "__main__":
    main()