#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Run the real native launcher with disposable config and produce one PDF."""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

from PIL import Image, ImageDraw, ImageFont

EXPECTED = ("01-library", "02-settings", "03-accounts", "04-about", "05-create-instance", "06-library-background-off")


def pdf_report(out, results):
    pages = []
    font_path = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
    def font(size):
        return ImageFont.truetype(font_path, size)
    cover = Image.new("RGB", (1400, 1000), "#121821")
    d = ImageDraw.Draw(cover)
    d.text((65, 55), "ZEXORA / AUTOTEST", fill="#ffb020", font=font(48))
    d.text((65, 135), "3.0.0 Alpha 4 | Native Qt smoke test", fill="white", font=font(29))
    d.text((65, 195), "Commit: " + os.getenv("GITHUB_SHA", "local")[:12], fill="#bbc5d4", font=font(22))
    for i, row in enumerate(results):
        d.text((65, 265+i*100), row["theme"] + " theme: " + ("PASS" if row["ok"] else "FAIL")
               + " | " + str(len(row["screenshots"])) + f"/{len(EXPECTED)} screenshots", fill="#66db96" if row["ok"] else "#ff7474", font=font(30))
    for i, line in enumerate(("Real launcher executable, English locale, isolated data.", "Screenshots are not mockups. Dialogs are dismissed without changes.", "No Microsoft login, mod installation or Minecraft gameplay tested.", "Visual review remains necessary; glyph checks are not full localization tests.")):
        d.text((65, 530+i*52), line, fill="#c2cbd8", font=font(22))
    pages.append(cover)
    for row in results:
        for name in row["screenshots"]:
            source = out / row["theme"] / (name+".png")
            with Image.open(source) as im:
                pic = im.convert("RGB")
            pic.thumbnail((1300, 840))
            page = Image.new("RGB", (1400, 1000), "#121821")
            draw = ImageDraw.Draw(page)
            draw.text((50, 30), row["theme"].upper()+" / "+name, fill="#ffb020", font=font(28))
            page.paste(pic, ((1400-pic.width)//2, 100+(840-pic.height)//2))
            pages.append(page)
    pages[0].save(out / "Zexora_3.0.0_Alpha4_AutoTest.pdf", save_all=True, append_images=pages[1:], resolution=120)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--exe", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    exe, out = args.exe.resolve(), args.out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    results = []
    for theme, icons in (("dark", "flat_white"), ("bright", "flat")):
        dest = out / theme
        dest.mkdir(exist_ok=True)
        # Workspace, not system temp: the native app warns about instances in /tmp.
        with tempfile.TemporaryDirectory(prefix=".zexora-ui-", dir=Path.cwd()) as root:
            root = Path(root)
            (root / ".zexora-ci-fixture").touch()
            (root / "zexoralauncher.cfg").write_text(
                "[General]\nConfigVersion=1.3\nLanguage=en_US\nApplicationTheme="+theme+
                "\nIconTheme="+icons+"\nIgnoreJavaWizard=true\nUserAskedAboutAutomaticJavaDownload=true\n"
                "AutomaticJavaDownload=false\nAutomaticJavaSwitch=false\nPastebinURL=\n",
                encoding="utf-8")
            env = dict(os.environ, CI="true", ZEXORA_UI_AUTOTEST=str(root.resolve()), QT_QPA_PLATFORM="xcb")
            code = -1
            with (dest / "process.log").open("wb") as log:
                try:
                    proc = subprocess.run([str(exe), "--dir", str(root), "--alive"], cwd=root, env=env,
                                          stdout=log, stderr=subprocess.STDOUT, timeout=100)
                    code = proc.returncode
                except subprocess.TimeoutExpired:
                    log.write(b"\nAutoTest timed out (possible unexpected modal or startup hang)\n")
                except OSError as exc:
                    log.write(str(exc).encode("utf-8", errors="replace"))
            found = []
            for name in EXPECTED:
                src = root / "autotest-shots" / (name+".png")
                if src.is_file():
                    try:
                        with Image.open(src) as im:
                            im.verify()
                        shutil.copy2(src, dest / src.name)
                        found.append(name)
                    except (OSError, ValueError):
                        pass
            log_dir = root / "logs"
            for folder in (root, log_dir):
                if folder.is_dir():
                    for log in folder.glob("ZexoraLauncher-*.log"):
                        shutil.copy2(log, dest / log.name)
            alive = (root / "live.check").is_file()
            ok = code == 0 and alive and len(found) == len(EXPECTED)
            results.append(dict(theme=theme, ok=ok, exit_code=code, alive=alive, screenshots=found))
    (out / "report.json").write_text(json.dumps({"commit": os.getenv("GITHUB_SHA"), "results": results}, indent=2), encoding="utf-8")
    pdf_report(out, results)
    print(json.dumps(results, indent=2))
    return 0 if all(x["ok"] for x in results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
