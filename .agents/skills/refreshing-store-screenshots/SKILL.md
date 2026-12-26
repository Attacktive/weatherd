---
name: 'refreshing-store-screenshots'
description: 'Use when a maintainer wants to capture, refresh, review, or publish Weatherd Google Play store screenshots, phone or tablet listing assets, or their README previews.'
---

# Refreshing Weatherd store screenshots

Show what someone installing the advertised release can actually see. Capture each form factor in Android; only README thumbnails get resized.

## Plan the set

Read `store/README.md` for the current inventory and `README.md` for the gallery links and alt text. Check which release is available to the intended audience; a new tag or beta alone does not establish production availability. Record the installed version, locale, device, scene settings and intended slot for each candidate.

Lead with a distinctive wallpaper that reads at thumbnail size. Contrast weather, scenery and lighting across the set (for example, a sunny Lone tree, rain over the lake and Village at dusk). Include the current Appearance UI to show customization. Compose separately for landscape instead of cropping a phone image.

| Asset | Native size | Destination |
|---|---|---|
| Phone | 1080 × 1920 portrait | Play and full-size gallery links |
| Tablet | 2560 × 1440 landscape | Play and tablet links |
| Phone preview | 720 × 1280 derivative | README only, never Play |

## Capture and export

1. Use a disposable, account-free emulator with the shipped release installed. Check `adb devices -l`, select its serial explicitly and verify the AVD name. Leave the reserved provider-evaluation AVD alone. Check `adb -s "$ANDROID_SERIAL" shell dumpsys package xyz.attacktive.weatherd` for version name and code. Do not substitute debug artwork, a desktop render or personal device data.
2. Set the scene in the simulator, hide its controls for scenery, and let transitions finish. For a settings shot, show the real controls. Remove notifications, location labels and personal photos before capture.
3. From the repository root, run this phone example with the actual disposable serial. Use a fresh staging directory per take. The [helper](scripts/screenshots.py) uses `uv` and the repository Android SDK lookup (`ANDROID_HOME`); it neither configures the device nor replaces files.

```sh
export ANDROID_SERIAL=emulator-5586
helper=.agents/skills/refreshing-store-screenshots/scripts/screenshots.py
stage=$(mktemp -d)
uv run "$helper" capture "$stage/raw.png"
uv run "$helper" export phone "$stage/raw.png" "$stage/screenshot-phone-rain-1080x1920.png" --preview "$stage/screenshot-phone-rain-preview.png"
```

Use `export tablet` without `--preview` for a native tablet capture. Omit `--preview` for phone slots that link directly to the upload. Keep raw files outside Git. If an export fails, inspect the error and use fresh output paths; never upscale a preview to fill a missing slot.

## Review and handoff

- Inspect each opaque 24-bit RGB PNG at full size and the ordered set at thumbnail size. Reject clipping, illegible text, visual glitches, private details and accidental overlays. A successful export checks pixels, not the scene or build.
- Replace only reviewed assets in `store/`. Regenerate every affected reduced preview and update `store/README.md` with the version, dimensions and subjects.
- In `README.md`, update the gallery introduction (release and capture method), column headings, tablet labels, links and alt text. Distinguish settings shots from hidden-control scenes. Open the gallery and follow its links.
- Present ordered phone and tablet candidates by locale for approval. **Stop before changing Play Console without explicit approval for that listing and set.** Repository approval is not publication approval.
- Before an authorized replacement, preserve the previous images and order for rollback. Use only full-size uploads. Check the public listing after publication for order, cropping, readability and stale shots. Report staged, submitted and publicly visible separately; pending review is not live.
