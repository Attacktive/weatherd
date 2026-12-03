# Daytime Butterflies Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an independent default-off butterfly toggle for all backdrops (#490).

**Architecture:** Pass one saved Boolean through the existing shared scene path. Sample and draw a small foreground animation from scene time; never create a separate animation loop.

**Tech Stack:** Kotlin, Compose, DataStore, Android Canvas, Gradle.

**Spec:** [Approved design](../specs/2026-12-03-daytime-butterflies-design.md)

## Global Constraints

Every backdrop, including custom photos; fair daylight only. One or two small butterflies with quiet gaps. No new library, alarm, simulator-only switch, or background work.

## Review Focus

- An old preset applied over an enabled setting must turn butterflies off.
- Bird and sun visibility controls must not gate butterflies.
- Changing backdrops must preserve the toggle, including when Trees is disabled.
- Toggling while simulated or offline must not require a refresh.
- Paused or settled scenes must not gain a new source of redraws.

## 1. Save the option and expose it on both surfaces

Base Kotlin paths are relative to `app/src/main/java/xyz/attacktive/weatherd/`.

- [ ] Add `butterfliesEnabled: Boolean = false` in `domain/model/AppSettings.kt`; persist it in `domain/repository/SettingsRepository.kt`. Add a localized switch beside Birds in `ui/settings/AppearanceSections.kt`, not inside BirdSettings' conditional content. Update each supported `res/values*/strings.xml`.
- [ ] Carry the value through `domain/model/AppearancePreset.kt` and `domain/repository/AppearancePresetRepository.kt`. Write schema 24, continue reading versions 1–23, and decode an absent flag as false. Exercise clean install, independent reset, enabled round-trip, and old preset applied over enabled settings.
- [ ] Thread the Boolean through `domain/render/{SceneParams,SceneDebugPresets,WeatherSceneProvider}.kt`; cover live, fallback, override and simulation using `WeatherSceneProviderTest` and `SceneDebugPresetsTest`. The flag must not affect the backdrop signature.

## 2. Draw and verify the animation

- [ ] Implement `domain/render/ButterflyLayer.kt` and call it in `SceneRenderer.kt` after scenery and before screen effects. Gate on the flag and fair daylight, not on the backdrop, birds, trees, or sun visibility. Use deterministic time slots, an offscreen entrance and exit, independent wingbeats for paired butterflies, and reusable drawing state.
- [ ] Test active and quiet timestamps, deterministic sampling, weather/phase exclusion, and no pixels when off. At a known active timestamp compare enabled/disabled foregrounds over each backdrop, including a populated photo. Compare two nearby active frames to establish motion. Freeze unrelated scene inputs for pixel comparisons.
- [ ] Run the targeted Gradle JVM tests for settings, presets, scene propagation and scheduling. Inspect a short rendering sequence for motion and contrast on both a photo and a built-in backdrop. Check that disabling immediately removes the effect and that a settled scene stays settled.
- [ ] Run the ordinary connected instrumentation suite on an explicitly selected disposable device per `docs/development.md` before opening a PR. Update the shared wildlife and compatibility contracts.
- [ ] Review changes against coding conventions.
- [ ] Commit on the feature branch, open the verified PR for #490, and update #194 to reflect the actual delivery state. Do not merge or release without authorization.
