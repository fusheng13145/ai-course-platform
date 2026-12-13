"""AI Course Platform Python engine.

包化迁移进行中。当前生产入口仍是 ``python-services/engine_hub/hub.py``；
迁移完成后，KG / RAG / 微调分别位于 ``kg`` / ``rag`` / ``finetune``，由
``runtime`` 组合为一个 :8600 进程。
"""

__version__ = "0.1.0"
