# Zexora 3.1.0 Alpha 1 — AI Builder + HORIZON

Experimental build based on the verified 3.0.0 Stable commit. Do not install over Stable.
Windows: extract the ZIP into a new folder; no installer. macOS: do not replace the Stable app bundle. Linux: separate archive/AppImage.
Default profile is separate (`-experimental-3.1` suffix). Use new independent test directories; do not add Stable's instance directories to Alpha. Back up worlds.

## Experimental features
- Help → Experimental features → AI Builder (Alpha): Python 3 is required. Select Minecraft, loader and exact loader version. Enter Modrinth project slugs manually, or optionally ask an already installed local Ollama model (fixed loopback endpoint, no cloud provider, no keys or automatic downloads). Model suggestions are untrusted; only exact matching catalog entries are proposed, reviewed by the user, then validated against versions, declared dependencies/conflicts, safe filenames and hashes. Generates a new mrpack for the existing native importer. No automatic launch, no guarantee of full mod compatibility. Fixture tests are not live model tests.
- HORIZON (Alpha): select a trusted installed upstream Horizon launcher. Separate paths and accounts, no automatic download, no Java world imports. Directory/environment separation is not an OS sandbox. Real upstream launch and gameplay are not yet verified.
- Stable features retained: Microsoft ownership checks, native Discord opt-in, backup/migration, Doctor. No changes to the published 3.0.0 release.

## Testing
Artifacts in GitHub Actions only. CI runs C++ and Python fixtures, Linux UI/official demo tests and platform packaging. Do not treat CI as proof of real local model inference or Horizon gameplay. Unsigned packages; Mac ad-hoc signature only. No public Alpha release until manually verified.
