# Zexora Launcher — 3.0.0 RC 1

Independent experimental Minecraft launcher based on [Prism Launcher](https://github.com/PrismLauncher/PrismLauncher), derived from MultiMC and PolyMC. **Not endorsed by or affiliated with Prism Launcher.**

This branch is a C++/Qt migration experiment, not a replacement for the existing Zexora 2.x launcher.

## Alpha 5 scope

- Independent name, app ID, executable, configuration and default data directory.
- Automatic migration from other launchers disabled.
- Upstream Microsoft, CurseForge and Imgur API credentials disabled; corresponding features require authorized configuration. No upstream automatic updates.
- Existing Prism engine remains substantially unchanged. Public upstream metadata, translations, legacy libraries and help endpoints are retained for compatibility, subject to their availability and terms.
- Experimental CI for Windows, Linux and macOS. Artifacts are for development testing, unsigned, not production installers or official releases. Linux install tree may require system Qt/runtime libraries.
- Original Zexora golden cube restored for application, Windows, Linux and macOS icon resources; dark/light color palettes ported from 2.x, branded toolbar and library header. Existing Prism actions and instance model remain intact.
- The native Prism layout is intentionally preserved. Zexora Eclipse replaces the built-in cat choices; original artwork and notices remain in the source, and custom background packs remain supported. The background is optional with adjustable opacity.
- The unused news strip is hidden when no news feed is configured. Zexora-specific 2.x features beyond branding are not yet ported.

[Build and test status](https://github.com/Felykxzy/ZexoraLauncher/actions) · [Issues](https://github.com/Felykxzy/ZexoraLauncher/issues)

## License and credit

GPL-3.0-only; see [LICENSE](LICENSE). Original copyright notices, source history and third-party licenses remain intact. The upstream README and credits are preserved in [UPSTREAM_README.md](UPSTREAM_README.md). Source changes in this fork are public. Upstream workflows are archived, not run by the fork.

## Native UI AutoTest

Linux CI runs the built executable in a virtual X11 screen with a separate disposable data directory, opens five actual windows in dark and bright themes and captures the library with Eclipse enabled and disabled, verifies representative Latin/Cyrillic font coverage, the fork logo and the background toggle, and uploads one PDF plus original PNGs and logs. A failed UI check fails the Linux job. The test mode is opt-in at compile time and requires explicit CI fixture settings. Windows/macOS only run the existing unit tests for now. No real accounts, mod downloads, Minecraft gameplay, or translated UI are covered by this smoke test.

## GameTest (Alpha 5)

The CI-only opt-in test exercises actual online metadata resolution and launch-profile assembly for pinned Vanilla, Fabric, Forge, NeoForge and Quilt versions. A separate native run requests the existing official Vanilla demo mode with no account. Success requires a Minecraft Java window owned by the isolated test process group and render-thread log evidence, with a screenshot. Reports and logs are uploaded even after failure. No authentication or entitlement checks are modified. No full game, mod installation, modpacks, or modded gameplay is claimed. The feature is restricted to disposable fixture directories and Linux CI test builds.

## macOS build cache

Release CI uses ccache for C/C++ compilation on macOS with a separate 2 GB cache for the universal build and compiler-content checking. Subsequent builds may reuse unchanged compiled objects. Intel and Apple Silicon support, LTO, build parallelism, and all test steps remain unchanged. Cache statistics appear in the job summary; the first run is a cold cache and link time is not cached. Running builds are no longer cancelled by newer pushes to the same branch.

## Alpha 5 distribution

CI builds a per-user Windows installer and archive, universal ad-hoc-signed (not notarized) macOS DMG/ZIP, and Linux AppImage/tarball. A v3.0.0-alpha.5 tag triggers the tested prerelease pipeline with SHA256 checksums. Normal develop pushes only build artifacts. The launcher checks its own GitHub release tags and opens the release page only with user confirmation; automatic executable replacement is intentionally disabled until signed update infrastructure exists. Existing Microsoft client ID and CurseForge key overrides are retained; no credentials are bundled and full account integration remains unverified. The native Modrinth test imports an isolated generated mrpack with a real Modrinth file and verifies hash, overrides and an unrelated existing save. Windows installer tests install/reinstall, not all upgrade or uninstall paths. Upstream notices are retained.

## 3.0.0 Beta 1 — Stability

Windows/Linux preview. In-place Modrinth/CurseForge updates require a local instance snapshot in hidden sibling directory `.zexora-backups` before old files are touched. Close the game; insufficient space or symlinks stop the update. Restore manually with launcher closed, not automatic rollback. Library, release and backup messages support RU/UK; CI checks EN/RU/UK. Progress bars handle large totals; speed/ETA handles zero rates; finished subtask widgets released. Modrinth validates paths, SHA-512 and HTTPS. Legacy 2.x: close both launchers, run `python tools/zexora_migrate.py /path/to/old/instance /path/to/export.zip` (use `--loader-version` if unpinned), import ZIP as a new instance. Review mods before launching. Prism ZIP import remains available. No account credentials or custom commands copied by legacy converter. CI attempts official demo launch with all four loaders (no ownership bypass or third-party mod compatibility claims), records loader evidence and screenshots; UI tests record first-screenshot latency including intentional test delays and sampled peak launcher RSS, not benchmark improvements. Authenticated full-game play, broad security audit and full rollback remain outstanding.


## RC 1 development (not a release)

Zexora Doctor is available in Help: choose a local Minecraft log to get rule-based hints in EN/RU/UK. It does not upload logs, change files, or claim an AI diagnosis. The experimental builder CLI resolves explicitly selected Modrinth mods and required dependencies for one Minecraft/loader combination, rejects known conflicts and unsafe filenames, and creates an mrpack for the existing importer. Example: `python tools/zexora_builder.py --mc 1.21.1 --loader fabric --loader-version 0.16.14 --output example.mrpack sodium lithium`. Loader version must be supplied and checked by the launcher. No language model, backtracking solver, live compatibility guarantee or native builder UI yet. Existing native playtime and shortcuts are retained. Backup recovery to a new sibling instance is available via the migration script's --restore-backup option with the launcher and game closed. Authenticated gameplay, signed updates, native migration/backup UI and macOS qualification remain release gates.

The Help > Zexora backups menu creates a snapshot of the selected stopped instance and restores completed snapshots as a new instance. Existing instances are not overwritten. Large copies currently run synchronously; close other launcher processes before modifying instance data. Native restore still requires CI and manual validation.

### RC1 tools integration
Help > Zexora Builder and Import Zexora 2.x open native dialogs backed by bundled Python scripts (Python 3 required). Existing import handles the generated archive. No Hub is planned for RC1. Shared AI remains disabled pending service validation. This is not release-ready until the new native paths have been tested. Automatic executable replacement remains disabled pending signed update infrastructure.

Optional AI suggestions use the existing Zexora /v1/mods protocol only when ZEXORA_SHARED_AI_URL is configured and the user consents to sending a description. The default remains disabled; model suggestions must match a real Modrinth title or slug and be reviewed before resolution. CI exercises catalog filtering with fixtures, not live inference. Native backup tests also restore a separate instance and compare original and copied files. No shared service is enabled by this commit.

### Experimental Horizon bridge (develop only)
Help > Horizon (Experimental) starts a user-selected, trusted installed Horizon launcher. First open setup and sign in to an account owning Minecraft; subsequent Play uses the upstream CLI. It sets HORIZON_LAUNCHER_HOME, HORIZON_HOME and HORIZON_LAUNCHER_LOCATION_FILE under horizon-experimental/, outside the configured Java instance directory. No Java instance files are imported or edited; Zexora does not bundle or download Horizon, change the Prism launch path, or share account credentials. The original upstream repository was unavailable during integration; no unverified mirror is used for distribution. This is process/configuration separation, not an OS sandbox. Do not point Horizon at existing Java worlds. Compatibility of the selected upstream binary and actual authenticated gameplay remain unverified. CI checks directory separation and environment variables only. No main branch or release changes.

### Microsoft account configuration
CI reads the public application client ID from the GitHub Actions repository variable `ZEXORA_MSA_CLIENT_ID`. Use only an application registration approved for the Minecraft authentication APIs; never store a client secret in a desktop launcher. If no ID is configured, the account page keeps Add Microsoft visible and explains the missing configuration instead of hiding it. A local override is already available in Settings > APIs; restart after changing it. Offline profiles retain upstream ownership verification. A real Microsoft sign-in has not been verified by CI.

## 3.0.0 RC 1 — Release candidate
Windows x64 installer and ZIP, Linux x86_64 AppImage and tar.gz, SHA256 checksums. The release is published from the exact tested develop commit only after both CI jobs pass. Packages are unsigned; macOS is deferred. Horizon is a separate experimental bridge, not bundled. Remote AI and real Microsoft authentication are not validated; approved OAuth credentials are required. Back up worlds before testing. Stable/main promotion is separate.
