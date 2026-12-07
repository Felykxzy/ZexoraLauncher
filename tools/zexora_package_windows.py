#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import argparse
import pathlib
import re
import shutil
import subprocess
import os
import zipfile

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tree", type=pathlib.Path, required=True)
    ap.add_argument("--out", type=pathlib.Path, required=True)
    ap.add_argument("--version", required=True)
    args = ap.parse_args()
    if not re.fullmatch(r"\d+\.\d+\.\d+(?:-(?:alpha|beta|rc)\.\d+)?", args.version):
        ap.error("Invalid release version")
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
    dirs = sorted({p.parent for p in files if p.parent != pathlib.Path(".")}, key=lambda x: len(x.parts), reverse=True)
    dirs = sorted(set(dirs).union(*(set(x.parents)-{pathlib.Path(".")} for x in dirs)), key=lambda x: len(x.parts), reverse=True)
    installer = out / f"ZexoraLauncher-{args.version}-Windows-x64-Setup.exe"
    def safe(p):
        s = str(p).replace("/", "\\")
        if any(x in s for x in ('$', '"', "\n", "\r")):
            raise ValueError("unsafe NSIS path")
        return s
    lines = ['Unicode true', '!include "MUI2.nsh"', 'Name "Zexora Launcher"',
             'RequestExecutionLevel user', 'InstallDir "$LOCALAPPDATA\\Programs\\ZexoraLauncher"',
             'InstallDirRegKey HKCU "Software\\ZexoraLauncher" "InstallDir"',
             f'OutFile "{safe(installer)}"', '!insertmacro MUI_PAGE_WELCOME',
             '!insertmacro MUI_PAGE_DIRECTORY', '!insertmacro MUI_PAGE_INSTFILES', '!insertmacro MUI_PAGE_FINISH',
             '!insertmacro MUI_UNPAGE_CONFIRM', '!insertmacro MUI_UNPAGE_INSTFILES',
             '!insertmacro MUI_LANGUAGE "English"', '!insertmacro MUI_LANGUAGE "Russian"', '!insertmacro MUI_LANGUAGE "Ukrainian"',
             'Section "Zexora Launcher"', 'SetShellVarContext current', 'SetOverwrite on',
             'IfFileExists "$INSTDIR\\portable.txt" 0 +3',
             'MessageBox MB_ICONSTOP "Portable directory detected. Choose a separate installation folder." /SD IDOK',
             'Abort']
    for p in files:
        parent = safe(p.parent) if p.parent != pathlib.Path(".") else ""
        lines += [f'SetOutPath "$INSTDIR\\{parent}"', f'File "{safe(tree / p)}"']
    lines += ['SetOutPath "$INSTDIR"', 'WriteUninstaller "$INSTDIR\\uninstall.exe"',
              'CreateShortcut "$SMPROGRAMS\\Zexora Launcher.lnk" "$INSTDIR\\zexoralauncher.exe"',
              'ClearErrors', 'CreateShortcut "$DESKTOP\\Zexora Launcher.lnk" "$INSTDIR\\zexoralauncher.exe"',
              'IfErrors 0 +2', 'DetailPrint "Could not create the desktop shortcut."',
              'WriteRegStr HKCU "Software\\ZexoraLauncher" "InstallDir" "$INSTDIR"',
              'WriteRegStr HKCU "Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\ZexoraLauncher" "DisplayName" "Zexora Launcher"',
              f'WriteRegStr HKCU "Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\ZexoraLauncher" "DisplayVersion" "{args.version}"',
              'WriteRegStr HKCU "Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\ZexoraLauncher" "UninstallString" \'"$INSTDIR\\uninstall.exe"\'',
              'SectionEnd', 'Section "Uninstall"', 'SetShellVarContext current']
    lines += [f'Delete "$INSTDIR\\{safe(p)}"' for p in files]
    lines += [f'RMDir "$INSTDIR\\{safe(p)}"' for p in dirs]
    lines += ['Delete "$SMPROGRAMS\\Zexora Launcher.lnk"', 'Delete "$DESKTOP\\Zexora Launcher.lnk"',
              'DeleteRegKey HKCU "Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\ZexoraLauncher"',
              'DeleteRegKey HKCU "Software\\ZexoraLauncher"', 'Delete "$INSTDIR\\uninstall.exe"',
              'RMDir "$INSTDIR"', 'SectionEnd']
    script = out / "installer.nsi"
    script.write_text("\n".join(lines)+"\n", encoding="utf-8")
    compiler = shutil.which("makensis") or r"C:\Program Files (x86)\NSIS\makensis.exe"
    subprocess.run([compiler, str(script)], check=True)
    script.unlink()
    with zipfile.ZipFile(out / f"ZexoraLauncher-{args.version}-Windows-x64.zip", "w", zipfile.ZIP_DEFLATED) as z:
        for p in files:
            z.write(tree / p, p.as_posix())
        if "-" in args.version and not (tree / "portable.txt").exists():
            z.writestr("portable.txt", "")

if __name__ == "__main__":
    main()
