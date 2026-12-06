# Operit2 接口自检 ToolPkg

在仓库根目录打包测试插件。

```sh
(cd ci/fixtures/toolpkg-operit2-selftest && zip -j /tmp/operit2-compat-selftest.toolpkg manifest.json main.js checks.js)
```

在包含 Operit2 适配的 Kong 调试版导入归档，启用「Operit2 接口自检」和「Operit2 兼容检查」子包，调用 `run_checks`。可直接传入 `{}`，回执提供 `allPassed`、`passed`、`failed`、`skipped` 和 `checks`。每项检查包含 `id`、`status` 及失败或跳过原因。每次运行创建独立的插件临时目录，结束后删除该目录。图片注册使用合成的 1×1 像素。聊天检查读取列表，并通过无效参数验证写操作的拒绝路径。

默认执行 24 项检查，涵盖 `Tools` 和 `tools` 的公开方法、文件操作、图片注册、二进制加密、聊天及 TTS 查询。剪贴板正向检查需传入 `clipboard: true`，会把系统剪贴板改为固定的测试文本。

## 网络检查

在与 Android 设备共享回环地址的环境运行测试服务。如从电脑连接 Android，可用 `adb reverse` 转发到设备回环。

```sh
node ci/fixtures/toolpkg-operit2-selftest/fixture-server.cjs 18762
# 在另一终端为 USB 连接的测试设备转发端口
adb reverse tcp:18762 tcp:18762
```

传入 `{"fixture_port":18762}` 启用 HTTP、上传下载和网页链接检查。加上 `"browser":true` 会导航当前工具浏览器到测试页并读取快照和对话框状态。网页访问和浏览器用例需要 Android 的悬浮窗权限。合成服务只监听 `127.0.0.1`。

## 仓库回归

```sh
node --test ci/test/toolpkg_operit2_compat.test.cjs ci/test/toolpkg_operit2_selftest.test.cjs
```

仓库用例执行真实的 JS 版本分派和调用桥，使用宿主替身和真实的本机 HTTP 服务。Android 回归覆盖实际文件权限、WebView、系统剪贴板和聊天数据库。聊天排序及媒体解析的设备用例位于 `app/src/androidTest`。