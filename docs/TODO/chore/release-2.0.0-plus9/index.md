---
repo: https://github.com/3316891527/Operit
branch: ci/release-2.0.0-plus9
version: 2.0.0+9
versionCode: 97
---

# 2.0.0+9 发行准备

本次基于 `dev` 的 #389 模型工作区和 #390 数据与备份发布，包含主题前景色、日志状态点和聊天更新时间修正。未引入历史版本采集，也未修改主题设置页。

通过发布同步 PR 将 `dev` 合入 `main`。使用 `:app:verifyCiPreviewRelease` 与现有发布前验证，增量基线为 `v2.0.0+8`，完整 APK 与补丁以 [Operit-Kong-patch](https://github.com/3316891527/Operit-Kong-patch/releases) 中公开的附件为准。

[发布流程](../../../../ci/distribution/updates/README.md) · [更新说明](../../../../ci/distribution/updates/releases/2.0.0+9.md)
