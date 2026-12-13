---
repo: https://github.com/3316891527/Operit
branch: ci/release-2.0.0-plus9
version: 2.0.0+9
versionCode: 97
---

# 2.0.0+9 发行准备

本次包含 #386 的 Astra 视频、终端快照与工作区修复，#387 的扩展图标与列表改进，#388 的回复流内存优化，#389 的模型工作区，#390 的数据与备份，以及 #391 的读图引用和工具分组修复。排除 #321 的 Operit2 插件接口。未引入历史版本采集，也未修改主题设置页。

首次签名发布在公开前取消。补齐上述改动及说明后，继续使用 `2.0.0+9` 和 versionCode 97，保留 `v2.0.0+8` 增量基线。

通过发布同步 PR 将 `dev` 合入 `main`。使用 `:app:verifyCiPreviewRelease` 与现有发布前验证，增量基线为 `v2.0.0+8`，完整 APK 与补丁以 [Operit-Kong-patch](https://github.com/3316891527/Operit-Kong-patch/releases) 中公开的附件为准。

[发布流程](../../../../ci/distribution/updates/README.md) · [更新说明](../../../../ci/distribution/updates/releases/2.0.0+9.md)
