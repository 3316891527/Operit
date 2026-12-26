# Gemini 工具签名与连接探测：验证与复核

上游 AAswordman/Operit#1557、AAswordman/Operit#1570

## 隔离回归

GeminiToolReplayTest、GeminiContentsSerializationTest。

10 项：使用实际序列化器、协议片段和工具桥，模拟媒体、计数及探测回复；未请求在线模型，不能确认特定端点的 HTTP 400 已全部消失。

## 真机复核步骤（未执行）

依次检查同名并行调用、工具结果分隔的连续调用、重开会话后的历史和连接探测。保留参数档位，不执行模型返回的其他工具。

[DONE] 实现及本地隔离回归。
