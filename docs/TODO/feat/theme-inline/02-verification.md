# 回归与验收

## 可复现检查

以 `dev` 基线和待检查的提交分别设置 `BASE`、`CANDIDATE`。文档、资源检查和 Android 执行结果分开记录。

```sh
git diff --check "$BASE" "$CANDIDATE"
python ci/script/check_repo_hygiene.py --base "$BASE" --candidate "$CANDIDATE"
python ci/script/check_markdown_links.py --base "$BASE" --candidate "$CANDIDATE"
python ci/script/check_localizations.py --base "$BASE" --candidate "$CANDIDATE"
./gradlew :app:testDebugUnitTest --tests '*ThemeInlineEditorTest' --tests '*ThemeEditorSessionMergeTest'
./gradlew assembleDebug
```

`ThemeInlineEditorTest` 覆盖一次手势一步、回到起点的重做分支、历史上限与引用、部分保存、提交期间继续编辑、跨提交拖动、关联还原、全局布局与名字、定位不改稿、背景候选色和试色隔离。原 `ThemeEditorSessionMergeTest` 继续覆盖冲突、重置意图与已提交资源归属。Android 构建与 JVM 结果以对应提交的工作流为准；下表是待执行的验收步骤，不代表设备测试通过。

## 真机反馈修订的回归入口

- JVM：`./gradlew :app:testDebugUnitTest --tests '*ThemeMediaResourceContractTest' --tests '*ThemeScriptContractTest' --tests '*ThemeSourceAssistanceTest'`。检查格式、补全、浅色与深色分支、截断、越界和像素限制。
- 设备：`./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.ai.assistance.operit.ui.theme.script.ThemeGifResourcesTest,com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemePreviewIsolationTest`。检查导出重导、红蓝两帧实际像素、播放释放、伪装格式、独立快照、前景色和只读点击。仅构建设备测试 APK 不表示已执行。

## 设备验收清单

| 场景 | 操作与预期 |
| --- | --- |
| 深色与分界 | 外层浅色、草稿深色，侧栏自定义深底及强调色，再反向切换。核对侧栏、选中行、设置卡片和市场按钮。两边名字、头像和 Markdown 字距分别取自己的快照。 |
| 正式组件 | 在经典和 Agent 间切换，核对设置按钮、输入占位、12 项消息信息、两种消息样式和分区材质。点击头像、消息、输入、侧栏及按钮只定位，不唤起键盘、导航、修改偏好或发消息。核对 320 dp、试色、宽屏及导入预览。 |
| 工作室 GIF | 在网格、列表、普通图层、图标、裁切和平铺中观察多帧；Android 12 以上加模糊。切后台并返回，导出重导比对原字节并继续播放；九宫格选择与源码绑定均拒绝 GIF。 |
| 导航与尺寸 | 分别从主题和语言入口打开。检查 320、402、760、1050 dp 及大字号、长翻译；章节随滚动高亮，改动点和保存入口可见。搜索后返回保持原位置。 |
| 角色与全局配置 | 编辑角色卡后切换到角色组或退出，分别取消、放弃、保存；仅角色卡可批量应用。全局名字和布局不作为视觉主题批量传播。全局头像独立保存，切换语言仍需处理未保存草稿。 |
| 历史与恢复 | 连续拖动、拖回原点、系统取消、区间双端调整、撤销后重做、跳步后新编辑。核对历史节点数，重置后按字段还原，布局精确输入要检查上下限。 |
| 预览 | 短按、长按后移出再松手、系统打断；样张离屏调节后松手无残留。三场景分别检查草稿、已保存和分界滚动，点按组件定位不会改动配置。 |
| 媒体 | 图片裁剪和取色取消、带方向的视频首帧、超过大小限制的文件、静音及循环、应用切后台。连续替换和撤销后原图可读；新分支和放弃草稿只清理无引用副本。 |
| 视觉参数 | 系统明暗、主辅色交换、试色取消、系统与文件字体、两侧独立消息样式、九宫格、12 项消息信息、头像及输入框。检查全局和 8 个区域玻璃参数、平台能力开关和侧栏配色。 |
| 工作室与兼容 | 打开既有脚本并编辑、应用和移除，检查导入预览、保存重开和旧偏好。外部更新相同与不同字段时，分别验证冲突保留草稿和非冲突合并。 |
