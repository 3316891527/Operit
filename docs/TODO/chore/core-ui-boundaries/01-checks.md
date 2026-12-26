# 界面反向依赖治理：验证与复核

N/A：基于 2.0.0+14 生产源码的依赖审计。

## 隔离回归

CardStateKeyTest、CardFencesTest、TerminalBindingMonitorTest、WorkspaceRecordingScopeTest、TerminalChangeOriginTest、PermissionLevelCompatibilityTest、ToolPermissionModeSupportTest、ArtifactIdentityTest。

24 项：卡片围栏与状态键、权限取值、市场规范化、终端与目录范围。使用挂载宿主和简化结果载体。生产 Kotlin PSI 复扫 2147 个文件；非 UI 导入 138→115，core/api/data 76→55，data 7→0，全限定引用 14→10。

## 真机复核步骤（未执行）

设备复核图谱颜色、权限询问与主题、跨会话卡片状态、工作区解绑再绑定及备份统计。计数仅针对应用自己的 ui 包，不代表完全移除了 Compose 依赖。

[DONE] 实现及本地隔离回归。
