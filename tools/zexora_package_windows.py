#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import argparse
import pathlib
import shutil
import subprocess
import os
import zipfile

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tree", type=pathlib.Path, required=True)
    ap.add_argument("--out", type=pathlib.Path, required=True)
    ap.add_argument("--archive-only", action="store_true", required=True)
    args = ap.parse_args()
    tree, out = args.tree.resolve(), args.out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    assert (tree / "zexoralauncher.exe").is_file()
    # Qt deployment excludes MSVC runtime; bundle the redistributable DLLs from the installed compiler.
    redist = os.environ.get("VCToolsRedistDir")
    if redist:
        for dll in pathlib.Path(redist).glob("x64/Microsoft.VC*.CRT/*.dll"):
            shutil.copy2(dll, tree / dll.name)
    for name in ("msvcp140.dll", "vcruntime140.dll", "vcruntime140_1.dll"):
        if not (tree / name).exists():
            # The VS dev shell sets the runtime directory; fail rather than ship a broken package.
            matches = list(pathlib.Path(os.environ.get("ProgramFiles", r"C:\Program Files")).glob(
                f"Microsoft Visual Studio/2022/*/VC/Redist/MSVC/*/x64/Microsoft.VC*.CRT/{name}"))
            if not matches:
                raise RuntimeError(f"Redistributable runtime {name} missing")
            shutil.copy2(sorted(matches)[-1], tree / name)
    files = sorted(p.relative_to(tree) for p in tree.rglob("*") if p.is_file())
    if args.archive_only:
        with zipfile.ZipFile(out / "ZexoraLauncher-3.1.0-alpha.3-Windows-x64.zip", "x", zipfile.ZIP_DEFLATED) as z:
            for f in files:
                z.write(tree / f, f.as_posix())
        return

if __name__ == "__main__":
    main()
