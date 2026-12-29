# ToolPkg 声明清单与适配顺序

这是开发用的静态对照，不向插件或市场增加能力字段。清单不替代[运行行为对照](index.md)和安装验证。不能据此更改宿主支持版本集合。

## 复现

在仓库根目录使用 Node.js 24、Git、tar 和锁文件指定的 TypeScript 5.9.3。第二个仓库只需包含 `ci/script/toolpkg_reference.cjs` 固定的提交，两个仓库都不执行样本源码。只在更新参考时调整该提交，并复核运行时对照的行为差异。

```sh
npm ci --ignore-scripts --no-audit --no-fund
node --test ci/test/toolpkg_sdk_inventory.test.cjs
node ci/script/toolpkg_sdk_inventory.cjs "$OPERIT2_REPO" > "$REPORT_DIR/sdk.json"
```

`OPERIT2_REPO` 是本地 Operit2 仓库，`REPORT_DIR` 为已存在的仓库外目录。Kong 的声明和渲染入口分别取自 `HEAD:plugins/examples/types` 和 `HEAD` 的 `ui/common/composedsl` 目录树，不读取未提交的实现。报告写明两端输入和编译器版本，CI 的声明回归不依赖外部仓库。生成报告不提交。

## 读报告

- `kong`、`v200`、`v201` 各含 `calls` 和 `definitions`。前者按具名可调用路径聚合全部重载，记录声明位置；合成签名标记为 `synthetic`。后者按文件和限定名记录类型别名、接口、类及枚举的无注释声明，供追查同名入参和结果的内容变化。
- 取全局声明中的可调用值和具名成员，并单列 `ctx`、`ComposeWebViewController`。不把 `tools` 别名、对象原型、动态键、全局对象和任意返回实例展开为独立入口。未枚举的实例方法需要查看对应类型定义。该步骤不是完整的类型检查。
- `comparisons` 按 Kong → 2.0.0、Kong → 2.0.1、2.0.0 → 2.0.1 生成。`onlyLeft`、`onlyRight` 表示只在一侧声明；`changed` 和 `same` 比较文本，忽略行号，保留重载顺序。参数名变化也可能产生差异；反之，同一签名引用的类型可能已经变化。没有同名声明不等于没有底层实现。
- `samples` 记录 `plugins/packages` 下两层目录中的每个清单、版本、主入口、主题数、已扫描文件数和直接调用。范围为 `src` 下非声明 TS/TSX 和根目录的 JS 主脚本。`usage` 按路径列出包 ID，每个包只计一次。支持泛型、可选链、字面量下标和 `tools` 别名；另外按单文件声明身份跟踪 `const { UI } = ctx`、`const { UI: View } = ctx` 和 `const ui = ctx.UI`，不跨文件传播。直接根名仍按拼写识别，其他别名、动态属性、间接调用或条件分支未解析，不证明运行必然依赖。无脚本包不能当作已兼容。

- `kongUiTree` 和 `renderers` 单列源码入口。以固定 Flutter `render_models.dart` 中的 `_composeNodeTypes` 为索引，在 Kong 生成表、额外渲染表与主分派的直接类型分支查找对应名称。值为 Kotlin 文件和行号，`null` 表示未定位到入口。这是针对现有源码格式的静态提取，不是编译分析；格式调整后应复核提取规则。

## 组件复核

固定参考的 2.0.0 / 2.0.1 具名 `ctx.UI` 路径分别为 109 / 110，Kong 对应渲染入口为 108 / 109。共同缺口是 `MediaStage`，本地 `voice_call` 有调用。参考宿主的 121 个登记名中另有 11 个不在 2.0.1 具名路径里：7 个有样本调用并已新增渲染入口，`AsyncImage`、`NavigationBarItem`、`Select`、`Table` 本轮未适配。不能把前 7 个加入声明分母，也不能忽略未声明但实际使用的入口。

修正 UI 常量识别后，`ScrollArea` 和 `FlowRow` 从各 2 个本地包变为各 9 个，`OutlinedTextField` 有 6 个，`Slider` 有 4 个。新增 26 个入口在样本中合计涉及 17 个不同包。`ctx.lazyItems` 见于 `change_review` 和 `character_cards`。这些是源码引用，不是市场频率或通过的插件数。脚本、Android 和整包验证分别见[第五阶段](index.md)。

## 第一次采样与决策

Kong `b9507e8b3` 的声明树与 Operit2 `e5b7d9ac2`：共 89 份声明文件、47 个本地样本清单、418 个样本源文件。按 `Tools`、`ToolPkg`、`ctx`、`ComposeWebViewController` 四个根统计，分别有 407、444、447 条具名可调用路径。二代 2.0.1 的 447 条中，104 条在 Kong 未找到同路径声明，263 条签名文本不同，80 条签名文本相同。**三类均不得计入已兼容数。**

1. 先核对归档形态和入口身份。`com.operit.moss_atelier` 只含二代主题和包图标，没有 `main`，只保留历史清单记录。纯主题包不在兼容范围，不计入验收或通过数量；混合包只评估非主题能力。按契约区分普通资源包与脚本包，继续拒绝缺失必需脚本的包。不能为通过安装检查而伪造空入口。
2. 路由或导航直接调用出现在 23 个不同样本中。先验证从注册到启动、缓存和重开均保留命名导出，再核对页面关闭、订阅与重绘。20 个样本直接调用 `ctx.useEffect`。复用既有服务要以行为对照为准。
3. 14 个样本出现 `ToolPkg.callDependency`，12 个出现 `ToolPkg.registerApi`，去重后共 15 个。跨包身份、授权和调用生命周期应共同设计，不能仅添加同名函数。两个二代快照之间还发现 10 个 WebView 控制器签名变化，必须分别验证同步和异步时序。

内部评估保留三个独立结论：契约是否允许、宿主是否实现、当前调用是否获准。后续标注每项证据属于声明、参考重放、Kong 重放、Android 设备还是完整发行包；缺证据保持未验证。需要、可选或可替换的能力关系仅用于讨论，实际对外发布依赖上游协商。

## 市场样本边界

[公开 ToolPkg 目录](https://static.operit.app/market/v2/lists/type/package/updated/page-1.json) 2026-12-26 UTC 的五页快照共 470 个不同条目，仅按 `latestVersion.apiVersion` 计，47 个为 2.0.0，22 个为 2.0.1。未标注的不据应用版本猜测。网络超时导致发行包静态样本不足，不能推算市场接口频次。本地源码统计与市场条目是两个独立集合。后续以发行包摘要和包内清单校对，再加入独立样本库。
