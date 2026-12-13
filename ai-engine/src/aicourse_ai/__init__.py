"""AI 引擎统一包。

对外只暴露能力边界：知识图谱、检索增强生成、模型微调。
具体实现按 ``capabilities`` 下的垂直切片组织，HTTP 装配见 ``aicourse_ai.app``。
"""

__all__ = ["__version__"]

__version__ = "2.0.0"
