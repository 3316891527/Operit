# 二代设置页的副作用与主题

页面和弹窗使用现有 Compose DSL 执行上下文登记 `useEffect(key, setup, deps)`。依赖以 `Object.is` 比较。依赖变化、分支移除及上下文销毁时调用清理函数，最终释放时的 JavaScript 求值受运行时间限制。

宿主亮度和 Material 颜色随页面参数传入。Deepy 通过 `Modifier.getCurrent()` 读首帧主题，通过 `Modifier.subscribe()` 接收亮度与颜色的变化。订阅与页面上下文有相同的生命周期。

原包重放使用模拟 IPC 和计时器，设置页生成 `Box` 树，主题从浅色切到深色再切回浅色。真机验收覆盖设置页、切换应用主题、退出重进及设置保存。

[DONE]
