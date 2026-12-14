"""微调配置、基座别名与重依赖可用性。

只做"配置能不能用、模型名指向谁、依赖在不在"的判定；不碰存储、不启动训练。
重依赖全部懒加载，缺失时 `engine_available()` 为 False，HTTP 层据此降级。
"""
from __future__ import annotations

import json
import os
from typing import Optional

from .errors import ConfigError, UnknownModelError

ENGINE_VERSION = "1.0"

_DEFAULT_MODELS = {"qwen-7b": "Qwen/Qwen2.5-0.5B", "qwen-0.5b": "Qwen/Qwen2.5-0.5B"}

_DEP_ERRORS: list[str] = []


def _record_dep_error(name: str, exc: Exception) -> None:
    _DEP_ERRORS.append(f"{name}: {exc}")


# 不在这里钉 HF_HUB_OFFLINE。原因（本机取证坐实，transformers 5.5.4）：即使传
# `local_files_only=True`，按**仓库 ID**加载仍会向 https://huggingface.co/api/models/<id>
# 发一次 revision 解析请求，该域名不可达时挂到 ConnectTimeout（约 21s）而不是秒开缓存；
# 而 `huggingface_hub` 又在 import 期把该变量读成模块常量，运行期改无效——钉桩会逼运维
# "改开关必须重启"。正解见 `models.base_model_snapshot()`：缓存命中就按**本地目录**加载，
# 根本不走 Hub 解析，实测零网络请求，`FT_ALLOW_DOWNLOAD` 也因此可以按次生效。

# Windows 下 torch(cu126) 与 pyarrow 的 DLL 冲突：必须在 torch / transformers / datasets
# 之前预加载 `pyarrow.dataset`，否则进程直接以 0xC0000005（exit -1073741819）退出——
# **不走 Python 异常**，下面的 try/except 兜不住。2026-11-16 实测：裸 import
# `torch, transformers, peft, datasets, pyarrow` 崩，前置 `pyarrow.dataset` 后 exit=0。
try:
    import pyarrow.dataset as _pyarrow_dataset  # noqa: F401 —— 顺序敏感，勿移
except Exception:  # pragma: no cover - 无 pyarrow 时由 datasets 自行报错
    pass

try:
    import torch as _torch
except Exception as e:  # pragma: no cover - 环境相关
    _torch = None
    _record_dep_error("torch", e)

try:
    import transformers as _transformers
except Exception as e:  # pragma: no cover
    _transformers = None
    _record_dep_error("transformers", e)

try:
    import peft as _peft
except Exception as e:  # pragma: no cover
    _peft = None
    _record_dep_error("peft", e)

try:
    import datasets as _datasets
except Exception as e:  # pragma: no cover
    _datasets = None
    _record_dep_error("datasets", e)


def engine_available() -> bool:
    """真实训练所需的最低依赖集合是否齐备（不含网络/模型下载）。"""
    return all([_torch, _transformers, _peft, _datasets])


def dep_errors() -> list[str]:
    return list(_DEP_ERRORS)


def as_dict(raw) -> dict:
    """把 config/params 归一为 dict。

    Java 端 `LLMFineTuneServiceImpl` 用 `JsonNode.toString()` 把它们当**字符串**发出
    （见手册 §37 与 DR-79），而契约示例是对象——两种形状都必须吃，否则服务一上线即全线失败。
    """
    if raw is None or raw == "":
        return {}
    if isinstance(raw, dict):
        return dict(raw)
    if isinstance(raw, (str, bytes)):
        text = raw.decode("utf-8") if isinstance(raw, bytes) else raw
        try:
            parsed = json.loads(text)
        except (json.JSONDecodeError, ValueError) as exc:
            raise ConfigError(f"JSON 解析失败：{exc}") from exc
        if not isinstance(parsed, dict):
            raise ConfigError(f"期望 JSON 对象，实际为 {type(parsed).__name__}")
        return parsed
    raise ConfigError(f"期望对象或 JSON 字符串，实际为 {type(raw).__name__}")


def _env_int(name: str, default: int) -> int:
    try:
        return int(os.getenv(name, default))
    except (TypeError, ValueError):
        return default


def _range_num(cfg: dict, key: str, lo: float, hi: float, default: float) -> float:
    if key not in cfg or cfg[key] in (None, ""):
        return float(default)
    raw = cfg[key]
    if isinstance(raw, bool):
        raise ConfigError(f"{key} 期望数值，实际为布尔")
    try:
        val = float(raw)
    except (TypeError, ValueError) as exc:
        raise ConfigError(f"{key} 数值非法：{raw!r}") from exc
    if not (lo <= val <= hi):
        raise ConfigError(f"{key}={val} 超出允许区间 [{lo}, {hi}]")
    return val


def normalize_config(raw_cfg: dict) -> dict:
    """§37 的 config 字段 → 带校验的 resolved 配置（缺失项回落到 env / 默认）。"""
    cfg = as_dict(raw_cfg)
    resolved = {
        "epochs": int(_range_num(cfg, "epochs", 1, 20, 3)),
        "learning_rate": _range_num(cfg, "learning_rate", 1e-6, 1e-1, 2e-4),
        "lora_rank": int(_range_num(cfg, "lora_rank", 1, 64, 8)),
        "lora_alpha": int(_range_num(cfg, "lora_alpha", 1, 128, 16)),
        "lora_dropout": _range_num(cfg, "lora_dropout", 0.0, 0.9, 0.1),
        "batch_size": int(_range_num(cfg, "batch_size", 1, 16, 2)),
        "max_seq_length": int(_range_num(cfg, "max_seq_length", 64, 2048,
                                         _env_int("FT_MAX_SEQ_LEN", 512))),
        "dataset_id": (cfg.get("dataset_id") or None),
        "warmup_ratio": _range_num(cfg, "warmup_ratio", 0.0, 0.5, 0.0),
    }
    tm = cfg.get("target_modules")
    if tm in (None, "", []):
        resolved["target_modules"] = ["q_proj", "v_proj"]
    elif isinstance(tm, str):
        resolved["target_modules"] = [s.strip() for s in tm.split(",") if s.strip()]
    elif isinstance(tm, list) and all(isinstance(x, str) and x.strip() for x in tm):
        resolved["target_modules"] = [x.strip() for x in tm]
    else:
        raise ConfigError("target_modules 期望非空字符串列表")
    if not resolved["target_modules"]:
        raise ConfigError("target_modules 不能为空")
    return resolved


def model_aliases() -> dict:
    """`FT_MODEL_MAP`（`名=HF_ID;名=HF_ID`）叠加在内置表之上，环境变量优先。"""
    table = dict(_DEFAULT_MODELS)
    for pair in os.getenv("FT_MODEL_MAP", "").split(";"):
        if "=" in pair:
            name, _, hf_id = pair.partition("=")
            if name.strip() and hf_id.strip():
                table[name.strip()] = hf_id.strip()
    return table


def known_models() -> list[str]:
    return sorted(model_aliases())


def resolve_base_model(name: Optional[str]) -> str:
    """业务名 → 真实 HF 模型 ID。未登记名称**直接报错并回显登记表**，不猜模型。"""
    if not name:
        return os.getenv("FT_DEFAULT_BASE_MODEL", "Qwen/Qwen2.5-0.5B")
    table = model_aliases()
    if name in table:
        return table[name]
    if "/" in name:  # 已是 HF 模型 ID
        return name
    raise UnknownModelError(
        f"未登记的 base_model={name!r}。可用别名：{table}；"
        f"新增映射请设置环境变量 FT_MODEL_MAP='名字=HF模型ID'")


def format_size(n: int) -> str:
    """字节数 → §37 的 `"15.2MB"` 形状（真值来自实际落盘大小，不编造）。"""
    n = max(0, int(n))
    if n < 1024:
        return f"{n}B"
    units = ["KB", "MB", "GB", "TB"]
    for i, u in enumerate(units):
        if n < 1024 ** (i + 2):
            return f"{n / (1024 ** (i + 1)):.1f}{u}"
    return f"{n / (1024 ** 4):.1f}TB"


def device() -> str:
    forced = os.getenv("FT_DEVICE")
    if forced:
        return forced
    return "cuda" if (_torch is not None and _torch.cuda.is_available()) else "cpu"
