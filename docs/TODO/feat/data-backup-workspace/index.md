---
fork_repository: https://github.com/3316891527/Operit
branch: feat/data-backup-workspace
status: pending-verification
---
# 数据与备份工作区

原页在三个页签重复显示数据概览，快照与数据库记录难以区分。按已确认的离线稿把文件快照、单项传输、管理与诊断组成一个入口，文件归档、数据库、聊天与日志独立展开。

- [目录与备份](1-archive.md)
- [管理与诊断](2-management.md)

基于模型配置分支的导入确认流程，沿用 dev 的独立救援入口。数据与存储、Token 统计详情不在改造范围内。

原生页面和中英文资源已接入，待远端 Debug 构建、Android Tests 与设备验收。原有模型导入选择及主题外部文件入口继续使用原业务流程。当前分支叠加在 `feat/model-workspace-v5`，基础分支合入后再切换目标到 `dev`。
