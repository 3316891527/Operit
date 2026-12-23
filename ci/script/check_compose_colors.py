#!/usr/bin/env python3
"""按 Git 候选增量检查 Compose 正文和容器前景色，不依赖 Android 构建。"""
from __future__ import annotations

import argparse
import re
from collections import Counter
from dataclasses import dataclass

from check_markdown_links import read_blob, tree_paths
from check_output import Diagnostic, report
from check_repo_hygiene import changed_files


# 字符串保留为单个词元，避免把文案和内嵌示例当成真实调用。
TOKEN = re.compile(
    r'''//[^\n]*|/\*|\*/|""".*?"""|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|'''
    r'''`[^`\n]+`|\w+|\?:|\S''', re.S,
)
BLACK = re.compile(r"(?:androidx\.compose\.ui\.graphics\.)?Color(?:\.Black|\(0[xX][fF]{2}000000[Ll]?\))")
CONTAINERS = set("""
    Surface Scaffold ThemePageScaffold Badge NavigationBar NavigationRail ShortNavigationBar
    FloatingActionButton ExtendedFloatingActionButton SmallFloatingActionButton LargeFloatingActionButton
    PrimaryTabRow PrimaryScrollableTabRow SecondaryTabRow SecondaryScrollableTabRow Snackbar
""".split())
CONTROLS = set("""
    Button TextButton OutlinedButton ElevatedButton FilledTonalButton IconButton
    Card ElevatedCard OutlinedCard AlertDialog DropdownMenuItem ListItem TopAppBar CenterAlignedTopAppBar
    TextField OutlinedTextField AssistChip FilterChip InputChip SuggestionChip Tab NavigationBarItem
    NavigationRailItem NavigationDrawerItem SegmentedButton TooltipBox
""".split())
ROOTS = {"OperitTheme", "FloatingWindowTheme", "ThemeScriptHost", "WebSessionFloatingTheme"}
LAYOUTS = {"Column", "Row", "Box", "BoxWithConstraints", "LazyColumn", "LazyRow", "item", "items", "MaterialTheme"}
TEXT = {"Text", "ThemeText"}
CHECKED = TEXT | CONTAINERS | {"CompositionLocalProvider"}
MESSAGES = {
    "reset": "容器不能用 Color.Unspecified 清空正文色；保留默认配对或传入 contentColorFor(底色)。",
    "black": "固定黑色可能在深色主题消失；请使用对应正文角色，或在明确的浅色表面统一配对。",
    "theme": "主题根不可将窗口默认内容色传给透明页面，请使用生效色板中的正文色。",
    "root": "独立 setContent 中的普通文字没有内容色来源。MaterialTheme 和 background 不提供正文色，请在根部提供。",
    "review": "当前作用域未看到正文色来源，请确认调用方提供了合适的内容色。正常继承无需改成主色。",
}


@dataclass(frozen=True)
class Finding:
    code: str
    line: int
    identity: tuple[str, ...]


def tokenize(source: str) -> tuple[list[str], list[int]]:
    tokens, lines = [], []
    line, previous, depth, pos = 1, 0, 0, 0
    delimiters = re.compile(r"/\*|\*/")
    # 块注释可嵌套，注释中的引号和行注释符不应吞掉结束标记。
    while match := (delimiters if depth else TOKEN).search(source, pos):
        pos = match.end()
        line += source.count("\n", previous, match.start())
        previous = match.start()
        word = match.group()
        if word == "/*":
            depth += 1
        elif word == "*/" and depth:
            depth -= 1
        elif not depth and not word.startswith("//"):
            tokens.append(word)
            lines.append(line)
    return tokens, lines


def pairs(tokens: list[str]) -> dict[int, int]:
    stack, result = [], {}
    for i, word in enumerate(tokens):
        if word in ("(", "[", "{"):
            stack.append(i)
        elif word in (")", "]", "}") and stack:
            start = stack.pop()
            result[start] = i
            result[i] = start
    return result


def arguments(tokens: list[str], ends: dict[int, int], start: int) -> dict[str, str]:
    # 只按当前调用的顶层逗号切分，嵌套样式和插槽的 color 不属于外层。
    args = {}
    i = start + 1
    while i < ends[start]:
        first = i
        while i < ends[start] and tokens[i] != ",":
            i = ends.get(i, i) + 1 if tokens[i] in ("(", "[", "{") else i + 1
        value = tokens[first:i]
        if len(value) >= 3 and value[1] == "=":
            args[value[0]] = "".join(value[2:])
        else:
            args[str(len(args))] = "".join(value)
        i += 1
    return args


def local_colors(args: dict[str, str]) -> list[str]:
    prefix = re.compile(r"(?:androidx\.compose\.material3\.)?LocalContentColorprovides(.+)", re.S)
    return [m[1] for value in args.values() if (m := prefix.fullmatch(value))]


def scope(name: str, args: dict[str, str]) -> str:
    if name in CONTROLS or name in ROOTS or name.endswith("Button"):
        return "provided"
    if name == "CompositionLocalProvider":
        return "provided" if local_colors(args) else "layout"
    if name in CONTAINERS:
        bg = args.get("color" if name == "Surface" else "containerColor", "")
        if bg == "Color.White":
            return "white"
        if bg == "Color.Transparent" and not args.get("contentColor"):
            return "layout"
        return "provided"
    if name in LAYOUTS:
        return "white" if ".background(Color.White)" in args.get("modifier", args.get("0", "")) else "layout"
    return "root" if name == "setContent" else "unknown"


def scan(source: str) -> list[Finding]:
    words, lines = tokenize(source)
    ends = pairs(words)
    aliases = {}
    scopes = []
    findings = []
    for i, word in enumerate(words):
        if word == "as" and i >= 2 and words[i - 2] == "." and i + 1 < len(words) and words[i - 1] in CHECKED:
            aliases[words[i + 1]] = words[i - 1]
        while scopes and scopes[-1][0] <= i:
            scopes.pop()
        if not i or word not in ("(", "{") or i not in ends:
            continue
        # 同时追踪具名插槽和尾随内容块。函数声明与普通控制流不产生前景色。
        if word == "{" and words[i - 1] == ")":
            start = ends.get(i - 1, i)
        else:
            start = i
        if start < 1:
            continue
        if start >= 2 and words[start - 2] == "fun":
            if word == "{":
                scopes.append((ends[i], "fun:" + words[start - 1]))
            continue
        raw = words[start - 1]
        name = aliases.get(raw, raw)
        if not raw.isidentifier() or name in {"if", "when", "for", "while", "else", "try", "catch", "return"}:
            continue
        args = arguments(words, ends, start) if words[start] == "(" else {}
        if word == "(" and name in CHECKED:
            line = lines[start - 1]
            parents = [kind for _, kind in scopes]
            owner = next((p for p in reversed(parents) if p.startswith("fun:")), "")
            # 新组合树不继承创建它的旧组合树，即使源码上位于 Surface 内部。
            if "root" in parents:
                parents = parents[-1 - parents[::-1].index("root"):]
            code = None
            if name in TEXT:
                if start >= 3 and words[start - 2] == "." and words[start - 3] not in {"material3", "text"}:
                    continue
                color = args.get("color", args.get("2", ""))
                style = args.get("style", "")
                if BLACK.fullmatch(color) and "white" not in parents:
                    code = "black"
                elif color in {"", "Color.Unspecified"} and (not style or re.fullmatch(r"MaterialTheme\.typography\.\w+", style)):
                    if not {"provided", "white", "unknown"}.intersection(parents):
                        code = "root" if "root" in parents else "review"
            else:
                colors = local_colors(args) if name == "CompositionLocalProvider" else [args.get("contentColor", "")]
                for color in colors:
                    if color.startswith("(") and color.endswith(")"):
                        color = color[1:-1]
                    at_root = owner in {"fun:ThemeScriptHost", "fun:FloatingWindowTheme"} or "root" in parents
                    if color == "Color.Unspecified" or color.endswith("?:Color.Unspecified"):
                        code = "reset"
                    elif at_root and not {"provided", "white", "unknown"}.intersection(parents) and (
                        color == "LocalContentColor.current" or color.endswith("?:LocalContentColor.current")
                    ):
                        code = "theme"
                    elif BLACK.fullmatch(color) and scope(name, args) != "white" and "white" not in parents:
                        code = "black"
            if code:
                label = args.get("text", args.get("0", "")) if name in TEXT else ""
                identity = (owner, code, name, label)
                findings.append(Finding(code, line, identity))
        # 只有真正的内容块能提供颜色，外层普通参数不能影响同级调用。
        if word == "{" or (word == "(" and any("{" in v for v in args.values())):
            scopes.append((ends[i], scope(name, args)))
    return findings


def introduced(before: str, after: str) -> list[Finding]:
    counts = Counter(item.identity for item in scan(before))
    result = []
    for item in scan(after):
        if counts[item.identity]:
            counts[item.identity] -= 1
        else:
            result.append(item)
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", required=True)
    parser.add_argument("--candidate", required=True)
    args = parser.parse_args()
    paths = [p.as_posix() for p in changed_files(args.base, args.candidate)
             if p.suffix == ".kt" and p.is_relative_to("app/src/main")]
    existing = tree_paths(args.base) if paths else set()
    errors, warnings = [], []
    for path in paths:
        before = read_blob(args.base, path) if path in existing else ""
        for item in introduced(before, read_blob(args.candidate, path)):
            target = warnings if item.code == "review" else errors
            target.append(Diagnostic(item.code, MESSAGES[item.code], path, item.line))
    return report("Compose content colors", errors, warnings, [f"检查了 {len(paths)} 个主应用 Kotlin 文件。"])


if __name__ == "__main__":
    raise SystemExit(main())
