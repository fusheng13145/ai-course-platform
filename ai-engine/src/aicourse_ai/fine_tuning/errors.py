"""微调能力的领域异常。

异常类单独成模块：HTTP 层的 exception handler、存储层和配置校验都必须引用
同一组类型，不能让每个模块各建一个同名 ValueError。
"""
from __future__ import annotations


class StoreCorruptedError(RuntimeError):
    """任务/数据集存储损坏且无法解析时抛出。

    语义同 `retrieval/corpus/store.py` 的 `StoreCorruptedError`：上层不得把它当"无数据"静默处理。
    """


class UnknownModelError(ValueError):
    """base_model 业务名未在别名表中登记。"""


class ConfigError(ValueError):
    """微调配置字段非法（超出取值范围或类型不符）。"""
