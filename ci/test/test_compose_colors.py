from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "script"))
from check_compose_colors import introduced, scan  # noqa: E402


class ComposeColorTest(unittest.TestCase):
    def codes(self, source: str) -> list[str]:
        return [item.code for item in scan(source)]

    def test_transparent_window_and_import_alias(self) -> None:
        source = '''import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Label
view.setContent {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(color = Color.Transparent) {
            Row(Modifier.background(MaterialTheme.colorScheme.surface)) {
                Label(
                    stringResource(R.string.tp_rules_count, 260),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
    }
}'''
        self.assertEqual([("root", 6)], [(v.code, v.line) for v in scan(source)])

    def test_new_composition_cannot_inherit_outer_surface(self) -> None:
        self.assertEqual(["root"], self.codes('Surface { view.setContent { Text("独立") } }'))

    def test_ordinary_composable_is_review_only(self) -> None:
        example = 'fun Title() { Row { ThemeText(label) } }'
        self.assertEqual(["review"], self.codes(example))
        self.assertEqual([], self.codes('Surface { Row { ThemeText(label) } }'))

    def test_containers_do_not_clear_content_color(self) -> None:
        for name in ("Surface", "Scaffold", "NavigationBar", "Badge"):
            with self.subTest(name=name):
                bad = name + '(contentColor = props.colorOrNull("contentColor") ?: Color.Unspecified) {}'
                self.assertEqual(["reset"], self.codes(bad))
                self.assertEqual([], self.codes(bad.replace("Color.Unspecified", "contentColorFor(bg)")))
        self.assertEqual(["reset"], self.codes('CompositionLocalProvider(LocalContentColor provides Color.Unspecified) {}'))

    def test_window_default_is_not_a_theme_color(self) -> None:
        source = '''fun ThemeScriptHost() {
            CompositionLocalProvider(LocalContentColor provides (textColor ?: LocalContentColor.current)) { content() }
        }'''
        self.assertEqual(["theme"], self.codes(source))
        self.assertEqual([], self.codes(source.replace("LocalContentColor.current", "colors.onBackground")))
        self.assertEqual([], self.codes(source.replace("ThemeScriptHost", "NestedPanel")))

    def test_controls_styles_and_explicit_color(self) -> None:
        source = '''setContent {
            Button(colors = ButtonDefaults.buttonColors(contentColor = Color.Unspecified)) { Text("按钮") }
            AlertDialog(title = { Text(title) }, text = { Text(info) })
            Surface(color = Color.Transparent, contentColor = colors.onSurface) { ThemeText(label) }
            CompositionLocalProvider(LocalContentColor provides colors.onBackground) { Text(label) }
            Text(label, color = colors.error)
            Text(label, style = TextStyle(color = colors.onSurface))
            Text(label, style = MaterialTheme.typography.titleSmall.copy(color = colors.primary))
            OperitTheme { Text(label) }
        }'''
        self.assertEqual([], self.codes(source))

    def test_fixed_black_versus_light_pair(self) -> None:
        self.assertEqual(["black"], self.codes('Text(title, Modifier, Color.Black)'))
        self.assertEqual(["black"], self.codes('androidx.compose.material3.Text(title, color = Color(0xFF000000))'))
        self.assertEqual([], self.codes('Surface(color = Color.White) { Text(title, color = Color.Black) }'))

    def test_comments_strings_and_non_compose_calls(self) -> None:
        self.assertEqual([], self.codes('''/* 外层 /* 文案 */ // Text(title, color = Color.Black) */
            val note = """ThemeText(text, color = Color.Black)"""
            // Surface(contentColor = Color.Unspecified)
            MessageSection.Text(value)
        '''))

    def test_baseline_offsets_duplicates_and_removing_provider(self) -> None:
        old = 'Text(label, color = Color.Black)'
        self.assertEqual([], introduced(old, "\n" + old))
        self.assertEqual([2], [v.line for v in introduced(old, old + "\n" + old)])
        before = 'setContent { Surface { Text(label) } }'
        after = 'setContent { Column { Text(label) } }'
        self.assertEqual(["root"], [v.code for v in introduced(before, after)])
