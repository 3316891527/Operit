# 主屏实机回归：脚本、取消与键盘

现场记录中，系统包名被旧市场脚本预检拦截；第三方计算器已收到 `keys "128×36="`，但首键后面板校验中断；取消时出现九次反馈窗口创建、八次销毁。日志未包含完整节点树，不据此推定具体变化字段。

1. 接通主屏脚本所属任务的取消，保证关闭入口、异常和后台任务取消都能清理窗口；防止过期执行在主对话取消后启动。
2. 单独核实键盘几何、目标、遮挡和窗口，区分读数变化；复现带 `wait` 的指令组合，记录点击各阶段开销。
3. 脚本使用 PR 内实现，手动导入时单独命名。仅调试构建与测试，不发布资源、不改市场清单。

## 改动与边界

- `Tools.UI.runSubAgent` 的全局闭包未使用当前脚本的 `toolCall`。修复前，两个并发主屏调用到达桥接层时都没有调用 ID；修复后，各自绑定发起脚本。调用者取消或脚本结束时撤销主屏任务，已经交给系统的手势不能撤回，未派发的队列不得继续。
- 叉号取消当前卡片的所属任务，并在主线程立即移除卡片、边框和反馈层；正常、取消和异常路径共用幂等清理。在不可取消域内完成主线程往返和统计。已结束会话的点击反馈不能重新创建窗口。
- 键盘比较独立于普通页面。允许可复制的数字读数、公式刷新和树重排；继续校验当前包、可用的窗口标识、按键身份和几何、遮挡、歧义、敏感控件、警告及授权。普通页面不放宽。`tap` / `click` 后的 `wait` 终止当前队列、等待并重新观察，不补按明确算式的余键，其他混用规则不变。
- 保留实时节点核对与短手势间隔。点击落在控制卡片外时不切换穿透；卡片挡住触点或布局未定时仍先等待窗口更新。反馈层不再逐键隐藏，沿用三层穿透透明度约束。`node_tap_timing` 记录权限检查和派发总耗时，`main_tap_timing` 记录窗口准备、输入调用和反馈清理耗时，`main_turn` 记录受理数、批次首末受理间隔和中断原因。派发总耗时包含内部阶段，不能重复相加。

## 本地回归

```sh
node --test ci/test/phone_main_subagent.test.cjs ci/test/workspace_change_context.test.cjs
./gradlew :app:testDebugUnitTest --tests 'com.ai.assistance.operit.core.tools.agent.Phone*Test' --tests 'com.ai.assistance.operit.core.tools.javascript.MainUiCallJobTest' --tests 'com.ai.assistance.operit.core.tools.javascript.JsAsyncToolDispatcherTest' --tests 'com.ai.assistance.operit.util.stream.Revision*Test'
```

本地无完整 Android SDK，第二条是 Android 环境复现入口，未在本地运行 Gradle。用 Kotlin/JVM 2.0.21 单独编译选定源码和依赖替身，124 项 JUnit 测试通过，11 项 Node 测试通过。额外的临时 JVM 集成驱动使用独立主线程、IO 线程和模拟的窗口、节点、模型，共 32 个场景通过，包括 9 个取消相关场景。该驱动不随应用分发。

| 模拟场景 | 观察结果 |
| --- | --- |
| 系统包名启动、已打开的第三方键盘在首键后插入读数节点 | 均为一批七键，两次控制请求（含核验），零截图 |
| 普通点击、标签点击、明确单一任务只收到正确首键 | 一批七键；带前置条件的单步对照组为七批、八次请求 |
| 首键后断开无障碍、换窗、遮挡、回滚或接管 | 不派发剩余键，不自动重放 |
| 启动前取消、挂窗时取消、首行前点叉、暂停中点叉、重复点叉、迟到回执、主对话取消、穿透等待中取消、旧回调 | 未启动的不挂窗，已挂载的清理一次；已受理首键的场景没有第二键 |
| 收到错误结果、未执行就请求完成 | 不报告计算成功 |

## Debug 主屏验收

调试脚本以示例 TypeScript 编译产物为基准，仅修改元数据包名和显示名；脚本执行部分与 PR 相同。手动导入 `automatic_ui_subagent_debug.js`，启用 `UI 控制器子代理 · Debug 403`，暂停使用旧市场脚本，确认入口为 `automatic_ui_subagent_debug:run_subagent_main`。不更新市场、不发布离线资源。正式发行按原流程处理。

1. 同一 Debug 包名不可用 Room 33 覆盖已经迁移到 Room 34 的数据。使用匹配宿主、无障碍和主屏模式。目标包 `com.android.bbkcalculator`，输入 `在计算器输入128×36=，读取屏幕结果`；已手动打开第三方计算器时省略 `target_app`。
2. 核对屏幕实际按键与最终读数，并对照 `backend`、`accepted_taps`、`longest_tap_batch`、`longest_tap_batch_ms`、`node_reads`、`screenshots`、`model_calls` 和 `stop_reason`。受理、模拟耗时都不是设备完成证明。
3. 分别在等待首行、连按和暂停期间点叉，并从主对话取消。确认卡片、边框与反馈全部关闭，不再发送后续动作，下一次可以正常启动。真实系统浮窗、无障碍时延及设备屏幕结果待实机确认。
