# AGENTS.md

Instructions and architectural invariants for agents working in the Weatherd codebase.

- Version: 1.6.25 (2026-11-15)
- Persona: Coding assistant pair-programming with the user on Weatherd.

## Documentation Scope

Keep `README.md` focused on the app overview, installation, basic builds/checks, and public attribution.
Keep core rules and architectural invariants here; put detailed procedures, feature contracts, and historical measurements in the linked development reference rather than a feature-by-feature change history.
Document shared preview/live-wallpaper/simulator/fallback behavior once; individual features need only their exceptions and compatibility rules.
Keep this root file below 32 KiB in UTF-8, Codex's default combined project-instruction limit; leave room for other loaded instructions instead of requiring a larger local setting.
Before working on a topic below, read its linked section in [docs/development.md](docs/development.md):

- [Checks and instrumentation](docs/development.md#local-checks-and-instrumentation)
- [Test workflow profiling](docs/development.md#test-workflow-profiling)
- [Provider-evaluation harness](docs/development.md#automated-station-evaluation)
- [Google Play vitals](docs/development.md#google-play-vitals-monitoring)
- [Scenery and tree artwork](docs/development.md#scenery-and-tree-artwork)
- [Sun, Moon, and optical effects](docs/development.md#sun-moon-and-optical-effects)
- [Birds and aircraft](docs/development.md#sky-wildlife-and-aircraft)
- [Seasonal celebrations](docs/development.md#seasonal-sky-celebrations)
- [Rendering performance and motion sensors](docs/development.md#rendering-performance-and-motion-sensors)

## Tools and Environment

Agents use standard file inspection, editing tools, and Gradle tasks (`./gradlew check`).
- Every GitHub mutation uses Gremlin by default, including remote branches/commits, pull requests, issues, comments, and reviews; neither `gh` nor `git push` is a silent fallback. Only when the user explicitly instructs the agent to bypass Gremlin for specific mutation(s), use `gh` without Gremlin for those authorized mutations alone. Do not infer permission from ordinary commit/push/merge requests, carry it over to later operations, or use `git push` unless separately explicitly authorized.
- GitHub's PR interface hides the top-level review body while a review created through the GitHub API is pending. When creating a pending review this way, show the full top-level review body in your reply to the maintainer, alongside the review link. Keep the review unsubmitted.
- Before opening **any** PR, run ordinary Android instrumentation **locally** on one disposable device or emulator with explicit `ANDROID_SERIAL` (see [checks](docs/development.md#local-checks-and-instrumentation)); record the result in the PR. CI no longer runs it. If local tests cannot run, keep the changes on a branch instead of opening a PR.
- `connectedDebugAndroidTest` uninstalls Weatherd during teardown; use only disposable devices or emulators.
- Never use the reserved provider-evaluation AVD for ordinary instrumentation; follow the documented preflight and capture-test exclusion.
- To preserve an installation, follow the documented two-APK `adb install -r -t` and direct-instrumentation procedure.
- Direct instrumentation force-stops the live-wallpaper service and can strand the emulator binding. Run it before final wallpaper checks; switch to another wallpaper before reapplying Weatherd.
- Back up app data, not just the APK, before tests that remove installed packages.
- On API 34+, clear `UiAutomation`'s accessibility cache before polling navigation; idle waits alone can return stale off-screen node positions.

### Roadmap Updates

- When finishing work on an issue, update the [Weatherd roadmap](https://github.com/Attacktive/weatherd/issues/194) to reflect the issue’s completion and any resulting roadmap changes before considering the work complete.

### GitHub Actions Are Not a General-Purpose Remote Shell

- Do not create disposable or one-off GitHub Actions workflows to perform development work.
	- This includes patching files, generating assets, tuning rendering, inspecting linter results, running ad hoc builds, or compensating for the current agent runtime lacking a local shell, JDK, Android SDK, or other tooling.
	- Do not create a new workflow for a single issue, pull request, debugging attempt, or iteration.
- Treat the workflows present on `main` as the repository's intentional CI/CD surface.
	- Use existing workflows for validation when they already cover the required build, test, analysis, or release task.
	- Missing local execution capability is not, by itself, justification for adding another workflow.
- Adding a new persistent workflow requires explicit user approval and a durable repository-level use case.
	- Explain why an existing workflow cannot serve the purpose before proposing one.
- Never create a temporary workflow with the intention of deleting it afterward.
	- GitHub retains historical workflow identities and runs in the Actions UI even after the YAML file is removed.

### Merge-and-Release Shorthand

When the user gives a concise instruction whose clear intent is to both merge a pull request and release it, such as `merge the PR and 🚀 it`, `merge and release`, or `merge and ship it`, treat that as authorization for the complete merge-and-release sequence below.
Do not ask what the shorthand means and do not re-research or rediscover Weatherd's release procedure in the normal path.

- The shorthand authorizes both merging the indicated/current pull request and cutting the next beta release.
- It does not authorize promotion from beta to production.
- "Do not research" here means do not rediscover release mechanics.
- Before merging, require the pull request's required checks to be green.
- Merge by fast-forward only so the exact reviewed commit objects and their signatures survive unchanged.
	- Refresh `main` and the pull-request head immediately before the merge.
	- Move `main` to the pull-request head only when that move is a fast-forward.
	- Never squash, rebase, or create a merge commit via GitHub's merge options; local squashing or rebasing of feature branches and force-pushing to the pull request branch is permitted when requested, provided the merge into `main` remains a fast-forward.
	- Afterward, verify that GitHub reports the pull request merged, `main` points at the former pull-request head, and the merged commits still report valid verification.
	- If a fast-forward is impossible, stop and report it rather than rewriting signed commits.
- Release immediately after the merge:
	1. Read `versionCode` and `versionName` from `app/build.gradle.kts`.
	2. Unless the user specified a version or a different semantic-version bump, increment `versionCode` by one and increment the patch component of `versionName` by one.
	3. Commit only that version bump directly to `main`, using the global version-bump exception to the pull-request rule.
		- Use the commit message `chore: bump version to <versionName>`.
		- Include the active model's required `Co-authored-by` trailer.
		- Verify the commit has a valid GitHub signature.
	4. Create tag `<versionName>` at that exact signed version-bump commit.
		- Do not tag the feature pull-request head or any earlier commit.
	5. The existing tag-triggered `Release` workflow is the release mechanism.
		- In the normal path, do not inspect or re-research the workflow before using it.
		- It builds the signed APK and AAB, creates the GitHub Release with generated notes, creates Play "What's new" text, and uploads the AAB to the Google Play beta track with completed status.
	6. Watch the `Release` workflow through completion.
		- On failure, inspect the failing job/logs and diagnose from that evidence.
		- On success, report the released version/tag and that the GitHub Release and beta upload completed.
- A request to only `merge` does not imply a release.
- A request to only `release` does not imply merging unrelated pull requests.

## Architectural Invariants

### Settings Navigation Is UI State

Settings opens on Appearance, followed by Weather, Wallpaper, and Advanced.
Appearance categories have their own titles and hide the top-level tab strip; toolbar and system Back return to the hub before leaving Settings.
Keep the keyed `SaveableStateHolder` owned by `SettingsScreen` so the hub and every category retain independent scroll positions across visits and recreation.
Measure the header and page together, and wait for the view's first pre-draw before composing restorable page content: transient header or zero-inset viewports otherwise clamp saved scroll offsets before the final viewport is known.
Keep category summaries to one or two high-signal settings facts, localized consistently, rather than serializing every control.
Category regrouping must not change stored setting keys, defaults, reset scope, preset membership, simulator behavior, or the shared scene-provider path.
Weather/Wallpaper internals stay in place unless an actual setting move requires touching them; MET Norway attribution belongs with Weather.

Appearance categories are Scenery & photos (backdrops, conditional photo slots, Trees/shape/season, Grass/golden undergrass, Ground haze, countryside smoke), Sky (palette, brightness/night brightness, saturation, aircraft, birds/interval, butterflies, fireflies, pollen, seasonal celebrations), Clouds (size/count/opacity/contrast), Sun & moon (visibility, styles, sunbeams, sizes, Sun horizontal position, sun color, optical effects), Weather effects (precipitation, glass droplets, frost on glass, wind), On-screen text (visibility/position/unit), Readability (dimming/status-bar shade), and Presets (save/apply/rename/replace/delete).
Weather owns location, providers, and refresh; Wallpaper owns motion/performance; Advanced owns the simulator.

### System Appearance and Display Compatibility

The app follows system light/dark appearance without an app-theme preference; this must not change scene lighting, simulator phase, or saved appearance settings.
Keep icons over the edge-to-edge scene light and opaque navigation bars consistent with system appearance.
Preview controls avoid system bars and cutouts, including landscape side cutouts and tall top insets, without insetting the weather scene.
Display settings apply through the shared scene path and are saved in appearance presets.
Preserve independent resets and missing-field defaults: Classic sun, Through clouds sunbeams, Sun horizontal position 72%, Natural palette, Moon size 100%, Rainbow size 100%, Trees off with Evergreen shape, Auto season on a clean install or Spring for saved settings from older releases, and readability strengths off.
Tree shape, tree season, bird interval, and Sun horizontal position remain selected when their parent toggles hide those controls. Tree season choices are Auto, Spring, Summer, Autumn, and Winter: Spring preserves the existing tree textures; Auto resolves to the UTC meteorological season in the selected location's hemisphere, falling back to Spring if location is unknown, invalid, or within 15 degrees of the equator. DataStore migration must pin the clean-install Auto or legacy Spring default before any other store writer, including saving a first preset. Only concrete seasons reach the renderer; date/location changes must prewarm the resolved texture without network requests or frame-loop decoding.
Treescape and Lone tree own their trees: suppress the separate foreground Trees overlay and disable Trees/Shape without rewriting saved preferences. Keep Season editable; switching to another backdrop restores the saved foreground-tree behavior across preview, wallpaper, simulation, and fallback.
Preserve hidden selections and use these preset defaults for missing fields:
- Sky greetings: v51 vertical position 20%; v50 off, duration 5 seconds.
- v49 Bees, Wooden bench and Visit the bench (summer Lone tree only, off).
- v48 Grandpa and grandma (Village only, off).
- v47 Pause between walks (45 seconds), Visit the swing (off; requires Path walker and Wooden swing).
- v46 Path walker (off) and pause persist across backdrops. Lone tree adds a dusk/night dog; Village walks solo, independent of Cat and dog.
- v45 Sunlit blue sky preset, Pollen (off), and Golden undergrass (off, under Grass).
- v44 Scenery vertical position (−15% to +15%, positive up, default 0%) leaves sky and screen overlays fixed.
- v43 Cat and dog (Village only, off) stays hidden on other backdrops without losing its saved state.
- v42 Top-edge arc preserves both Sun sliders and the Moon arc. Older presets retain their path.
- v41 Village backdrop (4-season cottages, warm dusk/night windows, chimney wisps, independent Trees/Grass).
Older schema defaults: v40 ground haze intensity 100%, v39 ground haze off, v38 fireflies off, v37 grass movement 50%, v36 wooden swing off, v35 Sun vertical offset 0%, v34 grass height/density 100%, v33 grass off, v32 sunrise/sunset offsets 0, v31 Soft glow Sun, v30 Sun opacity 100%, v29 Edge rays, v28 Soft yellow Sun, v27 Contrail Classic, v26 countryside smoke off, v25 Lone tree, v24 butterflies off, v23 Rolling Hills, v1–v21 fixed celestial horizontal position; celebrations on, tree season Spring, custom gradient inactive, frost on glass off. Save Auto, not its resolved season; older builds reject newer banks.

Read the [custom sky gradient contract](docs/development.md#custom-sky-gradients) before changing its editor, persistence, or shared rendering.

### Seasonal Celebrations Stay Night-Only

Halloween, Christmas, and New Year's use annual fixed UTC eligibility windows, separate from effective NIGHT visibility and deterministic foreground scheduling.
Sky visitors stay NIGHT-only; Christmas also dresses the hero foreground Evergreen all day, with dusk-to-dawn twinkling lights.
Keep the default-on Sky opt-out in appearance presets; the Advanced force checkbox and its consumption are debug-build-only and never bypass the sky night gate.
Preserve shared scene inputs, stable backdrops, weather layering, and existing idle/visibility policies; settled frames must still expire at calendar boundaries.
See [seasonal celebrations](docs/development.md#seasonal-sky-celebrations) for dates, artwork, and validation.

### On-Screen Text Position

Show the vertical-position control when either weather or location text is enabled; move visible lines together without changing horizontal alignment, font sizes, or spacing.
Map 0% to the block's top edge at the drawable top and 100% to its bottom edge at the drawable bottom, adapting bounds to the visible lines.
Reset/unset values use the 9% compatibility anchor, preserving the historical weather baseline at 9% of scene height and location baseline at 12.1%, even with only one line enabled.
Travel is continuous and linear on either side of the anchor, not uniformly spaced across the whole height; retain stored numeric percentages and the historical placement for presets missing the field.
Simulation honors visibility/position, showing the simulated condition without an invented temperature and the selected or resolved real location.

### Weather Acquisition and Refresh Widget

The 15-minute–6-hour refresh interval is a minimum between automatic fetches, not a background timer.
Check on preview resume, wallpaper visibility, and relevant location/provider changes; **Refresh now** and the widget bypass the interval.
Regional model selection uses published grids and the explicit Open-Meteo model identifier; outside coverage or after primary failure, make at most one request to the configured global fallback without rewriting either preference.
Cache the provider that actually returned the weather.
Retain the last successful forecast across refresh failures, target changes, and offline restarts; never replace it with clear weather merely because the current request has no result.
Persist one versioned record with its requested target, actual provider, original place label when available, and successful-refresh timestamp; simulation and failed or obsolete responses must never overwrite it.
Restored, failed-refresh, and target-mismatched weather is explicitly last-known weather until a current-target request succeeds. With no usable history, report weather unavailable.
The preview and wallpaper share the same screen-anchored notice independently of normal label visibility; **Settings → Weather → Hide stale-weather warning** defaults off and hides only that scene notice, never Settings status. Simulation suppresses the live notice.
Keep retained-weather provenance separate from the selected location, preserve request-order guards and retry backoff, and keep day/night lighting advancing. See [last-success weather](docs/development.md#last-success-weather-and-stale-status) for the persistence and verification contract.
The widget acknowledges taps immediately, waits for network, then animates during work. Briefly show ✓ for success, pause bars for full simulation, ! otherwise (including missing location or final failure).
Full simulation disables **Refresh now**; **Return to live weather** resumes updates. Keep **Last updated** visible.
After upgrades, republish the action without launching or fetching. Ignore taps during initialization.

### Experimental Provider Comparison

**Settings → Weather → Compare weather providers** queries Open-Meteo Best Match, ItaliaMeteo ICON-2I, DWD ICON EU, and MET Norway at the same effective location only after **Compare now**; users can select their observed sky.
Bypass normal primary/fallback selection without changing preferences; skip providers outside coverage and show returned forecast-valid time, condition, cloud layers, temperature, and precipitation.
Label accumulation windows: Open-Meteo's interval precedes its timestamp, MET Norway's next-hour precipitation follows it, and missing interval metadata stays unknown.
Dismissal cancels sampling; normal app results are not persisted, automatically uploaded, or placed in the normal weather cache.
**Share report** opens the Android chooser with plain text and the tester observation, excluding coordinates and place names.
Coordinates necessarily go to queried providers; preserve that disclosure and the privacy-policy guidance.

### Scene Simulator Overrides Live Weather

Preview and wallpaper share three mutually exclusive scene modes:

1. **Live** follows provider weather and automatic celestial timing.
2. **Weather override** uses the selected `SCENE_PRESETS` weather with automatic celestial timing. Acquisition continues. Neither a successful refresh nor a GPS fix clears the selection; changing the selected location, returning to live, or reaching the deadline does.
3. **Full simulation** pins the preset, day phase, and celestial progress indefinitely and suspends weather acquisition. Only this mode requires simulator access.

Weather settings and the separate weather-selection widget open the same picker. The one-tap refresh widget remains independent. Never put either manual mode's weather in the provider cache. See [weather corrections](docs/development.md#temporary-weather-corrections).
Simulator condition and day-phase controls use localized resources; the simulated weather overlay uses the same localized condition as the control on both preview and wallpaper.
Keep simulator cycle buttons usable at narrow widths and large font scales; truncate long labels between the buttons instead of shrinking their touch targets.

**Debug mode must remain WYSIWYG between the preview and live wallpaper.**
It pins meteorological conditions (cloud cover, precipitation kind/severity, fog, thunder, wind) and celestial timing while preserving all user-configured display settings:

- Intensity sliders (precipitation, wind, cloud intensity)
- Sky palette/brightness/saturation and cloud contrast
- Scenery / backdrop selections, including Lake, Cloud mountains, Treescape, photos, and legacy scenery
- Frame rate caps
- Photo background assignments and revisions

The simulator state is persisted through `SettingsRepository` and observed independently of location/weather acquisition in `WeatherSceneProvider.sceneState`.
`WeatherSceneState` publishes immutable settings, cached weather, photo revision, and location-label inputs; both surfaces derive their scene through `paramsFor` from a single captured state.
Disabling simulation selects cached weather or the normal clock-lit fallback without waiting for a refresh.
Without any retained weather, use locally calculated approximate sunrise/sunset and celestial progress for the selected city or known device fix and date, including polar day/night.
Only unavailable/invalid locations use coarse device-local clock timing; valid provider solar times and explicit simulation retain precedence.
Weather acquisition remains separate so slow or failed requests cannot block mode switching or replace cached real weather with simulated conditions.
`snapshotTarget` matching determines freshness and acquisition eligibility, not whether the last-success snapshot may render; a mismatched snapshot remains visible with its stale notice.
The actual provider attribution in `WeatherSnapshot.source` may differ from that requested configuration after fallback; never use actual attribution as the cache-target key.
Current manual location labels derive from the captured settings; geocoded labels carry `locationLabelTarget`. When displaying retained weather for a different location, use its original cached place label instead of pairing it with the newly selected place.
`deviceLocation` captures the most recently known device fix; if a simulator status refresh observes a different point, the old snapshot becomes stale and its refresh interval cannot throttle acquisition for the new point.
The preview reacts to state emissions, and the wallpaper invalidates its parameter cache when the state identity changes; unchanged inputs retain the once-per-second clock update.
Never put weather I/O inside the simulator-settings mutation lock or a settings collector.
Overlapping ordinary refreshes for the latest weather/location target share application-scoped work; changing targets or starting a forced refresh prevents reuse of obsolete work.
Explicit forced refreshes retain their existing independent request-order guards.
Simulator button actions are relative intents evaluated against the latest persisted settings inside the mutation lock, not absolute values captured by the composable.
`PhotoBackgroundRepository.state` publishes usable bucket availability and the render-invalidating revision together after a completed file mutation; consumers must not recreate independently published photo state.
Only an unfinished celestial-progress slider gesture stays local to the preview; committing it updates the shared selection.
To prevent the simulator and live weather paths from drifting, whenever any new render parameter, intensity multiplier, scene setting, or display behavior is introduced:

1. Add it to `SceneParams` and `sceneParamsFor`.
2. Wire it into `WeatherSceneProvider` for live, simulated, and fallback parameters, using the settings in the captured `WeatherSceneState`.
3. Wire it into `debugSceneParams` in `SceneDebugPresets.kt` (unless deliberately intended as debug-only).
4. Keep `HomeScreen` consuming the shared provider parameters rather than assembling a second simulator scene or mirroring individual display settings in `HomeViewModel`.
5. Add unit tests in `SceneDebugPresetsTest` and `WeatherSceneProviderTest` asserting that the setting reaches the generated `SceneParams`.

### Two-Phase Rendering Pipeline (`SceneRenderer`)

- `renderBackdrop(canvas, width, height, params)`: Static layers (sky gradient, overcast ceiling, fog base, haze, vignette). Cached into a `Bitmap` by `WeatherLiveWallpaperService` and `HomeScreen`; re-rasterized only when `backdropSignature(params)` changes.
- `renderForeground(canvas, width, height, params, timeSeconds)`: Dynamic animated layers (stars, celestial body, birds, clouds, scenery, fog drift, precipitation, lightning, overlay text). Redrawn every frame.
- `SceneScreenEffects` draws once after restoring world translation and completing backdrop crossfades: glass droplets and snowfall frost, readability overlays, then weather/location labels. Both production surfaces suppress foreground labels and use this shared viewport-sized pass so screen effects do not scroll or double-composite.
- Readability strengths are opt-in display settings shared by Home/Lock, preview, simulator, live weather, and fallback. `wallpaperDimmingStrength` and `statusBarShadeStrength` normalize to 0–0.6, with non-finite values resolving off. Uniform black dimming covers the completed scene; the additional top gradient fades out over 18% of visible height. Cache its shader by height, preserve label brightness, and exclude both strengths from `backdropSignature`.
- `LightningBoltLayer` builds deterministic, midpoint-displaced channels with tapered filled cores and branches rooted on parent vertices. It caches geometry and an immutable downscaled software-blurred bloom by strike seed and surface dimensions; per-frame drawing changes only flash opacity. Keep blur generation out of steady-state frames and preserve `SceneRenderer`'s shared strike schedule, echoes, sheet lightning, and rain illumination.
- `MoonLayer` prepares only the requested quantized lunar phase off the rendering thread, including source decoding, phase-image synthesis, and the bounded phase-alpha samples used for star compensation. Render callbacks capture an atomically published immutable prepared phase and never construct a phase image or wait on its preparation lock; an unprepared phase draws neither a stale disc nor a lunar halo. Keep retained phases bounded without recycling a bitmap a frame may still reference, and invalidate both Home and the wallpaper on preparation completion even when animation is settled.
- `MoonOcclusionLayer` gives the lunar surface spatial transmission rather than whole-disc dimming. Rasterize the existing scattered-cloud draw path into its reusable, bounded moon-local buffer; dense overlap hides lunar detail while clear gaps remain bright and thin edges stay translucent. Keep the halo's phase-weighted attenuation independent. Mask intersecting stars and meteors in their own small layers before drawing the transmitted moon, compensating only for opacity removed by clouds so lunar phase alpha is never applied twice at uncovered edges. Obscured pixels must reveal the existing sky rather than a black disc or additional background stars. Never introduce a full-screen star layer or per-pixel cloud-geometry sampling loop. Invalidate stationary masks for changed scene inputs, geometry, daily cloud layout, and completion of cloud-bank prewarming.
- Cloud decks use `CloudLayer` for fair-weather cumulus (seeded placement populations) and the partly-cloudy transition/legacy overcast fallback (`cloud_overcast_hero`, `cloud_overcast_support`, `cloud_overcast_veil`), while enabled builds render `drawCloudDrift` overcast and precipitation decks through `StormCloudPrototype`.
- `scripts/generate-cloud-textures.py` reproducibly regenerates the procedural clear-sky cloud textures it owns with `uv run scripts/generate-cloud-textures.py` and samples no third-party artwork. The dedicated overcast sources are first-party authored assets and are not derived from the reference APK.
	- Sparse, scattered, and partly cloudy use four shared `cloud_cumulus_hero_*` sprites; the far profile uses `cloud_cumulus_far_veil_*`. As dry low cover rises from partly to mostly cloudy, keep the same foreground placements and introduce `cloud_cumulus_rear_bank` behind them at intermediate drift speed. The faint transitional support bank must not enable the overcast ceiling, tint, or bank stack. Regenerate fair-weather sprites with `scripts/generate-cumulus-sprites.py`.
	- `drawCloudDrift` composes overcast from a far veil, a support bank, one screen-dominant hero bank, and a low bridge veil. At least one visible bank must span most of a portrait viewport, and the combined bank field must reach well into the mid-sky so overcast reads as a ceiling rather than floating fair-weather puffs. Preserve the dedicated assets' 3:1 proportions instead of vertically stretching them; bank height is capped to 55% of the surface in wide viewports.
- A cloud deck spans `CLOUD_TEXTURE_VIEWPORTS` viewport widths before repeating unless it passes its own `viewports`. Overcast banks deliberately use shorter spans so their source masses remain screen-dominant.
- Dense fog without precipitation suppresses the animated overcast banks and relies on its own fog base plus drifting veil tiles instead. Fog uses broad, elongated, heavily blurred bands at multiple heights, never recognizable cumulus silhouettes; its layers share one prevailing drift with parallax instead of counter-scrolling like smoke, and their tint follows the day phase.
- Overcast bank sources are decoded once during prewarm and then transformed, tinted, and alpha-scaled without regenerating their source pixels. Do not generate source cloud artwork or source masks from `renderForeground` / `drawCloudDrift`; the bounded lunar transmission buffer only composites already-decoded artwork. Do not use artwork from the reference APK or third parties.

### Humidity Haze Is Drawing Strength, Not Fog Semantics

Provider relative humidity is optional weather data. Missing or non-finite humidity must behave exactly like no humidity haze.
`SceneParams.fogDensity` remains reserved for provider-reported fog and continues to drive all semantic fog behavior such as palette, cloud, celestial, visibility, and optical decisions.
`SceneParams.humidityHazeDensity` is a separate derived overlay: it is zero through 85% relative humidity, rises smoothly above that threshold, and is capped at 0.25 at 100% or higher.
Provider-reported fog takes precedence and forces humidity haze to zero, so the shared fog layers never stack.
`effectiveFogDensity()` combines those two values for drawing the existing fog base and drifting veil geometry only. Never feed that combined drawing strength back into weather classification or any semantic `fogDensity` consumer.
Backdrop invalidation follows the derived `humidityHazeDensity`, not raw humidity: humidity changes below the onset threshold must not invalidate a static backdrop, while changes that alter the derived haze must invalidate it.
The `HUMID HAZE` simulator preset stays at the end of `SCENE_PRESETS` so persisted preset indices remain stable.

### Cloud Coverage Belongs to Placement, Never to Paint Alpha

When a provider supplies vertical cloud layers, low cover drives the near cumulus population and its sun-edge sampling, mid cover drives the distant deck, and the stronger of low/mid cover drives opaque-sky effects such as the overcast ceiling, haze, and direct-sun obstruction.
High cover is not an opaque-cumulus signal; it drives the dedicated sparse, scattered, and broken cirrus populations, which are generated reproducibly and draw behind lower cloud layers.
When a provider supplies only total cover, preserve the legacy single-scalar rendering path rather than inventing layer values.

How much cloud a clear sky holds is chosen by placements and by fading in newly introduced formations, never by scaling one fixed deck's alpha.
Alpha scales an entire cloud body uniformly, so raising it cannot add a cloud; it can only make the same silhouette less transparent.
A sunlit crown that cannot reach white reads as haze no matter how the placement is tuned.

Cloud Size is one global 50–150% control (default/reset 100%) with an inline warning strictly above 125% in every weather condition.
Normalize legacy and non-finite sizes through `normalizeCloudSizeScale` across settings, presets, live weather, simulation, fallback, and cloud renderers; see [cloud-size limits](docs/development.md#cloud-size-limits).

The cloud-material and placement corollaries are documented in [cloud material and coverage](docs/development.md#cloud-material-and-coverage).

### Preview Cloud Work Before Building

`uv run scripts/preview-clear-sky.py [out.png]` previews clear-sky decks over the gradient without rebuilding. Mirror Kotlin deck geometry, alpha ramps and tint changes in this Python design aid, not a test. Kotlin is authoritative.
- Fog retains downscaled scrolling veil tiles pre-rendered into the `tiles` map and blitted with alpha and motion; generation happens only on cache misses, never per frame.
