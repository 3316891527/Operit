"""从内置目录提取应用可离线展示的图标，不安装或执行扩展。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import shutil


IMAGE_TYPES = {".svg", ".png", ".jpg", ".jpeg", ".webp"}


def plugin_logo(folder: Path, name: str) -> Path | None:
    source = (folder / "manifest.json").resolve()
    if source.parent != folder:
        raise ValueError(f"插件清单越界：{name}")
    manifest = json.loads(source.read_text(encoding="utf-8"))
    if manifest["toolpkg_id"] != name:
        raise ValueError(f"内置插件标识与目录不一致：{name}")
    key = manifest.get("logo")
    if key is None:
        return None
    if not isinstance(key, str) or not key.strip():
        raise ValueError(f"插件图标资源键无效：{name}")
    key = key.strip()
    resources = [r for r in manifest.get("resources", []) if r.get("key") == key]
    if len(resources) != 1:
        raise ValueError(f"插件图标资源键无效：{name}/{key}")
    relative = Path(resources[0]["path"])
    path = (folder / relative).resolve()
    if (relative.is_absolute() or ".." in relative.parts or not path.is_relative_to(folder.resolve())
            or not path.is_file() or path.suffix.lower() not in IMAGE_TYPES):
        raise ValueError(f"插件图标文件无效：{name}/{relative}")
    return path


def collect(catalog: dict, examples: Path, scripts: Path) -> dict[str, Path]:
    logos: dict[str, Path] = {}
    seen: set[str] = set()
    for pack in catalog["packs"]:
        extension = pack["extension"]
        name = extension["packageNames"][0]
        if not re.fullmatch(r"[A-Za-z0-9_][A-Za-z0-9_.-]*", name) or name in seen:
            raise ValueError(f"内置扩展主包名无效或重复：{name}")
        seen.add(name)
        if extension["kind"] == "sandbox":
            # 独立脚本不增加元数据字段，文件名区分大小写。
            path = scripts / f"{name}.svg"
            if not path.is_file():
                continue
            if not path.resolve().is_relative_to(scripts.resolve()):
                raise ValueError(f"内置脚本图标越界：{name}")
        elif extension["kind"] == "plugin":
            source = extension["source"]
            folder = (examples / source).resolve()
            if not source or folder.parent != examples.resolve() or folder.name != source:
                raise ValueError(f"内置插件来源无效：{source}")
            path = plugin_logo(folder, name)
            if path is None:
                continue
        else:
            raise ValueError(f"未知内置扩展类型：{name}")
        logos[name + path.suffix.lower()] = path
    return logos


def collect_dark(catalog: dict, scripts: Path, logos: dict[str, Path]) -> dict[str, Path]:
    # 暗色资源只属于已有主稿的内置脚本，插件使用各自清单声明的资源。
    dark = {}
    for pack in catalog["packs"]:
        extension = pack["extension"]
        if extension["kind"] != "sandbox":
            continue
        filename = extension["packageNames"][0] + ".svg"
        candidate = scripts / "dark" / filename
        if filename not in logos or not candidate.is_file():
            continue
        if not candidate.resolve().is_relative_to(scripts.resolve()):
            raise ValueError(f"内置暗色图标越界：{filename}")
        dark[filename] = candidate
    return dark


def sync(target: Path, logos: dict[str, Path]) -> None:
    # 输出位于 Gradle Sync 的独立生成目录，重新运行时移除已经撤下的图标。
    target.mkdir(parents=True, exist_ok=True)
    for old in target.iterdir():
        if old.is_file() and old.name not in logos:
            old.unlink()
    for filename, source in logos.items():
        shutil.copyfile(source, target / filename)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("catalog", "examples", "scripts", "output"):
        parser.add_argument("--" + arg, type=Path, required=True)
    args = parser.parse_args()
    catalog = json.loads(args.catalog.read_text(encoding="utf-8"))
    logos = collect(catalog, args.examples, args.scripts)
    dark = collect_dark(catalog, args.scripts, logos)
    sync(args.output / "extension-logos", logos)
    sync(args.output / "extension-logos-dark", dark)
    print(json.dumps({"extension_logos": len(logos), "dark_variants": len(dark)}))


if __name__ == "__main__":
    main()
