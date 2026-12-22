---
repo: https://github.com/3316891527/Operit
branch: feat/ok-text-field
---

# 浮动标签输入框

统一全应用的描边表单入口，采用上沿浮动标签。基础输入、选区、输入法和滚动继续使用 Compose；不新建文本状态或公开脚本 API。普通填充式文本框和基础输入不属于本次迁移。

- [x] 替换三种签名，保留主题文字描边、只读、禁用、错误语义与调用方自定义样式。
- [x] 迁移调用和 Compose DSL 渲染模板，核对引用、调用参数和主题滑条分支合并范围。
- [ ] 核对深浅色、空值与焦点切换、输入法组合、密码遮罩、长文本滚动及无障碍状态。

## 组件与边界

`ui/components/textfield/OKTextField.kt` 提供 `String`、`TextFieldValue` 和 `TextFieldState` 三种内部入口。调用方继续持有原有状态，标签在聚焦或有内容时浮到上沿。只传 `placeholder` 不生成标签。保留 `shape`、`colors`、`textStroke` 和其他具名参数；状态式入口保留滚动、行限制、输入与输出转换及标签位置。

`OKTextFieldDefaults.kt` 提供 13 dp 圆角、15 dp 水平内边距与局部主题配色。`OKTextFieldDecoration.kt` 在聚焦时强调轮廓，静置时保留底色；错误、禁用、选区及光标颜色跟随传入的配色。上沿缺口只裁剪轮廓，带说明的表单按实测容器高度填色，不覆盖说明区。聊天输入栏等显式指定透明色或自定义形状的控件保留原有设置。

文字通过主题适配的 `BasicTextField` 编辑。Material 3 的 `DecorationBox` 和 `decorator` 继续负责标签位置、过渡、缺口测量及前后插槽，避免为长标签、双向文字和输入转换再维护一套排版规则。填充式 `ThemeTextField`、普通 `ThemeBasicTextField` 和脚本侧 `TextField` 协议不变。DSL 生成器仍读取 Material 3 的源签名，应用侧改用 `OKTextField`。生成器同步保留现有渲染器的 `ComposeDslTextFieldEchoGuard`，避免重新生成时丢失本地编辑回传保护。

## 回归范围

原有 253 处短名称匹配包括旧包装内部的 3 处 Material 调用；另有 2 处通过完整包名调用旧包装。实际迁移 97 个 Kotlin 文件、252 处业务调用，另移除 2 个未使用的导入。

- 设备用例 `OKTextFieldAndroidTest` 覆盖标签位置、占位提示、密码与选区、多行草稿、校验语义和明暗配色。用例源码不等于已执行。
- 真机核对密钥编辑弹窗的安全键盘、中文组合输入、中途切换焦点、图标点击与清空；搜索文件和编辑路径核对长文字横向滚动。
- 深浅色以及自定义主题下核对只读选择、禁用、辅助说明、RTL 和大字体。普通调用使用默认外观；对话输入栏、下拉选择、主题描边和嵌入式卡片检查显式样式。
