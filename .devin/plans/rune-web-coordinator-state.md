# Rune migration coordinator state

Durable objective: execute `.devin/plans/rune-web-migration.md` RUNE-1..5 in order; unit+live+perf evidence at exact head SHA; operator merges; RUNE-2/3/4 stop at merge-ready.

Current phase: RUNE-1 implementation/verification.

Key routes and paths:
- Consumer isolated RUNE-1 worktree: `C:/sensorsdata/main/program/opencode-android-shell/_scratch_root/worktrees/rune-1`, branch `rune-web/1-upstream`, base `origin/main` `6445f110eef11a141a5328db270647640ee41001`.
- Do not use dirty main checkout branch `rune`.
- Local main was fast-forwarded to `origin/main` `6445f110`.
- Graphite CLI 1.8.6 works at `_scratch_root/rune-tools/graphite-1.8.6/node_modules/.bin/gt.cmd`; branch `rune-web/1-upstream` tracked with parent `main`. `gt submit` lacks Graphite token, so use gt for local topology and `gh pr create` for PRs as plan permits.
- Rust/cargo 1.99.1: `_scratch_root/rune-tools/rust/cargo/bin`; rustup home `_scratch_root/rune-tools/rust/rustup`; wasm-bindgen 0.2.129: `_scratch_root/rune-tools/wasm-bindgen/bin`.
- Set `CARGO_HOME`, `RUSTUP_HOME`, and PATH to those local tool dirs. Local cargo config has `[net] git-fetch-with-cli = true`.
- Direct GitHub is unreliable locally. Owner used `https://ghproxy.net/https://github.com/anomalyco/opencode-rune` for cloning. Cargo git deps on `https://github.com/anomalyco/rune` may need an env URL rewrite or explicit mirror handling; do not hardcode mirror as the committed default.
- Exact official server: isolated install `_scratch_root/opencode-243-exact/node_modules/@opencode/cli/bin/opencode.exe` reports `opencode v2.4.3` when `OPENCODE_DISABLE_AUTOUPDATE=1`. Global opencode auto-updated to 2.4.4 and must not be used for lane 6.
- `OPENCODE_SERVER_PASSWORD` can set test server password. Never print/persist it.
- Official v2.4.3 probes passed: first-read endpoints 200 and shapes compatible; SSE `/api/event` sends `server.connected` + heartbeat. Evidence: `.devin/plans/evidence/RUNE-1/release-server-endpoints-probe.json`, `release-server-sse-probe.json`, `release-server-shapes.json`.
- Verify research report: `_scratch_root/rune-workers/reports/verify-harness.txt` (complete; key details: Node static server with ETag/br/diag, own playwright dependency, JSPI preflight, a11y mirror, inline mock server, exact v2.4.3 binary, hash gate before browser).
- CI research report: `_scratch_root/rune-workers/reports/ci-caches.txt` (complete; key details: materialize upstream before cache, rust-cache workspace, wasm-bindgen cache, split zig/ghostty caches, extract wasm-bindgen version from Cargo.lock).
- Upstream reference clone `_scratch_root/rune-upstream` is now full at pin `89fc19b52c2587c901cc310f6d86aa3f0e45eebc` after disabling sparse checkout.

Active workers:
- RUNE-1 owner CLI session `chocolate-shirt`, process launched as `devin --model swe-2-flash-max --permission-mode dangerous ... prompt rune1-owner.txt`, output `_scratch_root/rune-workers/reports/rune1-owner.txt`. It is write owner; do not start overlapping writer until terminal or proven quiescent.
- upstream-build research session `sordid-milkshake` may still be active; verify-harness and ci-caches are complete.

Known plan/design risks:
- `.devin/` is untracked locally; evidence can remain untracked unless operator asks.
- RUNE-3 deletes files used by existing `package.yml`, but RUNE-5 is the PR that updates workflows. This may make CI red on RUNE-3/4 unless interpreted carefully; raise/resolve before RUNE-3.
- The plan's baseline byte counts predate current main v2.4.4 bundle; measure actual baselines instead of trusting stale numbers.
- `/loop` is removed in current Devin CLI in favor of `/goal`; no reliable self-injection mechanism found yet. Manual audit ticks are being performed.

RUNE-1 incremental state at ~22:22 local:
- Owner wrote `upstream-rune.json`, `scripts/rune-web/build.mjs`, `build.test.mjs`, `package.json`, `.gitignore`; implementation still active.
- Coordinator ran `node --test _scratch_root/worktrees/rune-1/scripts/rune-web/build.test.mjs`: 9/9 pass at that intermediate state.
- `package.json` currently pins `@opencode/cli` 2.4.3 and `playwright` 1.65.1. Playwright 1.65.1 was published 2026-11-13, so it satisfies the >7-day supply-chain preference.
- Cargo fetch probe is active and slowly progressing: `_scratch_root/rune-tools/cargo-fetch-probe.log`, cargo git db `_scratch_root/rune-tools/rust/cargo/git/db/rune-c9b805e9ed8a3730` growing. It uses env URL rewrite to ghproxy and isolated cargo home.
- RUNE-2 host research worker launched, report `_scratch_root/rune-workers/reports/rune2-host-research.txt`.
- Coordinator preinstalled Playwright chromium/headless-shell 159.0.8154.6 revision 1255 for package dependency `playwright` 1.65.1; install log `_scratch_root/rune-tools/playwright-install.log` exit 0.
- Owner probing exact server startup/auth behavior for verifier; any ephemeral password must not be copied into committed evidence.
- Coordinator launched baseline release build for future RUNE-2 measurements in `_scratch_root/worktrees/baseline-main` using `_scratch_root/rune-tools/run-baseline-release.sh`; log `_scratch_root/rune-tools/baseline-release-build.log`. Credentials are read from the zip at runtime and never printed. Expected output later: `webapp/build/outputs/apk/release/webapp-release.apk`; verify SHA-256 cert `760dc05fb4d1a125ed82cf9bff8eee622c7244d44b6ddc82a4c34e0b37b820e6` with apksigner before use.
- Baseline release build initially failed before configuration because only Microsoft JDK 25.0.4.1 is on PATH; Gradle 8.11.1 prints just `25.0.4.1`. Need a local JDK 17 (CI uses Java 17) before rerunning. Do not modify global Java installation; use `_scratch_root/rune-tools` and JAVA_HOME for the command.
- Baseline release build initially failed before configuration because only Microsoft JDK 25.0.4.1 is on PATH; Gradle 8.11.1 prints just `25.0.4.1`. Need a local JDK 17 (CI uses Java 17) before rerunning. Do not modify global Java installation; use `_scratch_root/rune-tools` and JAVA_HOME for the command.
- Owner wrote `scripts/rune-web/verify.mjs` (~477 lines) around 22:37. It implements hash verification before browser launch, local static server, official CLI spawn/auth, JSPI/runepresent/browser evidence, CPU lane option, screenshots, and redacted failure output. Coordinator has not yet independently reviewed or run it.
- Cargo full git dependency fetch is flaky through ghproxy but retrying and growing (about 256 MB at 22:39). A complete authenticated GitHub tarball for dependency commit `96cdb8d0c7d75ba23fea0107171741bf876b5b9c` was downloaded to `_scratch_root/rune-tools/rune-dep.tar.gz`; tree metadata `_scratch_root/rune-tools/rune-dep-tree.json` (5,931 entries, not truncated) and commit metadata `_scratch_root/rune-tools/rune-dep-commit.json` exist as fallback evidence/materials.
- First real Windows upstream build started 22:38 and progressed through most Rust crates, proving the cargo git dependency path eventually succeeded. It failed in `terminal` custom build because ghostty-vt zig dependency fetches from `https://deps.files.ghostty.org/{uucode...,translate_c...}.tar.gz` returned 400 to zig. Log: `_scratch_root/worktrees/rune-1/.devin/plans/evidence/RUNE-1/windows-build.log`. Direct `curl -I` to both URLs from coordinator returned HTTP 200, so this is likely a zig fetch/cache/proxy/client behavior issue rather than missing objects. Owner is actively investigating. Do not treat RUNE-1 build as failed permanently; fix root cause and rerun warm build.
- Zig/ghostty investigation: web search found exact ghostty/zig issue where `deps.files.ghostty.org` returns 400 to zig while curl gets 200; reported workaround in some environments is removing proxy env vars. This shell has no `HTTP(S)_PROXY` vars, so local cause is not yet proven. Downloaded both tarballs successfully with curl to `_scratch_root/zig-deps/uucode.tar.gz` and `translate_c.tar.gz`. Tried `zig fetch` network and `zig fetch file:///...`; both invocations hung and were killed, so manual zig-cache seeding is still unproven. Do not waste time repeating the same hung invocation without inspecting zig cache/locks/version semantics.
- Second zig experiment changed the failure: ghostty deps were fetched/seeded enough that zig now reports package hash mismatch for both `uucode` and `translate_c` (see latest `windows-build.log`). This is progress past HTTP 400 but a new root-cause question: zig version/hash semantics, wrong tarball content, or upstream ghostty/zon mismatch. Do not blindly edit upstream expected hashes; that would violate pin integrity. Investigate whether ghostty requires zig 0.17.1 while build provisioned 0.17.0, whether the tarball is wrong, or whether upstream intentionally relies on a cache. Owner active at ~566 messages.
- Web evidence: ghostty upstream itself uses the same URL/hash pair for `uucode`/`translate_c`; do not assume the pin is wrong. The new hash mismatch is more likely incorrect manual cache seeding/extraction layout or zig-version behavior. Relevant upstream note: these may be `.lazy` zf_vaxis compatibility entries, yet zig is fetching them in this build. Next diagnostic should inspect exact zig package-cache layout and use a correct `zig fetch` invocation rather than editing hashes.
- At ~23:05 owner remains active (~607 messages), investigating zig/ghostty. Latest build still ends at hash mismatch after earlier HTTP 400 was bypassed. No RUNE-1 commit yet. Coordinator context is tight; use this state file plus decision TSV as authoritative resume material.
