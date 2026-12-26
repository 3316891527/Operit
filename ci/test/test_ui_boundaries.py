"""生产源码方向约束：检查真实代码中的应用 UI 包引用，不把 AndroidX UI 算入。"""
from __future__ import annotations

import re
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "ci/script"))
from check_compose_colors import tokenize

BASE = "com.ai.assistance.operit"
PREFIX = BASE + ".ui."
APP = ROOT / "app/src/main/java/com/ai/assistance/operit"
# 例外按文件和引用目标登记。页面装配、崩溃页和实际的窗口宿主可以使用渲染组件。
HOSTS = {
    "core/application/OperitApplication.kt": {
        "host.PresentationBindings", "features.conversation.workspace.editor.language.LanguageFactory",
        "common.markdown.releaseChatRenderCaches",
    },
    "core/diagnostics/GlobalExceptionHandler.kt": {"error.CrashReportActivity"},
    "core/tools/builtin/web/session/browser/WebSessionBrowserHost.kt": {
        "features.automation.websession.browser.WebSessionBrowserScreen",
        "features.automation.websession.browser.WebSessionFloatingTheme",
        "features.automation.websession.browser.WebSessionMinimizedIndicator",
    },
    "services/FloatingChatService.kt": {"theme.serialization.toComposeColorScheme", "theme.serialization.toComposeTypography"},
    "services/appwidget/ToolPkgDesktopWidgetConfigActivity.kt": {"theme.OperitTheme", "theme.script.text.ThemeText"},
    "services/floating/FloatingWindowManager.kt": {
        "common.displays.RainbowBorderOverlay", "floating.FloatingChatWindow", "floating.FloatingWindowTheme",
        "theme.script.text.ThemeText", "common.oktoast.OKToast.registerWindow",
    },
    "services/floating/ToolPkgFloatingWindowHost.kt": {"theme.rememberActiveThemePreferenceSnapshot", "theme.resolveThemeColorScheme"},
    "services/floating/ToolPkgFloatingWindowSession.kt": {"common.composedsl.RenderToolPkgComposeDslNode"},
    "services/floating/UIDebuggerWindowManager.kt": {"features.support.diagnostics.uidebugger.UIDebuggerOverlay"},
}


def violations(path: str, source: str) -> list[str]:
    if "operit" not in source or "ui" not in source:
        return []
    tokens, lines = tokenize(source)
    prefix = PREFIX.strip(".").split(".")
    prefix = [part for name in prefix for part in (name, ".")]
    found = []
    for i, token in enumerate(tokens):
        if token != "com" or tokens[i:i + len(prefix)] != prefix:
            continue
        if i and tokens[i - 1] == "package":
            return []
        index = i + len(prefix)
        names = []
        while index < len(tokens) and re.fullmatch(r"[\w`]+|\*", tokens[index]):
            names.append(tokens[index].strip("`"))
            if index + 1 == len(tokens) or tokens[index + 1] != ".":
                break
            index += 2
        name = ".".join(names)
        if name not in HOSTS.get(path, set()):
            found.append(f"{path}:{lines[i]} → ui.{name}")
    return found


class UiBoundaryTest(unittest.TestCase):
    def test_alias_wildcard_and_qualified_names(self):
        sample = (f"import {PREFIX}demo.Widget as W\nimport {PREFIX}demo.*\n"
                  f"val v = {PREFIX}demo.Widget.create()\n")
        self.assertEqual(3, len(violations("data/Example.kt", sample)))

    def test_not_a_reference(self):
        sample = f'/* {PREFIX}X */ val s = "{PREFIX}X" // {PREFIX}Y\nimport androidx.compose.ui.Modifier'
        self.assertEqual([], violations("data/Example.kt", sample))
        self.assertEqual([], violations("ui/Widget.kt", f"package {PREFIX}demo\nimport {PREFIX}demo.Other"))

    def test_host_does_not_allow_whole_package(self):
        sample = f"import {PREFIX}error.CrashReportActivity\nimport {PREFIX}error.Other"
        self.assertEqual(1, len(violations("core/diagnostics/GlobalExceptionHandler.kt", sample)))

    def test_production_sources(self):
        self.assertTrue(APP.is_dir())
        errors = []
        for file in APP.rglob("*"):
            if file.suffix not in (".kt", ".java"):
                continue
            relative = file.relative_to(APP).as_posix()
            if relative.split("/")[0] in {"integrations", "plugins"}:
                errors.append(f"{relative}：应归入对应业务层")
            text = file.read_text(encoding="utf-8")
            if not re.search(r"(?m)^package com\.ai\.assistance\.operit\.ui(?:\.|\s|;|$)", text):
                errors.extend(violations(relative, text))
        self.assertEqual([], errors)
