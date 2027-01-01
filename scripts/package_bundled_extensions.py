import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

EXTENSIONS = [
    {
        "dir": "JS-Slash-Runner",
        "repo": "https://github.com/N0VI028/JS-Slash-Runner.git",
        "branch": "main",
        "include": ["manifest.json", "dist", "lib", "i18n"],
    },
    {
        "dir": "ST-Prompt-Template",
        "repo": "https://github.com/zonde306/ST-Prompt-Template.git",
        "branch": "main",
        "include": ["manifest.json", "dist", "locales", "libs", "settings.html", "include"],
    },
    {
        "dir": "SillyTavern-WorldInfoInfo",
        "repo": "https://github.com/aikohanasaki/SillyTavern-WorldInfoInfo.git",
        "branch": "master",
        "include": ["manifest.json", "index.js", "style.css"],
    },
    {
        "dir": "GuidedGenerations-Extension",
        "repo": "https://github.com/Samueras/GuidedGenerations-Extension.git",
        "branch": "main",
        "include": ["manifest.json", "index.js", "style.css", "settings.html", "prompts.json", "html", "scripts"],
    },
]


def add_path_to_zip(zf: zipfile.ZipFile, src: Path, arc_prefix: str) -> int:
    count = 0
    if src.is_file():
        zf.write(src, arc_prefix)
        return 1
    if src.is_dir():
        for root, dirs, files in os.walk(src):
            dirs[:] = sorted(d for d in dirs if d not in (".git", "node_modules", "__pycache__"))
            for fname in sorted(files):
                fpath = Path(root) / fname
                rel = fpath.relative_to(src).as_posix()
                zf.write(fpath, f"{arc_prefix}/{rel}")
                count += 1
    return count


def package_extensions(output_zip: Path) -> None:
    output_zip.parent.mkdir(parents=True, exist_ok=True)
    tmp_zip = output_zip.with_suffix(".zip.tmp")
    with tempfile.TemporaryDirectory(prefix="st_bundled_ext_") as tmp_dir:
        tmp_root = Path(tmp_dir)
        with zipfile.ZipFile(tmp_zip, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
            for spec in EXTENSIONS:
                ext_dir = spec["dir"]
                clone_dir = tmp_root / ext_dir
                cmd = [
                    "git",
                    "clone",
                    "--depth",
                    "1",
                    "--branch",
                    spec["branch"],
                    spec["repo"],
                    str(clone_dir),
                ]
                print(f"Cloning {ext_dir} ({spec['repo']}@{spec['branch']})...")
                subprocess.run(cmd, check=True)

                manifest_path = clone_dir / "manifest.json"
                if not manifest_path.is_file():
                    raise RuntimeError(f"Missing manifest.json in {ext_dir}")
                manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
                js_entry = manifest.get("js", "")
                if js_entry and not (clone_dir / js_entry).is_file():
                    raise RuntimeError(f"Missing JS entry '{js_entry}' in {ext_dir}")

                total = 0
                for rel_name in spec["include"]:
                    target = clone_dir / rel_name
                    if target.exists():
                        total += add_path_to_zip(zf, target, f"{ext_dir}/{rel_name}")
                print(f"  Packaged {ext_dir}: {total} files (v{manifest.get('version', '?')})")

    shutil.move(str(tmp_zip), str(output_zip))
    size_mb = output_zip.stat().st_size / (1024 * 1024)
    print(f"Wrote {output_zip} ({size_mb:.2f} MB)")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--output",
        default="app/src/main/assets/bundled_extensions.zip",
        help="Output zip path",
    )
    args = parser.parse_args()
    package_extensions(Path(args.output))
    return 0


if __name__ == "__main__":
    sys.exit(main())
