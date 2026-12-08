# Alpha 2 benchmark baseline

2026-12-08 — [Benchmark #10](https://github.com/Felykxzy/ZexoraLauncher/actions/runs/48078419329), commit `07591ec43cf1abf79b6cc2624cbef5bae5cfa39c`.

Five alternating pairs, checksum-verified reference save, seed 20261208, 30 s warmup, 20 s measurement, view distance 12. Linux CI software rendering; vanilla renderer remains active in both modes.

| Pair | Vanilla FPS | Engine FPS | Vanilla 1% low | Engine 1% low |
|---|---:|---:|---:|---:|
| 1 | 14.0 | 12.9 | 8.5 | 7.0 |
| 2 | 13.8 | 13.4 | 7.8 | 8.1 |
| 3 | 13.8 | 13.0 | 9.4 | 7.5 |
| 4 | 14.0 | 13.1 | 8.5 | 7.6 |
| 5 | 13.4 | 13.3 | 8.2 | 7.5 |
| Median | 13.8 | 13.1 | 8.5 | 7.5 |

Median paired relative delta: average FPS **-5.8%** (range -7.9% to -0.7%); 1% low **-10.6%** (range -20.2% to +3.8%).

Acceptance: all ten measurements must validate; both median paired deltas must be no worse than baseline. Repeat promising results before claiming a gain. Software rendering does not establish real GPU performance.

## GPU cache checkpoint

[Benchmark #13](https://github.com/Felykxzy/ZexoraLauncher/actions/runs/48084742568), commit `a143b3e61c675fa9cf2e328c27fca6115d884202`. Both attempts validated all ten measurements. Attempt 1: -5.5% average FPS, +7.3% 1% low. Attempt 2: -5.2% average FPS, -8.2% 1% low. Both meet the original acceptance threshold; improvement magnitude is not established. Retain optimization provisionally. Use the repeat result (-5.2%, -8.2%) as the next checkpoint, retaining original baseline for history. Reference saves are identical within each run, not necessarily across runs.

## Matrix Reuse checkpoint

[Benchmark #15](https://github.com/Felykxzy/ZexoraLauncher/actions/runs/48096692926), commit `5757663856591cabf7fa9958f071342d8bcc0a92`. Attempt 1: -5.6% average FPS, +2.8% 1% low (average FPS failed threshold). Attempt 2: -2.0% average FPS, -5.3% 1% low; both pass the GPU cache checkpoint (-5.2%, -8.2%). All ten measurements validated in each attempt. Accepted per explicit repeat-test decision rule. New provisional checkpoint: -2.0% average FPS, -5.3% 1% low. Software rendering and between-run scene/runner variability limit causal conclusions. Build #68 and AutoTest #33 succeeded.
