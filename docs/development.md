# Development Reference

Detailed procedures and feature contracts supplement the core rules in [AGENTS.md](../AGENTS.md).
Read the relevant sections before changing the corresponding tools or rendering behavior.
Run commands from the repository root.

## Developer Procedures

### Sharing Visual Demos

Use the [Weatherd demo folder on Google Drive](https://drive.google.com/drive/folders/1ngZZefexSrbusvlLpQ66zWepw7fnXsbr) for short clips shared in issue discussions. Link the relevant clips in the issue and label unreleased mockups as concepts. Check captures and embedded metadata for personal information before uploading. Keep source artwork and reproducible generators in the repository.

### Local Checks and Instrumentation

Run the pull-request checks with `./gradlew test :app:lint :app:detekt`.
Local Gradle uses Detekt 2.x with `detekt.yaml`; Codacy uses Detekt 1.x with `detekt.yml`. Keep their LongMethod limits aligned at 150 lines and retain the Composable exemption; the separate files preserve config validation despite incompatible option names.
Keep CyclomaticComplexMethod configured at 30 in both versions (`allowedComplexity` locally, `threshold` in Codacy), with `ignoreSingleWhenExpression: true` for exhaustive palette and settings dispatch tables; retain cohesive rendering passes rather than fragmenting them solely to satisfy a metric.
Codacy's separate Lizard complexity findings are not controlled by these Detekt configuration files.
The required CI `Test` workflow builds the debug app and Android test APKs and runs JVM tests, lint, and Detekt, but does **not** provision an emulator or execute Android instrumentation. Before opening any pull request, run the ordinary connected suite **locally** on a disposable emulator or device; record the command and result in the PR description. Building the Android test APK does not execute the tests.
Ordinary connected tests exclude the opt-in `ProviderEvaluationCaptureTest` and require exactly one device selected with `ANDROID_SERIAL`.
Task-level `--serial` is rejected: the pinned AGP version mutates its immutable CLI-serial list when a device matches, throwing `UnsupportedOperationException`; environment-based selection avoids that broken path.
The read-only preflight rejects the reserved `Pixel_Weatherd_Provider_Evaluation` AVD even when explicitly selected, so scheduled captures cannot be interrupted by ordinary Gradle instrumentation.
The experimental `android.experimental.androidTest.builtin_test_platform=true` option is unsupported and rejected during configuration, before device lookup; ordinary instrumentation retains the current test engine.
Before a full run on a disposable emulator, request host graphics with `-gpu host` and check the active renderer after boot. Automatic selection can pick software rendering even on a machine with a GPU. Substitute your AVD name and serial:

```sh
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$(dirname "$(dirname "$(command -v adb)")")}}"
"$sdk/emulator/emulator" -avd Pixel -port 5582 -read-only -no-snapshot -gpu host &
adb -s emulator-5582 wait-for-device
adb -s emulator-5582 shell dumpsys SurfaceFlinger | grep 'GLES:'
```

If the `GLES:` line is missing, wait for Android to finish booting and check again. `SwiftShader` or `llvmpipe` means software rendering; `ANGLE` alone does not establish hardware acceleration. If software rendering is still active, flag it before starting the suite: graphics-heavy tests can take much longer. Check `adb -s emulator-5582 logcat -d -s TestRunner:I | tail` for progress when Gradle is quiet.

Use a separate disposable emulator, substituting its serial below; connected-test teardown still removes Weatherd and its app data:

```sh
ANDROID_SERIAL=emulator-5582 ./gradlew :app:connectedDebugAndroidTest
```

For an existing emulator installation, update both APKs in place and invoke instrumentation directly:

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb -s emulator-5554 install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s emulator-5554 shell am instrument -w -e notClass xyz.attacktive.weatherd.data.provider.ProviderEvaluationCaptureTest,xyz.attacktive.weatherd.domain.render.LakeWallpaperCaptureSetup xyz.attacktive.weatherd.test/androidx.test.runner.AndroidJUnitRunner
```

Replace `emulator-5554` with the intended device serial; the data-backup and wallpaper-binding warnings in [AGENTS.md](../AGENTS.md#tools-and-environment) still apply.
Direct `adb` invocation bypasses Gradle's preflight and default filter: keep the explicit `notClass` argument and never target the reserved evaluation AVD for an ordinary suite.
The provider-evaluation harness below remains the explicit opt-in capture path; do not set `providerEvaluation=true` merely to silence an ordinary test report.
Settings navigation tests wake the device, dismiss a nonsecure keyguard, and retain a bounded 320×640 dp activity window through recreation so large displays exercise scroll restoration rather than skip it.
Navigation timeouts include activity state, the active accessibility tree, and window-manager diagnostics; assert the saved anchor remains visible with the first section off-screen, not exact pixel coordinates.
Resolve related accessibility nodes and their bounds from the same fresh root on every poll; label coordinates captured before recreation/scroll settling can no longer identify the visible slider.
Coordinate-based gradient-handle drags must let Compose scrolling settle before capturing both nodes from one fresh root. In [#449](https://github.com/Attacktive/weatherd/issues/449), the preview was already at scroll offset zero with correct handle bounds, but the scroll was still active when DOWN arrived; the scroll intercepted the gesture before the handle crossed touch slop. Accessibility-event idleness alone did not wait for that scroll to finish.
The gradient-editor test uses an empty Compose test rule: UiAutomation navigation polls advance its frame clock, accessibility scroll actions wait for Compose idleness, and the continuous drag uses Compose touch injection so input and recomposition share that clock. Do not wait for global Compose idleness on the continuously recomposing live preview, mix wall-clock shell gestures with a stationary test clock, retry the gesture, delay Apply, or change production drag handling to mask test synchronization.
Keep its test-only Espresso dependency at the stable AndroidX Test generation rather than Compose's older transitive minimum: Espresso 3.7.0 replaces reflective `InputManager.getInstance` access that fails on the API 37.2 emulator. The Compose BOM still controls the Compose test artifacts.
The same failure reproduced in the ordinary full suite before #448 (`1b49c8c3`: 278/279 passed), while #448's final head (`a3f35483`) passed 282/282 on the same host-GPU API 37.2 disposable emulator at 1080×1920/420 dpi. This establishes an intermittent pre-feature test race, not a sunlit-mote regression; the older #401 launcher stall remains a separate, unexplained observation.
Sunbeam fixtures pin the UTC cloud-placement day and compare rays over the same unobscured pixels each frame so foreground cloud occlusion is not mistaken for a ray-field discontinuity.
Instrumentation can leave the system wallpaper picker's existing preview activity holding a `CR DEAD` binding to the force-stopped app; launch preview-only validation with `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK` to obtain a fresh engine without replacing the selected wallpaper.

### Google Play Release Notes

For each beta, summarize user-visible changes since the preceding tag in the version-bump commit body, before the attribution trailers.
Write all 12 translations on every bump, including listings not yet enabled: `en-US`, `it-IT`, `de-DE`, `es-ES`, `fr-FR`, `ja-JP`, `ko-KR`, `pt-BR`, `pt-PT`, `ru-RU`, `tr-TR`, `zh-CN`.
Use one change per line and at most 500 Unicode code points per language, including newlines.
Keep the version-bump subject and the tag unchanged.
Repeat this block format for each locale:

```text
<en-US>
• Improved summer grass colors.
</en-US>

<it-IT>
• Migliorati i colori dell'erba estiva.
</it-IT>
```

Beta, production, and preview include `en-US` and `it-IT` by default.
Confirm each additional language is enabled in the app's Google Play Console store listing before adding its exact tag to the comma-separated GitHub Actions repository variable `PLAY_ADDITIONAL_LOCALES` (for example, `de-DE,fr-FR`).
Leave the variable unset or empty for the original two listings; remove a tag before disabling its listing.
Unknown tags and empty entries (including a trailing comma) stop note generation.
The workflows do not query Play Console to check this list.

For production, write a cumulative summary from the current production version (exclusive) through the chosen beta (inclusive).
Pass it in `release_notes` to **Promote to production** using the same blocks; they can also appear side by side on one line.
Run **Promotion notes** with the same range and input before the first expanded promotion to check the enabled languages and character counts without publishing.
A nonblank override must contain only valid, unique supported blocks separated by optional whitespace; invalid input stops preview and promotion, even for disabled languages.
Valid overrides for disabled listings are skipped with a diagnostic.

For each language, a valid production override wins.
Otherwise, use that language only if every version tag in the range has notes for it, keeping unique lines newest first and dropping older lines beyond the limit.
With no previous production release, use the target beta alone.
Missing, empty, duplicate, malformed, or oversized bump blocks do not count.
If English is missing, generate it for the beta or the full promotion range; never publish a partial translation history.
An empty or trailer-only bump needs no special handling.

### Signed Test Bundles

Run the existing **Release** workflow manually against the desired branch, or push a commit to a branch named `build-only/<purpose>`. Both paths build and verify a signed AAB using the normal release signing and artwork preparation, then retain it as a downloadable Actions artifact for 14 days. Neither path creates a GitHub Release or uploads to Google Play; only tag pushes publish. Reserve a unique version code before uploading a test bundle to Play, and do not reuse an already-uploaded code for a different bundle.

### Coffee Support

The preview coffee button opens [Ko-fi](https://ko-fi.com/attacktive) in an external app whenever preview controls are visible. Support is optional and unlocks no features. If no app can open the link, the preview shows a short message.

### Test Workflow Profiling

The required `Test` workflow splits JVM tests, Detekt, and both debug APK builds (`Build & Test`) from Android lint (`Lint`) across two parallel jobs gated by the required `Test` aggregator job, with **no emulator or connected instrumentation**. Android instrumentation must be run locally before opening a pull request, following the ordinary-suite exclusion and disposable-device preflight above. An all-green Test workflow does not mean any connected tests ran.
After JDK/cache setup in each worker job, the foreground Gradle gate streams output to Actions and `static.log`. Each gate owns its job result, with a 35-minute watchdog and a 36-minute step limit inside the 45-minute job; the `Test` aggregator job runs whenever the workflow is not canceled and fails unless both `Build & Test` and `Lint` succeed. Summary generation (one minute) and artifact upload (three minutes) never wait for Gradle; they publish available evidence if the runner still permits it after cancellation. Automatic cancellation remains restricted to superseded runs of the same pull request; push/main runs use unique run IDs.
The static gate prefers `gnutimeout` when available and otherwise uses `timeout`. On Ubuntu 26.04, the default uutils `timeout` sends `SIGKILL` only to the wrapper after the five-second grace period; GNU also kills workers in the same process group that ignored `SIGTERM`.

`scripts/ci/ci_metrics.py` tracks dependency/cache setup and the static/build gate with monotonic timestamps; these are the only active phases in the required CI report. The reporter's `--no-instrumentation` option marks Android instrumentation as intentionally not run rather than inventing a zero-test pass or an absent-test failure. The older emulator/connected timing paths remain available for explicit local diagnostics and for interpreting historical records.
The static Gradle invocation retains `--console=plain --info --profile`; the summary distinguishes `FROM-CACHE`, same-runner `UP-TO-DATE`, executed tasks, and missing evidence. Task-cache hit rate is `FROM-CACHE / (FROM-CACHE + executed tasks with an observed build-cache key)`; a missing denominator is unknown, not zero.

The `Build & Test` job installs the hash-pinned `defusedxml` wheel from `scripts/ci/requirements.txt` in an isolated Python environment before exercising the reporting tools; XML with DTDs/entities is reported as unusable rather than expanded. `scripts/ci/ci_metrics.py` imports `defusedxml` lazily only when parsing Android test XML so the `Lint` job can run `mark` and `report --no-instrumentation` with the standard library alone. For local reporting-tool checks, install that requirements file in an isolated Python environment and run `python -m unittest discover -s scripts/ci -p 'test_*.py'`. Outside Actions, generated diagnostics default to the repository's ignored `build/weatherd-ci/`; `RUNNER_TEMP` and the CLI's explicit `--directory` remain available.

Each `test-diagnostics-<attempt>` artifact retains 14-day `Build & Test` Gradle logs/profiles, JVM test results/reports, and the phase summary, while `lint-diagnostics-<attempt>` retains `Lint` Gradle logs/profiles, lint reports, and its phase summary. Neither contains connected Android test results, device metrics, or ANR evidence because the workflow does not run an emulator. For intentional local diagnostics, `bash scripts/ci/overlap-test-gate.sh static` still defaults to the full combined task set (and accepts explicit Gradle task arguments when running a subset); run it before `bash scripts/ci/overlap-test-gate.sh instrumentation` with the disposable device selected as above. The latter retains its 30-minute Gradle watchdog and bounded failure-only ANR/window/process captures.
For timing comparisons, record each run ID and attempt, runner image, event/ref, dependency-cache state, task-cache outcomes, phase durations, and job timestamps. Archive artifacts between attempts, retain outliers, and compare end-to-end runtime and runner job-seconds rather than treating only Gradle durations as billed usage. Change one cache variable at a time and never give two actions ownership of Gradle User Home.
The retired emulator-heavy Test workflow's measurements and failure diagnostics below are **historical**, not evidence that the current CI still runs instrumentation.

#### Baseline and Outlier Evidence (#349)

The unchanged-source baseline uses [run 40174702312](https://github.com/Attacktive/weatherd/actions/runs/40174702312), attempts 1–3, at `30e72946a6a2919d27238004a09bba4d4eca9d2b`, on `ubuntu-24.04` image `20261012.334.1`, Temurin `21.0.12+1`, with Gradle `9.8.2`, AGP `9.4.1`, Kotlin `2.4.21`, and KSP `2.3.12`.
All attempts passed the existing push/main gate.
Workflow wall time is `run_started_at` through the Test job's completion; runner consumption is the Test job's `started_at` through `completed_at`, not the deprecated billing API's zero-valued public-repository durations.

| Baseline attempt | Workflow seconds | Runner job-seconds | Static Gradle seconds | Connected Gradle seconds | JDK/cache setup seconds | Post-JDK cache step seconds |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 470 | 468 | 373 | 78 | 2 | 3 |
| 2 | 496 | 492 | 333 | 140 | 7 | 0 |
| 3 | 483 | 480 | 347 | 110 | 8 | 0 |

Attempt 1 reported `gradle cache is not found` and a competing cache-save reservation; attempts 2–3 restored the dependency cache, and all three restored the independent wrapper cache.
Task build caching was disabled and all three logs contain zero `FROM-CACHE` tasks, so there is no baseline task-cache hit-rate denominator; dependency-cache hits are not task-cache hits.

The retained [33-minute outlier](https://github.com/Attacktive/weatherd/actions/runs/40052071132) logs say `Emulator booted.` at `2026-10-24T01:59:08.6357415Z`, `Static gate passed.` at `02:05:11.1973387Z`, and `Running tests on devices: test(AVD) - 15` at `02:05:16.3883089Z`.
The next output appears at `02:29:51.8895454Z`, a 1,475.50-second silent interval after instrumentation started; `BUILD SUCCESSFUL in 24m 40s` follows.
This localizes the delay after boot and the static gate, but cannot distinguish a slow test body, ADB/device stall, or test-runner overhead retrospectively.
Do not attribute that historical delay to emulator boot or KVM without additional evidence.

#### Measured Candidate (#349)

The matched candidate uses [run 40182492869](https://github.com/Attacktive/weatherd/actions/runs/40182492869), attempts 1–3, at `d8b29f415ca8f6905863a071f51adc4d53686e96`, with unchanged application and Android/JVM test source, required tasks, API 35 emulator configuration, runner image, and toolchain.
All three Test workflow attempts passed; dependency and wrapper caches restored in every attempt.
The table uses Actions timestamps and the two `BUILD SUCCESSFUL in ...` Gradle durations, including setup, reporting, artifact, and post-action overhead in workflow/job time.

| Candidate attempt | Workflow seconds | Runner job-seconds | Static Gradle seconds | Connected Gradle seconds | JDK/cache setup seconds | Post-JDK cache step seconds |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 331 | 328 | 171 | 130 | 7 | 0 |
| 2 | 340 | 337 | 179 | 126 | 9 | 0 |
| 3 | 508 | 504 | 268 | 200 | 12 | 0 |

| Measurement | Baseline | Candidate |
| --- | ---: | ---: |
| Median workflow seconds | 483 | 340 |
| Workflow range, seconds | 470–496 | 331–508 |
| Total Test runner job-seconds, three attempts | 1,440 | 1,169 |
| Dependency-cache hits | 2/3 | 3/3 |
| Task-cache hits / cache-keyed executions | Off; denominator unknown | 32/59 (54.24%) each |

In the preselected three-attempt comparison, median workflow time fell 29.6%, and aggregate Test runner job-seconds fell 18.8%, with the slower third attempt included rather than discarded; the later verification outlier below qualifies any broader cost or stability claim.
These are three-attempt measurements, not a prediction or a cold-start guarantee: the baseline includes one dependency-cache miss, the candidate is warm, push/main and PR events differ, and hosted-runner timing varies.
The two warm baseline attempts have a 489.5-second workflow median, so the improvement is not dependent on including the cold baseline row.
Earlier exploratory candidates are separate evidence, not matched samples: [40181095981](https://github.com/Attacktive/weatherd/actions/runs/40181095981) took 674 workflow seconds / 409 job-seconds including 265 seconds queued behind a canceled run; [40181918531](https://github.com/Attacktive/weatherd/actions/runs/40181918531) took 391 / 389 seconds before the reporting-only refactor.
The canceled run's reporter waited 257 seconds for the background build; canceled finalization now publishes partial evidence without that wait, with a regression covering the fast path.

The phase markers expose the overlap rather than counting boot plus build serially:

| Candidate attempt | Static/build seconds | Emulator provisioning/boot seconds | Post-boot static wait seconds | Connected invocation seconds |
| --- | ---: | ---: | ---: | ---: |
| 1 | 172.53 | 168.52 | 4.09 | 130.58 |
| 2 | 182.15 | 166.51 | 16.14 | 127.01 |
| 3 | 271.33 | 197.56 | 74.59 | 201.17 |

All three summaries report 183 Android passes, zero failures, and zero skips; the retained third-attempt XML also contains 553 JVM passes with zero failures/skips.
The connected phase reuses 84 `UP-TO-DATE` tasks and executes the connected-test task; `preDebugAndroidTestBuild SKIPPED` already appears in both baseline and candidate and is not a newly skipped test.
The slower third attempt retains 183 test starts/finishes, individual durations, and 14 device samples: no sampled ADB error, a maximum 0.273-second probe, and one-minute host load spanning 1.84–9.45 on four CPUs.
Its longest test is `SettingsNavigationTest.homeControlsAvoidSystemBarsAndDisplayCutouts` at 55.536 seconds; both static and connected phases also slow down, so do not attribute the entire wall-time increase to that test or claim a root cause from load correlation alone.
This demonstrates the new diagnostic path without sharding, weakening assertions, or imposing a test timeout.

The rerun artifact API exposed only attempt 3 after the benchmark, and an earlier uploaded artifact ID returned 404.
The first two attempts' phase/cache/result-count evidence above comes from retained attempt logs; only the third attempt's complete XML and per-test archive remained downloadable at collection time.
Future benchmark collection must download each archive between attempts, rather than relying on attempt-specific names alone.

#### Later Verification Outlier and Limits

The subsequent [final-head verification run 40184828037](https://github.com/Attacktive/weatherd/actions/runs/40184828037) passed at `2e2c1dd4733c34794dc99564e2307d79cdd7e3a2`, but took 888 workflow seconds and 885 Test runner seconds.
Its static Gradle invocation took 241 seconds; the connected invocation took 619 seconds.
The retained XML and runner start/finish timestamps localize 482.232 seconds, 77.8% of the connected interval, to three passing navigation test cases:

| SettingsNavigationTest case | Seconds |
| --- | ---: |
| toolbarBackReturnsToHubBeforeLeavingSettings | 237.784 |
| homeControlsAvoidSystemBarsAndDisplayCutouts | 162.243 |
| categoryScrollSurvivesReopeningAndRecreation | 82.205 |

All 183 Android cases still pass with no skips; 42 device probes report no ADB error, with a maximum 0.264-second probe.
This identifies the long tail within specific JUnit case intervals rather than emulator boot or unexplained Gradle setup; it does not identify the precise framework/fixture call that stalled, nor prove the historical 24-minute run had the same cause.
The navigation tests' selectors, synchronization, deadlines, and assertions remain unchanged; further tuning needs finer-grained evidence, not a shorter timeout or weaker coverage.

| Sample | Median workflow seconds | Mean Test runner job-seconds |
| --- | ---: | ---: |
| Baseline, three attempts | 483 | 480 |
| Matched candidate plus later verification, four observations | 424 | 513.5 |

Including this later observation leaves the median lower but raises mean Test runner use 7.0% above the small baseline sample.
Retain task caching for the measured static-work reduction—the static Gradle median is 210 seconds across these four observations versus 347 baseline seconds—but do not claim that overall runner cost or instrumentation stability is now reliably lower.
The normal-path speedup and the unresolved navigation tail must both remain visible in delivery reports.

#### Cache Ownership Decision

`Test` (`.github/workflows/test.yaml`) uses commit-pinned `gradle/actions/setup-gradle` with `cache-provider: 'enhanced'` and `cache-read-only: ${{ github.ref != 'refs/heads/main' }}` ([#685](https://github.com/Attacktive/weatherd/pull/685)), splitting the Gradle User Home cache per job ID (`build-and-test` and `lint`) so version-bump edits to `app/build.gradle.kts` no longer bust the entire task cache and `main` runs refresh both jobs' task outputs independently without colliding.
`actions/setup-java` (`cache: 'gradle'`) remains the Gradle User Home cache owner for `codeql.yaml` and `release.yaml`; its [primary-key save guard](https://github.com/actions/setup-java/blob/v6/src/cache.ts) skips saving after an exact dependency-cache hit.
The [setup-gradle enhanced provider](https://github.com/gradle/actions/blob/v6.4.0/DISTRIBUTION.md) uses separate Gradle Terms of Use (free for public repositories) and is configured explicitly rather than implicitly.
Never enable both setup-java Gradle caching and setup-gradle Gradle User Home caching in the same workflow.

CodeQL's manual traced build explicitly uses `./gradlew --no-build-cache assembleDebug`, while retaining dependency caching.
The initial global-cache candidate restored `compileDebugKotlin` and `compileDebugJavaWithJavac` from cache, leaving CodeQL with `CodeQL could not process any code written in Java/Kotlin`.
The analysis build must execute compilation for extraction; do not remove this override or disable analysis to make a cached build appear green.

### Diagnostics and Report Collection

**Settings → Advanced → Diagnostics** provides a reusable opt-in local journal and report-sharing flow.
For wallpaper crashes or freezes such as [#596](https://github.com/Attacktive/weatherd/issues/596), enable **Capture diagnostic events** before opening the system wallpaper preview or applying the wallpaper. Note the approximate time and what happened (for example, dismissing the preview or waking the phone). After reopening Weatherd, review **View and share report** before sharing it with the issue. Turn capture off when finished.

Within each process session, use the engine and surface identifiers to distinguish the picker preview from the applied wallpaper and follow surface creation, size changes, visibility, and destruction. The journal records the canvas backend, the first successful post per surface, the first lock failure in each streak, and post failures. A post means the app submitted the frame, not that Android displayed it. Visibility does not identify screen power state. Missing events cannot establish which surface caused a native crash.
Capture is off by default, independent of appearance presets, and retained across process restarts and in-place app updates until explicitly disabled.

For the current widget investigation (#284):

1. Enable **Capture diagnostic events**, ideally before the next app update.
2. Leave the failing widget in place and tap it once; note the approximate time and whether Weatherd opened.
3. Return to **Advanced → View and share report**, review the selectable text, then tap **Share**.
4. Use Android's chooser to copy or send the report, then paste the text or attach a saved copy to #284; nothing is uploaded automatically.
5. Disable capture when finished; this keeps existing evidence. **Clear diagnostic logs** requires confirmation and removes the retained records without changing the capture toggle.

Installing an instrumented update or re-adding the widget can change the failing launcher state; a successful tap afterward does not disprove the original report.
If the failure remains, collect it before re-adding the widget, then obtain a second report after a successful tap for comparison.

The private, no-backup journal retains up to 64 KiB in two bounded generations.
Serialized background writes record widget lifecycle/publication attempts, receiver delivery, WorkManager enqueue requests and completions, worker IDs/attempts/outcomes, and sanitized activity lifecycle/intent metadata.
The report adds app/Android/device/launcher versions, wall and monotonic timestamps, process-session IDs, per-session sequences, and storage/loss/rollover health.
It excludes coordinates, place names, weather payloads, arbitrary external intent strings/data/extras, and exception messages.
Enqueue completion under `KEEP` does not prove that the proposed work ID was accepted; correlate it with the actual worker ID.
An update marked `sent` establishes only the app-side publication call, not launcher consumption.
The journal is best-effort: abrupt process death can lose queued events even with zero reported drops, and missing app-side events cannot establish the launching caller or a launcher-specific fallback.
System activity-launch logs may still be needed; do not close #284 merely because a generic emulator capture succeeds.

### Automated Station Evaluation

The local harness uses the real Android provider-comparison service and report formatter on a dedicated emulator, without changing release behavior or provider defaults.
Requires Python 3.10+, the Android SDK, and debug app/test APKs.
The configured SDK directory is trusted local developer configuration; only allowlisted `adb` and emulator binaries execute, without a host shell.
Use a verified Italian station's exact published coordinates via the existing manual-location settings (`MANUAL_STATION`), not a nearby city center.
Station IDs contain four ICAO letters, such as `LIRF`; lowercase is normalized before fixed-host HTTPS observation requests.
GPS, device-location permissions, and an onsite tester are not required; keep the simulator disabled and **Tester observed: UNSURE**.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
python3 scripts/evaluate-providers.py clone --source Pixel
python3 scripts/evaluate-providers.py boot --port 5556
python3 scripts/evaluate-providers.py install --serial emulator-5556
python3 scripts/evaluate-providers.py capture --serial emulator-5556 --station LIRF
python3 scripts/evaluate-providers.py collect --serial emulator-5556 --station LIRF --count 0
```

- The headless clone is `Pixel_Weatherd_Provider_Evaluation`; preserve the source AVD hardware/system-image configuration but start with fresh app data, never copied userdata, snapshots, accounts, or photos.
- Creation retains the pristine source config, generated config/registry, and creation ledger under `captures/provider-evaluation/emulator/`.
- Refuse existing AVD targets rather than replacing them; mutating device commands require an explicit emulator serial whose AVD name matches the evaluation clone, never the original `Pixel` or physical devices.
- Choose a free even port if `5556` is occupied and use its corresponding serial throughout.
- `collect` runs in the foreground at fixed UTC boundaries, every 30 minutes by default; keep the host and clone running and stop with Ctrl+C, without a login service or concurrent collectors on the same clone.
- `--count 1` runs one scheduled capture; `--interval-seconds` changes cadence; scheduled runs default to `ROUTINE`, while one-off `capture` defaults to `DIAGNOSTIC`, excluded from summaries.
- Each unique `captures/provider-evaluation/runs/` directory retains unchanged `report.txt`, all provider statuses, `capture.json`, station metadata/source/retrieval time, instrumentation output, and observation/match revisions, including failed-collection diagnostics.
- Store public station coordinates separately from the privacy-preserving original report; upload nothing automatically.
- Observation-fetch failures or missing time matches leave runs `PENDING`; retry on the next scheduled tick without replacing the original report.
- Bound matching to 48 hours after capture or 96 total attempts, including the initial attempt; append an `EXPIRED` revision with the last pending reason/count when exhausted, or immediately when outside the observation API's 30-day recent-retention window.
- Never fetch or rewrite expired matches; explicit rematching of previously matched captures can pick up corrections within the same bounds.
- A failed, missing, or bounded optional rematch preserves the usable `MATCHED` revision and scores; record it separately in `rematch-*.json`, using `SKIPPED` for bounds and the attempted match status otherwise, without requeueing it.
- Successful rematches may replace the scored revision, including corrected measurement eligibility.

```sh
python3 scripts/evaluate-providers.py match captures/provider-evaluation/runs/<run-directory>
python3 scripts/evaluate-providers.py summarize
PYTHONPATH=scripts python3 -m unittest discover -s scripts/provider_evaluation -p 'test_*.py'
```

Observations come from the [NOAA Aviation Weather Center API](https://aviationweather.gov/data/api/); retain raw METAR/SPECI records and use an inclusive ±15-minute tolerance with signed offsets.
Exact distance ties prefer the earlier observation independently of response order, for both capture-time and forecast-valid-time matches; keep those two comparisons separate.
Accuracy summaries deduplicate routine station/observation pairs and use shared eligible paired denominators against ItaliaMeteo.
Provider availability is successful samples divided by all obtained samples for that provider in eligible routine captures, without observation deduplication.
Report routine collection success separately as completed collections divided by all routine attempts, including failures before provider samples; incomplete collections are not successes.
Emitted `scoring_rules` freeze the pilot cloud-category mapping: automated or ambiguous sky reports are unscorable, never clear, and forecast trends are not observations.
Corrected reports require resolvable revision ordering; cloud categories remain unscorable because `COR` can replace the automation flag, while eligible temperature observations remain usable.
Evaluate temperature separately; cloud heights are not low/mid/high cover measurements, precipitation amounts are not scored, and descriptive results do not establish a provider ranking.
The instrumentation collector skips ordinary suites unless explicitly opted in by the harness.

Independent, offline satellite cloud-mask validation is described in [the satellite evaluation guide](provider-satellite-evaluation.md). It is diagnostic and does not change METAR scoring, provider defaults, or the collector.

### Google Play Vitals Monitoring

The existing `.github/workflows/google-play-vitals.yaml` runs daily at 00:37 UTC and supports `workflow_dispatch`.
It retrieves crash/ANR clusters using [Attacktive/google-play-vitals-action](https://github.com/Attacktive/google-play-vitals-action), comparing against the previous successful `play-vitals-snapshot` artifact; missing or expired artifacts establish a baseline without false-positive alerts.
Each run writes a job summary and a JSON report retained for 90 days; it does not file issues or dispatch notifications.

Prerequisites:

1. Enable the Google Play Developer Reporting API.
2. Give the Google Cloud service account **View app information (read-only)** permission in Play Console.
3. Store its JSON key as `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON`, reusing the deployment secret.
4. Enable the IAM API and IAM Service Account Credentials API in the service account's project.
5. Grant the account `roles/iam.serviceAccountTokenCreator` on itself per the [authentication action's access-token setup](https://github.com/google-github-actions/auth/tree/7c6bc770dae815cd3e89ee6cdf493a5fab2cc093#inputs-service-account-key-json).

## Weather State

### Temporary Weather Corrections

Use **Settings → Weather** or the weather-selection widget to match the displayed sky to local conditions. Picking a preset applies it immediately for 30 minutes, one hour (default), three hours, or until manually cleared. Picking again starts a fresh interval. The manual condition belongs to the display; the provider status, refresh action, and last successful forecast remain real.

Only the weather changes: the preset supplies cloud layers, precipitation, thunder, fog, humidity haze, and wind. Keep celestial timing automatic, including the normal offline solar fallback. Returning to live shows the latest available provider weather immediately, including its stale or unavailable status.

**Season** in the weather picker changes the same saved setting as **Appearance → Scenery & photos**. Choosing a season keeps the picker open and leaves the current weather and deadline alone. Returning to live weather or reaching the deadline keeps the selected season.

Measure the interval against elapsed time on the same boot, including device sleep; after reboot use the persisted UTC deadline, never extending it beyond the selected duration. Expiration must not require a network request, device wakeup, or periodic widget update. Cancel on changes of selected location mode or manual coordinates, not on a new device fix, a label update, or a provider change.

Temporary weather corrections do not transfer to a new phone, even when set to **Until cleared**. The new phone starts in Live.

### Last-Success Weather and Stale Status

The shared scene retains the last successful forecast while acquiring replacement weather, including after travel or a provider change. Failed requests preserve meteorological conditions instead of displaying the mostly clear no-history background.
Forecast refresh does not wait for the device’s city name. On Android 8–12L, the 15-second place-name timeout is best-effort: if the system geocoder is still blocked, Weatherd does not retry the same coordinates until that call returns.
`WeatherCacheRepository` stores one versioned `last_successful_weather` record in the existing private preferences DataStore: complete normalized weather, requested location/provider target, successful-refresh time, and the original place label when available.
Disk restoration is asynchronous and may not replace a newer in-memory success. Accepted successes feed one sequential persistence collector; unsuccessful and obsolete requests never write the cache. Unreadable, incompatible, or invalid-location records are treated as unavailable and read/encoding failures are logged.
Restored data starts stale and triggers acquisition rather than inheriting a successful-refresh throttle; subsequent failures retain normal bounded retry backoff. A failed refresh or missing location fix marks existing weather stale only while its requested target remains selected, and a target mismatch also marks it stale. Returning to a target whose retained success still matches clears another target's failure even when the successful-refresh interval throttles the request. A successful current-target response clears the warning; the ordinary interval between successful refreshes is not itself an error.
The shared `WeatherNotice` carries the original successful-refresh timestamp and available place name. Preview and wallpaper draw it once in the screen-effects pass, above dimming, independently of ordinary weather/location labels. The renderer caches localized text and layout, updates relative age by minute, fits long text to the viewport, and avoids the existing label block. Notice changes do not invalidate the backdrop.
**Settings → Weather → Current location** shows the localized condition and rounded temperature in the selected unit (°C or °F) from the same weather snapshot. If only one is available, it appears alone. For retained weather, the last-known notice precedes the reading.
**Hide stale-weather warning** is a Weather preference, defaults to `false`, and is not an appearance preset field. It hides the scene notice, including the no-history “Weather unavailable” notice, but never removes retained weather or stale status from Settings. There is no tap target or per-outage dismissal.
Simulator scenes never show live-weather warnings or enter the cache. Existing clock-derived solar lighting continues advancing while meteorological conditions remain retained.

Verification covers a changed device fix during a pending failed request, travel with original-place attribution, returning to a matching target after another target fails or lacks a fix, provider changes, recovery, offline repository/process recreation, malformed cache records, restart failure backoff, hidden normal labels, the warning toggle, simulator isolation, and Android rendering in both orientations.

## Rendering and Artwork

### Scene-Parameter Wiring

New render settings must follow the shared live/simulator/fallback wiring rules in [AGENTS.md](../AGENTS.md#scene-simulator-overrides-live-weather). For example:

```kotlin
// In SceneDebugPresets.kt
fun debugSceneParams(
	preset: ScenePreset,
	dayPhase: DayPhase,
	precipitationScale: Float = 1f,
	windScale: Float = 1f,
	cloudScale: Float = 1f
) = SceneParams(
	dayPhase = dayPhase,
	cloudiness = preset.cloudiness,
	fogDensity = preset.fogDensity,
	precipitation = preset.precipitation,
	thunder = preset.thunder,
	windFactor = preset.windFactor,
	precipitationScale = precipitationScale,
	windScale = windScale,
	cloudScale = cloudScale
)
```

### Custom Sky Gradients

**Settings → Appearance → Sky → Sky palette → Custom** adds a user-defined gradient alongside Natural, Warm, Pastel, Cyberpunk, and Clear Blue. Existing selections and defaults are unchanged. **Edit gradient** opens a full-screen editor with a raw-gradient preview; it does not simulate the current weather in that preview.

Choose two or three opaque colors with RGB sliders or a six-digit RGB hex value, adjust ordered stop positions by dragging handles, sliders, or numeric percentage entry, and select vertical, horizontal, or top-left-to-bottom-right diagonal direction. Reverse colors swaps endpoint colors without moving the stops. Two-color mode retains the hidden middle color and position; enabling three colors fits that stop between the current endpoints.

The editor owns a saveable draft. Picker confirmation updates only the draft, Reset restores only the draft's default gradient, and Cancel, toolbar Back, or system Back discards unapplied edits. Apply persists the complete gradient atomically through the ordinary settings-mutation path. Changing to a built-in palette hides the editor entry without erasing the last applied custom gradient.

Selected colors define the clear daytime base before existing brightness and saturation tuning. Dawn blends Natural dawn into the custom gradient with the existing daylight ramp; dusk transitions from custom daylight through Natural dusk into Natural night. Weather grayness and storm darkening affect every active color stop. Night brightness, readability controls, and photo-background precedence remain independent. The full gradient stays in the shared scene parameters for live weather, simulator, and fallback; backdrop invalidation observes active gradient changes but ignores inactive custom edits under a built-in palette.
When custom daylight influence is zero, use Natural's complete vertical gradient, including its stop geometry and twilight shaping, regardless of the saved custom direction or stop positions; fade complete gradients during the existing daylight/twilight ramps rather than snapping orientation at a phase boundary.

Preferences store the gradient as one normalized JSON value. Appearance preset schema v19 stores its colors, positions, direction, and two/three-color mode even when a built-in palette is selected; v1–v18 remain readable with an inactive default gradient. Invalid or future preset banks remain unreadable rather than being silently rewritten. Shader arrays are built in the cached-backdrop path, and the renderer reuses its computed palette while palette inputs are unchanged.

### Blue-and-Bronze Dawn Prototype

Natural and Clear Blue use an explicit three-stop dawn gradient: blue `#3A6797` at the top, blue-lavender `#8493B3` at 40% of scene height, and the existing bronze `#F6A984` at 88%.
The middle color replaces the renderer's inferred twilight midpoint for this gradient, raising warmth into the lower sky without an extra drawing pass or changes to the Sun, clouds, or scenery.
A low white-gold horizon veil (`drawDawnHorizonHaze`, bottom third `66–100%` of height with a golden bridge near `79%`) softens the lowest dawn band for `Natural`, `Clear Blue`, and the natural-dawn portion of `Custom` during early and sunrise dawn, peaks at `50%` progress, and fades continuously to zero by `85%` daylight completion without altering upper/mid sky hues, day/dusk/night, photo backdrops, or weather semantics.
It attenuates smoothly across the opaque overcast transition (`75–85%`, preserving clear-sky gaps between scattered clouds) and humidity haze (`0–0.25`) and disables during reported fog, precipitation, or thunder so atmospheric morning depth never stacks onto weather fog; `backdropSignature` reuses the cached dawn backdrop once daylight completion reaches `85%`.
The existing 50-85% dawn daylight ramp blends all three colors and moves the middle/end positions toward the ordinary daytime geometry; at 85% the selected daytime gradient is restored exactly.
Brightness and saturation scale every active sky stop and the dawn horizon veil's warm-gold and white-gold stops, while fog, precipitation grayness, and storm darkening operate before rendering.
Custom retains the existing complete-gradient crossfade from Natural dawn into the user's untouched daytime colors and geometry; photos retain precedence, while Warm, Pastel, Cyberpunk, dusk, and night keep their previous behavior.
The desktop preview mirrors the explicit dawn colors and geometry but still omits solar glow and vignette; it is not an Android screenshot.

Validation includes JVM stop/color/geometry and weather checks plus `DawnSkyGradientRenderingTest` for actual Android backdrop pixels, custom-transition continuity, and both orientations.
The reporter's visual approval remains required before releasing the experiment; the earlier instrumentation pass for the two-endpoint version does not validate this refinement.

### Cloud Formation Placement

Near and distant cumulus, the partly-cloudy support bank, and the legacy (`-PstormCloudPrototype=false`) overcast bank stack share a vertical lift of 12% of the viewport height in portrait and 4% in landscape (default builds use `StormCloudPrototype` in `drawCloudDrift`, documented in [storm-cloud-prototype.md](storm-cloud-prototype.md)).
This raises formations toward the upper sky while preserving cloud artwork, body size, population, opacity, tint, drift, and the relative spacing between decks; the smaller landscape lift limits top-edge clipping.
Keep cloud drawing, cast-shadow sampling, sun-edge sampling, and lunar transmission/halo sampling on the same translated geometry.
Cirrus, fog veils, the sky gradient and overcast ceiling, celestial positions, and scenery remain in place; do not translate the entire canvas or change weather classification to reposition clouds.
The shared renderer applies this composition to preview, live wallpaper, simulator, and fallback without a new setting or preset field.
Partly cloudy leaves irregular blue gaps between the sunlit foreground formations, with smaller, paler banks toward the horizon. Mostly cloudy fills more of the middle sky with a slower bank behind the foreground; it does not dim the crowns or darken the sky. Keep enough blue visible between layers to see their relative motion.
The [Android comparison](images/issue-528-fair-weather.jpg) shows both skies in the app preview and on the Home screen with the live wallpaper applied. Select the Partly cloudy daylight simulator scene and change Cloud Count from 100% to 106%, leaving cloud size and opacity at their defaults. The stills use a test-only zero wind scale to align the formations across captures; the Wind intensity slider starts at 10%. At the default 100% wind intensity, the layers drift at different speeds.
Mirror clear-sky placement changes into `scripts/preview-clear-sky.py`; Android rendering remains authoritative.

### Cloud Size Limits

Cloud Size is one global 50–150% setting for fair-weather, overcast, and rainy clouds, with the existing 100% default/reset.
An inline warning appears strictly above 125% in every weather condition, follows the current slider drag before saving, and clears at 125% or below or on reset.
Settings are saved when the user releases the slider or resets; Cloud Count, cloud opacity/contrast, Sun/Moon size, and precipitation intensity retain their separate ranges and defaults.
`CloudSizePolicy.kt` is the source of truth for range, warning threshold, and normalization.
Previously stored sizes such as 200% and legacy appearance presets clamp to 150% when read or applied, while non-finite values return to 100%; merely reading a saved preset bank does not rewrite it.
The same normalization applies to direct preset snapshots, live weather, simulation, offline fallback, and both cloud renderers.
The existing storm-cloud positioning, viewport lift, top-edge coverage, drift, and silhouette-based rain clipping stay unchanged; no fixed-bottom anchor or new vertical offset is introduced.
Use the ordinary local Android instrumentation suite with explicit `ANDROID_SERIAL` before PR validation, and visually check rain and fair-weather scenes at 100%, 125%, and 150% in portrait and landscape.
The 150% limit prevents the previous 200% extreme but does not establish acceptance against an affected-device screenshot.

### Cloud Material and Coverage

The corollaries:

- `CUMULUS_NEAR_ALPHA` stays near 255. `params.cloudScale` is the user's opacity preference and is the only scene-level control that should pull it down.
- Near formations share four hero sprites. The partly cloudy anchors retain their distinct crown, broad bank, and middle-distance shapes as cover increases; use seeded position and scale variation rather than changing their identities at the transition to mostly cloudy.
- Regenerate the fair-weather sprites with `uv run scripts/generate-cumulus-sprites.py`. Their crown lighting, blue-gray undersides, and translucent fringe come from first-party procedural artwork; do not sample reference photos or bake a sky background into the sprites. Sparse skies use the shared foreground artwork with their own placement profile.
- Sparse, scattered, and partly cloudy describe near placement populations. Keep the lower population at full alpha as the next grows; at the cloudiest dry end introduce the rear bank instead of another near population.
- The far deck is the exception because distance is carried by haze, size, and a dedicated pair of veil sprites; it also thickens with coverage.
- The hero sprites bake their own sunlit-to-shadow ramp, so `cumulusTint(DayPhase.DAY)` is pure white. Tinting daylight applies the shading twice and grays the crowns.
- Low-sun cloud lighting uses luminance-aware RGB grading (`CloudColorGrade`) at the `ColorMatrix` boundary during dawn and dusk, providing warm cream/golden highlights and cool slate-blue shadows without altering source or rendered alpha.
- Day and night use identity material grading; clear-sky base multiply tint smoothly transitions between night blue and daylight white without flat peach/orange overlays. Dedicated overcast banks use the [nighttime lighting contract](#nighttime-overcast-lighting) while preserving source artwork, alpha, and default-brightness rendering.
- Dry overcast banks receive phase grading, while rainy, snowy, thundery, dense-fog, and cirrus paths preserve identity treatment.
- Cloud contrast and material grading are RGB-only transforms on cloud artwork. They must preserve the source alpha mask exactly and stay independent of cloud opacity or coverage.
- Sky palette, brightness, and saturation customize the clear phase gradient; brightness also scales weather grayness, the overcast ceiling, and dedicated bank RGB lighting in every phase before weather darkening. Horizon haze also follows sky brightness without changing opacity. `NATURAL` at 100% brightness/saturation preserves the established appearance; stylized palettes and saturation must still yield to weather transforms.
- A dry sky keeps its full clear-day blue until `OVERCAST_GRAY_FLOOR`, where the overcast ceiling starts drawing. Graying earlier leaves white clouds with nothing to read against.

### Nighttime Overcast Lighting

The dedicated overcast banks retain their source artwork, alpha masks, placement, and drift; their RGB tint provides enough ambient night light to distinguish internal shading from the dark sky. When enabled, `StormCloudPrototype` receives this same overcast/snow/thunder RGB tint and phase grade (`storm-cloud-prototype.md`).
Sky brightness scales the weather-gray sky, overcast ceiling, and bank RGB tint in every phase, including fully overcast scenes where weather grayness replaces the clear-sky gradient; 100% preserves the established appearance.
The lower-sky horizon haze follows the same brightness scaling without changing its alpha ramp or geometry; it must not wash out dimming or become a dark band over a brightened sky.
Apply bank brightness once after the existing sunrise/daylight and sunset/nightfall ramps join night, dawn, day, and dusk; adjacent endpoints must still meet at nondefault brightness.
Snow lightening and thunder darkening still apply after the phase tint; storm darkening remains after sky brightness. Material grading, cloud opacity, and lunar transmission remain independent, and saturation/palette preferences do not recolor weather grayness.
This is a lighting correction, not new high-definition artwork or a blur/upscaling pass; affected-device graininess needs a matched comparison rather than an assumed resolution fix.
The clear-sky desktop preview does not implement the overcast bank stack; inspect Android renderer captures for this path.

### Snowfall and rain on foreground sceneries

Snow and heavy snow mix fine drifting flakes with a few larger, softer flakes close to the viewer. During snow only, the cloud banks and the edge where flakes appear move up together by another 3% of the screen height.
On **Lone tree** in **Winter**, tufts of dry grass, snow-capped rocks and fallen branches dot the meadow on either side of the path. These details are part of the scenery, independent of foreground Grass. Snowfall immediately blankets the meadow and hides foreground Grass without changing its setting. As drifts deepen, they bury more of the tufts, rocks and wood, the packed snow trail narrows, and snow gathers on the branches. The surface glints and the path walker's recessed footprints fill in faster. Each new visible session starts with the initial blanket. When snow stops, precipitation intensity reaches zero, or you leave the winter scene, the usual scenery and grass return.
In every **Lone tree** and **Village** season, rain darkens and adds a broken sky-lit wet sheen along the dirt trail or village lane (prewarmed off the render thread, drawn beneath foreground actors, and clipped below clouds), while expanding elliptical puddle ripples appear along the path and fine splashes appear across the surrounding meadow grass and wide-view extensions. On **Village**, the wet lane and ripples start strictly below the baked front fences, bushes, and well and fade in smoothly so they never bleed across the upper village square. **Treescape** adds rain splashes across its close-up wildflower meadow below the horizon, and **Rolling hills** adds subtler splashes confined to its sloped foreground grassy ridge (automatically skipped on wide landscape viewports where that foreground grass is cropped below the frame). All ground rain effects follow the scenery vertical position and rain intensity, independently of glass droplets, grass droplets, and Lake ripples. Global falling rain layers viewport-scaled, multi-opacity diagonal streaks with sparse pre-feathered out-of-focus foreground drops without per-frame blur filters.

### Snowfall Frost on Glass

**Appearance → Weather effects → Frost on glass** is off by default and stored in appearance presets; older banks default to off.
Opted-in snow and heavy snow grow frost inward from the viewport edges using the shared animation clock, leaving the center clear. A change away from snow, disabling the effect, or zero precipitation intensity clears it immediately; the next snowfall starts clear.
The shared screen pass draws frost above the world and below readability overlays and labels in preview and wallpaper, including simulation. It does not change snow particles, cloud clipping, cached backdrops, or the settled-scene frame policy.

### Scenery and Tree Artwork

**Appearance → Scenery & photos → Vertical position** moves the scenery up or down by up to 15% of screen height to clear launcher icons. Positive values raise it. Reset to 0% for the original framing. The sky, weather, grass, ground haze, and on-screen text stay in place. Photos use available crop space first, then zoom just enough to fill the screen. Appearance presets save the position starting with v44; older presets restore 0%.

**Appearance → Scenery & photos → Grass** adds windblown grass in front of any backdrop and trees. Select None and turn off Trees for grass against open sky. Grass defaults off. Height (40–130%) and density (40–180%) each reset to 100%. **Grass movement** scales the sway from weather and **Weather effects → Wind intensity** without changing other effects. At 0% the blades stay still; 50% is the new default and 100% restores the original sway. Turning Grass off hides the sliders without losing their values. Appearance presets save all three; older presets use the defaults for missing values. The blades follow foliage lighting and settle with the wallpaper. On hardware-accelerated Android 10+ surfaces, grass updates at up to 12 Hz independently of the scene frame cap; lighting and setting changes still take effect immediately.

During rain, droplets gather on grass blades, slide down them, or fall from their tips. Heavier rain brings more frequent droplets. Setting Grass movement to 0% stops sway, not rain. Droplets freeze with the wallpaper and disappear when precipitation intensity is zero, regardless of the glass droplets setting.

**Golden undergrass** appears under Grass when enabled, defaults off, and retains its saved selection while Grass is off. When enabled, a shorter seeded bed of warm golden-olive blades draws behind the foreground blades inside the same `GrassCache` `RenderNode` (12 Hz hardware cached), following foliage lighting and grass sliders without altering grass rain droplets or butterfly perches. Appearance presets save it starting with v45; older banks default off.

**Flowers** under Grass adds white daisies, red poppies, and small yellow blooms on any backdrop in Summer, including Auto when it resolves to Summer. They follow Grass height, movement, and lighting, not the backdrop’s vertical position. Turning Grass off hides Flowers without clearing it. Appearance presets save Flowers starting with v53; older presets default it off.

**Season** appears when Grass, Trees, Butterflies, or Fireflies is enabled, or when you select a seasonal backdrop (`Treescape`, `Lone tree`, `Village`, or `Misty forest`). It changes grass color without changing blade height or density: spring green, olive summer green, autumn gold, and pale winter straw.

Village places five staggered countryside cottages, fences, and small seasonal trees along a rolling valley horizon beneath the live sky and weather, leaving optional foreground Trees and Grass independent. The dirt lane passes through a small square with a roofed stone well and continues toward the hills. Narrower footpaths connect the cottages behind the fences. In wide views, extend the meadow and distant ridges sideways with seamless house-free tiles instead of stretching or duplicating cottages. Warm glowing cottage windows ease in through dusk, persist at night, fade through dawn, and attenuate with night brightness and effective fog without allocating per frame. Built-in subtle chimney wisps curl upward from three cottages using the shared animation clock, bending smoothly with wind, scaling by season (strongest in winter), staying active during snow, attenuating in fog and dark night brightness, and clearing during rain, sleet, or thunder. Regenerate the four-season village scenes and side extensions with `uv run scripts/generate-village.py`.

**Appearance → Scenery & photos → Cat and dog** appears only for Village, defaults off, and keeps its saved value when switching backdrops (appearance presets schema v43; older presets default off). When enabled, a tabby cat and a golden-brown dog run on the shared animation clock with uniform aspect-preserving depth scaling, soft ground contact shadows, and near-scenery lighting without per-frame allocations. In dry daylight both roam the meadow and dirt lane on stride-locked routes with smoothly blended posture transitions and turns, interacting through a recurring mini-story: meeting nose-to-nose in the lane to sniff hello, exchanging playful grounded bows that launch a chase loop across the meadow, and sharing a brief side-by-side sunny nap before stretching and returning to their cottages. Both settle into restful postures by their cottages at dusk/night (picking up a subtle warm highlight scaled by cottage window glow) and during calm snow, shelter indoors during rain, sleet, thunder, or heavy fog (`effectiveFogDensity >= 0.65`, fading smoothly from `0.35`), and freeze when the wallpaper settles.

**Appearance → Scenery & photos → Ground haze** defaults off and works on every backdrop, including photos. It draws a soft, gently drifting mist band hugging the bottom of the scene in front of the backdrop and foreground tree bases, and behind foreground grass blades so grass tips remain crisp. Visibility is strongest at dawn, fades to zero as daylight rises, remains absent during the day, eases in during late dusk, and holds at a fainter level through the night. Real weather fog and high-humidity haze smoothly attenuate the decorative band without altering weather classification, backdrop caching, or animation idle behavior. Appearance presets save the toggle (schema v39; older presets default off).
Ground haze intensity ranges from 0% (invisible) to 200%. The default and reset value of 100% gives the veil and wisps 50% more opacity than before. Turning off Ground haze hides the slider without losing its value. Appearance presets save intensity starting with v40; earlier presets use 100%.

**Appearance → Scenery & photos → Grandpa and grandma** is an optional Village detail. The couple sits on a bench beside the lane during dry daylight and goes indoors at night, in rain or snow, during thunderstorms, and in thick fog. The switch defaults off and stays saved when you choose another backdrop. It works independently of Path walker and Cat and dog. Appearance presets save it starting with v48.

Treescape, Lone tree, and Misty forest disable the optional Trees and Shape controls without rewriting saved preferences. Other backdrops, including None and Photo, retain the independent optional foreground trees.

**Misty forest** keeps three seasonal conifer ridges low beneath the live sky. Mist drifts between the ridges even in calm air, faster nearer the viewer and in stronger wind. Low clouds thicken it, while weather fog softens or replaces it. The mist pauses with the scene. Use **Vertical position** to move the forest and mist together below launcher labels. Regenerate the artwork with `uv run scripts/generate-misty-forest.py`.

Tree season offers Auto, Spring, Summer, Autumn, and Winter independently of tree shape. Spring is the unmodified legacy optional-tree artwork, manual choices are fixed, and Auto resolves the effective meteorological season from the selected device/manual latitude and UTC month, reversing seasons in the Southern Hemisphere. Auto falls back to Spring for unavailable/invalid location or latitudes within 15 degrees of the equator. UTC deliberately avoids a network time-zone lookup and may differ from the selected location's civil date close to monthly boundaries. Seasonal appearances recolor the optional tree sources' green foliage only while preserving each source alpha, trunk color, texture, composition, and geometry; up to three seasonal variants are cached per tree shape with immutable snapshot publication after worker-thread prewarming, so a late obsolete prewarm cannot evict the selected season and continues to receive existing near-scenery day/weather/fog lighting. The preview, wallpaper, and simulator use the same resolved season in `WeatherSceneProvider`, while saved settings and appearance presets retain the Auto selection. Newly empty settings stores default to Auto; older persisted preferences without a season key retain Spring (a fully empty legacy store cannot be distinguished from a clean install). A Preferences DataStore migration initializes the season key from the original store contents before any repository can read or write, including saving a first appearance preset; the first action cannot accidentally change Auto into Spring. In test stores created without that migration, the first explicit settings update also pins its inferred season. Disabled trees retain the saved choice. UTC season changes recalculate on the normal clock ticks or visibility resume and prewarm textures off-thread, using the existing scene refresh loop without additional background workers, weather requests, or frame-loop texture decoding.
Evergreen uses the multi-tree conifer composition; Broadleaf uses an inset left hero and a smaller independently grown right companion, leaving the upper-middle sky open.
Wind and **Wind intensity** bend optional Evergreen and Broadleaf trees progressively from fixed bases toward the crowns. Gusts travel between trees, with each tree recovering at its own pace and branches fluttering as the trunk settles. Ordinary wind has quiet intervals; strong wind keeps the crowns moving between gusts. Christmas decorations follow the hero tree. Calm air or zero wind intensity leaves the trees still, and motion freezes with the wallpaper.
The integrated Treescape roots remove photographed grass remnants and soften their meadow contact offline without changing the source canopy or placement. Neither Treescape nor Lone tree requires optional foreground sprites.
Keep the selected hero crown fully visible in portrait, landscape, and launcher scrolling without shrinking it to compensate for scrolling; both trunks remain grounded.
Lone tree places one deciduous tree near the low meadow horizon. A dirt path passes beside the tree and disappears over the hill, with two subdued hazy seasonal ridges behind the field. The same trunk, exposed roots, and branches carry pink spring blossoms, green summer foliage, red and gold autumn leaves, and traces of snow on bare winter branches. Seasonal wildflowers dot the meadow and wide-view extensions: white, yellow, and purple in spring and summer, sparser muted blooms in autumn, and none in winter. Summer adds daisies and red poppies, tall grass along the dirt path, and lavender to the right of the trunk. These plants follow the scenery lighting and **Wind intensity**, independently of the optional foreground **Grass**. The sky, weather, and optional butterflies remain live. In wide views, extend the meadow and distant ridges sideways with shadowless, pathless tiles instead of stretching the center, duplicating the path, or lowering the tree. Regenerate the meadow, side extensions, and crowns with `uv run scripts/generate-lone-tree.py`.
In all four seasons, wind bends Lone tree progressively from fixed roots. Its shadow, perched birds and swing follow the branches. Leaves and petals drift independently once released. Calm air or zero **Wind intensity** keeps the tree still, and motion freezes with the wallpaper.
**Appearance → Scenery & photos → Wooden swing** appears only for Lone tree and defaults off. It extends the lower left branch and hangs a wooden seat from it. Wind intensity controls the empty swing, which rests in calm air. Other scenery hides the switch without changing it. Appearance presets save the choice.

**Wooden bench** adds a seat in the shade between the swing and trunk in Summer, even with Path walker off. Enable both the bench and Path walker to show **Visit the bench**. The traveler sits for 20 seconds before walking back. The same dog, lantern, rain and pause rules apply as for the swing. With both visits enabled, the traveler alternates between the swing and bench on successive dry visits in Summer and visits only the swing in other seasons. These choices and **Bees** default off, remain saved when hidden, and are included in appearance presets starting with v49.

**Path walker** and **Pause between walks** are shared by Lone tree and Village. The walker defaults off. On Lone tree the traveler disappears behind the trunk. In Village the traveler follows the dirt lane past the well toward the cottages. The traveler wears a sage jacket in spring, a light shirt in summer, a camel coat and ochre scarf in autumn, and a dark coat and windblown red scarf in winter. Fading footprints follow each walk in winter or snowfall. The traveler carries an umbrella in rain and shelters in sleet, thunder, or heavy fog. At dusk and night a hand-held lantern lights the path. A dog follows only on Lone tree. Village’s **Cat and dog** setting stays independent.

**Pause between walks** sets the gap after each trip from 15 to 300 seconds in 15-second steps. With both Path walker and Wooden swing on, **Visit the swing** lets the traveler emerge on the other side of the tree, sit and sway for 20 seconds, then turn and walk back. The dog waits beside the swing and the lantern rests on the ground. In rain the traveler takes the usual one-way walk instead. Rain starting or stopping along the path does not restart the walk. Once the traveler reaches the tree, the current trip and pause finish before the route can change. The traveler and swing freeze with the wallpaper. Hidden choices are retained. Presets before v46 default Path walker off; presets before v47 use a 45-second pause and leave Visit the swing off.
Lone tree sheds occasional pink petals in spring, rare green leaves in summer, and red, orange, and gold leaves in autumn. Bare winter branches shed nothing. Foliage falls even in calm air, drifts farther with Wind intensity, and settles with the wallpaper.
Lone tree hosts sparse, deterministic songbird visits when **Birds** is not Off, leaving distant sky flocks unchanged. One to three small birds fly in from beyond the viewport edges on an independent 48-second cadence, perch on distinct four-season branch anchors or pass through, follow near-scenery lighting, and stay grounded at night or during precipitation, fog, thunder, or heavy cloud cover.
Lone tree’s seasonal shadow stays anchored at the roots and stretches away from the Sun as it descends. Fixed position, Arc across sky, and Edge rays use their own light source. Clouds weaken the shadow; hiding the Sun, night, fog, storms, precipitation, and overcast leave only contact shading. The same generator creates the feathered shadow from each seasonal crown.
Rolling Hills keeps the contributor’s trees, meadow, and distant ridge fixed while the shared sky supplies the Sun, Moon, clouds, and weather. The terrain follows day-phase and weather lighting; neither the blue sky nor the bright Sun in the reference image is part of the scenery.
Warm lights appear around the distant hilltop farmhouse and fields at dusk and fade at dawn. Like Cloud mountains lights, they dim with night brightness and fog.
In wide views, preserve the terrain’s aspect ratio and show up to two-thirds of the viewport as land, cropping the lower meadow rather than the ridge. Rebuild the texture with `uv run scripts/prepare-rolling-hills.py` from the two hash-pinned issue attachments.

Alpine summit anchors a Matterhorn-style snowy peak at the bottom of the scene beneath the live sky and weather, leaving optional foreground Trees, Grass, and Ground haze independent. It scales to the viewport width in portrait and caps height at 78% on wider viewports so the summit stays centered and uncropped while mirrored flank tiles extend the snow ridges to the viewport edges. Raising the mountain reveals more snowfield below the original `1080×1109` framing without stretching the slopes. On unusually tall screens, only the extra snowfield stretches to fill any remaining gap. Thin wisps drift across the middle of the mountain even in clear weather. Low clouds and humidity strengthen them, while dense fog softens them. The lower flanks keep their weather-driven mist. Both follow the mountain’s position, dawn/dusk alpenglow, weather lighting, and night dimming. Rebuild the `1080×1560` cutout with `uv run scripts/prepare-alpine-summit.py` from the hash-pinned `#509` attachment and `scripts/assets/alpine_snowfield.webp`.
**Countryside smoke** in Appearance → Scenery & photos is off by default, appears only for Rolling Hills and Lone tree, and remains selected when another backdrop hides it. The soft gray field plume rises behind the Lone tree ridge or from a distant field in Rolling Hills. In dry, thunder-free weather at dawn, during the day, or at dusk, a burst lasts 10 seconds every five minutes. The cadence is anchored to the shared wall clock, independent of location, season, and scene phase changes; the rendered phase, including in simulation, determines whether a burst is visible. Settled animation does not start new plumes, and any visible plume disappears when its interval ends.
Mountain artwork scales uniformly to the viewport width, preserving its full horizontal composition without extra portrait enlargement or cropping.
Lift the width-scaled artwork by 9% of viewport height without enlarging, stretching, or cropping its horizontal composition; its transparent base fades into the underlying sky below. Clamp the artwork's top to zero in short viewports so landscape peaks remain visible.
Mountains and both tree shapes share weather/day-phase lighting: preserve clear-day artwork colors, warm dawn/dusk continuously, desaturate overcast/precipitation, keep snow lighter than rain, and soften distant mountains in fog more than nearby foliage.
Mountains alone use luminance-aware alpenglow at low sun: peach/pink highlights over cool violet shadows, including the mist baked into the artwork; trees retain their existing warm material tint.
Compose that RGB grade before weather/night/fog lighting in the cached color matrix, attenuate it with the existing low-sun/weather strength, and preserve clear-day/night colors, source alpha, and placement without regenerating pixels per frame.
At night, reduce mountain-blue saturation while retaining ambient foliage detail; night brightness dims both, easing through dawn/dusk without changing alpha or placement.
Do not per-pixel grade custom photos; retain their weather overlays/night dimming and grade any trees over them normally.
Fog and precipitation draw in front.
Cloud mountains adds two localized, slowly drifting valley veils at dawn/dusk without changing its source artwork, baked-in atmosphere, summit detail, or daytime rendering; keep the mist readable over the baked-in haze without turning it into a full-scene wash. Its muted mauve shader has its own twilight color rather than inheriting the mountain material grade, which previously made the added mist nearly invisible; preserve valley texture contrast instead of pinning an absolute pixel-change ceiling.
Six warm habitation lights form two small foothill groups and one farther valley light; their compact bright cores remain legible at portrait wallpaper size without increasing the population. They remain fixed in artwork coordinates, emerge through dusk, persist at night, and fade through dawn without blinking.
Both decorations use the same width-scaled, lifted artwork destination in the shared renderer, behind foreground trees and weather; cache their radial shaders instead of allocating artwork or geometry per frame.
Existing twilight ramps keep phase boundaries continuous, night brightness dims the lights, and effective weather/humidity fog attenuates the decorations rather than stacking full-strength mist; decorative mist never changes semantic fog or weather classification.
These effects apply only to Cloud mountains, not photos or legacy procedural scenery; fireflies and scene-brightness/image-clarity changes remain separate work.
Regenerate first-party sources with `uv run scripts/generate-tree-textures.py` and `uv run scripts/generate-broadleaf-textures.py`; Broadleaf authors separate trunk/branch/canopy structures and supports `--variant hero` or `--variant companion`.
Prepare seasonal Treescape artwork with `uv run scripts/prepare-treescape.py` from the pristine contributor sources in `scripts/assets/treescape`; retain the [artwork credit and permission](../README.md#artwork-credits).
Decode only the selected optional tree style or built-in scenery season on first use off the frame loop; never copy reference-app artwork.

Lake keeps its wooded banks fixed and its optional foreground trees independent. Only the water distorts the reflected sky, clouds, and shore; the reflection sample omits the sun disc in favor of a narrow shimmer. Wind controls displacement; heavier rain increases contact density, not ring size. Rings follow the shared animation clock and freeze with the wallpaper. Regenerate the bank artwork with `uv run scripts/generate-lake-scenery.py`.

For a matched device comparison, assemble the debug app with `-PlakePacingTest=true` (isolated `.lakepacing` package) and repeat with `-PlakeContactRings=false`. Seed its simulator with `LakeWallpaperCaptureSetup` using `-e lakeCaptureSetup true`, open the system wallpaper preview without applying it, and compare the wallpaper surface itself. Ordinary and release builds always draw the rings.

### Sun, Moon, and Optical Effects

- **Appearance → Sun & moon → Sunrise / Sunset** ([#408](https://github.com/Attacktive/weatherd/issues/408)) shifts each event up to two hours earlier or later in five-minute steps. Reset either slider to Automatic. For example, a 30-minute advance moves sunrise from 07:30 to 07:00 in winter and from 06:30 to 06:00 in spring. The sky and celestial paths shift together even if the Sun is hidden. Live weather, weather overrides, and offline calculations use the same adjustments; full simulation keeps its chosen phase and progress. When an event is unavailable or the adjusted twilight windows would overlap, automatic timing applies without erasing the saved choices.
- Classic is procedural; Radiant uses the [unchanged submitted PNG](https://github.com/user-attachments/assets/68a92bcf-016d-4276-bc35-4c1e38ae6b78) credited in the [README](../README.md#artwork-credits); Starburst is first-party artwork inspired by [#291](https://github.com/Attacktive/weatherd/issues/291), not sampled from its iOS reference.
- All sun styles honor visibility, size, color, weather veiling, and sunset fade; natural daylight uses a white source, while low sun and explicit colors retain their tint.
- **Soft glow** ([#526](https://github.com/Attacktive/weatherd/issues/526)) is an opt-in Sun style with a feathered source and diffuse warmth. Lens flare adds soft reflections and the [shared rainbow arc](https://github.com/Attacktive/weatherd/issues/540) without a horizontal streak. Reflection motion stays independent. Sunbeams and the Sun path work as before.
- **Blinding glare** ([#510](https://github.com/Attacktive/weatherd/issues/510)) is an opt-in procedural Sun style with a stationary blinding pure-white feathered core, a wide warm atmospheric sky wash, an intense inner halo, and two cached layers of organic soft rays swaying gently out of phase on the shared foreground clock (`±3.5°` over 10 s and `±4.5°` over 14 s). Sprites prepare off-thread through the shared Sun prewarm path using shared color- and phase-independent alpha masks, cache by resolved palette (so non-Natural presets reuse across day-phase changes) with zero per-frame allocations and color-invariant opacity, and render only when the published snapshot matches the requested palette; `Orange` softly tints the core while other presets keep a pure-white center. Lens flare uses the soft-glow rainbow arc and soft reflections without a horizontal streak, and **Clear skies too** omits the extra Classic/Soft glow downward beams.
- **Appearance → Sun & moon → Sun opacity** fades the selected Sun style and its visible effects together, including Edge rays, sunbeams, lens flare, sunlit dust, and lake glints. The range is 25–100%; default/reset 100% preserves the existing appearance. Independent effect controls still decide what is drawn. Hiding the Sun retains the setting; ambient sky lighting and the Moon do not change. Older appearance presets restore 100%.
- Sunlit dust uses 14 deterministic soft warm motes around the visible Sun, outside its disc and scaled by the shorter viewport side. Dawn/low sun is strongest; strength stays continuous across Dawn→Day and Day→Dusk. Opaque low/mid cloud cover and sunset fade attenuate the effect, while precipitation, fog, thunder, night, and hidden Sun suppress it. Reuse the solar cloud-transmission sample even with beams and lens flare off, and draw behind clouds/scenery/UI for disc styles. Motion derives from the existing scene clock with reused primitive storage and drawing resources; no setting, asset, timer, or extra wakeup is introduced.
- Sun horizontal position places the Sun's center at 0–100% of scene width; default/reset 72% preserves the historical anchor, and endpoints deliberately clip the disc at the scene edge. The resettable slider under Appearance → Sun & moon commits on release and retains its selection while the Sun is hidden. Sun artwork, twilight glow, beams, lens effects, cloud solar sampling/shadows, and bird avoidance share that position; Moon placement, celestial height, and solar timing remain unchanged. Only procedural twilight glow makes the position backdrop-relevant, and changing position resets beam smoothing even when animation is paused. Sun horizontal position entered presets in schema v16; older snapshots use the 72% missing-field default.
- **Appearance → Sun & moon → Sun and moon path** defaults to fixed horizontal position. **Arc across sky** moves both bodies from left to right during their existing visibility windows. Switching back restores the saved Sun position. Use the scene simulator's phase and progress controls to preview motion without waiting for sunset; return to live mode afterward.
- **Top-edge arc** ([#567](https://github.com/Attacktive/weatherd/issues/567)) moves the Sun from left to right just above the screen, keeping the glow visible until sunset. Try Soft glow with Lens flare on and Sunbeams off. Sun size changes how far the glow reaches. This path hides Sun horizontal position and Sun height without changing either value. Edge rays keep their own motion.
- **Moon along top edge** ([#667](https://github.com/Attacktive/weatherd/issues/667)) appears under **Top-edge arc** when **Show moon** is on. The Moon follows its usual arc by default. Turn this on to keep it high all night, with its upper rim closest to the top halfway through the night. Hiding the Moon or changing paths keeps the choice. Older appearance presets restore it off.
- With **Fixed horizontal position** or **Arc across sky**, the Sun’s center rises from 26% of the scene height below the top at the end of dawn to 12% at midday, then returns to 26% at the start of dusk ([#543](https://github.com/Attacktive/weatherd/issues/543)). Large Suns follow a shallower curve when the bright center needs more room, peaking at 17% for a 200% Sun in landscape. Outer rays and glow can extend beyond the screen.
- **Sun height** shifts these two paths by −70% (down) to +30% (up) of scene height after size adjustment. The Sun can move behind the status bar or off screen. Reset to 0% to restore the original path. Hiding the Sun or selecting Edge rays retains the value. The Moon and solar timing are unaffected.
- **Edge rays** ([#508](https://github.com/Attacktive/weatherd/issues/508)) is an opt-in Sun style. Disc-free rays sweep from the upper-left edge at sunrise across the top to the upper-right edge at sunset, even when the Sun and moon path is fixed or the wallpaper scrolls. Sun size adjusts ray reach and Sun color tints the rays. Sun horizontal position, Sunbeams, and Lens flare are inactive for this style and retain their saved values; the Moon keeps its own path.
- Edge rays sway together around their off-screen source over six seconds ([#522](https://github.com/Attacktive/weatherd/issues/522)). The sway uses the shared foreground clock, so both preview and wallpaper respect the existing frame cap and idle timeout without changing the solar path or ray reach.
- Orange uses a pale peach-orange source inspired by [#308](https://github.com/Attacktive/weatherd/issues/308); Classic and Radiant retain their existing color treatment. Classic retains that tint through its core and shoulder rather than bleaching a white ring around a warmer center. Select Orange under Appearance → Sun & moon → Sun color; the reference's rainbow remains the independent Lens flare effect from #290.
- Soft yellow ([#366](https://github.com/Attacktive/weatherd/issues/366)) warms the glow around the white center of Classic, Radiant, and Starburst without changing ray geometry, animation, or opacity; it tints the shafts in Edge rays. Natural and Golden remain separate choices.
- Prepare Radiant's immutable softened texture once on first use off the frame loop, preserving its bright core/short rays but fading outer haze and distant baked reflections before the boundary; keep extra wide halos restrained.
- Generate Starburst with `uv run scripts/generate-starburst-sun.py`: retain the major thick rays and supplement them with 24 short, thin streaks of uneven spacing, length, width, and strength. The approved #365 ray-definition follow-up adds overlapping major-ray detail and fine streaks to the quantized original core/glow profile; it does not replace the major rays with a uniform fine-ray star. Fade before the texture boundary and decode only when selected, off the frame loop. No reference-image pixels are sampled.
- Following the [clarified Starburst-only request](https://github.com/Attacktive/weatherd/pull/369#issuecomment-6435167529), Starburst uses 1.3× light exposure in its generated transparency profile and retains 15% of the selected tint's distance from white. The [inner-glow follow-up #365](https://github.com/Attacktive/weatherd/issues/365#issuecomment-6526593819) prepares compact radial RGB whitening and a restrained source-alpha lift once during off-frame texture decoding. That preparation tapers to zero within 110 of the artwork's 800 reference units, leaving fully opaque pixels and the outer source artwork unchanged; the later ray-definition revision changes the generated source artwork itself. The existing single bitmap draw and cached lighting filter preserve opacity and sunset fade without additive passes or per-frame bitmap allocation. Keep Classic/Radiant, size/position controls, lens flare, sky, weather gates, and color treatment unchanged. Stronger rays can enlarge the apparent luminous footprint without changing draw geometry; no new slider is introduced.
- The Starburst rays sway together by up to 3° in either direction over six seconds, with no motion at the core ([#484](https://github.com/Attacktive/weatherd/issues/484)). Use the existing foreground clock so preview and wallpaper respect their existing frame cap and idle timeout; Sunbeams and Lens flare stay independent.
- Never bake rainbow reflections into Starburst; Lens flare controls the separate arc/reflections and Motion-responsive reflections controls motion independently.
- Generate the north-up near-side Moon with `uv run scripts/generate-moon-texture.py` from unchanged `scripts/assets/moon/lroc_color_2k.jpg`, checking its SHA-256 before projection; retain NASA attribution from the [README](../README.md#artwork-credits).
- The image in [#283](https://github.com/Attacktive/weatherd/issues/283) is reference only; waxing/waning changes illumination without mirroring markings, and new Moon draws neither disc nor halo.
- Soften the rendered Moon texture colors by 8% toward white during off-thread phase preparation, preserving the original NASA source file, moon opacity, surface markings, cloud blocking, and existing halo.
- Moon size is independent, 50–200%, default 100%; change draw geometry without regenerating phase sprites or the static backdrop.
- Moon opacity is 25–100%, default 100%; fade the prepared disc and both cached Moon halo blits together without regenerating either sprite or the backdrop. The halo keeps its existing illuminated-phase and cloud-transmittance attenuation, while star masking remains limited to the disc; 100% preserves the prior appearance.
- The seeded bright stars appear first in late dusk and disappear last in early dawn. Fainter stars join during the darker half of the same fade. Both groups reach their ordinary night opacity at the boundary, with unchanged positions and twinkle timing. Stars follow the night sky's weather visibility even during twilight; meteors remain night-only.
- Sunbeams offers Off, Through clouds (default), and Clear skies too; moving near low-cloud openings generate soft spreading shafts, never distant openings.
- Clear skies too adds source-fixed radial glare to disc styles; low/mid cover attenuates it but high cirrus alone does not. Classic and Soft glow also draw two softly drifting downward beams from the Sun using the cached shaft sprite and the same glare visibility and attenuation. Radiant, Starburst, and Blinding glare do not draw these extra beams.
- Cloud-driven shaft strengths and clear-glare attenuation ease over elapsed animation time with a 1.2-second response, independent of frame rate; neighboring opening samples cross-fade rather than instantly replacing lit shafts. Keep cloud geometry/speed and independent lens-reflection occlusion unchanged. History belongs to each renderer, resets for scene/viewport changes (including celestial-progress edits while animation is paused), and initializes from the current samples on first draw, clock reversal, or gaps over two seconds; suppression remains immediate.
- Night, hidden sun, precipitation, fog, thunder, and opaque decks suppress enabled sunbeams; Off removes shafts/extended glare but preserves the selected sun, compact corona, and independent lens flare.
- Cache cloud-shaft softness in a small first-party sprite, transforming each frame without texture generation or blur.
- Generate shared clear-sky glare with `uv run scripts/generate-sun-glare.py`: a hexagonal aperture's squared Fourier amplitude convolved with a finite solar disc and averaged over three wavelengths.
- Keep the shared radial glare fixed to the Sun and follow [aperture diffraction](https://www.nature.com/articles/s41598-018-34400-z); tuned exposure/tint/falloff is an idealized optical approximation, not a calibrated camera. The two downward beams in Classic and Soft glow are a separate stylized exception, not drifting glare or cloud-driven shafts in clear air.
- Clear blue uses a rich blue zenith and pale horizon, inspired by [#252](https://github.com/Attacktive/weatherd/issues/252); retain natural sunrise/sunset/night and cloudy/stormy precedence.
- **Sunlit blue** (`SkyColorPreset.SUNLIT_BLUE`, schema v45) uses a three-stop cerulean-to-misty-pale daytime gradient (`#0079C4` → `#89BBE4` at 52% → `#DAE4E5`) that blends seamlessly into `Natural` dawn, dusk, night, and dawn horizon haze while yielding to weather transforms.
- Lens flare draws one restrained feathered prismatic arc inspired by [#290](https://github.com/Attacktive/weatherd/issues/290), with an open upper edge and low-sun fade, not stacked rainbow rings.
- Rainbow size offers 60–140%, default/reset 100%, under Lens flare in Sun & moon; hiding the slider when Lens flare is off retains its value. Scale only the cached prismatic arc's drawing destination around its existing sun/motion anchor; never resize the solar disc, optical ghosts, streak, corona, or sunbeams, alter weather attenuation, or regenerate artwork/coverage for a size change.
- The [shared reflection](https://github.com/Attacktive/weatherd/issues/652) spreads from a warm inner band into a soft blue outer fringe below the Sun. Keep the reflection circles and horizontal streak subdued; use translucent blending to tint blue sky rather than additive whitish haze.
- Fade the arc/reflections with moving near-cloud solar occlusion even with Sunbeams Off; suppress for night, hidden sun, precipitation, fog, thunder, and heavy opaque cover; Lens flare Off removes all procedural rainbow treatment.
- Keep all four reflections above the lower quarter during supported tilt in portrait/landscape; compress spacing near the boundary without hiding the farthest circle or changing arc geometry.

### Sky Wildlife and Aircraft

**Appearance → Sky → Hot air balloons** is off by default. On fair days, a small balloon occasionally drifts behind the clouds, independently of Distant aircraft. Rain, snow, fog, thunder, heavy low or mid cloud cover, and twilight or night keep it grounded. Appearance presets save the switch starting with v55; older presets turn it off.

Birds offers Off, Small flock (3–5), Medium (6–8), and Large (9–12); Bird interval offers Natural, 30 seconds, 1 minute, 2 minutes, 5 minutes, and 10 minutes.
Small + Natural retains the restrained randomized schedule; explicit intervals cause one crossing each interval without random skips.
Flocks detour smoothly beneath the visible sun near its disc, and their overall flight altitude lowers as the sun descends; both offsets fade out with the sun and stay bounded within the viewport. When the Sun is too low to pass beneath, flocks keep their normal high route. Each flock keeps its choice as the Sun moves during a crossing; the next flock chooses again.
Birds remain fair-daylight only, suppressed by rain, fog, opaque cover, or night; schedule on the shared scene animation clock without background alarms or another animation lifecycle.
Butterflies are a separate default-off Sky toggle for every backdrop, including photos. In Spring and Summer, one or two butterflies cross low every 25 seconds. In Autumn, a lone butterfly crosses every 75 seconds. Winter hides them without changing the saved toggle. The season follows the scene, including Auto.
Crossings last 16 seconds in dry daylight, including overcast skies, above scenery and below screen effects. Precipitation, fog, thunder, and night suppress them. Quiet intervals and wing motion use the shared scene clock without changing idle behavior.
With Grass enabled, one butterfly occasionally settles on a tall blade, slowly flexes its wings as the blade sways, then flies on. At 0% Grass movement the perch stays still, but the wings still move.

In the Summer Lone tree meadow, butterflies also land on windblown daisies and poppies without requiring Grass. When Fireflies is on, some of the existing lights drift among the flowers in the evening and at night. These visits follow the meadow’s vertical position and work with Auto when it resolves to Summer.

**Appearance → Sky → Bees** is available with Lone tree or with Grass and Flowers enabled. In dry summer daylight, striped bees hover, rest on the blooms, and fly between them. They visit foreground flowers when present, otherwise the Lone tree meadow. At 0% Grass movement the foreground flowers stand still but bees still fly.

Fireflies are a separate default-off Sky toggle for every backdrop, including photos. Eight pulsing warm yellow-green self-luminous glows drift low across the scene in Spring and Summer concrete seasons at night, easing through dusk and dawn, in dry calm weather (`windFactor < 0.6` and no precipitation, fog, or thunder); cloud cover does not hide them. Motion and pulses use the shared scene animation clock without changing backdrop caching or idle behavior.
Pollen is a separate default-off Sky toggle (`pollenEnabled`, schema v45) for every backdrop, including photos. Seeded warm cream/gold specks and soft out-of-focus bokeh motes pre-bake into tiny immutable sprites and drift across sky and grass in dry daylight and twilight (attenuated by heavy opaque cover and `sunOpacity`, hidden at night and during precipitation, fog, or thunder), shaded by proximity to the visible Sun on the shared animation clock without per-frame allocations or backdrop invalidation.
Distant aircraft/contrails cross in front of every sun style; clouds can obscure the body and lights together.
Classic enables fair-weather night flights: faint silhouette, red port/green starboard navigation lights that follow heading, white tail light, red beacon, brief white strobe, compact core halos, and no night contrail.
Subdue lights at dawn/dusk and omit them in daylight without changing flight paths, timing, weather restrictions, or daytime appearance.
**Contrail style** in Appearance → Sky defaults to Classic. **Trails only** hides ordinary aircraft and lights, keeps dawn and daytime contrails, brightens fresh dusk trails and softens them as they fade, and shows nothing at night. The birthday flyby is independent. Turning Distant aircraft off hides the picker without clearing its selection. Appearance presets save the style; older banks without it load Classic.

### Sky Greetings

**Appearance → Sky → Sky greetings** is off by default. Small letter cubes turn into place above the scenery, hold the localized greeting for 2–10 seconds (default 5), then fade. **Vertical position** sets the preferred top of the greeting as a percentage of screen height (0–100%, default 20%). The cubes stay in the available upper sky, clear of scenery and labels, so nearby settings can produce the same placement. Turning greetings off hides both sliders without resetting them. Appearance presets save visibility and duration starting with v50 and position starting with v51. Older presets use the defaults for missing settings.

Greetings follow the device clock, not the weather location or simulated sun: morning starts at 05:00, afternoon at 12:00, evening at 18:00, and night at 22:00. Midnight does not start another night. Preview and the applied wallpaper each show the greeting at most once per period, even after restarting the app. A settled scene waits until the next active window with enough time for the whole greeting. There is no scheduled background wake-up.

### Seasonal Sky Celebrations

**Show seasonal celebrations** in Appearance → Sky defaults on and controls small Halloween witch flybys, Christmas sleigh/reindeer flybys, Christmas foreground evergreen decorations, and New Year's fireworks.
Sky visitors (witch, sleigh, fireworks) are strictly NIGHT-only using the existing rendered phase, including simulation and offline/fallback scenes; dawn, day, and dusk never show them.
During the Christmas window (or when debug-forced to Christmas), the dominant foreground **Evergreen** tree wears garlands, ornaments, and a star topper across all day phases, with warm twinkling lights and star glow fading in from dusk through night and dawn (attenuated by night brightness and effective fog, with zero per-frame allocations and no `backdropSignature` change). Broadleaf trees and backdrops that own their trees (Treescape, Lone tree) do not render these evergreen decorations.
Eligibility is global rather than device-local, with inclusive UTC starts and exclusive ends:

| Celebration | Named dates worldwide | UTC window |
| --- | --- | --- |
| Halloween | October 30–31 | October 29 10:00 → November 1 12:00 |
| Christmas | December 24–25 | December 23 10:00 → December 26 12:00 |
| New Year's | December 31–January 1 | December 30 10:00 → January 2 12:00 |

Each annual window is 74 hours; January checks the immediately preceding December cycle.
No time-zone change, provider request, background job, or notification shifts these windows.
`WeatherSceneProvider` resolves the calendar/preference inputs through `SceneParams`, `sceneParamsFor`, and `debugSceneParams`; foreground mode changes are excluded from `backdropSignature`.

Original reusable Canvas paths draw the witch and sleigh; bounded spark arrays draw restrained fireworks without full-screen flashes or per-frame bitmap generation.
Witch and sleigh flybys use one-third of their original linear scale, including in compact viewports; fireworks retain their independent size.
Flyby artwork favors readable silhouettes at display scale: a curved seated witch and tapered broom, a rounded sleigh with open curled runners, and a filled reindeer body with separate branching antlers; muted accents preserve the night scene.
The witch uses cached, separately colored vector shapes for her hat, face, cape, bent leg, and broom, with a muted palette approved at display size; retain the small flyby envelope without adding a glow. Parse path data only when the layer is constructed.
Absolute-time slots give both surfaces the same event identity and progress, independent of restarts and frame caps.
The whole flyby envelope, or rocket ascent and burst, fits an open sky interval away from the label block and Moon; compact viewports may reduce artwork size rather than overlap those features.
Clouds, scenery, fog, precipitation, and lightning draw afterward; the normal screen-effects pass retains label/readability ordering.
Night brightness attenuates the decorations, and animation time freezes under the existing idle policy.
The settled wallpaper's existing callback wakes sooner at a calendar boundary, while the preview keeps its existing UTC-second clock current.
No additional animation lifecycle is created, and the optional local-midnight density boost is not implemented.

Debug builds alone expose **Settings → Advanced → Force holiday celebration for testing**, initially off, with a conditional Halloween / Christmas / New Year's selector.
Forcing bypasses the date and production opt-out, never NIGHT visibility; select NIGHT with the existing simulator for daytime-clock inspection.
Both UI handling and provider consumption enforce the debug artifact gate, so retained debug preferences are ignored by release code.
Appearance presets store the production holiday opt-out alongside the saved tree season preference (including Auto) in schema v18; v1–v17 remain readable with missing seasonal celebrations enabled and missing tree season Spring, while debug force preferences stay independent of resets/presets.

Validation includes exact UTC boundaries, leap years/rollover, arbitrary default time zones, debug/release precedence, retained captured scene state, preset migration/reset isolation, and deterministic motion.
`SeasonalCelebrationRenderingTest` exercises both orientations, full 200% Moon and actual label-mask protection, ascent/burst dimming, and prepared scene assets across clear/cloudy/rainy/foggy/metropolis captures.
Pass `-e seasonalCelebrationEvidence true` to direct instrumentation to write optional renderer evidence under the target app's external-files `seasonal_captures` directory; retain the explicit device and provider-capture exclusion from the instrumentation procedure.
For real-time captures, calculate the next event's midpoint from the deterministic slot rather than treating the slot period as the maximum gap between passes; variable within-slot offsets can place successive starts farther apart than one period.

### Birthday Sky Easter Egg

Issue #416 is an optional sky Easter egg, not a calendar or reminder service.

#### Settings and privacy

Settings > Advanced > Just for fun contains a Birthday celebration toggle, disabled by default. Enabling it reveals the checkbox **Every day is my birthday 😉** and a month/day picker. The checkbox works without a stored date. Turning either toggle off preserves the date; Clear birthday removes it. No birth year, contact access, account lookup, notification, or additional permission is involved.

The three preferences are persisted independently, so a stale settings callback cannot overwrite an unrelated recent change. Month/day values use ISO `--MM-DD`; malformed values behave as an unset date. Appearance preset export, import, application, and reset do not include or replace personal birthday settings.

#### Calendar and precedence

A selected date follows the device's local civil date, regardless of the selected weather city. February 29 is observed on February 28 in non-leap years. The every-day checkbox bypasses only date matching, not the opt-in toggle or the night gate.

Birthday eligibility is independent of the Seasonal celebrations appearance preference. An eligible birthday replaces the ordinary holiday visitor for that night, including between birthday appearances, but leaves Christmas decorations on the foreground Evergreen. Debug-only forced holiday selection retains precedence. Otherwise Halloween, Christmas, and New Year's existing worldwide windows remain unchanged.

Live weather, simulator, and offline fallback all use the same birthday eligibility. The effective scene must be NIGHT. No setting changes the weather, solar phase, or cached backdrop. Settled wallpaper refreshes respect the next local midnight, including daylight-saving transitions, without enabling extra animation.

#### Rendering

The greeting and reused fireworks appear for 12 seconds in each deterministic 90-second slot, with a 700 ms fade at either end. Birthday fireworks use their own overlapping 3-second starts rather than independently scheduled New Year's slots, so at least one burst stays active throughout the window. The birthday banner selects an available sky band as low as 80% of the viewport to avoid the Moon (with extra disc/halo clearance) and weather/location labels, reserving space below the text for fireworks. The fireworks use the same Moon-free vertical band without an unnecessary horizontal Moon exclusion. All content respects night brightness, the existing frozen animation clock, cloud occlusion, foreground scenery, and final readability dimming.
During that window one small plane tows the localized greeting from left to right, slowing near the middle so the whole banner can be read. The birthday opt-in controls this pass independently of Distant aircraft; there is no second stationary greeting.

The greeting is localized with the scene settings, including Italian **Buon compleanno!**. The banner requests Android's cursive system font with platform script fallback, adds restrained gold trim and four-point sparkles, and still measures each translated greeting against its safe sky bounds. Banner text measurements, paths, and paint objects are reused instead of allocating per frame; no font download or bundled font is required. Changing the greeting does not invalidate the backdrop cache.

#### Validation

JVM tests cover defaults, independent persistence and mutation replay, invalid stored dates, preset isolation, local midnight boundaries, leap days, daylight saving, holiday precedence, shared scene builders, and deterministic frame sampling. `BirthdayCelebrationRenderingTest` covers Android canvas pixels, localized text bounds, both orientations, night dimming, and inactive windows.

Before opening a pull request, run the ordinary Android instrumentation suite on a disposable device or emulator with an explicit `ANDROID_SERIAL`, as required by `AGENTS.md`. APK assembly alone does not satisfy that gate.

### Rendering Performance and Motion Sensors

#### Wallpaper backdrop resize

On [#452](https://github.com/Attacktive/weatherd/issues/452), a Pixel 5 running Android 14 spent most of a warm daytime backdrop rebuild drawing the sky gradient and vignette on a software canvas, not copying the immutable bitmap. Skip only the vignette’s fully transparent center; leave the radial falloff, hardware drawing, and subsequent layers’ clip unchanged.

To compare resize paths, hold scene inputs fixed, alternate two real surface sizes in a warmed wallpaper preview, and interleave the original and candidate in the same process. Report main-thread wall time separately from scheduled CPU time and compare backdrop pixel hashes at each size. In 24 alternating 990×2145 and 1080×2340 resizes, the clipped path reduced median paired rebuild time by 78 ms and 18 ms respectively (six pairs per size); pixel hashes matched. This is a resize measurement on one device, not a reproduction of the reported Infinix ANR.

#### Capped Frame Pacing

Wallpaper and preview share `FrameRateCap.remainingDelayMillis`: callback latency and completed work consume the interval measured from the latest monotonic frame-clock timestamp.
Request the next vsync only after the remaining budget, truncating to the scheduling APIs' millisecond precision; do not add a full interval after rendering, poll every vsync to discard frames, or accumulate deadlines that cause catch-up bursts after a stall.
Uncapped rendering still requests the next vsync directly; visibility cancellation, settled-scene clock refreshes, and time-derived animation phases remain independent of the cap.
The cap is a pacing ceiling at timer/display precision, not a guaranteed throughput target; scene invalidations can still request an immediate redraw.

On 2026-10-28, #140's Samsung SM-S911N at a reported 120 Hz was traced with Perfetto (`sched freq idle gfx view`) while the wallpaper was visible.
The installed 3.9.13 release and a separate patched debug package used different app settings/scenes, so these are scheduling observations, not a matched renderer or power benchmark.
Count main-thread `Choreographer#doFrame` slices containing the wallpaper's `postAndWait` draw submission, rather than every Choreographer callback: the patched trace included callbacks that did not draw.

| 30 FPS measurement | Installed 3.9.13 | Patched debug |
| --- | ---: | ---: |
| Draw submissions | 234 | 284 |
| First-to-last draw span | 9.76 s | 9.90 s |
| Draw callbacks per second | 23.87 | 28.57 |
| Median frame-clock interval | 41.72 ms | 33.38 ms |
| Median callback duration | 2.67 ms | 2.46 ms |
| Median callback-end to next vsync-request delay | 33.29 ms | 28.39 ms |

With the test package's saved cap checked before each capture and the wallpaper visible at reported 120 Hz, the additional patched runs were:

| Selected cap | Draw submissions | First-to-last span | Draw callbacks/s | Median frame-clock interval | Main-thread CPU | RenderThread CPU |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 15 FPS | 143 | 9.93 s | 14.29 | 66.78 ms | 992.44 ms | 1,496.36 ms |
| 10 FPS | 96 | 9.79 s | 9.70 | 100.16 ms | 636.68 ms | 931.76 ms |

The trace supports removing the extra post-draw delay; occasional missed vsyncs remain.
These are draw submissions, not independently measured presentation FPS.
The baseline trace recorded 673.52 ms of main-thread CPU time and 2,175.81 ms of RenderThread CPU time; the patched trace recorded 964.36 ms and 1,526.00 ms respectively over the approximately ten-second captures.
Different scenes, debug overhead, and trace overhead prevent attributing those CPU differences to the scheduler; presenting more frames can increase power consumption even without every-vsync polling.
Perfetto reported systrace parse failures in both captures, so the retained scheduling slices are not proof of complete GPU accounting.
Blank-window callback probes and the jittery 60 Hz emulator did not establish wallpaper throughput and are not acceptance evidence.
With the patched wallpaper covered by an opaque app at the 10 FPS setting, Android reported it hidden before and after a 9.95-second trace.
That capture contained no Choreographer callbacks or drawing slices and no scheduled main-thread/RenderThread CPU time for the test process; its dispatcher/executor threads used 4.03 ms of CPU across three scheduled slices.
No trace-parser errors were reported for this hidden capture: it supports stopping rendering while covered, not zero process activity or a universal battery-life claim.
Physical 90 Hz validation, cross-refresh animation-speed comparisons, and controlled power measurements remain outstanding.

#### Rendering and Motion Measurements

Corona/optical sprites cache disjoint alpha-coverage strips and clip transparent overdraw while retaining full-bitmap filtering/compositing.
Build coverage once per source and invalidate with its tile cache; retain the procedural arc's immutable sprite/coverage for the layer lifetime, never generating artwork per frame or changing frame caps/non-sun paths for this optimization.
Motion-responsive reflections defaults off, requires Lens flare, and is disabled without a compatible sensor; it can use extra battery/reduce performance.
Use gravity or an accelerometer fallback only while a visible scene can draw reflections; stop when hidden, screen-off, or weather/night suppresses reflections, and recenter on stop or rotation.
Sensor callbacks set normalized targets; each rendered preview/wallpaper frame advances visible offsets with the same time-based exponential filter, without increasing sensor rate or changing visibility gating.

Historical [#206](https://github.com/Attacktive/weatherd/issues/206) measurements below predate the revised prismatic arc in #290; do not present them as current telemetry.
Pixel emulator, API 36, 1600×2560: median frame times after eight warm-up frames and 60 measured frames:

| Scene / measurement | Before | After |
| --- | ---: | ---: |
| Software foreground: sun without lens flare | 24.82 ms | 15.26 ms |
| Software foreground: sun with lens flare | 38.24 ms | 22.12 ms |
| Software foreground: sun and 0.5 cloud cover | 45.57 ms | 30.03 ms |
| Hardware canvas: sun with lens flare, through image delivery/readback | 23.02 ms | 17.67 ms |

Software measurements exclude backdrop restoration; hardware includes backdrop drawing, submission, and readable-frame waiting.
These measure rendering, not launcher jank/input latency; full-resolution software comparisons kept clouds, Moon, overcast, mountains, and rain pixel-identical, with clear-day lens flare differing at nine pixels by at most one channel value.

Galaxy S23, 1080×2340, uncapped clear-day simulator:

| Build | Instrumented gravity sample cadence | Instrumented longest continuous wallpaper render segment | User-observed reflection motion |
| --- | ---: | ---: | --- |
| 3.8.1 Play baseline | 66.35 ms / 15.07 Hz | 118.75 jobs/s | Stepped |
| Patched side-by-side debug build | 66.35 ms / 15.07 Hz | 117.50 jobs/s | Smooth |

The unchanged instrumented cadences and before/after user observation are consistent with frame-driven interpolation removing stepping, not faster sensor sampling or a lower frame cap.

### Wallpaper Color Hints

`WeatherLiveWallpaperService` reports the cached static backdrop's colors to Android through `onComputeColors()` and `notifyColorsChanged()`.
Sampling uses only the cached backdrop bitmap — reflecting sky palette, brightness, night brightness, custom gradients, and per-phase photos — while ignoring animated foreground layers (clouds, Moon, scenery, and celebrations).
When the cached backdrop instance changes, a single background job on `Dispatchers.Default` downscales the bitmap to a `112²`-pixel target area (preserving aspect ratio, minimum 1×1) and calls `WallpaperColors.fromBitmap` so hints match the platform's own static-wallpaper extraction; only the scaled copy is recycled.
A stale completion is discarded on `Dispatchers.Main.immediate` if the active backdrop changed or the engine was destroyed while extraction was in flight.

To limit Material You dynamic-color churn on Android 12+ (API 31+), `shouldNotifyWallpaperColors` calls `notifyColorsChanged()` only on the initial report, when `colorHints` change, or when the primary color's HSV hue shifts by at least `30°` (including chromatic ↔ achromatic transitions); small hue drifts with unchanged hints keep the previously reported `WallpaperColors`.
Extraction and `onComputeColors()` are gated to API 27+ (skipped on API 26); on API 27–30, where `getColorHints()` is not public and Material You churn does not apply, `shouldNotifyExtractedWallpaperColors` compares full `WallpaperColors` equality (which includes platform-computed contrast hints) so bright-to-dark neutral transitions still notify.
No new setting, preset field, `SceneParams` field, or backdrop-signature input is added, and the in-app preview (`HomeScreen`) is unaffected.

This change tests the [#496](https://github.com/Attacktive/weatherd/issues/496) hypothesis that ColorOS 17 leaves its transparent lock-screen clock unfilled over Weatherd at night because Weatherd previously reported no `WallpaperColors`.
Whether the same clock remains readable over a dark static photo was not reported on #496, and the ColorOS mechanism itself is unverified external knowledge; if a beta build with this change still leaves the reporter's night lock-screen clock unreadable, the hypothesis is falsified and further threshold tuning should stop.
