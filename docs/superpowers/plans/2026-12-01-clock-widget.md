# Clock Widget Implementation Plan

> **For agentic workers:** Use subagent-driven-development or executing-plans to implement the selected approach.

**Goal:** Add a transparent, independently resizable launcher clock with tall narrow digits, a steady colon, localized date, and cached weather. Digit opacity is per instance; the date and weather remain legible.

**Architecture:** Follow the existing Android AppWidgetProvider/RemoteViews convention. Let launcher-hosted TextClock views tick and handle midnight rather than waking Weatherd each minute. Keep forecast display separate from acquisition and from the existing refresh and override widgets.

**Tech stack:** Kotlin, Android RemoteViews, XML resources, existing WeatherCacheRepository and temperature-unit preference. No new dependencies.

**Spec:** [Issue #256](https://github.com/Attacktive/weatherd/issues/256) and the approved mockup: date upper left, condition icon and temperature upper right, time beneath. Only the time including its colon changes opacity.

## Global constraints

- Use real retained weather, not simulated conditions, weather corrections, or a fabricated zero. No weather data means an empty weather slot.
- Honor device time format, locale, and time zone. Resize in both axes on the launcher's grid. Do not alter the wallpaper, existing widgets, or acquisition policy.

## Review focus

Minute and midnight rollover without a running app; small and wide launcher bounds; two widget IDs with different opacity; canceled configuration or removal; weather missing at placement and arriving later.

### 1. Launcher presentation

- [ ] Add `WeatherClockWidgetProvider.kt` in the existing `widget` package, `res/layout/widget_weather_clock.xml`, `res/xml/weather_clock_widget_info.xml`, and register the provider in `AndroidManifest.xml`. Supply localized picker labels and a representative preview.
- [ ] Use a transparent layout with two host clocks (date/time), a literal steady colon in both hour formats, and condensed digits. On resize, fit the complete time including the widest supported hour string and reserve height for the metadata row. Handle initial placement before size options arrive and package replacement.
- [ ] Verify 12/24-hour formatting and lack of clipping at compact and expanded sizes in a real widget host. Check midnight changes date without a Weatherd fetch.

### 2. Cached weather

- [ ] Read `WeatherCacheRepository.load()` and the existing temperature-unit preference once per update batch off the main thread. Render a condition icon and formatted temperature only when appropriate. Include a localized spoken description. Do not start the scene provider to populate the clock.
- [ ] Republish when a real cache write succeeds or the temperature unit changes. Skip reads and rendering when there are no clock widget IDs. Verify empty-cache placement followed by a real observation and unit change; ensure simulation cannot replace the displayed observation.

### 3. Per-instance appearance

- [ ] Add `WeatherClockWidgetConfigurationActivity.kt`, register the widget configuration intent, and provide a live opacity preview. Save by validated widget ID only on confirmation; leave canceled edits untouched and remove settings on widget deletion. Support editing an existing instance on launchers without native reconfiguration via direct widget interaction.
- [ ] Exercise independent widget IDs, reconfiguration cancellation, deletion, and opacity extremes. Check that the colon fades with the digits and the metadata does not.

### 4. Delivery

- [ ] Run the affected tests and project checks. On an explicitly identified disposable non-evaluation device, run the documented ordinary connected suite with `ANDROID_SERIAL`. Check launcher placement, resizing, and time updates on the final build.
- [ ] Review changes against coding conventions.
- [ ] Commit on the feature branch and open a PR through Gremlin with instrumentation evidence. Do not merge or release without authorization; update the roadmap at issue completion.
