---
fork: https://github.com/3316891527/Operit
branch: feat/model-request-overrides
---
# 模型请求覆盖与账户余额

同一服务下不同模型不应共享全部请求能力和上下文限制。V5.2 在现有模型列表内编辑差异，不复制默认值。

1. 在原模型 ID 上保存覆盖，接入服务租约、附件、连接测试及对话阈值。保留旧配置的明确授权。
2. 通用字段逐项继承，Clock 按实际持久规则显示，协议仍由请求层控制。
3. 首个启用凭据仅用于手动读取账户钱包。排除周期限额、令牌池求和与后台轮询。
4. 核对大小写、版本分隔符、跨端点隔离、字段恢复及未知余额状态。

## 候选验收

- 对照[模型工作区说明](../../../doc-src/dev-core/model-workspace.md)，在同一配置选择两个能力相反的模型，调换顺序并切换角色，核对附件、流式、总结和连接测试目标。检查取消草稿、单项继承、恢复全部及中英文窄屏。
- JVM 回归源码：`ModelRequestOverridesTest`、`AstraThinkingTest`、`ClockProtocolStoreTest`、`MultiServiceManagerConfigRefreshTest`、`ModelConfigSummariesFlowTest`、`ModelRequestOptionsTest`。重点覆盖模型身份、规则优先级、旧开关迁移、请求头遮罩及钱包与周期限额的区分。
- 首轮设备反馈：关闭音频和视频后，连接测试只包含对话、工具调用和图片理解。该记录仅覆盖初版探测计划，不代表其余协议已验证。
- 本轮复验：对照目录和详情的已开启图标、全部关闭与恢复继承、余额两位小数和右侧圆勾。主题设置仅更新消息信息多选标记，玻璃分区和网格尺寸不变。新候选的 Debug 构建、JVM 回归及设备交互待确认。
