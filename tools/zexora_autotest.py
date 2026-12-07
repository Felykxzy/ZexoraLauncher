#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Run the real native launcher with disposable config and produce one PDF."""
import argparse
import hashlib
import urllib.request
import urllib.parse
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time

from PIL import Image, ImageDraw, ImageFont

EXPECTED = ("01-library", "02-settings", "03-accounts", "04-about", "05-create-instance", "06-library-background-off", "07-builder", "08-showcase", "09-support-report")


def pdf_report(out, results, locale):
    ru = locale.startswith('ru')
    pages = []
    font_path = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
    def font(size):
        return ImageFont.truetype(font_path, size)
    cover = Image.new("RGB", (1400, 1000), "#121821")
    d = ImageDraw.Draw(cover)
    d.text((65, 55), "ZEXORA / AUTOTEST", fill="#ffb020", font=font(48))
    d.text((65, 135), "Проверка интерфейса Qt" if ru else "Native Qt smoke test", fill="white", font=font(29))
    d.text((65, 195), "Commit: " + os.getenv("GITHUB_SHA", "local")[:12], fill="#bbc5d4", font=font(22))
    for i, row in enumerate(results):
        d.text((65, 265+i*100), (("Тёмная тема: " if row["theme"] == "dark" else "Светлая тема: ") if ru else row["theme"] + " theme: ") + (("УСПЕХ" if row["ok"] else "ОШИБКА") if ru else ("PASS" if row["ok"] else "FAIL"))
               + " | " + str(len(row["screenshots"])) + f"/{len(EXPECTED)} " + ("скриншотов" if ru else "screenshots"), fill="#66db96" if row["ok"] else "#ff7474", font=font(30))
    for i, line in enumerate(("Настоящий лаунчер, русская локализация, изолированные данные.", "Скриншоты не макеты. Диалоги закрываются без изменений.", "Авторизация Microsoft и игровой процесс не проверяются здесь.", "Возможны непереведённые строки. Требуется визуальная проверка.") if ru else ("Real launcher executable, selected locale, isolated data.", "Screenshots are not mockups. Dialogs are dismissed without changes.", "No Microsoft login, mod installation or Minecraft gameplay tested.", "Visual review remains necessary; glyph checks are not full localization tests.")):
        d.text((65, 530+i*52), line, fill="#c2cbd8", font=font(22))
    d.text((65, 465), "First screenshot ms / peak launcher RSS KiB: " + " | ".join(str(r["first_screenshot_ms"]) + " / " + str(r["peak_launcher_rss_kib"]) for r in results), fill="#bbc5d4", font=font(20))
    pages.append(cover)
    for row in results:
        for name in row["screenshots"]:
            source = out / row["theme"] / (name+".png")
            with Image.open(source) as im:
                pic = im.convert("RGB")
            pic.thumbnail((1300, 840))
            page = Image.new("RGB", (1400, 1000), "#121821")
            draw = ImageDraw.Draw(page)
            draw.text((50, 30), (("ТЁМНАЯ" if row["theme"] == "dark" else "СВЕТЛАЯ") + " / " + dict(zip(EXPECTED, ("Библиотека", "Настройки", "Аккаунты", "О программе", "Создание сборки", "Фон отключён", "Builder", "Витрина сборок", "Отчёт об ошибке")))[name]) if ru else row["theme"].upper()+" / "+name, fill="#ffb020", font=font(28))
            page.paste(pic, ((1400-pic.width)//2, 100+(840-pic.height)//2))
            pages.append(page)
    pages[0].save(out / ("Zexora_AutoTest_" + locale.split("_")[0].upper() + ".pdf"), save_all=True, append_images=pages[1:], resolution=120)


def language_catalog(language):
    base = "https://i18n.prismlauncher.org/"
    def get(url, limit):
        with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "ZexoraLauncher-CI"}), timeout=25) as response:
            data = response.read(limit+1)
        if len(data) > limit:
            raise ValueError("translation download exceeds limit")
        return data
    index = get(base + "index_v2.json", 2*1024*1024)
    langs = json.loads(index)["languages"]
    key = next(k for k in (language, language + ("_RU" if language == "ru" else "_UA")) if k in langs)
    item = langs[key]
    url = urllib.parse.urljoin(base, item["file"])
    if not url.startswith(base):
        raise ValueError("unexpected translation host")
    qm = get(url, 16*1024*1024)
    if len(qm) != item["size"] or hashlib.sha1(qm).hexdigest().lower() != item["sha1"].lower():
        raise ValueError("translation integrity check failed")
    return key, index, qm


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--exe", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--platform", choices=("xcb", "offscreen"), default="xcb")
    parser.add_argument("--locale", choices=("en_US", "ru", "uk"), default="en_US")
    args = parser.parse_args()
    locale, index, qm = language_catalog(args.locale) if args.locale in ("ru", "uk") else ("en_US", None, None)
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
            if index is not None:
                trans = root / "translations"
                trans.mkdir()
                (trans / "index_v2.json").write_bytes(index)
                (trans / ("mmc_" + locale + ".qm")).write_bytes(qm)
            (root / "zexoralauncher.cfg").write_text(
                "[General]\nConfigVersion=1.3\nLanguage="+locale+"\nApplicationTheme="+theme+
                "\nIconTheme="+icons+"\nIgnoreJavaWizard=true\nUserAskedAboutAutomaticJavaDownload=true\n"
                "AutomaticJavaDownload=false\nAutomaticJavaSwitch=false\nPastebinURL=\n",
                encoding="utf-8")
            env = dict(os.environ, CI="true", ZEXORA_UI_AUTOTEST=str(root.resolve()), QT_QPA_PLATFORM=args.platform, ZEXORA_TEST_LOCALE=locale)
            code = -1
            startup_ms, peak_rss_kib = None, 0
            with (dest / "process.log").open("wb") as log:
                try:
                    started = time.monotonic()
                    proc = subprocess.Popen([str(exe), "--dir", str(root), "--alive"], cwd=root, env=env,
                                            stdout=log, stderr=subprocess.STDOUT)
                    try:
                        while proc.poll() is None:
                            now = time.monotonic()
                            if startup_ms is None and (root / "autotest-shots/01-library.png").is_file():
                                startup_ms = round((now-started)*1000)
                            try:
                                status = Path(f"/proc/{proc.pid}/status").read_text()
                                rss = next((int(x.split()[1]) for x in status.splitlines() if x.startswith("VmHWM:")), 0)
                                peak_rss_kib = max(peak_rss_kib, rss)
                            except (OSError, ValueError, IndexError):
                                pass
                            if now-started > 100:
                                raise subprocess.TimeoutExpired(proc.args, 100)
                            time.sleep(0.1)
                        code = proc.returncode
                    finally:
                        if proc.poll() is None:
                            proc.kill()
                            proc.wait()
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
            results.append(dict(theme=theme, ok=ok, exit_code=code, alive=alive, screenshots=found,
                                first_screenshot_ms=startup_ms, peak_launcher_rss_kib=peak_rss_kib))
    (out / "report.json").write_text(json.dumps({"commit": os.getenv("GITHUB_SHA"), "locale": locale, "results": results}, indent=2), encoding="utf-8")
    pdf_report(out, results, locale)
    print(json.dumps(results, indent=2))
    return 0 if all(x["ok"] for x in results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
