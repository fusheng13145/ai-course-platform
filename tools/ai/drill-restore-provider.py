# -*- coding: utf-8 -*-
"""演练后恢复 ai.provider（只改这一行配置，值不打印其他内容）。"""

import importlib.util
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def main() -> int:
    target = sys.argv[1] if len(sys.argv) > 1 else "ollama"
    spec = importlib.util.spec_from_file_location("q", ROOT / "tools" / "ops" / "ai-trace-query.py")
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    conn = module.connect(module.load_env())
    try:
        with conn.cursor() as cur:
            cur.execute("UPDATE system_configs SET config_value = %s WHERE config_key = 'ai.provider'", (target,))
            conn.commit()
            cur.execute("SELECT config_value FROM system_configs WHERE config_key = 'ai.provider'")
            print("ai.provider ->", cur.fetchone())
    finally:
        conn.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())