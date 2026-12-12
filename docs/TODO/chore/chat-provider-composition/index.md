---
fork: https://github.com/3316891527/Operit
branch: refactor/chat-provider-composition
---
# 模型提供商职责拆分

现有三大协议实现集中在提供商类中。按厂商、协议和执行职责拆分，保留兼容实现及厂商差异；追踪取消时已收到的用量。单个 PR 面向 dev，集中验证协议、取消与包引用，不新增模型。

## 范围与验收

- 迁移为 provider，轻量兼容实现集中在 compatible，保留各厂商请求定制、路由、鉴权、文件上传和本地推理差异。协议实现见[包布局](../../../doc-src/architecture/package_layout.md)。
- 拆分三种协议的历史、工具、媒体、请求和响应，将共同的重试上报、取消状态和输出图片存储独立维护。未添加新的模型参数。旧 Kotlin 全限定名不保留，仓库外直接引用实现的源码需要更新导入。
- 按尝试记录取消前的已确认用量。只有实时估算时明细展示近似值，不作为计费依据。取消不增加成功数，旧请求不补写。检查重试、重复结束和清空后写回。
- 独立 JVM 验证：Kotlin 2.0.21、JUnit 4.13.2，覆盖 OpenAI 和 DeepSeek Responses 转换、媒体输入、请求复制、流式 JSON 请求体和请求统计，共 41 项通过。统计验证提取 RequestTracker，移除 Room 注解，隔离 Android 日志和原生错误依赖，不代表 Android 构建通过。
- SQLite 内存库执行统一查询，核对确认、估算和历史行；真实 Room 事务扩展 TokenUsageRepositoryEpochTest。完整编译、全套 Android 测试与厂商在线验证不在本地结果内。
