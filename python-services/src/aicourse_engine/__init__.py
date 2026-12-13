"""AI Course Platform Python engine.

生产入口是 ``aicourse_engine.runtime.hub:app``（:8600 单进程）；
KG / RAG / 微调分别位于 ``kg`` / ``rag`` / ``finetune``，由 ``runtime`` 组合。
"""

__version__ = "0.1.0"
