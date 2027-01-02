package xyz.attacktive.weatherd.domain.render

import java.util.IdentityHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.ComposeShader
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import xyz.attacktive.weatherd.BuildConfig
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.DEFAULT_LABEL_VERTICAL_POSITION
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.HolidayCelebration
import xyz.attacktive.weatherd.domain.model.LABEL_VERTICAL_POSITION_RANGE
import xyz.attacktive.weatherd.domain.model.NIGHT_BRIGHTNESS_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.SCENERY_VERTICAL_OFFSET_RANGE
import xyz.attacktive.weatherd.domain.model.SKY_BRIGHTNESS_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SUN_SIZE_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SkyGradientDirection
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.drawsScenery
import xyz.attacktive.weatherd.domain.model.normalizeCloudSizeScale
import xyz.attacktive.weatherd.domain.model.normalizeMoonOpacity
import xyz.attacktive.weatherd.domain.render.SceneRenderer.Companion.DOT_CORE_STOP
import xyz.attacktive.weatherd.domain.weather.SEVERITY_DRIZZLE
import xyz.attacktive.weatherd.domain.weather.SEVERITY_STEADY
import xyz.attacktive.weatherd.domain.weather.SEVERITY_STORM

/**
 * Draws a weather scene onto a Canvas using procedural scenery and generated cloud textures.
 * Split into a static [renderBackdrop] (sky, overcast ceiling, fog base, haze, vignette — cache it) and an animated [renderForeground] (twinkling stars, a glowing sun/moon, the horizon scenery, drifting clouds/overcast/mist, precipitation, lightning) advanced by `timeSeconds`.
 * Cloud sheets are decoded once and sampled through repeating bitmap shaders; fog uses cached scrolling veil tiles, so neither regenerates textures per frame.
 */
class SceneRenderer private constructor(
	resources: Resources,
	private val epochDay: Long?,
	private val stormCloudPrototype: StormCloudPrototype
) {
	constructor(resources: Resources, epochDay: Long? = null) : this(resources, epochDay, StormCloudPrototype(resources))

	internal constructor(resources: Resources, stormCloudPrototype: StormCloudPrototype, epochDay: Long? = null) : this(resources, epochDay, stormCloudPrototype)

	var lensFlareOffsetX: Float = 0f
	var lensFlareOffsetY: Float = 0f

	private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
	private val blitPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val blitDest = RectF()
	private val lightningBolt by lazy(LazyThreadSafetyMode.NONE) { LightningBoltLayer() }
	private val cloudMountains = CloudMountainLayer(resources)
	private val treescape = TreescapeLayer(resources)
	private val mistyForest = MistyForestLayer(resources)
	private val countrysideSmoke = lazy(LazyThreadSafetyMode.NONE) { CountrysideSmokeLayer() }
	private var displayedSmokeParams: SceneParams? = null
	private var displayedSmokeAgeSeconds: Float? = null
	internal val displayedSmokeSlotStartEpochSeconds
		get() = displayedSmokeParams?.countrysideSmokeSlotStartEpochSeconds

	private val rainCloudClip = RainCloudClip()
	private val loneTree = LoneTreeLayer(resources, countrysideSmoke, rainCloudClip)
	private val village = VillageLayer(resources, rainCloudClip)
	private val lake = LakeLayer(resources)
	private val rollingHills = RollingHillsLayer(resources, countrysideSmoke)
	private val alpineSummit = AlpineSummitLayer(resources)
	private val lakeSky by lazy(LazyThreadSafetyMode.NONE) { LakeSkyReflection() }
	private val lakeContacts by lazy(LazyThreadSafetyMode.NONE) { LakeRainContacts() }
	private val groundContacts by lazy(LazyThreadSafetyMode.NONE) { GroundRainContacts() }
	private val foregroundTrees = ForegroundTreeLayer(resources)
	private val groundHaze = GroundHazeLayer()
	private var grass: GrassLayer? = null
	private val distantAircraft = DistantAircraftLayer()
	private val hotAirBalloons by lazy(LazyThreadSafetyMode.NONE) { HotAirBalloonLayer() }
	private val seasonalCelebration by lazy(LazyThreadSafetyMode.NONE) { SeasonalCelebrationLayer() }
	private val skyGreetingLayer by lazy(LazyThreadSafetyMode.NONE) { SkyGreetingLayer() }
	private val radiantSun = RadiantSunLayer(resources)
	private val starburstSun = StarburstSunLayer(resources)
	private val blindingGlareSun = BlindingGlareSunLayer()
	private val sunEdgeRays by lazy(LazyThreadSafetyMode.NONE) { SunEdgeRayLayer() }
	private val sunGlare by lazy(LazyThreadSafetyMode.NONE) { SunGlareLayer(resources) }
	private val sunlitMotes = SunlitMoteLayer()
	private val moonLayer = MoonLayer(resources)
	private val moonOcclusion = MoonOcclusionLayer()
	private val weatherNoticeLayer = WeatherNoticeLayer(resources)
	private var overlayDrawnTop = Float.POSITIVE_INFINITY
	private var overlayDrawnBottom = Float.NEGATIVE_INFINITY
	private var frameMoon: MoonLayer.PreparedPhase? = null
	private var moonMaskBankReadiness = 0
	private val birdPath = Path()
	private val birdFrame = BirdFlockFrame()
	private val butterflies = ButterflyLayer()
	private val fireflies = FireflyLayer()
	private val bees = BeeLayer()
	private val pollen = PollenLayer()
	private val sunCloudUpperSamples = FloatArray(SUN_SHAFT_PROFILE_SAMPLES)
	private val sunCloudLowerSamples = FloatArray(SUN_SHAFT_PROFILE_SAMPLES)
	private val sunCloudEdgeEnergy = FloatArray(SUN_SHAFT_PROFILE_SAMPLES)
	private val sunShaftResponse = SunShaftResponse(SUN_SHAFT_PROFILE_SAMPLES + 1)
	private val sunShaftIndices = FloatArray(SUN_SHAFT_PROFILE_SAMPLES) { it.toFloat() }
	private var previousSunShaftParams: SceneParams? = null
	private var previousSunShaftWidth = 0
	private var previousSunShaftHeight = 0
	private var previousSunShaftTime = Float.NaN
	private var resetSunShaftResponse = true
	private val sunRenderContext = SunRenderContext()
	private val sunShaftGeometry = SunShaftGeometry()
	private var strongestSunCloudOpacity = 0f
	private var sunOpticalTransmission = 1f

	private class SunRenderContext {
		var span = 0f
		var width = 0f
		var height = 0f
		var centerX = 0f
		var centerY = 0f
		lateinit var params: SceneParams
		var pulse = 0f
		var timeSeconds = 0f
		var visibility = 1f
	}

	private class SunShaftGeometry {
		var originX = 0f
		var originY = 0f
		var rotationDegrees = 0f
		var innerReach = 0f
		var outerReach = 0f
		var outerHalfWidth = 0f
		var tint = Color.WHITE
	}

	private var sceneryLayerPaths: List<SceneryLayerPath> = emptyList()
	private val sceneryAccentPath = Path()
	private var sceneryKey: String? = null
	private var sceneryFarCrestY = 0f
	private var sceneryNearCrestY = 0f
	private var sceneryReflectionY = -1f
	private var sceneryWindowXy = FloatArray(0)
	private var sceneryHasWindows = false
	private var sceneryGulls: List<SceneryFauna> = emptyList()
	private var sceneryMarine: List<SceneryFauna> = emptyList()
	private var sceneryBeaconXy = FloatArray(0)
	private var sceneryParasolXy = FloatArray(0)
	private var sceneryGlyphPaths: List<SceneryLayerPath> = emptyList()
	private var sceneryWindmill: SceneryWindmill? = null
	private val tiles = HashMap<String, Bitmap>()
	private val sunSpriteCoverage = IdentityHashMap<Bitmap, SunSpriteCoverage>()
	private val farOvercastBankDelegate = lazy { CloudLayer(resources, R.drawable.cloud_overcast_veil) }
	private val supportOvercastBankDelegate = lazy { CloudLayer(resources, R.drawable.cloud_overcast_support) }
	private val heroOvercastBankDelegate = lazy { CloudLayer(resources, R.drawable.cloud_overcast_hero) }
	private val rearCumulusBankDelegate = lazy { CloudLayer(resources, R.drawable.cloud_cumulus_rear_bank) }
	private val farOvercastBank by farOvercastBankDelegate
	private val supportOvercastBank by supportOvercastBankDelegate
	private val heroOvercastBank by heroOvercastBankDelegate
	private val rearCumulusBank by rearCumulusBankDelegate
	private val farCumulusDeck by lazy(LazyThreadSafetyMode.NONE) { CloudLayer(resources, R.drawable.cloud_cumulus_far, epochDay) }
	private val cirrusLayerDelegates = listOf(
		lazy { CloudLayer(resources, R.drawable.cloud_cirrus_sparse) },
		lazy { CloudLayer(resources, R.drawable.cloud_cirrus_scattered) },
		lazy { CloudLayer(resources, R.drawable.cloud_cirrus_broken) }
	)
	private val cloudDrawGeometry = CloudDrawGeometry()
	private val rearCloudGeometry = CloudDrawGeometry()

	private var cloudGrade = CloudColorGrade.IDENTITY
	private var previousGradePhase: DayPhase? = null
	private var previousGradeProgress: Float = -1f
	private var cachedPaletteParams: SceneParams? = null
	private var cachedSkyGradient: SkyGradient? = null

	/*
	 * The clear-sky placement profiles, ordered from fewest masses to most.
	 * Each lazy layer owns a seeded daily layout while CloudLayer shares the decoded source sprites across all profiles.
	 */
	private val cumulusSteps = listOf(
		lazy(LazyThreadSafetyMode.NONE) { CloudLayer(resources, R.drawable.cloud_cumulus_sparse, epochDay) },
		lazy(LazyThreadSafetyMode.NONE) { CloudLayer(resources, R.drawable.cloud_cumulus_scattered, epochDay) },
		lazy(LazyThreadSafetyMode.NONE) { CloudLayer.partlyCumulus(resources, epochDay) }
	)

	private val rainbow by lazy(LazyThreadSafetyMode.NONE) { RainbowLayer() }
	private var tilesKey: String? = null
	private var rainPoints = FloatArray(0)
	private val rainMetrics = RainLayerMetrics()
	private val spritePaint = Paint(Paint.FILTER_BITMAP_FLAG)
	private val spriteDest = RectF()

	/**
	 * The photo backdrop is blitted through its own paint rather than the shared [paint] or [blitPaint].
	 * It needs the bilinear filtering [paint] does not carry, and it must not inherit the opacity [blitPaint] is left holding after a soft-tile blit.
	 */
	private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val photoDest = RectF()

	/** Additive-ish compositing for anything that is light rather than surface: the sun's bloom, its streak, and its lens ghosts. */
	private val glowPaint = Paint(Paint.FILTER_BITMAP_FLAG)
		.apply {
			xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
		}

	private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
		.apply {
			textAlign = Paint.Align.CENTER
			letterSpacing = 0.03f
		}

	private val overlayTextBounds = Rect()
	private var overlayMeasuredLabels: OverlayLabels? = null
	private var overlayMeasuredHeight = -1f
	private var overlayTextTop = Float.POSITIVE_INFINITY
	private var overlayTextBottomOffset = 0f
	private var overlayDefaultWeatherBaseline = 0f
	private var overlayDefaultLocationBaseline = 0f

	// Per-frame lightning state, recomputed by [updateLightning] before anything that reacts to a flash draws.
	private var flashWash = 0f
	private var flashBolt = 0f
	private var flashSheet = false
	private var flashSlot = 0

	/*
	 * Soft-dot sprites for snowflakes and sleet pellets: the softness is rasterized once here, and every frame just blits them as filtered quads.
	 * A hard 1–3px disc shimmers against the pixel grid while it falls; a blurry sprite scaled bilinearly stays smooth at any size.
	 * Their colors are scene-independent, so they live outside [tiles] and survive scene changes.
	 */
	private val farFlakeSprite = softDotSprite(Color.rgb(235, 240, 248), 140)
	private val nearFlakeSprite = softDotSprite(Color.rgb(252, 253, 255), 235)
	private val closeFlakeSprite = closeFlakeSprite()
	private val closeRainSprite = closeRainSprite()
	private val powderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
	private val pelletSprite = softDotSprite(Color.rgb(236, 244, 252), 230)

	/**
	 * The decoded photo to draw as the sky while [SceneParams.backdropScene] is [BackdropScene.PHOTO].
	 * The owner sets this for the duration of one [renderBackdrop] call and releases it afterward; the renderer only borrows the bitmap and never recycles it.
	 * Null — or a bitmap the owner has already recycled — is not an error: the procedural sky draws instead.
	 * The assignment, the [renderBackdrop] call, the clear and the recycle must all happen on the thread that rasterizes: this field is deliberately unsynchronized, and the sky pass reads it, checks it for recycling and then dereferences it through the blit.
	 */
	var backgroundPhoto: Bitmap? = null

	fun render(
		canvas: Canvas,
		width: Int,
		height: Int,
		params: SceneParams,
		timeSeconds: Float,
		celebrationEpochMillis: Long = System.currentTimeMillis()
	) {
		renderBackdrop(canvas, width, height, params)
		renderForeground(canvas, width, height, params, timeSeconds, celebrationEpochMillis = celebrationEpochMillis)
	}

	/**
	 * Decodes dedicated overcast and cirrus sources before the render loop needs them.
	 * Call this from a background dispatcher; cloud drawing deliberately refuses to initialize lazy textures on a frame.
	 */
	fun prewarmCloudTextures() {
		farOvercastBankDelegate.value
		supportOvercastBankDelegate.value
		heroOvercastBankDelegate.value
		rearCumulusBankDelegate.value
		cirrusLayerDelegates.forEach { it.value }

		stormCloudPrototype.prewarm()
	}

	fun isSceneryTextureReady(scene: BackdropScene, season: TreeSeason = TreeSeason.SPRING, woodenSwingEnabled: Boolean = false, wetPathNeeded: Boolean = false) = when (scene) {
		BackdropScene.CLOUD_MOUNTAINS -> cloudMountains.textureReady
		BackdropScene.TREESCAPE -> treescape.isTextureReady(season)
		BackdropScene.MISTY_FOREST -> mistyForest.isTextureReady(season)
		BackdropScene.LONE_TREE -> loneTree.isTextureReady(season, woodenSwingEnabled, wetPathNeeded)
		BackdropScene.VILLAGE -> village.isTextureReady(season, wetPathNeeded)
		BackdropScene.LAKE -> lake.isTextureReady()
		BackdropScene.ROLLING_HILLS -> rollingHills.textureReady
		BackdropScene.ALPINE_SUMMIT -> alpineSummit.textureReady
		else -> true
	}

	/** Prepares only the selected scenery and resolved season outside the rendering callback. */
	fun prewarmSceneryTexture(scene: BackdropScene, season: TreeSeason = TreeSeason.SPRING, woodenSwingEnabled: Boolean = false, wetPathNeeded: Boolean = false) {
		when (scene) {
			BackdropScene.CLOUD_MOUNTAINS -> cloudMountains.prewarm()
			BackdropScene.TREESCAPE -> treescape.prewarm(season)
			BackdropScene.MISTY_FOREST -> mistyForest.prewarm(season)
			BackdropScene.LONE_TREE -> loneTree.prewarm(season, woodenSwingEnabled, wetPathNeeded)
			BackdropScene.VILLAGE -> village.prewarm(season, wetPathNeeded)
			BackdropScene.LAKE -> lake.prewarm()
			BackdropScene.ROLLING_HILLS -> rollingHills.prewarm()
			BackdropScene.ALPINE_SUMMIT -> alpineSummit.prewarm()
			else -> Unit
		}
	}

	internal fun resetSnowfall() = loneTree.resetSnowfall()

	fun isTreeTextureReady(params: SceneParams) = foregroundTrees.isTextureReady(params)

	/** Decodes only the selected tree style off the render thread after the user opts in. */
	fun prewarmTreeTextures(params: SceneParams) = foregroundTrees.prewarm(params)

	fun isMoonPhaseReady(moonPhase: Float) = moonLayer.isPhaseReady(moonPhase)

	/** Decodes the shared source and prepares this phase outside the rendering callback. */
	fun prewarmMoonPhase(moonPhase: Float) = moonLayer.prewarm(moonPhase)

	fun isSunTextureReady(style: SunStyle, color: SunColorPreset, dayPhase: DayPhase = DayPhase.DAY) = when (style) {
		SunStyle.CLASSIC, SunStyle.EDGE_RAYS, SunStyle.SOFT_GLOW -> true
		SunStyle.RADIANT -> radiantSun.textureReady
		SunStyle.STARBURST -> starburstSun.isTextureReady(color == SunColorPreset.SOFT_YELLOW)
		SunStyle.BLINDING_GLARE -> blindingGlareSun.isTextureReady(dayPhase, color)
	}

	/** Records the active sun selection so an in-flight off-thread prewarm cannot overwrite a newer cache hit. */
	fun selectSunTexture(style: SunStyle, color: SunColorPreset = SunColorPreset.NATURAL, dayPhase: DayPhase = DayPhase.DAY, active: Boolean = true): Long? {
		if (style == SunStyle.BLINDING_GLARE && active) {
			return blindingGlareSun.select(dayPhase, color)
		}

		blindingGlareSun.clearSelection()

		return null
	}

	/** Prepares only the selected sun artwork off the render thread after the user opts in. */
	fun prewarmSunTexture(style: SunStyle, color: SunColorPreset = SunColorPreset.NATURAL, dayPhase: DayPhase = DayPhase.DAY, selectionToken: Long? = null) {
		when (style) {
			SunStyle.CLASSIC, SunStyle.EDGE_RAYS, SunStyle.SOFT_GLOW -> Unit
			SunStyle.RADIANT -> radiantSun.prewarm()
			SunStyle.STARBURST -> starburstSun.prewarm(color == SunColorPreset.SOFT_YELLOW)
			SunStyle.BLINDING_GLARE -> blindingGlareSun.prewarm(dayPhase, color, selectionToken)
		}
	}

	/**
	 * The static layers (sky, overcast ceiling, fog base, haze, vignette).
	 * Cache these — they don't animate frame-to-frame.
	 */
	fun renderBackdrop(canvas: Canvas, width: Int, height: Int, params: SceneParams) {
		// Foreground drawing reuses this paint with translucent colors, so a phase-triggered backdrop rebuild must not inherit that alpha.
		paint.alpha = 255

		val w = width.toFloat()
		val h = height.toFloat()
		val fogDensity = effectiveFogDensity(params)

		drawSky(canvas, w, h, params)

		val ceilingStrength = backdropCeilingStrength(params)
		if (ceilingStrength > 0f) {
			drawOvercastCeiling(canvas, w, h, params, ceilingStrength)
		}

		if (fogDensity > 0f) {
			drawFogBase(canvas, w, h, params, fogDensity)
		}

		if (showsHaze(params)) {
			drawHaze(canvas, w, h, params)
		}

		drawVignette(canvas, w, h)
		drawDawnHorizonHaze(canvas, w, h, params)
		drawNightBackdropDimming(canvas, w, h, params)
	}

	/** The animated layers (stars, sun/moon glow, horizon scenery, drifting clouds/overcast/mist, precipitation, lightning). */
	fun renderForeground(
		canvas: Canvas,
		width: Int,
		height: Int,
		params: SceneParams,
		timeSeconds: Float,
		includeOverlayLabels: Boolean = true,
		celebrationEpochMillis: Long = System.currentTimeMillis(),
		allowNewSmokePlumes: Boolean = true,
		viewportWidth: Int = width,
		viewportLeft: Float = 0f,
		animationTimeNanos: Long = (timeSeconds * 1e9).toLong(),
		skyGreetingElapsedMillis: Long = -1L
	) {
		rainCloudClip.boundary.reset(width.toFloat(), height.toFloat())
		prepareSunShaftFrame(width, height, params, timeSeconds)

		if (params.dayPhase != previousGradePhase || params.celestialProgress != previousGradeProgress) {
			cloudGrade = cloudColorGradeFor(params.dayPhase, params.celestialProgress)
			previousGradePhase = params.dayPhase
			previousGradeProgress = params.celestialProgress
		}

		val w = width.toFloat()
		val h = height.toFloat()
		val fogDensity = effectiveFogDensity(params)
		val observedCover = observedOpaqueCloudiness(params)
		val renderedCover = effectiveOpaqueCloudiness(params)
		val celestialCenterX = w * celestialXFraction(params)
		val celestialHeight = celestialYFraction(params, w, h)
		val celestialCenterY = h * celestialHeight
		val precipKey = params.precipitation?.let { "${it.kind}-${(it.severity * 100f).toInt()}" } ?: "dry"

		// Wind and cloud rendering are foreground concerns: they do not change cached tile pixels, so a refresh must not discard them.
		val key = "${width}x$height-${params.dayPhase}-$precipKey-f${(params.fogDensity * 100f).toInt()}-t${params.thunder}-sun${params.sunColorPreset}"
		if (key != tilesKey) {
			tiles.clear()
			sunSpriteCoverage.clear()
			tilesKey = key
		}

		prepareMoonOcclusion(w, h, celestialCenterX, celestialCenterY, params, timeSeconds)

		val starStrength = when (params.dayPhase) {
			DayPhase.DAWN -> 1f - dawnSunriseStrength(params.celestialProgress)
			DayPhase.DAY -> 0f
			DayPhase.DUSK -> duskNightStrength(params.celestialProgress)
			DayPhase.NIGHT -> 1f
		}

		if (starStrength > 0f && showsNightSky(params)) {
			drawStars(canvas, w, h, timeSeconds, starStrength)
			if (params.dayPhase == DayPhase.NIGHT) {
				drawShootingStar(canvas, w, h, timeSeconds)
			}
		}

		if (showsCelestialBody(params)) {
			if (params.dayPhase != DayPhase.NIGHT && params.sunStyle == SunStyle.EDGE_RAYS) {
				drawSunEdgeRays(canvas, viewportWidth.toFloat(), h, viewportLeft, params, timeSeconds)
			} else {
				drawCelestialBody(canvas, w, h, celestialCenterX, celestialCenterY, params, timeSeconds)
			}
		}

		// Balloons and aircraft cross in front of the sun but behind clouds.
		if (showsHotAirBalloons(params)) {
			hotAirBalloons.draw(canvas, w, h, timeSeconds)
		}

		distantAircraft.draw(canvas, w, h, params, timeSeconds)
		if (params.dayPhase == DayPhase.NIGHT && params.holidayCelebration != HolidayCelebration.NONE) {
			seasonalCelebration.draw(canvas, w, h, params, celebrationEpochMillis)
		}

		drawCirrus(canvas, w, h, params, timeSeconds)

		if (showsBirds(params)) {
			drawBirds(canvas, w, h, timeSeconds, params, celestialHeight)
		}

		drawLowCloudDecks(canvas, w, h, params, timeSeconds, observedCover, renderedCover)

		if (showsOvercastSunTransmission(params)) {
			drawOvercastSunTransmission(canvas, w, h, celestialCenterX, celestialCenterY, params, timeSeconds)
		}

		drawSkyGreeting(canvas, viewportLeft, viewportWidth, width, height, params, skyGreetingElapsedMillis)

		val lift = h * params.sceneryVerticalOffset
		val scenerySave = canvas.save()
		canvas.translate(0f, -lift)
		// The scenery draws after the celestial body and clouds (they belong to the sky behind it) but before fog, rain, and lightning (weather happens in front of the horizon).
		if (params.backdropScene.drawsScenery) {
			drawScenery(canvas, w, h, params, timeSeconds)
		}

		cloudMountains.draw(canvas, w, h, params, timeSeconds)
		treescape.draw(canvas, w, h, params)
		mistyForest.draw(canvas, w, h, params, timeSeconds)
		val smokeAge = smokeAgeForFrame(params, celebrationEpochMillis, allowNewSmokePlumes)
		val lightX = params.shadowSourceX(viewportWidth.toFloat(), viewportLeft, celestialCenterX)
		loneTree.draw(canvas, w, h, params, smokeAge, animationTimeNanos, sunOpticalTransmission, lightX)
		village.draw(canvas, w, h, params, timeSeconds, animationTimeNanos / 1e9)
		rollingHills.draw(canvas, w, h, params, smokeAge)
		alpineSummit.draw(canvas, w, h, params, timeSeconds)
		canvas.restoreToCount(scenerySave)
		val lakeVisible = params.backdropScene == BackdropScene.LAKE && lake.isTextureReady()
		if (lakeVisible) {
			val sky = lakeSky.sample(
				width = width,
				height = height,
				params = params,
				timeSeconds = timeSeconds,
				cloudReadiness = lakeCloudReadinessMask(),
				hasAnimatedClouds = hasReflectedClouds(params, observedCover, renderedCover),
				drawBackdrop = { sample ->
					renderBackdrop(sample, width, height, params)
				},
				drawClouds = { sample ->
					drawCirrus(sample, w, h, params, timeSeconds)
					drawLowCloudDecks(sample, w, h, params, timeSeconds, observedCover, renderedCover, collectRainBoundary = false)
				}
			)

			lake.draw(canvas, w, h, params, timeSeconds, sky)
		}

		drawRainContacts(canvas, w, h, params, timeSeconds, lakeVisible)
		drawForegroundVegetation(canvas, w, h, params, timeSeconds)

		fireflies.draw(canvas, w, h, params, timeSeconds, loneTree.flowerTargets)
		pollen.draw(canvas, w, h, celestialCenterX, celestialCenterY, params, timeSeconds)

		drawPollinators(canvas, w, h, params, timeSeconds)

		if (fogDensity > 0f) {
			drawFogDrift(canvas, w, h, params, fogDensity, timeSeconds)
		}

		if (params.thunder) {
			updateLightning(timeSeconds)
		} else {
			flashWash = 0f
			flashBolt = 0f
		}

		if (params.precipitation != null) {
			drawPrecipitation(canvas, w, h, params, params.precipitation, timeSeconds, flashWash)
		}

		if (params.thunder) {
			drawLightning(canvas, w, h)
		}

		if (includeOverlayLabels) {
			renderOverlayLabels(canvas, width, height, params)
		}
	}

	internal fun canFitSkyGreeting(viewportWidth: Int, height: Int, params: SceneParams, sceneWidth: Int = viewportWidth): Boolean {
		measureOverlayLabels(height.toFloat(), params)
		val noticeHeight = weatherNoticeLayer.measureBoxHeight(viewportWidth, height, params.weatherNotice)
		val noticeLabelMargin = weatherNoticeLayer.measureLabelMargin(viewportWidth, height, params.weatherNotice)
		skyGreetingLayer.setNoticeClearance(noticeHeight, noticeLabelMargin)

		return skyGreetingLayer.layout(viewportWidth.toFloat(), height.toFloat(), params, overlayDrawnTop, overlayDrawnBottom, sceneWidth.toFloat())
	}

	private fun drawSkyGreeting(canvas: Canvas, viewportLeft: Float, viewportWidth: Int, sceneWidth: Int, height: Int, params: SceneParams, elapsedMillis: Long) {
		weatherNoticeLayer.updateGreetingBounds(0f, 0f)
		val greeting = params.skyGreeting ?: return
		if (elapsedMillis < 0L || elapsedMillis >= greeting.durationMillis || !canFitSkyGreeting(viewportWidth, height, params, sceneWidth)) {
			return
		}

		val saved = canvas.save()
		canvas.translate(viewportLeft, 0f)
		skyGreetingLayer.draw(canvas, viewportWidth.toFloat(), greeting, elapsedMillis)
		canvas.restoreToCount(saved)
		weatherNoticeLayer.updateGreetingBounds(skyGreetingLayer.top, skyGreetingLayer.bottom)
	}

	private fun drawRainContacts(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float, lakeVisible: Boolean) {
		if (params.precipitation?.kind != PrecipitationKind.RAIN) {
			return
		}

		val groundVisible = when (params.backdropScene) {
			BackdropScene.LONE_TREE -> loneTree.isMeadowReady(params.treeSeason)
			BackdropScene.VILLAGE -> village.isSceneReady(params.treeSeason)
			BackdropScene.TREESCAPE -> treescape.isTextureReady(params.treeSeason)
			BackdropScene.ROLLING_HILLS -> rollingHills.textureReady
			else -> false
		}

		if (lakeVisible || groundVisible) {
			rainCloudClip.drawBelowClouds(canvas) {
				if (lakeVisible) {
					lakeContacts.draw(canvas, width, height, params, timeSeconds, BuildConfig.LAKE_CONTACT_RINGS)
				} else {
					groundContacts.draw(canvas, width, height, params, timeSeconds)
				}
			}
		}
	}

	private fun smokeAgeForFrame(params: SceneParams, foregroundEpochMillis: Long, allowNewSmokePlumes: Boolean): Float? {
		val previous = displayedSmokeParams
		val eligibleAge = countrysideSmokeAgeSeconds(params, foregroundEpochMillis)
		val age = when {
			eligibleAge == null -> null
			params.backdropScene == BackdropScene.LONE_TREE && !loneTree.isMeadowReady(params.treeSeason) -> null
			params.backdropScene == BackdropScene.ROLLING_HILLS && !rollingHills.textureReady -> null
			allowNewSmokePlumes -> eligibleAge
			previous?.backdropScene == params.backdropScene && previous.countrysideSmokeSlotStartEpochSeconds == params.countrysideSmokeSlotStartEpochSeconds -> displayedSmokeAgeSeconds
			else -> null
		}

		displayedSmokeParams = if (age != null) { params } else { null }
		displayedSmokeAgeSeconds = age

		return age
	}

	/** Draws the optional weather/location HUD independently of scene translation, so live-wallpaper parallax does not slide interface text across launcher pages. */
	fun renderOverlayLabels(canvas: Canvas, width: Int, height: Int, params: SceneParams, noticeEpochSeconds: Long = System.currentTimeMillis() / 1000L) {
		val offset = measureOverlayLabels(height.toFloat(), params)
		if (overlayDrawnTop.isFinite() && params.overlayLabels != null) {
			drawOverlayLabels(canvas, width.toFloat(), height.toFloat(), params.overlayLabels, offset)
		}

		weatherNoticeLayer.draw(canvas, width, height, params.weatherNotice, overlayDrawnTop, overlayDrawnBottom, noticeEpochSeconds * 1000L)
	}

	private fun measureOverlayLabels(height: Float, params: SceneParams): Float {
		overlayDrawnTop = Float.POSITIVE_INFINITY
		overlayDrawnBottom = Float.NEGATIVE_INFINITY
		val labels = params.overlayLabels ?: return 0f
		updateOverlayTextBounds(height, labels)
		if (!overlayTextTop.isFinite()) {
			return 0f
		}

		val position = params.labelVerticalPosition.coerceIn(LABEL_VERTICAL_POSITION_RANGE.start, LABEL_VERTICAL_POSITION_RANGE.endInclusive)
		val offset = if (position <= DEFAULT_LABEL_VERTICAL_POSITION) {
			lerp(-overlayTextTop, 0f, position / DEFAULT_LABEL_VERTICAL_POSITION)
		} else {
			lerp(0f, overlayTextBottomOffset, (position - DEFAULT_LABEL_VERTICAL_POSITION) / (1f - DEFAULT_LABEL_VERTICAL_POSITION))
		}

		overlayDrawnTop = overlayTextTop + offset
		overlayDrawnBottom = height - overlayTextBottomOffset + offset

		return offset
	}

	private fun drawOverlayLabels(canvas: Canvas, width: Float, height: Float, labels: OverlayLabels, offset: Float) {
		textPaint.setShadowLayer(height * 0.005f, 0f, height * 0.0012f, Color.argb(165, 8, 12, 20))

		labels.weather?.let {
			textPaint.textSize = height * 0.024f
			textPaint.color = Color.argb(225, 240, 245, 252)
			canvas.drawText(it, width / 2f, overlayDefaultWeatherBaseline + offset, textPaint)
		}

		labels.location?.let {
			textPaint.textSize = height * 0.0165f
			textPaint.color = Color.argb(180, 228, 236, 248)
			canvas.drawText(it, width / 2f, overlayDefaultLocationBaseline + offset, textPaint)
		}
	}

	/** Measures only on text or height changes; moving the slider and drawing steady frames reuse the same glyph bounds. */
	private fun updateOverlayTextBounds(height: Float, labels: OverlayLabels) {
		if (height == overlayMeasuredHeight && labels == overlayMeasuredLabels) {
			return
		}

		if (height != overlayMeasuredHeight) {
			overlayDefaultWeatherBaseline = height * 0.09f
			overlayDefaultLocationBaseline = height * 0.121f
		}

		var top = Float.POSITIVE_INFINITY
		var bottom = Float.NEGATIVE_INFINITY
		labels.weather?.let {
			textPaint.textSize = height * 0.024f
			textPaint.getTextBounds(it, 0, it.length, overlayTextBounds)
			if (!overlayTextBounds.isEmpty) {
				top = overlayDefaultWeatherBaseline + overlayTextBounds.top
				bottom = overlayDefaultWeatherBaseline + overlayTextBounds.bottom
			}
		}

		labels.location?.let {
			textPaint.textSize = height * 0.0165f
			textPaint.getTextBounds(it, 0, it.length, overlayTextBounds)
			if (!overlayTextBounds.isEmpty) {
				top = minOf(top, overlayDefaultLocationBaseline + overlayTextBounds.top)
				bottom = maxOf(bottom, overlayDefaultLocationBaseline + overlayTextBounds.bottom)
			}
		}

		overlayTextTop = top
		overlayTextBottomOffset = height - bottom
		overlayMeasuredHeight = height
		overlayMeasuredLabels = labels
	}

	private fun drawSky(canvas: Canvas, width: Float, height: Float, params: SceneParams) {
		val photo = backgroundPhoto
		if (params.backdropScene == BackdropScene.PHOTO && photo != null && !photo.isRecycled) {
			// The photo supplies the whole sky, so everything renderBackdrop draws after this — overcast ceiling, fog base, haze, vignette — composites onto it with no tinting pass of its own.
			photoDest.set(0f, 0f, width, height)
			canvas.drawBitmap(photo, photoSourceRect(photo.width, photo.height, width, height, params.sceneryVerticalOffset), photoDest, photoPaint)

			return
		}

		val gradient = cachedSkyGradient(params)
		val twilightWarmth = twilightWarmthStrength(params.dayPhase, params.celestialProgress)
		paint.style = Paint.Style.FILL

		if (params.skyColorPreset == SkyColorPreset.CUSTOM) {
			val daylight = customDaylightStrength(params.dayPhase, params.celestialProgress)
			if (daylight <= 0f) {
				paint.shader = createNaturalSkyShader(height, gradient, params.dayPhase, twilightWarmth)
				canvas.drawRect(0f, 0f, width, height, paint)
			} else if (daylight >= 1f) {
				paint.shader = createCustomSkyShader(width, height, gradient)
				canvas.drawRect(0f, 0f, width, height, paint)
			} else {
				val naturalGradient = naturalSkyGradientFor(params)
				paint.shader = createNaturalSkyShader(height, naturalGradient, params.dayPhase, twilightWarmth)
				canvas.drawRect(0f, 0f, width, height, paint)

				val customDayGradient = customDaylightSkyGradientFor(params)
				paint.alpha = (255f * daylight).roundToInt().coerceIn(0, 255)
				paint.shader = createCustomSkyShader(width, height, customDayGradient)
				canvas.drawRect(0f, 0f, width, height, paint)
				paint.alpha = 255
			}
		} else {
			paint.shader = createNaturalSkyShader(height, gradient, params.dayPhase, twilightWarmth)
			canvas.drawRect(0f, 0f, width, height, paint)
		}

		paint.shader = null
		val horizonTintAlpha = if (twilightWarmth > 0f && (params.skyColorPreset == SkyColorPreset.NATURAL || params.skyColorPreset == SkyColorPreset.CUSTOM)) {
			(NATURAL_HORIZON_ALPHA * twilightWarmth * (1f - overcastAmount(params)) * (1f - darkenAmount(params))).roundToInt()
		} else {
			0
		}

		if (horizonTintAlpha > 0) {
			val top = height * NATURAL_HORIZON_TOP_FRACTION
			val orange = tuneSkyColor(NATURAL_HORIZON_ORANGE, params.skyBrightnessScale, params.skySaturationScale)
			paint.shader = LinearGradient(0f, top, 0f, height, withAlpha(orange, 0), withAlpha(orange, horizonTintAlpha), Shader.TileMode.CLAMP)
			canvas.drawRect(0f, top, width, height, paint)
			paint.shader = null
		}

		// Twilight concentrates warm light around the low sun while preserving a cooler upper sky, with a softer spill along the horizon.
		val horizonGlowAlpha = warmHorizonGlowAlpha(params.dayPhase, params.celestialProgress)
		if (horizonGlowAlpha > 0 && showsCelestialBody(params)) {
			val glow = sunColor(params.dayPhase, SunColorPreset.NATURAL)
			if (!params.sunVisible || params.sunStyle != SunStyle.EDGE_RAYS) {
				val centerX = width * celestialXFraction(params)
				val centerY = height * celestialYFraction(params, width, height)
				val radius = min(width, height) * TWILIGHT_SKY_GLOW_RADIUS

				paint.shader = RadialGradient(
					centerX,
					centerY,
					radius,
					intArrayOf(
						withAlpha(lighten(glow, 0.18f), (horizonGlowAlpha * TWILIGHT_SKY_GLOW_INNER_ALPHA_SCALE).roundToInt()),
						withAlpha(glow, (horizonGlowAlpha * TWILIGHT_SKY_GLOW_MIDDLE_ALPHA_SCALE).roundToInt()),
						withAlpha(glow, 0)
					),
					floatArrayOf(0f, TWILIGHT_SKY_GLOW_MIDDLE_STOP, 1f),
					Shader.TileMode.CLAMP
				)

				canvas.drawCircle(centerX, centerY, radius, paint)
			}

			paint.shader = LinearGradient(0f, height * 0.55f, 0f, height, withAlpha(glow, 0), withAlpha(glow, horizonGlowAlpha), Shader.TileMode.CLAMP)
			canvas.drawRect(0f, height * 0.55f, width, height, paint)
			paint.shader = null
		}
	}

	/** A soft white-gold veil along the early-morning horizon that keeps weather fog and humidity haze separate. */
	private fun drawDawnHorizonHaze(canvas: Canvas, width: Float, height: Float, params: SceneParams) {
		val photo = backgroundPhoto
		if (params.backdropScene == BackdropScene.PHOTO && photo != null && !photo.isRecycled) {
			return
		}

		val alpha = dawnHorizonHazeAlpha(params)
		if (alpha <= 0) {
			return
		}

		val skyBottom = if (params.skyColorPreset == SkyColorPreset.CUSTOM) {
			naturalSkyGradientFor(params).bottomColor
		} else {
			cachedSkyGradient(params).bottomColor
		}

		val top = height * DAWN_HORIZON_HAZE_TOP_FRACTION
		val crestColor = dawnHorizonHazeCrestColor(params, skyBottom)
		val bottomColor = dawnHorizonHazeBottomColor(params, skyBottom)
		val middleAlpha = (alpha * DAWN_HORIZON_HAZE_MIDDLE_ALPHA_SCALE).roundToInt()

		paint.style = Paint.Style.FILL
		paint.shader = LinearGradient(
			0f,
			top,
			0f,
			height,
			intArrayOf(
				withAlpha(crestColor, 0),
				withAlpha(crestColor, middleAlpha),
				withAlpha(bottomColor, alpha)
			),
			floatArrayOf(0f, DAWN_HORIZON_HAZE_MIDDLE_STOP, 1f),
			Shader.TileMode.CLAMP
		)

		canvas.drawRect(0f, top, width, height, paint)
		paint.shader = null
	}

	private fun createNaturalSkyShader(
		height: Float,
		gradient: SkyGradient,
		dayPhase: DayPhase,
		twilightWarmth: Float
	) = if (gradient.middleColor != null) {
		LinearGradient(
			0f,
			0f,
			0f,
			height,
			intArrayOf(gradient.topColor, gradient.middleColor, gradient.bottomColor),
			floatArrayOf(gradient.startPosition, gradient.middlePosition, gradient.endPosition),
			Shader.TileMode.CLAMP
		)
	} else if ((dayPhase == DayPhase.DAWN || dayPhase == DayPhase.DUSK) && twilightWarmth > 0f) {
		val middleBlend = lerp(
			TWILIGHT_SKY_COLOR_MIDDLE_STOP,
			TWILIGHT_SKY_COLOR_MIDDLE_BLEND,
			twilightWarmth
		)

		val middleColor = lerpColor(gradient.topColor, gradient.bottomColor, middleBlend)

		LinearGradient(
			0f,
			0f,
			0f,
			height,
			intArrayOf(gradient.topColor, middleColor, gradient.bottomColor),
			floatArrayOf(0f, TWILIGHT_SKY_COLOR_MIDDLE_STOP, 1f),
			Shader.TileMode.CLAMP
		)
	} else {
		LinearGradient(0f, 0f, 0f, height, gradient.topColor, gradient.bottomColor, Shader.TileMode.CLAMP)
	}

	private fun createCustomSkyShader(width: Float, height: Float, gradient: SkyGradient): Shader {
		val x1 = when (gradient.direction) {
			SkyGradientDirection.VERTICAL -> 0f
			SkyGradientDirection.HORIZONTAL, SkyGradientDirection.DIAGONAL -> width
		}

		val y1 = when (gradient.direction) {
			SkyGradientDirection.HORIZONTAL -> 0f
			SkyGradientDirection.VERTICAL, SkyGradientDirection.DIAGONAL -> height
		}

		val middleColor = gradient.middleColor

		return if (middleColor != null) {
			val colors = intArrayOf(gradient.topColor, middleColor, gradient.bottomColor)
			val positions = floatArrayOf(gradient.startPosition, gradient.middlePosition, gradient.endPosition)
			LinearGradient(0f, 0f, x1, y1, colors, positions, Shader.TileMode.CLAMP)
		} else {
			val colors = intArrayOf(gradient.topColor, gradient.bottomColor)
			val positions = floatArrayOf(gradient.startPosition, gradient.endPosition)
			LinearGradient(0f, 0f, x1, y1, colors, positions, Shader.TileMode.CLAMP)
		}
	}

	internal fun cachedSkyGradient(params: SceneParams): SkyGradient {
		val cached = cachedSkyGradient
		val previous = cachedPaletteParams
		if (cached != null && previous != null && isPaletteEquivalent(previous, params)) {
			return cached
		}

		val fresh = skyGradientFor(params)
		cachedPaletteParams = params
		cachedSkyGradient = fresh

		return fresh
	}

	private fun isPaletteEquivalent(a: SceneParams, b: SceneParams): Boolean {
		if (a === b) {
			return true
		}

		if (a.dayPhase != b.dayPhase ||
			a.skyColorPreset != b.skyColorPreset ||
			a.celestialProgress != b.celestialProgress ||
			a.skyBrightnessScale != b.skyBrightnessScale ||
			a.skySaturationScale != b.skySaturationScale ||
			a.cloudiness != b.cloudiness ||
			a.cloudCountScale != b.cloudCountScale ||
			a.fogDensity != b.fogDensity ||
			a.humidityHazeDensity != b.humidityHazeDensity ||
			a.thunder != b.thunder ||
			a.cloudLayers != b.cloudLayers ||
			a.precipitation != b.precipitation
		) {
			return false
		}

		return if (a.skyColorPreset == SkyColorPreset.CUSTOM) {
			a.customSkyGradient == b.customSkyGradient
		} else {
			true
		}
	}

	/**
	 * The user's chosen horizon silhouettes: two depth planes tinted from the current sky's bottom color, so storm gloom, snow milkiness, and night all carry onto them for free.
	 * Geometry and fauna anchors rebuild only when the scene or the surface size changes; every frame after that is a handful of cached path fills, optional mist/gulls/sails, and a few cheap accents.
	 */
	private fun drawScenery(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		if (!cacheScenery(width, height, params)) {
			return
		}

		val skyBottom = cachedSkyGradient(params).bottomColor
		val nearColor = sceneryPlaneTone(SceneryPlane.NEAR, skyBottom)

		paint.style = Paint.Style.FILL
		drawHorizonGlow(canvas, width, height, params.dayPhase, skyBottom)
		paint.shader = null

		drawSceneryLayers(canvas, SceneryPlane.FAR, params, skyBottom)
		drawFarPlaneDetails(canvas, width, height, params, timeSeconds, skyBottom)
		drawInterPlaneHaze(canvas, width, skyBottom)
		paint.shader = null

		drawSceneryLayers(canvas, SceneryPlane.NEAR, params, skyBottom)
		drawNearPlaneDetails(canvas, width, height, params, timeSeconds, skyBottom, nearColor)

		if (params.backdropScene == BackdropScene.METROPOLIS && showsHelicopter(params)) {
			helicopterPass(width, height, timeSeconds)?.let {
				drawHelicopter(canvas, params, timeSeconds, it, nearColor)
			}
		}
	}

	private fun drawPollinators(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		if (showsButterflies(params)) {
			butterflies.draw(canvas, width, height, timeSeconds, params.treeSeason, grass, loneTree.flowerTargets)
		}

		if (showsBees(params)) {
			val targets = grass?.flowerTargets?.takeIf { it.count > 0 } ?: loneTree.flowerTargets
			bees.draw(canvas, width, height, timeSeconds, targets)
		}
	}

	private fun drawForegroundVegetation(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		foregroundTrees.draw(canvas, width, height, params, timeSeconds)
		groundHaze.draw(canvas, width, height, params, timeSeconds)
		if (params.grassEnabled && winterSnowRate(params) <= 0f) {
			val layer = grass ?: GrassLayer().also { grass = it }
			layer.draw(canvas, width, height, params, timeSeconds)
		} else {
			grass = null
		}
	}

	/** Fills one depth plane's cached layer paths, each in its material's color for the current weather and phase. */
	private fun drawSceneryLayers(canvas: Canvas, plane: SceneryPlane, params: SceneParams, skyBottom: Int) {
		for (layer in sceneryLayerPaths) {
			if (layer.plane != plane) {
				continue
			}

			paint.color = sceneryLayerColor(layer.material, plane, params, skyBottom)
			canvas.drawPath(layer.path, paint)
		}
	}

	/** The highest outline point of one plane's layers, in unit y; the frame bottom when the plane is empty. */
	private fun planeCrest(outlines: SceneryOutlines, plane: SceneryPlane) = outlines.layers
		.filter { it.plane == plane }
		.minOfOrNull { layer -> layer.outline.minOf { it.y } } ?: 1f

	/** Rebuilds cached scenery paths and accents when the scene or surface size changes. */
	private fun cacheScenery(width: Float, height: Float, params: SceneParams): Boolean {
		val key = "${params.backdropScene}-${width.toInt()}x${height.toInt()}"
		if (key == sceneryKey) {
			return true
		}

		val outlines = sceneryOutlinesFor(params.backdropScene, width / height) ?: return false
		sceneryLayerPaths = outlines.layers.map { layer ->
			val path = Path()
			fillSceneryPath(path, layer.outline, width, height)

			SceneryLayerPath(path, layer.material, layer.plane)
		}

		fillAccentPath(sceneryAccentPath, outlines.accents, width, height)

		val glyphCrest = outlines.glyphs
			.filter { it.plane == SceneryPlane.FAR }
			.minOfOrNull { glyph -> glyph.outline.minOf { it.y } } ?: 1f

		sceneryFarCrestY = minOf(planeCrest(outlines, SceneryPlane.FAR), glyphCrest) * height
		sceneryNearCrestY = planeCrest(outlines, SceneryPlane.NEAR) * height
		sceneryReflectionY = outlines.reflectionY?.times(height) ?: -1f
		sceneryWindowXy = packPoints(outlines.windows, width, height)
		sceneryHasWindows = outlines.windows.isNotEmpty()
		sceneryGulls = outlines.gulls
		sceneryMarine = outlines.marine
		sceneryBeaconXy = packPoints(outlines.beacons, width, height)
		sceneryParasolXy = packPoints(outlines.parasols, width, height)
		sceneryGlyphPaths = outlines.glyphs.map { glyph ->
			val path = Path().also { fillClosedOutline(it, glyph.outline, width, height) }

			SceneryLayerPath(path, glyph.material, glyph.plane)
		}

		sceneryWindmill = outlines.windmill
		sceneryKey = key

		return true
	}

	/** Painted glyphs (sloop, snowcaps), sea reflection, marine life, and mountain mist — everything that lives on/behind the far plane. */
	private fun drawFarPlaneDetails(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float, skyBottom: Int) {
		for (part in sceneryGlyphPaths) {
			if (part.plane != SceneryPlane.FAR) {
				continue
			}

			paint.color = sceneryLayerColor(part.material, SceneryPlane.FAR, params, skyBottom)
			canvas.drawPath(part.path, paint)
		}

		if (sceneryReflectionY >= 0f) {
			drawBeachReflection(canvas, width, height, params.dayPhase, skyBottom)
			paint.shader = null
		}

		if (sceneryMarine.isNotEmpty()) {
			val waterColor = sceneryLayerColor(SceneryMaterial.WATER, SceneryPlane.FAR, params, skyBottom)
			drawMarineLife(canvas, width, height, timeSeconds, darken(waterColor, 0.6f))
		}

		if (params.backdropScene == BackdropScene.MOUNTAINS) {
			drawValleyMist(canvas, width, height, timeSeconds, skyBottom, params.dayPhase)
		}
	}

	/** Near-plane glyphs (the farmhouse), parasols, fence accents, windmill sails, windows, beacons, and gulls. */
	private fun drawNearPlaneDetails(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float, skyBottom: Int, nearColor: Int) {
		for (part in sceneryGlyphPaths) {
			if (part.plane != SceneryPlane.NEAR) {
				continue
			}

			paint.color = sceneryLayerColor(part.material, SceneryPlane.NEAR, params, skyBottom)
			canvas.drawPath(part.path, paint)
		}

		if (sceneryParasolXy.isNotEmpty()) {
			val poleColor = sceneryLayerColor(SceneryMaterial.HULL, SceneryPlane.NEAR, params, skyBottom)
			val canopyColor = sceneryLayerColor(SceneryMaterial.PARASOL, SceneryPlane.NEAR, params, skyBottom)
			drawParasols(canvas, height, poleColor, canopyColor)
		}

		if (!sceneryAccentPath.isEmpty) {
			// Fence posts read as weathered wood, not cutouts of the hill behind them.
			paint.style = Paint.Style.STROKE
			paint.color = sceneryLayerColor(SceneryMaterial.HULL, SceneryPlane.NEAR, params, skyBottom)
			paint.strokeWidth = height * 0.0022f
			canvas.drawPath(sceneryAccentPath, paint)
			paint.style = Paint.Style.FILL
		}

		sceneryWindmill?.let {
			// Classic white canvas sails against the sky; the tower stays part of the painted hill.
			val sailColor = sceneryLayerColor(SceneryMaterial.SAIL, SceneryPlane.NEAR, params, skyBottom)
			drawWindmillSails(canvas, width, height, it, timeSeconds, sailColor)
		}

		if (sceneryHasWindows) {
			drawCityWindows(canvas, height, params.dayPhase)
		}

		if (sceneryBeaconXy.isNotEmpty()) {
			drawTowerBeacons(canvas, height, timeSeconds)
		}

		if (sceneryGulls.isNotEmpty() && params.dayPhase != DayPhase.NIGHT) {
			drawBeachGulls(canvas, width, height, timeSeconds, nearColor)
		}
	}

	/** Packs unit-frame points into a flat pixel xy array once per scenery rebuild. */
	private fun packPoints(points: List<OutlinePoint>, width: Float, height: Float) =
		if (points.isEmpty()) {
			FloatArray(0)
		} else {
			FloatArray(points.size * 2).also { xy ->
				points.forEachIndexed { index, point ->
					xy[index * 2] = point.x * width
					xy[index * 2 + 1] = point.y * height
				}
			}
		}

	/** Slow red aviation blips on the tallest roofs — a soft pulse, sitting on the parapet. */
	private fun drawTowerBeacons(canvas: Canvas, height: Float, timeSeconds: Float) {
		val radius = height * 0.0028f
		paint.style = Paint.Style.FILL

		var index = 0
		while (index < sceneryBeaconXy.size) {
			val x = sceneryBeaconXy[index]
			val y = sceneryBeaconXy[index + 1]
			val pulse = 0.35f + 0.65f * ((sin(timeSeconds * 2.4f + index * 0.7f) + 1f) * 0.5f)
			val alpha = (220f * pulse).roundToInt().coerceIn(40, 230)
			paint.color = Color.argb(alpha, 255, 64, 72)
			canvas.drawCircle(x, y, radius, paint)

			index += 2
		}
	}

	/**
	 * Thatched beach parasols on the bluff crest — smaller cones so neighbors don't overlap.
	 * Feet stay on the ridge; only the canopy/pole scale shrank.
	 */
	private fun drawParasols(canvas: Canvas, height: Float, poleColor: Int, canopyColor: Int) {
		paint.strokeCap = Paint.Cap.ROUND

		var index = 0
		while (index < sceneryParasolXy.size) {
			val x = sceneryParasolXy[index]
			val footY = sceneryParasolXy[index + 1]
			val poleH = height * 0.042f
			val canopyH = height * 0.024f
			val canopyW = height * 0.026f
			val peakY = footY - poleH
			val brimY = peakY + canopyH
			val fringe = height * 0.0035f
			val tuft = height * 0.0055f

			paint.style = Paint.Style.STROKE
			paint.strokeWidth = height * 0.0024f
			paint.color = withAlpha(poleColor, 245)
			canvas.drawLine(x, footY, x, brimY - fringe * 0.5f, paint)

			paint.style = Paint.Style.FILL
			paint.color = withAlpha(canopyColor, 245)
			birdPath.reset()
			birdPath.moveTo(x, peakY)
			birdPath.lineTo(x - canopyW, brimY)

			val teeth = 6
			for (tooth in 1 until teeth) {
				val t = tooth / teeth.toFloat()
				val fx = x - canopyW + canopyW * 2f * t
				val fy = if (tooth % 2 == 0) {
					brimY + fringe
				} else {
					brimY
				}

				birdPath.lineTo(fx, fy)
			}

			birdPath.lineTo(x + canopyW, brimY)
			birdPath.close()
			canvas.drawPath(birdPath, paint)

			birdPath.reset()
			birdPath.moveTo(x, peakY - tuft)
			birdPath.lineTo(x - tuft * 0.5f, peakY)
			birdPath.lineTo(x + tuft * 0.5f, peakY)
			birdPath.close()
			canvas.drawPath(birdPath, paint)

			index += 2
		}
	}

	/**
	 * Rotating sails only — the tower is already part of the near-hill silhouette, so it can't float off the crest.
	 */
	private fun drawWindmillSails(canvas: Canvas, width: Float, height: Float, mill: SceneryWindmill, timeSeconds: Float, color: Int) {
		val hubX = mill.hubX * width
		val hubY = mill.hubY * height
		val scale = mill.scale
		val bladeLen = height * 0.032f * scale
		val bladeHalf = height * 0.0045f * scale
		val hubR = height * 0.006f * scale
		val angle = timeSeconds * 0.7f

		paint.style = Paint.Style.FILL
		paint.color = withAlpha(color, 245)

		for (blade in 0 until 4) {
			val theta = angle + blade * (PI_F * 0.5f)
			val tipX = hubX + cos(theta) * bladeLen
			val tipY = hubY + sin(theta) * bladeLen
			val ox = -sin(theta) * bladeHalf
			val oy = cos(theta) * bladeHalf
			birdPath.reset()
			birdPath.moveTo(hubX, hubY)
			birdPath.lineTo(tipX + ox, tipY + oy)
			birdPath.lineTo(tipX - ox, tipY - oy)
			birdPath.close()
			canvas.drawPath(birdPath, paint)
		}

		canvas.drawCircle(hubX, hubY, hubR, paint)
	}

	/** Shark fins and a whale back in the water — drawn on the far plane before the near bluff covers the beach. */
	private fun drawMarineLife(canvas: Canvas, width: Float, height: Float, timeSeconds: Float, color: Int) {
		paint.style = Paint.Style.FILL
		paint.color = withAlpha(color, 210)

		for (critter in sceneryMarine) {
			val drift = sin(timeSeconds * critter.speed * 8f + critter.phase) * width * 0.02f
			val x = critter.baseX * width + drift
			val y = critter.baseY * height

			when (critter.kind) {
				SceneryFaunaKind.SHARK -> {
					// A dorsal fin, not a road sign: convex leading edge up to an upright tip, concave trailing edge scooping back down to the base.
					// Both axes come from one basis so the fin keeps its shape at every screen aspect.
					val finW = width * 0.012f * critter.scale
					val finH = finW * 0.65f
					birdPath.reset()
					birdPath.moveTo(x - finW * 0.35f, y + finH)
					birdPath.quadTo(x - finW * 0.28f, y + finH * 0.25f, x, y)
					birdPath.quadTo(x + finW * 0.02f, y + finH * 0.65f, x + finW * 0.45f, y + finH)
					birdPath.close()
					canvas.drawPath(birdPath, paint)
				}
				SceneryFaunaKind.WHALE -> {
					// Both axes come from one basis so the back never stretches with the screen's aspect.
					val bodyW = width * 0.055f * critter.scale
					val bodyH = bodyW * 0.14f
					val breach = (sin(timeSeconds * 0.35f + critter.phase) * 0.5f + 0.5f).coerceIn(0f, 1f)
					val lift = -breach * bodyH * 0.85f
					canvas.drawOval(x - bodyW, y - bodyH + lift, x + bodyW * 0.7f, y + bodyH * 0.4f + lift, paint)

					// Occasional spout when the back is highest.
					if (breach > 0.85f) {
						paint.style = Paint.Style.STROKE
						paint.strokeWidth = bodyH * 0.12f
						paint.color = withAlpha(color, 160)
						val spoutX = x + bodyW * 0.35f
						canvas.drawLine(spoutX, y + lift - bodyH, spoutX, y + lift - bodyH - bodyH * 1.05f * breach, paint)
						paint.style = Paint.Style.FILL
						paint.color = withAlpha(color, 210)
					}
				}
				else -> Unit
			}
		}
	}

	/** A few gulls drifting and flapping over the beach — always on for daytime beach scenes, cheap stroked W glyphs. */
	private fun drawBeachGulls(canvas: Canvas, width: Float, height: Float, timeSeconds: Float, color: Int) {
		paint.style = Paint.Style.STROKE
		paint.strokeCap = Paint.Cap.ROUND
		paint.strokeJoin = Paint.Join.ROUND
		paint.color = withAlpha(color, 200)

		for (gull in sceneryGulls) {
			val drift = ((gull.baseX + timeSeconds * gull.speed) % 1.15f + 1.15f) % 1.15f - 0.08f
			val x = drift * width
			val y = (gull.baseY + sin(timeSeconds * 0.9f + gull.phase) * 0.012f) * height
			val wing = width * 0.014f * gull.scale
			val flap = sin(timeSeconds * 8f + gull.phase) * wing * 0.55f
			paint.strokeWidth = wing * 0.2f
			birdPath.reset()
			birdPath.moveTo(x - wing, y - flap)
			birdPath.quadTo(x - wing * 0.35f, y + wing * 0.2f, x, y)
			birdPath.quadTo(x + wing * 0.35f, y + wing * 0.2f, x + wing, y - flap)
			canvas.drawPath(birdPath, paint)
		}

		paint.style = Paint.Style.FILL
	}

	/**
	 * Where a helicopter is over the skyline right now, or null when this slot stays quiet or its crossing hasn't started.
	 * Slot-scheduled like the meteors and bird flocks, so most of the time the sky is empty.
	 */
	private fun helicopterPass(width: Float, height: Float, timeSeconds: Float): HelicopterPass? {
		val slot = (timeSeconds / HELICOPTER_SLOT_SECONDS).toInt()
		val random = Random(HELICOPTER_SEED + slot)
		val quiet = random.nextFloat() < 0.5f
		if (quiet) {
			return null
		}

		val start = random.nextFloat(HELICOPTER_SLOT_SECONDS - HELICOPTER_CROSSING_SECONDS)
		val local = timeSeconds - slot * HELICOPTER_SLOT_SECONDS - start
		if (local !in 0f..HELICOPTER_CROSSING_SECONDS) {
			return null
		}

		val progress = local / HELICOPTER_CROSSING_SECONDS
		val direction = if (random.nextFloat() < 0.5f) {
			-1f
		} else {
			1f
		}

		val span = width * 1.2f
		val x = if (direction > 0f) {
			-width * 0.1f + span * progress
		} else {
			width * 1.1f - span * progress
		}

		val bodyW = width * 0.02f
		val y = height * random.nextFloat(0.58f, 0.66f) + sin(timeSeconds * 1.1f) * bodyW * 0.3f

		return HelicopterPass(x, y, direction, bodyW)
	}

	/**
	 * The helicopter itself: fuselage, tail boom, and a rotor line flickering to fake the spin.
	 * Every dimension derives from the fuselage length, keeping the shape honest at any aspect; after dark it carries a blinking anti-collision light.
	 */
	private fun drawHelicopter(canvas: Canvas, params: SceneParams, timeSeconds: Float, pass: HelicopterPass, color: Int) {
		val (x, y, direction, bodyW) = pass
		val bodyH = bodyW * 0.42f
		val tailLen = bodyW * 1.1f
		val mastH = bodyH * 0.5f

		paint.style = Paint.Style.FILL
		paint.color = withAlpha(color, 235)
		canvas.drawOval(x - bodyW * 0.5f, y - bodyH * 0.5f, x + bodyW * 0.5f, y + bodyH * 0.5f, paint)

		paint.style = Paint.Style.STROKE
		paint.strokeCap = Paint.Cap.ROUND
		paint.strokeWidth = bodyH * 0.3f
		val tailX = x - direction * (bodyW * 0.4f + tailLen)
		canvas.drawLine(x - direction * bodyW * 0.4f, y, tailX, y - bodyH * 0.35f, paint)

		// The main rotor sweeps as a flickering near-horizontal line — length pulsing with the blade angle fakes the spin.
		val rotorY = y - bodyH * 0.5f - mastH
		val rotorR = bodyW * (0.55f + 0.35f * abs(sin(timeSeconds * 9f)))
		paint.strokeWidth = bodyH * 0.22f
		canvas.drawLine(x, rotorY, x, y - bodyH * 0.5f, paint)
		canvas.drawLine(x - rotorR, rotorY, x + rotorR, rotorY, paint)
		paint.style = Paint.Style.FILL

		if (params.dayPhase == DayPhase.NIGHT || params.dayPhase == DayPhase.DUSK) {
			val blink = sin(timeSeconds * 6f)
			if (blink > 0.4f) {
				paint.color = Color.argb(200, 255, 64, 72)
				canvas.drawCircle(tailX, y - bodyH * 0.35f, bodyH * 0.28f, paint)
			}
		}
	}

	/** A short gradient band just above the far crest — warm at dawn/dusk, soft by day, cool and thin at night. */
	private fun drawHorizonGlow(canvas: Canvas, width: Float, height: Float, dayPhase: DayPhase, skyBottom: Int) {
		val (alpha, tint) = when (dayPhase) {
			DayPhase.DAWN -> 90 to lighten(skyBottom, 0.35f)
			DayPhase.DUSK -> 95 to lighten(skyBottom, 0.3f)
			DayPhase.DAY -> 40 to lighten(skyBottom, 0.2f)
			DayPhase.NIGHT -> 35 to Color.rgb(120, 150, 210)
		}

		val bandTop = (sceneryFarCrestY - height * 0.06f).coerceAtLeast(height * 0.55f)

		paint.shader = LinearGradient(
			0f,
			bandTop,
			0f,
			sceneryFarCrestY,
			withAlpha(tint, 0),
			withAlpha(tint, alpha),
			Shader.TileMode.CLAMP
		)

		// Fill past the crest (CLAMP holds the end color, and the silhouettes cover it) so the band never stops on a hard bright edge across the sky.
		canvas.drawRect(0f, bandTop, width, height, paint)
	}

	/** A translucent wash between the two crests so the far plane reads as atmospheric depth rather than a second flat sticker. */
	private fun drawInterPlaneHaze(canvas: Canvas, width: Float, skyBottom: Int) {
		val top = sceneryFarCrestY
		val bottom = sceneryNearCrestY
		if (bottom <= top) {
			return
		}

		// The wash ramps in above the far crest too — starting it at full strength on the crest line drew a seam right across the sky.
		val fade = (bottom - top) * 0.5f
		val fadeTop = top - fade
		val haze = lighten(skyBottom, 0.15f)

		paint.shader = LinearGradient(
			0f,
			fadeTop,
			0f,
			bottom,
			intArrayOf(withAlpha(haze, 0), withAlpha(haze, 55), withAlpha(haze, 0)),
			floatArrayOf(0f, fade / (bottom - fadeTop), 1f),
			Shader.TileMode.CLAMP
		)

		canvas.drawRect(0f, fadeTop, width, bottom, paint)
	}

	/**
	 * Soft mist bands drifting through the mountain valley between the two ridges.
	 * Cheap ovals + low alpha — no blur filters, so the live wallpaper stays light.
	 */
	private fun drawValleyMist(canvas: Canvas, width: Float, height: Float, timeSeconds: Float, skyBottom: Int, dayPhase: DayPhase) {
		val top = sceneryFarCrestY
		val bottom = sceneryNearCrestY
		if (bottom <= top + height * 0.02f) {
			return
		}

		val mist = lighten(skyBottom, 0.35f)
		val baseAlpha = when (dayPhase) {
			DayPhase.DAY -> 55
			DayPhase.DAWN, DayPhase.DUSK -> 70
			DayPhase.NIGHT -> 35
		}

		val valley = bottom - top
		paint.style = Paint.Style.FILL

		for (band in 0 until 3) {
			val speed = 0.012f + band * 0.006f
			val travel = width * 1.35f
			val drift = ((timeSeconds * speed * width + band * width * 0.37f) % travel + travel) % travel - width * 0.2f
			val cy = top + valley * (0.28f + band * 0.22f) + sin(timeSeconds * 0.18f + band * 1.7f) * height * 0.006f
			val bandH = valley * (0.18f + band * 0.04f)
			val bandW = width * (0.5f + band * 0.12f)
			val alpha = (baseAlpha * (1f - band * 0.12f)).roundToInt().coerceIn(20, 80)
			val topY = cy - bandH * 0.5f
			val bottomY = cy + bandH * 0.5f

			fun drawBand(originX: Float) {
				paint.shader = RadialGradient(
					originX + bandW * 0.5f,
					cy,
					bandW * 0.55f,
					withAlpha(mist, alpha),
					withAlpha(mist, 0),
					Shader.TileMode.CLAMP
				)

				canvas.drawOval(originX, topY, originX + bandW, bottomY, paint)
			}

			drawBand(drift)

			// Wrap so a band exiting one side re-enters the other without a pop.
			drawBand(drift - travel)
		}

		paint.shader = null
	}

	/** A short vertical wash under the sea line; muted at night so the water stays a silhouette. */
	private fun drawBeachReflection(canvas: Canvas, width: Float, height: Float, dayPhase: DayPhase, skyBottom: Int) {
		val alpha = when (dayPhase) {
			DayPhase.DAWN, DayPhase.DUSK -> 70
			DayPhase.DAY -> 45
			DayPhase.NIGHT -> 18
		}

		val bandBottom = (sceneryReflectionY + height * 0.045f).coerceAtMost(height)

		paint.shader = LinearGradient(
			0f,
			sceneryReflectionY,
			0f,
			bandBottom,
			withAlpha(lighten(skyBottom, 0.25f), alpha),
			withAlpha(skyBottom, 0),
			Shader.TileMode.CLAMP
		)

		canvas.drawRect(0f, sceneryReflectionY, width, bandBottom, paint)
	}

	/** Seeded warm window rects for the metropolis — static positions, phase-only opacity, no twinkle. */
	private fun drawCityWindows(canvas: Canvas, height: Float, dayPhase: DayPhase) {
		val alpha = when (dayPhase) {
			DayPhase.NIGHT -> 210
			DayPhase.DUSK -> 150
			DayPhase.DAWN -> 40
			DayPhase.DAY -> return
		}

		val w = height * 0.0028f
		val h = height * 0.0036f
		paint.color = Color.argb(alpha, 255, 214, 140)

		var index = 0
		while (index < sceneryWindowXy.size) {
			val x = sceneryWindowXy[index]
			val y = sceneryWindowXy[index + 1]
			canvas.drawRect(x, y, x + w, y + h, paint)

			index += 2
		}
	}

	/** Scales a unit outline to pixels and closes it across the bottom corners, so the silhouette fills down off the frame. */
	private fun fillSceneryPath(path: Path, outline: List<OutlinePoint>, width: Float, height: Float) {
		path.rewind()
		path.moveTo(outline.first().x * width, outline.first().y * height)

		for (index in 1 until outline.size) {
			path.lineTo(outline[index].x * width, outline[index].y * height)
		}

		// Keep the cached terrain closed below the viewport even at maximum lift.
		val bottom = height + height * SCENERY_VERTICAL_OFFSET_RANGE.endInclusive
		path.lineTo(width, bottom)
		path.lineTo(0f, bottom)
		path.close()
	}

	/** Scales a closed unit polygon (glyphs) to pixels without stretching it to the frame bottom. */
	private fun fillClosedOutline(path: Path, outline: List<OutlinePoint>, width: Float, height: Float) {
		path.rewind()
		path.moveTo(outline.first().x * width, outline.first().y * height)

		for (index in 1 until outline.size) {
			path.lineTo(outline[index].x * width, outline[index].y * height)
		}

		path.close()
	}

	/** Scales the accent polylines to pixels as open strokes — gulls and friends, never filled. */
	private fun fillAccentPath(path: Path, accents: List<List<OutlinePoint>>, width: Float, height: Float) {
		path.rewind()

		for (accent in accents) {
			path.moveTo(accent.first().x * width, accent.first().y * height)

			for (index in 1 until accent.size) {
				path.lineTo(accent[index].x * width, accent[index].y * height)
			}
		}
	}

	private fun prepareMoonOcclusion(width: Float, height: Float, centerX: Float, centerY: Float, params: SceneParams, timeSeconds: Float) {
		frameMoon = if (params.dayPhase == DayPhase.NIGHT && params.moonVisible && showsCelestialBody(params)) {
			moonLayer.preparedFor(moonLayer.phaseIndexFor(params.moonPhase))
		} else {
			null
		}

		val radius = moonRadius(min(width, height), params)
		moonOcclusion.configure(frameMoon, centerX, centerY, radius, params.moonOpacity)
		if (frameMoon == null || params.cloudScale <= 0f || effectiveOpaqueCloudiness(params) <= SCATTERED_CLOUD_FLOOR) {
			moonOcclusion.clearCloudMask()

			return
		}

		val bankReadiness = (if (heroOvercastBankDelegate.isInitialized()) { 1 } else { 0 }) or
			(if (rearCumulusBankDelegate.isInitialized()) { 2 } else { 0 })

		if (bankReadiness != moonMaskBankReadiness) {
			moonMaskBankReadiness = bankReadiness
			moonOcclusion.clearCloudMask()
		}

		val layoutDay = epochDay ?: TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis())
		moonOcclusion.beginCloudMask(width, height, params, timeSeconds, layoutDay)?.let { cloudCanvas ->
			drawScatteredClouds(cloudCanvas, width, height, params, timeSeconds)
			moonOcclusion.finishCloudMask()
		}
	}

	private fun drawStars(canvas: Canvas, width: Float, height: Float, timeSeconds: Float, strength: Float) {
		val faintProgress = (2f * strength - 1f).coerceAtLeast(0f)
		val faintStrength = faintProgress * faintProgress * (3f - 2f * faintProgress)
		val random = Random(STAR_SEED)
		val count = (width * height / STAR_AREA_PER_STAR).roundToInt()
		paint.style = Paint.Style.FILL

		repeat(count) {
			val x = random.nextFloat(0f, width)
			val y = random.nextFloat(0f, height * 0.62f)
			val radius = random.nextFloat(0.6f, 2.2f)
			val baseAlpha = random.nextFloat(80f, 230f)
			val phase = random.nextFloat(0f, TAU)
			val bright = random.nextFloat() < 0.14f

			// Every star used to twinkle at one shared 2.2 rad/s — synchronized twinkle reads as a screensaver.
			// Each now has its own rate, and the bright ones breathe slowly instead of flickering.
			val frequency = random.nextFloat(1.4f, 3.1f)
			val visibility = if (bright) { strength } else { faintStrength }
			if (visibility == 0f) {
				return@repeat
			}

			val rate = if (bright) {
				frequency * 0.45f
			} else {
				frequency
			}

			val twinkle = 0.55f + 0.45f * sin(timeSeconds * rate + phase)
			val alpha = (baseAlpha * twinkle * visibility).roundToInt().coerceIn(0, 255)
			val reach = if (bright) { radius * 3.2f } else { radius }

			val starLayer = moonOcclusion.beginStar(canvas, x - reach, y - reach, x + reach, y + reach)

			// A handful of standout stars get a cool-blue glint halo so the sky isn't uniform pinpricks.
			if (bright) {
				paint.color = Color.argb(alpha / 4, 205, 222, 255)
				canvas.drawCircle(x, y, radius * 3.2f, paint)
			}

			val coreRadius = if (bright) {
				radius * 1.35f
			} else {
				radius
			}

			paint.color = Color.argb(alpha, 255, 255, 255)
			canvas.drawCircle(x, y, coreRadius, paint)
			moonOcclusion.endStar(canvas, starLayer)
		}
	}

	/**
	 * At most one meteor per slot and most slots stay empty, so a clear night earns a rare treat rather than a fireworks show.
	 * The streak flies a seeded straight line under a sine envelope, swelling and dying instead of blinking in and out — and like everything else it is a pure function of time.
	 */
	private fun drawShootingStar(canvas: Canvas, width: Float, height: Float, timeSeconds: Float) {
		val slot = (timeSeconds / METEOR_SLOT_SECONDS).toInt()
		val random = Random(METEOR_SEED + slot)
		val quiet = random.nextFloat() < 0.55f
		if (quiet) {
			return
		}

		val start = random.nextFloat(METEOR_SLOT_SECONDS - METEOR_DURATION - 1f)
		val local = timeSeconds - slot * METEOR_SLOT_SECONDS - start
		if (local !in 0f..METEOR_DURATION) {
			return
		}

		val progress = local / METEOR_DURATION
		val envelope = sin(progress * PI_F)
		val fromX = width * random.nextFloat(0.15f, 0.75f)
		val fromY = height * random.nextFloat(0.06f, 0.28f)
		val angle = random.nextFloat(20f, 45f) * DEGREES_TO_RADIANS
		val direction = if (random.nextFloat() < 0.5f) {
			-1f
		} else {
			1f
		}

		val travel = width * 0.45f
		val headX = fromX + direction * cos(angle) * travel * progress
		val headY = fromY + sin(angle) * travel * progress
		val tail = width * 0.08f * envelope
		val tailX = headX - direction * cos(angle) * tail
		val tailY = headY - sin(angle) * tail
		val reach = maxOf(3f * envelope / DOT_CORE_STOP, 2.75f)
		val starLayer = moonOcclusion.beginStar(canvas, minOf(headX, tailX) - reach, minOf(headY, tailY) - reach, maxOf(headX, tailX) + reach, maxOf(headY, tailY) + reach)

		// The same halo-under-core pairing as rain streaks, with a soft-dot head that grows and shrinks with the envelope.
		paint.style = Paint.Style.STROKE
		paint.strokeCap = Paint.Cap.ROUND
		paint.strokeWidth = 5.5f
		paint.color = Color.argb((36f * envelope).roundToInt(), 214, 226, 248)
		canvas.drawLine(tailX, tailY, headX, headY, paint)

		paint.strokeWidth = 2.2f
		paint.color = Color.argb((165f * envelope).roundToInt(), 244, 248, 255)
		canvas.drawLine(tailX, tailY, headX, headY, paint)

		paint.style = Paint.Style.FILL
		drawSoftDot(canvas, nearFlakeSprite, headX, headY, 3f * envelope)
		moonOcclusion.endStar(canvas, starLayer)
	}

	private fun drawCelestialBody(canvas: Canvas, width: Float, height: Float, centerX: Float, centerY: Float, params: SceneParams, timeSeconds: Float) {
		/*
		 * Both discs size off the shorter side, so turning the device moves them without resizing them.
		 * Sizing off width alone more than doubled the sun against the screen on rotation, which no real sky does.
		 */
		val span = min(width, height)

		/*
		 * Two-sine breathing: a slow deep swell with a faster shimmer on top, so the glow visibly blooms and recedes instead of subtly wobbling.
		 * Both bodies share it, so a scene never has two glows drifting out of step.
		 */
		val pulse = 0.5f + 0.35f * sin(timeSeconds * 0.8f) + 0.15f * sin(timeSeconds * 2.1f)

		if (params.dayPhase == DayPhase.NIGHT) {
			if (params.moonVisible) {
				drawMoon(canvas, width, height, span, centerX, centerY, params, pulse, timeSeconds)
			}
		} else if (params.sunVisible) {
			sunRenderContext.span = span
			sunRenderContext.width = width
			sunRenderContext.height = height
			sunRenderContext.centerX = centerX
			sunRenderContext.centerY = centerY
			sunRenderContext.params = params
			sunRenderContext.pulse = pulse
			sunRenderContext.timeSeconds = timeSeconds
			sunRenderContext.visibility = sunVisibility(params.dayPhase, params.celestialProgress) * params.sunOpacity
			drawSun(canvas, sunRenderContext)
		}
	}

	private fun drawSunEdgeRays(canvas: Canvas, width: Float, height: Float, viewportLeft: Float, params: SceneParams, timeSeconds: Float) {
		if (!params.sunVisible || params.fogDensity > 0f || params.thunder) {
			return
		}

		val phaseProgress = params.edgeRayPhaseProgress ?: params.celestialProgress
		val phaseOpacity = if (params.dayPhase == DayPhase.DAWN) {
			dawnSunriseStrength(phaseProgress)
		} else {
			sunVisibility(params.dayPhase, phaseProgress)
		}

		val opacity = phaseOpacity * sunShaftDeckFade(observedOpaqueCloudiness(params)) * params.sunOpacity
		if (opacity <= 0f) {
			return
		}

		val tint = if (params.sunColorPreset == SunColorPreset.NATURAL) {
			val warmth = when (params.dayPhase) {
				DayPhase.DAWN -> 1f - dawnDaylightStrength(phaseProgress)
				DayPhase.DUSK -> duskWarmStrength(phaseProgress)
				else -> 0f
			}

			lerpColor(Color.WHITE, sunColor(params.dayPhase, SunColorPreset.NATURAL), warmth)
		} else {
			sunColor(params.dayPhase, params.sunColorPreset)
		}

		sunEdgeRays.draw(canvas, width, height, viewportLeft, params, tint, opacity, timeSeconds)
	}

	private fun drawMoon(canvas: Canvas, width: Float, height: Float, span: Float, centerX: Float, centerY: Float, params: SceneParams, pulse: Float, timeSeconds: Float) {
		val phaseIndex = moonLayer.phaseIndexFor(params.moonPhase)
		val preparedMoon = frameMoon ?: return
		val moonPhase = phaseIndex.toFloat() / MoonLayer.MOON_PHASE_STEPS

		val radius = moonRadius(span, params)
		val transmittance = moonCloudTransmittance(moonCloudOpacity(width, height, centerX, centerY, radius, params, timeSeconds, preparedMoon.cloudSamples))
		val core = Color.rgb(232, 238, 247)

		// A crescent sheds far less light than a full disc, so the whole glow scales with the lit fraction.
		val litFraction = (1f - cos(moonPhase * TAU)) / 2f
		val litScale = 0.35f + 0.65f * litFraction

		// Two blits of one pre-rendered radial sprite deepen the bloom — building RadialGradients here churned two shader allocations every frame.
		val halo = tile("moonHalo", HALO_SPRITE_SIZE, HALO_SPRITE_SIZE) { buildHaloSprite(it, core) }

		val haloOpacity = normalizeMoonOpacity(params.moonOpacity)
		blitSprite(canvas, halo, centerX, centerY, radius * (2.2f + 1.1f * pulse), ((80f + 130f * pulse) * litScale * transmittance * haloOpacity).roundToInt())

		// Wide, faint outer bloom breathing in counter-phase, so something is always in motion.
		blitSprite(canvas, halo, centerX, centerY, radius * (3.6f + 0.9f * (1f - pulse)), ((26f + 34f * (1f - pulse)) * litScale * transmittance * haloOpacity).roundToInt())

		moonOcclusion.drawDisc(canvas)
	}

	/**
	 * Samples drifting cloud material only where the prepared lunar phase is illuminated.
	 * Precomputed alpha-weighted probes avoid darkening an unobstructed crescent when a cloud crosses its unlit side.
	 */
	internal fun moonCloudOpacity(width: Float, height: Float, centerX: Float, centerY: Float, radius: Float, params: SceneParams, timeSeconds: Float, cloudSamples: FloatArray): Float {
		val lowCloudiness = effectiveLowCloudiness(params)
		val midCloudiness = effectiveMidCloudiness(params)
		if (cloudSamples.isEmpty() || params.cloudScale <= 0f || params.precipitation != null || (lowCloudiness <= SCATTERED_CLOUD_FLOOR && midCloudiness <= SCATTERED_CLOUD_FLOOR)) {
			return 0f
		}

		val cloudTop = scatteredCloudTop(width, height)
		val sizeScale = cloudSizeScale(params)
		val lowCoverage = scatteredCloudCoverage(lowCloudiness)
		val nearState = if (lowCloudiness > SCATTERED_CLOUD_FLOOR) {
			nearCumulusState(width, height, params, timeSeconds, lowCoverage)
		} else {
			null
		}

		val lowerSampler = nearState?.let {
			cumulusSteps[it.lower].value.opacitySampler(width, it.deckHeight, it.offset, cloudTop, it.alpha, sizeScale)
		}

		val upperSampler = nearState?.let {
			if (it.upper < cumulusSteps.size && it.growth > 0) {
				cumulusSteps[it.upper].value.opacitySampler(width, it.deckHeight, it.offset, cloudTop, it.growth, sizeScale)
			} else {
				null
			}
		}

		val farSampler = if (midCloudiness > SCATTERED_CLOUD_FLOOR) {
			val midCoverage = scatteredCloudCoverage(midCloudiness)
			val deckHeight = if (width < height) { height * 0.34f } else { height * 0.30f }

			val drop = if (width < height) { height * 0.22f } else { height * 0.18f }

			val offset = cumulusOffset(width, params, timeSeconds, 0.004f + params.windFactor * 0.008f, 1f, 0.34f, CUMULUS_FAR_VIEWPORTS)
			val alpha = ((CUMULUS_FAR_MIN_ALPHA + CUMULUS_FAR_ALPHA_RANGE * midCoverage * midCoverage) * params.cloudScale).roundToInt().coerceIn(0, 255)

			farCumulusDeck.opacitySampler(width, deckHeight, offset, cloudTop + drop, alpha, sizeScale, viewports = CUMULUS_FAR_VIEWPORTS)
		} else {
			null
		}

		val bankAlpha = partlyCloudBankAlpha(params)
		val bankGeometry = if (bankAlpha > 0 && heroOvercastBankDelegate.isInitialized()) {
			val period = width * PARTLY_BANK_VIEWPORTS
			val surge = width * 0.004f * params.windFactor * params.windScale
			val drift = surge * (0.6f * sin(timeSeconds * 0.19f) + 0.4f * sin(timeSeconds * 0.47f))
			val offset = wrapOffset(timeSeconds * width * (0.0045f + params.windFactor * 0.009f) * params.windScale + drift * 0.60f - width * PARTLY_BANK_PHASE, period)
			val bankHeight = overcastBankHeight(width, height, PARTLY_BANK_VIEWPORTS, PARTLY_BANK_HEIGHT_SCALE)

			cloudDrawGeometry.configure(width, bankHeight, offset, cloudFormationTop(width, height, PARTLY_BANK_TOP), PARTLY_BANK_VIEWPORTS)
		} else {
			null
		}

		val rearAlpha = rearCumulusBankAlpha(params)
		val rearGeometry = rearCumulusBankGeometry(width, height, params, timeSeconds, rearAlpha)

		if (lowerSampler == null && upperSampler == null && farSampler == null && bankGeometry == null && rearGeometry == null) {
			return 0f
		}

		var opacitySum = 0f
		for (index in cloudSamples.indices step 3) {
			val sampleX = centerX + cloudSamples[index] * radius
			val sampleY = centerY + cloudSamples[index + 1] * radius
			val weight = cloudSamples[index + 2]
			val nearOpacity = 1f - (1f - (lowerSampler?.opacityAt(sampleX, sampleY) ?: 0f)) * (1f - (upperSampler?.opacityAt(sampleX, sampleY) ?: 0f))
			val farOpacity = farSampler?.opacityAt(sampleX, sampleY) ?: 0f
			val bankOpacity = if (bankGeometry != null) { heroOvercastBank.textureOpacityAt(sampleX, sampleY, bankGeometry, bankAlpha) } else { 0f }
			val rearOpacity = if (rearGeometry != null) { rearCumulusBank.textureOpacityAt(sampleX, sampleY, rearGeometry, rearAlpha) } else { 0f }

			val combinedOpacity = 1f - (1f - nearOpacity) * (1f - farOpacity) * (1f - bankOpacity) * (1f - rearOpacity)
			opacitySum += combinedOpacity * weight
		}

		return opacitySum.coerceIn(0f, 1f)
	}

	private fun prepareSunShaftFrame(width: Int, height: Int, params: SceneParams, timeSeconds: Float) {
		val previous = previousSunShaftParams
		resetSunShaftResponse = previous == null ||
			width != previousSunShaftWidth || height != previousSunShaftHeight ||
			params.dayPhase != previous.dayPhase || abs(params.celestialProgress - previous.celestialProgress) > 0.01f ||
			(timeSeconds == previousSunShaftTime && params.celestialProgress != previous.celestialProgress) ||
			params.sunHorizontalPosition != previous.sunHorizontalPosition ||
			params.sunVerticalOffset != previous.sunVerticalOffset ||
			params.celestialPath != previous.celestialPath ||
			params.cloudiness != previous.cloudiness || params.cloudLayers != previous.cloudLayers ||
			params.cloudScale != previous.cloudScale || params.cloudSizeScale != previous.cloudSizeScale || params.cloudCountScale != previous.cloudCountScale ||
			params.windFactor != previous.windFactor || params.windScale != previous.windScale ||
			params.sunbeamMode != previous.sunbeamMode || params.sunSizeScale != previous.sunSizeScale ||
			params.sunColorPreset != previous.sunColorPreset || params.sunStyle != previous.sunStyle

		previousSunShaftParams = if (canDrawSunLightShafts(params) && showsCelestialBody(params) && sunVisibility(params.dayPhase, params.celestialProgress) > 0f) { params } else { null }

		previousSunShaftWidth = width
		previousSunShaftHeight = height
		previousSunShaftTime = timeSeconds
	}

	/** The sun as a structured atmospheric light source rather than a painted object. */
	private fun drawSun(canvas: Canvas, sun: SunRenderContext) {
		if (sun.visibility <= 0f) {
			return
		}

		val radius = sun.span * SUN_RADIUS_FRACTION * sun.params.sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive)
		val core = sunColor(sun.params.dayPhase, sun.params.sunColorPreset)
		val atmosphere = tile("sunAtmosphere", HALO_SPRITE_SIZE, HALO_SPRITE_SIZE) { buildSunAtmosphereSprite(it, core) }

		val drawsShafts = canDrawSunLightShafts(sun.params)
		val moteStrength = sunlitMoteStrength(sun.params)
		val lensFlare = showsLensFlare(sun.params)
		val cloudSampled = if (drawsShafts || lensFlare || moteStrength > 0f) {
			sampleSunCloudEdgeProfile(sun, radius, drawsShafts)
		} else {
			false
		}

		if (drawsShafts) {
			drawSunLightShafts(canvas, sun, radius, core, cloudSampled)
		}

		if (drawVeiledSun(canvas, sun, radius, atmosphere)) {
			return
		}

		sunlitMotes.draw(canvas, sun.span, sun.centerX, sun.centerY, radius, sun.timeSeconds, moteStrength * sunOpticalTransmission)

		if (lensFlare) {
			drawSunLensFlare(canvas, sun, radius, core)
		}

		if (sun.params.sunStyle == SunStyle.SOFT_GLOW) {
			val glow = tile("softSun", HALO_SPRITE_SIZE, HALO_SPRITE_SIZE) { buildSoftSunSprite(it, core, sun.params) }
			blitSprite(canvas, glow, sun.centerX, sun.centerY, radius * SOFT_SUN_REACH, sunAlpha(255f, sun.visibility))

			return
		}

		if (sun.params.sunStyle == SunStyle.BLINDING_GLARE) {
			blindingGlareSun.draw(
				canvas,
				sun.centerX,
				sun.centerY,
				radius,
				sun.params.dayPhase,
				sun.params.sunColorPreset,
				sun.visibility,
				sun.timeSeconds
			)

			return
		}

		val directRadius = radius * SUN_DIRECT_BODY_SCALE
		if (sun.params.sunStyle == SunStyle.RADIANT && !sun.params.thunder) {
			// The submitted image already contains its bloom, rays, and fixed lens ghosts; only the independent procedural flare above remains optional.
			radiantSun.draw(canvas, sun.centerX, sun.centerY, directRadius * SUN_DIRECT_DISC_SCALE, sun.params, sun.visibility)

			return
		}

		if (sun.params.sunStyle == SunStyle.STARBURST && !sun.params.thunder) {
			val tint = if (sun.params.dayPhase == DayPhase.DAY && sun.params.sunColorPreset == SunColorPreset.NATURAL) {
				Color.WHITE
			} else {
				core
			}

			starburstSun.draw(
				canvas,
				sun.centerX,
				sun.centerY,
				directRadius * SUN_DIRECT_DISC_SCALE,
				tint,
				sunAlpha(255f, sun.visibility),
				sun.timeSeconds,
				softYellow = sun.params.sunColorPreset == SunColorPreset.SOFT_YELLOW
			)

			return
		}

		val halo = tile("sunHalo", HALO_SPRITE_SIZE, HALO_SPRITE_SIZE) { buildHaloSprite(it, core) }
		drawDirectSunGlow(canvas, sun, directRadius, core, halo, atmosphere)

		val disc = tile("sunDisc", SUN_SPRITE_SIZE, SUN_SPRITE_SIZE) { buildSunSprite(it, core, sun.params.sunColorPreset) }

		blitSprite(canvas, disc, sun.centerX, sun.centerY, directRadius / SUN_DISC_MARGIN * SUN_DIRECT_DISC_SCALE, sunAlpha(255f, sun.visibility))
	}

	private fun drawVeiledSun(canvas: Canvas, sun: SunRenderContext, radius: Float, atmosphere: Bitmap): Boolean {
		if (showsDirectSun(sun.params)) {
			return false
		}

		val strength = min(veiledCloudStrength(effectiveOpaqueCloudiness(sun.params)), veiledFogStrength(sun.params.fogDensity))
		blitGlow(canvas, atmosphere, sun.centerX, sun.centerY, radius * (SUN_VEILED_BLOOM_REACH + 0.25f * sun.pulse), sunAlpha(SUN_VEILED_BLOOM_ALPHA * strength, sun.visibility))

		return true
	}

	private fun veiledCloudStrength(cloudiness: Float): Float {
		if (cloudiness <= SUN_VEILED_STRENGTH_START_CLOUDINESS) {
			return 1f
		}

		return lerp(SUN_VEILED_MAX_STRENGTH, SUN_VEILED_MIN_STRENGTH, unlerp(SUN_VEILED_STRENGTH_START_CLOUDINESS, 1f, cloudiness))
	}

	private fun veiledFogStrength(fogDensity: Float): Float {
		if (fogDensity <= 0f) {
			return 1f
		}

		return lerp(SUN_VEILED_MAX_STRENGTH, SUN_VEILED_MIN_STRENGTH, fogDensity.coerceIn(0f, 1f))
	}

	private fun drawOvercastSunTransmission(canvas: Canvas, width: Float, height: Float, centerX: Float, centerY: Float, params: SceneParams, timeSeconds: Float) {
		val span = min(width, height)
		val radius = span * SUN_RADIUS_FRACTION * params.sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive)
		val core = sunColor(params.dayPhase, params.sunColorPreset)
		val atmosphere = tile("sunAtmosphere", HALO_SPRITE_SIZE, HALO_SPRITE_SIZE) { buildSunAtmosphereSprite(it, core) }

		val halo = tile("sunHalo", HALO_SPRITE_SIZE, HALO_SPRITE_SIZE) { buildHaloSprite(it, core) }

		val cover = unlerp(CLOUD_DECK_THRESHOLD, 1f, effectiveOpaqueCloudiness(params))
		val visibility = sunVisibility(params.dayPhase, params.celestialProgress) * params.sunOpacity
		val pulse = 0.97f + 0.03f * sin(timeSeconds * 0.8f)
		val broadAlpha = sunAlpha(lerp(SUN_OVERCAST_TRANSMISSION_MAX_ALPHA, SUN_OVERCAST_TRANSMISSION_MIN_ALPHA, cover), visibility)
		val coreAlpha = sunAlpha(lerp(SUN_OVERCAST_CORE_MAX_ALPHA, SUN_OVERCAST_CORE_MIN_ALPHA, cover), visibility)

		blitGlow(canvas, atmosphere, centerX, centerY, radius * SUN_OVERCAST_TRANSMISSION_REACH * pulse, broadAlpha)
		blitGlow(canvas, halo, centerX, centerY, radius * SUN_OVERCAST_CORE_REACH * pulse, coreAlpha)
	}

	private fun drawDirectSunGlow(canvas: Canvas, sun: SunRenderContext, radius: Float, core: Int, halo: Bitmap, atmosphere: Bitmap) {
		blitGlow(canvas, atmosphere, sun.centerX, sun.centerY, radius * (SUN_BLOOM_FAR + 0.5f * sun.pulse), sunAlpha(SUN_BLOOM_FAR_ALPHA * (0.94f + 0.06f * sun.pulse), sun.visibility))
		drawSunCorona(canvas, sun, radius, core)
		blitGlow(canvas, halo, sun.centerX, sun.centerY, radius * (SUN_BLOOM_NEAR + 0.25f * (1f - sun.pulse)), sunAlpha(SUN_BLOOM_NEAR_ALPHA * (0.94f + 0.06f * sun.pulse), sun.visibility))
	}

	private fun drawSunCorona(canvas: Canvas, sun: SunRenderContext, radius: Float, core: Int) {
		if (sun.params.dayPhase == DayPhase.NIGHT) {
			return
		}

		val warmth = sunCoronaWarmth(sun.params.dayPhase)
		val beams = tile("sunCoronaBeams-${sun.params.dayPhase}", SUN_CORONA_SPRITE_SIZE, SUN_CORONA_SPRITE_SIZE) { buildSunCoronaBeamSprite(it, core, warmth) }

		val corona = tile("sunCorona-${sun.params.dayPhase}", SUN_CORONA_SPRITE_SIZE, SUN_CORONA_SPRITE_SIZE) { buildSunCoronaSprite(it, core, warmth) }

		val scale = sunCoronaScale(sun.params.dayPhase, sun.params.celestialProgress)
		val alpha = sunCoronaAlpha(sun.params.dayPhase, sun.params.celestialProgress)
		val cloudStrength = sunCoronaCloudStrength(effectiveOpaqueCloudiness(sun.params))
		val coronaAlpha = SUN_CORONA_ALPHA * alpha * cloudStrength * (0.92f + 0.08f * sun.pulse)
		val coronaRadius = radius * SUN_CORONA_REACH * scale
		blitCoveredSunSprite(canvas, beams, sun.centerX, sun.centerY, coronaRadius, sunAlpha(coronaAlpha * SUN_CORONA_BEAM_GLOW_ALPHA_SCALE, sun.visibility), glowPaint)
		blitCoveredSunSprite(canvas, corona, sun.centerX, sun.centerY, coronaRadius, sunAlpha(coronaAlpha * SUN_CORONA_COLOR_ALPHA_SCALE, sun.visibility), spritePaint)
		blitCoveredSunSprite(canvas, corona, sun.centerX, sun.centerY, coronaRadius, sunAlpha(coronaAlpha * SUN_CORONA_GLOW_ALPHA_SCALE, sun.visibility), glowPaint)
	}

	private fun sunCoronaScale(dayPhase: DayPhase, celestialProgress: Float) = when (dayPhase) {
		DayPhase.DAY -> 1f
		DayPhase.DAWN -> lerp(SUN_CORONA_DAWN_SCALE, 1f, dawnDaylightStrength(celestialProgress))
		DayPhase.DUSK -> SUN_CORONA_DUSK_SCALE
		DayPhase.NIGHT -> 0f
	}

	private fun sunCoronaAlpha(dayPhase: DayPhase, celestialProgress: Float) = when (dayPhase) {
		DayPhase.DAY -> 1f
		DayPhase.DAWN -> lerp(SUN_CORONA_DAWN_ALPHA, 1f, dawnDaylightStrength(celestialProgress))
		DayPhase.DUSK -> SUN_CORONA_DUSK_ALPHA
		DayPhase.NIGHT -> 0f
	}

	private fun sunCoronaWarmth(dayPhase: DayPhase) = when (dayPhase) {
		DayPhase.DAY -> SUN_CORONA_DAY_WARMTH
		DayPhase.DAWN, DayPhase.DUSK -> SUN_CORONA_TWILIGHT_WARMTH
		DayPhase.NIGHT -> 0f
	}

	private fun sunCoronaCloudStrength(cloudiness: Float) = lerp(1f, SUN_CORONA_CLOUD_MIN_STRENGTH, unlerp(SUN_CORONA_FADE_START_CLOUDINESS, DIRECT_SUN_MAX_CLOUDINESS, cloudiness))

	private fun drawSunLensFlare(canvas: Canvas, sun: SunRenderContext, radius: Float, core: Int) {
		val visibility = sun.visibility * sunOpticalTransmission
		if (visibility <= 0f) {
			return
		}

		val motionX = if (sun.params.lensFlareMotionEnabled && lensFlareOffsetX.isFinite()) {
			lensFlareOffsetX.coerceIn(-1f, 1f)
		} else {
			0f
		}

		val motionY = if (sun.params.lensFlareMotionEnabled && lensFlareOffsetY.isFinite()) {
			lensFlareOffsetY.coerceIn(-1f, 1f)
		} else {
			0f
		}

		val displacementX = motionX * sun.span * LENS_FLARE_MOTION_MAX_SHIFT
		val displacementY = motionY * sun.span * LENS_FLARE_MOTION_MAX_SHIFT
		val opticalCenterX = sun.width / 2f + displacementX
		val opticalCenterY = sun.height / 2f + displacementY
		val axisX = opticalCenterX - sun.centerX
		val axisY = opticalCenterY - sun.centerY
		val softGlow = sun.params.sunStyle == SunStyle.SOFT_GLOW || sun.params.sunStyle == SunStyle.BLINDING_GLARE
		if (!softGlow) {
			val haloCenterX = sun.centerX + axisX * SUN_LENS_HALO_AXIS_OFFSET
			val haloCenterY = sun.centerY + axisY * SUN_LENS_HALO_AXIS_OFFSET
			val haloAlphaScale = if (sun.params.sunStyle == SunStyle.RADIANT && !sun.params.thunder) {
				RADIANT_LENS_HALO_ALPHA_SCALE
			} else {
				1f
			}

			val haloPhaseStrength = lensHaloPhaseStrength(sun.params.dayPhase, sun.params.celestialProgress) * haloAlphaScale
			val lensHalo = tile("sunLensHalo-reference", HALO_SPRITE_SIZE, HALO_SPRITE_SIZE) { buildLensHaloSprite(it) }
			val lensHaloAlpha = SUN_LENS_HALO_ALPHA * haloPhaseStrength
			blitCoveredSunSprite(canvas, lensHalo, haloCenterX, haloCenterY, radius * SUN_LENS_HALO_REACH, sunAlpha(lensHaloAlpha, visibility), glowPaint)
		}

		val rainbowCenterX = sun.centerX + displacementX * LENS_FLARE_RAINBOW_SHIFT_FACTOR
		val rainbowCenterY = sun.centerY + displacementY * LENS_FLARE_RAINBOW_SHIFT_FACTOR
		rainbow.draw(canvas, rainbowCenterX, rainbowCenterY, sun.params.dayPhase, visibility, sun.params.rainbowSizeScale)

		if (!softGlow) {
			val streak = tile("sunStreak", SUN_STREAK_SPRITE_WIDTH, SUN_STREAK_SPRITE_HEIGHT) { buildSunStreakSprite(it, core) }
			val streakHalfWidth = radius * SUN_STREAK_REACH
			blitGlowRect(canvas, streak, sun.centerX, sun.centerY, streakHalfWidth, streakHalfWidth * SUN_STREAK_ASPECT, sunAlpha(SUN_STREAK_ALPHA * (0.9f + 0.1f * sun.pulse), visibility))
		}

		val ghosts = if (softGlow) { SOFT_SUN_GHOSTS } else { LENS_GHOSTS }
		// Keep the complete train above the lower quarter while preserving its optical axis and relative spacing.
		val lastGhost = ghosts.last()
		val ghostRadius = if (softGlow) {
			min(radius, sun.height * SOFT_GHOST_MAX_HEIGHT_FRACTION / lastGhost.scale)
		} else {
			radius
		}

		val limit = sun.height * LENS_GHOST_MAX_HEIGHT_FRACTION
		val pivot = if (axisY < 0f) { 1f } else { 0f }
		val pivotY = if (axisY < 0f) { opticalCenterY } else { sun.centerY }
		var ghostAxisScale = 1f
		for (index in ghosts.indices) {
			val ghost = ghosts[index]
			val drop = axisY * (ghost.distance - pivot)
			val room = limit - pivotY - ghostRadius * ghost.scale
			if (drop > room && drop > 0f) {
				ghostAxisScale = min(ghostAxisScale, (room / drop).coerceAtLeast(0f))
			}
		}

		for (index in ghosts.indices) {
			val ghost = ghosts[index]
			val distance = pivot + (ghost.distance - pivot) * ghostAxisScale
			val centerX = sun.centerX + axisX * distance
			val centerY = sun.centerY + axisY * distance
			val sprite = tile(ghost.spriteKey, HALO_SPRITE_SIZE, HALO_SPRITE_SIZE) {
				if (ghost.soft) {
					buildSoftSunGhostSprite(it, ghost.tint)
				} else {
					buildLensGhostSprite(it, ghost.tint)
				}
			}

			blitGlow(canvas, sprite, centerX, centerY, ghostRadius * ghost.scale, sunAlpha(ghost.strength * 255f, visibility))
		}
	}

	private fun drawOvercastCeiling(canvas: Canvas, width: Float, height: Float, params: SceneParams, strength: Float) {
		val ceiling = overcastBrightnessTint(overcastCeiling(params.dayPhase), params.skyBrightnessScale)
		paint.style = Paint.Style.FILL
		val ceilingAlpha = (190f * strength * params.cloudScale).roundToInt()
			.coerceIn(0, 255)

		paint.shader = LinearGradient(
			0f,
			0f,
			0f,
			height * 0.6f,
			withAlpha(ceiling, ceilingAlpha),
			withAlpha(ceiling, 0),
			Shader.TileMode.CLAMP
		)

		canvas.drawRect(0f, 0f, width, height * 0.6f, paint)

		paint.shader = null
	}

	private fun lakeCloudReadinessMask(): Int {
		var mask = 0
		if (farOvercastBankDelegate.isInitialized()) {
			mask = mask or 1
		}

		if (supportOvercastBankDelegate.isInitialized()) {
			mask = mask or 2
		}

		if (heroOvercastBankDelegate.isInitialized()) {
			mask = mask or 4
		}

		if (cirrusLayerDelegates.all { it.isInitialized() }) {
			mask = mask or 8
		}

		if (stormCloudPrototype.isReady()) {
			mask = mask or 16
		}

		if (rearCumulusBankDelegate.isInitialized()) {
			mask = mask or 32
		}

		return mask
	}

	private fun hasReflectedClouds(params: SceneParams, observedCover: Float, renderedCover: Float): Boolean {
		if (effectiveHighCloudiness(params) > CIRRUS_CLOUD_FLOOR && params.cloudScale > 0f) {
			return true
		}

		val cover = minOf(observedCover, renderedCover)
		if (params.precipitation == null && renderedCover > SCATTERED_CLOUD_FLOOR && cover <= CLOUD_DECK_THRESHOLD) {
			return true
		}

		return shouldDrawOvercastBanks(cover, params.fogDensity, params.precipitation != null)
	}

	private fun drawLowCloudDecks(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float, observedCover: Float, renderedCover: Float, collectRainBoundary: Boolean = true) {
		val cover = minOf(observedCover, renderedCover)
		if (params.precipitation == null && renderedCover > SCATTERED_CLOUD_FLOOR && cover <= CLOUD_DECK_THRESHOLD) {
			drawScatteredClouds(canvas, width, height, params, timeSeconds)
		}

		if (shouldDrawOvercastBanks(cover, params.fogDensity, params.precipitation != null)) {
			drawCloudDrift(canvas, width, height, params, timeSeconds, collectRainBoundary)
		}
	}

	/**
	 * Dedicated stratocumulus banks overlap into an overcast ceiling: a soft far veil, a middle support mass, one screen-dominant hero mass, and a low bridge veil.
	 * The sources already carry overcast morphology and internal shading, so runtime work is limited to scale, tint, opacity, and drift.
	 */
	private fun drawCloudDrift(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float, collectRainBoundary: Boolean) {
		if (!farOvercastBankDelegate.isInitialized() || !supportOvercastBankDelegate.isInitialized() || !heroOvercastBankDelegate.isInitialized()) {
			return
		}

		val base = overcastBankTint(params)
		val color = when {
			params.thunder -> darken(base, 0.72f)
			params.precipitation?.kind == PrecipitationKind.SNOW -> lighten(base, 0.12f)
			else -> base
		}

		val precipitationBoundary = if (collectRainBoundary && params.precipitation != null) { rainCloudClip.boundary } else { null }
		if (stormCloudPrototype.draw(canvas, width, height, params, timeSeconds, color, cloudGradeFor(params), precipitationBoundary)) {
			return
		}

		val surge = width * 0.006f * params.windFactor * params.windScale
		val drift = surge * (0.6f * sin(timeSeconds * 0.19f) + 0.4f * sin(timeSeconds * 0.47f))
		val bobAmplitude = height * 0.006f * params.windScale
		val bob = bobAmplitude * (0.65f * sin(timeSeconds * 0.4f) + 0.35f * sin(timeSeconds * 1.07f))
		val swell = 0.96f + 0.04f * (0.7f * sin(timeSeconds * 0.55f) + 0.3f * sin(timeSeconds * 1.31f))

		val farPeriod = width * OVERCAST_FAR_VIEWPORTS
		val supportPeriod = width * OVERCAST_SUPPORT_VIEWPORTS
		val heroPeriod = width * OVERCAST_HERO_VIEWPORTS
		val bridgePeriod = width * OVERCAST_BRIDGE_VIEWPORTS
		val farOffset = wrapOffset(timeSeconds * width * (0.003f + params.windFactor * 0.006f) * params.windScale + drift * 0.35f - width * 0.22f, farPeriod)
		val supportOffset = wrapOffset(timeSeconds * width * (0.006f + params.windFactor * 0.011f) * params.windScale + drift * 0.75f - width * 0.67f, supportPeriod)
		val heroOffset = wrapOffset(timeSeconds * width * (0.009f + params.windFactor * 0.017f) * params.windScale + drift * 1.25f - width * 0.16f, heroPeriod)
		val bridgeOffset = wrapOffset(timeSeconds * width * (0.004f + params.windFactor * 0.008f) * params.windScale + drift * 0.55f - width * 0.91f, bridgePeriod)
		val farHeight = overcastBankHeight(width, height, OVERCAST_FAR_VIEWPORTS, OVERCAST_FAR_HEIGHT_SCALE)
		val supportHeight = overcastBankHeight(width, height, OVERCAST_SUPPORT_VIEWPORTS, OVERCAST_SUPPORT_HEIGHT_SCALE)
		val heroHeight = overcastBankHeight(width, height, OVERCAST_HERO_VIEWPORTS, OVERCAST_HERO_HEIGHT_SCALE)
		val bridgeHeight = overcastBankHeight(width, height, OVERCAST_BRIDGE_VIEWPORTS, OVERCAST_BRIDGE_HEIGHT_SCALE)
		val farAlpha = (255f * 0.46f * params.cloudScale).roundToInt()
		val supportAlpha = (255f * 0.72f * params.cloudScale).roundToInt()
		val heroAlpha = (255f * 0.88f * params.cloudScale * swell).roundToInt()
		val bridgeAlpha = (255f * 0.50f * params.cloudScale).roundToInt()

		val overcastGrade = cloudGradeFor(params)
		val snowLift = if (params.precipitation?.kind == PrecipitationKind.SNOW) { height * SNOW_CLOUD_LIFT_FRACTION } else { 0f }

		farOvercastBank.draw(canvas, cloudDrawGeometry.configure(width, farHeight, farOffset, cloudFormationTop(width, height, OVERCAST_FAR_TOP) + bob * 0.25f - snowLift, OVERCAST_FAR_VIEWPORTS), darken(color, 0.96f), farAlpha, overcastGrade, contrast = params.cloudContrastScale, precipitationBoundary = precipitationBoundary)
		supportOvercastBank.draw(canvas, cloudDrawGeometry.configure(width, supportHeight, supportOffset, cloudFormationTop(width, height, OVERCAST_SUPPORT_TOP) - bob * 0.35f - snowLift, OVERCAST_SUPPORT_VIEWPORTS), darken(color, 0.94f), supportAlpha, overcastGrade, contrast = params.cloudContrastScale, precipitationBoundary = precipitationBoundary)
		heroOvercastBank.draw(canvas, cloudDrawGeometry.configure(width, heroHeight, heroOffset, cloudFormationTop(width, height, OVERCAST_HERO_TOP) - bob - snowLift, OVERCAST_HERO_VIEWPORTS), color, heroAlpha, overcastGrade, contrast = params.cloudContrastScale, precipitationBoundary = precipitationBoundary)
		farOvercastBank.draw(canvas, cloudDrawGeometry.configure(width, bridgeHeight, bridgeOffset, cloudFormationTop(width, height, OVERCAST_BRIDGE_TOP) + bob * 0.45f - snowLift, OVERCAST_BRIDGE_VIEWPORTS), darken(color, 0.91f), bridgeAlpha, overcastGrade, contrast = params.cloudContrastScale)
	}

	/**
	 * A configurable flock of staggered wing glyphs with phase-offset wingbeats and a light vertical bob.
	 * The shared animation clock drives both natural and explicit appearance intervals without background timers.
	 * Drawn behind the cloud sheets for depth.
	 */
	private fun drawBirds(canvas: Canvas, width: Float, height: Float, timeSeconds: Float, params: SceneParams, sunHeight: Float) {
		if (!birdFrame.sample(timeSeconds, params.birdFlockSize, params.birdAppearanceInterval)) {
			return
		}

		val slot = birdFrame.slot
		val direction = birdFrame.direction
		val flockSize = birdFrame.flockSize
		val originalY = height * birdFrame.heightFraction
		val visibility = if (params.sunVisible && params.sunStyle != SunStyle.EDGE_RAYS) {
			sunVisibility(params.dayPhase, params.celestialProgress)
		} else {
			0f
		}

		val radius = if (visibility > 0f) {
			min(width, height) * SUN_RADIUS_FRACTION * params.sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive)
		} else {
			0f
		}

		val wing = width * 0.011f
		val lowerY = (height * sunHeight + radius + wing).coerceAtMost(height - wing)
		val passesBelow = visibility > 0f && (params.celestialPath == CelestialPath.TOP_EDGE_ARC || birdFrame.passesBelowSun(sunHeight, params.sunVerticalOffset, (radius + wing) / height))
		val avoidance = if (passesBelow) { (visibility / 0.1f).coerceIn(0f, 1f) } else { 0f }
		val lowerFlight = if (avoidance > 0f) {
			val clearance = height * 0.03f + width * 0.008f
			val belowSun = (height * sunHeight + radius + clearance).coerceAtMost(height * 0.85f)
			val transition = ((sunHeight - 0.20f) / 0.06f).coerceIn(0f, 1f)
			lerp(originalY, maxOf(originalY, belowSun), avoidance * transition * transition * (3f - 2f * transition))
		} else {
			originalY
		}

		val baseY = lowerFlight
		val span = width * (1.2f + (flockSize - 1) * 0.045f)
		val leadX = if (direction > 0f) {
			-width * 0.1f + span * birdFrame.progress
		} else {
			width * 1.1f - span * birdFrame.progress
		}

		val sunX = width * celestialXFraction(params)
		paint.style = Paint.Style.STROKE
		paint.strokeCap = Paint.Cap.ROUND
		paint.strokeJoin = Paint.Join.ROUND
		paint.strokeWidth = wing * 0.22f
		paint.color = birdColor(params.dayPhase)

		repeat(flockSize) { j ->
			val trailing = j * width * 0.045f * direction
			val x = leadX - trailing
			val lateral = laneFraction(j, slot) - 0.5f
			val flightY = baseY + lateral * height * 0.05f + sin(timeSeconds * 1.3f + j * 1.7f) * height * 0.004f
			val y = if (avoidance > 0f) {
				val distance = abs(x - sunX)
				val nearSun = (1f - (distance - radius - wing) / (width * 0.12f)).coerceIn(0f, 1f)
				val detour = nearSun * nearSun * (3f - 2f * nearSun)
				lerp(flightY, maxOf(flightY, lowerY), detour * avoidance)
			} else {
				flightY
			}

			// The wingtips swing above and below the body, offset per bird, so the flock never flaps in unison.
			val flap = sin(timeSeconds * 9f + j * 2.1f) * wing * 0.55f
			birdPath.reset()
			birdPath.moveTo(x - wing, y - flap)
			birdPath.quadTo(x - wing * 0.35f, y + wing * 0.18f, x, y)
			birdPath.quadTo(x + wing * 0.35f, y + wing * 0.18f, x + wing, y - flap)
			canvas.drawPath(birdPath, paint)
		}

		paint.style = Paint.Style.FILL
	}

	private fun drawCirrus(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		if (cirrusLayerDelegates.any { !it.isInitialized() }) {
			return
		}

		val highCloudiness = effectiveHighCloudiness(params)
		if (highCloudiness <= CIRRUS_CLOUD_FLOOR || params.cloudScale <= 0f) {
			return
		}

		val coverage = ((highCloudiness - CIRRUS_CLOUD_FLOOR) / (1f - CIRRUS_CLOUD_FLOOR)).coerceIn(0f, 1f)
		val populationProgress = coverage * cirrusLayerDelegates.size
		val fullPopulations = populationProgress.toInt().coerceAtMost(cirrusLayerDelegates.size)
		val partialPopulation = populationProgress - fullPopulations
		val deckHeight = if (width < height) {
			height * CIRRUS_PORTRAIT_HEIGHT
		} else {
			height * CIRRUS_LANDSCAPE_HEIGHT
		}

		val offset = cumulusOffset(
			width,
			params,
			timeSeconds,
			CIRRUS_BASE_SPEED + params.windFactor * CIRRUS_WIND_SPEED,
			CIRRUS_GUST_SCALE,
			CIRRUS_PHASE,
			CIRRUS_VIEWPORTS
		)

		val geometry = cloudDrawGeometry.configure(
			width,
			deckHeight,
			offset,
			height * CIRRUS_TOP,
			CIRRUS_VIEWPORTS
		)

		val tint = cirrusTint(params.dayPhase)
		val alpha = (CIRRUS_ALPHA * params.cloudScale).roundToInt().coerceIn(0, 255)

		for (index in 0 until fullPopulations) {
			cirrusLayerDelegates[index].value.draw(
				canvas,
				geometry,
				tint,
				alpha,
				CloudColorGrade.IDENTITY,
				contrast = params.cloudContrastScale
			)
		}

		if (fullPopulations < cirrusLayerDelegates.size && partialPopulation > 0f) {
			val partialAlpha = (alpha * partialPopulation).roundToInt()

			cirrusLayerDelegates[fullPopulations].value.draw(
				canvas,
				geometry,
				tint,
				partialAlpha,
				CloudColorGrade.IDENTITY,
				contrast = params.cloudContrastScale
			)
		}
	}

	/**
	 * The clear-sky deck: fair-weather cumulus over blue, rather than a veil whose opacity stands in for how much cloud there is.
	 * Coverage lives in sparse, scattered, partly cloudy and broken placement populations, while CloudLayer rotates through multiple morphology variants inside each population.
	 * A far deck of smaller, hazier masses sits lower toward the horizon, one broad support bank bridges the cloudier clear-sky range, and the near deck of full-size masses rides above it.
	 */
	internal fun cloudGradeFor(params: SceneParams): CloudColorGrade =
		if (params.precipitation != null || params.thunder || params.fogDensity >= DENSE_FOG_CLOUD_CUTOFF) {
			CloudColorGrade.IDENTITY
		} else if (params.dayPhase == previousGradePhase && params.celestialProgress == previousGradeProgress) {
			cloudGrade
		} else {
			cloudColorGradeFor(params.dayPhase, params.celestialProgress)
		}

	private fun drawScatteredClouds(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		val lowCloudiness = effectiveLowCloudiness(params)
		val midCloudiness = effectiveMidCloudiness(params)
		val lowCoverage = scatteredCloudCoverage(lowCloudiness)
		val midCoverage = scatteredCloudCoverage(midCloudiness)
		val cloudTop = scatteredCloudTop(width, height)
		val nearState = if (lowCloudiness > SCATTERED_CLOUD_FLOOR) {
			nearCumulusState(width, height, params, timeSeconds, lowCoverage)
		} else {
			null
		}

		val castShadow = nearState?.let { cumulusCastShadow(width, height, params, timeSeconds, cloudTop, it) }

		val grade = cloudGradeFor(params)

		drawSunVeil(canvas, width, height, params)
		if (midCloudiness > SCATTERED_CLOUD_FLOOR) {
			drawFarCumulus(canvas, width, height, params, timeSeconds, midCoverage, cloudTop, castShadow, grade)
		}

		if (nearState != null) {
			drawRearCumulusBank(canvas, width, height, params, timeSeconds, grade)
			drawPartlyCloudBank(canvas, width, height, params, timeSeconds, grade)
			drawNearCumulus(canvas, width, params, cloudTop, nearState, grade)
		}
	}

	private fun scatteredCloudCoverage(cloudiness: Float) =
		((cloudiness - SCATTERED_CLOUD_FLOOR) / (CLOUD_DECK_THRESHOLD - SCATTERED_CLOUD_FLOOR)).coerceIn(0f, 1f)

	/** Where the clear-sky decks may start; clouds are allowed to cross the sun and naturally occlude the light drawn behind them. */
	private fun scatteredCloudTop(width: Float, height: Float): Float {
		val topFraction = if (width < height) {
			0.10f
		} else {
			0.08f
		}

		return cloudFormationTop(width, height, topFraction)
	}

	/** Lift cloud formations without moving the sky or scenery; drawing and light sampling share the same translation. */
	private fun cloudFormationTop(width: Float, height: Float, topFraction: Float): Float {
		val lift = if (width < height) {
			CLOUD_FORMATION_PORTRAIT_LIFT
		} else {
			CLOUD_FORMATION_LANDSCAPE_LIFT
		}

		return height * (topFraction - lift)
	}

	/** The pale wash the sun throws onto the air around it; drawn under the decks so a cloud crossing it still reads as solid. */
	private fun drawSunVeil(canvas: Canvas, width: Float, height: Float, params: SceneParams) {
		if (!showsSunVeil(params)) {
			return
		}

		val veilStrength = (255f * 0.22f * (effectiveOpaqueCloudiness(params) / 0.55f) * params.cloudScale).coerceIn(0f, 255f)
		val veilAlpha = (veilStrength * params.sunOpacity).roundToInt()
		if (veilAlpha <= 0) {
			return
		}

		val veilTint = if (params.sunColorPreset == SunColorPreset.NATURAL) {
			when (params.dayPhase) {
				DayPhase.DAY -> Color.rgb(215, 228, 245)
				DayPhase.DAWN -> Color.rgb(240, 220, 225)
				DayPhase.DUSK -> Color.rgb(230, 205, 215)
				DayPhase.NIGHT -> Color.rgb(64, 72, 90)
			}
		} else {
			sunColor(params.dayPhase, params.sunColorPreset)
		}

		val atmosphere = tile("sunVeil-${params.dayPhase}-${params.sunColorPreset}", HALO_SPRITE_SIZE, HALO_SPRITE_SIZE) { buildSunAtmosphereSprite(it, veilTint) }

		blitSprite(
			canvas,
			atmosphere,
			width * celestialXFraction(params),
			height * celestialYFraction(params, width, height),
			min(width, height) * SUN_RADIUS_FRACTION * params.sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive) * SUN_CUMULUS_VEIL_REACH,
			veilAlpha
		)
	}

	private fun nearCumulusState(width: Float, height: Float, params: SceneParams, timeSeconds: Float, coverage: Float): NearCumulusState {
		val deckHeight = if (width < height) {
			height * 0.46f
		} else {
			height * 0.40f
		}

		val step = nearCumulusStep(coverage)
		val lower = step.toInt().coerceAtMost(cumulusSteps.size - 1)
		val upper = lower + 1
		val blend = step - lower
		val alpha = (CUMULUS_NEAR_ALPHA * params.cloudScale).roundToInt().coerceIn(0, 255)
		val growth = nearCumulusGrowthAlpha(upper, blend, params.cloudScale)

		return NearCumulusState(
			deckHeight = deckHeight,
			offset = cumulusOffset(width, params, timeSeconds, 0.008f + params.windFactor * 0.016f, 1.5f, 0.78f, CLOUD_TEXTURE_VIEWPORTS),
			lower = lower,
			upper = upper,
			alpha = alpha,
			growth = growth
		)
	}

	private fun nearCumulusStep(coverage: Float): Float {
		val step = (coverage * 3f).coerceAtMost(CUMULUS_PARTLY_INDEX.toFloat())

		// Keep the first half of the sparse interval clear of the incoming scattered population.
		return if (step < 1f) { unlerp(0.5f, 1f, step) } else { step }
	}

	private fun nearCumulusGrowthAlpha(upperIndex: Int, blend: Float, cloudScale: Float): Int {
		if (upperIndex >= cumulusSteps.size || blend < CUMULUS_BLEND_FLOOR) {
			return 0
		}

		return (CUMULUS_NEAR_ALPHA * blend * cloudScale).roundToInt().coerceIn(0, 255)
	}

	/**
	 * Samples the upper deck along the incoming light direction, then lets the far deck darken only the lower cloud sprites whose projected points are covered.
	 * This keeps cast shadows on cloud material instead of painting translated silhouettes into the blue sky.
	 */
	private fun cumulusCastShadow(width: Float, height: Float, params: SceneParams, timeSeconds: Float, cloudTop: Float, nearState: NearCumulusState): CloudLayer.CumulusShadow? {
		val strength = cumulusCastShadowStrength(params)
		if (strength <= 0f) {
			return null
		}

		val sizeScale = cloudSizeScale(params)
		val lower = cumulusShadowSampler(width, cloudTop, nearState, nearState.lower, nearState.alpha, sizeScale)
		val upper = cumulusShadowSampler(width, cloudTop, nearState, nearState.upper, nearState.growth, sizeScale)
		if (lower == null && upper == null) {
			return null
		}

		val rearAlpha = rearCumulusBankAlpha(params)
		val rearGeometry = rearCumulusBankGeometry(width, height, params, timeSeconds, rearAlpha)
		val rear = if (rearGeometry != null) { rearCumulusBank } else { null }

		val sunX = if (params.sunVisible && params.sunStyle == SunStyle.EDGE_RAYS) {
			edgeRaySourceX(edgeRayProgress(params))
		} else {
			celestialXFraction(params)
		}

		return CloudLayer.CumulusShadow(
			lower = lower,
			upper = upper,
			sourceOffsetX = width * (sunX - 0.5f) * CUMULUS_CAST_SHADOW_HORIZONTAL_PROJECTION,
			sourceOffsetY = cumulusCastShadowOffsetY(width, height),
			strength = strength,
			rear = rear,
			rearGeometry = rearGeometry,
			rearAlpha = rearAlpha
		)
	}

	private fun cumulusCastShadowStrength(params: SceneParams) = when (params.dayPhase) {
		DayPhase.DAY -> CUMULUS_CAST_SHADOW_DAY_STRENGTH
		DayPhase.DAWN -> CUMULUS_CAST_SHADOW_TWILIGHT_STRENGTH
		DayPhase.DUSK -> CUMULUS_CAST_SHADOW_TWILIGHT_STRENGTH * sunVisibility(params.dayPhase, params.celestialProgress)
		DayPhase.NIGHT -> 0f
	}

	private fun cumulusShadowSampler(
		width: Float,
		cloudTop: Float,
		nearState: NearCumulusState,
		index: Int,
		alpha: Int,
		sizeScale: Float
	): CloudLayer.OpacitySampler? {
		if (index !in cumulusSteps.indices || alpha <= 0) {
			return null
		}

		return cumulusSteps[index].value.opacitySampler(
			width,
			nearState.deckHeight,
			nearState.offset,
			cloudTop,
			alpha,
			sizeScale
		)
	}

	private fun cumulusCastShadowOffsetY(width: Float, height: Float): Float {
		val fraction = if (width < height) {
			CUMULUS_CAST_SHADOW_SOURCE_Y_PORTRAIT
		} else {
			CUMULUS_CAST_SHADOW_SOURCE_Y_LANDSCAPE
		}

		return -height * fraction
	}

	/**
	 * The distant deck: one texture at a shorter repeat span, so its masses come out smaller, sitting lower and closer to the horizon.
	 * Distance is carried by haze and size, while far-cloud opacity stays subdued in sparse skies and strengthens toward the cloudier end of the clear-sky range.
	 * Projected opacity from the upper deck selectively shades clouds that sit in its light path.
	 */
	private fun drawFarCumulus(
		canvas: Canvas,
		width: Float,
		height: Float,
		params: SceneParams,
		timeSeconds: Float,
		coverage: Float,
		cloudTop: Float,
		castShadow: CloudLayer.CumulusShadow?,
		grade: CloudColorGrade = cloudGradeFor(params)
	) {
		val isPortrait = width < height
		val tint = lerpColor(cumulusTint(params.dayPhase, params.celestialProgress), cachedSkyGradient(params).topColor, CUMULUS_FAR_HAZE)
		val farCoverage = coverage * coverage
		val alpha = ((CUMULUS_FAR_MIN_ALPHA + CUMULUS_FAR_ALPHA_RANGE * farCoverage) * params.cloudScale).roundToInt().coerceIn(0, 255)
		val drop = if (isPortrait) {
			height * 0.22f
		} else {
			height * 0.18f
		}

		val deckHeight = if (isPortrait) {
			height * 0.34f
		} else {
			height * 0.30f
		}

		val geometry = cloudDrawGeometry.configure(
			width,
			deckHeight,
			cumulusOffset(width, params, timeSeconds, 0.004f + params.windFactor * 0.008f, 1f, 0.34f, CUMULUS_FAR_VIEWPORTS),
			cloudTop + drop,
			CUMULUS_FAR_VIEWPORTS,
			cloudSizeScale(params)
		)

		farCumulusDeck.draw(canvas, geometry, tint, alpha, grade, shadow = castShadow, contrast = params.cloudContrastScale)
	}

	private fun rearCumulusBankAlpha(params: SceneParams): Int {
		val weight = unlerp(PARTLY_BANK_START_COVERAGE, PARTLY_BANK_FULL_COVERAGE, effectiveLowCloudiness(params))

		return (CUMULUS_NEAR_ALPHA * 0.92f * weight * params.cloudScale).roundToInt().coerceIn(0, 255)
	}

	private fun rearCumulusBankGeometry(width: Float, height: Float, params: SceneParams, timeSeconds: Float, alpha: Int): CloudDrawGeometry? {
		if (alpha <= 0 || !rearCumulusBankDelegate.isInitialized()) {
			return null
		}

		val deckHeight = if (width < height) { height * 0.46f } else { height * 0.40f }
		val basis = min(width, deckHeight * 0.48f / 0.319f)
		val sizeScale = cloudSizeScale(params)
		val viewports = basis * (16f / 9f) / width
		val period = width * viewports
		val offset = cumulusOffset(width, params, timeSeconds, 0.0053f + params.windFactor * 0.0107f, 0.83f, 0f, viewports) + width * 0.5f - period * 0.5f
		val bankHeight = basis * (7f / 6f) * sizeScale
		val centerY = scatteredCloudTop(width, height) + deckHeight * 0.715f

		return rearCloudGeometry.configure(width, bankHeight, offset, centerY - bankHeight * 0.5f, viewports, sizeScale)
	}

	internal fun drawRearCumulusBank(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float, grade: CloudColorGrade = cloudGradeFor(params)) {
		val alpha = rearCumulusBankAlpha(params)
		val geometry = rearCumulusBankGeometry(width, height, params, timeSeconds, alpha) ?: return
		rearCumulusBank.draw(canvas, geometry, cumulusTint(params.dayPhase, params.celestialProgress), alpha, grade, contrast = params.cloudContrastScale)
	}

	/**
	 * This broad support bank stays faint only in the final 70-75% interval before overcast.
	 * Distinct textured cumulus carry the visible cloud mass, leaving genuine blue gaps.
	 * Visible drawing and lunar occlusion must use identical alpha.
	 */
	internal fun partlyCloudBankAlpha(params: SceneParams): Int {
		val weight = unlerp(PARTLY_BANK_START_COVERAGE, PARTLY_BANK_FULL_COVERAGE, effectiveLowCloudiness(params))

		return (255f * PARTLY_BANK_ALPHA * weight * params.cloudScale).roundToInt().coerceIn(0, 255)
	}

	internal fun drawPartlyCloudBank(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float, grade: CloudColorGrade = cloudGradeFor(params)) {
		if (!heroOvercastBankDelegate.isInitialized()) {
			return
		}

		val alpha = partlyCloudBankAlpha(params)
		if (alpha <= 0) {
			return
		}

		val period = width * PARTLY_BANK_VIEWPORTS
		val surge = width * 0.004f * params.windFactor * params.windScale
		val drift = surge * (0.6f * sin(timeSeconds * 0.19f) + 0.4f * sin(timeSeconds * 0.47f))
		val offset = wrapOffset(timeSeconds * width * (0.0045f + params.windFactor * 0.009f) * params.windScale + drift * 0.60f - width * PARTLY_BANK_PHASE, period)
		val bankHeight = overcastBankHeight(width, height, PARTLY_BANK_VIEWPORTS, PARTLY_BANK_HEIGHT_SCALE)
		val tint = lerpColor(cumulusTint(params.dayPhase, params.celestialProgress), cachedSkyGradient(params).topColor, PARTLY_BANK_HAZE)

		heroOvercastBank.draw(
			canvas,
			cloudDrawGeometry.configure(width, bankHeight, offset, cloudFormationTop(width, height, PARTLY_BANK_TOP), PARTLY_BANK_VIEWPORTS),
			tint,
			alpha,
			grade,
			contrast = params.cloudContrastScale
		)
	}

	/**
	 * The near deck: full-size masses at the coverage the weather asks for.
	 * The next population grows over the current one without reducing the opacity of the existing masses.
	 */
	private fun drawNearCumulus(canvas: Canvas, width: Float, params: SceneParams, cloudTop: Float, state: NearCumulusState, grade: CloudColorGrade = cloudGradeFor(params)) {
		val tint = cumulusTint(params.dayPhase, params.celestialProgress)
		val geometry = cloudDrawGeometry.configure(width, state.deckHeight, state.offset, cloudTop, sizeScale = cloudSizeScale(params))
		cumulusSteps[state.lower].value.draw(canvas, geometry, tint, state.alpha, grade, contrast = params.cloudContrastScale)

		if (state.upper < cumulusSteps.size && state.growth > 0) {
			cumulusSteps[state.upper].value.draw(canvas, geometry, tint, state.growth, grade, contrast = params.cloudContrastScale)
		}
	}

	private data class NearCumulusState(
		val deckHeight: Float,
		val offset: Float,
		val lower: Int,
		val upper: Int,
		val alpha: Int,
		val growth: Int
	)

	/** A deck's horizontal position: a steady drift at its own speed plus a shared gust, wrapped to that deck's own repeat span. */
	private fun cumulusOffset(width: Float, params: SceneParams, timeSeconds: Float, speed: Float, gust: Float, phase: Float, viewports: Float): Float {
		val surge = width * 0.004f * params.windFactor * params.windScale
		val drift = surge * (0.6f * sin(timeSeconds * 0.19f) + 0.4f * sin(timeSeconds * 0.47f))

		return wrapOffset(timeSeconds * width * speed * params.windScale + drift * gust - width * phase, width * viewports)
	}

	/** Cached low, elongated veils: fog texture without recognizable cloud silhouettes. */
	private fun buildFogVeilTile(canvas: Canvas, width: Float, height: Float, color: Int, alpha: Int, seed: Long, near: Boolean) {
		val blur = if (near) {
			height * 0.055f
		} else {
			height * 0.075f
		}

		val brush = Paint(Paint.ANTI_ALIAS_FLAG)
		brush.style = Paint.Style.FILL
		brush.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
		val bounds = RectF()
		val random = Random(seed)
		val count = if (near) {
			10
		} else {
			13
		}

		val horizontalSpan = min(width, height * 1.6f)

		repeat(count) {
			val centerX = random.nextFloat(width)
			val centerY = if (near) {
				height * random.nextFloat(0.42f, 0.90f)
			} else {
				height * random.nextFloat(0.10f, 0.64f)
			}

			val radiusX = if (near) {
				horizontalSpan * random.nextFloat(0.18f, 0.34f)
			} else {
				horizontalSpan * random.nextFloat(0.14f, 0.28f)
			}

			val radiusY = if (near) {
				height * random.nextFloat(0.04f, 0.085f)
			} else {
				height * random.nextFloat(0.03f, 0.07f)
			}

			brush.color = withAlpha(color, (alpha * random.nextFloat(0.55f, 1f)).roundToInt())

			wrapX(width, centerX, radiusX + blur * 1.5f) { x ->
				bounds.set(x - radiusX, centerY - radiusY, x + radiusX, centerY + radiusY)
				canvas.drawOval(bounds, brush)
			}
		}
	}

	private fun drawFogBase(canvas: Canvas, width: Float, height: Float, params: SceneParams, density: Float) {
		val color = lighten(hazeColorFor(params.dayPhase), 0.10f)
		paint.style = Paint.Style.FILL
		paint.shader = LinearGradient(
			0f,
			0f,
			0f,
			height,
			intArrayOf(
				withAlpha(color, (12f * density).roundToInt()),
				withAlpha(color, (40f * density).roundToInt()),
				withAlpha(color, (105f * density).roundToInt())
			),
			floatArrayOf(0f, 0.48f, 1f),
			Shader.TileMode.CLAMP
		)

		canvas.drawRect(0f, 0f, width, height, paint)
		paint.shader = null
	}

	/** Two broad veil fields share one prevailing drift with parallax, while opacity and height breathe slowly enough to read as rolling fog rather than counter-scrolling smoke. */
	private fun drawFogDrift(canvas: Canvas, width: Float, height: Float, params: SceneParams, density: Float, timeSeconds: Float) {
		val tileWidth = (width / TILE_DOWNSCALE).toInt()
		val tileHeight = (height / TILE_DOWNSCALE).toInt()
		val baseColor = hazeColorFor(params.dayPhase)

		val far = tile("fogFar", tileWidth, tileHeight) {
			buildFogVeilTile(it, tileWidth.toFloat(), tileHeight.toFloat(), lighten(baseColor, 0.12f), 84, 30L, near = false)
		}

		val near = tile("fogNear", tileWidth, tileHeight) {
			buildFogVeilTile(it, tileWidth.toFloat(), tileHeight.toFloat(), lighten(baseColor, 0.22f), 96, 31L, near = true)
		}

		val breath = 0.5f + 0.5f * (0.7f * sin(timeSeconds * 0.45f) + 0.3f * sin(timeSeconds * 1.13f))
		val rollAmplitude = height * 0.018f
		val roll = rollAmplitude * (0.7f * sin(timeSeconds * 0.25f) + 0.3f * sin(timeSeconds * 0.73f))
		val surge = width * 0.012f * gustFactor(timeSeconds, params.windFactor) * params.windScale
		val farOffset = wrapOffset(timeSeconds * width * (0.003f + params.windFactor * 0.005f) * params.windScale + surge * 0.35f - width * 0.22f, width)
		val nearOffset = wrapOffset(timeSeconds * width * (0.006f + params.windFactor * 0.010f) * params.windScale + surge * 0.75f - width * 0.63f, width)

		// A slow clearing envelope changes how much mist is present without changing either layer's velocity.
		val clearing = 0.90f + 0.10f * sin(timeSeconds * 0.043f)
		val farAlpha = ((72f + 52f * breath) * clearing * density).roundToInt()
		val nearAlpha = ((82f + 58f * (1f - breath)) * clearing * density).roundToInt()

		// Both ends are overscanned by the roll amplitude, so the roll never exposes a hard tile edge or bare gap.
		blitScrolled(canvas, far, farOffset, width, height + rollAmplitude * 2f, farAlpha, roll * 0.35f - rollAmplitude)
		blitScrolled(canvas, near, nearOffset, width, height + rollAmplitude * 2f, nearAlpha, -roll * 0.70f - rollAmplitude)
	}

	/**
	 * The shared wind signal: windFactor scaled by two incommensurate sines, so every wind-driven layer leans and eases together in gusts instead of holding one constant slant.
	 * Only amplitudes modulate — a frequency or velocity change multiplied by a large timeSeconds teleports whatever it drives.
	 */
	private fun gustFactor(timeSeconds: Float, windFactor: Float) = windFactor * (0.7f + 0.21f * sin(timeSeconds * 0.23f) + 0.09f * sin(timeSeconds * 0.67f))

	/** Positive modulo for scroll offsets, so a gust displacement can swing them briefly negative without breaking the wrap. */
	private fun wrapOffset(offset: Float, width: Float) = ((offset % width) + width) % width

	/**
	 * A cheap hash of particle index and fall cycle onto 0..1, so every particle re-enters on a fresh lane each time it wraps instead of re-falling one path forever.
	 * Pure arithmetic — no allocation, no RNG state — so particle motion stays a pure function of time.
	 */
	private fun laneFraction(index: Int, cycle: Int): Float {
		var mixed = index * 374_761_393 + cycle * 668_265_263
		mixed = (mixed xor (mixed ushr 13)) * 1_274_126_177
		mixed = mixed xor (mixed ushr 16)

		return (mixed ushr 8) / 16_777_216f
	}

	/** Precipitation density breathes ±15% over half-minute swells, so the fall reads as squalls instead of a constant static. */
	private fun squallFactor(timeSeconds: Float) = 0.85f + 0.15f * (0.6f * sin(timeSeconds * 0.21f) + 0.4f * sin(timeSeconds * 0.53f))

	private fun drawPrecipitation(canvas: Canvas, width: Float, height: Float, params: SceneParams, precipitation: Precipitation, timeSeconds: Float, flash: Float) {
		val count = precipitationDropCount(precipitation, params.precipitationScale, width, height)
		val squallCount = (count * squallFactor(timeSeconds)).roundToInt()
		val counts = ParticleCounts(count, squallCount)
		val heavy = precipitation.severity >= HEAVY_SEVERITY
		val gust = gustFactor(timeSeconds, params.windFactor)

		rainCloudClip.drawBelowClouds(canvas) { boundary ->
			when (precipitation.kind) {
				PrecipitationKind.SNOW -> {
					val slant = snowSlant(gust, params.windScale)
					drawSnow(canvas, width, height, counts, slant, timeSeconds, heavy, boundary)
				}
				PrecipitationKind.SLEET -> {
					val streakSlant = ((0.1f + gust * 0.43f) * params.windScale).coerceAtMost(MAX_WIND_SLANT)
					val pelletSlant = snowSlant(gust, params.windScale)
					rainMetrics.configure(width, height, streakSlant, timeSeconds, precipitation.severity, flash)
					drawSleet(canvas, width, height, count, pelletSlant, timeSeconds, boundary)
				}
				PrecipitationKind.RAIN -> {
					val slant = rainSlant(gust, params.windScale, precipitation.observed)
					drawRain(canvas, width, height, counts, slant, timeSeconds, precipitation.severity, flash)
				}
			}
		}
	}

	/**
	 * Rain keeps the allocation-free batched drawLines path for distant and mid streaks, plus a pre-baked feathered sprite for sparse out-of-focus foreground drops.
	 * Severity changes fall speed and motion-blur length across the forecast bands, while measured precipitation continuously influences the slant.
	 * Do not replace the tapered strokes or pre-baked foreground sprite with a per-frame BlurMaskFilter: blurring hundreds of segments that way previously froze rain scenes.
	 */
	private fun drawRain(canvas: Canvas, width: Float, height: Float, counts: ParticleCounts, slant: Float, timeSeconds: Float, severity: Float, flash: Float) {
		paint.style = Paint.Style.STROKE
		paint.strokeCap = Paint.Cap.ROUND

		rainMetrics.configure(width, height, slant, timeSeconds, severity, flash)
		drawFarRain(canvas, width, height, counts.squallCount)
		drawNearRain(canvas, width, height, counts.steadyCount)
		drawCloseDrops(canvas, width, height, counts.steadyCount)

		paint.style = Paint.Style.FILL
	}

	/** Far rain splits into two independently seeded single-pass opacity bands so distant rainfall reads as a layered diagonal veil without extra draw passes or teleporting when squalls breathe. */
	private fun drawFarRain(canvas: Canvas, width: Float, height: Float, squallCount: Int) {
		val farCount = (squallCount * 2f).roundToInt()
		val faintCount = farCount * 3 / 5
		val mediumCount = farCount - faintCount
		if (faintCount > 0) {
			drawRainBatch(canvas, width, height, faintCount, FAR_FAINT_RAIN)
		}

		if (mediumCount > 0) {
			drawRainBatch(canvas, width, height, mediumCount, FAR_MEDIUM_RAIN)
		}
	}

	/** Near layer pairs slender translucent single-pass threads with crisper tapered mid-foreground streaks for length and opacity variety. */
	private fun drawNearRain(canvas: Canvas, width: Float, height: Float, steadyCount: Int) {
		val nearCount = (steadyCount * 0.95f).roundToInt()
		val softCount = nearCount * 7 / 12
		val crispCount = nearCount - softCount
		if (softCount > 0) {
			drawRainBatch(canvas, width, height, softCount, NEAR_SOFT_RAIN)
		}

		if (crispCount > 0) {
			drawRainBatch(canvas, width, height, crispCount, NEAR_CRISP_RAIN)
		}
	}

	private fun drawRainBatch(canvas: Canvas, width: Float, height: Float, count: Int, spec: RainStreakSpec) {
		val random = Random(spec.seed)
		val points = rainBuffer(count * 4)
		val metrics = rainMetrics
		val minLength = spec.minLength * metrics.stretch * metrics.lengthScale
		val maxLength = spec.maxLength * metrics.stretch * metrics.lengthScale
		val velocity = spec.velocity * metrics.speed * metrics.speedScale

		repeat(count) { i ->
			val length = random.nextFloat(minLength, maxLength)
			val travel = random.nextFloat(height) + metrics.timeSeconds * velocity
			val cycle = (travel / metrics.span).toInt()
			val fall = travel % metrics.span
			val x = precipitationHorizontalPosition(laneFraction(i * 2 + spec.laneOffset, cycle), fall, metrics.slant, width)
			val y = fall - metrics.wrapPad

			points[i * 4] = x
			points[i * 4 + 1] = y
			points[i * 4 + 2] = x + length * metrics.slant
			points[i * 4 + 3] = y + length
		}

		if (spec.haloAlpha > 0) {
			paint.strokeWidth = spec.haloWidth * metrics.strokeScale
			paint.color = Color.argb(gleam(spec.haloAlpha, metrics.flash), 208, 220, 238)
			canvas.drawLines(points, 0, count * 4, paint)
			trimStreakTails(points, count, spec.trimFraction)
		}

		paint.strokeWidth = spec.coreWidth * metrics.strokeScale
		paint.color = Color.argb(gleam(spec.coreAlpha, metrics.flash), if (metrics.flash > 0f) { 232 } else { 224 }, 233, 246)
		canvas.drawLines(points, 0, count * 4, paint)
	}

	/** Sparse out-of-focus foreground drops blitted from a pre-feathered sprite so close rain reads as soft depth-of-field streaks without per-frame blur. */
	private fun drawCloseDrops(canvas: Canvas, width: Float, height: Float, steadyCount: Int) {
		if (steadyCount <= 0) {
			return
		}

		val metrics = rainMetrics
		val closeCount = (steadyCount / 16).coerceIn(2, MAX_CLOSE_RAIN_DROPS)
		val random = Random(PRECIP_SEED + 2L)
		val angleDegrees = -atan2(metrics.slant, 1f) * 180f / PI_F
		val slantHypot = hypot(metrics.slant, 1f)

		repeat(closeCount) { i ->
			val length = random.nextFloat(34f, MAX_CLOSE_RAIN_LENGTH) * metrics.stretch * metrics.lengthScale * slantHypot
			val dropWidth = random.nextFloat(3.8f, MAX_CLOSE_RAIN_WIDTH) * metrics.widthScale
			val dropAlpha = gleam(random.nextInt(42, 96), metrics.flash)
			val velocity = random.nextFloat(1320f, 1780f) * metrics.speed * metrics.speedScale
			val travel = random.nextFloat(height) + metrics.timeSeconds * velocity
			val cycle = (travel / metrics.span).toInt()
			val fall = travel % metrics.span
			val x = precipitationHorizontalPosition(laneFraction(i + CLOSE_DROP_LANE_OFFSET, cycle), fall, metrics.slant, width)
			val y = fall - metrics.wrapPad

			if (y <= height + length && y + length >= -dropWidth) {
				spritePaint.alpha = dropAlpha
				spriteDest.set(-dropWidth * 0.5f, 0f, dropWidth * 0.5f, length)
				canvas.withSave {
					translate(x, y)
					rotate(angleDegrees)
					drawBitmap(closeRainSprite, null, spriteDest, spritePaint)
				}
			}
		}

		spritePaint.alpha = 255
	}

	/** Keeps the falling head fixed while shortening each segment from its trailing end, producing a cheap two-step motion blur without shaders or allocations. */
	private fun trimStreakTails(points: FloatArray, count: Int, fraction: Float) {
		repeat(count) { i ->
			val offset = i * 4
			points[offset] = lerp(points[offset], points[offset + 2], fraction)
			points[offset + 1] = lerp(points[offset + 1], points[offset + 3], fraction)
		}
	}

	/**
	 * A few defocused flakes move through the foreground independently of the finer, more distant snow.
	 * [heavy] means a blizzard: bigger, faster flakes leaning hard on the wind.
	 * Flakes are blits of the pre-blurred soft-dot sprites, so they stay smooth in motion instead of shimmering as hard-edged discs.
	 */
	private fun drawSnow(canvas: Canvas, width: Float, height: Float, counts: ParticleCounts, slant: Float, timeSeconds: Float, heavy: Boolean, boundary: CloudRainBoundary?) {
		val speed = if (heavy) {
			1.5f
		} else {
			1f
		}

		val size = if (heavy) {
			1.35f
		} else {
			1f
		}

		/*
		 * Lane and sway phase re-hash every wrap, and the wrap spans a pad past both edges so soft dots never pop at the border.
		 * Per-layer Randoms and a steady near count keep flakes from teleporting when the squall factor ticks.
		 */
		val span = height + FLAKE_WRAP_PAD * 2f
		drawPowder(canvas, width, span, counts, slant, timeSeconds, speed, size, boundary)
		val farRandom = Random(PRECIP_SEED)

		repeat(counts.squallCount / 2) { i ->
			val travel = farRandom.nextFloat(height) + timeSeconds * 70f * speed
			val cycle = (travel / span).toInt()
			val fall = travel % span
			val x = precipitationHorizontalPosition(laneFraction(i * 2, cycle), fall, slant, width)
			val phase = laneFraction(i * 2, cycle + SWAY_PHASE_SALT) * TAU
			val y = fall - FLAKE_WRAP_PAD
			val sway = sin(timeSeconds * 0.7f + phase) * (width * 0.02f)
			val radius = farRandom.nextFloat(1.2f, 2.6f) * size

			drawSoftDot(canvas, farFlakeSprite, x + sway, y, radius, boundary)
		}

		val nearRandom = Random(PRECIP_SEED + 1L)

		repeat(counts.steadyCount - counts.steadyCount / 2) { i ->
			val close = i % 9 == 0
			val fallSpeed = if (close) { 190f } else { 165f }
			val travel = nearRandom.nextFloat(height) + timeSeconds * fallSpeed * speed
			val cycle = (travel / span).toInt()
			val fall = travel % span
			val x = precipitationHorizontalPosition(laneFraction(i * 2 + 1, cycle), fall, slant, width)
			val phase = laneFraction(i * 2 + 1, cycle + SWAY_PHASE_SALT) * TAU
			val y = fall - FLAKE_WRAP_PAD
			val sway = sin(timeSeconds * 1.1f + phase) * (width * 0.045f).coerceAtMost(45f)
			val radius = nearRandom.nextFloat(2.6f, 5.8f) * size
			if (close) {
				val closeSway = sin(timeSeconds * 0.43f + phase * 1.7f) * (width * 0.012f).coerceAtMost(12f)
				drawSoftDot(canvas, closeFlakeSprite, x + sway + closeSway, y, radius * 2f, boundary)
			} else {
				drawSoftDot(canvas, nearFlakeSprite, x + sway, y, radius * 0.66f, boundary)
			}
		}
	}

	/** Two batches of fine distant snow, reusing the streak buffer while it is idle. */
	private fun drawPowder(canvas: Canvas, width: Float, span: Float, counts: ParticleCounts, slant: Float, time: Float, speed: Float, size: Float, boundary: CloudRainBoundary?) {
		val points = rainBuffer(counts.steadyCount * 12)
		for (layer in 0..1) {
			val diameter = (1.8f + layer * 1.2f) * size
			val count = counts.squallCount * (6 - 3 * layer)
			var end = 0
			for (index in 0 until count) {
				val lane = -1 - index * 2 - layer
				val velocity = (32f + layer * 22f + laneFraction(lane, 3) * 15f) * speed
				val travel = laneFraction(lane, 4) * span + time * velocity
				val fall = travel % span
				val y = fall - FLAKE_WRAP_PAD
				if (y < -diameter || y > span - 2f * FLAKE_WRAP_PAD + diameter) {
					continue
				}

				val cycle = (travel / span).toInt()
				val sway = sin(time * 0.5f + laneFraction(lane, 5) * TAU) * 9f
				val x = precipitationHorizontalPosition(laneFraction(lane, cycle + 10), fall, slant, width) + sway
				if (boundary != null && boundary.roundParticleAlpha(x, y, diameter * 0.5f) < 255) {
					continue
				}

				points[end++] = x
				points[end++] = y
			}

			powderPaint.color = Color.argb(100 + layer * 45, 246, 250, 255)
			powderPaint.strokeWidth = diameter
			canvas.drawPoints(points, 0, end, powderPaint)
		}
	}

	/** Sleet: a wintry rain/snow mix — short, sharp icy streaks interleaved with small tumbling pellets, sharing rain's near-crisp stroke weights so switching precipitation kind does not thicken streaks before pellets appear. */
	private fun drawSleet(canvas: Canvas, width: Float, height: Float, count: Int, pelletSlant: Float, timeSeconds: Float, boundary: CloudRainBoundary?) {
		/*
		 * Streaks: shorter and more vertical than rain, falling slower than a downpour.
		 * Sleet skips squall breathing entirely; both its layers are bright enough that a mid-fall pop would show.
		 */
		paint.style = Paint.Style.STROKE
		paint.strokeCap = Paint.Cap.ROUND

		val streakCount = count * 2 / 3
		if (streakCount > 0) {
			drawRainBatch(canvas, width, height, streakCount, SLEET_STREAKS)
		}

		paint.style = Paint.Style.FILL

		// Pellets: small icy grains tumbling between the streaks — faster and stiffer than snowflakes.
		val pelletCount = count / 2
		val pelletRandom = Random(PRECIP_SEED + 1L)
		val pelletSpan = height + FLAKE_WRAP_PAD * 2f

		repeat(pelletCount) { i ->
			val travel = pelletRandom.nextFloat(height) + timeSeconds * 240f
			val cycle = (travel / pelletSpan).toInt()
			val fall = travel % pelletSpan
			val x = precipitationHorizontalPosition(laneFraction(i * 2 + 1, cycle), fall, pelletSlant, width)
			val phase = laneFraction(i * 2 + 1, cycle + SWAY_PHASE_SALT) * TAU
			val y = fall - FLAKE_WRAP_PAD
			val sway = sin(timeSeconds * 1.6f + phase) * (width * 0.012f)
			val radius = pelletRandom.nextFloat(1.2f, 2.8f)

			drawSoftDot(canvas, pelletSprite, x + sway, y, radius, boundary)
		}
	}

	/**
	 * Advances the lightning schedule for this frame.
	 * Strikes live in fixed slots but fire at a per-slot random moment, sometimes twice, sometimes not at all — so the storm never keeps a beat.
	 * Roughly 60% are sheet strikes: no bolt, just the deck lighting up from inside.
	 * Everything derives from [timeSeconds] and the slot seed, so the schedule stays a pure function of time.
	 */
	private fun updateLightning(timeSeconds: Float) {
		flashWash = 0f
		flashBolt = 0f
		flashSlot = (timeSeconds / STRIKE_SLOT_SECONDS).toInt()

		val random = Random(BOLT_SEED + flashSlot)
		val quiet = random.nextFloat() < 0.12f
		if (quiet) {
			return
		}

		flashSheet = random.nextFloat() < 0.6f
		val strikeWindow = STRIKE_SLOT_SECONDS - SHEET_DURATION - ECHO_DELAY - AFTERGLOW_SECONDS
		val strikeAt = random.nextFloat(strikeWindow)
		val local = timeSeconds - flashSlot * STRIKE_SLOT_SECONDS - strikeAt

		val strike = coreFlash(local, flashSheet)
		val echoes = random.nextFloat() < 0.25f
		val echo = if (echoes) {
			coreFlash(local - ECHO_DELAY, flashSheet) * 0.6f
		} else {
			0f
		}

		flashWash = maxOf(strike, echo, afterglow(local, flashSheet))
		flashBolt = if (flashSheet) {
			0f
		} else {
			maxOf(strike, echo)
		}
	}

	/** The flash's brightness through its core lifetime: a decaying hard flicker for bolts, a slower swell for sheet strikes. */
	private fun coreFlash(local: Float, sheet: Boolean): Float {
		val duration = if (sheet) {
			SHEET_DURATION
		} else {
			FLASH_DURATION
		}

		if (local !in 0f..duration) {
			return 0f
		}

		val t = local / duration

		return if (sheet) {
			(sin(t * PI_F) * (0.85f + 0.15f * sin(t * 31f))).coerceIn(0f, 1f)
		} else {
			((1f - t) * (0.7f + 0.3f * sin(t * 40f))).coerceIn(0f, 1f)
		}
	}

	/** A faint lingering wash after the flash dies, so a strike fades out of the sky instead of snapping off. */
	private fun afterglow(local: Float, sheet: Boolean): Float {
		val duration = if (sheet) {
			SHEET_DURATION
		} else {
			FLASH_DURATION
		}

		val tail = (local - duration) / AFTERGLOW_SECONDS

		return if (tail in 0f..1f) {
			AFTERGLOW_PEAK * (1f - tail)
		} else {
			0f
		}
	}

	/** Streak alpha lifted while lightning washes the scene — rain genuinely glints in a flash. */
	private fun gleam(alpha: Int, flash: Float) = (alpha * (1f + 0.8f * flash)).roundToInt().coerceAtMost(255)

	private fun drawLightning(canvas: Canvas, width: Float, height: Float) {
		if (flashWash <= 0.01f) {
			return
		}

		// Geometry gets its own seed stride so it never replays the schedule draws consumed in [updateLightning].
		val geometrySeed = (BOLT_SEED + flashSlot) * GEOMETRY_SEED_STRIDE
		paint.style = Paint.Style.FILL

		if (flashSheet) {
			val random = Random(geometrySeed)
			// The distant strike: a soft wash plus a broad glow low in the deck, as if a cloud lit up from within.
			paint.color = Color.argb((30f * flashWash).roundToInt(), 236, 238, 255)
			canvas.drawRect(0f, 0f, width, height, paint)

			val glow = tile("sheetGlow", HALO_SPRITE_SIZE, HALO_SPRITE_SIZE) { buildHaloSprite(it, Color.rgb(226, 228, 252)) }

			val glowX = width * random.nextFloat(0.2f, 0.8f)
			val glowY = height * random.nextFloat(0.1f, 0.25f)
			val glowRadius = width * random.nextFloat(0.5f, 0.75f)
			blitSprite(canvas, glow, glowX, glowY, glowRadius, (170f * flashWash).roundToInt())

			return
		}

		paint.color = Color.argb((58f * flashWash).roundToInt(), 236, 242, 255)
		canvas.drawRect(0f, 0f, width, height, paint)

		if (flashBolt <= 0.01f) {
			return
		}

		lightningBolt.draw(canvas, width, height, geometrySeed, flashBolt)
	}

	private fun drawHaze(canvas: Canvas, width: Float, height: Float, params: SceneParams) {
		val haze = overcastBrightnessTint(hazeColorFor(params.dayPhase), params.skyBrightnessScale)
		paint.style = Paint.Style.FILL
		paint.shader = LinearGradient(0f, height * 0.55f, 0f, height, withAlpha(haze, 0), withAlpha(haze, 120), Shader.TileMode.CLAMP)
		canvas.drawRect(0f, height * 0.55f, width, height, paint)

		paint.shader = null
	}

	private fun drawNightBackdropDimming(canvas: Canvas, width: Float, height: Float, params: SceneParams) {
		if (params.dayPhase != DayPhase.NIGHT) {
			return
		}

		val nightBrightness = params.nightBrightnessScale.coerceIn(NIGHT_BRIGHTNESS_SCALE_RANGE.start, NIGHT_BRIGHTNESS_SCALE_RANGE.endInclusive)
		if (nightBrightness >= 1f) {
			return
		}

		paint.style = Paint.Style.FILL
		paint.shader = null
		paint.color = Color.argb(((1f - nightBrightness) * 255f).roundToInt(), 0, 0, 0)
		canvas.drawRect(0f, 0f, width, height, paint)
	}

	private fun drawVignette(canvas: Canvas, width: Float, height: Float) {
		val radius = maxOf(width, height) * 0.72f
		val centerX = width * 0.5f
		val centerY = height * 0.42f
		val clearStop = 0.4f
		paint.style = Paint.Style.FILL
		paint.shader = RadialGradient(
			centerX,
			centerY,
			radius,
			intArrayOf(
				Color.argb(0, 0, 0, 0),
				Color.argb(0, 0, 0, 0),
				Color.argb(8, 0, 0, 0),
				Color.argb(22, 0, 0, 0),
				Color.argb(42, 0, 0, 0),
				Color.argb(60, 0, 0, 0)
			),
			floatArrayOf(0f, clearStop, 0.55f, 0.7f, 0.85f, 1f),
			Shader.TileMode.CLAMP
		)

		if (canvas.isHardwareAccelerated) {
			canvas.drawRect(0f, 0f, width, height, paint)
		} else {
			// Keep all four corners inside the zero-alpha stop: 0.7 < 1 / sqrt(2).
			val halfSide = radius * clearStop * 0.7f
			canvas.withSave {
				clipOutRect(centerX - halfSide, centerY - halfSide, centerX + halfSide, centerY + halfSide)
				drawRect(0f, 0f, width, height, paint)
			}
		}

		paint.shader = null
	}

	/** Draws a (usually downscaled) tile stretched to [destWidth] x [destHeight], twice, so it wraps seamlessly while scrolling. */
	private fun blitScrolled(canvas: Canvas, bitmap: Bitmap, offset: Float, destWidth: Float, destHeight: Float, alpha: Int, yOffset: Float = 0f) {
		blitPaint.alpha = alpha.coerceIn(0, 255)
		blitDest.set(offset, yOffset, offset + destWidth, yOffset + destHeight)
		canvas.drawBitmap(bitmap, null, blitDest, blitPaint)

		blitDest.offset(-destWidth, 0f)
		canvas.drawBitmap(bitmap, null, blitDest, blitPaint)
	}

	/** Returns a cached tile by name, building it once via [build] when the scene changes. */
	private inline fun tile(name: String, width: Int, height: Int, build: (Canvas) -> Unit): Bitmap {
		tiles[name]?.let { return it }

		val bitmap = renderImmutableBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), build)
		tiles[name] = bitmap

		return bitmap
	}

	/** A soft round dot rendered once: a solid core out to [DOT_CORE_STOP] of the radius, melting into a fully transparent rim. */
	private fun softDotSprite(color: Int, alpha: Int): Bitmap {
		val center = SPRITE_SIZE / 2f

		val brush = Paint(Paint.ANTI_ALIAS_FLAG)
		brush.shader = RadialGradient(center, center, center, intArrayOf(withAlpha(color, alpha), withAlpha(color, alpha), withAlpha(color, 0)), floatArrayOf(0f, DOT_CORE_STOP, 1f), Shader.TileMode.CLAMP)

		return renderImmutableBitmap(SPRITE_SIZE, SPRITE_SIZE) { canvas ->
			canvas.drawCircle(center, center, center, brush)
		}
	}

	private fun closeFlakeSprite(): Bitmap {
		val center = SPRITE_SIZE / 2f
		val color = Color.rgb(252, 253, 255)
		val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
			shader = RadialGradient(center, center, center, intArrayOf(withAlpha(color, 185), withAlpha(color, 140), withAlpha(color, 0)), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
		}

		return renderImmutableBitmap(SPRITE_SIZE, SPRITE_SIZE) { canvas ->
			canvas.rotate(-28f, center, center)
			canvas.scale(0.96f, 0.68f, center, center)
			canvas.drawCircle(center, center, center, brush)
		}
	}

	/** Feathered, tapered foreground rain streak baked once at init so close out-of-focus drops avoid per-frame blur filters. */
	private fun closeRainSprite(): Bitmap {
		val width = CLOSE_RAIN_SPRITE_WIDTH
		val height = CLOSE_RAIN_SPRITE_HEIGHT
		val pixels = IntArray(width * height)
		for (y in 0 until height) {
			val v = (y + 0.5f) / height
			val longitudinal = if (v <= 0.84f) {
				(v / 0.84f).pow(1.45f)
			} else {
				val head = (v - 0.84f) / 0.16f
				(1f - head * head).coerceAtLeast(0f)
			}

			val halfWidth = lerp(0.45f, 1f, v.pow(0.75f))
			for (x in 0 until width) {
				val u = (x + 0.5f) / width * 2f - 1f
				val distance = (abs(u) / halfWidth).coerceIn(0f, 1f)
				val lateral = (1f - distance * distance).let { it * it }
				val alpha = (255f * longitudinal * lateral).roundToInt().coerceIn(0, 255)
				pixels[y * width + x] = Color.argb(alpha, 234, 243, 252)
			}
		}

		return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
	}

	/** Blits a soft-dot sprite scaled so its solid core spans [coreRadius]; the halo extends past that and fades to nothing. */
	private fun drawSoftDot(canvas: Canvas, sprite: Bitmap, x: Float, y: Float, coreRadius: Float, boundary: CloudRainBoundary? = null) {
		val reach = coreRadius / DOT_CORE_STOP
		val alpha = boundary?.roundParticleAlpha(x, y, reach) ?: 255
		if (alpha < 255) {
			if (alpha > 0) {
				blitSprite(canvas, sprite, x, y, reach, alpha)
			}

			return
		}

		spriteDest.set(x - reach, y - reach, x + reach, y + reach)
		canvas.drawBitmap(sprite, null, spriteDest, spritePaint)
	}

	/** Blits [sprite] as a square of [radius] around a center at [alpha], restoring the shared paint's opacity afterward. */
	private fun blitSprite(canvas: Canvas, sprite: Bitmap, centerX: Float, centerY: Float, radius: Float, alpha: Int) {
		spritePaint.alpha = alpha.coerceIn(0, 255)
		spriteDest.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
		canvas.drawBitmap(sprite, null, spriteDest, spritePaint)
		spritePaint.alpha = 255
	}

	/** Sparse corona and lens sprites keep their original compositing but skip cached transparent sampling regions. */
	private fun blitCoveredSunSprite(canvas: Canvas, sprite: Bitmap, centerX: Float, centerY: Float, radius: Float, alpha: Int, brush: Paint) {
		brush.alpha = alpha.coerceIn(0, 255)
		spriteDest.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
		val coverage = sunSpriteCoverage.getOrPut(sprite) { SunSpriteCoverage(sprite) }

		coverage.draw(canvas, spriteDest, brush)
		brush.alpha = 255
	}

	/** [blitSprite] through [glowPaint], so the sprite adds light to the sky underneath instead of painting over it. */
	private fun blitGlow(canvas: Canvas, sprite: Bitmap, centerX: Float, centerY: Float, radius: Float, alpha: Int) {
		glowPaint.alpha = alpha.coerceIn(0, 255)
		spriteDest.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
		canvas.drawBitmap(sprite, null, spriteDest, glowPaint)
		glowPaint.alpha = 255
	}

	/** [blitGlow] for sprites that are not square — the anamorphic streak is far wider than it is tall. */
	private fun blitGlowRect(canvas: Canvas, sprite: Bitmap, centerX: Float, centerY: Float, halfWidth: Float, halfHeight: Float, alpha: Int) {
		glowPaint.alpha = alpha.coerceIn(0, 255)
		spriteDest.set(centerX - halfWidth, centerY - halfHeight, centerX + halfWidth, centerY + halfHeight)
		canvas.drawBitmap(sprite, null, spriteDest, glowPaint)
		glowPaint.alpha = 255
	}

	/** The sun/moon glow rasterized once per scene: a radial falloff from the full-alpha core color, blitted at the breathing size each frame. */
	private fun buildHaloSprite(canvas: Canvas, core: Int) {
		val center = HALO_SPRITE_SIZE / 2f

		val brush = Paint(Paint.ANTI_ALIAS_FLAG)
		brush.shader = RadialGradient(center, center, center, intArrayOf(core, withAlpha(core, 0)), floatArrayOf(0.25f, 1f), Shader.TileMode.CLAMP)
		canvas.drawCircle(center, center, center, brush)
	}

	private fun buildSoftSunSprite(canvas: Canvas, tint: Int, params: SceneParams) {
		val center = HALO_SPRITE_SIZE / 2f
		val source = if (params.sunColorPreset == SunColorPreset.ORANGE) { tint } else { Color.WHITE }
		val shoulder = if (params.dayPhase == DayPhase.DAY && params.sunColorPreset == SunColorPreset.NATURAL) { lighten(tint, 0.55f) } else { tint }
		val brush = Paint(Paint.ANTI_ALIAS_FLAG)
		brush.shader = RadialGradient(
			center,
			center,
			center,
			intArrayOf(source, source, withAlpha(lighten(shoulder, 0.30f), 227), withAlpha(shoulder, 142), withAlpha(shoulder, 67), withAlpha(shoulder, 16), withAlpha(shoulder, 0)),
			floatArrayOf(0f, 0.10f, 0.17f, 0.26f, 0.43f, 0.70f, 1f),
			Shader.TileMode.CLAMP
		)

		canvas.drawCircle(center, center, center, brush)
	}

	private fun buildSoftSunGhostSprite(canvas: Canvas, tint: Int) {
		val center = HALO_SPRITE_SIZE / 2f
		val brush = Paint(Paint.ANTI_ALIAS_FLAG)
		brush.shader = RadialGradient(
			center,
			center,
			center,
			intArrayOf(tint, withAlpha(tint, 192), withAlpha(tint, 70), withAlpha(tint, 0)),
			floatArrayOf(0f, 0.36f, 0.68f, 1f),
			Shader.TileMode.CLAMP
		)

		canvas.drawCircle(center, center, center, brush)
	}

	/**
	 * Cached atmospheric sunlight built from offset soft lobes rather than one radial disc.
	 * Their overlap keeps the source warm and recognizable while giving the outer falloff no stable circular limb.
	 */
	private fun buildSunAtmosphereSprite(canvas: Canvas, core: Int) {
		val size = HALO_SPRITE_SIZE.toFloat()
		val brush = Paint(Paint.ANTI_ALIAS_FLAG)
		val warm = lighten(core, SUN_ATMOSPHERE_LIFT)

		drawAtmosphereLobe(canvas, brush, warm, size * 0.48f, size * 0.46f, size * 0.47f, 205)
		drawAtmosphereLobe(canvas, brush, warm, size * 0.30f, size * 0.54f, size * 0.34f, 95)
		drawAtmosphereLobe(canvas, brush, warm, size * 0.69f, size * 0.38f, size * 0.30f, 80)
		drawAtmosphereLobe(canvas, brush, warm, size * 0.56f, size * 0.70f, size * 0.27f, 58)
		drawAtmosphereLobe(canvas, brush, warm, size * 0.40f, size * 0.22f, size * 0.23f, 45)
	}

	private fun drawAtmosphereLobe(canvas: Canvas, brush: Paint, color: Int, centerX: Float, centerY: Float, radius: Float, peakAlpha: Int) {
		val middleAlpha = (peakAlpha * SUN_ATMOSPHERE_MIDDLE_ALPHA).roundToInt()

		brush.shader = RadialGradient(
			centerX,
			centerY,
			radius,
			intArrayOf(withAlpha(color, peakAlpha), withAlpha(color, middleAlpha), withAlpha(color, 0)),
			floatArrayOf(0f, SUN_ATMOSPHERE_MIDDLE_STOP, 1f),
			Shader.TileMode.CLAMP
		)

		canvas.drawCircle(centerX, centerY, radius, brush)
	}

	private fun canDrawSunLightShafts(params: SceneParams) =
		params.sunbeamMode != SunbeamMode.OFF &&
		params.sunStyle != SunStyle.EDGE_RAYS &&
		params.sunVisible &&
		params.dayPhase != DayPhase.NIGHT &&
		params.precipitation == null &&
		params.fogDensity <= 0f &&
		!params.thunder &&
		observedOpaqueCloudiness(params) < CLOUD_DECK_THRESHOLD

	/** Weather-dependent crepuscular shafts and opt-in camera-style clear-sky glare. */
	private fun drawSunLightShafts(canvas: Canvas, sun: SunRenderContext, radius: Float, core: Int, cloudSampled: Boolean) {
		val opaqueCloudiness = observedOpaqueCloudiness(sun.params)
		val deckFade = sunShaftDeckFade(opaqueCloudiness)
		if (deckFade <= 0f) {
			return
		}

		val baseAngle = sunShaftBaseAngle(sun)
		val baseReach = sun.height * SUN_SHAFT_REACH_FRACTION
		val tint = lighten(core, 0.82f)
		glowPaint.shader = null
		glowPaint.style = Paint.Style.FILL
		glowPaint.alpha = 255

		sunShaftResponse.targets.fill(0f)
		if (cloudSampled) {
			val sampled = sampleSunShaftPeaks()
			if (sampled == 0) {
				sampleFallbackSunShaft()
			}
		}

		if (sun.params.sunbeamMode == SunbeamMode.CLEAR_SKIES_TOO) {
			val cloudCoverFade = if (opaqueCloudiness <= SCATTERED_CLOUD_FLOOR) {
				1f
			} else {
				(1f - unlerp(SCATTERED_CLOUD_FLOOR, SUN_CLEAR_GLARE_MAX_CLOUDINESS, opaqueCloudiness)).coerceIn(0f, 1f)
			}

			val obstructionFade = (1f - strongestSunCloudOpacity).coerceIn(0f, 1f)

			sunShaftResponse.targets[SUN_SHAFT_PROFILE_SAMPLES] = cloudCoverFade * obstructionFade * deckFade
		}

		sunShaftResponse.update(sun.timeSeconds, resetSunShaftResponse)
		for (index in 0 until SUN_SHAFT_PROFILE_SAMPLES) {
			drawSunShaft(canvas, sun, radius, baseAngle, baseReach, tint, sunShaftIndices[index], sunShaftResponse.strengths[index] * deckFade)
		}

		val clearStrength = sunShaftResponse.strengths[SUN_SHAFT_PROFILE_SAMPLES]
		if (clearStrength > 0.02f) {
			val alpha = sunAlpha(CLEAR_SUN_GLARE_ALPHA * clearStrength, sun.visibility)
			sunGlare.draw(canvas, sun.centerX, sun.centerY, radius * CLEAR_SUN_GLARE_REACH, tint, alpha)
			if (sun.params.sunStyle == SunStyle.CLASSIC || sun.params.sunStyle == SunStyle.SOFT_GLOW) {
				drawClearSkyBeams(canvas, sun, radius, tint, alpha)
			}
		}

		resetGlowPaint()
	}

	private fun drawClearSkyBeams(canvas: Canvas, sun: SunRenderContext, radius: Float, tint: Int, alpha: Int) {
		// The two downward beams drift around fixed bearings without rotating the solar core.
		val drift = sin(sun.timeSeconds * 0.32f)
		sunShaftGeometry.originX = sun.centerX
		sunShaftGeometry.originY = sun.centerY
		sunShaftGeometry.innerReach = radius * 0.25f
		sunShaftGeometry.tint = tint
		sunShaftGeometry.rotationDegrees = 20f + drift * 1.8f
		sunShaftGeometry.outerReach = radius * 10f
		sunShaftGeometry.outerHalfWidth = radius * 1.3f
		drawSunShaftWedge(canvas, sunShaftGeometry, (alpha * 0.65f).roundToInt())
		sunShaftGeometry.rotationDegrees = -12f - drift
		sunShaftGeometry.outerReach = radius * 8.5f
		sunShaftGeometry.outerHalfWidth = radius
		drawSunShaftWedge(canvas, sunShaftGeometry, (alpha * 0.5f).roundToInt())
	}

	private fun resetGlowPaint() {
		glowPaint.color = Color.WHITE
		glowPaint.alpha = 255
		glowPaint.shader = null
		glowPaint.style = Paint.Style.FILL
	}

	private fun sunShaftBaseAngle(sun: SunRenderContext): Float {
		val towardLowerSky = atan2(sun.height - sun.centerY, sun.width * 0.5f - sun.centerX)
		val timeLean = when (sun.params.dayPhase) {
			DayPhase.DAWN -> -0.14f + sun.params.celestialProgress * 0.08f
			DayPhase.DAY -> (sun.params.celestialProgress - 0.5f) * 0.12f
			DayPhase.DUSK -> 0.06f + sun.params.celestialProgress * 0.08f
			DayPhase.NIGHT -> 0f
		}

		return towardLowerSky + timeLean
	}

	private fun sampleSunShaftPeaks(): Int {
		var drawn = 0
		var lastPeak = -SUN_SHAFT_MIN_PEAK_GAP
		for (index in 1 until SUN_SHAFT_PROFILE_SAMPLES - 1) {
			val energy = sunCloudEdgeEnergy[index]
			if (energy < SUN_SHAFT_EDGE_THRESHOLD || index - lastPeak < SUN_SHAFT_MIN_PEAK_GAP) {
				continue
			}

			val leftEnergy = sunCloudEdgeEnergy[index - 1]
			val rightEnergy = sunCloudEdgeEnergy[index + 1]
			if (!isSunShaftLocalPeak(energy, leftEnergy, rightEnergy)) {
				continue
			}

			val refinedIndex = refinedSunShaftIndex(index, leftEnergy, energy, rightEnergy)
			setSunShaftTarget(index, refinedIndex, energy)
			drawn++
			lastPeak = index
			if (drawn >= SUN_SHAFT_MAX_RAYS) {
				break
			}
		}

		return drawn
	}

	private fun isSunShaftLocalPeak(energy: Float, leftEnergy: Float, rightEnergy: Float) =
		energy >= leftEnergy && energy >= rightEnergy && (energy > leftEnergy || energy > rightEnergy)

	private fun refinedSunShaftIndex(index: Int, leftEnergy: Float, energy: Float, rightEnergy: Float): Float {
		val weight = leftEnergy + energy + rightEnergy
		if (weight <= 0.0001f) {
			return index.toFloat()
		}

		return ((index - 1) * leftEnergy + index * energy + (index + 1) * rightEnergy) / weight
	}

	private fun sampleFallbackSunShaft() {
		var totalEnergy = 0f
		var weightedIndex = 0f
		var strongestEnergy = 0f
		for (index in sunCloudEdgeEnergy.indices) {
			val energy = sunCloudEdgeEnergy[index]
			totalEnergy += energy
			weightedIndex += index * energy
			strongestEnergy = maxOf(strongestEnergy, energy)
		}

		if (strongestEnergy >= SUN_SHAFT_EDGE_THRESHOLD && totalEnergy > 0.0001f) {
			val refinedIndex = weightedIndex / totalEnergy
			setSunShaftTarget(refinedIndex.roundToInt(), refinedIndex, strongestEnergy)
		}
	}

	private fun setSunShaftTarget(index: Int, refinedIndex: Float, energy: Float) {
		sunShaftIndices[index] = refinedIndex
		sunShaftResponse.targets[index] = ((energy - SUN_SHAFT_EDGE_THRESHOLD) / (1f - SUN_SHAFT_EDGE_THRESHOLD)).coerceIn(0f, 1f).pow(0.72f)
	}

	private fun drawSunShaft(canvas: Canvas, sun: SunRenderContext, radius: Float, baseAngle: Float, baseReach: Float, tint: Int, refinedIndex: Float, strength: Float) {
		val normalizedX = -1f + 2f * refinedIndex / (SUN_SHAFT_PROFILE_SAMPLES - 1f)
		val alpha = sunAlpha(SUN_SHAFT_MAX_ALPHA * strength, sun.visibility).coerceAtMost(SUN_SHAFT_MAX_ALPHA)
		if (alpha <= 1) {
			return
		}

		val angle = baseAngle - normalizedX * SUN_SHAFT_DIVERGENCE
		val sampleFloor = refinedIndex.toInt().coerceIn(0, SUN_SHAFT_PROFILE_SAMPLES - 1)
		val sampleCeiling = (sampleFloor + 1).coerceAtMost(SUN_SHAFT_PROFILE_SAMPLES - 1)
		val sampleBlend = (refinedIndex - sampleFloor).coerceIn(0f, 1f)
		val upperOpacity = lerp(sunCloudUpperSamples[sampleFloor], sunCloudUpperSamples[sampleCeiling], sampleBlend)
		val lowerOpacity = lerp(sunCloudLowerSamples[sampleFloor], sunCloudLowerSamples[sampleCeiling], sampleBlend)
		val verticalBias = (lowerOpacity - upperOpacity).coerceIn(-1f, 1f)
		val variation = 0.88f + 0.12f * (0.5f + 0.5f * sin(refinedIndex * 1.73f + sun.params.celestialProgress * 2.4f))
		sunShaftGeometry.originX = sun.centerX + normalizedX * radius * SUN_SHAFT_ORIGIN_SPAN
		sunShaftGeometry.originY = sun.centerY + verticalBias * radius * SUN_SHAFT_ORIGIN_VERTICAL_SPAN
		sunShaftGeometry.rotationDegrees = angle * 180f / PI.toFloat() - 90f
		sunShaftGeometry.outerReach = baseReach * (0.68f + 0.32f * strength) * variation
		sunShaftGeometry.innerReach = radius * (0.24f + 0.06f * abs(normalizedX))
		sunShaftGeometry.outerHalfWidth = radius * (0.55f + 0.35f * strength)
		sunShaftGeometry.tint = tint
		drawSunShaftWedge(canvas, sunShaftGeometry, alpha)
	}

	private fun sampleSunCloudEdgeProfile(sun: SunRenderContext, radius: Float, sampleEdges: Boolean): Boolean {
		sunOpticalTransmission = 1f
		if (!canSampleSunCloudProfile(sun.params)) {
			strongestSunCloudOpacity = 0f

			return false
		}

		val coverage = scatteredCloudCoverage(effectiveLowCloudiness(sun.params))
		val cloudTop = scatteredCloudTop(sun.width, sun.height)
		val offset = cumulusOffset(sun.width, sun.params, sun.timeSeconds, 0.008f + sun.params.windFactor * 0.016f, 1.5f, 0.78f, CLOUD_TEXTURE_VIEWPORTS)
		val deckHeight = if (sun.width < sun.height) { sun.height * 0.46f } else { sun.height * 0.40f }

		val step = nearCumulusStep(coverage)
		val lowerIndex = step.toInt().coerceAtMost(cumulusSteps.size - 1)
		val blend = step - lowerIndex
		val lowerAlpha = (CUMULUS_NEAR_ALPHA * sun.params.cloudScale).roundToInt().coerceIn(0, 255)
		val upperIndex = lowerIndex + 1
		val upperAlpha = nearCumulusGrowthAlpha(upperIndex, blend, sun.params.cloudScale)
		val sizeScale = cloudSizeScale(sun.params)
		val lowerSampler = cumulusSteps[lowerIndex].value.opacitySampler(sun.width, deckHeight, offset, cloudTop, lowerAlpha, sizeScale)
		if (lowerSampler == null) {
			strongestSunCloudOpacity = 0f

			return false
		}

		val upperSampler = if (upperAlpha > 0 && upperIndex < cumulusSteps.size) { cumulusSteps[upperIndex].value.opacitySampler(sun.width, deckHeight, offset, cloudTop, upperAlpha, sizeScale) } else { null }
		val rearAlpha = rearCumulusBankAlpha(sun.params)
		val rearGeometry = rearCumulusBankGeometry(sun.width, sun.height, sun.params, sun.timeSeconds, rearAlpha)

		sunOpticalTransmission = 1f - sampleSunCloudOpacity(lowerSampler, upperSampler, rearGeometry, rearAlpha, sun.centerX, sun.centerY)
		if (!sampleEdges) {
			return false
		}

		val strongestOpacity = sampleSunCloudRows(sun, radius, lowerSampler, upperSampler, rearGeometry, rearAlpha)
		strongestSunCloudOpacity = strongestOpacity
		val strongestEdge = computeSunCloudEdgeEnergy()

		return strongestOpacity > SUN_SHAFT_MIN_OBSTRUCTION && strongestEdge >= SUN_SHAFT_EDGE_THRESHOLD
	}

	private fun canSampleSunCloudProfile(params: SceneParams) =
		params.precipitation == null && effectiveLowCloudiness(params) > SCATTERED_CLOUD_FLOOR && observedOpaqueCloudiness(params) <= CLOUD_DECK_THRESHOLD && params.cloudScale > 0f

	private fun sampleSunCloudRows(sun: SunRenderContext, radius: Float, lowerSampler: CloudLayer.OpacitySampler, upperSampler: CloudLayer.OpacitySampler?, rearGeometry: CloudDrawGeometry?, rearAlpha: Int): Float {
		val sampleSpan = radius * SUN_SHAFT_SAMPLE_SPAN
		val upperY = sun.centerY - radius * SUN_SHAFT_SAMPLE_VERTICAL_OFFSET
		val lowerY = sun.centerY + radius * SUN_SHAFT_SAMPLE_VERTICAL_OFFSET
		var strongestOpacity = 0f
		for (index in 0 until SUN_SHAFT_PROFILE_SAMPLES) {
			val t = index / (SUN_SHAFT_PROFILE_SAMPLES - 1f)
			val x = sun.centerX - sampleSpan + sampleSpan * 2f * t
			val upperOpacity = sampleSunCloudOpacity(lowerSampler, upperSampler, rearGeometry, rearAlpha, x, upperY)
			val lowerOpacity = sampleSunCloudOpacity(lowerSampler, upperSampler, rearGeometry, rearAlpha, x, lowerY)
			sunCloudUpperSamples[index] = upperOpacity
			sunCloudLowerSamples[index] = lowerOpacity
			strongestOpacity = maxOf(strongestOpacity, upperOpacity, lowerOpacity)
		}

		return strongestOpacity
	}

	private fun sampleSunCloudOpacity(lowerSampler: CloudLayer.OpacitySampler, upperSampler: CloudLayer.OpacitySampler?, rearGeometry: CloudDrawGeometry?, rearAlpha: Int, x: Float, y: Float): Float {
		val lowerOpacity = lowerSampler.opacityAt(x, y)
		val upperOpacity = upperSampler?.opacityAt(x, y) ?: 0f
		val rearOpacity = if (rearGeometry != null) { rearCumulusBank.wrappedTextureOpacityAt(x, y, rearGeometry, rearAlpha) } else { 0f }

		return 1f - (1f - lowerOpacity) * (1f - upperOpacity) * (1f - rearOpacity)
	}

	private fun computeSunCloudEdgeEnergy(): Float {
		var strongestEdge = 0f
		for (index in 0 until SUN_SHAFT_PROFILE_SAMPLES) {
			val previous = (index - 1).coerceAtLeast(0)
			val next = (index + 1).coerceAtMost(SUN_SHAFT_PROFILE_SAMPLES - 1)
			val upper = sunCloudUpperSamples[index]
			val lower = sunCloudLowerSamples[index]
			val verticalContrast = abs(lower - upper)
			val upperHorizontalContrast = abs(sunCloudUpperSamples[next] - sunCloudUpperSamples[previous]) * 0.5f
			val lowerHorizontalContrast = abs(sunCloudLowerSamples[next] - sunCloudLowerSamples[previous]) * 0.5f
			val silhouetteContrast = maxOf(verticalContrast * SUN_SHAFT_VERTICAL_EDGE_WEIGHT, upperHorizontalContrast, lowerHorizontalContrast)
			val localOpacity = maxOf(upper, lower)
			val localTransmission = 1f - minOf(upper, lower)
			val energy = silhouetteContrast * (0.55f + 0.45f * localOpacity) * (0.65f + 0.35f * localTransmission)
			sunCloudEdgeEnergy[index] = energy
			strongestEdge = maxOf(strongestEdge, energy)
		}

		return strongestEdge
	}

	private fun drawSunShaftWedge(canvas: Canvas, shaft: SunShaftGeometry, alpha: Int) {
		if (shaft.outerReach <= shaft.innerReach || alpha <= 0) {
			return
		}

		val sprite = tile("sunShaft", SUN_SHAFT_SPRITE_WIDTH, SUN_SHAFT_SPRITE_HEIGHT) { buildSunShaftSprite(it, shaft.tint) }

		spriteDest.set(-shaft.outerHalfWidth, shaft.innerReach, shaft.outerHalfWidth, shaft.outerReach)
		glowPaint.color = Color.WHITE
		glowPaint.alpha = alpha
		val checkpoint = canvas.save()
		canvas.translate(shaft.originX, shaft.originY)
		canvas.rotate(shaft.rotationDegrees)
		canvas.drawBitmap(sprite, null, spriteDest, glowPaint)
		canvas.restoreToCount(checkpoint)
	}

	/** Smooth transverse and longitudinal falloff is rasterized once per scene tint, never on steady-state frames. */
	private fun buildSunShaftSprite(canvas: Canvas, tint: Int) {
		val pixels = IntArray(SUN_SHAFT_SPRITE_WIDTH * SUN_SHAFT_SPRITE_HEIGHT)
		for (y in 0 until SUN_SHAFT_SPRITE_HEIGHT) {
			val progress = y / (SUN_SHAFT_SPRITE_HEIGHT - 1f)
			val halfWidth = 0.03f + 0.47f * progress.pow(1.15f)
			val entrance = (progress / 0.08f).coerceIn(0f, 1f)
			val lengthFade = entrance * entrance * (3f - 2f * entrance) * (1f - progress).pow(1.9f)
			for (x in 0 until SUN_SHAFT_SPRITE_WIDTH) {
				val across = (x / (SUN_SHAFT_SPRITE_WIDTH - 1f) - 0.5f) / halfWidth
				val edgeFade = (1f - across * across).coerceAtLeast(0f)
				pixels[y * SUN_SHAFT_SPRITE_WIDTH + x] = withAlpha(tint, (255f * lengthFade * edgeFade * edgeFade).roundToInt())
			}
		}

		val bitmap = Bitmap.createBitmap(pixels, SUN_SHAFT_SPRITE_WIDTH, SUN_SHAFT_SPRITE_HEIGHT, Bitmap.Config.ARGB_8888)
		canvas.drawBitmap(bitmap, 0f, 0f, null)
		bitmap.recycle()
	}

	/**
	 * Cached deterministic camera-glare starburst between the white core and the broad atmospheric bloom.
	 * Dense hairline rays carry the compact glare while a few longer, weaker beams break the silhouette without forming broad petals.
	 */
	private fun buildSunCoronaBeamSprite(canvas: Canvas, core: Int, warmth: Float) {
		val size = SUN_CORONA_SPRITE_SIZE.toFloat()
		val center = size / 2f
		val random = Random(SUN_CORONA_SEED)
		val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
			style = Paint.Style.STROKE
			strokeCap = Paint.Cap.ROUND
		}

		val warm = sunCoronaColor(core, warmth)

		repeat(SUN_CORONA_BROAD_BEAM_COUNT) {
			drawSunCoronaBeam(
				canvas,
				brush,
				center,
				random.nextFloat(0f, TAU),
				center * random.nextFloat(SUN_CORONA_BROAD_INNER_MIN, SUN_CORONA_BROAD_INNER_MAX),
				center * random.nextFloat(SUN_CORONA_BROAD_OUTER_MIN, SUN_CORONA_BROAD_OUTER_MAX),
				size * random.nextFloat(SUN_CORONA_BROAD_WIDTH_MIN, SUN_CORONA_BROAD_WIDTH_MAX),
				random.nextFloat(SUN_CORONA_BROAD_ALPHA_MIN, SUN_CORONA_BROAD_ALPHA_MAX).roundToInt(),
				warm
			)
		}
	}

	private fun buildSunCoronaSprite(canvas: Canvas, core: Int, warmth: Float) {
		val size = SUN_CORONA_SPRITE_SIZE.toFloat()
		val center = size / 2f
		val random = sunCoronaRayRandom()
		val brush = Paint(Paint.ANTI_ALIAS_FLAG)
		val warm = sunCoronaColor(core, warmth)
		val rayGlowBlur = BlurMaskFilter(center * SUN_CORONA_RAY_GLOW_BLUR_FRACTION, BlurMaskFilter.Blur.NORMAL)
		val rayCoreBlur = BlurMaskFilter(center * SUN_CORONA_RAY_CORE_BLUR_FRACTION, BlurMaskFilter.Blur.NORMAL)

		brush.style = Paint.Style.FILL
		brush.shader = RadialGradient(
			center,
			center,
			center * SUN_CORONA_GLOW_REACH,
			intArrayOf(withAlpha(warm, 244), withAlpha(warm, 220), withAlpha(warm, 112), withAlpha(warm, 10), withAlpha(warm, 0)),
			floatArrayOf(0f, 0.22f, 0.48f, 0.76f, 1f),
			Shader.TileMode.CLAMP
		)

		canvas.drawCircle(center, center, center * SUN_CORONA_GLOW_REACH, brush)

		brush.style = Paint.Style.STROKE
		repeat(SUN_CORONA_FINE_RAY_COUNT) {
			if (random.nextFloat() < SUN_CORONA_FINE_RAY_SKIP_FRACTION) {
				return@repeat
			}

			val prominence = random.nextFloat().pow(SUN_CORONA_FINE_LENGTH_POWER)
			val angle = random.nextFloat(0f, TAU)
			val innerRadius = center * random.nextFloat(SUN_CORONA_FINE_INNER_MIN, SUN_CORONA_FINE_INNER_MAX)
			val width = size * random.nextFloat(SUN_CORONA_FINE_WIDTH_MIN, SUN_CORONA_FINE_WIDTH_MAX)
			val alphaJitter = random.nextFloat()
			val alphaProgress = lerp(alphaJitter, prominence, SUN_CORONA_FINE_ALPHA_LENGTH_BIAS)
			drawSunCoronaRay(
				canvas,
				brush,
				center,
				angle,
				innerRadius,
				center * lerp(SUN_CORONA_FINE_OUTER_MIN, SUN_CORONA_FINE_OUTER_MAX, prominence),
				width,
				lerp(SUN_CORONA_FINE_ALPHA_MIN, SUN_CORONA_FINE_ALPHA_MAX, alphaProgress).roundToInt(),
				warm,
				rayGlowBlur,
				rayCoreBlur
			)
		}

		repeat(SUN_CORONA_MEDIUM_RAY_COUNT) {
			drawSunCoronaSoftRay(
				canvas,
				brush,
				center,
				random.nextFloat(0f, TAU),
				center * random.nextFloat(SUN_CORONA_MEDIUM_INNER_MIN, SUN_CORONA_MEDIUM_INNER_MAX),
				center * random.nextFloat(SUN_CORONA_MEDIUM_OUTER_MIN, SUN_CORONA_MEDIUM_OUTER_MAX),
				size * random.nextFloat(SUN_CORONA_MEDIUM_WIDTH_MIN, SUN_CORONA_MEDIUM_WIDTH_MAX),
				random.nextFloat(SUN_CORONA_MEDIUM_ALPHA_MIN, SUN_CORONA_MEDIUM_ALPHA_MAX).roundToInt(),
				warm
			)
		}

		repeat(SUN_CORONA_LONG_RAY_COUNT) {
			drawSunCoronaSoftRay(
				canvas,
				brush,
				center,
				random.nextFloat(0f, TAU),
				center * random.nextFloat(SUN_CORONA_LONG_INNER_MIN, SUN_CORONA_LONG_INNER_MAX),
				center * random.nextFloat(SUN_CORONA_LONG_OUTER_MIN, SUN_CORONA_LONG_OUTER_MAX),
				size * random.nextFloat(SUN_CORONA_LONG_WIDTH_MIN, SUN_CORONA_LONG_WIDTH_MAX),
				random.nextFloat(SUN_CORONA_LONG_ALPHA_MIN, SUN_CORONA_LONG_ALPHA_MAX).roundToInt(),
				warm
			)
		}
	}

	private fun sunCoronaColor(core: Int, warmth: Float) = lerpColor(core, Color.rgb(255, 154, 18), warmth)

	private fun sunCoronaRayRandom() = Random(SUN_CORONA_SEED).also { random ->
		repeat(SUN_CORONA_RAY_LAYOUT_OFFSET_DRAWS) {
			random.nextFloat()
		}
	}

	private fun drawSunCoronaBeam(
		canvas: Canvas,
		brush: Paint,
		center: Float,
		angle: Float,
		innerRadius: Float,
		outerRadius: Float,
		width: Float,
		alpha: Int,
		color: Int
	) {
		val directionX = cos(angle)
		val directionY = sin(angle)
		val normalX = -directionY
		val normalY = directionX
		val startX = center + directionX * innerRadius
		val startY = center + directionY * innerRadius
		val middleRadius = lerp(innerRadius, outerRadius, SUN_CORONA_BROAD_MIDDLE_FRACTION)
		val middleX = center + directionX * middleRadius
		val middleY = center + directionY * middleRadius
		val endX = center + directionX * outerRadius
		val endY = center + directionY * outerRadius
		val startHalfWidth = width * SUN_CORONA_BROAD_START_WIDTH_SCALE / 2f
		val middleHalfWidth = width / 2f
		val endHalfWidth = width * SUN_CORONA_BROAD_END_WIDTH_SCALE / 2f
		val beam = Path().apply {
			moveTo(startX + normalX * startHalfWidth, startY + normalY * startHalfWidth)
			lineTo(middleX + normalX * middleHalfWidth, middleY + normalY * middleHalfWidth)
			lineTo(endX + normalX * endHalfWidth, endY + normalY * endHalfWidth)
			lineTo(endX - normalX * endHalfWidth, endY - normalY * endHalfWidth)
			lineTo(middleX - normalX * middleHalfWidth, middleY - normalY * middleHalfWidth)
			lineTo(startX - normalX * startHalfWidth, startY - normalY * startHalfWidth)
			close()
		}

		val lengthShader = LinearGradient(
			startX,
			startY,
			endX,
			endY,
			intArrayOf(
				withAlpha(color, 0),
				withAlpha(color, alpha),
				withAlpha(color, (alpha * SUN_CORONA_BROAD_MIDDLE_ALPHA_SCALE).roundToInt()),
				withAlpha(color, 0)
			),
			floatArrayOf(0f, SUN_CORONA_BROAD_INNER_STOP, SUN_CORONA_BROAD_MIDDLE_STOP, 1f),
			Shader.TileMode.CLAMP
		)

		val widthShader = LinearGradient(
			middleX - normalX * middleHalfWidth,
			middleY - normalY * middleHalfWidth,
			middleX + normalX * middleHalfWidth,
			middleY + normalY * middleHalfWidth,
			intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.WHITE, Color.TRANSPARENT),
			floatArrayOf(0f, SUN_CORONA_BROAD_EDGE_FADE, 1f - SUN_CORONA_BROAD_EDGE_FADE, 1f),
			Shader.TileMode.CLAMP
		)

		brush.style = Paint.Style.FILL
		brush.maskFilter = BlurMaskFilter(center * SUN_CORONA_BROAD_BLUR_FRACTION, BlurMaskFilter.Blur.NORMAL)
		brush.shader = ComposeShader(lengthShader, widthShader, PorterDuff.Mode.MULTIPLY)
		canvas.drawPath(beam, brush)
		brush.maskFilter = null
		brush.style = Paint.Style.STROKE
	}

	private fun drawSunCoronaSoftRay(
		canvas: Canvas,
		brush: Paint,
		center: Float,
		angle: Float,
		innerRadius: Float,
		outerRadius: Float,
		width: Float,
		alpha: Int,
		color: Int
	) {
		val directionX = cos(angle)
		val directionY = sin(angle)

		brush.style = Paint.Style.STROKE
		brush.strokeCap = Paint.Cap.ROUND
		brush.shader = null
		brush.maskFilter = BlurMaskFilter(center * SUN_CORONA_SOFT_RAY_BLUR_FRACTION, BlurMaskFilter.Blur.NORMAL)
		repeat(SUN_CORONA_SOFT_RAY_SEGMENTS) { index ->
			val nominalStart = index.toFloat() / SUN_CORONA_SOFT_RAY_SEGMENTS
			val nominalEnd = (index + 1f) / SUN_CORONA_SOFT_RAY_SEGMENTS
			val startProgress = (nominalStart - SUN_CORONA_SOFT_RAY_SEGMENT_OVERLAP).coerceAtLeast(0f)
			val endProgress = (nominalEnd + SUN_CORONA_SOFT_RAY_SEGMENT_OVERLAP).coerceAtMost(1f)
			val middleProgress = (nominalStart + nominalEnd) / 2f
			val widthScale = if (middleProgress <= SUN_CORONA_SOFT_RAY_WIDTH_PEAK) {
				lerp(SUN_CORONA_SOFT_RAY_START_WIDTH_SCALE, 1f, middleProgress / SUN_CORONA_SOFT_RAY_WIDTH_PEAK)
			} else {
				lerp(1f, SUN_CORONA_SOFT_RAY_END_WIDTH_SCALE, (middleProgress - SUN_CORONA_SOFT_RAY_WIDTH_PEAK) / (1f - SUN_CORONA_SOFT_RAY_WIDTH_PEAK))
			}

			val alphaScale = if (middleProgress <= SUN_CORONA_SOFT_RAY_ALPHA_PEAK) {
				lerp(SUN_CORONA_SOFT_RAY_START_ALPHA_SCALE, 1f, middleProgress / SUN_CORONA_SOFT_RAY_ALPHA_PEAK)
			} else {
				val fade = 1f - (middleProgress - SUN_CORONA_SOFT_RAY_ALPHA_PEAK) / (1f - SUN_CORONA_SOFT_RAY_ALPHA_PEAK)
				fade * fade
			}

			val startRadius = lerp(innerRadius, outerRadius, startProgress)
			val endRadius = lerp(innerRadius, outerRadius, endProgress)

			brush.strokeWidth = width * widthScale
			brush.color = withAlpha(color, (alpha * alphaScale).roundToInt().coerceIn(0, 255))
			canvas.drawLine(
				center + directionX * startRadius,
				center + directionY * startRadius,
				center + directionX * endRadius,
				center + directionY * endRadius,
				brush
			)
		}

		brush.maskFilter = null
	}

	private fun drawSunCoronaRay(
		canvas: Canvas,
		brush: Paint,
		center: Float,
		angle: Float,
		innerRadius: Float,
		outerRadius: Float,
		width: Float,
		alpha: Int,
		color: Int,
		glowBlur: BlurMaskFilter,
		coreBlur: BlurMaskFilter
	) {
		val directionX = cos(angle)
		val directionY = sin(angle)
		val startX = center + directionX * innerRadius
		val startY = center + directionY * innerRadius
		val endX = center + directionX * outerRadius
		val endY = center + directionY * outerRadius

		val glowAlpha = (alpha * SUN_CORONA_RAY_GLOW_ALPHA_SCALE).roundToInt()
		brush.strokeWidth = width * SUN_CORONA_RAY_GLOW_WIDTH_SCALE
		brush.maskFilter = glowBlur
		brush.shader = sunCoronaRayGradient(startX, startY, endX, endY, color, glowAlpha)
		canvas.drawLine(startX, startY, endX, endY, brush)

		brush.strokeWidth = width
		brush.maskFilter = coreBlur
		brush.shader = sunCoronaRayGradient(startX, startY, endX, endY, color, alpha)
		canvas.drawLine(startX, startY, endX, endY, brush)
		brush.maskFilter = null
	}

	private fun sunCoronaRayGradient(startX: Float, startY: Float, endX: Float, endY: Float, color: Int, alpha: Int) = LinearGradient(
		startX,
		startY,
		endX,
		endY,
		intArrayOf(
			withAlpha(color, 0),
			withAlpha(color, alpha),
			withAlpha(color, (alpha * SUN_CORONA_RAY_MIDDLE_ALPHA_SCALE).roundToInt()),
			withAlpha(color, 0)
		),
		floatArrayOf(0f, SUN_CORONA_RAY_INNER_STOP, SUN_CORONA_RAY_MIDDLE_STOP, 1f),
		Shader.TileMode.CLAMP
	)

	/** Broad lens haze around the direct sun, fading continuously so it never resolves into a visible circular ring. */
	private fun buildLensHaloSprite(canvas: Canvas) {
		val center = HALO_SPRITE_SIZE / 2f
		val radius = center * SUN_LENS_HALO_RADIUS_FRACTION
		val warm = Color.rgb(255, 238, 198)
		val brush = Paint(Paint.ANTI_ALIAS_FLAG)
		brush.shader = RadialGradient(
			center,
			center,
			radius,
			intArrayOf(
				withAlpha(warm, SUN_LENS_HALO_SPRITE_ALPHA),
				withAlpha(warm, (SUN_LENS_HALO_SPRITE_ALPHA * SUN_LENS_HALO_MIDDLE_ALPHA_SCALE).roundToInt()),
				withAlpha(warm, (SUN_LENS_HALO_SPRITE_ALPHA * SUN_LENS_HALO_OUTER_ALPHA_SCALE).roundToInt()),
				withAlpha(warm, 0)
			),
			floatArrayOf(0f, SUN_LENS_HALO_MIDDLE_STOP, SUN_LENS_HALO_OUTER_STOP, 1f),
			Shader.TileMode.CLAMP
		)

		canvas.drawCircle(center, center, radius, brush)
	}

	private fun lensHaloPhaseStrength(dayPhase: DayPhase, celestialProgress: Float) = when (dayPhase) {
		DayPhase.DAY -> 0.72f
		DayPhase.DAWN -> lerp(0.055f, 0.72f, dawnDaylightStrength(celestialProgress))
		DayPhase.DUSK -> 0.018f
		DayPhase.NIGHT -> 0f
	}

	/** A filled optical reflection with a broad translucent shoulder, so the ghost survives SCREEN compositing against a bright daytime sky without becoming a hollow ring. */
	private fun buildLensGhostSprite(canvas: Canvas, tint: Int) {
		val center = HALO_SPRITE_SIZE / 2f
		val brush = Paint(Paint.ANTI_ALIAS_FLAG)
		brush.shader = RadialGradient(
			center,
			center,
			center,
			intArrayOf(
				withAlpha(tint, 178),
				withAlpha(tint, 168),
				withAlpha(tint, 152),
				withAlpha(tint, 110),
				withAlpha(tint, 84),
				withAlpha(tint, 0)
			),
			floatArrayOf(0f, 0.30f, 0.62f, 0.82f, 0.90f, 0.96f),
			Shader.TileMode.CLAMP
		)

		canvas.drawCircle(center, center, center, brush)
	}

	/**
	 * The sun disc rasterized once per scene, the moon's counterpart.
	 * Natural light keeps its clipped-white center; Orange retains the selected warm core instead of bleaching it away.
	 */
	private fun buildSunSprite(canvas: Canvas, core: Int, preset: SunColorPreset) {
		val center = SUN_SPRITE_SIZE / 2f
		val brush = Paint(Paint.ANTI_ALIAS_FLAG)
		val hotCore = if (preset == SunColorPreset.ORANGE) { core } else { Color.WHITE }

		val innerShoulder = if (preset == SunColorPreset.ORANGE) { core } else { lighten(core, SUN_INNER_LIFT) }

		val softEdge = if (preset == SunColorPreset.ORANGE) { core } else { lighten(core, SUN_EDGE_LIFT) }

		val stops = intArrayOf(
			hotCore,
			hotCore,
			innerShoulder,
			withAlpha(softEdge, SUN_SHOULDER_ALPHA),
			withAlpha(softEdge, SUN_EDGE_ALPHA),
			withAlpha(core, 0)
		)

		val positions = floatArrayOf(0f, 0.13f * SUN_DISC_MARGIN, 0.30f * SUN_DISC_MARGIN, 0.50f * SUN_DISC_MARGIN, 0.72f * SUN_DISC_MARGIN, 1f)

		brush.shader = RadialGradient(center, center, center, stops, positions, Shader.TileMode.CLAMP)
		canvas.drawCircle(center, center, center, brush)
	}

	/**
	 * The anamorphic streak rasterized once per scene: a horizontal bar of light through the disc, brightest at its middle and gone by either end.
	 * Cylindrical lens elements smear a point source sideways, and the eye has learned to read that smear as "too bright to look at".
	 * Built as a vertical falloff masked by a horizontal one — a radial gradient cannot span a sprite this lopsided without clamping almost all of it away.
	 */
	private fun buildSunStreakSprite(canvas: Canvas, core: Int) {
		val width = SUN_STREAK_SPRITE_WIDTH.toFloat()
		val height = SUN_STREAK_SPRITE_HEIGHT.toFloat()
		val bright = lighten(core, 0.82f)
		val brush = Paint(Paint.ANTI_ALIAS_FLAG)

		brush.shader = LinearGradient(0f, 0f, 0f, height, intArrayOf(withAlpha(bright, 0), bright, withAlpha(bright, 0)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
		canvas.drawRect(0f, 0f, width, height, brush)

		// Taper the ends to nothing; without this the bar stops dead at the sprite edge and the seam is obvious against the sky.
		brush.shader = LinearGradient(0f, 0f, width, 0f, intArrayOf(withAlpha(bright, 0), bright, withAlpha(bright, 0)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
		brush.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
		canvas.drawRect(0f, 0f, width, height, brush)
	}

	private fun rainBuffer(size: Int): FloatArray {
		if (rainPoints.size < size) {
			rainPoints = FloatArray(size)
		}

		return rainPoints
	}

	companion object {
		internal fun shouldDrawOvercastBanks(cloudiness: Float, fogDensity: Float, hasPrecipitation: Boolean) =
			(cloudiness > CLOUD_DECK_THRESHOLD || hasPrecipitation) && (fogDensity < DENSE_FOG_CLOUD_CUTOFF || hasPrecipitation)

		internal fun overcastBankHeight(width: Float, height: Float, viewports: Float, heightScale: Float) =
			minOf(width * viewports / OVERCAST_SOURCE_ASPECT * heightScale, height * OVERCAST_MAX_BANK_HEIGHT_FRACTION)

		private const val STAR_SEED = 1L
		private const val PRECIP_SEED = 3L
		private const val BOLT_SEED = 5L
		private const val METEOR_SEED = 7L
		private const val HELICOPTER_SEED = 13L
		private const val SUN_CORONA_SEED = 17L
		private const val STAR_AREA_PER_STAR = 22_000f

		/** Length of one lightning scheduling slot; each slot hosts at most one strike, fired at a random moment within it. */
		private const val STRIKE_SLOT_SECONDS = 4.6f

		private const val FLASH_DURATION = 0.45f
		private const val SHEET_DURATION = 0.8f
		private const val ECHO_DELAY = 0.55f
		private const val AFTERGLOW_SECONDS = 0.5f
		private const val AFTERGLOW_PEAK = 0.12f

		/** Multiplies the slot seed for bolt/glow geometry, so geometry never replays the schedule's random draws. */
		private const val GEOMETRY_SEED_STRIDE = 1_000_003L

		private const val TAU = 6.2831855f
		private const val PI_F = 3.1415927f
		private const val DEGREES_TO_RADIANS = 0.017453292f

		/** Length of one meteor scheduling slot; roughly half the slots fire one meteor at a random moment. */
		private const val METEOR_SLOT_SECONDS = 149f

		private const val METEOR_DURATION = 0.8f

		/** Length of one helicopter scheduling slot over the metropolis; about half the slots host one crossing. */
		private const val HELICOPTER_SLOT_SECONDS = 193f

		private const val HELICOPTER_CROSSING_SECONDS = 26f

		/**
		 * Fog tiles are built at a quarter of the surface resolution and stretched at blit time to bound CPU-side blur work.
		 * Cloud sheets use their original textures directly and do not share this downscale.
		 */
		private const val TILE_DOWNSCALE = 4f

		private const val MOSTLY_CLEAR_THRESHOLD = 0.3f

		/** Below this cloudiness the sky is drawn empty: a genuinely clear day has no cumulus in it, not a faint suggestion of some. */
		private const val SCATTERED_CLOUD_FLOOR = 0.1f

		private const val CIRRUS_CLOUD_FLOOR = 0.1f
		private const val CIRRUS_VIEWPORTS = 3f
		private const val CIRRUS_TOP = 0.04f
		private const val CIRRUS_PORTRAIT_HEIGHT = 0.30f
		private const val CIRRUS_LANDSCAPE_HEIGHT = 0.26f
		private const val CIRRUS_ALPHA = 230f
		private const val CIRRUS_BASE_SPEED = 0.0015f
		private const val CIRRUS_WIND_SPEED = 0.004f
		private const val CIRRUS_GUST_SCALE = 0.25f
		private const val CIRRUS_PHASE = 0.13f

		/**
		 * The near cumulus deck draws very close to opaque, which is the whole point of moving coverage into the textures.
		 * A sunlit crown has to be able to reach white, and it cannot if the deck's own paint is holding it back.
		 */
		private const val CUMULUS_NEAR_ALPHA = 248f

		/** The far deck's repeat span: shorter than the near deck's, which is what makes the same kind of mass come out smaller and read as distant. */
		private const val CUMULUS_FAR_VIEWPORTS = 2.5f

		/** How far the far deck's tint is pulled toward the sky above it, standing in for the air between. */
		private const val CUMULUS_FAR_HAZE = 0.35f

		/** The far deck's opacity at the scattered-cloud floor, and how much more it gains by the overcast threshold. */
		private const val CUMULUS_FAR_MIN_ALPHA = 60f
		private const val CUMULUS_FAR_ALPHA_RANGE = 120f

		/** Cross-fade weights below this draw nothing, so the common case stays at two deck draws rather than three. */
		private const val CUMULUS_BLEND_FLOOR = 0.02f
		private const val CUMULUS_PARTLY_INDEX = 2

		private const val CLOUD_FORMATION_PORTRAIT_LIFT = 0.12f
		private const val CLOUD_FORMATION_LANDSCAPE_LIFT = 0.04f

		/** The raw effective low-cloud range, not the normalized scattered-cumulus population weight. */
		private const val PARTLY_BANK_START_COVERAGE = 0.70f
		private const val PARTLY_BANK_FULL_COVERAGE = 0.75f
		private const val PARTLY_BANK_VIEWPORTS = 1.72f
		private const val PARTLY_BANK_HEIGHT_SCALE = 0.58f
		private const val PARTLY_BANK_TOP = 0.27f
		private const val PARTLY_BANK_PHASE = 0.34f
		private const val PARTLY_BANK_HAZE = 0.34f
		private const val PARTLY_BANK_ALPHA = 0.055f

		private const val DENSE_FOG_CLOUD_CUTOFF = 0.8f
		private const val OVERCAST_SOURCE_ASPECT = 3f
		private const val OVERCAST_MAX_BANK_HEIGHT_FRACTION = 0.55f
		private const val OVERCAST_FAR_VIEWPORTS = 1.35f
		private const val OVERCAST_SUPPORT_VIEWPORTS = 1.15f
		private const val OVERCAST_HERO_VIEWPORTS = 1.03f
		private const val OVERCAST_BRIDGE_VIEWPORTS = 1.25f
		private const val OVERCAST_FAR_HEIGHT_SCALE = 1.10f
		private const val OVERCAST_SUPPORT_HEIGHT_SCALE = 1.00f
		private const val OVERCAST_HERO_HEIGHT_SCALE = 1.10f
		private const val OVERCAST_BRIDGE_HEIGHT_SCALE = 1.00f
		private const val OVERCAST_FAR_TOP = -0.02f
		private const val OVERCAST_SUPPORT_TOP = 0.17f
		private const val OVERCAST_HERO_TOP = 0.30f
		private const val OVERCAST_BRIDGE_TOP = 0.47f

		/** The upper deck is sampled toward the sun and upward across the spacing between the near and far formations. */
		private const val CUMULUS_CAST_SHADOW_HORIZONTAL_PROJECTION = 0.18f
		private const val CUMULUS_CAST_SHADOW_SOURCE_Y_PORTRAIT = 0.48f
		private const val CUMULUS_CAST_SHADOW_SOURCE_Y_LANDSCAPE = 0.41f

		/** Maximum lower-cloud darkening from a fully opaque upper cloud. */
		private const val CUMULUS_CAST_SHADOW_DAY_STRENGTH = 0.22f
		private const val CUMULUS_CAST_SHADOW_TWILIGHT_STRENGTH = 0.15f

		/** Severity at and above which rain becomes a downpour and snow a blizzard (thicker, faster, more slanted). */
		private const val HEAVY_SEVERITY = 0.85f

		/** Edge length of the square soft-dot sprites — big enough that even the largest blizzard flake only ever downscales it. */
		private const val SPRITE_SIZE = 64

		/** Edge length of the celestial halo sprite; the falloff is smooth enough that upscaling to the on-screen glow stays clean. */
		private const val HALO_SPRITE_SIZE = 256

		/**
		 * The sun's optical radius as a fraction of the shorter side.
		 * The direct disc feathers well inside this field, so the nominal size can stay comparable to the moon without returning to a flat painted ball.
		 */
		private const val SUN_RADIUS_FRACTION = 0.108f

		/** Edge length of the pre-rendered sun disc sprite, matching the moon's so both discs upscale identically. */
		private const val SUN_SPRITE_SIZE = 256

		/** The sun disc fills this fraction of its sprite radius; the remainder carries the feathered atmospheric edge. */
		private const val SUN_DISC_MARGIN = 0.84f
		private const val SUN_DIRECT_BODY_SCALE = 1.30f
		private const val SUN_DIRECT_DISC_SCALE = 0.64f

		/** Cached camera-glare geometry and on-screen reach around the compact overexposed source. */
		private const val SUN_CORONA_SPRITE_SIZE = 512
		private const val SUN_CORONA_FINE_RAY_COUNT = 144
		private const val SUN_CORONA_MEDIUM_RAY_COUNT = 6
		private const val SUN_CORONA_LONG_RAY_COUNT = 3
		private const val SUN_CORONA_BROAD_BEAM_COUNT = 3
		private const val SUN_CORONA_RAY_LAYOUT_OFFSET_DRAWS = 15
		private const val SUN_CORONA_REACH = 2.85f
		private const val SUN_CORONA_ALPHA = 255f
		private const val SUN_CORONA_BEAM_GLOW_ALPHA_SCALE = 0.58f
		private const val SUN_CORONA_COLOR_ALPHA_SCALE = 0.80f
		private const val SUN_CORONA_GLOW_ALPHA_SCALE = 0.42f
		private const val SUN_CORONA_FINE_RAY_SKIP_FRACTION = 0.18f
		private const val SUN_CORONA_FINE_LENGTH_POWER = 1.72f
		private const val SUN_CORONA_FINE_INNER_MIN = 0.014f
		private const val SUN_CORONA_FINE_INNER_MAX = 0.050f
		private const val SUN_CORONA_FINE_OUTER_MIN = 0.24f
		private const val SUN_CORONA_FINE_OUTER_MAX = 0.66f
		private const val SUN_CORONA_FINE_WIDTH_MIN = 0.0019f
		private const val SUN_CORONA_FINE_WIDTH_MAX = 0.0039f
		private const val SUN_CORONA_FINE_ALPHA_MIN = 28f
		private const val SUN_CORONA_FINE_ALPHA_MAX = 108f
		private const val SUN_CORONA_FINE_ALPHA_LENGTH_BIAS = 0.72f
		private const val SUN_CORONA_MEDIUM_INNER_MIN = 0.020f
		private const val SUN_CORONA_MEDIUM_INNER_MAX = 0.070f
		private const val SUN_CORONA_MEDIUM_OUTER_MIN = 0.38f
		private const val SUN_CORONA_MEDIUM_OUTER_MAX = 0.56f
		private const val SUN_CORONA_MEDIUM_WIDTH_MIN = 0.0030f
		private const val SUN_CORONA_MEDIUM_WIDTH_MAX = 0.0060f
		private const val SUN_CORONA_MEDIUM_ALPHA_MIN = 16f
		private const val SUN_CORONA_MEDIUM_ALPHA_MAX = 42f
		private const val SUN_CORONA_LONG_INNER_MIN = 0.020f
		private const val SUN_CORONA_LONG_INNER_MAX = 0.070f
		private const val SUN_CORONA_LONG_OUTER_MIN = 0.58f
		private const val SUN_CORONA_LONG_OUTER_MAX = 0.78f
		private const val SUN_CORONA_LONG_WIDTH_MIN = 0.0010f
		private const val SUN_CORONA_LONG_WIDTH_MAX = 0.0028f
		private const val SUN_CORONA_LONG_ALPHA_MIN = 50f
		private const val SUN_CORONA_LONG_ALPHA_MAX = 100f
		private const val SUN_CORONA_BROAD_INNER_MIN = 0.025f
		private const val SUN_CORONA_BROAD_INNER_MAX = 0.075f
		private const val SUN_CORONA_BROAD_OUTER_MIN = 0.54f
		private const val SUN_CORONA_BROAD_OUTER_MAX = 0.80f
		private const val SUN_CORONA_BROAD_WIDTH_MIN = 0.014f
		private const val SUN_CORONA_BROAD_WIDTH_MAX = 0.030f
		private const val SUN_CORONA_BROAD_ALPHA_MIN = 16f
		private const val SUN_CORONA_BROAD_ALPHA_MAX = 34f
		private const val SUN_CORONA_BROAD_START_WIDTH_SCALE = 0.28f
		private const val SUN_CORONA_BROAD_END_WIDTH_SCALE = 0.015f
		private const val SUN_CORONA_BROAD_MIDDLE_FRACTION = 0.28f
		private const val SUN_CORONA_BROAD_BLUR_FRACTION = 0.030f
		private const val SUN_CORONA_BROAD_INNER_STOP = 0.04f
		private const val SUN_CORONA_BROAD_MIDDLE_STOP = 0.36f
		private const val SUN_CORONA_BROAD_MIDDLE_ALPHA_SCALE = 0.14f
		private const val SUN_CORONA_BROAD_EDGE_FADE = 0.44f
		private const val SUN_CORONA_SOFT_RAY_SEGMENTS = 9
		private const val SUN_CORONA_SOFT_RAY_SEGMENT_OVERLAP = 0.035f
		private const val SUN_CORONA_SOFT_RAY_START_WIDTH_SCALE = 0.28f
		private const val SUN_CORONA_SOFT_RAY_END_WIDTH_SCALE = 0.04f
		private const val SUN_CORONA_SOFT_RAY_WIDTH_PEAK = 0.15f
		private const val SUN_CORONA_SOFT_RAY_ALPHA_PEAK = 0.10f
		private const val SUN_CORONA_SOFT_RAY_START_ALPHA_SCALE = 0.24f
		private const val SUN_CORONA_SOFT_RAY_BLUR_FRACTION = 0.0115f
		private const val SUN_CORONA_RAY_GLOW_WIDTH_SCALE = 1.8f
		private const val SUN_CORONA_RAY_GLOW_ALPHA_SCALE = 0.22f
		private const val SUN_CORONA_RAY_GLOW_BLUR_FRACTION = 0.0045f
		private const val SUN_CORONA_RAY_CORE_BLUR_FRACTION = 0.0005f
		private const val SUN_CORONA_RAY_INNER_STOP = 0.020f
		private const val SUN_CORONA_RAY_MIDDLE_STOP = 0.42f
		private const val SUN_CORONA_RAY_MIDDLE_ALPHA_SCALE = 0.32f
		private const val SUN_CORONA_DAY_WARMTH = 0.94f
		private const val SUN_CORONA_TWILIGHT_WARMTH = 0.96f
		private const val SUN_CORONA_GLOW_REACH = 0.46f
		private const val SUN_CORONA_CLOUD_MIN_STRENGTH = 0f
		private const val SUN_CORONA_FADE_START_CLOUDINESS = 0.70f
		private const val SUN_CORONA_DAWN_SCALE = 0.92f
		private const val SUN_CORONA_DAWN_ALPHA = 0.70f
		private const val SUN_CORONA_DUSK_SCALE = 0.78f
		private const val SUN_CORONA_DUSK_ALPHA = 0.58f

		/** Cloud-edge-driven atmospheric sunbeams. */
		private const val SUN_SHAFT_PROFILE_SAMPLES = 33
		private const val SUN_SHAFT_SAMPLE_SPAN = 1.28f
		private const val SUN_SHAFT_SAMPLE_VERTICAL_OFFSET = 0.34f
		private const val SUN_SHAFT_VERTICAL_EDGE_WEIGHT = 0.82f
		private const val SUN_SHAFT_EDGE_THRESHOLD = 0.075f
		private const val SUN_SHAFT_MIN_OBSTRUCTION = 0.07f
		private const val SUN_SHAFT_REACH_FRACTION = 0.62f
		private const val SUN_SHAFT_DIVERGENCE = 0.26f
		private const val SUN_SHAFT_ORIGIN_SPAN = 1.28f
		private const val SUN_SHAFT_ORIGIN_VERTICAL_SPAN = 0.34f
		private const val SUN_SHAFT_MAX_ALPHA = 64
		private const val SUN_SHAFT_MAX_RAYS = 6
		private const val SUN_SHAFT_MIN_PEAK_GAP = 3
		private const val SUN_SHAFT_SPRITE_WIDTH = 64
		private const val SUN_SHAFT_SPRITE_HEIGHT = 256

		private const val CLEAR_SUN_GLARE_REACH = 5.6f
		private const val CLEAR_SUN_GLARE_ALPHA = 100f

		/** How far the inner shoulder is lifted toward white before easing into the warmer limb. */
		private const val SUN_INNER_LIFT = 0.78f

		/** How far the fading shoulder is lifted toward white before it disappears into the ray field. */
		private const val SUN_EDGE_LIFT = 0.48f

		/** Alpha through the warm shoulder before the final transparent feather. */
		private const val SUN_SHOULDER_ALPHA = 164

		/** Alpha at the nominal limb before the final transparent feather. */
		private const val SUN_EDGE_ALPHA = 18

		/** Bloom reach as a multiple of the disc radius: a faint air wash and a tight source-adjacent pass. */
		private const val SUN_BLOOM_FAR = 3.4f
		private const val SUN_BLOOM_NEAR = 1.32f

		/** Peak alpha of each bloom pass before the restrained breathing scales it. */
		private const val SUN_BLOOM_FAR_ALPHA = 10f
		private const val SUN_BLOOM_NEAR_ALPHA = 60f

		/** Broad irregular bloom used when cloud or fog transmits the sun; fog remains diffuse-only while overcast may retain a faint limb. */
		private const val SUN_VEILED_BLOOM_REACH = 7.2f
		private const val SUN_VEILED_BLOOM_ALPHA = 138f
		private const val SUN_VEILED_MAX_STRENGTH = 0.68f
		private const val SUN_VEILED_MIN_STRENGTH = 0.42f

		/** The hidden solar limb only survives the cloudy transition; once the overcast deck takes over, the broad atmospheric glow is the only visible sun cue. */
		/** Broad transmitted daylight drawn after the overcast sheets so the source remains perceptible without restoring a circular disc. */
		private const val SUN_OVERCAST_TRANSMISSION_REACH = 7.2f
		private const val SUN_OVERCAST_TRANSMISSION_MAX_ALPHA = 78f
		private const val SUN_OVERCAST_TRANSMISSION_MIN_ALPHA = 48f
		private const val SUN_OVERCAST_CORE_REACH = 3.6f
		private const val SUN_OVERCAST_CORE_MAX_ALPHA = 58f
		private const val SUN_OVERCAST_CORE_MIN_ALPHA = 32f

		/** The atmospheric sprite uses a pale source color and a long falloff inside each overlapping lobe. */
		private const val SUN_ATMOSPHERE_LIFT = 0.72f
		private const val SUN_ATMOSPHERE_MIDDLE_STOP = 0.44f
		private const val SUN_ATMOSPHERE_MIDDLE_ALPHA = 0.32f

		/** Keeps the cloudy-sky air wash at roughly its old absolute size after shrinking the direct disc. */
		private const val SUN_CUMULUS_VEIL_REACH = 5f

		/** The streak sprite is long and thin; only its width needs resolution, since the vertical falloff is a single soft gradient. */
		private const val SUN_STREAK_SPRITE_WIDTH = 512
		private const val SUN_STREAK_SPRITE_HEIGHT = 32

		/** Half-length of the streak as a multiple of the disc radius and its height relative to that half-length. */
		private const val SUN_STREAK_REACH = 3.4f
		private const val SUN_STREAK_ASPECT = 0.11f

		/** Peak alpha of the streak before the restrained breathing scales it. */
		private const val SUN_STREAK_ALPHA = 18f
		private const val LENS_FLARE_MOTION_MAX_SHIFT = 0.12f
		private const val LENS_FLARE_RAINBOW_SHIFT_FACTOR = 0.35f

		/** Large optical haze around the direct sun; its cached sprite is brightest inside and fades continuously through the outer atmosphere. */
		private const val SUN_LENS_HALO_REACH = 5.6f
		private const val SUN_LENS_HALO_ALPHA = 58f
		/** The submitted artwork already supplies near-source bloom; additional wide optical haze stays restrained. */
		private const val RADIANT_LENS_HALO_ALPHA_SCALE = 0.25f
		private const val SUN_LENS_HALO_AXIS_OFFSET = 0.18f
		private const val SUN_LENS_HALO_RADIUS_FRACTION = 0.72f
		private const val SUN_LENS_HALO_SPRITE_ALPHA = 24
		private const val SUN_LENS_HALO_MIDDLE_ALPHA_SCALE = 0.22f
		private const val SUN_LENS_HALO_OUTER_ALPHA_SCALE = 0.04f
		private const val SUN_LENS_HALO_MIDDLE_STOP = 0.42f
		private const val SUN_LENS_HALO_OUTER_STOP = 0.66f

		/** Fraction of a soft-dot sprite's radius that is solid color before the fade to transparent begins. */
		private const val DOT_CORE_STOP = 0.5f

		/** Soft dots wrap this far past both screen edges, so their halos never pop in or out at the border. */
		private const val FLAKE_WRAP_PAD = 32f

		/** Minimum vertical wrap margin for rain and sleet streaks; [rainWrapPad] expands it when viewport-scaled streaks are longer so no re-laned tip flashes at the top edge. */
		internal const val RAIN_WRAP_PAD = 120f

		/** Offsets the cycle when hashing a particle's sway phase, so phase and lane draw from different parts of the hash space. */
		private const val SWAY_PHASE_SALT = 373

		/** Shifts close-drop indices into their own hash namespace so they never mirror a far or near streak's lane. */
		private const val CLOSE_DROP_LANE_OFFSET = 100_000

		private const val CLOSE_RAIN_SPRITE_WIDTH = 32
		private const val CLOSE_RAIN_SPRITE_HEIGHT = 128
		private const val MAX_CLOSE_RAIN_DROPS = 18
		internal const val MAX_CLOSE_RAIN_LENGTH = 78f
		internal const val MAX_CLOSE_RAIN_WIDTH = 8.2f
		internal const val MAX_NEAR_RAIN_LENGTH = 74f

		private val FAR_FAINT_RAIN = RainStreakSpec(
			seed = PRECIP_SEED,
			laneOffset = 0,
			minLength = 10f,
			maxLength = 26f,
			velocity = 540f,
			coreWidth = 0.75f,
			coreAlpha = 32
		)

		private val FAR_MEDIUM_RAIN = RainStreakSpec(
			seed = PRECIP_SEED + 3L,
			laneOffset = 50_000,
			minLength = 16f,
			maxLength = 38f,
			velocity = 720f,
			coreWidth = 0.90f,
			coreAlpha = 48
		)

		private val NEAR_SOFT_RAIN = RainStreakSpec(
			seed = PRECIP_SEED + 1L,
			laneOffset = 1,
			minLength = 24f,
			maxLength = 56f,
			velocity = 1020f,
			coreWidth = 1.05f,
			coreAlpha = 52
		)

		private val NEAR_CRISP_RAIN = RainStreakSpec(
			seed = PRECIP_SEED + 4L,
			laneOffset = 75_001,
			minLength = 34f,
			maxLength = MAX_NEAR_RAIN_LENGTH,
			velocity = 1220f,
			haloWidth = 1.25f,
			haloAlpha = 38,
			coreWidth = 1.05f,
			coreAlpha = 64,
			trimFraction = 0.40f
		)

		private val SLEET_STREAKS = RainStreakSpec(
			seed = PRECIP_SEED,
			laneOffset = 0,
			minLength = 14f,
			maxLength = 26f,
			velocity = 820f,
			haloWidth = 1.25f,
			haloAlpha = 38,
			coreWidth = 1.05f,
			coreAlpha = 64,
			trimFraction = 0.40f
		)
	}
}

/** Wrapping margin past both vertical edges so even the longest rotated foreground drop wraps completely offscreen. */
internal fun rainWrapPad(lengthScale: Float, widthScale: Float, stretch: Float): Float {
	val maxDropVertical = maxOf(SceneRenderer.MAX_NEAR_RAIN_LENGTH, SceneRenderer.MAX_CLOSE_RAIN_LENGTH) * stretch * lengthScale + SceneRenderer.MAX_CLOSE_RAIN_WIDTH * widthScale

	return maxOf(SceneRenderer.RAIN_WRAP_PAD, maxDropVertical * 1.05f)
}

private class RainLayerMetrics {
	var span = 0f
	var wrapPad = 0f
	var lengthScale = 1f
	var widthScale = 1f
	var strokeScale = 1f
	var speedScale = 1f
	var slant = 0f
	var stretch = 1f
	var speed = 1f
	var timeSeconds = 0f
	var flash = 0f

	fun configure(width: Float, height: Float, slant: Float, timeSeconds: Float, severity: Float, flash: Float) {
		val severityFactor = rainMotionFactor(severity)
		speed = lerp(0.82f, 1.32f, severityFactor)
		stretch = lerp(0.72f, 1.3f, severityFactor)
		lengthScale = (height / 780f).coerceIn(0.55f, 3f)
		widthScale = (minOf(width, height) / 360f).coerceIn(0.65f, 3f)
		strokeScale = lerp(0.95f, 1.55f, ((widthScale - 0.65f) / 2.35f).coerceIn(0f, 1f))
		speedScale = lerp(0.85f, 1.75f, ((lengthScale - 0.55f) / 2.45f).coerceIn(0f, 1f))
		wrapPad = rainWrapPad(lengthScale, widthScale, stretch)
		span = height + wrapPad * 2f
		this.slant = slant
		this.timeSeconds = timeSeconds
		this.flash = flash
	}
}

private class RainStreakSpec(
	val seed: Long,
	val laneOffset: Int,
	val minLength: Float,
	val maxLength: Float,
	val velocity: Float,
	val haloWidth: Float = 0f,
	val haloAlpha: Int = 0,
	val coreWidth: Float,
	val coreAlpha: Int,
	val trimFraction: Float = 0f
)

/** One shared, offline-generated diffraction mask; each renderer keeps only its tint and draw state. */
private class SunGlareLayer(private val resources: Resources) {
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
		xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
	}

	private val destination = RectF()
	private var previousTint = 0

	fun draw(canvas: Canvas, centerX: Float, centerY: Float, reach: Float, tint: Int, alpha: Int) {
		val bitmap = source ?: loadTexture()
		if (tint != previousTint) {
			paint.colorFilter = LightingColorFilter(tint, 0)
			previousTint = tint
		}

		paint.alpha = alpha.coerceIn(0, 255)
		destination.set(centerX - reach, centerY - reach, centerX + reach, centerY + reach)
		canvas.drawBitmap(bitmap, null, destination, paint)
	}

	private fun loadTexture() = synchronized(SunGlareLayer::class.java) {
		source ?: checkNotNull(
			BitmapFactory.decodeResource(
				resources,
				R.drawable.sun_aperture_glare,
				BitmapFactory.Options().apply { inScaled = false }
			)
		).also { source = it }
	}

	companion object {
		@Volatile
		private var source: Bitmap? = null
	}
}

/** A cached, core-preserving falloff of the submitted artwork, anchored by its measured solar core rather than its sheet bounds. */
private class RadiantSunLayer(private val resources: Resources) {
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val destination = RectF()
	val textureReady: Boolean
		get() = source != null

	fun prewarm() {
		if (textureReady) {
			return
		}

		synchronized(RadiantSunLayer::class.java) {
			if (source == null) {
				val options = BitmapFactory.Options().apply { inScaled = false }

				val original = checkNotNull(BitmapFactory.decodeResource(resources, R.drawable.sun_radiant, options))
				try {
					source = softenedTexture(original)
				} finally {
					original.recycle()
				}
			}
		}
	}

	fun draw(canvas: Canvas, centerX: Float, centerY: Float, discRadius: Float, params: SceneParams, visibility: Float) {
		val bitmap = source ?: return
		val scale = discRadius * CORE_DISC_FRACTION / SOURCE_CORE_RADIUS
		val left = centerX - SOURCE_CORE_X * scale
		val top = centerY - SOURCE_CORE_Y * scale
		destination.set(left, top, left + bitmap.width * scale, top + bitmap.height * scale)
		paint.alpha = sunAlpha(255f, visibility)
		paint.colorFilter = colorFilters[params.dayPhase.ordinal][params.sunColorPreset.ordinal]
		canvas.drawBitmap(bitmap, null, destination, paint)
	}

	/** Conditions alpha once, keeping the bright core intact while removing the opaque outer annulus, distant baked blob, and exposed sheet edges. */
	private fun softenedTexture(original: Bitmap): Bitmap {
		val width = original.width
		val height = original.height
		val pixels = IntArray(width * height)
		original.getPixels(pixels, 0, width, 0, 0, width, height)
		val innerRadiusSquared = GLOW_INNER_RADIUS * GLOW_INNER_RADIUS
		val outerRadiusSquared = GLOW_OUTER_RADIUS * GLOW_OUTER_RADIUS
		val inverseFalloffSpan = 1f / (outerRadiusSquared - innerRadiusSquared)
		for (y in 0 until height) {
			val dy = y - SOURCE_CORE_Y
			val verticalDistanceSquared = dy * dy
			for (x in 0 until width) {
				val index = y * width + x
				val color = pixels[index]
				if (Color.alpha(color) == 0) {
					continue
				}

				val dx = x - SOURCE_CORE_X
				val distanceSquared = dx * dx + verticalDistanceSquared
				if (distanceSquared >= outerRadiusSquared) {
					pixels[index] = Color.TRANSPARENT
				} else if (distanceSquared > innerRadiusSquared) {
					val progress = (distanceSquared - innerRadiusSquared) * inverseFalloffSpan
					val remaining = 1f - progress
					val falloff = remaining * remaining * (1f + 2f * progress)
					val alpha = (Color.alpha(color) * falloff * falloff).roundToInt()
					pixels[index] = (color and 0x00FFFFFF) or (alpha shl 24)
				}
			}
		}

		return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
	}

	private companion object {
		@Volatile
		var source: Bitmap? = null

		// Increase the warmth already painted into the glow without tinting the white center.
		val softYellowFilter = ColorMatrixColorFilter(
			floatArrayOf(
				1f,
				0f,
				0f,
				0f,
				0f,

				0f,
				1f,
				0f,
				0f,
				0f,

				-0.3f,
				0f,
				1.3f,
				0f,
				0f,

				0f,
				0f,
				0f,
				1f,
				0f
			)
		)

		val colorFilters = Array(DayPhase.entries.size) { phase ->
			Array(SunColorPreset.entries.size) { preset ->
				val color = SunColorPreset.entries[preset]
				if (color == SunColorPreset.SOFT_YELLOW) {
					softYellowFilter
				} else {
					LightingColorFilter(sunColor(DayPhase.entries[phase], color), 0)
				}
			}
		}

		// Measured from the submitted 1254×1254 RGBA PNG: the clipped-white core is near (596, 488), with an approximately 88px radius.
		const val SOURCE_CORE_X = 596.175f
		const val SOURCE_CORE_Y = 488.061f
		const val SOURCE_CORE_RADIUS = 88f

		// Match the compact white-to-shoulder portion of Classic's feathered disc, not the full bloom in either style.
		const val CORE_DISC_FRACTION = 0.22f

		// Preserve the core and short rays; the smooth support ends before the closest source border.
		const val GLOW_INNER_RADIUS = SOURCE_CORE_RADIUS * 1.75f
		const val GLOW_OUTER_RADIUS = SOURCE_CORE_RADIUS * 4.75f
	}
}

/**
 * Shift the crop within the photo first, zooming uniformly only when the requested displacement would expose an edge.
 * Cropping through a source rect beats scaling past the destination's edges: the blit then rasterizes only the pixels that land on screen.
 * A zero or negative source or destination dimension short-circuits to the source bounds instead of dividing by zero, which is an empty rect only when the source itself is empty.
 */
internal fun photoSourceRect(sourceWidth: Int, sourceHeight: Int, destinationWidth: Float, destinationHeight: Float, verticalOffset: Float = 0f): Rect {
	/*
	 * The fields are assigned directly because the mockable android.jar that JVM unit tests run against stubs out Rect's constructors and its `set`, which would hand every test a 0x0 rect.
	 * On a device this is precisely what `Rect(left, top, right, bottom)` does, so the arithmetic stays testable without dragging in Robolectric.
	 */
	val crop = Rect()
	crop.right = sourceWidth
	crop.bottom = sourceHeight

	if (sourceWidth <= 0 || sourceHeight <= 0 || destinationWidth <= 0f || destinationHeight <= 0f) {
		return crop
	}

	val aspect = destinationWidth / destinationHeight
	val cropHeight = minOf(sourceWidth / aspect, sourceHeight / (1f + 2f * abs(verticalOffset)))
	val height = cropHeight.roundToInt().coerceIn(1, sourceHeight)
	val width = (cropHeight * aspect).roundToInt().coerceIn(1, sourceWidth)
	crop.left = (sourceWidth - width) / 2
	crop.right = crop.left + width
	crop.top = ((sourceHeight - height) / 2 + (height * verticalOffset).roundToInt()).coerceIn(0, sourceHeight - height)
	crop.bottom = crop.top + height

	return crop
}

/** Invokes [draw] at [cx] and again wrapped to the opposite edge when within [reach], so a tile scrolls seamlessly. */
private inline fun wrapX(width: Float, cx: Float, reach: Float, draw: (Float) -> Unit) {
	draw(cx)

	if (cx > width - reach) {
		draw(cx - width)
	}

	if (cx < reach) {
		draw(cx + width)
	}
}

/** The diffuse lunar halo keeps its phase-weighted attenuation; surface detail uses a spatial mask instead. */
internal fun moonCloudTransmittance(localOpacity: Float): Float {
	if (!localOpacity.isFinite()) {
		return 1f
	}

	return (1f - localOpacity.coerceIn(0f, 1f)).pow(0.75f)
}

private fun showsNightSky(params: SceneParams) = params.precipitation == null && params.fogDensity <= 0f && observedOpaqueCloudiness(params) <= 0.75f

/** Dry daylight keeps either a full or veiled sun, while the moon remains limited to a clear, fog-free sky. */
private fun showsCelestialBody(params: SceneParams) = if (params.dayPhase == DayPhase.NIGHT) { showsNightSky(params) } else { params.precipitation == null }

/** Fair-weather cloud geometry scale, clamped defensively for direct [SceneParams] construction in tests and previews. */
private fun cloudSizeScale(params: SceneParams) = normalizeCloudSizeScale(params.cloudSizeScale)

/** The scattered-cloud air wash belongs to the visible sun and never appears at night. */
internal fun showsSunVeil(params: SceneParams) = params.sunStyle != SunStyle.EDGE_RAYS && params.sunVisible && params.dayPhase != DayPhase.NIGHT

/** A heavy dry deck still transmits a broad patch of daylight even when the solar limb itself is no longer visible. */
private fun showsOvercastSunTransmission(params: SceneParams) = params.sunStyle != SunStyle.EDGE_RAYS && params.sunVisible && params.dayPhase != DayPhase.NIGHT && params.precipitation == null && params.fogDensity <= 0f && !params.thunder && observedOpaqueCloudiness(params) > CLOUD_DECK_THRESHOLD

/** Blue-sky cloud edges retain their ray strength until the final transition to overcast. */
internal fun sunShaftDeckFade(cloudiness: Float) = unlerp(CLOUD_DECK_THRESHOLD, SUN_SHAFT_FADE_START_CLOUDINESS, cloudiness).coerceIn(0f, 1f)

/** Dry scattered clouds obscure the direct sun by their silhouettes, not by graying every open gap. */
internal fun showsDirectSun(params: SceneParams) = params.sunVisible && params.dayPhase != DayPhase.NIGHT && params.precipitation == null && params.fogDensity <= 0f && !params.thunder && observedOpaqueCloudiness(params) <= DIRECT_SUN_MAX_CLOUDINESS

internal fun directSunCloudFade(params: SceneParams): Float {
	val cloudiness = maxOf(observedOpaqueCloudiness(params), effectiveOpaqueCloudiness(params))
	val clearFraction = ((DIRECT_SUN_MAX_CLOUDINESS - cloudiness) / 0.55f).coerceIn(0f, 1f)

	return clearFraction * clearFraction * (3f - 2f * clearFraction)
}

/** Camera optics require the lens-flare preference and a direct, fair-weather sun. */
internal fun showsLensFlare(params: SceneParams) = params.sunStyle != SunStyle.EDGE_RAYS && params.lensFlareEnabled && showsDirectSun(params)

/**
 * Whether sensor-driven lens flare reflections can currently be drawn.
 * Gates collection to scenes where the optical reflections are actually visible so sensors don't stay active needlessly.
 */
internal fun lensFlareMotionActive(params: SceneParams) =
	params.lensFlareMotionEnabled &&
		showsLensFlare(params) &&
		sunVisibility(params.dayPhase, params.celestialProgress) > 0f

/** Helicopters fly in weather birds won't — night included, that's when the blinking light pays off — but storms, fog, and a heavy deck still ground them. */
private fun showsHelicopter(params: SceneParams) = params.precipitation == null && params.fogDensity <= 0f && effectiveOpaqueCloudiness(params) < 0.55f && !params.thunder

private fun birdColor(dayPhase: DayPhase) = when (dayPhase) {
	DayPhase.DAY -> Color.argb(120, 38, 48, 62)
	else -> Color.argb(140, 26, 26, 38)
}

private fun showsHaze(params: SceneParams) = params.precipitation != null || params.fogDensity > 0f || observedOpaqueCloudiness(params) > 0.75f

private const val PRECIPITATION_SCALE_EXPONENT = 0.5f

private const val DIRECT_SUN_MAX_CLOUDINESS = 0.75f
private const val SUN_VEILED_STRENGTH_START_CLOUDINESS = 0.55f
private const val SUN_SHAFT_FADE_START_CLOUDINESS = 0.70f
private const val SUN_CLEAR_GLARE_MAX_CLOUDINESS = 0.55f
private const val SUNSET_FADE_START = 0.15f
private const val SUNSET_FADE_END = 0.92f

private const val CLOUD_DECK_THRESHOLD = 0.75f

internal const val MAX_WIND_SLANT = 1.4f

internal const val PRECIPITATION_HORIZONTAL_PAD = 100f

/** Maps the categorical rain severity bands onto a 0..1 motion range, clamped so malformed provider values cannot exaggerate the animation. */
internal fun rainMotionFactor(severity: Float) = unlerp(SEVERITY_DRIZZLE, 1f, severity)

/**
 * Slant of falling rain streaks, derived from the gust factor, measured precipitation, and the user's intensity preference.
 * [observed] is continuous even though forecast severity is categorical, so it supplies the intermediate lean that live weather can actually produce.
 * The scale multiplies the whole expression including its calm floor, so the slider spans its full range rather than being diluted by a fixed base.
 * Clamped to [MAX_WIND_SLANT] so downpours in gales cannot lean past roughly 54 degrees off vertical, where rain reads as broken.
 */
internal fun rainSlant(gust: Float, scale: Float, observed: Float): Float {
	val slantBase = lerp(0.16f, 0.26f, observed.coerceIn(0f, 1f))

	return ((slantBase + gust * 0.71f) * scale).coerceAtMost(MAX_WIND_SLANT)
}

/**
 * Slant of falling snow and sleet pellets, derived from the gust factor and scaled by the user's intensity preference.
 * Snow catches wind more readily than rain but barely leans in dead calm.
 * Clamped to [MAX_WIND_SLANT] so blizzards in gales do not exceed the same physical ceiling as rain.
 */
internal fun snowSlant(gust: Float, scale: Float): Float {
	return ((0.06f + gust * 0.9f) * scale).coerceAtMost(MAX_WIND_SLANT)
}

/**
 * Calculates the horizontal position of a falling precipitation particle.
 * Density is preserved under wind by wrapping within the spawn band ([width] + 200f) offset by -100f.
 * As a particle descends, horizontal displacement advances with distance fallen ([fall]) at the [slant] ratio, keeping motion parallel to streak angle without thinning the field or exposing edges.
 */
internal fun precipitationHorizontalPosition(laneFraction: Float, fall: Float, slant: Float, width: Float): Float {
	val band = width + PRECIPITATION_HORIZONTAL_PAD * 2f
	val raw = (laneFraction * band + fall * slant) % band
	val wrapped = if (raw < 0f) {
		raw + band
	} else {
		raw
	}

	return wrapped - PRECIPITATION_HORIZONTAL_PAD
}

/**
 * How many particles to draw for this precipitation, after the user's intensity preference.
 * The 0.4 floor keeps any reported precipitation visible at all — a trace of rain should not render as a clear sky — but it is a default, not a law, so the user's scale multiplies the whole factor rather than only the 0.6 the observation controls.
 * Scaling the observation instead would leave 40% of the drops beyond the slider's reach and turn a 20x control into a 1.7x one.
 * The scale is shaped with [PRECIPITATION_SCALE_EXPONENT] because the slider is shared with wind, but drop count is perceived ratiometrically rather than linearly, so an unshaped multiplier makes the bottom of the travel swing several-fold while the top barely moves.
 * Any exponent leaves 1f exactly 1f, so the default is untouched.
 */
internal fun precipitationDropCount(precipitation: Precipitation, scale: Float, width: Float, height: Float): Int {
	val shapedScale = scale.coerceAtLeast(0f).pow(PRECIPITATION_SCALE_EXPONENT)
	val observedFactor = (0.4f + 0.6f * precipitation.observed) * shapedScale

	return (precipitationBaseCount(precipitation, width, height) * observedFactor)
		.roundToInt()
		.coerceAtLeast(0)
}

/**
 * Base particle count before the observed-intensity modulation.
 * Screen area over a divisor that shrinks (more particles) as severity climbs; the anchor points reproduce the hand-tuned densities for drizzle, steady rain, storm rain, downpours, steady snow, and blizzards.
 */
internal fun precipitationBaseCount(precipitation: Precipitation, width: Float, height: Float): Int {
	val severity = precipitation.severity
	val divisor = when (precipitation.kind) {
		PrecipitationKind.RAIN -> when {
			severity <= SEVERITY_DRIZZLE -> 14_000f
			severity <= SEVERITY_STEADY -> lerp(14_000f, 9_000f, unlerp(SEVERITY_DRIZZLE, SEVERITY_STEADY, severity))
			severity <= SEVERITY_STORM -> lerp(9_000f, 6_500f, unlerp(SEVERITY_STEADY, SEVERITY_STORM, severity))
			else -> lerp(6_500f, 5_200f, unlerp(SEVERITY_STORM, 1f, severity))
		}
		PrecipitationKind.SNOW -> when {
			severity <= SEVERITY_STEADY -> 15_000f
			else -> lerp(15_000f, 8_500f, unlerp(SEVERITY_STEADY, 1f, severity))
		}
		PrecipitationKind.SLEET -> 9_000f
	}

	return (width * height / divisor).roundToInt()
}

private fun lerp(from: Float, to: Float, fraction: Float) = from + (to - from) * fraction

private fun unlerp(from: Float, to: Float, value: Float) = ((value - from) / (to - from)).coerceIn(0f, 1f)

/**
 * Where the sun/moon hangs, as a fraction of screen height.
 * Dawn starts in the lower horizon band and dusk returns there; daylight still sweeps a shallow parabola whose endpoints meet the twilight arc exactly.
 */
internal fun celestialHeightFraction(dayPhase: DayPhase, progress: Float, clearance: Float = 0f) = when (dayPhase) {
	DayPhase.DAY -> 0.26f - minOf(0.14f, 0.26f - clearance) * (4f * progress * (1f - progress))
	DayPhase.DAWN -> lerp(TWILIGHT_HORIZON_HEIGHT_FRACTION, 0.26f, progress)
	DayPhase.DUSK -> lerp(0.26f, TWILIGHT_HORIZON_HEIGHT_FRACTION, progress)
	DayPhase.NIGHT -> 0.24f
}

/**
 * Dusk fades every sun component together while leaving the independently rendered orange sky intact.
 * A smooth curve keeps the source nearly steady at the start of dusk, then eases it completely away before night.
 */
internal fun sunVisibility(dayPhase: DayPhase, progress: Float): Float {
	if (dayPhase != DayPhase.DUSK) {
		return 1f
	}

	val fade = unlerp(SUNSET_FADE_START, SUNSET_FADE_END, progress)
	val eased = fade * fade

	return 1f - eased
}

private fun sunAlpha(alpha: Float, visibility: Float) = (alpha * visibility).roundToInt().coerceIn(0, 255)

internal const val GOLDEN_SUN_TINT = 0xffffe496.toInt()
internal const val SOFT_YELLOW_SUN_TINT = 0xffffeeae.toInt()

private fun sunColor(dayPhase: DayPhase, preset: SunColorPreset) = when (preset) {
	SunColorPreset.NATURAL -> when (dayPhase) {
		DayPhase.DAWN -> Color.rgb(255, 224, 190)
		DayPhase.DUSK -> Color.rgb(255, 208, 178)
		else -> Color.rgb(255, 248, 218)
	}

	SunColorPreset.WHITE -> Color.rgb(255, 255, 248)
	SunColorPreset.GOLDEN -> GOLDEN_SUN_TINT
	SunColorPreset.SOFT_YELLOW -> SOFT_YELLOW_SUN_TINT
	SunColorPreset.ORANGE -> Color.rgb(255, 231, 202)
}

/**
 * The multiply a cumulus deck draws through.
 * Low sun warmth is provided by CloudColorGrade; base tint transitions smoothly between night blue and daylight white.
 */
internal fun cumulusTint(dayPhase: DayPhase, celestialProgress: Float) = when (dayPhase) {
	DayPhase.DAY -> 0xFFFFFFFF.toInt()
	DayPhase.DAWN -> lerpColor(NIGHT_CUMULUS_TINT, 0xFFFFFFFF.toInt(), dawnSunriseStrength(celestialProgress))
	DayPhase.DUSK -> lerpColor(0xFFFFFFFF.toInt(), NIGHT_CUMULUS_TINT, duskNightStrength(celestialProgress))
	DayPhase.NIGHT -> NIGHT_CUMULUS_TINT
}

private const val NIGHT_CUMULUS_TINT = 0xFF566078.toInt()


private fun cirrusTint(dayPhase: DayPhase) = when (dayPhase) {
	DayPhase.DAY -> Color.rgb(249, 251, 255)
	DayPhase.DAWN -> Color.rgb(246, 230, 234)
	DayPhase.DUSK -> Color.rgb(238, 216, 226)
	DayPhase.NIGHT -> Color.rgb(116, 132, 164)
}

private fun cloudTint(dayPhase: DayPhase) = when (dayPhase) {
	DayPhase.DAY -> Color.rgb(238, 242, 248)
	DayPhase.DAWN -> Color.rgb(226, 206, 214)
	DayPhase.DUSK -> Color.rgb(198, 176, 184)
	DayPhase.NIGHT -> Color.rgb(64, 72, 90)
}

/** Keeps overcast lighting brightness-aware across the same phase ramps as the clear-sky clouds. */
private fun overcastBankTint(params: SceneParams): Int {
	val color = when (params.dayPhase) {
		DayPhase.DAY -> overcastPhaseTint(DayPhase.DAY)
		DayPhase.NIGHT -> overcastPhaseTint(DayPhase.NIGHT)
		DayPhase.DAWN -> {
			val sunrise = lerpColor(overcastPhaseTint(DayPhase.NIGHT), overcastPhaseTint(DayPhase.DAWN), dawnSunriseStrength(params.celestialProgress))

			lerpColor(sunrise, overcastPhaseTint(DayPhase.DAY), dawnDaylightStrength(params.celestialProgress))
		}

		DayPhase.DUSK -> {
			val sunset = lerpColor(overcastPhaseTint(DayPhase.DAY), overcastPhaseTint(DayPhase.DUSK), duskWarmStrength(params.celestialProgress))

			lerpColor(sunset, overcastPhaseTint(DayPhase.NIGHT), duskNightStrength(params.celestialProgress))
		}
	}

	return overcastBrightnessTint(color, params.skyBrightnessScale)
}

private fun overcastPhaseTint(phase: DayPhase) = if (phase == DayPhase.NIGHT) {
	Color.rgb(68, 77, 99)
} else {
	lerpColor(overcastCeiling(phase), cloudTint(phase), 0.58f)
}

private fun overcastBrightnessTint(color: Int, brightnessScale: Float): Int {
	val brightness = brightnessScale.coerceIn(SKY_BRIGHTNESS_SCALE_RANGE.start, SKY_BRIGHTNESS_SCALE_RANGE.endInclusive)
	val red = ((color ushr 16 and 0xFF) * brightness).roundToInt().coerceIn(0, 255)
	val green = ((color ushr 8 and 0xFF) * brightness).roundToInt().coerceIn(0, 255)
	val blue = ((color and 0xFF) * brightness).roundToInt().coerceIn(0, 255)

	return (255 shl 24) or (red shl 16) or (green shl 8) or blue
}


private fun overcastCeiling(dayPhase: DayPhase) = when (dayPhase) {
	DayPhase.DAY -> Color.rgb(120, 128, 140)
	DayPhase.DAWN -> Color.rgb(96, 90, 104)
	DayPhase.DUSK -> Color.rgb(78, 74, 92)
	DayPhase.NIGHT -> Color.rgb(30, 36, 50)
}

private fun hazeColorFor(dayPhase: DayPhase) = when (dayPhase) {
	DayPhase.DAY -> Color.rgb(200, 208, 216)
	DayPhase.DAWN -> Color.rgb(196, 176, 178)
	DayPhase.DUSK -> Color.rgb(150, 130, 140)
	DayPhase.NIGHT -> Color.rgb(30, 36, 48)
}

/**
 * Particle counts for precipitation layers: the steady count alongside the squall count.
 * The squall count is deliberately applied only to the far layers, because a particle popping into existence mid-fall is imperceptible at their alpha but a visible teleport in the bright near layers.
 */
private data class ParticleCounts(val steadyCount: Int, val squallCount: Int)

/** A cached scenery layer path with the material and plane needed to color it each frame. */
private data class SceneryLayerPath(val path: Path, val material: SceneryMaterial, val plane: SceneryPlane)

/** A helicopter mid-crossing: fuselage center, heading, and the fuselage length every other dimension derives from. */
private data class HelicopterPass(val x: Float, val y: Float, val direction: Float, val bodyW: Float)

/**
 * One reflection in the lens flare.
 * [distance] walks the axis from the sun toward the frame's center, [scale] multiplies the disc radius, [strength] is peak opacity, and [tint] is the color that element passes.
 */
private data class LensGhost(val distance: Float, val scale: Float, val strength: Float, val tint: Int, val soft: Boolean = false) {
	val spriteKey = "sunGhost-$soft-$tint"
}

private const val LENS_GHOST_MAX_HEIGHT_FRACTION = 0.75f
private const val SOFT_SUN_REACH = 3.2f
private const val SOFT_GHOST_MAX_HEIGHT_FRACTION = 0.16f

/**
 * The ghosts, ordered along the optical axis away from the sun.
 * They stay subtle at ordinary brightness, but remain intentionally readable against a clear daytime sky.
 */
private val LENS_GHOSTS = listOf(
	LensGhost(0.42f, 0.22f, 0.08f, Color.rgb(222, 234, 255)),
	LensGhost(0.78f, 0.46f, 0.17f, Color.rgb(218, 238, 255)),
	LensGhost(1.12f, 0.24f, 0.09f, Color.rgb(188, 236, 226)),
	LensGhost(1.48f, 0.34f, 0.12f, Color.rgb(202, 226, 244))
)

private val SOFT_SUN_GHOSTS = listOf(
	LensGhost(0.36f, 0.27f, 0.22f, Color.rgb(255, 218, 163), soft = true),
	LensGhost(0.73f, 0.69f, 0.13f, Color.rgb(179, 255, 231), soft = true),
	LensGhost(0.96f, 0.31f, 0.15f, Color.rgb(255, 227, 182), soft = true),
	LensGhost(1.44f, 1.38f, 0.10f, Color.rgb(222, 215, 244), soft = true)
)

internal fun darken(color: Int, factor: Float) =
	Color.rgb((Color.red(color) * factor).roundToInt(), (Color.green(color) * factor).roundToInt(), (Color.blue(color) * factor).roundToInt())

/** Blends [color] toward white by [factor] (0 = unchanged, 1 = white) — the silvery highlight on lit cloud tops. */
private fun lighten(color: Int, factor: Float) = Color.rgb(
	(Color.red(color) + (255 - Color.red(color)) * factor).roundToInt(),
	(Color.green(color) + (255 - Color.green(color)) * factor).roundToInt(),
	(Color.blue(color) + (255 - Color.blue(color)) * factor).roundToInt()
)

/** Blends [from] toward [to] by [fraction] (0 = [from], 1 = [to]) — how the far scenery plane picks up the sky's haze. */
private fun lerpColor(from: Int, to: Int, fraction: Float): Int {
	val clamped = fraction.coerceIn(0f, 1f)
	val r = ((from ushr 16 and 255) + (((to ushr 16 and 255) - (from ushr 16 and 255)) * clamped)).roundToInt()
	val g = ((from ushr 8 and 255) + (((to ushr 8 and 255) - (from ushr 8 and 255)) * clamped)).roundToInt()
	val b = ((from and 255) + (((to and 255) - (from and 255)) * clamped)).roundToInt()

	return (255 shl 24) or (r shl 16) or (g shl 8) or b
}

internal fun twilightWarmthStrength(dayPhase: DayPhase, celestialProgress: Float) = when (dayPhase) {
	DayPhase.DAWN -> 1f - dawnDaylightStrength(celestialProgress)
	DayPhase.DUSK -> duskWarmStrength(celestialProgress) * (1f - duskNightStrength(celestialProgress))
	DayPhase.DAY, DayPhase.NIGHT -> 0f
}

internal fun warmHorizonGlowAlpha(dayPhase: DayPhase, celestialProgress: Float) =
	(WARM_HORIZON_GLOW_ALPHA * twilightWarmthStrength(dayPhase, celestialProgress)).roundToInt()

internal fun dawnHorizonHazeStrength(params: SceneParams): Float {
	if (params.dayPhase != DayPhase.DAWN || !usesDawnHorizonHaze(params.skyColorPreset) || !showsCelestialBody(params) || params.thunder || params.fogDensity > 0f) {
		return 0f
	}

	val progress = params.celestialProgress.coerceIn(0f, 1f)
	val phaseStrength = (DAWN_HORIZON_HAZE_EARLY_FLOOR + (1f - DAWN_HORIZON_HAZE_EARLY_FLOOR) * dawnSunriseStrength(progress)) * (1f - dawnDaylightStrength(progress))
	val cloudFade = 1f - overcastCeilingStrength(observedOpaqueCloudiness(params))
	val humidityFade = 1f - (effectiveFogDensity(params) / MAX_HUMIDITY_HAZE_DENSITY).coerceIn(0f, 1f)

	return phaseStrength * cloudFade * humidityFade
}

internal fun dawnHorizonHazeAlpha(params: SceneParams) = (DAWN_HORIZON_HAZE_MAX_ALPHA * dawnHorizonHazeStrength(params)).roundToInt().coerceIn(0, DAWN_HORIZON_HAZE_MAX_ALPHA)

private fun usesDawnHorizonHaze(preset: SkyColorPreset) = preset == SkyColorPreset.NATURAL || preset == SkyColorPreset.CLEAR_BLUE || preset == SkyColorPreset.SUNLIT_BLUE || preset == SkyColorPreset.CUSTOM

internal fun dawnHorizonHazeCrestColor(params: SceneParams, skyBottom: Int) = lerpColor(skyBottom, tuneSkyColor(DAWN_HORIZON_WARM_GOLD, params.skyBrightnessScale, params.skySaturationScale), DAWN_HORIZON_HAZE_CREST_GOLD_BLEND)

internal fun dawnHorizonHazeBottomColor(params: SceneParams, skyBottom: Int) = lerpColor(skyBottom, tuneSkyColor(DAWN_HORIZON_WHITE_GOLD, params.skyBrightnessScale, params.skySaturationScale), DAWN_HORIZON_HAZE_BOTTOM_GOLD_BLEND)

private fun withAlpha(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

private const val NATURAL_HORIZON_TOP_FRACTION = 0.67f
private const val NATURAL_HORIZON_ALPHA = 48
private const val NATURAL_HORIZON_ORANGE = 0xFFFF813B.toInt()
private const val WARM_HORIZON_GLOW_ALPHA = 96
private const val DAWN_HORIZON_HAZE_MAX_ALPHA = 132
private const val DAWN_HORIZON_HAZE_EARLY_FLOOR = 0.65f
private const val MAX_HUMIDITY_HAZE_DENSITY = 0.25f
private const val DAWN_HORIZON_HAZE_TOP_FRACTION = 0.66f
private const val DAWN_HORIZON_HAZE_MIDDLE_STOP = 0.38f
private const val DAWN_HORIZON_HAZE_MIDDLE_ALPHA_SCALE = 0.66f
private const val DAWN_HORIZON_HAZE_CREST_GOLD_BLEND = 0.88f
private const val DAWN_HORIZON_HAZE_BOTTOM_GOLD_BLEND = 0.94f
private const val DAWN_HORIZON_WARM_GOLD = 0xFFFFF2C8.toInt()
private const val DAWN_HORIZON_WHITE_GOLD = 0xFFFFFBF0.toInt()

/** Lowest dawn/dusk sun position as a fraction of screen height, placing it in the horizon band rather than mid-sky. */
private const val TWILIGHT_HORIZON_HEIGHT_FRACTION = 0.58f

private const val TWILIGHT_SKY_GLOW_RADIUS = 1.05f
private const val TWILIGHT_SKY_GLOW_INNER_ALPHA_SCALE = 1.15f
private const val TWILIGHT_SKY_GLOW_MIDDLE_ALPHA_SCALE = 0.52f
private const val TWILIGHT_SKY_GLOW_MIDDLE_STOP = 0.42f
