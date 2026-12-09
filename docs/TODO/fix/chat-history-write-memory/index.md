---
repo: https://github.com/3316891527/Operit
branch: fix/chat-history-write-memory
---

# 长工具回复写入聊天历史的堆分配

一份崩溃报告在 512 MiB Java 堆接近上限时记录了约 9 MiB 的分配失败。调用栈经过 `ChatHistoryManager.updateMessage`、`MessageEntity.fromChatMessage` 和工具结果的 JSON 字符转义，故障发生在长回复定稿写入历史时。

## 改动

- 更新普通消息时只取主键、顺序和旧片段为空的状态。更新候选回答时按会话、消息时间和候选序号取主键。
- 片段快照逐段与正文比对。多片段 JSON 分别编码后按实际长度拼接，读回正文也按片段长度拼接。
- 完整工具结果的原始标签已保存相同正文时，数据库只保留其中一份文本。读取时按原始标签的索引范围恢复片段正文。旧数组和旧版封装沿用同一解码入口，CSV 与 Parcel 使用通用编码入口。

## 验证

- Linux OpenJDK 17 和 Kotlin 2.2.21 定向运行 `MessageSectionStorageTest`、`ToolResultMarkupTest`、`ToolTimingPersistenceTest`、`ChatHistoryCsvTest` 与 `MemoryMessageProjectionTest`，共 40 项。SQLite 3.45.1 运行源代码中的两条更新投影查询，共 10 个用例。
- 两组合成消息各包含 70 个约 64,000 字符的工具结果，分别采用含转义的 ASCII 文本和含 emoji 的中文文本。以 `43e97e844` 为基线，从定稿快照到生成数据库实体的单次 JVM 线程分配分别由约 258 MiB 降至 85 MiB、由约 237 MiB 降至 86 MiB。普通消息及候选读回后正文一致，搜索文本的摘要一致。
- 同一组回放将 JVM 堆限制为 192 MiB 时，基线在候选的 JSON 字符数组扩容处耗尽堆，修复版完成普通消息及候选的读写回放。
- `ChatHistoryWriteRoomTest` 在 Android Room 中经由 `ChatHistoryManager.updateMessage` 重复覆盖长旧记录和已选候选，检查行标识、顺序、候选选中状态和逐字读回。完整 Android 构建、Room 编译及设备回归待执行。

- [不扩容地写入数据库片段数组](02-encode-section-array-without-growing-buffer.md)

## Room 分块写入

新的崩溃堆栈显示 `ExactSectionJsonWriter` 在完整 `CharArray` 仍存活时调用 `concatToString()`，失败的分配约为 6.46 MiB。随后生成的完整 `searchText` 也会持有工具结果正文。

普通消息与候选回答的新增和覆盖复用同一个 Room 写事务。片段编码和搜索投影各逐块绑定，SQLite 按块序聚合并在提交前写入现有两列。原始 JSON 字段、导出格式和旧记录读法沿用既有协议。候选新增只读基行元数据及候选数量，避免同步读回旧正文。批量归档导入和数据库迁移沿用各自的写入入口。

Android 36 的原生 SQLite 3.44.5 回归通过。使用生产写入器和精简 DAO 适配器比对了两列字节，覆盖消息和候选的插入与更新、BOM、NUL、跨块代理对、回滚和重试。8,388,608 与 16,777,216 个 UTF-16 码元的合成工具结果各更新三组，Java 堆占用峰值相对写前的增量中位数分别由 75.75 MiB 降至 26.13 MiB、由 151.40 MiB 降至 28.51 MiB。采样只覆盖写入窗口，SQLite 原生堆需另行测量。

Kotlin JVM 定向回归通过 33 项。完整设备回归由 `ChatHistoryWriteRoomTest` 验证覆盖旧记录、分块边界、反向 BOM 和事务回滚，使用应用生成的 Room DAO。
