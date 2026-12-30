# 角色主题的原生外观接口

当前能力总览与后续接口建议见[能力与接口索引](theme_capabilities.md)。从零制作与查完整字段，请读 [JSON 与 JavaScript 制作手册](theme_authoring_guide.md)、[只读设置参数目录](theme_settings_reference.md) 和 [无外部素材入门工程](../../../plugins/examples/theme-script/starter/README.md)。本页保留协议概览。

`.oktheme` 同时携带原有主题参数、声明式外观、JavaScript 和绘图素材。主题属于角色卡或角色组，沿用草稿、预览、保存、放弃和重置；Android Compose 绘制原生界面，独立 QuickJS 实例计算外观数据。

主题页内的原生工作室提供配色、输入按钮素材、消息与头像和常用原生组件制作。没有提供任意页面重排、业务控件创建或场景树布局；素材替换保留原控件的点击、输入和无障碍行为。

## 制作流程

1. 在主题设置中选择角色卡或角色组，打开“基础 → 主题工作室 → 创作主题”。工作室使用原生全屏界面，编辑器外壳跟随当前应用的浅色、深色或系统模式，文字与图标使用配套内容色
2. 顶部保留“设计／源码／资源”三个工作区。“设计”区使用一条预览工具栏：左侧下拉选择聊天、常用组件、侧栏与顶栏场景，右侧切换浅深模式，并保留全屏与展开／收起。场景和部件选择相互联动。聊天标题位于顶部，消息靠下排列，输入区贴底；小预览满宽等比显示并可上下滚动，选中菜单及已接入的部件后按实际边界定位；全屏完整适配同一场景。预览可收起，没有自由拖拽分隔条。预览模式与编辑器外壳独立，聊天场景可选择经典或智能体，复用正式消息、顶栏、输入与经典设置条；侧栏共用展示布局与历史行，常用组件可打开真实弹窗和面板。预览使用固定数据且点击不触发会话业务，实际内容和窗口尺寸仍会影响画面
3. 打开部件选择页，通过分组侧栏和搜索选择 24 个通用区域、12 个独立动作按钮、当前版本的页面背景、可视化图标或全局排版与配色。只有容器提供图层；按钮、图标按钮及导航项提供其实际交互状态。全局字体、全局配色和图标不显示图层或状态页签。全局和区域排版均可设置浅深文字颜色，普通主题页字体窗口编辑同一份全局文字色；颜色跟随角色草稿保存和放弃。形状、字体等属性选项等分整行，最小触控高度 52 dp，较多选项换行展示
4. 所有颜色入口打开统一选色器，包含饱和度与明度、色相、透明度、ARGB、RGBA、预设颜色和素材图片点按取色。浅色与深色列独立保存。图标只有已绑定素材的模式才能编辑固定着色
5. “资源”区导入 PNG、JPEG、GIF、WebP、静态 SVG、TTF、OTF；支持网格和列表、搜索、图片/图标/字体分类、嵌套文件夹、重命名与移动。GIF 按源文件帧延时与循环次数播放，支持普通图片图层和图标，不可用作九宫格。素材标识保持不变，路径改动不破坏静态外观绑定；被静态外观引用的资源不能删除，文件夹只能在空目录时删除
6. “源码”区单独铺满工作区，编辑 `theme.json`、`manifest.json` 和清单指定的 JS 入口。支持行号、查找、JSON 字符串高亮、JavaScript 轻量语法高亮、JSON 格式化及脚本文件导入。源码区使用独立的浅深成对配色，数字、上下文名称、函数、注释和行号不受角色主副色影响。切换工作区或源文件前先校验并同步；解析失败保留未同步文本，不能应用或导出
7. 工程菜单编辑名称、ID、作者、版本、简介和许可，或载入森林/信纸模板。模板替换当前工程，撤销可恢复。撤销/重做最多保留 24 步，连续滑杆和数值调整合为一步，资源对象随历史恢复。场景、工程操作、源码文件、添加资源和添加图层使用统一的自定义锚定菜单，当前单选项显示选中标记；滑杆沿用项目的细轨圆形样式
8. “保存工程草稿”只保存所选角色的制作进度，下次进入继续编辑；“应用到角色草稿”验证浅深两套脚本结果后返回主题页，仍需点击主题页保存。关闭时可保存制作草稿或放弃本次修改
9. 工程菜单直接导出当前工程为 `.oktheme`，包括当前角色参数、布局、源码、资源和工程信息，不要求先应用。工作室“导入工程”只载入包内的脚本工程；完整主题的角色参数应用继续使用原有完整主题导入页。没有脚本工程的包在工作室中明确拒绝

可视化编辑保存在 `script.appearance`，默认源码同步返回它：

```js
module.exports = {
  apiVersion: 1,
  render(context) {
    return context.appearance;
  }
};
```

需要条件样式时在“源码”工作区编辑 JS 或导入源码。自定义 `render` 应显式合并需要保留的 `context.appearance`；可视化编辑不覆写自定义源码。TypeScript 由制作环境编译为 CommonJS JS，Android 不执行 TypeScript。

类型声明位于仓库根目录 `plugins/examples/theme-script/oktheme.d.ts`，合并基础外观的示例为 `plugins/examples/theme-script/minimal.ts`。在已安装 TypeScript 的制作环境中运行：

```sh
tsc --strict --target ES2020 --module commonjs --outDir dist plugins/examples/theme-script/minimal.ts
```

导入生成的 `dist/minimal.js`；分享的完整主题仍使用 `.oktheme`。`schema` 和 `apiVersion` 仅供机器校验，不是主题或产品的版本名称。

`main.js` 中的 `//` 和 `/** ... */` 是 JavaScript 注释。`@type {import("./oktheme").ThemeScript}` 为能读取同目录 `oktheme.d.ts` 的 TypeScript 语言服务提供类型信息。主题工作室将 JSDoc 当作块注释处理，补全依据是主题契约和当前文件的声明。运行时通过 `module.exports` 读取实际导出的配置和函数。

## 已接入的原生区域

- `background`：主界面与草稿预览的装饰，位于媒体背景上方、业务界面下方；声明填色或图层后普通内容承载面透明，工作区保持独立实色底面
- `userMessage`、`aiMessage`：双方 Cursor/Bubble 消息正文、宽度比例、文字样式和原生容器形状；包括现有宽窄布局和图片气泡路径。已有消息分片仍逐片绘制
- `userAvatar`、`aiAvatar`：消息头像尺寸、外形和装饰；不修改头像身份数据
- `composer`：Classic/Agent 输入容器，支持形状、填色、描边、尺寸、留白、图层和字体
- `composer.attachment.chip`：输入区与 Bubble、Cursor 消息共用的普通文件标签；支持圆角、直角、切角、排版、背景图层与 `chip.labelMaxWidth`。发送后保留点击预览，不显示移除按钮；图片、语音及失效提示保持原样
- `input`：Classic/Agent 真实输入外框的填色、形状、描边、留白与局部排版；其他业务表单与工作室自身表单不自动接入该部件
- `statusBar`：手机时间、信号和电量所在的系统顶部栏；支持背景填色、渐变、图层及背景透明度，图标只支持跟随主题、深色或浅色。实际内容、字体和尺寸由系统控制，与消息 `status` 独立
- `appBar`：主顶栏和聊天标题栏；不同入口保留各自的原生结构
- `navigation`、`navigationItem`：手机抽屉、平板侧边栏的内容及导航项，导航项传入选中状态
- `button`、`iconButton`：已接入适配器的常用 Material3 按钮、描边按钮、文字按钮、色调按钮及图标按钮；业务事件和交互源继续交给原生按钮
- `settingsCard`、`listItem`：设置首页的卡片和列表行、主题工作台卡片
- `dialog`：已接入适配器的常用 AlertDialog，支持容器形状、颜色、阴影、装饰和文字样式；自定义内容弹窗仍保留其自身内容布局
- `sheet`、`menu`：消息复制底部面板与消息菜单；不代表所有业务面板和菜单都已接入
- `attachmentMenu`、`modelMenu`、`chatSettingsMenu`：附件、Agent 模型选择及 Agent 聊天设置弹起菜单；三个区域分别编辑形状、描边、填色、图层和内容留白，并通过位置偏移移动整个菜单。附件的设备实时感知和技能与工具包子页使用同一个 `attachmentMenu` 容器
- `status`、`toolCard`：消息状态行与工具调用条

通用形状、颜色、尺寸和装饰由原生消费入口决定；明确设有颜色或自定义字体的业务内容仍保留其自身优先级。局部字体、文字色和形状以接入的实际内容区域为界。未接入的页面仍可继承全局 Material 色板和排版，不宣称任意布局能力。

## 外观数据

`Appearance` 包含数字 `apiVersion: 1` 和以下可选字段：

- `palette.light/dark`：36 个 Material 颜色 token。包括 primary/secondary/tertiary 的前景与容器、background/surface、surfaceVariant、inverse、error、outline、scrim、surfaceTint，以及 surfaceBright/surfaceDim 和五档 surfaceContainer；完整 token 名称以类型声明为准
- `textStyles`：15 个文字角色与 9 个语义文字位置的独立样式，支持字重与描边，完整列表见扩展说明
- `typography`：全局字体类别 `default/sans-serif/serif/monospace/cursive` 或 `asset:<素材标识>` 的 TTF/OTF 字体，字号比例 `scale`、行高倍数 `lineHeight` 、字间距 `letterSpacing` 和可选文字色 `color`；可选 `stroke: { color, width }` 独立控制文字描边，宽度为 `0..8 dp`。区域省略时继承上级，`width: 0` 可单独关闭，不影响气泡边框。
- `surfaces`：24 个通用区域、12 个独立动作按钮和 当前版本的页面背景的局部外观，仅接受已声明目标及兼容键
- `icons`：原生按钮、导航项和文件标签的图像绑定，只替换图像
- `modes.light/dark`：按模式覆盖 `surfaces/icons/typography/textStyles`。未声明的部件保留公共外观；声明的单个部件以完整局部对象替换公共部件，局部对象中未指定的字段使用模型默认值。模式展开后才传入脚本，脚本返回的模式覆盖也按当前模式展开

共享结构包含以下字段，工作室按实际消费显示控件：背景不展示描边，头像不展示文字样式，固定尺寸部件不展示最小高度，圆形不展示半径。当前能力边界见[区域与工作室属性](theme_authoring_guide.md#surfaces)。原生边框与装饰只绘制一次，描边位于形状内侧。

共享字段：

- `shape`：`rounded/cut/circle` 和 `radius`；圆角/切角 `0..128 dp`
- `fillColor/contentColor/strokeColor/strokeWidth`：底色、前景色、描边；宽度 `0..16 dp`
- `elevation/minHeight`：阴影 `0..24 dp` 和最小高度 `0..256 dp`
- `padding`：`start/top/end/bottom` 各 `0..48 dp`，与原有内容内距叠加；背景必须保持零内距
- `popupOffset`：只用于三个聊天弹起菜单，`up/down/left` 各 `0..256 dp`，默认零；纵向按 `down - up` 计算，向左是物理方向，不提供 `right`。偏移移动完整容器及命中区域，按当前窗口和实际菜单尺寸限制范围；内容留白仍使用 `padding`。工作室的上下滑杆与数字输入互斥，归零后解锁另一方向；既有双向数值按净位移编辑
- `textStyle`：与全局排版同结构的局部排版；字号比例 `0.5..2`，行高倍数 `0.8..2`，字间距 `-2..8 sp`
- `placeholder`：只用于聊天的 `input` 区域。省略或 `null` 使用原有的普通聊天或工作区提示，空字符串 `""` 明确隐藏提示，其他字符串原样显示。工作室的“输入文本区域 → 外观 → 占位文本”可编辑此值，清空是有效设置，“恢复默认提示”移除自定义文字；沿用浅深色模式、角色草稿和主题导出导入流程
- `size`：只用于头像，`16..96 dp`
- `messageWidth`：只用于消息，为现有最大宽度的 `0.3..1` 倍
- `layers`：绘图、纹理和九宫格图层
- `opacity`：整个部件的制作透明度 `0..1`，与区域背景不透明度独立
- `chip.labelMaxWidth`：仅文件附件标签可用，48–240 dp，默认 80 dp
- `menuIndicator`：仅 `composer.attachment`、`composer.settings` 使用。`rotationDegrees` 为 −180…180，0 禁用图标旋转。`ring.width` 为 0–4 dp，0 关闭展开光圈；`startColor` 和 `endColor` 可指定渐变，见[示例](theme_authoring_guide.md#composer-attachments)
- `states`：`pressed/focused/selected/disabled/error` 的颜色、描边宽度及透明度覆盖。未指定的颜色和宽度继承默认外观；状态透明度与部件透明度相乘。按钮与图标按钮的颜色、正文和装饰共享原生交互源；工作室只为实际可预览的部件显示状态编辑

未配置的字段使用原有主题参数和组件默认值。现有自定义文件字体、玻璃、媒体背景、图片气泡与布局仍可组合使用；具体消息已有文件字体设置时保留它的行为。

`statusBar.contentColor` 省略时，应用浅色主题显示黑色图标，深色主题显示白色图标。工作室的深色和浅色选项分别保存黑色和白色，脚本颜色按相对亮度小于 0.5 选择深色图标，否则选择浅色。`opacity` 同时控制填色、渐变和图层，图标独立显示。绘制自定义状态栏时，页面内容在状态栏下沿开始绘制，透明像素显示主题根背景。编辑预览用相同方式合成草稿背景，显示固定的时间、信号与电量样例。

新应用读取不含 `statusBar` 的旧主题保持原行为；旧应用会因未知区域拒绝含该目标的工程，不承诺旧应用识别新增目标。状态栏配置不扩展到底部导航栏。

## 按钮素材

`icons` 的键包括 `composer.settings/attachment/microphone/send/stop/fullscreen/queue/expand`、`appBar.back/menu/workspace/floating`、`navigation.item` 和 `composer.attachment.chip.file`，共 14 个绑定。文件图标仅在源码中绑定，不属于动作按钮。

每个值要求 `asset` 引用已声明的素材标识，可设 `size: 8..64 dp`、`opacity: 0..1` 、`useContentTint` 和 `tintColor`。`tintColor` 为固定 ARGB 着色，显式设置时优先；未设置固定色时，`useContentTint: true` 使用原按钮当前前景色，适合单色图标；两者均未设置时保留素材本色。一个通用 `navigation.item` 绑定会统一替换所有导航项图像。

附件、录音、发送和停止接入两种输入风格；输入设置与展开菜单位于 Agent。队列、展开、全屏等绑定只在原本存在该操作的入口出现，不凭空增加按钮。

## 图层和透明度

图层支持 `rect/ellipse/line/image/nineSlice`，可设 `id`、归一化 `bounds`、`opacity`、`placement` 和 `state`。

`bounds.x/y/width/height` 默认 `0/0/1/1`，`x/y` 在 `-1..1`，宽高在 `(0,1]`。图层平移保持尺寸，超出容器的部分裁剪。`placement` 为 `background/foreground`，默认背景：原生材质底色、背景图层、原生正文、前景图层与描边依次绘制。前景层不要遮挡正文。

`state` 为 `always/pressed/focused/selected/disabled/error`。按下和聚焦由原生指针与焦点更新；导航项传入选中状态，按钮传入启用状态；只有明确传入错误状态的消费入口显示错误层。其余入口只显示它们实际提供的状态，不把这些值解释为任意业务条件，也不逐帧执行 JS。

绘图层至少设置 `color` 或 `strokeColor`，描边 `0..16 dp`、圆角 `0..128 dp`。`line` 连接区域左上与右下，最细为一个物理像素。图片层要求 `asset`，不能配置绘图颜色；`fit` 为 `fill/fit/crop/tile`，`alignment` 为 `center/top/bottom/start/end`，起始与结束侧随布局方向解释。`sampling` 为 `smooth/nearest`，最近邻关闭位图缩放滤波；`blur` 为 `0..8 dp`，非零值要求 Android 12 或更新系统，低版本明确拒绝。平铺与采样由原生绘制消费。九宫格仅接受位图，`slices.start/top/end/bottom` 是原图像素，切片必须留出非空中心；四角保留，边和中心按目标尺寸拉伸。

所有装饰都乘以区域原有背景透明度；背景使用 `background_image_opacity`。区域透明度为零时装饰不可见，正文保持原透明度行为。Cursor 助手背景默认透明，需要提高原有助手背景不透明度才能看到装饰。原生材质已经绘制的底色不在装饰层重复绘制。 `fillColor` 的 alpha 只影响容器填色，图层仍使用区域原有透明度；制作图片边框时，可以将底色设为 `#00000000`，并保持对应区域不透明度大于零。

六位颜色为 `#RRGGBB`，八位颜色为 Android `#AARRGGBB`。

## 像素主题制作

像素风消息框和输入框可以用位图九宫格保留边角与细边，再结合部件留白、宽度、透明度和图层。像素按钮通过图标绑定替换，风景背景沿用媒体背景或背景图层，像素字体可在工作室资源中导入 TTF/OTF，再绑定到全局或局部排版；原有文件字体设置仍可使用。

这些能力承载主题的外观，页面结构仍由当前 Android 原生布局决定。制作需要原始图片、字体文件及九宫格切片参数；工作室提供最近邻采样，九宫格与普通位图均使用该采样设置。像素图在非整数目标缩放与不同屏幕密度下的排布仍需确认，最近邻不会自动将所有部件尺寸对齐到整数像素。

## 脚本上下文与执行限制

同步 `render(context)` 返回可序列化外观对象。`context` 及内部对象在模块加载前冻结，包含：

- `apiVersion`、实际生效的 `mode: light/dark`
- `appearance`：制作工程或导入包按当前模式展开的基础外观，传入时不再保留 `modes`
- `colors`：将基础外观的当前模式色板应用到原生主题后生成的完整 36 个颜色 token
- `settings`：当前角色/草稿的 strings、booleans、ints、floats；排除 `_uri`、`_path` 资源位置和 `custom_chat_title`
- `viewport`：只读的 `widthDp`、`heightDp`、`widthSizeClass`、`density`、`fontScale`；分类界线为 600/840 dp，详见[窗口环境](theme_viewport.md)

聊天内容、角色资料和工具配置不进入上下文。不提供 `require`、DOM、网络、定时器、文件读写、工具调用或 Java 桥；加载源码前移除 `NativeInterface`。每次求值创建独立实例。

Promise、循环引用、未知字段、非法数值和不支持的机器版本产生诊断。脚本、参数、模式和宿主窗口环境变化触发求值；草稿预览使用短暂防抖。错误记录日志并显示提示，不改写已保存参数。

容量与执行预算：

- JS 64 KiB，外观结果 128 KiB，独立脚本清单 64 KiB，JSON 深度最多 16 层
- QuickJS 16 MiB 内存、256 KiB 原生栈，模块加载、`render`、`message.textDecorators` 与 `message.adornments` 分别最多 100 ms
- 最多 96 个图片与字体素材，单个最多 8 MiB，源码与素材总计最多 64 MiB
- 位图总预算 41,943,040 像素，单张也受同一上限约束，所有部件合计最多 128 层
- 单 SVG 最多 512 KiB、2048 节点、24 层；允许静态形状、路径、分组、渐变与裁切，禁用脚本、事件、动画、外部资源、样式表、DOCTYPE 和 ENTITY

完整 `.oktheme` 根清单最多 17 层，脚本工程与结果最多 16 层。完整包另限 64 个 ZIP 条目，与 96 个素材 ID 分别计算；具体层级与资源限制见 [完整制作手册](theme_authoring_guide.md#limits)。

## 聊天正文文字装饰器

在主题入口的 `module.exports` 增加可选 `message: { textDecorators }`。宿主在 `render(context)` 后调用该函数，传入同一份冻结的 `context`。函数同步返回规则数组，也可返回 `[]`。对象方法、`function` 声明和 `const` 箭头函数均可使用。主题作者可在工作室的聊天场景查看浅深色效果。完整示例见 [message-text-decorators.js](../../../plugins/examples/theme-script/message-text-decorators.js)。

| 字段 | 规则 |
| --- | --- |
| `name` | 唯一规则名，以字母开头，最多 64 个 ASCII 字母、数字、下划线或连字符 |
| `type` | `userMessage` 选择用户的普通文本，`aiMessage` 选择 AI 的可见 Markdown 正文 |
| `match` | JavaScript `RegExp` 对象、单个 Markdown 选择器，或包含 `anyOf` / `allOf` 的 Markdown 组合 |
| `style` | 至少填写一个局部样式属性 |
| `priority` | 可选 32 位整数，默认 `0`。优先级较高的规则覆盖自己声明的属性。同优先级时后声明的规则优先 |

`style` 支持 `color`、`colorGradient`、`backgroundColor`、`family`、`scale`、`weight`、`letterSpacing`、`stroke`、`fontStyle`、`underline` 与 `strikethrough`。`underline` 和 `strikethrough` 接受布尔值。`true` 画线，`false` 关闭命中段内的相应线条。沿用主题的 RGB/ARGB、内置字体或 `asset:<ID>`、`0.5..2` 倍字号、`1..1000` 字重、`-2..8 sp` 字间距和 `0..8 dp` 描边宽度。`fontStyle` 可填 `normal` 或 `italic`，`stroke.width: 0` 关闭命中区的文字描边。省略或填 `null` 的样式属性继承下层。行高由段落排版控制。

`colorGradient` 复用[主题渐变结构](theme_foundation_extensions.md#渐变)，支持线性和径向。`color` 与 `colorGradient` 共享前景属性，同一条规则不能同时填写非空值。重叠时由优先级最高且声明了前景的规则决定纯色或渐变，只修改底色、字形或描边的规则不改变前景。渐变按连续命中片段在每个显示行上的实际排版边界计算，换行后重新开始，不按整个气泡取色。

正则在宿主用 RE2/J 编译和匹配，接受 `gimsu`。`i`、`m`、`s` 分别控制忽略大小写、多行锚点和点号匹配换行。所有非空、不重叠的命中都会应用，`g` 可省略，Unicode 由宿主处理。编写时使用 [RE2 语法](https://github.com/google/re2/wiki/Syntax) 与 JavaScript `RegExp` 共用的写法，前后向断言、反向引用、`y` 等语法或标志会报告规则错误。RE2/J 对字符类、锚点和 Unicode 转义的解释可能与 JavaScript 引擎不同。

Markdown 选择器在 `aiMessage` 的可见文字上匹配。`{ markdown: "emphasis" }` 匹配斜体强调。`{ markdown: "heading" }` 匹配所有标题，可附加 `level` 指定 1 至 6 级。其他块级选择器包括 `paragraph`、`blockquote`、`listItem`、`definitionTerm`、`definitionDescription` 和 `footnote`。块容器的语义与正文段落、标题和行内语义重叠。行内选择器包括 `emphasis`、`strong`、`underline`、`strikethrough`、`highlight`、`subscript`、`superscript` 和 `link`。`underline` 匹配显式下划线语法。链接默认画出的下划线可通过 `link` 命中后调整。

`{ anyOf: [...] }` 匹配各选择器的并集，`{ allOf: [...] }` 匹配交集。同一条规则的重叠范围合并为一次命中。组合接收 1 至 24 个单个 Markdown 选择器。例如 `allOf: [{ markdown: "heading", level: 2 }, { markdown: "strikethrough" }]` 只匹配二级标题中已有删除线的字。为整段二级标题加删除线时，使用 `match: { markdown: "heading", level: 2 }` 和 `style: { strikethrough: true }`。

用户文本以空行分段，AI 以渲染后的标题和正文段落为块。跨块引号分开匹配，行内代码和公式占位保留原有样式。表格单元格、代码块、卡片和界面固定标签由各自渲染器处理。流式正文只对尚无缓存结果的块发起后台匹配。

每次主题求值最多收集 24 条规则。单条表达式限 384 个 UTF-16 单元、512 条 RE2/J 指令，并限制源码中计数重复的展开规模。单块最多匹配 8192 个 UTF-16 单元，每条正则最多查找 128 次，每块按规则优先顺序收集至多 256 个命中。超过块长度预算的正文使用原有样式。这些限制同时适用于主题工作室预览。

## 消息附加文字

`message.adornments(context, msg)` 声明非交互式的原生文字、容器和形状，`message.textDecorators(context)` 修饰已有正文，两者可单独使用，也可同时导出。工作室在源码页编辑，聊天场景用样例消息预览，不读取聊天记录。可直接导入 [message-adornments.js](../../../plugins/examples/theme-script/message-adornments.js)。

```js
module.exports = {
  apiVersion: 1,
  render: context => context.appearance,
  message: {
    adornments(context, msg) {
      return [
        { id: "receipt", type: "text", target: "userMessage", position: "innerSide",
          gap: 6, alignment: "bottom", text: msg.replyState({ sent: "已发送", read: "已读" }) },
        { id: "clock", type: "text", target: "aiAvatar", position: "bottom", gap: 3,
          text: msg.aiState({ idle: msg.messageTime(), thinking: "思考中", writing: "输入中" }) },
        { id: "stats", type: "text", target: "aiMessage", position: "bottom", alignment: "start",
          text: msg.text`${msg.roleName} · ${msg.totalTokens} tokens · ${msg.tps} TPS` }
      ];
    }
  }
};
```

`msg` 构造绑定，不是当前消息。固定文字写 `text: "已读"`，单个绑定写 `text: msg.roleName`。组合多段内容时用 JavaScript 原生标签模板 `msg.text`，反引号紧跟标签。普通模板字符串或 `+` 会尝试立即转成字符串，绑定不允许这种转换。标签内还可以插入脚本算出的字符串、数字和布尔值。

宿主在主题求值时取得模板，显示每条消息时再选择分支、格式化和拼接，不为新消息、流式增量或时钟刷新重跑 JS。启用主题即可显示旧消息已保存的数据，不写回历史，不更改发送内容、模型上下文或消息信息开关。缺少必要数据、分支未声明或结果为空时整条附加文字隐藏，不残留单位和间距。

### 锚点、间距与样式

- 同步返回最多 12 个根节点的数组。每个根节点必填 `id`、`type`、`target` 和 `position`。独立的 `type: "text"` 与嵌入容器的文字都需要 `text`。`id` 标识模板而非聊天记录，数组内唯一，以英文字母开头，仅含英文、数字、下划线和连字符，最多 64 个字符
- `userAvatar`、`aiAvatar` 支持 `top`、`bottom`；`userMessage`、`aiMessage` 还支持 `innerSide`、`outerSide`。这四个 `target` 与 `surfaces` 的区域名一致。头像未显示时不创建头像，也不为它留位置
- 两侧都在气泡外。普通从左到右的布局中，`innerSide` 在用户气泡左侧、AI 气泡右侧，`outerSide` 正好相反。左右随布局方向镜像。两侧 `alignment` 可用 `top`、`center`、`bottom`，上下方可用 `start`、`center`、`end`，默认均为 `center`
- `gap` 预留 0–32 dp，`offset: { x, y }` 各为 −24 至 24 dp，默认都是 0。正 x 向右、正 y 向下。局部偏移受可用空间限制，不是屏幕坐标。多个同侧组件按声明顺序排列，文字空间不足时单行省略；分片消息顶部跟首个气泡片段，底部和侧面跟末个气泡片段
- 文字的 `style` 可选。`fontSize` 为 6–32 sp，默认 11；`weight` 为 1–1000 的整数，默认 400；`letterSpacing` 为 −2 至 8 sp，默认 0；`fontStyle` 为 `normal` 或 `italic`。`color` 用 `#RRGGBB` 或 `#AARRGGBB`，默认取主题次级前景色；`opacity` 为 0–1，默认 1
- 每个表达式最多 33 段，每个文字节点连同状态分支合计最多 96 段、256 个字面 UTF-16 代码单元，解析后的显示上限为 1024 个。文字不响应点击，不参与正文选择

### 只读时间和统计

`msg.messageTime()` 显示消息记录时间，`msg.sentAt()` 是本轮请求发出时间，`msg.completedAt()` 是原生生成时间使用的完成时间，中断也可能记录该值。`msg.currentTime()` 才是当前时间，多条消息共用时钟。在当前时间绑定中，秒级格式和 `iso` 按秒更新，其余按分钟更新。

四个方法参数相同，如 `msg.sentAt("HH:mm:ss", "Asia/Shanghai")`。格式可用 `HH:mm`、`HH:mm:ss`、`hh:mm a`、`MM-dd HH:mm`、`yyyy-MM-dd`、`yyyy-MM-dd HH:mm:ss`、`iso`，默认 `HH:mm`。`iso` 输出带偏移的 ISO 8601 时间。时区默认 `system`，可传系统识别的 IANA 标识或 `UTC`。错误格式和时区会产生诊断。

`msg.roleName` 取该条 AI 消息记录的角色名。模型和服务为 `msg.modelName`、`msg.provider`。`msg.inputTokens`、`msg.outputTokens`、`msg.cachedInputTokens` 分别代表输入、输出和命中缓存的输入量。`msg.totalTokens` 只加输入和输出，`msg.cacheHitRate` 显示缓存占输入的百分比。`msg.tps` 用输出量乘 1000 除以输出毫秒数，保留一位小数。`msg.waitDuration`、`msg.outputDuration` 复用原生耗时格式。

### 只读状态分支

状态方法接收对象，由宿主选择文案，不能用它获取实际状态值再写 `if`。分支可写固定文字、绑定或 `msg.text` 模板，不能再嵌套状态选择器。主题拿不到草稿、消息正文、思考原文、工具参数、结果和错误详情。

- 用户消息和头像：`msg.userState({ idle, draft, queued, sending })`。`draft` 表示有未发送的文字或附件，不等于正在打字。只有当前会话最新用户消息使用实时状态；同时满足时依次显示发送、草稿、队列、空闲
- AI 消息和头像：`msg.aiState({ idle, processing, connecting, thinking, writing, executingTool, processingToolResult, summarizing, executingPlan })`。只标记当前活跃回复，按宿主处理阶段和流式结构判断，不用提示语猜测。历史消息使用 `idle`。没有对应消息或头像时不凭空新增锚点
- 用户消息和头像：`msg.replyState({ sent: "已发送", read: "已读" })`。`read` 只是同一请求已观察到 AI 开始回复的视觉提示，不表示实际送达、阅读或生成成功。历史按同会话已有请求时间关联，不凭相邻位置或完成时间判断。无法关联时不显示

### 容器、形状与占位

同一个 `text` 可以直接挂在头像下，也可以成为 `row` 或 `column` 的子节点。只有最外层声明 `target`、`position`、`alignment`、`gap`、`offset`。下面的状态行由头像下方的一个 `column` 挂载，星形路径和文字水平排列，渐变线与上一行等宽。完整示例见[星轨](../../../plugins/examples/theme-script/message-adornment-layout.js)。

```js
module.exports = {
  apiVersion: 1,
  render: context => context.appearance,
  message: {
    adornments(context, msg) {
      const ink = context.colors.onSurface;
      return [{
        id: "badge", type: "column", target: "aiAvatar", position: "bottom",
        gap: 4, spacing: 3, alignItems: "center",
        style: { radius: 6, fillColor: "#187A99B0" },
        padding: { start: 5, end: 5, top: 3, bottom: 3 },
        children: [
          { id: "info", type: "row", spacing: 3, children: [
            { id: "star", type: "shape", shape: "path", width: 10, height: 10,
              pathData: "M12 1 Q13 11 23 12 Q13 13 12 23 Q11 13 1 12 Q11 11 12 1 Z",
              style: { color: ink } },
            { id: "state", type: "text", text: msg.aiState({
              idle: msg.messageTime(), thinking: "思考中", writing: "输入中"
            }) }
          ] },
          { id: "rule", type: "shape", shape: "rect", width: "matchParent", height: 1,
            style: { gradient: { stops: [{ offset: 0, color: ink }, { offset: 1, color: "#00000000" }] } } }
        ]
      }];
    }
  }
};
```

**排列。** 只有 `row` 和 `column` 接受必填的 `children` 数组。两者按内容收紧，不会占满聊天宽度。`alignItems` 决定内部交叉轴对齐，默认 `center`。`row` 按阅读方向横排，支持 `top`、`center`、`bottom`；`column` 竖排，支持 `start`、`center`、`end`。它与根节点相对锚点的 `alignment` 相互独立。

- `spacing` 为相邻可见子节点之间的统一间距，0–32 dp，默认 0。`padding` 复用 `Insets`，四边分别是 `start`、`top`、`end`、`bottom`，各 0–48 dp，默认 0
- `{ id: "space", type: "spacer", size: 6 }` 只能出现在容器内，不接受样式。`size` 为 0–64 dp，横排占宽，竖排占高。占位也是子节点，两旁仍会分别计算 `spacing`
- 容器 `style` 支持 `fillColor` 或 `fillGradient`、`radius`、`strokeColor`、`strokeWidth`、`opacity`。整体透明度作用于背景和内部内容。未设置背景时容器透明
- `id` 只需同级唯一。一次 `adornments` 求值最多返回 12 个根节点，所有根和后代合计最多 48 个节点，单个容器最多 12 个直接子节点，容器最多嵌套 3 层。这不是整个 JS 文件的对象数，也不按聊天记录重复计数。函数、绑定、状态分支和路径指令不计入节点数

**图形。** `type: "shape"` 的 `shape` 为 `rect`、`ellipse`、`circle` 或 `path`。`circle` 只用 `size` 指定直径，0.5–128 dp。其余三种使用 `width` 和 `height`，分别为 0.5–256 dp 和 0.5–128 dp，绘制时受实际槽位约束。`rect` 可用 `style.radius` 做圆角，细矩形即可用作横线或竖线。

- 图形的 `style.color` 与 `style.gradient` 互斥，容器的 `fillColor` 与 `fillGradient` 互斥。两者复用主题的线性和径向渐变。`radius` 为 0–64 dp，`opacity` 为 0–1。描边宽 `strokeWidth` 为 0–16 dp，声明 `strokeColor` 时默认 1 dp
- 图形至少需要填充或有效描边。例如 `style: { color: "#22C55E" }` 是实心，`style: { strokeColor: "#22C55E", strokeWidth: 1 }` 是空心。两者也可同时使用
- 图形为 `column` 的直接子节点时可指定 `width: "matchParent"`，为 `row` 的直接子节点时可指定 `height: "matchParent"`。它只匹配其他可见内容决定的交叉轴尺寸，不含父容器内边距；另一轴仍用数字。不能用于根节点、圆形、文字或容器
- 未匹配的文字和空容器不占间距。没有能独立确定尺寸的可见内容时，单靠 `spacer` 和 `matchParent` 图形不会撑起背景、内边距或外部间距。独立尺寸的图形不跟随相邻文字隐藏，例如示例中的星形；需要整组随状态隐藏时，使用状态文字和自适应分割线组合

**局部路径。** `shape: "path"` 使用 `pathData` 描述 SVG 路径数据，不是 SVG 文档或 JS 绘制回调。以 `M` 或 `m` 起笔，支持 `M L H V C S Q T A Z` 及其小写形式。`viewport` 默认为 `{ width: 24, height: 24 }`，显式指定时两项均为正数。路径等比缩放并居中，越界部分裁剪，描边宽度使用 dp。宿主在主题加载时复用相同路径，不对每条消息重新解析。

不另设路径字符数、指令数或所有路径指令总量的上限，仍适用脚本、求值结果和执行资源的通用限制。复杂矢量在长列表中仍有绘制成本，可在工作室预览后用实际聊天滚动检查流畅度。

## 文件与分享码

新导出的完整主题根清单固定 `format: "oktheme"`、`schema: 1`，继续包含 `name/author/config/layout`；可选 `script` 保存如下对象：

```json
{
  "apiVersion": 1,
  "entry": "assets/scripts/main.js",
  "assets": { "send": "assets/icons/send.svg", "bodyFont": "assets/fonts/body.ttf" },
  "studio": {
    "id": "sample_theme",
    "name": "示例主题",
    "author": "作者",
    "version": "1.0.0",
    "description": "原生主题工程",
    "license": "CC BY 4.0",
    "folders": ["assets/icons", "assets/fonts", "assets/images/empty"]
  },
  "appearance": {
    "apiVersion": 1,
    "icons": { "composer.send": { "asset": "send", "useContentTint": true } },
    "surfaces": { "composer": { "shape": { "type": "rounded", "radius": 24 } } }
  }
}
```

资源路径保留 `assets/` 下的相对文件夹层级，源码入口必须是 JS。路径总长最多 160 字符、含根目录最多 10 段、单段最多 96 字符；允许中文、字母、数字、空格、下划线、连字符和扩展名用的点，首字符不能为空格或点，拒绝绝对路径、点路径、连续点、尾随空格/点、反斜杠和重复分隔符。文件不能同时成为其他资源或工程文件夹的父路径。

`studio` 保存制作元数据：可选 ID 最多 96 字符且以字母开头，仅用字母、数字、点、下划线与连字符；名称/作者各 128 字符、版本 32、简介 2048、许可 8192；最多 96 个不重复的合法文件夹。空目录依靠清单保存，不增加 ZIP 条目。

导出原样保留工程中的源码与资源路径，普通角色媒体使用独立分配的 `assets/role-media/` 文件名，避开工程已占用的文件/目录。重新导入仍使用同一层级。素材 ID 与路径分离，脚本和外观按 ID 引用素材，不分享设备私有位置。完整清单最多 192 KiB；参数分享码解压上限仍为 64 KiB。

参数码使用 `format: "oktheme-params"`、`schema: 1`，链接为 `oktheme://theme/import?schema=1&encoding=zlib-base64url&data=...`；仍接受裸编码正文。参数码不携带脚本和素材，也不删除接收角色现有外观。

已发布的 `operit-theme-v1`、`operit-theme-params-v1` 和 `operit://theme/import?v=1` 按各自明确格式读取，不再输出这些名称。新包不使用带品牌的版本名称。旧应用不认识新格式时会报告不支持。

完整包按完整替换语义应用，没有 `script` 就移除目标原有自定义外观。导入预览只使用缓存；确认后写私有资源束，再将引用保存到目标角色。取消和失败清理暂存，复制角色及应用到全部角色继续使用现有引用规则，最后一个持久引用移除后清理共享资源。

## 验证入口

JVM 用例覆盖格式与机器 schema、旧文件/链接兼容、模式/状态继承、字体声明与图像类型约束、部件页签能力、目录边界、资源归档与引用清理，由 `Android Tests` 工作流执行。`ThemeScriptAndroidTest` 另含模板、原生求值、冻结上下文、执行预算和 SVG 用例，需要 Android 条件；独立 Android Tests 工作流运行 JVM 回归；PR Check 按改动范围编译仪器代码，不执行设备用例。

手机操作先读 [16 场景验收指南](theme_acceptance_checklist.md)。完整操作与可填写结果见 [主题回归记录](../../TODO/feat/theme-script-api/03-verification.md)。实现和静态核对不等于 Android 界面验证通过。

当前聊天控件行与工作室共用展示入口，图标槽包含 `appBar.menu`、`appBar.floating` 和 `appBar.workspace`。重构前的 `appBar.history` 已从此开发协议移除；开发工程请更新对应绑定。


## 独立动作按钮容器

自定义主题现在可以在 `surfaces` 中以动作图标同名标识声明完整按钮容器：`composer.settings`、`composer.attachment`、`composer.microphone`、`composer.send`、`composer.stop`、`composer.fullscreen`、`composer.queue`、`composer.expand`、`appBar.back`、`appBar.menu`、`appBar.workspace`、`appBar.floating`。

`surfaces[id]` 管理填充、内容色、形状、边框、内边距、前后景图层、透明度和交互状态；`icons[id]` 管理图像、尺寸、透明度和着色。两者分别保存。未声明独立容器时继承共用 `iconButton`；开始编辑时复制当前继承样式为独立声明。恢复共用外观只清除当前明暗模式的该按钮容器，保留另一模式和图标素材。

编辑器为每个按钮开放外观、图层、状态三个页签。按下、聚焦、选中和禁用状态使用实际按钮交互。经典与 Agent 输入区的自绘按钮、两种 Agent 外观、全屏入口和顶栏入口均接入，预览使用相同组件。发送、停止、排队和录音通过当前动作标识分别读取样式；原有业务回调及启用条件保留。

包含独立按钮容器声明的主题需要支持此扩展的应用版本；既有主题及图标素材声明保持可用。

## 渐变与页面、文字目标扩展

全局背景的存储标识继续使用 `background`。页面独立背景、原生渐变和全局排版中的独立文字目标已接入共享协议与工作室。字段、坐标、模式继承和完整目标列表见[扩展说明](theme_foundation_extensions.md)。
