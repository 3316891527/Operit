# v2 聊天排序

以 Operit2 固定快照 `70439c78e782232ca217c8275f695026a9622d18` 的 `plugins/types/chat.d.ts`、`StandardChatManagerTool.rs` 和 `ChatHistoryManager.rs` 为依据，补充 `Tools.Chat.reorder(chatIds)`，小写入口 `tools.Chat.reorder` 使用同一实现。

## 行为与宿主映射

传入非空字符串数组。宿主按数组位置把指定普通聊天的 `displayOrder` 写为从 0 开始的索引，成功返回空字符串。仅修改传入聊天，保留文件夹、分组、置顶、锁定、父聊天和最近使用时间。

写入复用既有 `ChatDao.moveChatFolder`，在同一数据库事务中先读取和校验全部目标，再更新顺序。重复 ID、不存在的 ID 和受协调器管理的子代理聊天会报错，事务中没有部分写入。Kong 的子代理聊天由任务协调器管理，此限制沿用现有排序操作。

JS 复用聊天元数据异步桥，宿主仅接受仍活跃的 `2.0.0` 调用，并在回执前复核同一执行。v1 三个版本不增加排序接口，`createNew` 等旧版位置参数契约不变。

## 继续保留的接口

- `cancel`：上游按认证插件身份取消指定聊天中的插件执行；现有聊天停止操作没有同等插件所有权隔离。
- `agentStatus`：上游要求实际执行轮次 `currentRound`，Kong 旧返回结构只有输入处理状态等字段，不能从 UI 状态推算真实轮次。
- `createNew`：上游选项包含 `sourceChatId`、`parentChatId` 和交给创建插件解释的 `input`；现有创建接口提供分组和角色卡绑定，没有对应创建 Hook 契约。
- `promoteToRoot`：上游脱离父聊天并发布元数据变更；Kong 现有普通聊天接口没有对应脱离父聊天操作，不使用全量聊天保存替代该局部变更。
- `stopService`：上游 `stopChatServices` 清理聊天运行实例；Kong 旧接口只停止 `FloatingChatService`，不能据此报告全部聊天服务已断开，也不补造 `connectionTime`。

## 验证边界

Node 回归覆盖两种入口、并发回执归属、无效数组、宿主错误传播和三个 v1 版本的原有契约。整合后 37 项 Node 检查通过。[验证记录](07_v2_tts_and_host_boundaries.md#验证)

`ToolPkgChatReorderAndroidTest` 通过真实 QuickJS 调用排序，检查 Room 记录的顺序、分组与其他字段，以及无效批次对记录的影响。设备执行待验收。

[DONE]
