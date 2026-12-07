# Zexora Engine Alpha 1 — Windows x64

Test candidate: Build #20, commit 21e5f7b9aa76f6bccf1ba8df66033ddff0847613.
Download: https://github.com/Felykxzy/ZexoraLauncher/actions/runs/47929110771/artifacts/16106919851

1. Extract the outer GitHub artifact ZIP to obtain zexora-engine.zip.
2. In Zexora Launcher use Add Instance > Import, select the inner ZIP. If using the experimental toolbar action, select local ZIP import.
3. Select Java 21 and sign in with your licensed Minecraft account.
4. Launch Minecraft 1.21.4, open Options > Zexora Graphics, enable Native probe, Save and apply, then restart the game.
5. Create a disposable test world. Enter a section containing stone or dirt. Look for the preview in the upper-left HUD.
6. Record GPU model, driver, screenshot and relevant ZexoraEngine lines from latest.log. A black preview may indicate an empty supported section or rendering failure.
7. To disable the experiment, switch Native probe off, save and restart.

Windows and Linux compilation and Rust tests passed. macOS was cancelled. No actual in-game test has been verified. Vanilla rendering remains active. This is a HUD preview, not a replacement world renderer. Do not use production worlds for the first test. No FPS improvement is claimed. The artifact is not a published GitHub Release and expires March 7, 2027.
