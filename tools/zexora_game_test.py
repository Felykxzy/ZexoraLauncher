#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Resolve real loader profiles and smoke-test official Vanilla demo on X11."""
import argparse
import hashlib
import urllib.request
import urllib.parse
import zipfile
import json
import os
from pathlib import Path
import re
import signal
import subprocess
import tempfile
import time
import shutil

from PIL import Image

# Pinned historical releases, not floating latest versions.
CASES = (
    ("Vanilla", "1.21.1", "", ""),
    ("Fabric", "1.21.1", "net.fabricmc.fabric-loader", "0.16.14"),
    ("Forge", "1.20.1", "net.minecraftforge", "47.3.0"),
    ("NeoForge", "1.21.1", "net.neoforged", "21.1.172"),
    ("Quilt", "1.20.1", "org.quiltmc.quilt-loader", "0.26.3"),
)


def fixture(root, mc, loader="", version=""):
    (root / ".zexora-ci-fixture").touch()
    java_home = os.environ.get("JAVA_HOME_17_X64", os.environ["JAVA_HOME"]) if mc == "1.20.1" else os.environ["JAVA_HOME"]
    java = Path(java_home) / "bin" / "java"
    (root / "zexoralauncher.cfg").write_text(
        "[General]\nConfigVersion=1.3\nLanguage=en_US\nApplicationTheme=dark\nIconTheme=flat_white\n"
        "IgnoreJavaWizard=true\nUserAskedAboutAutomaticJavaDownload=true\n"
        "AutomaticJavaDownload=false\nAutomaticJavaSwitch=false\nPastebinURL=\n"
        f"JavaPath={java}\nMinMemAlloc=512\nMaxMemAlloc=2048\nShowConsole=false\n"
        "ShowConsoleOnError=true\nCloseAfterLaunch=false\nQuitAfterGameStop=false\n",
        encoding="utf-8")
    inst = root / "instances" / "ci-test"
    inst.mkdir(parents=True)
    (inst / "instance.cfg").write_text("[General]\nConfigVersion=1.3\nInstanceType=OneSix\nname=Zexora CI\niconKey=default\n",
                                      encoding="utf-8")
    components = [{"uid": "net.minecraft", "version": mc, "important": True}]
    if loader:
        components.append({"uid": loader, "version": version})
    (inst / "mmc-pack.json").write_text(json.dumps({"formatVersion": 1, "components": components}), encoding="utf-8")
    return inst


def env_for(root, mode, mc, loader="", version=""):
    return dict(os.environ, CI="true", ZEXORA_UI_AUTOTEST=str(root.resolve()),
                ZEXORA_GAME_TEST=mode, ZEXORA_TEST_MC=mc, ZEXORA_TEST_LOADER=loader,
                ZEXORA_TEST_LOADER_VERSION=version, QT_QPA_PLATFORM="xcb",
                LIBGL_ALWAYS_SOFTWARE="1")


def stop_group(proc):
    # Terminate only the isolated test process group, including its Java child.
    try:
        os.killpg(proc.pid, signal.SIGTERM)
    except ProcessLookupError:
        pass
    try:
        proc.wait(timeout=12)
    except subprocess.TimeoutExpired:
        pass
    try:
        os.killpg(proc.pid, signal.SIGKILL)
    except ProcessLookupError:
        pass
    proc.wait(timeout=15)


def resolve(exe, root, out, name, mc, loader, version):
    fixture(root, mc, loader, version)
    path = out / (name + "-profile.log")
    with path.open("wb") as log:
        proc = subprocess.Popen([str(exe), "--dir", str(root)], cwd=root,
                                env=env_for(root, "resolve", mc, loader, version),
                                stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        try:
            code = proc.wait(timeout=185)
        except subprocess.TimeoutExpired:
            code = -1
        finally:
            stop_group(proc)
    ok = code == 0 and "GameTest PROFILE PASS" in path.read_text(errors="replace")
    return dict(case=name, scope="online metadata resolution and launch profile", mc=mc,
                loader=loader, version=version, ok=ok, exit_code=code)


def game_window(proc, mc):
    result = subprocess.run(["xdotool", "search", "--onlyvisible", "--name", "Minecraft"],
                            capture_output=True, text=True, timeout=5)
    for win in result.stdout.splitlines():
        try:
            pid = int(subprocess.check_output(["xdotool", "getwindowpid", win], text=True, timeout=3))
            title = subprocess.check_output(["xdotool", "getwindowname", win], text=True, timeout=3).strip()
            command = Path(f"/proc/{pid}/cmdline").read_bytes()
            if os.getpgid(pid) == proc.pid and b"java" in command and re.search(r"^Minecraft.*"+re.escape(mc), title):
                return win, title
        except (OSError, ValueError, subprocess.SubprocessError):
            continue
    return None


def demo(exe, root, out, name="Vanilla", mc="1.21.1", loader="", version=""):
    inst = fixture(root, mc, loader, version)
    prefix = name.lower() + "-demo"
    screenshot = out / (prefix + ".png")
    reason, title = "No verified Minecraft window before deadline", ""
    ok = False
    with (out / (prefix + "-launcher.log")).open("wb") as log:
        proc = subprocess.Popen([str(exe), "--dir", str(root)], cwd=root,
                                env=env_for(root, "demo", mc, loader, version),
                                stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        try:
            deadline = time.monotonic() + 480
            while time.monotonic() < deadline and proc.poll() is None:
                try:
                    window = game_window(proc, mc)
                except subprocess.TimeoutExpired:
                    # A busy X11 server can temporarily delay a window query.
                    time.sleep(3)
                    continue
                logs = list(inst.glob("*/logs/latest.log"))
                evidence = False
                for path in logs:
                    data = path.read_text(errors="replace")
                    loader_evidence = {"Fabric": ("Fabric Loader", "fabricloader"),
                                       "Forge": ("MinecraftForge", "Forge mod loading", "Forge Mod Loader"),
                                       "NeoForge": ("NeoForge", "neoforge"),
                                       "Quilt": ("Quilt Loader", "quilt_loader")}
                    evidence = evidence or ("Render thread" in data and
                        (not loader or any(x.lower() in data.lower() for x in loader_evidence[name])))
                if window and evidence:
                    time.sleep(8)
                    try:
                        second = game_window(proc, mc)
                    except subprocess.TimeoutExpired:
                        continue
                    if second and second[0] == window[0]:
                        subprocess.run(["scrot", "-o", str(screenshot)], check=True, timeout=15)
                        with Image.open(screenshot) as im:
                            im.verify()
                        title = second[1]
                        reason = "Verified Java window and render-thread log"
                        ok = True
                        break
                time.sleep(3)
        except (OSError, subprocess.SubprocessError, ValueError) as exc:
            reason = str(exc)
        finally:
            stop_group(proc)
    for path in inst.glob("*/logs/latest.log"):
        shutil.copy2(path, out / (prefix + "-game.log"))
        break
    return dict(case=name + " demo", scope="official demo startup, visible Java window and loader log evidence when applicable",
                mc=mc, ok=ok, title=title, reason=reason)


def pack_import(exe, root, out):
    fixture(root, "1.21.1")
    # Real Modrinth-hosted Fabric API file, with published SHA-512; never execute the mod.
    query = urllib.parse.urlencode({"loaders": json.dumps(["fabric"]), "game_versions": json.dumps(["1.21.1"])})
    req = urllib.request.Request("https://api.modrinth.com/v2/project/fabric-api/version?"+query,
                                 headers={"User-Agent": "Felykxzy/ZexoraLauncher-CI"})
    try:
        with urllib.request.urlopen(req, timeout=30) as response:
            versions = json.load(response)
        version = next(v for v in versions if v["version_type"] == "release")
        mod = next(x for x in version["files"] if x["primary"])
        assert urllib.parse.urlsplit(mod["url"]).hostname == "cdn.modrinth.com"
        modpath = "mods/" + Path(mod["filename"]).name
        manifest = {"formatVersion": 1, "game": "minecraft", "versionId": "ci-1",
                    "name": "Zexora CI Pack", "dependencies": {"minecraft": "1.21.1", "fabric-loader": "0.16.14"},
                    "files": [{"path": modpath, "hashes": mod["hashes"], "downloads": [mod["url"]], "fileSize": mod["size"]}]}
        with zipfile.ZipFile(root / "fixture.mrpack", "w", zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("modrinth.index.json", json.dumps(manifest))
            archive.writestr("overrides/config/zexora-ci.txt", "pack override\n")
        # A pre-existing unrelated instance must survive import byte-for-byte.
        sentinel = root / "instances/ci-test/minecraft/saves/keep.txt"
        sentinel.parent.mkdir(parents=True)
        sentinel.write_text("preserve me", encoding="utf-8")
        with (out / "modrinth-import.log").open("wb") as log:
            proc = subprocess.Popen([str(exe), "--dir", str(root)], cwd=root,
                                    env=env_for(root, "pack", "1.21.1"), stdout=log,
                                    stderr=subprocess.STDOUT, start_new_session=True)
            try:
                code = proc.wait(timeout=240)
            except subprocess.TimeoutExpired:
                code = -1
            finally:
                stop_group(proc)
        imported = [p for p in (root / "instances").iterdir()
                    if p.is_dir() and (p / "mrpack/modrinth.index.json").is_file()]
        assert code == 0 and len(imported) == 1
        inst = imported[0]
        game = inst / "minecraft"
        if not game.exists():
            game = inst / ".minecraft"
        assert (game / "config/zexora-ci.txt").read_text() == "pack override\n"
        assert hashlib.sha512((game / modpath).read_bytes()).hexdigest() == mod["hashes"]["sha512"]
        assert sentinel.read_text() == "preserve me"
        components = json.loads((inst / "mmc-pack.json").read_text())["components"]
        assert any(c["uid"] == "net.fabricmc.fabric-loader" and c["version"] == "0.16.14" for c in components)
        return dict(case="Modrinth import", scope="native mrpack import, real mod download and SHA-512, overrides and existing save preserved", ok=True, file=modpath)
    except Exception as exc:
        return dict(case="Modrinth import", scope="native mrpack import with verified mod and existing-save sentinel", ok=False, reason=str(exc))


def native_builder(exe, root, out):
    fixture(root, "1.21.1")
    path = out / "native-builder.log"
    with path.open("wb") as log:
        proc = subprocess.run([str(exe), "--dir", str(root)], cwd=root,
                              env=env_for(root, "builder", "1.21.1"),
                              stdout=log, stderr=subprocess.STDOUT, timeout=185)
    screenshot = root / "native-builder.png"
    if screenshot.is_file():
        shutil.copy2(screenshot, out / screenshot.name)
    ok = proc.returncode == 0 and "GameTest BUILDER true true" in path.read_text(errors="replace")
    return dict(case="Native Builder", scope="C++ UI, real Modrinth lookup and import into library", ok=ok)


def backup_test(exe, root, out):
    inst = fixture(root, "1.21.1")
    source = inst / "minecraft/saves/world/level.dat"
    source.parent.mkdir(parents=True)
    source.write_bytes(b"fixture world")
    config = inst / "minecraft/config/example.cfg"
    config.parent.mkdir()
    config.write_bytes(b"fixture config")
    unsafe = root / "instances/unsafe-backup"
    unsafe.mkdir()
    (unsafe / "instance.cfg").write_bytes((inst / "instance.cfg").read_bytes())
    (unsafe / "mmc-pack.json").write_bytes((inst / "mmc-pack.json").read_bytes())
    (unsafe / "outside-link").symlink_to(source)
    with (out / "backup.log").open("wb") as log:
        proc = subprocess.run([str(exe), "--dir", str(root)], cwd=root, env=env_for(root, "backup", "1.21.1"),
                              stdout=log, stderr=subprocess.STDOUT, timeout=120)
    copies = list((root / "instances/.zexora-backups").glob("ci-test-*"))
    ok = (proc.returncode == 0 and len(copies) == 1
          and (copies[0] / "minecraft/saves/world/level.dat").read_bytes() == source.read_bytes()
          and (copies[0] / "minecraft/config/example.cfg").read_bytes() == config.read_bytes())
    ok = ok and not list((root / "instances/.zexora-backups").glob("unsafe-backup-*")) and not list((root / "instances/.zexora-backups").glob(".incomplete-*"))
    restored = list((root / "instances").glob("restored-*"))
    ok = (ok and len(restored) == 1
          and (restored[0] / "minecraft/saves/world/level.dat").read_bytes() == source.read_bytes()
          and (restored[0] / "minecraft/config/example.cfg").read_bytes() == config.read_bytes())
    if ok:
        (restored[0] / "minecraft/saves/world/level.dat").write_bytes(b"modified copy")
        ok = source.read_bytes() == b"fixture world" and (copies[0] / "minecraft/saves/world/level.dat").read_bytes() == b"fixture world"
    return dict(case="Backup and restore", scope="native snapshot and recovery into a separate instance, byte-for-byte world/config checks and original preservation", ok=ok)


def migration_test(exe, root, out):
    fixture(root, "1.21.1")
    for name in ("legacy", "legacy-unsafe"):
        legacy = root / name
        saves = legacy / "minecraft/saves/world"
        saves.mkdir(parents=True)
        (legacy / "instance.json").write_text(json.dumps({"mc":"1.21.1","loader":"fabric","loader_version":"0.16.14"}))
        (legacy / "accounts.json").write_text("private fixture")
        (saves / "level.dat").write_bytes(b"world fixture")
        (legacy / "minecraft/launch.sh").write_text("not imported")
    (root / "legacy-unsafe/minecraft/saves/link").symlink_to(root / "legacy/accounts.json")
    with (out / "migration.log").open("wb") as log:
        proc = subprocess.run([str(exe), "--dir", str(root)], cwd=root, env=env_for(root,"migration","1.21.1"),
                              stdout=log, stderr=subprocess.STDOUT, timeout=120)
    copies = list((root / "instances").glob("imported-*"))
    try:
        assert proc.returncode == 0 and len(copies) == 1
        copy = copies[0]
        assert (copy / "minecraft/saves/world/level.dat").read_bytes() == b"world fixture"
        assert not (copy / "accounts.json").exists()
        assert not (copy / "minecraft/launch.sh").exists()
        assert not list((root / "instances").glob(".zexora-migrate-*"))
        components = json.loads((copy / "mmc-pack.json").read_text())["components"]
        assert any(c["uid"] == "net.fabricmc.fabric-loader" and c["version"] == "0.16.14" for c in components)
        (copy / "minecraft/saves/world/level.dat").write_bytes(b"changed")
        assert (root / "legacy/minecraft/saves/world/level.dat").read_bytes() == b"world fixture"
        return dict(case="Native legacy migration", scope="C++ import, source preserved, links and overlap rejected, accounts and commands excluded", ok=True)
    except Exception as exc:
        return dict(case="Native legacy migration", scope="native import and isolation", ok=False, reason=str(exc))


def account_storage_test(exe, root, out):
    fixture(root, "1.21.1")
    directory = root / "account-fixture-dir"
    directory.mkdir()
    sentinel = directory / "sentinel"
    sentinel.write_bytes(b"preserve")
    target = root / "account-fixture-target.json"
    target.write_bytes(b"not an account")
    (root / "account-fixture-link").symlink_to(target)
    with (out / "account-storage.log").open("wb") as log:
        proc = subprocess.run([str(exe), "--dir", str(root)], cwd=root,
                              env=env_for(root,"account-storage","1.21.1"),
                              stdout=log, stderr=subprocess.STDOUT, timeout=120)
    safe = root / "account-fixture-safe.json"
    ok = (proc.returncode == 0 and sentinel.read_bytes() == b"preserve"
          and target.read_bytes() == b"not an account" and safe.is_file()
          and safe.stat().st_mode & 0o077 == 0)
    return dict(case="Account file storage", scope="directory and symlink rejected, fixture preserved, empty account list saved with private Unix permissions", ok=ok)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--exe", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    exe, out = args.exe.resolve(), args.out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    results = []
    for name, mc, loader, version in CASES:
        with tempfile.TemporaryDirectory(prefix=".zexora-game-", dir=Path.cwd()) as temp:
            results.append(resolve(exe, Path(temp), out, name, mc, loader, version))
    for name, mc, loader, version in CASES:
        with tempfile.TemporaryDirectory(prefix=".zexora-demo-", dir=Path.cwd()) as temp:
            results.append(demo(exe, Path(temp), out, name, mc, loader, version))
    with tempfile.TemporaryDirectory(prefix=".zexora-pack-", dir=Path.cwd()) as temp:
        results.append(pack_import(exe, Path(temp), out))
    with tempfile.TemporaryDirectory(prefix=".zexora-builder-", dir=Path.cwd()) as temp:
        results.append(native_builder(exe, Path(temp), out))
    with tempfile.TemporaryDirectory(prefix=".zexora-backup-", dir=Path.cwd()) as temp:
        results.append(backup_test(exe, Path(temp), out))
    with tempfile.TemporaryDirectory(prefix=".zexora-migration-", dir=Path.cwd()) as temp:
        results.append(migration_test(exe, Path(temp), out))
    with tempfile.TemporaryDirectory(prefix=".zexora-accounts-", dir=Path.cwd()) as temp:
        results.append(account_storage_test(exe, Path(temp), out))
    report = {"commit": os.getenv("GITHUB_SHA"), "results": results,
              "limits": "Official demo startup only: no real account, full-game ownership, world gameplay or third-party mod compatibility tested. The import case checks one real Modrinth file and a generated mrpack; it is not a general compatibility or in-place pack-upgrade guarantee."}
    (out / "report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    lines = ["# Zexora — GameTest", "", f"Commit: {report['commit']}", "",
             "| Case | Scope | Result |", "|---|---|---|"]
    for row in results:
        lines.append(f"| {row['case']} | {row['scope']} | {'PASS' if row['ok'] else 'FAIL'} |")
    for row in results:
        if not row["ok"]:
            lines.extend(["", f"Failure: {row['case']} — {row.get('reason', row.get('exit_code', 'see artifact logs'))}"])
    lines += ["", report["limits"]]
    (out / "report.md").write_text("\n".join(lines)+"\n", encoding="utf-8")
    print("\n".join(lines))
    return 0 if all(row["ok"] for row in results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
