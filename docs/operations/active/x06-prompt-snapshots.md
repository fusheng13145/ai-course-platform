# 提示词全文快照与哈希归档（X-06）

生成日期：2026-12-18　算法：`sha256(normalize_crlf_strip(text))`

由 `python tools/ai/prompt-snapshot.py --write` 生成；`--check` 校验源码提示词与归档一致，措辞改动未重新归档即失败。

| key | 版本 | 字符数 | SHA-256（前 16 位） | 源文件 |
| --- | --- | --- | --- | --- |
| `rag` | 1.0.0 | 348 | `cf782e61a2071fa4` | backend/src/main/java/com/aicourse/ai/domain/AiRagComponent.java |
| `qa_stream` | 1.0.0 | 37 | `537e34d6b5fc6e7c` | backend/src/main/java/com/aicourse/ai/domain/AiDialogueComponent.java |
| `question` | 1.0.0 | 168 | `94c68407f1af9ef6` | backend/src/main/java/com/aicourse/ai/domain/AiDialogueComponent.java |
| `chat` | 1.0.0 | 38 | `537e34d6b5fc6e7c` | backend/src/main/java/com/aicourse/ai/domain/AiDialogueComponent.java |
| `content` | 1.0.0 | 280 | `8cabf6fe8c3224d1` | backend/src/main/java/com/aicourse/ai/domain/AiDialogueComponent.java |
| `plagiarism` | 1.0.0 | 37 | `95bac21127f8e71b` | backend/src/main/java/com/aicourse/ai/domain/AiDialogueComponent.java |
| `recommend` | 1.0.0 | 46 | `4d3d68772e93c990` | backend/src/main/java/com/aicourse/ai/domain/AiStructuredComponent.java |
| `extract_graph` | 1.0.0 | 493 | `238d672dbdac2276` | backend/src/main/java/com/aicourse/ai/domain/AiStructuredComponent.java |
| `analyze` | 1.0.0 | 225 | `dd6b206031d47aa0` | backend/src/main/java/com/aicourse/ai/domain/AiStructuredComponent.java |
| `hint_l1` | 1.0.0 | 70 | `f8a17d57be8fd8d6` | backend/src/main/java/com/aicourse/ai/application/NetworkTutorService.java |
| `hint_l2` | 1.0.0 | 70 | `f8a17d57be8fd8d6` | backend/src/main/java/com/aicourse/ai/application/NetworkTutorService.java |
| `hint_l3` | 1.0.0 | 70 | `f8a17d57be8fd8d6` | backend/src/main/java/com/aicourse/ai/application/NetworkTutorService.java |

## rag · 1.0.0

- SHA-256：`cf782e61a2071fa4c839a508c7217064a7e8b875229aa9e0f8b3487b1ef23d86`
- 字符数：348

```text
只能依据上述资料回答；资料未覆盖或无法确认时，必须明确回答“
”，不得编造。如果问题超出课程范围，请明确说明。
你是课程助教。当前未指定课程，无法访问课程知识库。通用概念可以回答并注明是通用知识；
涉及具体课程内容时，必须明确回答“
”，不得编造。
你是课程助教。当前课程知识库暂无知识点。涉及本课程具体内容时，必须明确回答“
”，不得编造；通用概念可以回答并注明是通用知识。
你是课程助教。当前未检索到与问题直接相关的课程知识点，以下仅为该课程的知识点范围：
。不得声称回答来自课程资料；涉及课程具体细节且无法确认时，必须明确回答“
”，不得编造。通用概念可以回答并注明是通用知识。
只能依据上述资料回答；资料未覆盖或无法确认时，必须明确回答“
”，不得编造。如果问题超出课程范围，请明确说明。
```

## qa_stream · 1.0.0

- SHA-256：`537e34d6b5fc6e7cb76c181f0a7ab3c59bbef7e72e18e513752247a7f7a35284`
- 字符数：37

```text
你是课程学习助手。请优先依据下方检索到的课程资料回答学生问题；
] 
：

```

## question · 1.0.0

- SHA-256：`94c68407f1af9ef63417e1c64c3437350e1021dfb18720fee199c53eec5317de`
- 字符数：168

```text
请%s生成%d道%s难度、类型为%s的课程题目。
只返回一个 JSON 对象，不要输出任何解释文字或代码栅栏之外的内容，键固定为：
content(题干字符串)、options(选项字符串数组)、correctAnswers(正确答案，单选为字符串、
多选为字符串数组)、explanation(解析字符串)、score(分值数字)。

```

## chat · 1.0.0

- SHA-256：`537e34d6b5fc6e7cb76c181f0a7ab3c59bbef7e72e18e513752247a7f7a35284`
- 字符数：38

```text
你是课程学习助手。请优先依据下方检索到的课程资料回答学生问题；
] 
：


```

## content · 1.0.0

- SHA-256：`8cabf6fe8c3224d1847949cd9238c3060830503190abd2414c94f9bae94801cb`
- 字符数：280

```text
生成AI
correct
你是一位严谨的批改老师。请检查以下文本中的错别字、语法错误、标点误用与逻辑不通之处，
 + AiCoreComponent.orDefault(params, 
polish
请在不改变原意的前提下，润色以下文本，使其表达更流畅、专业、优美，
 + AiCoreComponent.orDefault(params, 
feedback_polish
 + AiCoreComponent.orDefault(params, 
请生成

内容，

生成AI
 + AiCoreComponent.orDefault(content, 
```

## plagiarism · 1.0.0

- SHA-256：`95bac21127f8e71b033fbe3510e29f7a40330be7a4d842e901259eb464017e3d`
- 字符数：37

```text

 + AiCoreComponent.orDefault(text2, 
```

## recommend · 1.0.0

- SHA-256：`4d3d68772e93c9902c5579551fc9f67efffaf6d2f1d669826c42dd15765a8ff9`
- 字符数：46

```text
}]}
我目前在学习以下课程：
。请为我推荐个性化的学习资源和学习建议。
recommend
```

## extract_graph · 1.0.0

- SHA-256：`238d672dbdac22761c01afb4193c8cc7b132375bf62e4fd7b7952723d7593b93`
- 字符数：493

```text
}],
}]}
你是一位正在学习以下课程内容的学生。请仔细阅读，识别文中的核心概念、
role
user
content
extract_graph
extract_graph
[IPA] 阶段一失败，降级为单阶段抽取: {}
extract_graph
extract_graph
生成AI
}]}
以下是某学习者的学情统计：
recommend
}]}
analyze
weakPoints
description
薄弱项描述
severity
HIGH|MEDIUM|LOW
}]}
请根据以下学习统计数据，分析学习者的知识薄弱项。
若数据中含 knowledgeMastery（按课程知识图谱知识点给出的掌握度，升序排列），
薄弱项必须对应到具体知识点名称并按掌握度定位：
analyze
questions
content
题目内容
type
SINGLE_CHOICE
difficulty
...
knowledgePoint
该题对应的课程知识点名称
MEDIUM

}]}
为课程(courseId=
)

请%s生成%d道%s难度的练习题。
question
、


```

## analyze · 1.0.0

- SHA-256：`dd6b206031d47aa0bf82ff43fbdc4ff5445ea57a0c647550a98c30d565221efa`
- 字符数：225

```text
生成AI
}]}
以下是某学习者的学情统计：
recommend
}]}
请根据以下学习统计数据，分析学习者的知识薄弱项。
若数据中含 knowledgeMastery（按课程知识图谱知识点给出的掌握度，升序排列），
薄弱项必须对应到具体知识点名称并按掌握度定位：
analyze
questions
content
题目内容
type
SINGLE_CHOICE
difficulty
...
knowledgePoint
该题对应的课程知识点名称
```

## hint_l1 · 1.0.0

- SHA-256：`f8a17d57be8fd8d6033593704459c032ae408ddd92e18221ed151b05e377e0c8`
- 字符数：70

```text
当前提示层级：L
（
规则：给出完整解析，说明每一步依据；如课程资料未覆盖或无法确认，必须明确说明“
涉及具体课程细节且无法确认时明确说明“
```

## hint_l2 · 1.0.0

- SHA-256：`f8a17d57be8fd8d6033593704459c032ae408ddd92e18221ed151b05e377e0c8`
- 字符数：70

```text
当前提示层级：L
（
规则：给出完整解析，说明每一步依据；如课程资料未覆盖或无法确认，必须明确说明“
涉及具体课程细节且无法确认时明确说明“
```

## hint_l3 · 1.0.0

- SHA-256：`f8a17d57be8fd8d6033593704459c032ae408ddd92e18221ed151b05e377e0c8`
- 字符数：70

```text
当前提示层级：L
（
规则：给出完整解析，说明每一步依据；如课程资料未覆盖或无法确认，必须明确说明“
涉及具体课程细节且无法确认时明确说明“
```
