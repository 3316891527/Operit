---
fork: https://github.com/3316891527/Operit
branch: fix/chat-image-markup
base: dev
---
# 聊天工具读图引用误显示

工具读图后，供模型取图的空引用跟在工具结果之后。聊天把引用当作通用 XML 卡片，连续结果因此断组，可能出现零次调用标题。

[显示与分组](01-display.md) 只作用于聊天展示，保持原始消息、图片池、多模态请求和工具结果内容不变。独立提交到 dev。
