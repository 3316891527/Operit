---
repo: https://github.com/3316891527/Operit
branch: ci/release-2.0.0-plus12
version: 2.0.0+12
versionCode: 100
---

# 2.0.0+12 发行准备

本次包含 #409 的模型覆盖、账户余额、扩展管理及内置开发技能，#410 的供应商与思考预设同步，#411 的模型绑定备份与 V3 快照，以及 #412 的聊天历史双向翻页内存修复。#321、#403 保持开放，不在发行范围内。

四项改动已合入 `dev`。模型配置同时保存思考预设历史、型号覆盖和钱包协议，变更目标时继续处理旧绑定。模型 JSON 导入会覆盖备份携带的功能绑定及子代理区段，旧版无法读取 V3 快照。升级前的快照应保留。

通过稳定同步 PR 将 `dev` 合入 `main`。从 `main` 运行 `:app:verifyCiPreviewRelease`，使用 `v2.0.0+11`（99）作为增量基线，签名与补丁还原由工作流验证。公开状态以[发行仓库](https://github.com/3316891527/Operit-Kong-patch/releases)为准，不迁移旧发行记录、不清理分支。

[发布流程](../../../../ci/distribution/updates/README.md) · [更新说明](../../../../ci/distribution/updates/releases/2.0.0+12.md)
