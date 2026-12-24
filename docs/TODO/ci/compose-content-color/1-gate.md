# 检查规则与验证

`PR Check` 的 `Fast checks` 对基线和锁定的合并候选读取 Git 对象，只处理 `app/src/main` 下新增或修改的 Kotlin 文件。没有目标文件时仍报告成功。文件内按函数、规则、组件、文案表达式和出现次数扣除既有诊断，行号变化不算新增。重命名按新路径检查。

## 需要修复

- `Surface`、`Scaffold` 等直接提供内容色的容器或 `LocalContentColor` 被写成 `Color.Unspecified`，包括 Elvis 表达式末端。使用容器默认配对或 `contentColorFor`，不清空父级前景。
- 根主题或独立组合树在缺少供色父级时直接沿用窗口的 `LocalContentColor.current`。普通文字位于裸 `setContent`、仅设置 `MaterialTheme`、透明表面或只画背景的普通布局时，在宿主明确正文角色。
- 普通文字或容器使用固定 `Color.Black` 或 `Color(0xFF000000)`。能识别直接声明的白色底面；其他有意固定配色应封装成语义明确的配色对，检查明暗两种背景。

## 只提示复核

普通函数内未直接看到供色父级的 `Text` 和 `ThemeText` 只发出警告，不阻断合并。已知控件、供色容器、显式样式和按钮颜色对象不要求使用主色。诊断写入文件注解与步骤摘要，执行失败或错误诊断由快速检查汇总阻断。

检查使用词法与括号作用域，不做 Kotlin 类型推导、跨函数追踪或像素对比。自定义包装、复杂表达式、动态壁纸、插件脚本和主题脚本仍需结合 Compose 回归及设备验收。字符串模板内部不展开。静态检查成功不代表所有背景均已通过视觉验证。

## 复现

```bash
python3 -B ci/script/check_compose_colors.py --base origin/dev --candidate HEAD
python3 -B -m unittest discover -s ci/test -p 'test_compose_colors.py'
```

回归覆盖多行与别名、独立组合树、普通标题、主题根、插件映射、按钮和样式、固定黑白配对、字符串和注释、同一诊断的新增次数与供色父级移除。

[DONE]
