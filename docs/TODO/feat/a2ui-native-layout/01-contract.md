# A2UI 原生叠层与组合表格

同步作者目录、Express、协议引用图、行状态、展开后的渲染契约与原生布局。验证旧卡片、重复行、悬空引用、非法父子关系及只读入口。

叠层按源码顺序绘制，起止边跟随布局方向。自定义浮层入口只接收展示组件。表格沿用列宽与固定表头，行内支持独立操作。

## Express 与协议

`Stack(children=[...])` 的大小由各层在父约束下的最大宽和最大高决定。声明靠后的组件绘制在前面。普通子节点靠上、靠起始边；用 `Layer(align=...,child=...)` 指定其他位置。`Layer` 只能直接放在 `Stack` 下，`align` 为字面量：

- 顶部：`topStart`、`topCenter`、`topEnd`。
- 中间：`centerStart`、`center`、`centerEnd`。
- 底部：`bottomStart`、`bottomCenter`、`bottomEnd`。

`Popover` 的 `trigger` 可省略；指定时是展示子树的组件引用，`label` 仍用作读屏名称和弹层标题。浮层只在卡片内打开。触发区不放嵌套操作，正文可放操作组件；入口和正文都不能嵌套其他 `Popover`。

`Table` 的 `rows` 与 `children` 二选一。前者继续接受绑定或计算得到的标量矩阵；后者只能直接引用 `TableRow`，每行 `children` 的长度必须等于表头列数。沿用最多 8 列、32 行、每列 64 至 480 dp 和可选的 80 至 480 dp 表体高度。旧版客户端不识别新增组件和入口，应在支持这些签名的版本使用新样卡。

```text
info = Popover(label="说明",trigger=Badge(text="详情"),child=Text(text="适合观测"))
tile = Stack(children=[Frame(minWidth=120,minHeight=76,child=Text(text="猎户座")),Layer(align="bottomEnd",child=info)])
root = Table(columns=["目标","状态"],children=[TableRow(children=[tile,Badge(text="就绪",tone="success")])])
```

原始组件图中 `child`、`trigger` 为静态 ID，`children` 为静态 ID 列表。它们共同参与引用、环路、深度、重复行状态与渲染节点预算检查。重复模板的行键不变时，重排不应把入口指到其他行。

## 验收

- `CardNativeLayoutTest` 检查九宫格与 RTL、父子关系、正文和入口权限、直接协议引用校验、重复行重排及两种表格。
- `CardNativeLayoutAndroidTest` 用于设备核对叠放位置、重复行浮层和表格按钮。另需实机检查窄气泡、横向滚动与表头固定、大字号以及悬浮聊天窗口。
- 本地 JVM 和隔离编译不能替代设备显示、读屏和触摸验收。

[DONE]
