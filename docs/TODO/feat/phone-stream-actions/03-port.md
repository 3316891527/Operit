# 主屏通用执行器对照移植

[PR #403](https://github.com/3316891527/Operit/pull/403) 的主屏行为以 Operit2 `faa3d995e` 的 `plugins/packages/buildin/automatic_ui_base/src/freefall.ts` 为基准。Freefall 许可位于 `app/src/main/assets/licenses/Freefall-LICENSE.txt`。

## 为什么替换执行协议

旧版两份重叠设备日志去重后共有 14 次启动、26 个控制轮，未见点击受理。出现算式的一次是整串文本输入，不是连续按键，也没有结果观察。日志没有完整节点树，不能反推出是哪项设备属性导致点击失败。旧版的单应用任务匹配、读数识别和自动补按已移除；单键输出只能派发单键。

## 行为与宿主边界

- `PhoneAgent.runMain` 根据 UI 控制模型的直接图片输入开关固定模式。文本模式不截图，不使用流式请求，完整响应只能有一条指令。快速模式并发获取节点和本轮图片，模型历史只保留任务、已受理动作、纠正与当前观察。旧图在本轮结束时释放。
- `PhoneLiveTurn` 在网络回调外解析增量。只派发完整行，正常结束才接受尾行。`BACK`、`keys`、`done` 和 `ask` 结束当前队列。每轮限制 16 个动作，总轮数不超过 12，并遵守调用方预算。控制协议不接受旧的节点编号指令。`tap 2 46` 是快速模式图片像素；纯文本模式拒绝坐标。
- `PhoneControls` 使用完整树中的文字、描述、资源 ID 或边界。文字节点可以由父项代理触摸；隐藏同名、不可用、遮挡和敏感目标不能因摘要裁剪而被放行。`keys` 先检查整组，再逐键复核。`open` 只接受任务中明确给出的菜单名，后续目标须在连续两次匹配的新页面中出现。
- `PhoneMainSession` 在已派发的动作后获取新观察。串行模式操作前换页、快速模式首次自主操作前外部换页均停止；快速模式下任务自身的切换会撤销余下队列并重新观察。暂停或语音纠正使旧计划失效。切出目标应用、输入通道失效或回执不确定时停止，不自动重试。
- `AndroidPhoneMainDevice` 绑定实际授权、显示坐标和截图图池。模型坐标按编码尺寸映射；本地比较 32 × 24 灰度样本，排除进度卡占用范围。监测间隔为 180 ms，Android 截图另受至少 400 ms 间隔与服务耗时约束。采样帧不进入模型历史。检测到流回滚后 Android 终止当前队列，不重放修订前的输入。
- `ENTER` 逐次在进度卡确认，60 秒未确认不派发，确认后仍需复核。仅有无障碍时，系统可能不支持回车等非全局键。敏感操作及密码控件仍受宿主限制。不同于跨平台宿主，Android 不保证可控制多个窗口，虚拟屏入口和坐标语义不变。
- 叉号先撤销所属任务和进度卡，再由工具批次标记通知主对话直接收尾，不能把取消当成可恢复失败来续调。新批次使用独立状态。已送入系统的动作不可撤销。

## 可复现对照

`app/src/test/resources/phone/freefall.json` 保存页面、任务、全部回复、动作轨迹、结束类型和请求次数。`ci/test/phone_freefall_reference.cjs` 使用原版 `AutomationSession`，`PhoneFreefallReplayTest` 使用生产 `PhoneMainSession`。两端只替换设备与模型服务。任务首次回复不完整、提前停止或后续请求超出预置回复都不能由测试宿主自动补全。

在仓库根目录运行，`OPERIT2` 指向包含固定提交的参考仓库。参考脚本使用 TypeScript 5.6 以上的 `--noCheck` 仅转译原文件，不作为参考仓库的类型检查。

```sh
out=$(mktemp -d)
git -C "$OPERIT2" show faa3d995e:plugins/packages/buildin/automatic_ui_base/src/freefall.ts > "$out/freefall.ts"
tsc --target ES2020 --module commonjs --noCheck --outDir "$out/js" "$out/freefall.ts"
node ci/test/phone_freefall_reference.cjs "$out/js/freefall.js"
node --test ci/test/phone_main_subagent.test.cjs ci/test/workspace_change_context.test.cjs
./gradlew :app:testDebugUnitTest --tests 'com.ai.assistance.operit.core.tools.agent.Phone*Test' --tests 'com.ai.assistance.operit.util.stream.Revision*Test' --tests 'com.ai.assistance.operit.core.tools.javascript.MainUiCallJobTest' --tests 'com.ai.assistance.operit.core.tools.javascript.JsAsyncToolDispatcherTest'
```

## 验证范围

本地 152 项选定 JVM 测试通过，其中包括 39 条与原版对照的回放；11 项 Node 测试通过。另在带 Android 桩的 `PhoneAgent` 模拟宿主中复跑同一批 39 条轨迹，逐条匹配，9 类取消场景通过。后者是本地补充检查，不计作独立的真机覆盖。

本地选定 JVM 测试使用 Kotlin 2.0.21、JUnit 4.13.2 及 Android 依赖桩，不等同于完整 Gradle 测试。共享轨迹覆盖稳定面板、非点击文字、只输出首键、串行拒绝多行、菜单换页、浏览器输入、滚动、编辑但不保存、回车确认、外部换页及失效后重观察。对照证明的是相同输入下的执行行为，不证明模型自主完成任务。脚本由 TypeScript 5.9.3 编译，示例和内置脚本保持一致。

真机待验收：分别绑定图片模型和纯文本模型，记录 `mode`、`model_calls`、`screenshots`、`accepted_taps`、`stale` 与最终可见页面。对照设置页读取、浏览器搜索、滚动详情、连续按钮和闹钟编辑但不保存；在首行前及第一键后点叉，核实同轮没有新调用，下一次显式任务能启动。回车分别验证拒绝、确认、确认时切换页面。未运行真机和真实模型，不能凭输入回执或模拟结果宣称完成。

[DONE]
