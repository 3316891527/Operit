---
fork: https://github.com/3316891527/Operit
branch: fix/chat-history-avoid-extra-loads
---

# 减少长会话的额外历史读取

Operit Kong 的一份设备日志显示，进程堆使用量接近 512 MiB 时多线程分配失败。现场样本会话有 1,458 条消息，`sections` 和 `searchText` 合计约 267.5 MiB。此值是数据库正文列的字节数。首次分配失败的应用调用栈和堆留存数据待采集。

## 发送前和群组摘要判定

- Token 已达到阈值时直接决定是否触发摘要。需要检查条数时，SQLite 以最新摘要的时间戳和消息主键为边界，只返回其后用户消息的数量。
- 同时间戳按消息主键排序，会话各自计数。生成摘要时按原有运行态窗口读取正文，读取后校验取消、当前会话和摘要任务状态。

## 对话标题

- 按时间戳和消息主键依次读取用户消息，找到第一条可显示文本即结束。选中的候选提供正文，纯协议元数据和空白文本按原显示规则处理。
- 继续使用现有的 64 KiB UTF-8 分块读取，支持旧记录、NUL 和跨块多字节字符。

## 验证

- SQLite 3.45.1 使用 3,499 条合成消息检查排序、最新摘要边界、空会话及会话隔离。`EXPLAIN QUERY PLAN` 确认两个查询使用 `(chatId, timestamp)` 索引。禁止访问 `sections` 和 `searchText` 时摘要计数仍通过。
- `ChatContentDaoNulContentTest` 和 `AIMessageManagerSummaryThresholdTest` 覆盖正文路径、阈值短路与取消。完整 Android 构建及 JVM 回归由 Android 工作流验证。
- 实机验证在包含组合修复的 APK 上使用原会话、插件、权限和唤醒配置，复测发送、群组摘要和标题生成。若再遇堆耗尽，保留旧 PID 的日志、崩溃缓冲及可取得的堆留存数据。