#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Convert closed legacy 2.x instance to Prism ZIP, excluding credentials and launch commands."""
import argparse
import json
from pathlib import Path
import re
import tempfile
import zipfile

LOADERS = {"fabric": "net.fabricmc.fabric-loader", "forge": "net.minecraftforge",
           "neoforge": "net.neoforged", "quilt": "org.quiltmc.quilt-loader"}
DIRS = {"mods", "config", "defaultconfigs", "saves", "resourcepacks", "shaderpacks", "screenshots"}
FILES = {"options.txt", "optionsof.txt", "servers.dat"}
VERSION = re.compile(r"[A-Za-z0-9][A-Za-z0-9._+\-]{0,127}\Z")

def convert(source, output, loader_version=None):
    if source.is_symlink() or (source / "instance.json").is_symlink():
        raise ValueError("Symlinked source refused")
    source = source.resolve(strict=True)
    game = source / "minecraft"
    if game.is_symlink() or not game.is_dir() or source in output.resolve().parents:
        raise ValueError("Invalid source or output inside source")
    meta = json.loads((source / "instance.json").read_text(encoding="utf-8"))
    mc = meta.get("mc")
    loader = meta.get("loader", "vanilla")
    if not isinstance(mc, str) or not VERSION.fullmatch(mc):
        raise ValueError("Invalid Minecraft version")
    components = [{"uid": "net.minecraft", "version": mc, "important": True}]
    if loader != "vanilla":
        version = loader_version or meta.get("loader_version")
        if loader not in LOADERS or not isinstance(version, str) or not VERSION.fullmatch(version):
            raise ValueError("Specify exact loader version with --loader-version")
        components.append({"uid": LOADERS[loader], "version": version})
    with output.open("xb") as raw:
        try:
            with zipfile.ZipFile(raw, "w", zipfile.ZIP_DEFLATED, allowZip64=True) as z:
                z.writestr("instance.cfg", "[General]\nConfigVersion=1.3\nInstanceType=OneSix\nname=Imported Zexora 2.x\niconKey=default\n")
                z.writestr("mmc-pack.json", json.dumps({"formatVersion": 1, "components": components}))
                seen = set()
                for top in sorted(DIRS | FILES):
                    entry = game / top
                    if entry.is_symlink():
                        raise ValueError("Symlink refused")
                    if not entry.exists():
                        continue
                    for path in ([entry] if entry.is_file() else entry.rglob("*")):
                        if path.is_symlink():
                            raise ValueError("Symlink refused")
                        if not path.is_file():
                            continue
                        if not path.resolve().is_relative_to(game):
                            raise ValueError("Path outside source")
                        rel = "minecraft/" + path.relative_to(game).as_posix()
                        if rel.casefold() in seen:
                            raise ValueError("Case-insensitive path collision")
                        seen.add(rel.casefold())
                        z.write(path, rel)
        except BaseException:
            raw.close()
            output.unlink(missing_ok=True)
            raise

def self_test():
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        src = root / "legacy"
        game = src / "minecraft"
        (game / "saves").mkdir(parents=True)
        (src / "instance.json").write_text(json.dumps({"mc":"1.21.1","loader":"fabric","loader_version":"0.16.14"}))
        (game / "saves/world.dat").write_bytes(b"world")
        (src / "accounts.json").write_text("not migrated")
        out = root / "export.zip"
        convert(src, out)
        with zipfile.ZipFile(out) as z:
            assert z.read("minecraft/saves/world.dat") == b"world"
            assert "accounts.json" not in z.namelist()
            assert json.loads(z.read("mmc-pack.json"))["components"][1]["uid"] == LOADERS["fabric"]
        assert (game / "saves/world.dat").read_bytes() == b"world"
        print("Migration fixture PASS")

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("source", nargs="?", type=Path)
    p.add_argument("output", nargs="?", type=Path)
    p.add_argument("--loader-version")
    p.add_argument("--self-test", action="store_true")
    a = p.parse_args()
    if a.self_test:
        self_test()
    elif a.source and a.output:
        convert(a.source, a.output, a.loader_version)
        print("Import this ZIP via Add Instance / Import.")
    else:
        p.error("source and output are required")
