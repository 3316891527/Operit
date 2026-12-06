# 二代设置页控件与市场复验

18:09 至 18:15 的真机反馈来自 `com.ai.assistance.operit.debug` `2.0.0+3`（versionCode 91）。工具执行台 `0.8.2` 和 TA 的小手机（OP2 安卓版）`1.6.6` 的设备原包均与市场登记的 SHA-256 一致。其他市场样本以反馈版本的发行包复验。

## Deepy 设置页

Deepy `2.12.59` 在首屏开始读取配置，随后读取状态和缩略图，并定时再次刷新。宿主清理渲染或点击会话后，原 IPC 调用从已清理的参数读取运行时类型，将 UI 识别成 `main`。原包回放重现了 `ToolPkg.ipc channel is not registered: deepy.cmd2`，后续请求进入了 UI 引擎的通道表。

IPC 现在在安装桥接时保留执行上下文和运行时类型。Native IPC 对省略的负载编码为 JSON `null`。二代页面在执行会话结束后更新状态时，由当前页面引擎通知宿主，在下一帧重绘。全页和弹窗绑定各自的引擎，销毁页面后解除绑定。`ToolPkg.getLocalDataDir()` 通过现有的 Kong 本机插件配置路径定位当前插件，供 Deepy 读取 `settings.json` 并在回执中核对目录身份。

## 控件及供应商设置

- `Slider` 读取 `min`、`max`、`value` 和 `divisions`。拖动和松手分别派发数值，支持禁用状态。量化值时按公式计算分段。
- `ScrollArea` 渲染内容插槽或子节点，支持横向和纵向。有界布局建立滚动视口，无界布局按内容测量。滚动状态用于计算滑块和轨道的位置。
- 公共访问的供应商在密钥栏显示认证说明与锁图标。参见[供应商设置](11_ai_provider_settings.md)。

## 工具执行台侧栏崩溃

工具执行台 `0.8.2` 的原包把 `screenDensity` 当作 DPI 再除以 160。Kong 和 Operit2 Android 宿主返回的都是 `DisplayMetrics.density`，即像素与 dp 的换算倍率。原包用计算出的面板高度渲染根 `ScrollArea`，请求尺寸可复算到真机报错中的 `396766 px`。原先的 `.height()` 在应用父容器上限前构造约束，这个高度超出了 Compose 的编码范围。

`ScrollArea` 在测量时先用父容器约束收敛显式宽高，再用 Compose 支持的范围编码视口。没有显式尺寸的无界轴继续按内容测量。有界滚动轴保留滚动。Android 回归用例请求同样的像素高度，检查视口尺寸，并滚动到起初不可见的末尾内容。

## 市场复验

| 插件 | 对应版本的复验结果 |
| --- | --- |
| 智能界面（标准）`0.1.6` | 在 `registerPublicApi` 调用 `ToolPkg.registerApi` 时中止登记，依赖跨包公开 API 与授权设计 |
| 通用 API 余额 Operit2 `2.3.0` | 原包登记 `main_sidebar_plugins` 和 `chat_input_menu_sections`。设备在校验聊天输入菜单入口时拒绝导入 |
| FMH Plus `1.5.8` | 设备在校验 `app_bar` 时拒绝导入。自动签到和启动代理使用 `ToolPkg.registerHostEventHook` |
| 温柔巡检 `1.0.0` | 原包在主脚本登记时调用 `ToolPkg.registerHostEventHook` 并中止 |
| 工具执行台 `0.8.2` | 原包首屏为 `ScrollArea`，Android 滚动待复验。原包回放还登记 `toolbox`，与已安装样本的真机登记结果需进一步对照 |
| TA 的小手机（OP2 安卓版）`1.6.6` | 原包生成 `Box` 首屏。`onLoad` 启动本地页面服务时，复现 `api.info is not a function`，调用入口为 `Tools.System.terminal.info()` |

## 验证

定向 Node 回归覆盖了会话结束后的 IPC、宿主重绘、页面释放、v1 页面和本机目录归属。Deepy 原包设置页使用隔离的宿主回执重放了首屏、延时刷新、选中鲸娘及自动重绘。独立主运行时使用文件工具替身，连续两次读取到配置并返回 `diskVerified: true` 和 `origDir: deepy_pet`。对话画布登记、Deepy 主题切换与 Zen 模型请求路由的原包回放通过。

本地 JVM 使用项目锁定的 Compose `1.10.4` 做测量对照。旧的 `.height()` 复现 `396766 px` 约束异常，修复后的请求在样本父容器内收敛到 `2696 px`。定向检查覆盖超大宽度、普通显式尺寸、无界布局和像素转换边界。

Android 构建与真机手势待验证。真机复验覆盖页面首次打开、切换宠物、调整设置、滚动、免 Key 栏位和退出后打开。

[DONE]