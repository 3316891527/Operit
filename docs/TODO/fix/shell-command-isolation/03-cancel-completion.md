# 取消完成判定

## 现象和边界

PR #431 的 Android JVM tests 在 `cancellationKillsTheOwnedCommandBeforeReturning` 报出 `AssertionError`。原清理脚本只确认发信号成功，不能证明每个组成员已经停止。失败日志没有记录当次进程状态，因此仍需远端复核。

## 实现

保留组长令牌校验和单次组信号。由同一个清理进程读取 `ps -A -o pgid,stat`，只比较完整组号，不记录命令行或快照。目标组不存在或仅余僵尸成员时成功。其余成员仍可见时每隔 20 ms 重新确认，脚本最多检查 50 次，外层保留 2 秒清理等待上限。状态工具与等待使用平台绝对路径。

令牌或信号失败返回 125，状态检查失败返回 126，次数耗尽返回 124。外层超时同样报告清理失败。仅影响握手后未完成的一次性 Root 调用；正常结束不检查进程组、不干预后台服务。不改变 Shizuku、终端会话、公开字段或权限选择。

## 回归

`IsolatedShellCommandTest` 继续在 `cancelAndJoin()` 后立即读取真实进程状态，并在失败时打印目标状态。新增字段兼容性用例将生产参数交给真实的 Linux `ps`。procps 区分格式字段大小写，不能直接使用输出表头 `PGID,STAT`；Android Toybox 也支持小写。三个可控快照用例覆盖活跃成员与僵尸并存、相似组号、一次发信号、状态命令失败、缺少数据及长期未停止。原有握手前取消、并发隔离、下一次命令及正常后台服务回归保留。

```bash
./gradlew :app:testDebugUnitTest --tests '*IsolatedShellCommandTest'
```

设备验收：在 Android Root 环境确认取消和超时后的目标命令已停止，后续命令可执行，正常启动的后台服务仍保留。未将设备验收视为 JVM 结果。

[DONE]
