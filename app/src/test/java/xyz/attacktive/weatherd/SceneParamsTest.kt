package xyz.attacktive.weatherd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.CloudCover
import xyz.attacktive.weatherd.domain.model.CloudLayers
import xyz.attacktive.weatherd.domain.model.CustomSkyGradient
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SkyGradientDirection
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.WeatherObservation
import xyz.attacktive.weatherd.domain.model.WeatherSnapshot
import xyz.attacktive.weatherd.domain.render.OverlayLabels
import xyz.attacktive.weatherd.domain.render.SceneParams
import xyz.attacktive.weatherd.domain.render.backdropSignature
import xyz.attacktive.weatherd.domain.render.sceneParamsFor
import xyz.attacktive.weatherd.domain.render.showsDirectSun
import xyz.attacktive.weatherd.domain.render.showsLensFlare
import xyz.attacktive.weatherd.domain.weather.SEVERITY_DRIZZLE
import xyz.attacktive.weatherd.domain.weather.SEVERITY_STEADY
import xyz.attacktive.weatherd.domain.weather.SEVERITY_STORM
import xyz.attacktive.weatherd.domain.weather.conditionForWmoCode

class SceneParamsTest {
	@Test
	fun `derives scene features from a snowy snapshot`() {
		val snapshot = snapshot(weatherCode = 71, precipitationMillimeters = 3.0, windSpeedKilometersPerHour = 20.0, cloudCoverPercent = 100)

		val params = sceneParamsFor(snapshot, NOW)

		assertEquals(DayPhase.DAY, params.dayPhase)
		val precipitation = params.precipitation
		assertNotNull(precipitation)
		assertEquals(PrecipitationKind.SNOW, precipitation!!.kind)
		assertEquals(SEVERITY_STEADY, precipitation.severity, 0.0001f)
		assertEquals(0.4856f, precipitation.observed, 0.0001f)
		assertEquals(1f, params.cloudiness, 0.0001f)
		assertEquals(0f, params.fogDensity, 0.0001f)
		assertFalse(params.thunder)
		assertEquals(0.6598f, params.windFactor, 0.0001f)
	}

	@Test
	fun `dry snapshot has no precipitation and keeps cloud cover`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 10.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(snapshot, NOW)

		assertNull(params.precipitation)
		assertEquals(0.4f, params.cloudiness, 0.0001f)
		assertEquals(0f, params.fogDensity, 0.0001f)
		assertFalse(params.thunder)
	}

	@Test
	fun `cloud layers reach scene params independently of total cover`() {
		val snapshot = snapshot(
			weatherCode = 1,
			precipitationMillimeters = 0.0,
			windSpeedKilometersPerHour = 5.0,
			cloudCoverPercent = 80,
			cloudLayers = CloudLayers(lowPercent = 5, midPercent = 20, highPercent = 80)
		)

		val params = sceneParamsFor(snapshot, NOW)

		assertEquals(0.8f, params.cloudiness, 0.0001f)
		assertNotNull(params.cloudLayers)
		assertEquals(0.05f, params.cloudLayers!!.low, 0.0001f)
		assertEquals(0.2f, params.cloudLayers.mid, 0.0001f)
		assertEquals(0.8f, params.cloudLayers.high, 0.0001f)
	}

	@Test
	fun `thunderstorm combines rain severity with thunder and independent cloud cover`() {
		val snapshot = snapshot(weatherCode = 95, precipitationMillimeters = 8.0, windSpeedKilometersPerHour = 36.0, cloudCoverPercent = 90)

		val params = sceneParamsFor(snapshot, NOW)

		val precipitation = params.precipitation
		assertNotNull(precipitation)
		assertEquals(PrecipitationKind.RAIN, precipitation!!.kind)
		assertEquals(SEVERITY_STORM, precipitation.severity, 0.0001f)
		assertEquals(0.8747f, precipitation.observed, 0.0001f)
		assertTrue(params.thunder)
		assertEquals(0.9f, params.cloudiness, 0.0001f)
		assertEquals(0f, params.fogDensity, 0.0001f)
		assertEquals(0.9387f, params.windFactor, 0.0001f)
	}

	@Test
	fun `fog sets density without inventing precipitation`() {
		val snapshot = snapshot(weatherCode = 45, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 4.0, cloudCoverPercent = 100)

		val params = sceneParamsFor(snapshot, NOW)

		assertNull(params.precipitation)
		assertEquals(1f, params.fogDensity, 0.0001f)
		assertEquals(1f, params.cloudiness, 0.0001f)
		assertFalse(params.thunder)
	}

	@Test
	fun `drizzle keeps rain severity while cloud cover stays independent`() {
		// A light shower under a broken sky: the WMO code only sets precip; cover comes from the API field.
		val snapshot = snapshot(weatherCode = 51, precipitationMillimeters = 1.0, windSpeedKilometersPerHour = 12.0, cloudCoverPercent = 35)

		val params = sceneParamsFor(snapshot, NOW)

		val precipitation = params.precipitation
		assertNotNull(precipitation)
		assertEquals(PrecipitationKind.RAIN, precipitation!!.kind)
		assertEquals(SEVERITY_DRIZZLE, precipitation.severity, 0.0001f)
		assertEquals(0.2512f, precipitation.observed, 0.0001f)
		assertEquals(0.35f, params.cloudiness, 0.0001f)
		assertEquals(0f, params.fogDensity, 0.0001f)
		assertFalse(params.thunder)
	}

	@Test
	fun `a light breeze reaches well past the raw linear fraction`() {
		// 10 km/h is a quarter of the 40 km/h ceiling, but a quarter-strength wind is invisible — the curve lifts it to nearly half.
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 10.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(snapshot, NOW)

		assertEquals(0.4353f, params.windFactor, 0.0001f)
	}

	@Test
	fun `a gale still reads as near maximum`() {
		// The curve must not eat the top of the range: 36 of 40 km/h stays close to 1.
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 36.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(snapshot, NOW)

		assertEquals(0.9387f, params.windFactor, 0.0001f)
	}

	@Test
	fun `wind past the ceiling saturates instead of overflowing`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 120.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(snapshot, NOW)

		assertEquals(1f, params.windFactor, 0.0001f)
	}

	@Test
	fun `dead calm stays at zero`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 0.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(snapshot, NOW)

		assertEquals(0f, params.windFactor, 0.0001f)
	}

	@Test
	fun `Moon opacity affects only foreground drawing and not the static backdrop`() {
		val snapshot = snapshot(weatherCode = 1, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 8.0, cloudCoverPercent = 20)
		val defaultParams = sceneParamsFor(snapshot, NOW)
		val fadedParams = sceneParamsFor(snapshot, NOW, moonOpacity = 0.35f)
		val invalidParams = sceneParamsFor(snapshot, NOW, moonOpacity = Float.NaN)

		assertEquals(1f, defaultParams.moonOpacity, 0.0001f)
		assertEquals(0.35f, fadedParams.moonOpacity, 0.0001f)
		assertEquals(1f, invalidParams.moonOpacity, 0.0001f)
		assertEquals(backdropSignature(defaultParams), backdropSignature(fadedParams))
	}

	@Test
	fun `the wind scale rides through without touching the observation`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 12.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(snapshot, NOW, windScale = 0.5f)

		assertEquals(0.4856f, params.windFactor, 0.0001f)
		assertEquals(0.5f, params.windScale, 0.0001f)
	}

	@Test
	fun `scaling the wind up does not clamp windFactor`() {
		val snapshot = snapshot(weatherCode = 95, precipitationMillimeters = 8.0, windSpeedKilometersPerHour = 36.0, cloudCoverPercent = 90)

		val params = sceneParamsFor(snapshot, NOW, windScale = 2f)

		assertEquals(0.9387f, params.windFactor, 0.0001f)
		assertEquals(2f, params.windScale, 0.0001f)
	}

	@Test
	fun `the precipitation scale rides through without touching the observation`() {
		// The observation stays an honest reading of the weather; the preference is applied later, at the drop count.
		val snapshot = snapshot(weatherCode = 51, precipitationMillimeters = 1.0, windSpeedKilometersPerHour = 12.0, cloudCoverPercent = 35)

		val params = sceneParamsFor(snapshot, NOW, precipitationScale = 0.25f)

		assertEquals(0.2512f, params.precipitation!!.observed, 0.0001f)
		assertEquals(0.25f, params.precipitationScale, 0.0001f)
	}

	@Test
	fun `the cloud scale rides through without touching the observation`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 12.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(snapshot, NOW, cloudScale = 0.5f)

		assertEquals(0.4f, params.cloudiness, 0.0001f)
		assertEquals(0.5f, params.cloudScale, 0.0001f)
	}

	@Test
	fun `sky and cloud appearance preferences ride through without changing weather`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 12.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(
			snapshot,
			NOW,
			cloudContrastScale = 1.4f,
			skyBrightnessScale = 0.8f,
			nightBrightnessScale = 0.4f,
			skySaturationScale = 1.2f,
			skyColorPreset = SkyColorPreset.CYBERPUNK
		)

		assertEquals(0.4f, params.cloudiness, 0.0001f)
		assertEquals(1.4f, params.cloudContrastScale, 0.0001f)
		assertEquals(0.8f, params.skyBrightnessScale, 0.0001f)
		assertEquals(0.4f, params.nightBrightnessScale, 0.0001f)
		assertEquals(1.2f, params.skySaturationScale, 0.0001f)
		assertEquals(SkyColorPreset.CYBERPUNK, params.skyColorPreset)
	}

	@Test
	fun `readability overlay settings reach scene params and are clamped to valid range`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 10.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(
			snapshot,
			NOW,
			wallpaperDimmingStrength = 0.45f,
			statusBarShadeStrength = 0.9f
		)

		assertEquals(0.45f, params.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0.6f, params.statusBarShadeStrength, 0.0001f)
	}

	@Test
	fun `non-finite readability overlay strengths resolve to off in scene params`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 10.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(
			snapshot,
			NOW,
			wallpaperDimmingStrength = Float.NaN,
			statusBarShadeStrength = Float.POSITIVE_INFINITY
		)

		assertEquals(0f, params.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0f, params.statusBarShadeStrength, 0.0001f)
	}

	@Test
	fun `moon size scale is clamped and non-finite values resolve to one in scene params`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 10.0, cloudCoverPercent = 40)

		val clampedLow = sceneParamsFor(snapshot, NOW, moonSizeScale = 0.1f)
		assertEquals(0.5f, clampedLow.moonSizeScale, 0.0001f)

		val clampedHigh = sceneParamsFor(snapshot, NOW, moonSizeScale = 3.0f)
		assertEquals(2.0f, clampedHigh.moonSizeScale, 0.0001f)

		val nanParams = sceneParamsFor(snapshot, NOW, moonSizeScale = Float.NaN)
		assertEquals(1.0f, nanParams.moonSizeScale, 0.0001f)

		val infParams = sceneParamsFor(snapshot, NOW, moonSizeScale = Float.POSITIVE_INFINITY)
		assertEquals(1.0f, infParams.moonSizeScale, 0.0001f)
	}

	@Test
	fun `rainbow size scale is clamped and non-finite values resolve to one in scene params`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 10.0, cloudCoverPercent = 40)

		val clampedLow = sceneParamsFor(snapshot, NOW, rainbowSizeScale = 0.1f)
		assertEquals(0.6f, clampedLow.rainbowSizeScale, 0.0001f)

		val clampedHigh = sceneParamsFor(snapshot, NOW, rainbowSizeScale = 3.0f)
		assertEquals(1.4f, clampedHigh.rainbowSizeScale, 0.0001f)

		val nanParams = sceneParamsFor(snapshot, NOW, rainbowSizeScale = Float.NaN)
		assertEquals(1.0f, nanParams.rainbowSizeScale, 0.0001f)

		val infParams = sceneParamsFor(snapshot, NOW, rainbowSizeScale = Float.POSITIVE_INFINITY)
		assertEquals(1.0f, infParams.rainbowSizeScale, 0.0001f)
	}


	@Test
	fun `the scales leave a dry calm snapshot alone`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 0.0, cloudCoverPercent = 40)

		val params = sceneParamsFor(snapshot, NOW, precipitationScale = 2f, windScale = 2f)

		assertNull(params.precipitation)
		assertEquals(0f, params.windFactor, 0.0001f)
		assertEquals(2f, params.precipitationScale, 0.0001f)
		assertEquals(2f, params.windScale, 0.0001f)
	}

	@Test
	fun `a changed photo revision makes otherwise identical params unequal`() {
		val snapshot = snapshot(weatherCode = 2, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 10.0, cloudCoverPercent = 40)

		val before = sceneParamsFor(snapshot, NOW, BackdropScene.PHOTO, photoRevision = 4)
		val after = sceneParamsFor(snapshot, NOW, BackdropScene.PHOTO, photoRevision = 5)

		// The wallpaper caches its backdrop against backdropSignature and the preview remembers against it too, so both redraw on exactly this inequality and nothing else.
		assertNotEquals(before, after)
		assertNotEquals(backdropSignature(before), backdropSignature(after))
	}

	@Test
	fun `sun style changes leave cached backdrop pixels reusable`() {
		val classic = fullyPopulatedParams().copy(sunStyle = SunStyle.CLASSIC)
		val radiant = classic.copy(sunStyle = SunStyle.RADIANT)

		assertNotEquals(classic, radiant)
		assertEquals(backdropSignature(classic), backdropSignature(radiant))
	}

	@Test
	fun `sunbeam mode changes leave cached backdrop pixels reusable`() {
		val throughClouds = fullyPopulatedParams().copy(sunbeamMode = SunbeamMode.THROUGH_CLOUDS)
		val clearSkiesToo = throughClouds.copy(sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO)
		val off = throughClouds.copy(sunbeamMode = SunbeamMode.OFF)

		assertNotEquals(throughClouds, clearSkiesToo)
		assertNotEquals(throughClouds, off)
		assertEquals(backdropSignature(throughClouds), backdropSignature(clearSkiesToo))
		assertEquals(backdropSignature(throughClouds), backdropSignature(off))
	}

	@Test
	fun `moon size scale changes leave cached backdrop pixels reusable`() {
		val small = fullyPopulatedParams().copy(moonSizeScale = 0.5f)
		val large = fullyPopulatedParams().copy(moonSizeScale = 1.8f)

		assertNotEquals(small, large)
		assertEquals(backdropSignature(small), backdropSignature(large))
	}

	@Test
	fun `rainbow size scale changes leave cached backdrop pixels reusable`() {
		val small = fullyPopulatedParams().copy(rainbowSizeScale = 0.6f)
		val large = fullyPopulatedParams().copy(rainbowSizeScale = 1.4f)

		assertNotEquals(small, large)
		assertEquals(backdropSignature(small), backdropSignature(large))
	}

	@Test
	fun `the backdrop signature excludes foreground-only fields`() {
		val params = fullyPopulatedParams().copy(dayPhase = DayPhase.DAY)

		val signature = backdropSignature(params)

		assertEquals(0f, signature.windFactor, 0.0001f)
		assertEquals(1f, signature.precipitationScale, 0.0001f)
		assertEquals(1f, signature.windScale, 0.0001f)
		assertEquals(1f, signature.cloudCountScale, 0.0001f)
		assertEquals(0f, signature.moonPhase, 0.0001f)
		assertEquals(0f, signature.celestialProgress, 0.0001f)
		assertEquals(1f, signature.rainbowSizeScale, 0.0001f)

		// Putting the foreground-only fields back has to reproduce the original, which proves nothing else was touched.
		assertEquals(
			params,
			signature.copy(
				windFactor = params.windFactor,
				precipitationScale = params.precipitationScale,
				windScale = params.windScale,
				cloudCountScale = params.cloudCountScale,
				moonPhase = params.moonPhase,
				celestialProgress = params.celestialProgress,
				overlayLabels = params.overlayLabels,
				cloudContrastScale = params.cloudContrastScale,
				rainbowSizeScale = params.rainbowSizeScale,
				sunHorizontalPosition = params.sunHorizontalPosition
			)
		)
	}

	@Test
	fun `foreground-only weather and cloud count fields leave cached backdrop pixels reusable`() {
		val base = fullyPopulatedParams().copy(dayPhase = DayPhase.DAY)

		assertEquals(backdropSignature(base), backdropSignature(base.copy(windFactor = 0.95f)))
		assertEquals(backdropSignature(base), backdropSignature(base.copy(windScale = 2f)))
		assertEquals(backdropSignature(base), backdropSignature(base.copy(precipitationScale = 2f)))
		assertEquals(backdropSignature(base), backdropSignature(base.copy(cloudCountScale = 0.5f)))
	}

	@Test
	fun `early dawn progress invalidates a procedural backdrop before the daylight blend changes`() {
		val early = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DAWN,
			backdropScene = BackdropScene.NONE,
			celestialProgress = 0.1f
		)

		val later = early.copy(celestialProgress = 0.4f)

		assertNotEquals(backdropSignature(early), backdropSignature(later))
	}

	@Test
	fun `late dawn progress invalidates a procedural backdrop`() {
		val sunrise = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DAWN,
			backdropScene = BackdropScene.NONE,
			celestialProgress = 0.5f
		)

		val morning = sunrise.copy(celestialProgress = 0.75f)

		assertNotEquals(backdropSignature(sunrise), backdropSignature(morning))
	}

	@Test
	fun `dusk progress invalidates a procedural backdrop`() {
		val early = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DUSK,
			backdropScene = BackdropScene.NONE,
			celestialProgress = 0.1f
		)

		val sunset = early.copy(celestialProgress = 0.5f)

		assertNotEquals(backdropSignature(early), backdropSignature(sunset))
	}

	@Test
	fun `dusk progress stays foreground-only when a photo actually resolves`() {
		val early = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DUSK,
			backdropScene = BackdropScene.PHOTO,
			celestialProgress = 0.1f
		)

		val sunset = early.copy(celestialProgress = 0.5f)

		assertEquals(
			backdropSignature(early, backgroundPhotoAvailable = true),
			backdropSignature(sunset, backgroundPhotoAvailable = true)
		)
	}

	@Test
	fun `dusk photo fallback keeps procedural progress in the signature`() {
		val early = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DUSK,
			backdropScene = BackdropScene.PHOTO,
			celestialProgress = 0.1f
		)

		val sunset = early.copy(celestialProgress = 0.5f)

		assertNotEquals(
			backdropSignature(early, backgroundPhotoAvailable = false),
			backdropSignature(sunset, backgroundPhotoAvailable = false)
		)
	}

	@Test
	fun `late dawn progress stays foreground-only when a photo actually resolves`() {
		val sunrise = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DAWN,
			backdropScene = BackdropScene.PHOTO,
			celestialProgress = 0.5f
		)

		val morning = sunrise.copy(celestialProgress = 0.75f)

		assertEquals(
			backdropSignature(sunrise, backgroundPhotoAvailable = true),
			backdropSignature(morning, backgroundPhotoAvailable = true)
		)
	}

	@Test
	fun `late dawn photo fallback keeps procedural progress in the signature`() {
		val sunrise = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DAWN,
			backdropScene = BackdropScene.PHOTO,
			celestialProgress = 0.5f
		)

		val morning = sunrise.copy(celestialProgress = 0.75f)

		assertNotEquals(
			backdropSignature(sunrise, backgroundPhotoAvailable = false),
			backdropSignature(morning, backgroundPhotoAvailable = false)
		)
	}

	@Test
	fun `fully overcast dry dawn retains progress for the partially visible twilight glow`() {
		val sunrise = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DAWN,
			backdropScene = BackdropScene.NONE,
			cloudiness = 0.85f,
			fogDensity = 0f,
			precipitation = null,
			celestialProgress = 0.5f
		)

		val morning = sunrise.copy(celestialProgress = 0.75f)

		assertNotEquals(backdropSignature(sunrise), backdropSignature(morning))
	}

	@Test
	fun `dawn progress past daylight completion reuses the cached backdrop`() {
		val base = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DAWN,
			backdropScene = BackdropScene.NONE,
			celestialProgress = 0.75f
		)

		val completed = base.copy(celestialProgress = 0.85f)
		val lateMorning = base.copy(celestialProgress = 0.92f)
		val end = base.copy(celestialProgress = 1f)

		assertNotEquals(backdropSignature(base), backdropSignature(completed))
		assertEquals(backdropSignature(completed), backdropSignature(lateMorning))
		assertEquals(backdropSignature(completed), backdropSignature(end))
	}

	@Test
	fun `sun horizontal position does not invalidate completed dawn backdrop`() {
		val activeDawn = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DAWN,
			backdropScene = BackdropScene.NONE,
			celestialProgress = 0.75f,
			sunHorizontalPosition = 0.25f
		)

		assertNotEquals(backdropSignature(activeDawn), backdropSignature(activeDawn.copy(sunHorizontalPosition = 0.90f)))

		val completedDawn = activeDawn.copy(celestialProgress = 0.85f)
		assertEquals(backdropSignature(completedDawn), backdropSignature(completedDawn.copy(sunHorizontalPosition = 0.90f)))
		assertEquals(backdropSignature(completedDawn), backdropSignature(completedDawn.copy(sunVerticalOffset = 0.1f)))
	}

	@Test
	fun `arc position replaces the fixed anchor only for an active twilight glow`() {
		val dusk = fullyPopulatedParams().copy(dayPhase = DayPhase.DUSK, backdropScene = BackdropScene.NONE)
		val arc = dusk.copy(celestialPath = CelestialPath.ARC)
		assertNotEquals(backdropSignature(dusk), backdropSignature(arc))
		assertEquals(backdropSignature(arc), backdropSignature(arc.copy(sunHorizontalPosition = 0.11f)))
		assertNotEquals(backdropSignature(arc), backdropSignature(arc.copy(sunVerticalOffset = -0.1f)))

		val top = arc.copy(celestialPath = CelestialPath.TOP_EDGE_ARC)
		assertNotEquals(backdropSignature(arc), backdropSignature(top))
		assertEquals(backdropSignature(top), backdropSignature(top.copy(sunVerticalOffset = -0.1f)))
		assertNotEquals(backdropSignature(top), backdropSignature(top.copy(sunSizeScale = 0.5f)))

		val day = dusk.copy(dayPhase = DayPhase.DAY)
		assertEquals(backdropSignature(day), backdropSignature(day.copy(celestialPath = CelestialPath.ARC)))
	}

	@Test
	fun `sun horizontal position invalidates a procedural twilight backdrop`() {
		val early = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DUSK,
			backdropScene = BackdropScene.NONE,
			sunHorizontalPosition = 0.25f
		)

		val later = early.copy(sunHorizontalPosition = 0.72f)

		assertNotEquals(backdropSignature(early), backdropSignature(later))
	}

	@Test
	fun `sun horizontal position stays foreground-only when a photo actually resolves`() {
		val early = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DUSK,
			backdropScene = BackdropScene.PHOTO,
			sunHorizontalPosition = 0.25f
		)

		val later = early.copy(sunHorizontalPosition = 0.72f)

		assertEquals(
			backdropSignature(early, backgroundPhotoAvailable = true),
			backdropSignature(later, backgroundPhotoAvailable = true)
		)
	}

	@Test
	fun `sun horizontal position does not invalidate night backdrop`() {
		val p1 = fullyPopulatedParams().copy(dayPhase = DayPhase.NIGHT, sunHorizontalPosition = 0.25f)
		val p2 = p1.copy(sunHorizontalPosition = 0.90f)

		assertEquals(backdropSignature(p1), backdropSignature(p2))
	}

	@Test
	fun `sun horizontal position does not invalidate daytime backdrop`() {
		val p1 = fullyPopulatedParams().copy(dayPhase = DayPhase.DAY, sunHorizontalPosition = 0.25f)
		val p2 = p1.copy(sunHorizontalPosition = 0.90f)

		assertEquals(backdropSignature(p1), backdropSignature(p2))
	}

	@Test
	fun `fully overcast dry dusk retains progress for the partially visible twilight glow`() {
		val early = fullyPopulatedParams().copy(
			dayPhase = DayPhase.DUSK,
			backdropScene = BackdropScene.NONE,
			cloudiness = 0.85f,
			fogDensity = 0f,
			precipitation = null,
			celestialProgress = 0.1f
		)

		val sunset = early.copy(celestialProgress = 0.5f)

		assertNotEquals(backdropSignature(early), backdropSignature(sunset))
	}

	@Test
	fun `camera optics require enabled lens flare and unobstructed daylight`() {
		val clearDay = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0.2f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0.2f
		)

		val partlyCloudyDusk = clearDay.copy(dayPhase = DayPhase.DUSK, cloudiness = 0.55f)
		val overcastDay = clearDay.copy(cloudiness = 0.76f)
		val foggyDay = clearDay.copy(fogDensity = 1f)
		val rainyDay = clearDay.copy(
			precipitation = Precipitation(
				PrecipitationKind.RAIN,
				SEVERITY_STEADY,
				observed = 0.6f
			)
		)

		val night = clearDay.copy(dayPhase = DayPhase.NIGHT)

		for (cloudiness in listOf(0.55f, 0.56f, 0.70f, 0.75f)) {
			val params = clearDay.copy(cloudiness = cloudiness)
			assertTrue("Dry blue gaps at $cloudiness must retain a direct sun", showsDirectSun(params))
			assertTrue("Dry blue gaps at $cloudiness must retain lens flare", showsLensFlare(params))
		}

		assertTrue(showsLensFlare(clearDay))
		assertTrue(showsLensFlare(partlyCloudyDusk))
		assertTrue("More drawn clouds must not hide the direct sun from a dry partly cloudy sky", showsDirectSun(clearDay.copy(cloudiness = 0.7f, cloudCountScale = 2f)))
		assertTrue("Blue gaps must retain their lens flare when Cloud Count is raised", showsLensFlare(clearDay.copy(cloudiness = 0.7f, cloudCountScale = 2f)))
		assertFalse("Reducing Cloud Count must not turn observed overcast into direct sunlight", showsDirectSun(overcastDay.copy(cloudCountScale = 0.5f)))
		for ((reason, params) in mapOf(
			"overcast" to overcastDay,
			"fog" to foggyDay,
			"rain" to rainyDay,
			"night" to night,
			"thunder" to clearDay.copy(thunder = true),
			"hidden sun" to clearDay.copy(sunVisible = false)
		)) {
			assertFalse("$reason must suppress direct sunlight", showsDirectSun(params))
			assertFalse("$reason must suppress lens flare", showsLensFlare(params))
		}

		assertTrue("Disabling lens flare must not hide the Sun", showsDirectSun(clearDay.copy(lensFlareEnabled = false)))
		assertFalse(showsLensFlare(clearDay.copy(lensFlareEnabled = false)))
	}

	@Test
	fun `overlay label changes do not invalidate the backdrop signature`() {
		val params = fullyPopulatedParams()
		val relabeled = params.copy(overlayLabels = null)

		assertNotEquals(params, relabeled)
		assertEquals(backdropSignature(params), backdropSignature(relabeled))
	}

	@Test
	fun `readability overlay changes do not invalidate the backdrop signature`() {
		val base = fullyPopulatedParams()
		val shaded = base.copy(
			wallpaperDimmingStrength = 0.4f,
			statusBarShadeStrength = 0.5f
		)

		assertNotEquals(base, shaded)
		assertEquals(backdropSignature(base), backdropSignature(shaded))
	}

	@Test
	fun `params differing only in the moon and the daytime celestial arc share one signature`() {
		val params = fullyPopulatedParams().copy(dayPhase = DayPhase.DAY)

		// A daytime celestial tick moves the foreground only; unlike twilight, the painted sky does not follow progress.
		val ticked = params.copy(moonPhase = 0.93f, celestialProgress = 0.78f)

		assertNotEquals(params, ticked)
		assertEquals(backdropSignature(params), backdropSignature(ticked))
	}

	@Test
	fun `every other field still separates two signatures`() {
		val params = fullyPopulatedParams()

		// Deliberately the whole rest of the type, not just what renderBackdrop reads today: a field added later invalidates the backdrop until someone lists it as foreground-only.
		val changed = listOf(
			"dayPhase" to params.copy(dayPhase = DayPhase.NIGHT),
			"cloudiness" to params.copy(cloudiness = 0.95f),
			"fogDensity" to params.copy(fogDensity = 0.95f),
			"precipitation" to params.copy(precipitation = null),
			"thunder" to params.copy(thunder = false),
			"cloudScale" to params.copy(cloudScale = 2f),
			"skyBrightnessScale" to params.copy(skyBrightnessScale = 1.4f),
			"nightBrightnessScale" to params.copy(nightBrightnessScale = 0.2f),
			"skySaturationScale" to params.copy(skySaturationScale = 0.7f),
			"skyColorPreset" to params.copy(skyColorPreset = SkyColorPreset.WARM),
			"backdropScene" to params.copy(backdropScene = BackdropScene.NONE),
			"photoRevision" to params.copy(photoRevision = params.photoRevision + 1)
		)

		for ((field, mutated) in changed) {
			assertNotEquals("a changed $field must invalidate the backdrop", backdropSignature(params), backdropSignature(mutated))
		}
	}

	@Test
	fun `backdropSignature preserves normalized customSkyGradient when preset is CUSTOM`() {
		val custom = CustomSkyGradient(
			startColor = 0xFF123456.toInt(),
			endColor = 0xFF654321.toInt(),
			startPosition = -0.5f,
			endPosition = 1.5f,
			direction = SkyGradientDirection.HORIZONTAL
		)

		val params = fullyPopulatedParams().copy(
			skyColorPreset = SkyColorPreset.CUSTOM,
			customSkyGradient = custom
		)

		val signature = backdropSignature(params)

		assertEquals(custom.normalized(), signature.customSkyGradient)
	}

	@Test
	fun `backdropSignature resets customSkyGradient to default when preset is not CUSTOM`() {
		val custom = CustomSkyGradient(
			startColor = 0xFF123456.toInt(),
			endColor = 0xFF654321.toInt()
		)

		val params = fullyPopulatedParams().copy(
			skyColorPreset = SkyColorPreset.NATURAL,
			customSkyGradient = custom
		)

		val signature = backdropSignature(params)

		assertEquals(CustomSkyGradient(), signature.customSkyGradient)
	}

	@Test
	fun `backdropSignature invalidates cache when customSkyGradient changes under CUSTOM preset`() {
		val custom1 = CustomSkyGradient(
			startColor = 0xFF111111.toInt(),
			endColor = 0xFF222222.toInt()
		)

		val custom2 = CustomSkyGradient(
			startColor = 0xFF333333.toInt(),
			endColor = 0xFF444444.toInt()
		)

		val base = fullyPopulatedParams().copy(skyColorPreset = SkyColorPreset.CUSTOM)
		val sig1 = backdropSignature(base.copy(customSkyGradient = custom1))
		val sig2 = backdropSignature(base.copy(customSkyGradient = custom2))

		assertNotEquals(sig1, sig2)
	}

	@Test
	fun `backdropSignature ignores customSkyGradient changes under built in presets`() {
		val custom1 = CustomSkyGradient(
			startColor = 0xFF111111.toInt(),
			endColor = 0xFF222222.toInt()
		)

		val custom2 = CustomSkyGradient(
			startColor = 0xFF333333.toInt(),
			endColor = 0xFF444444.toInt()
		)

		val base = fullyPopulatedParams().copy(skyColorPreset = SkyColorPreset.NATURAL)
		val sig1 = backdropSignature(base.copy(customSkyGradient = custom1))
		val sig2 = backdropSignature(base.copy(customSkyGradient = custom2))

		assertEquals(sig1, sig2)
	}

	@Test
	fun `sceneParamsFor propagates normalized customSkyGradient`() {
		val snapshot = snapshot(weatherCode = 0, precipitationMillimeters = 0.0, windSpeedKilometersPerHour = 5.0, cloudCoverPercent = 10)
		val custom = CustomSkyGradient(
			startColor = 0xFF112233.toInt(),
			middleColor = 0xFF445566.toInt(),
			endColor = 0xFF778899.toInt(),
			threeColors = true,
			startPosition = -0.2f,
			middlePosition = 0.5f,
			endPosition = 1.4f
		)

		val params = sceneParamsFor(
			snapshot = snapshot,
			nowEpochSeconds = NOW,
			skyColorPreset = SkyColorPreset.CUSTOM,
			customSkyGradient = custom
		)

		assertEquals(custom.normalized(), params.customSkyGradient)
	}

	/** A scene with every field at a distinctive value, so a signature that dropped one would show up as an equality that should not hold. */
	private fun fullyPopulatedParams() = SceneParams(
		dayPhase = DayPhase.DUSK,
		cloudiness = 0.4f,
		fogDensity = 0.2f,
		precipitation = Precipitation(kind = PrecipitationKind.RAIN, severity = SEVERITY_STEADY, observed = 0.45f),
		thunder = true,
		windFactor = 0.3f,
		precipitationScale = 1.5f,
		windScale = 0.5f,
		cloudScale = 0.7f,
		cloudCountScale = 1.6f,
		cloudContrastScale = 1.3f,
		skyBrightnessScale = 0.8f,
		nightBrightnessScale = 0.6f,
		skySaturationScale = 1.2f,
		skyColorPreset = SkyColorPreset.PASTEL,
		moonPhase = 0.17f,
		celestialProgress = 0.62f,
		backdropScene = BackdropScene.PHOTO,
		photoRevision = 7,
		overlayLabels = OverlayLabels(weather = "Rain · 10°", location = "Seoul"),
		rainbowSizeScale = 1.35f
	)

	private fun snapshot(
		weatherCode: Int,
		precipitationMillimeters: Double,
		windSpeedKilometersPerHour: Double,
		cloudCoverPercent: Int,
		cloudLayers: CloudLayers? = null
	) = WeatherSnapshot(
		observation = WeatherObservation(
			condition = conditionForWmoCode(weatherCode),
			isDay = false,
			temperatureCelsius = -2.0,
			precipitationMillimeters = precipitationMillimeters,
			windSpeedKilometersPerHour = windSpeedKilometersPerHour,
			cloudCover = CloudCover(cloudCoverPercent, cloudLayers)
		),
		observedAtEpochSeconds = NOW,
		sunriseEpochSeconds = 1_000_000L,
		sunsetEpochSeconds = 1_050_000L
	)

	companion object {
		private const val NOW = 1_025_000L
	}
}
