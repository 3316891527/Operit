---
fork: https://github.com/3316891527/Operit
branch: feat/phone-stream-actions
---

# 主屏自动化：单一流式动作协议

主屏由宿主按实际授权选择能力。优先无障碍节点；没有无障碍但有高权限时，视觉控制器使用图片，纯文本控制器尝试读取 Shell 节点。无输入能力时停止。虚拟屏暂用独立的原有截图协议，不向主屏暴露。

- 主屏插件直接传递名称或准确包名。原生层检查启动入口、同名冲突与前台状态，按目标窗口和稳定控件判断就绪；空树和广告不触发重复启动。失败向外层传播，不把正常返回当作任务成功。
- 每轮只发送任务、近期动作摘要和当前观察。过滤流式协议元数据，按完整行顺序执行，正常结束才处理尾行。稳定面板上的普通点击可连续多行，跨页菜单只按任务显式路径逐项解析。整串按键先预检，最多 16 个输入，受剩余预算限制。坐标操作只允许本轮画面。
- 不再解析主屏旧单步、节点 JSON、Sequence 或 Replay，不再读写旧模板，不清除设备已有数据。接管、流回滚和未确认输入不得自动重放。暂停后仍可手动录音并确认语音纠正。
- `backend` 为初始观察来源，`format_errors` 记录格式错误；同一批次中逐键校验目标与面板，允许显示区异步刷新，等号后的结果必须与实际观察匹配。派发统计是尝试数，不是任务完成证明。

## 回归与设备验收

```sh
node --test ci/test/phone_main_subagent.test.cjs
./gradlew :app:testDebugUnitTest --tests 'com.ai.assistance.operit.core.tools.agent.Phone*Test' --tests 'com.ai.assistance.operit.util.stream.Revision*Test'
```

用相同设备与 UI 模型对比冷启动、广告倒计时、明确菜单路径和计算器输入。另测首行前接管、快速恢复、语音拒权与取消、虚拟屏销毁。`first_action_ms` 记录首个动作尝试而非系统确认时间，`live_batches`、`longest_batch`、`live_interruptions` 分别是非空批次、最大尝试数与中断次数。`live_dispatch_ms` 与模型生成可重叠，不能相加作为总耗时。实际完成情况以目标页面为准。

## PR #403 主屏连续控制（接续 #573）

- [执行与验收记录](01-live-controls.md)：对照 Operit2 `faa3d995e` 的 `automatic_ui_base/src/freefall.ts`，将按行排队、稳定控件复核、可见键集与整组预检移植至主屏。无障碍路径不以图像能力为前提。虚拟屏、启动就绪检查和聊天逻辑不在改动范围。
- [主屏实机回归与本地脚本验收](02-device-feedback.md)：主屏取消、动态键盘和按键反馈路径。
