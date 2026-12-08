# Alpha 2 profiling baseline

[Profile #1](https://github.com/Felykxzy/ZexoraLauncher/actions/runs/48128050255), successful.

| Stage | Calls | Total ms | Mean ms |
|---|---:|---:|---:|
| SNAPSHOT | 18 | 63.08 | 3.504 |
| MESH | 18 | 2.15 | 0.119 |
| UPLOAD | 18 | 82.47 | 4.581 |
| DRAW | 1439 | 1849.10 | 1.285 |

Draw calls: 12158. Peak sampled cache estimate: 3514896 bytes. Peak sampled Java heap: 790939760 bytes. Peak sampled pending: 0.

CPU wall-clock instrumentation under software rendering, not physical GPU timings. Stages have different invocation frequencies and worker time can overlap. Samples include startup/warmup; final partial interval may be omitted. Vanilla remains active. Prioritize safe replacement and boundary correctness over further micro-optimizations. Benchmark acceptance checkpoint remains -2.0% average FPS and -5.3% 1% low. Mesh Upload optimization rejected in #17 (-6.2%, 0.0%; repeat -2.3%, -5.6%) and reverted in 1a7f02d.
