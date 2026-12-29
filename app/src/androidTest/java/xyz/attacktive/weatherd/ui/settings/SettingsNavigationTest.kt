package xyz.attacktive.weatherd.ui.settings

import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import android.Manifest
import android.app.UiAutomation
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import dagger.hilt.android.EntryPointAccessors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.MainActivity
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.data.provider.ProviderEvaluationEntryPoint
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.ContrailStyle
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.HolidayCelebration
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle
import xyz.attacktive.weatherd.domain.repository.SettingsMutation

@RunWith(AndroidJUnit4::class)
class SettingsNavigationTest {
	private val instrumentation = InstrumentationRegistry.getInstrumentation()
	private val automation = instrumentation.uiAutomation
	private lateinit var scenario: ActivityScenario<MainActivity>
	private val viewport = ActivityLifecycleCallback { activity, stage ->
		if (activity is MainActivity && stage == Stage.CREATED) {
			activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
			// Apply before first measurement, including recreation, so scroll coverage runs on tablets too.
			val metrics = activity.resources.displayMetrics
			activity.window.setLayout(minOf(metrics.widthPixels, (320 * metrics.density).toInt()), minOf(metrics.heightPixels, (640 * metrics.density).toInt()))
		}
	}

	@Before
	fun launchActivity() {
		// ActivityScenario cannot resume Home while the emulator is asleep or behind its nonsecure keyguard.
		shell("input keyevent KEYCODE_WAKEUP")
		shell("wm dismiss-keyguard")
		val packageName = instrumentation.targetContext.packageName
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			automation.grantRuntimePermission(packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
		} else {
			shell("pm grant $packageName ${Manifest.permission.ACCESS_COARSE_LOCATION}")
		}

		instrumentation.runOnMainSync {
			ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(viewport)
		}

		scenario = ActivityScenario.launch(MainActivity::class.java)
		clickDescription(R.string.content_description_settings)
		assertVisible(R.string.settings_title)
	}

	@After
	fun closeActivity() {
		try {
			if (::scenario.isInitialized) {
				scenario.close()
			}
		} finally {
			instrumentation.runOnMainSync {
				ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(viewport)
			}
		}
	}

	@Test
	fun classicBackdropCanBeSelectedAndItsGroupReopens() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		try {
			repository.save(original.copy(backdropScene = BackdropScene.LAKE, treesEnabled = false, grassEnabled = false))
			clickText(R.string.appearance_category_scenery)
			clickText(R.string.backdrop_lake)
			scrollTo(R.string.backdrop_classic_scenes)
			assertAbsent(R.string.backdrop_metropolis)
			assertClassicGroupState(R.string.group_collapsed)

			clickText(R.string.backdrop_classic_scenes)
			assertClassicGroupState(R.string.group_expanded)
			scrollTo(R.string.backdrop_metropolis)
			assertEquals(BackdropScene.LAKE, repository.settings.first().backdropScene)

			clickText(R.string.backdrop_metropolis)
			waitUntil("Metropolis selection persisted") { runBlocking { repository.settings.first().backdropScene == BackdropScene.METROPOLIS } }

			waitUntil("Backdrop menu dismissed") { !isVisible(R.string.backdrop_classic_scenes) && !isVisible(R.string.backdrop_beach) }

			scrollBackTo(R.string.backdrop_metropolis)
			clickText(R.string.backdrop_metropolis)
			scrollTo(R.string.backdrop_metropolis)
			waitForNode("Metropolis marked as selected") {
				isMenuRow(it, R.string.backdrop_metropolis) && (it.isSelected || AccessibilityNodeInfoCompat.wrap(it).checked == AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE)
			}

			scrollTo(R.string.backdrop_beach)
			click(waitForNode("Clickable Beach menu row") { isMenuRow(it, R.string.backdrop_beach) })
			waitUntil("Reopened classic group allows switching to Beach") { runBlocking { repository.settings.first().backdropScene == BackdropScene.BEACH } }
		} finally {
			repository.save(original)
		}
	}

	private fun assertClassicGroupState(@StringRes state: Int) {
		waitForNode("Classic group: ${text(state)}") {
			isMenuRow(it, R.string.backdrop_classic_scenes) && AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == text(state)
		}
	}

	private fun isMenuRow(node: AccessibilityNodeInfo, @StringRes label: Int) =
		node.isClickable && findNode(node) { matchesText(it, text(label)) } != null

	@Test
	fun grassRemainsAvailableWithBuiltInTreesAndBareSky() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		try {
			repository.save(original.copy(backdropScene = BackdropScene.LONE_TREE, grassEnabled = false))
			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.label_grass)
			clickSettingSwitch(R.string.label_grass)
			waitUntil("Grass enabled under Lone tree") { runBlocking { repository.settings.first().grassEnabled } }

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.NONE)))
			waitUntil("Bare sky selected") {
				if (!isVisible(R.string.backdrop_none)) {
					verticalScroller()?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
				}

				isVisible(R.string.backdrop_none)
			}

			scrollTo(R.string.label_grass)
			val grass = settingSwitch(R.string.label_grass)
			assertTrue(AccessibilityNodeInfoCompat.wrap(grass).checked == AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE)

			click(grass)
			waitUntil("Grass disabled on bare sky") { runBlocking { !repository.settings.first().grassEnabled } }
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun grassAloneOffersSeasonAndIndependentSliderResets() = runBlocking {
		val context = instrumentation.targetContext
		val repository = EntryPointAccessors.fromApplication(context.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()
		fun change(label: Int, value: Float) {
			val initial = context.getString(label, 100)
			scrollToSlider(initial)
			setSliderProgress(initial, value)
		}

		fun reset(label: Int, percent: Int) {
			val current = context.getString(label, percent)
			scrollToSlider(current)
			val description = context.getString(R.string.content_description_reset_to_default, current)
			click(waitForNode(description) { it.contentDescription?.toString() == description })
		}

		try {
			repository.save(original.copy(backdropScene = BackdropScene.NONE, treesEnabled = false, grassEnabled = true, grassHeightScale = 1f, grassDensityScale = 1f, grassMovementScale = 1f, treeSeason = TreeSeason.SPRING, beesEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true))
			clickText(R.string.appearance_category_scenery)
			change(R.string.label_grass_height, 1.3f)
			waitUntil("Tall grass persisted") { runBlocking { repository.settings.first().grassHeightScale == 1.3f } }
			change(R.string.label_grass_density, 0.4f)
			waitUntil("Sparse grass persisted") { runBlocking { repository.settings.first().grassDensityScale == 0.4f } }
			change(R.string.label_grass_movement, 0.004f)
			waitUntil("Grass stopped") { runBlocking { repository.settings.first().grassMovementScale == 0f } }
			reset(R.string.label_grass_movement, 0)
			waitUntil("Movement reset") { runBlocking { repository.settings.first().grassMovementScale == 0.5f } }
			val movement = context.getString(R.string.label_grass_movement, 50)
			scrollToSlider(movement)
			setSliderProgress(movement, 0.504f)
			instrumentation.waitForIdleSync()
			automation.waitForIdle(500L, 5_000L)
			val resetMovement = context.getString(R.string.content_description_reset_to_default, movement)
			waitUntil("Rounded grass movement stays at the default without Reset") {
				val root = automation.rootInActiveWindow

				findNode(root) { it.isVisibleToUser && matchesText(it, movement) } != null && findNode(root) { it.contentDescription?.toString() == resetMovement } == null
			}

			assertEquals(0.5f, repository.settings.first().grassMovementScale)

			scrollTo(R.string.tree_season_spring)
			clickText(R.string.tree_season_spring)
			clickText(R.string.tree_season_autumn)
			waitUntil("Grass season changed without trees") { runBlocking { repository.settings.first().treeSeason == TreeSeason.AUTUMN } }
			reset(R.string.label_grass_height, 130)
			waitUntil("Height reset") { runBlocking { repository.settings.first().grassHeightScale == 1f } }
			assertEquals(0.4f, repository.settings.first().grassDensityScale)

			reset(R.string.label_grass_density, 40)
			waitUntil("Density reset") { runBlocking { repository.settings.first().grassDensityScale == 1f } }
			val settings = repository.settings.first()
			assertEquals(TreeSeason.AUTUMN, settings.treeSeason)
			assertTrue(settings.beesEnabled)
			assertTrue(settings.woodenBenchEnabled)
			assertTrue(settings.walkerBenchVisitEnabled)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun skyGreetingPositionPersistsWhenHiddenAndResetsIndependently() = runBlocking {
		val context = instrumentation.targetContext
		val repository = EntryPointAccessors.fromApplication(context.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()
		fun position(percent: Int) = context.getString(R.string.label_vertical_position, percent)
		fun duration(seconds: Int) = context.getString(R.string.label_sky_greeting_duration, seconds)

		try {
			repository.save(original.copy(skyGreetingsEnabled = true, skyGreetingDurationSeconds = 5, skyGreetingVerticalPosition = 0.2f))
			clickText(R.string.appearance_category_sky)
			scrollToSlider(duration(5))
			setSliderProgress(duration(5), 8f)
			waitUntil("Greeting duration changed") { runBlocking { repository.settings.first().skyGreetingDurationSeconds == 8 } }

			scrollToSlider(position(20))
			setSliderProgress(position(20), 0.7f)
			waitUntil("Greeting position changed") { runBlocking { repository.settings.first().skyGreetingVerticalPosition == 0.7f } }

			scrollBackTo(R.string.label_sky_greetings)
			clickSettingSwitch(R.string.label_sky_greetings)
			waitUntil("Greeting position retained while disabled") {
				runBlocking { repository.settings.first().let { !it.skyGreetingsEnabled && it.skyGreetingVerticalPosition == 0.7f } }
			}

			waitUntil("Greeting position hidden") {
				findNode(automation.rootInActiveWindow) { it.isVisibleToUser && matchesText(it, position(70)) } == null
			}

			clickSettingSwitch(R.string.label_sky_greetings)
			scrollToSlider(position(70))
			val reset = context.getString(R.string.content_description_reset_to_default, position(70))
			click(waitForNode("Greeting position reset") { it.contentDescription?.toString() == reset })
			waitUntil("Greeting position reset persisted") { runBlocking { repository.settings.first().skyGreetingVerticalPosition == 0.2f } }
			assertEquals(8, repository.settings.first().skyGreetingDurationSeconds)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun sceneryPositionMovesBothWaysAndResets() = runBlocking {
		val context = instrumentation.targetContext
		val repository = EntryPointAccessors.fromApplication(context.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()
		fun label(percent: Int) = context.getString(R.string.label_scenery_vertical_position, percent)

		try {
			repository.save(original.copy(sceneryVerticalOffset = 0f))
			clickText(R.string.appearance_category_scenery)
			scrollForwardToSlider(label(0))
			setSliderProgress(label(0), -0.15f)
			waitUntil("Scenery lowered") { runBlocking { repository.settings.first().sceneryVerticalOffset == -0.15f } }
			setSliderProgress(label(-15), 0.15f)
			waitUntil("Scenery raised") { runBlocking { repository.settings.first().sceneryVerticalOffset == 0.15f } }
			val reset = context.getString(R.string.content_description_reset_to_default, label(15))
			click(waitForNode("Scenery position reset") { it.contentDescription?.toString() == reset })
			waitUntil("Scenery reset") { runBlocking { repository.settings.first().sceneryVerticalOffset == 0f } }
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun groundHazeIntensityRetainsItsValueWhenHiddenAndResets() = runBlocking {
		val context = instrumentation.targetContext
		val repository = EntryPointAccessors.fromApplication(context.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()
		fun intensity(percent: Int) = context.getString(R.string.label_ground_haze_intensity, percent)

		try {
			repository.save(original.copy(backdropScene = BackdropScene.NONE, treesEnabled = false, grassEnabled = false, groundHazeEnabled = true, groundHazeIntensityScale = 1f))
			clickText(R.string.appearance_category_scenery)
			scrollForwardToSlider(intensity(100))
			setSliderProgress(intensity(100), 0.004f)
			waitUntil("Zero ground haze intensity persisted") { runBlocking { repository.settings.first().groundHazeIntensityScale == 0f } }
			assertTrue(repository.settings.first().groundHazeEnabled)

			setSliderProgress(intensity(0), 2f)
			waitUntil("Maximum ground haze intensity persisted") { runBlocking { repository.settings.first().groundHazeIntensityScale == 2f } }

			scrollBackTo(R.string.label_ground_haze)
			clickSettingSwitch(R.string.label_ground_haze)
			waitUntil("Ground haze disabled without changing intensity") {
				runBlocking { repository.settings.first().let { !it.groundHazeEnabled && it.groundHazeIntensityScale == 2f } }
			}

			waitUntil("Ground haze intensity hidden") {
				findNode(automation.rootInActiveWindow) { it.isVisibleToUser && matchesText(it, intensity(200)) } == null
			}

			clickSettingSwitch(R.string.label_ground_haze)
			waitUntil("Ground haze re-enabled") { runBlocking { repository.settings.first().groundHazeEnabled } }
			scrollToSlider(intensity(200))
			val reset = context.getString(R.string.content_description_reset_to_default, intensity(200))
			click(waitForNode("Ground haze intensity reset") { it.contentDescription?.toString() == reset })
			waitUntil("Ground haze intensity reset persisted") { runBlocking { repository.settings.first().groundHazeIntensityScale == 1f } }
			assertTrue(repository.settings.first().groundHazeEnabled)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun beesRemainSelectedAcrossSeasonsAndBackdrops() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(instrumentation.targetContext.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()
		try {
			repository.save(original.copy(backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.AUTO, beesEnabled = false))
			clickText(R.string.appearance_category_sky)
			scrollTo(R.string.label_bees)
			clickSettingSwitch(R.string.label_bees)
			waitUntil("Bees enabled in Auto") { runBlocking { repository.settings.first().beesEnabled } }

			repository.save(repository.settings.first().copy(treeSeason = TreeSeason.WINTER))
			scrollTo(R.string.label_bees)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(settingSwitch(R.string.label_bees)).checked)

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.ROLLING_HILLS)))
			waitUntil("Bees hidden on another backdrop") { !isVisible(R.string.label_bees) }
			assertTrue(repository.settings.first().beesEnabled)

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.LONE_TREE)))
			scrollTo(R.string.label_bees)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(settingSwitch(R.string.label_bees)).checked)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun benchVisitRetainsSelectionWhenEitherParentIsHidden() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(instrumentation.targetContext.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()
		try {
			repository.save(original.copy(backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.AUTO, woodenBenchEnabled = true, loneTreeWalkerEnabled = true, walkerBenchVisitEnabled = false))
			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.label_walker_bench_visit)
			clickSettingSwitch(R.string.label_walker_bench_visit)
			waitUntil("Bench visit enabled in Auto") { runBlocking { repository.settings.first().walkerBenchVisitEnabled } }

			scrollBackTo(R.string.label_wooden_bench)
			clickSettingSwitch(R.string.label_wooden_bench)
			waitUntil("Bench visit hidden without bench") { runBlocking { !repository.settings.first().woodenBenchEnabled } && !isVisible(R.string.label_walker_bench_visit) }
			assertTrue(repository.settings.first().walkerBenchVisitEnabled)

			clickSettingSwitch(R.string.label_wooden_bench)
			scrollTo(R.string.label_walker_bench_visit)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(settingSwitch(R.string.label_walker_bench_visit)).checked)

			scrollBackTo(R.string.label_lone_tree_walker)
			clickSettingSwitch(R.string.label_lone_tree_walker)
			waitUntil("Bench visit hidden without walker") { runBlocking { !repository.settings.first().loneTreeWalkerEnabled } && !isVisible(R.string.label_walker_bench_visit) }
			assertTrue(repository.settings.first().walkerBenchVisitEnabled)

			clickSettingSwitch(R.string.label_lone_tree_walker)
			scrollTo(R.string.label_walker_bench_visit)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(settingSwitch(R.string.label_walker_bench_visit)).checked)

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.VILLAGE)))
			waitUntil("Bench visit hidden in village") { !isVisible(R.string.label_walker_bench_visit) && !isVisible(R.string.label_wooden_bench) }
			assertTrue(repository.settings.first().walkerBenchVisitEnabled)

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.LONE_TREE)))
			scrollTo(R.string.label_walker_bench_visit)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(settingSwitch(R.string.label_walker_bench_visit)).checked)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun woodenSwingReturnsWithLoneTree() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		try {
			repository.save(original.copy(backdropScene = BackdropScene.LONE_TREE, grassEnabled = false, woodenSwingEnabled = false, woodenBenchEnabled = false, loneTreeWalkerEnabled = false))
			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.label_wooden_swing)
			clickSettingSwitch(R.string.label_wooden_swing)
			waitUntil("Swing enabled") { runBlocking { repository.settings.first().woodenSwingEnabled } }

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.ROLLING_HILLS)))
			waitUntil("Swing hidden on rolling hills") { !isVisible(R.string.label_wooden_swing) }
			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.LONE_TREE)))
			scrollBackTo(R.string.backdrop_lone_tree)
			scrollTo(R.string.label_wooden_swing)
			val restored = settingSwitch(R.string.label_wooden_swing)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(restored).checked)
			assertTrue(repository.settings.first().woodenSwingEnabled)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun pathWalkerReturnsWithLoneTree() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		try {
			repository.save(original.copy(backdropScene = BackdropScene.LONE_TREE, loneTreeWalkerEnabled = false))
			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.label_lone_tree_walker)
			clickSettingSwitch(R.string.label_lone_tree_walker)
			waitUntil("Path walker enabled") { runBlocking { repository.settings.first().loneTreeWalkerEnabled } }

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.ROLLING_HILLS)))
			waitUntil("Path walker hidden on rolling hills") { !isVisible(R.string.label_lone_tree_walker) }
			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.LONE_TREE)))
			scrollTo(R.string.label_lone_tree_walker)
			val restored = settingSwitch(R.string.label_lone_tree_walker)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(restored).checked)
			assertTrue(repository.settings.first().loneTreeWalkerEnabled)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun walkerControlsKeepTheirValuesWhenParentsAreHidden() = runBlocking {
		val context = instrumentation.targetContext
		val repository = EntryPointAccessors.fromApplication(context.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()
		fun pause(seconds: Int) = context.getString(R.string.label_walker_pause, seconds)
		fun missing(label: String) = findNode(automation.rootInActiveWindow) { matchesText(it, label) } == null
		val visit = text(R.string.label_walker_swing_visit)

		try {
			repository.save(original.copy(backdropScene = BackdropScene.LONE_TREE, woodenSwingEnabled = true, loneTreeWalkerEnabled = true, walkerPauseSeconds = 45, walkerSwingVisitEnabled = false))
			clickText(R.string.appearance_category_scenery)
			scrollToSlider(pause(45))
			setSliderProgress(pause(45), 300f)
			waitUntil("Maximum walker pause persisted") { runBlocking { repository.settings.first().walkerPauseSeconds == 300 } }
			setSliderProgress(pause(300), 15f)
			waitUntil("Minimum walker pause persisted") { runBlocking { repository.settings.first().walkerPauseSeconds == 15 } }
			setSliderProgress(pause(15), 88f)
			waitUntil("Walker pause snaps to a 15-second step") { runBlocking { repository.settings.first().walkerPauseSeconds == 90 } }
			setSliderProgress(pause(90), 15f)
			waitUntil("Minimum walker pause restored") { runBlocking { repository.settings.first().walkerPauseSeconds == 15 } }
			scrollTo(R.string.label_walker_swing_visit)
			clickSettingSwitch(R.string.label_walker_swing_visit)
			waitUntil("Swing visit enabled") { runBlocking { repository.settings.first().walkerSwingVisitEnabled } }

			scrollBackTo(R.string.label_wooden_swing)
			clickSettingSwitch(R.string.label_wooden_swing)
			waitUntil("Swing visit hidden without swing") { runBlocking { !repository.settings.first().woodenSwingEnabled } && missing(visit) }
			assertTrue(repository.settings.first().walkerSwingVisitEnabled)

			clickSettingSwitch(R.string.label_wooden_swing)
			scrollTo(R.string.label_walker_swing_visit)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(settingSwitch(R.string.label_walker_swing_visit)).checked)

			scrollBackTo(R.string.label_lone_tree_walker)
			clickSettingSwitch(R.string.label_lone_tree_walker)
			waitUntil("Walker controls hidden") {
				runBlocking { !repository.settings.first().loneTreeWalkerEnabled } && missing(visit) && missing(pause(15))
			}

			assertEquals(15, repository.settings.first().walkerPauseSeconds)
			assertTrue(repository.settings.first().walkerSwingVisitEnabled)

			clickSettingSwitch(R.string.label_lone_tree_walker)
			scrollToSlider(pause(15))
			val reset = context.getString(R.string.content_description_reset_to_default, pause(15))
			click(waitForNode("Walker pause reset") { it.contentDescription?.toString() == reset })
			waitUntil("Walker pause reset persisted") { runBlocking { repository.settings.first().walkerPauseSeconds == 45 } }

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.ROLLING_HILLS)))
			waitUntil("Walker controls hidden on another backdrop") { missing(visit) && missing(pause(45)) }
			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.VILLAGE)))
			scrollToSlider(pause(45))
			assertTrue(missing(visit))

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.LONE_TREE)))
			scrollToSlider(pause(45))
			scrollTo(R.string.label_walker_swing_visit)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(settingSwitch(R.string.label_walker_swing_visit)).checked)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun villageAnimalsReturnsWithVillage() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		try {
			repository.save(original.copy(backdropScene = BackdropScene.VILLAGE, villageAnimalsEnabled = false))
			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.label_village_animals)
			clickSettingSwitch(R.string.label_village_animals)
			waitUntil("Village animals enabled") { runBlocking { repository.settings.first().villageAnimalsEnabled } }

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.ROLLING_HILLS)))
			waitUntil("Village animals hidden on rolling hills") { !isVisible(R.string.label_village_animals) }
			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.VILLAGE)))
			scrollTo(R.string.label_village_animals)
			val restored = settingSwitch(R.string.label_village_animals)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(restored).checked)
			assertTrue(repository.settings.first().villageAnimalsEnabled)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun villageGrandparentsRemainIndependentWhenBackdropChanges() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		try {
			repository.save(original.copy(backdropScene = BackdropScene.VILLAGE, villageGrandparentsEnabled = false, villageAnimalsEnabled = false, loneTreeWalkerEnabled = false))
			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.label_village_grandparents)
			clickSettingSwitch(R.string.label_village_grandparents)
			waitUntil("Village grandparents enabled") { runBlocking { repository.settings.first().villageGrandparentsEnabled } }
			assertFalse(repository.settings.first().villageAnimalsEnabled)
			assertFalse(repository.settings.first().loneTreeWalkerEnabled)

			scrollBackTo(R.string.label_village_animals)
			clickSettingSwitch(R.string.label_village_animals)
			waitUntil("Village animals enabled independently") { runBlocking { repository.settings.first().villageAnimalsEnabled } }
			scrollBackTo(R.string.label_lone_tree_walker)
			clickSettingSwitch(R.string.label_lone_tree_walker)
			waitUntil("Walker enabled independently") { runBlocking { repository.settings.first().loneTreeWalkerEnabled } }
			assertTrue(repository.settings.first().villageGrandparentsEnabled)

			scrollTo(R.string.label_village_grandparents)
			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.ROLLING_HILLS)))
			waitUntil("Grandparents hidden outside Village") { !isVisible(R.string.label_village_grandparents) }
			assertTrue(repository.settings.first().villageGrandparentsEnabled)
			assertTrue(repository.settings.first().villageAnimalsEnabled)
			assertTrue(repository.settings.first().loneTreeWalkerEnabled)

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.VILLAGE)))
			scrollTo(R.string.label_village_grandparents)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(settingSwitch(R.string.label_village_grandparents)).checked)

			clickSettingSwitch(R.string.label_village_grandparents)
			waitUntil("Village grandparents disabled") { runBlocking { !repository.settings.first().villageGrandparentsEnabled } }
			assertTrue(repository.settings.first().villageAnimalsEnabled)
			assertTrue(repository.settings.first().loneTreeWalkerEnabled)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun countrysideSmokeIsAvailableOnBothSupportedBackdrops() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()

		try {
			repository.save(original.copy(backdropScene = BackdropScene.ROLLING_HILLS, countrysideSmokeEnabled = false))
			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.label_countryside_smoke)
			clickSettingSwitch(R.string.label_countryside_smoke)
			waitUntil("Countryside smoke enabled") { runBlocking { repository.settings.first().countrysideSmokeEnabled } }

			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.NONE)))
			waitUntil("Smoke switch hidden on unsupported scenery") { !isVisible(R.string.label_countryside_smoke) }
			repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.LONE_TREE)))
			scrollTo(R.string.label_countryside_smoke)
			assertVisible(R.string.label_countryside_smoke)
			assertTrue(repository.settings.first().countrysideSmokeEnabled)
			clickSettingSwitch(R.string.label_countryside_smoke)
			waitUntil("Lone tree switch turned smoke off") { runBlocking { !repository.settings.first().countrysideSmokeEnabled } }
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun loneTreeSelectionPreservesOptionalTreesAndAllowsSeasonChanges() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()

		try {
			repository.save(original.copy(backdropScene = BackdropScene.NONE, treesEnabled = true, treeStyle = TreeStyle.BROADLEAF, treeSeason = TreeSeason.AUTUMN, grassEnabled = false, butterfliesEnabled = true))
			clickText(R.string.appearance_category_scenery)
			clickText(R.string.backdrop_none)
			scrollTo(R.string.backdrop_lone_tree)
			clickText(R.string.backdrop_lone_tree)
			waitUntil("Lone tree selection persisted") { runBlocking { repository.settings.first().backdropScene == BackdropScene.LONE_TREE } }
			scrollBackTo(R.string.label_trees)
			val toggle = settingSwitch(R.string.label_trees)
			assertFalse(toggle.isEnabled)
			assertFalse(AccessibilityNodeInfoCompat.wrap(toggle).checked == AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE)

			scrollTo(R.string.tree_style_broadleaf)
			assertFalse(waitForNode(text(R.string.tree_style_broadleaf)) { matchesText(it, text(R.string.tree_style_broadleaf)) }.isEnabled)

			scrollTo(R.string.tree_season_autumn)
			clickText(R.string.tree_season_autumn)
			clickText(R.string.tree_season_winter)
			waitUntil("Lone tree season persisted") { runBlocking { repository.settings.first().treeSeason == TreeSeason.WINTER } }
			repository.save(repository.settings.first().copy(backdropScene = BackdropScene.NONE))
			scrollBackTo(R.string.label_trees)
			val current = settingSwitch(R.string.label_trees)
			assertTrue(current.isEnabled)
			assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE, AccessibilityNodeInfoCompat.wrap(current).checked)

			val restored = repository.settings.first()
			assertEquals(TreeStyle.BROADLEAF, restored.treeStyle)
			assertEquals(TreeSeason.WINTER, restored.treeSeason)
			assertTrue(restored.butterfliesEnabled)
			repository.save(restored.copy(backdropScene = BackdropScene.LONE_TREE, treesEnabled = false))
			scrollTo(R.string.tree_season_winter)
			assertVisible(R.string.tree_season_winter)
			waitUntil("Tree shape hidden") { !isVisible(R.string.section_tree_style) }
			assertFalse(repository.settings.first().treesEnabled)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun butterfliesAloneKeepTheSavedWinterSeasonEditableWithoutScenery() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(instrumentation.targetContext.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()
		try {
			repository.save(original.copy(backdropScene = BackdropScene.NONE, treesEnabled = false, grassEnabled = false, firefliesEnabled = false, butterfliesEnabled = true, treeSeason = TreeSeason.WINTER))
			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.tree_season_winter)
			clickText(R.string.tree_season_winter)
			clickText(R.string.tree_season_spring)
			waitUntil("Spring persisted with only butterflies enabled") { runBlocking { repository.settings.first().treeSeason == TreeSeason.SPRING } }
			assertTrue(repository.settings.first().butterfliesEnabled)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun villageShowsSeasonWhileKeepingOptionalTreesEnabled() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()

		try {
			repository.save(original.copy(backdropScene = BackdropScene.NONE, treesEnabled = false, grassEnabled = false, firefliesEnabled = false, treeSeason = TreeSeason.SPRING))
			clickText(R.string.appearance_category_scenery)
			clickText(R.string.backdrop_none)
			scrollTo(R.string.backdrop_village)
			clickText(R.string.backdrop_village)
			waitUntil("Village selection persisted") { runBlocking { repository.settings.first().backdropScene == BackdropScene.VILLAGE } }

			scrollBackTo(R.string.label_trees)
			assertTrue(settingSwitch(R.string.label_trees).isEnabled)

			scrollTo(R.string.tree_season_spring)
			assertVisible(R.string.tree_season_spring)
			clickText(R.string.tree_season_spring)
			clickText(R.string.tree_season_winter)
			waitUntil("Village winter season persisted") { runBlocking { repository.settings.first().treeSeason == TreeSeason.WINTER } }
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun treescapeSeasonRemainsEditableWithoutOptionalTrees() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()

		try {
			repository.save(original.copy(backdropScene = BackdropScene.TREESCAPE, treesEnabled = false, treeSeason = TreeSeason.SPRING))
			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.tree_season_spring)
			assertAbsent(R.string.section_tree_style)
			clickText(R.string.tree_season_spring)
			scrollTo(R.string.tree_season_winter)
			clickText(R.string.tree_season_winter)
			waitUntil("Treescape winter selection persisted") { runBlocking { repository.settings.first().treeSeason == TreeSeason.WINTER } }

			val season = text(R.string.section_tree_season)
			fun countSeasonLabels(node: AccessibilityNodeInfo?): Int {
				if (node == null) {
					return 0
				}

				var count = if (node.isVisibleToUser && matchesText(node, season)) {
					1
				} else {
					0
				}

				for (index in 0 until node.childCount) {
					count += countSeasonLabels(node.getChild(index))
				}

				return count
			}

			fun scrollToShape() {
				scrollToPageStart()
				scrollForwardUntil(text(R.string.section_tree_style)) { root ->
					isVisible(R.string.section_tree_style, root = root)
				}
			}

			fun assertSingleWinterSelector() {
				var labels = 0
				scrollForwardUntil("Season label and selected Winter value") { root ->
					labels = countSeasonLabels(root)

					labels > 0 && isVisible(R.string.tree_season_winter, root = root)
				}

				assertEquals("Show one shared season selector", 1, labels)
			}

			repository.save(repository.settings.first().copy(treesEnabled = true))
			scrollToShape()
			assertSingleWinterSelector()

			// Keep Shape in view while disabling Trees so scrolling it off-screen cannot pass the check.
			scrollToShape()
			repository.save(repository.settings.first().copy(treesEnabled = false))
			waitUntil("Shape disappears when Trees are disabled") {
				val root = automation.rootInActiveWindow ?: return@waitUntil false

				verticalScroller(root) != null && !isVisible(R.string.section_tree_style, root = root)
			}

			assertSingleWinterSelector()
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun treescapeDisablesOptionalTreesAndPreservesTheirChoicesAcrossSceneryChanges() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()

		fun treeToggle() = waitForNode("Trees switch") { it.isCheckable }

		try {
			repository.save(original.copy(backdropScene = BackdropScene.TREESCAPE, treesEnabled = true, treeStyle = TreeStyle.BROADLEAF, treeSeason = TreeSeason.AUTUMN, grassEnabled = false))
			val summary = instrumentation.targetContext.getString(R.string.appearance_summary_scenery, text(R.string.backdrop_treescape), text(R.string.tree_season_autumn))
			waitForNode("Treescape summary shows Season instead of the suppressed overlay preference") { matchesText(it, summary) }

			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.label_trees)
			assertFalse("Treescape must disable the extra Trees switch", treeToggle().isEnabled)
			assertFalse("Suppressed foreground trees must not appear switched on", AccessibilityNodeInfoCompat.wrap(treeToggle()).checked == AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE)
			assertVisible(R.string.subtitle_trees_treescape)
			scrollTo(R.string.tree_style_broadleaf)
			assertFalse("Treescape must disable the saved foreground shape", waitForNode(text(R.string.tree_style_broadleaf)) { matchesText(it, text(R.string.tree_style_broadleaf)) }.isEnabled)
			val resetDescription = instrumentation.targetContext.getString(R.string.content_description_reset_to_default, text(R.string.section_tree_style))
			assertTrue("Disabled shape must not offer a reset", findNode(automation.rootInActiveWindow) { it.contentDescription?.toString() == resetDescription } == null)
			scrollTo(R.string.tree_season_autumn)
			clickText(R.string.tree_season_autumn)
			clickText(R.string.tree_season_winter)
			waitUntil("Treescape Season remains editable") { runBlocking { repository.settings.first().treeSeason == TreeSeason.WINTER } }

			scenario.recreate()
			assertVisible(R.string.tree_season_winter)
			assertTrue("Changing Treescape season must retain the saved Trees choice", repository.settings.first().treesEnabled)
			assertEquals(TreeStyle.BROADLEAF, repository.settings.first().treeStyle)

			if (InstrumentationRegistry.getArguments().getString("treescapeControlsEvidence") == "true") {
				val capture = File(instrumentation.targetContext.getExternalFilesDir(null), "treescape-controls.png")
				val bitmap = checkNotNull(automation.takeScreenshot())
				try {
					capture.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
				} finally {
					bitmap.recycle()
				}
			}

			repository.save(repository.settings.first().copy(backdropScene = BackdropScene.NONE))
			waitUntil("Saved Trees choice restored outside Treescape") {
				val toggle = findNode(automation.rootInActiveWindow) { it.isVisibleToUser && it.isCheckable }

				toggle?.isEnabled == true && AccessibilityNodeInfoCompat.wrap(toggle).checked == AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE
			}

			assertTrue("Saved shape becomes editable again", waitForNode(text(R.string.tree_style_broadleaf)) { matchesText(it, text(R.string.tree_style_broadleaf)) }.isEnabled)
			clickSettingSwitch(R.string.label_trees)
			waitUntil("Trees remain independently switchable elsewhere") { runBlocking { !repository.settings.first().treesEnabled } }

			repository.save(repository.settings.first().copy(backdropScene = BackdropScene.TREESCAPE))
			scrollTo(R.string.tree_season_winter)
			assertVisible(R.string.tree_season_winter)
			assertAbsent(R.string.section_tree_style)
			assertFalse("Treescape must also preserve a saved off choice", repository.settings.first().treesEnabled)
			assertEquals(TreeStyle.BROADLEAF, repository.settings.first().treeStyle)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun solarOffsetsSnapAndResetIndependentlyWithTheSunHidden() = runBlocking {
		val context = instrumentation.targetContext
		val repository = EntryPointAccessors.fromApplication(context.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()
		val sunrise = context.getString(R.string.label_sunrise_offset, text(R.string.solar_time_automatic))
		val sunset = context.getString(R.string.label_sunset_offset, text(R.string.solar_time_automatic))

		try {
			repository.save(original.copy(sunVisible = false, sunriseOffsetMinutes = 0, sunsetOffsetMinutes = 0))
			clickText(R.string.appearance_category_sun)
			scrollToSlider(sunrise)
			setSliderProgress(sunrise, -29f)
			waitUntil("Sunrise snapped to 30 minutes earlier") { runBlocking { repository.settings.first().sunriseOffsetMinutes == -30 } }

			scrollToSlider(sunset)
			setSliderProgress(sunset, 45f)
			waitUntil("Sunset persisted at 45 minutes later") { runBlocking { repository.settings.first().sunsetOffsetMinutes == 45 } }

			scenario.recreate()
			val earlier = context.getString(R.string.label_sunrise_offset, context.getString(R.string.solar_time_earlier, 30))
			scrollToSlider(earlier)
			val reset = context.getString(R.string.content_description_reset_to_default, earlier)
			click(waitForNode("Sunrise reset") { it.contentDescription?.toString() == reset })
			waitUntil("Only sunrise reset") { runBlocking { repository.settings.first().sunriseOffsetMinutes == 0 } }

			scrollToSlider(context.getString(R.string.label_sunset_offset, context.getString(R.string.solar_time_later, 45)))
			assertEquals(45, repository.settings.first().sunsetOffsetMinutes)
			assertFalse(repository.settings.first().sunVisible)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun sunHeightRaisesAndLowersTheSunAndResetsInArcMode() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(instrumentation.targetContext.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()

		val original = repository.settings.first()
		fun heightText(percent: Int) = instrumentation.targetContext.getString(R.string.label_sun_height, percent)

		try {
			repository.save(original.copy(sunVisible = true, sunStyle = SunStyle.CLASSIC, celestialPath = CelestialPath.ARC, sunVerticalOffset = 0f))
			clickText(R.string.appearance_category_sun)
			scrollToSlider(heightText(0))
			setSliderProgress(heightText(0), -0.7f)
			waitUntil("Sun lowered") { runBlocking { repository.settings.first().sunVerticalOffset == 0.7f } }

			scrollToSlider(heightText(-70))
			setSliderProgress(heightText(-70), 0.3f)
			waitUntil("Sun raised") { runBlocking { repository.settings.first().sunVerticalOffset == -0.3f } }

			scrollBackTo(R.string.label_show_sun)
			clickSettingSwitch(R.string.label_show_sun)
			waitUntil("Sun disabled") { runBlocking { !repository.settings.first().sunVisible } }

			assertEquals(-0.3f, repository.settings.first().sunVerticalOffset, 0.0001f)

			clickSettingSwitch(R.string.label_show_sun)
			scrollToSlider(heightText(30))
			val reset = instrumentation.targetContext.getString(R.string.content_description_reset_to_default, heightText(30))
			click(waitForNode("Sun height reset") { it.contentDescription?.toString() == reset })
			waitUntil("Sun height reset persisted") { runBlocking { repository.settings.first().sunVerticalOffset == 0f } }

			assertTrue(repository.settings.first().celestialPath == CelestialPath.ARC)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun celestialPathChoiceRetainsSunPositionAcrossRecreation() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		val context = instrumentation.targetContext
		val position = context.getString(R.string.label_sun_horizontal_position, 25)
		val height = context.getString(R.string.label_sun_height, 14)

		try {
			repository.save(original.copy(sunVisible = true, sunStyle = SunStyle.CLASSIC, sunHorizontalPosition = 0.25f, sunVerticalOffset = -0.14f, celestialPath = CelestialPath.FIXED))
			clickText(R.string.appearance_category_sun)
			scrollTo(R.string.celestial_path_fixed)
			clickText(R.string.celestial_path_fixed)
			clickText(R.string.celestial_path_arc)
			waitUntil("Celestial arc selected") { runBlocking { repository.settings.first().celestialPath == CelestialPath.ARC } }

			scenario.recreate()
			scrollTo(R.string.celestial_path_arc)
			assertEquals(0.25f, repository.settings.first().sunHorizontalPosition, 0.0001f)

			scrollToSlider(height)
			assertAbsent(R.string.label_sun_horizontal_position, prefix = true)

			scrollBackTo(R.string.celestial_path_arc)
			clickText(R.string.celestial_path_arc)
			clickText(R.string.celestial_path_top_edge_arc)
			waitUntil("Top-edge arc selected") { runBlocking { repository.settings.first().celestialPath == CelestialPath.TOP_EDGE_ARC } }

			scenario.recreate()
			scrollTo(R.string.celestial_path_top_edge_arc)
			assertEquals(-0.14f, repository.settings.first().sunVerticalOffset, 0.0001f)

			scrollTo(R.string.label_sun_opacity, prefix = true)
			waitUntil("Sun color follows opacity without position sliders") {
				assertAbsent(R.string.label_sun_horizontal_position, prefix = true)
				assertAbsent(R.string.label_sun_height, prefix = true)

				if (isVisible(R.string.label_sun_color)) {
					true
				} else {
					verticalScroller()?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
					false
				}
			}

			scrollBackTo(R.string.label_celestial_path)
			val reset = context.getString(R.string.content_description_reset_to_default, context.getString(R.string.label_celestial_path))
			click(waitForNode("Path reset") { it.contentDescription?.toString() == reset })
			waitUntil("Fixed celestial path selected") { runBlocking { repository.settings.first().celestialPath == CelestialPath.FIXED } }

			scrollToSlider(position)
			scrollForwardToSlider(height)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun edgeRaysSelectionPreservesTheDiscStylePreferences() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		try {
			repository.save(original.copy(sunVisible = true, sunStyle = SunStyle.CLASSIC, sunHorizontalPosition = 0.25f, celestialPath = CelestialPath.FIXED, lensFlareEnabled = true, sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO))
			clickText(R.string.appearance_category_sun)
			scrollTo(R.string.sun_style_classic)
			clickText(R.string.sun_style_classic)
			clickText(R.string.sun_style_edge_rays)
			waitUntil("Edge rays selected") { runBlocking { repository.settings.first().sunStyle == SunStyle.EDGE_RAYS } }

			scrollTo(R.string.hint_edge_rays)
			assertAbsent(R.string.label_sunbeams)

			scrollTo(R.string.label_sun_color)
			assertAbsent(R.string.label_lens_flare)

			scrollTo(R.string.sun_style_edge_rays)
			clickText(R.string.sun_style_edge_rays)
			clickText(R.string.sun_style_classic)
			waitUntil("Classic selected") { runBlocking { repository.settings.first().sunStyle == SunStyle.CLASSIC } }

			// Restoring the disc controls changes the scroll extent while the picker closes.
			instrumentation.waitForIdleSync()
			automation.waitForIdle(500L, 5_000L)
			scrollToSlider(instrumentation.targetContext.getString(R.string.label_sun_horizontal_position, 25))
			scrollTo(R.string.label_lens_flare)
			val restored = repository.settings.first()
			assertEquals(0.25f, restored.sunHorizontalPosition, 0.0001f)
			assertEquals(SunbeamMode.CLEAR_SKIES_TOO, restored.sunbeamMode)
			assertTrue(restored.lensFlareEnabled)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun edgeRaysOpacityCanBeAdjustedAndReset() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		fun opacityText(percent: Int) = instrumentation.targetContext.getString(R.string.label_sun_opacity, percent)

		try {
			repository.save(original.copy(sunVisible = true, sunStyle = SunStyle.EDGE_RAYS, sunOpacity = 1f))
			clickText(R.string.appearance_category_sun)
			scrollToSlider(opacityText(100))
			setSliderProgress(opacityText(100), 0.25f)
			waitUntil("Sun opacity persisted at 25%") { runBlocking { repository.settings.first().sunOpacity == 0.25f } }

			scrollToSlider(opacityText(25))
			val reset = instrumentation.targetContext.getString(R.string.content_description_reset_to_default, opacityText(25))
			click(waitForNode("Sun opacity reset") { it.contentDescription?.toString() == reset })
			waitUntil("Sun opacity reset persisted") { runBlocking { repository.settings.first().sunOpacity == 1f } }

			assertEquals(SunStyle.EDGE_RAYS, repository.settings.first().sunStyle)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun sunPositionSurvivesHidingAndRecreationAndResetsIndependently() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()

		fun positionText(percent: Int) = instrumentation.targetContext.getString(R.string.label_sun_horizontal_position, percent)

		try {
			repository.update(listOf(SettingsMutation.SunVisible(true), SettingsMutation.SunHorizontalPosition(0.72f), SettingsMutation.Path(CelestialPath.FIXED)))
			clickText(R.string.appearance_category_sun)
			waitUntil("Sun detail") { !isVisible(R.string.settings_tab_weather) }

			scrollToSlider(positionText(72))
			setSliderProgress(positionText(72), 0.25f)
			waitUntil("Sun position persisted at 25%") { runBlocking { repository.settings.first().sunHorizontalPosition == 0.25f } }

			scrollToSlider(positionText(25))

			if (InstrumentationRegistry.getArguments().getString("sunPositionEvidence") == "true") {
				val screenshot = checkNotNull(automation.takeScreenshot())

				try {
					File(instrumentation.targetContext.getExternalFilesDir(null), "sun-position-settings.png").outputStream().use {
						screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
					}
				} finally {
					screenshot.recycle()
				}
			}

			scrollBackTo(R.string.label_show_sun)

			clickSettingSwitch(R.string.label_show_sun)
			waitUntil("Sun disabled") { runBlocking { !repository.settings.first().sunVisible } }

			waitUntil("Sun position control hidden") { findNode(automation.rootInActiveWindow) { matchesText(it, positionText(25)) } == null }

			assertEquals(0.25f, repository.settings.first().sunHorizontalPosition, 0.0001f)

			clickSettingSwitch(R.string.label_show_sun)
			scrollToSlider(positionText(25))
			scenario.recreate()
			scrollToSlider(positionText(25))
			setSliderProgress(positionText(25), 1f)
			waitUntil("Sun position persisted at right edge") { runBlocking { repository.settings.first().sunHorizontalPosition == 1f } }

			scrollToSlider(positionText(100))

			val reset = instrumentation.targetContext.getString(R.string.content_description_reset_to_default, positionText(100))

			click(waitForNode("Sun position reset") { it.contentDescription?.toString() == reset })
			waitUntil("Sun position reset persisted") { runBlocking { repository.settings.first().sunHorizontalPosition == 0.72f } }

			assertEquals(original.sunSizeScale, repository.settings.first().sunSizeScale, 0.0001f)

			scrollToSlider(positionText(72))
			setSliderProgress(positionText(72), 0f)
			waitUntil("Sun position persisted at left edge") { runBlocking { repository.settings.first().sunHorizontalPosition == 0f } }
		} finally {
			repository.update(listOf(SettingsMutation.SunVisible(original.sunVisible), SettingsMutation.SunHorizontalPosition(original.sunHorizontalPosition), SettingsMutation.Path(original.celestialPath)))
		}
	}

	@Test
	fun rainbowSizeRetainsSelectionWhenFlareIsHiddenAndResetsAfterRecreation() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		try {
			repository.update(listOf(SettingsMutation.SunVisible(true), SettingsMutation.SunStyle(SunStyle.SOFT_GLOW), SettingsMutation.LensFlareEnabled(true), SettingsMutation.RainbowSize(1f)))
			clickText(R.string.appearance_category_sun)
			waitUntil("Sun detail") { !isVisible(R.string.settings_tab_weather) }

			scrollToRainbowSize(100)
			setRainbowProgress(1.4f, 100)
			waitUntil("rainbow size persisted at 140%") { runBlocking { repository.settings.first().rainbowSizeScale == 1.4f } }

			waitForNode("140% size label") { matchesText(it, rainbowSizeText(140)) }

			if (InstrumentationRegistry.getArguments().getString("rainbowEvidence") == "true") {
				automation.takeScreenshot()?.let { screenshot ->
					File(instrumentation.targetContext.getExternalFilesDir(null), "rainbow-size-settings.png").outputStream().use {
						screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
					}

					screenshot.recycle()
				}
			}

			scrollTo(R.string.label_lens_flare)
			clickLensFlareSwitch()
			waitUntil("Lens flare disabled") { runBlocking { !repository.settings.first().lensFlareEnabled } }

			waitUntil("Rainbow size hidden") { findNode(automation.rootInActiveWindow) { matchesText(it, rainbowSizeText(140)) } == null }

			assertEquals(1.4f, repository.settings.first().rainbowSizeScale, 0.0001f)
			clickLensFlareSwitch()
			scrollToRainbowSize(140)
			scenario.recreate()
			scrollToRainbowSize(140)
			val reset = instrumentation.targetContext.getString(R.string.content_description_reset_to_default, rainbowSizeText(140))
			click(waitForNode("Rainbow size reset") { it.contentDescription?.toString() == reset })
			waitUntil("rainbow size reset persisted") { runBlocking { repository.settings.first().rainbowSizeScale == 1f } }

			scrollToRainbowSize(100)
			setRainbowProgress(0.6f, 100)
			waitUntil("rainbow size persisted at 60%") { runBlocking { repository.settings.first().rainbowSizeScale == 0.6f } }

			scrollToRainbowSize(60)
		} finally {
			repository.update(listOf(SettingsMutation.SunVisible(original.sunVisible), SettingsMutation.SunStyle(original.sunStyle), SettingsMutation.LensFlareEnabled(original.lensFlareEnabled), SettingsMutation.RainbowSize(original.rainbowSizeScale)))
		}
	}

	private fun rainbowSizeText(percent: Int) = instrumentation.targetContext.getString(R.string.label_rainbow_size, percent)

	private fun scrollToRainbowSize(percent: Int) = scrollToSlider(rainbowSizeText(percent))

	private fun scrollToSlider(labelText: String) {
		// Recreation can restore the slider below a clipped label; searching only forward cannot recover that pair.
		scrollToPageStart()
		scrollForwardToSlider(labelText)
	}

	private fun scrollToPageStart() = waitUntil("settings page start") {
		val scroller = verticalScroller()

		scroller != null && !scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
	}

	private fun scrollForwardToSlider(labelText: String) = scrollForwardUntil("$labelText slider") { root ->
		visibleSlider(root, labelText) != null
	}

	private fun scrollForwardUntil(description: String, visible: (AccessibilityNodeInfo) -> Boolean) = waitUntil(description) {
		val root = automation.rootInActiveWindow ?: return@waitUntil false
		if (visible(root)) {
			return@waitUntil true
		}

		val scroller = verticalScroller(root) ?: return@waitUntil false
		if (scroller.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }) {
			scrollHalfPage(scroller)
		}

		false
	}

	// Compose's accessibility page action can split a label from its control with no overlap.
	// Drag in the page padding and cancel before release so there is no fling between polls.
	private fun scrollHalfPage(scroller: AccessibilityNodeInfo) {
		val bounds = Rect().also { scroller.getBoundsInScreen(it) }

		scenario.onActivity { activity ->
			val origin = IntArray(2)
			activity.window.decorView.getLocationOnScreen(origin)
			val x = bounds.left - origin[0] + 1f
			val top = bounds.top - origin[1]
			val downTime = SystemClock.uptimeMillis()
			fun dispatch(action: Int, y: Float) {
				val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
				try {
					activity.dispatchTouchEvent(event)
				} finally {
					event.recycle()
				}
			}

			val end = top + bounds.height() * 0.25f
			dispatch(MotionEvent.ACTION_DOWN, top + bounds.height() * 0.75f)
			dispatch(MotionEvent.ACTION_MOVE, end)
			dispatch(MotionEvent.ACTION_CANCEL, end)
		}
	}

	private fun visibleSlider(root: AccessibilityNodeInfo?, labelText: String): AccessibilityNodeInfo? {
		val label = findNode(root) { it.isVisibleToUser && matchesText(it, labelText) } ?: return null
		val labelBounds = Rect().also { label.getBoundsInScreen(it) }
		val bounds = Rect()

		return findNode(root) {
			it.getBoundsInScreen(bounds)
			it.isVisibleToUser && it.rangeInfo != null && bounds.top >= labelBounds.bottom && it.actionList.any { action -> action.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id }
		}
	}

	private fun setRainbowProgress(value: Float, currentPercent: Int) = setSliderProgress(rainbowSizeText(currentPercent), value)

	private fun setSliderProgress(labelText: String, value: Float) {
		var slider: AccessibilityNodeInfo? = null
		waitUntil("$labelText slider") {
			slider = visibleSlider(automation.rootInActiveWindow, labelText)

			slider != null
		}

		val arguments = Bundle().apply {
			putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value)
		}

		assertTrue("$labelText slider accepts $value", checkNotNull(slider).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, arguments))
	}

	private fun clickLensFlareSwitch() = clickSettingSwitch(R.string.label_lens_flare)

	private fun clickSettingSwitch(@StringRes label: Int) = click(settingSwitch(label))

	private fun settingSwitch(@StringRes label: Int): AccessibilityNodeInfo {
		val expected = text(label)
		val labelBounds = Rect()
		val bounds = Rect()
		var toggle: AccessibilityNodeInfo? = null
		waitUntil("$expected switch") {
			val root = automation.rootInActiveWindow
			val labelNode = findNode(root) { it.isVisibleToUser && matchesText(it, expected) } ?: return@waitUntil false
			labelNode.getBoundsInScreen(labelBounds)
			toggle = findNode(root) {
				it.getBoundsInScreen(bounds)
				it.isVisibleToUser && it.isCheckable && bounds.centerY() in labelBounds.top..labelBounds.bottom
			}

			toggle != null
		}

		return checkNotNull(toggle)
	}

	@Test
	fun everyAppearanceCategoryIsReachableFromTheHub() {
		assertVisible(R.string.appearance_category_scenery)
		assertVisible(R.string.appearance_category_clouds)
		assertTopLevelTabsPresent()
		assertAbsent(R.string.section_location)

		val categories = listOf(
			R.string.appearance_category_scenery,
			R.string.appearance_category_sky,
			R.string.appearance_category_clouds,
			R.string.appearance_category_sun,
			R.string.appearance_category_weather_effects,
			R.string.appearance_category_text,
			R.string.appearance_category_readability,
			R.string.appearance_category_presets
		)

		categories.forEach { category ->
			scrollTo(category)
			clickText(category)
			waitUntil("category tabs hidden") { !isVisible(R.string.settings_tab_weather) }

			assertVisible(category)
			clickDescription(R.string.content_description_back)
			assertVisible(R.string.settings_title)
		}
	}

	@Test
	fun categoryDetailHidesTabsAndGroupsCloudOpacityWithCloudControls() {
		openClouds()
		assertVisible(R.string.appearance_category_clouds)
		assertTopLevelTabsAbsent()
		scrollTo(R.string.section_cloud_opacity, prefix = true)
		assertVisible(R.string.section_cloud_opacity, prefix = true)
		assertAbsent(R.string.section_precipitation_intensity, prefix = true)
	}

	@Test
	fun toolbarBackReturnsToHubBeforeLeavingSettings() {
		openClouds()
		clickDescription(R.string.content_description_back)
		assertVisible(R.string.settings_title)
		assertVisible(R.string.appearance_category_clouds)
		assertVisible(R.string.settings_tab_appearance)
		assertVisible(R.string.settings_tab_weather)
		clickDescription(R.string.content_description_back)
		waitForNode("Home Settings button") { it.contentDescription == text(R.string.content_description_settings) }
	}

	@Test
	fun rapidToolbarBackTapsKeepThePreviewUsable() {
		val back = waitForNode("Settings Back button") { it.contentDescription == text(R.string.content_description_back) }
		val bounds = Rect().also { back.getBoundsInScreen(it) }

		// Deliver both taps before the outgoing toolbar can be removed by the next frame.
		scenario.onActivity { activity ->
			val origin = IntArray(2)
			activity.window.decorView.getLocationOnScreen(origin)
			val x = bounds.exactCenterX() - origin[0]
			val y = bounds.exactCenterY() - origin[1]
			repeat(2) {
				val now = SystemClock.uptimeMillis()
				val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
				try {
					activity.dispatchTouchEvent(event)
					event.action = MotionEvent.ACTION_UP
					activity.dispatchTouchEvent(event)
				} finally {
					event.recycle()
				}
			}
		}

		waitUntil("Settings closed") { !isVisible(R.string.settings_title) }
		clickDescription(R.string.content_description_settings)
		assertVisible(R.string.settings_title)
	}

	@Test
	fun systemBackReturnsToHubBeforeLeavingSettings() {
		openClouds()
		pressSystemBack()
		assertVisible(R.string.settings_title)
		assertVisible(R.string.appearance_category_clouds)
		assertVisible(R.string.settings_tab_appearance)
		assertVisible(R.string.settings_tab_weather)
		pressSystemBack()
		waitForNode("Home Settings button") { it.contentDescription == text(R.string.content_description_settings) }
	}

	@Test
	fun contrailDropdownExposesItsNameAndCurrentValue() = runBlocking<Unit> {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		val label = text(R.string.label_contrail_style)
		fun dropdown(@StringRes style: Int) = waitForNode("Contrail dropdown: ${text(style)}") {
			it.isClickable && it.contentDescription?.toString() == label && AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == text(style)
		}

		try {
			repository.save(original.copy(backdropScene = BackdropScene.NONE, beesEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true))
			repository.update(listOf(SettingsMutation.DistantAircraftEnabled(true), SettingsMutation.ContrailStyleSelection(ContrailStyle.CLASSIC)))
			openSky()
			scrollTo(R.string.hint_contrail_style)
			click(dropdown(R.string.contrail_style_classic))
			clickText(R.string.contrail_style_trails_only)
			dropdown(R.string.contrail_style_trails_only)
			val reset = instrumentation.targetContext.getString(R.string.content_description_reset_to_default, label)
			click(waitForNode("Contrail style reset") { it.contentDescription?.toString() == reset })
			dropdown(R.string.contrail_style_classic)
			waitUntil("Contrail style reset persisted") { runBlocking { repository.settings.first().contrailStyle == ContrailStyle.CLASSIC } }
			val settings = repository.settings.first()
			assertTrue(settings.beesEnabled)
			assertTrue(settings.woodenBenchEnabled)
			assertTrue(settings.walkerBenchVisitEnabled)
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun categoryScrollSurvivesReopeningAndRecreation() {
		// The Clouds page may fit without scrolling on taller devices; Sky has enough controls to exercise restoration.
		openSky()
		scrollAwayFromTop(R.string.section_sky_palette, R.string.section_bird_flock_size)
		clickDescription(R.string.content_description_back)
		assertVisible(R.string.settings_title)
		openSky()
		assertScrolledTo(R.string.section_sky_palette, R.string.section_bird_flock_size)
		scenario.recreate()
		assertScrolledTo(R.string.section_sky_palette, R.string.section_bird_flock_size)
		assertVisible(R.string.appearance_category_sky)
		assertTopLevelTabsAbsent()
		clickDescription(R.string.content_description_back)
		assertVisible(R.string.settings_title)
		assertVisible(R.string.appearance_category_clouds)
	}

	@Test
	fun hubScrollSurvivesCategoryVisitsAndRecreation() {
		scrollAwayFromTop(R.string.appearance_category_scenery, R.string.appearance_category_presets)
		clickText(R.string.appearance_category_presets)
		waitUntil("preset category open") { !isVisible(R.string.settings_tab_weather) }

		clickDescription(R.string.content_description_back)
		assertVisible(R.string.settings_title)
		assertScrolledTo(R.string.appearance_category_scenery, R.string.appearance_category_presets)
		scenario.recreate()
		assertScrolledTo(R.string.appearance_category_scenery, R.string.appearance_category_presets)
	}

	@Test
	fun systemAppearanceChangesKeepTheCategoryOpenAndSystemBarsReadable() {
		val originalMode = shell("cmd uimode night").substringAfter("Night mode: ").trim()
		check(originalMode in setOf("no", "yes", "auto", "custom_schedule", "custom_bedtime"))
		val originalNightConfiguration = instrumentation.targetContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
		openClouds()

		try {
			listOf("no", "yes", "no").forEach { mode ->
				shell("cmd uimode night $mode")
				val light = mode == "no"
				waitUntil("Settings surface follows system night mode $mode") {
					val point = IntArray(2)
					scenario.onActivity { activity ->
						val view = activity.window.decorView
						view.getLocationOnScreen(point)
						point[0] += (4 * activity.resources.displayMetrics.density).toInt()
						point[1] += view.height / 2
					}

					val screenshot = automation.takeScreenshot() ?: return@waitUntil false
					try {
						// Sample the empty outer gutter, not a control whose color depends on its state.
						val luminance = Color.luminance(screenshot.getPixel(point[0], point[1]))
						if (light) {
							luminance > 0.8f
						} else {
							luminance < 0.2f
						}
					} finally {
						screenshot.recycle()
					}
				}

				assertVisible(R.string.appearance_category_clouds)
				assertTopLevelTabsAbsent()
				assertSystemBars(light)
				clickDescription(R.string.content_description_back)
				assertVisible(R.string.settings_title)
				clickDescription(R.string.content_description_back)
				waitForNode("Home Settings button") { it.contentDescription == text(R.string.content_description_settings) }

				assertSystemBars(light, scenePreview = true)
				clickDescription(R.string.content_description_settings)
				openClouds()
			}
		} finally {
			shell("cmd uimode night $originalMode")
			waitUntil("restored system night configuration") {
				var restored = false
				scenario.onActivity {
					restored = (it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == originalNightConfiguration
				}

				restored
			}
		}
	}

	@Test
	fun homeControlsAvoidSystemBarsAndDisplayCutouts() {
		clickDescription(R.string.content_description_back)
		waitForNode("Home Settings button") { it.contentDescription == text(R.string.content_description_settings) }

		val resolver = instrumentation.targetContext.contentResolver
		val originalAutoRotation = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 0)
		val originalUserRotation = Settings.System.getInt(resolver, Settings.System.USER_ROTATION, 0)
		var originalDisplayRotation = 0
		scenario.onActivity { originalDisplayRotation = it.window.decorView.display.rotation }

		try {
			assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_270))
			waitForDisplayRotation(UiAutomation.ROTATION_FREEZE_270)

			scenario.onActivity {
				it.window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
			}

			instrumentation.waitForIdleSync()
			assertHomeControlsWithinSafeBounds()
		} finally {
			assertTrue(automation.setRotation(originalUserRotation))
			waitForDisplayRotation(originalUserRotation)
			if (originalAutoRotation != 0) {
				assertTrue(automation.setRotation(UiAutomation.ROTATION_UNFREEZE))
			}

			waitForDisplayRotation(originalDisplayRotation)
		}
	}

	private fun waitForDisplayRotation(rotation: Int) = waitUntil("display rotation $rotation") {
		var currentRotation = -1
		scenario.onActivity { currentRotation = it.window.decorView.display.rotation }

		currentRotation == rotation
	}

	private fun assertHomeControlsWithinSafeBounds() {
		val settingsButton = waitForNode("Home Settings button") { it.contentDescription == text(R.string.content_description_settings) }

		val wallpaperButton = waitForNode("Set as live wallpaper button") { matchesText(it, text(R.string.set_as_live_wallpaper)) }

		val controlBounds = listOf(settingsButton, wallpaperButton).map { node ->
			var target = node
			while (!target.isClickable && target.parent != null) {
				target = target.parent
			}

			Rect().also { target.getBoundsInScreen(it) }
		}

		scenario.onActivity { activity ->
			val view = activity.window.decorView
			val insets = checkNotNull(ViewCompat.getRootWindowInsets(view)).getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
			val location = IntArray(2)
			view.getLocationOnScreen(location)
			val safeBounds = Rect(location[0] + insets.left, location[1] + insets.top, location[0] + view.width - insets.right, location[1] + view.height - insets.bottom)
			controlBounds.forEach { bounds ->
				assertTrue("Home controls must stay outside system bars and cutouts: $bounds within $safeBounds", safeBounds.contains(bounds))
			}
		}
	}

	private fun assertSystemBars(light: Boolean, scenePreview: Boolean = false) {
		scenario.onActivity { activity ->
			val view = activity.window.decorView
			val controller = WindowCompat.getInsetsController(activity.window, view)
			val tappable = checkNotNull(ViewCompat.getRootWindowInsets(view)).getInsets(WindowInsetsCompat.Type.tappableElement())
			val opaqueNavigation = tappable.left > 0 || tappable.right > 0 || tappable.bottom > 0
			val themedBars = !scenePreview || Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM
			val lightStatusBar = light && themedBars
			val lightNavigationBar = light && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && (themedBars || opaqueNavigation)
			assertTrue("Status-bar icon contrast", controller.isAppearanceLightStatusBars == lightStatusBar)
			assertTrue("Navigation-bar icon contrast", controller.isAppearanceLightNavigationBars == lightNavigationBar)
		}
	}

	private fun openClouds() {
		clickText(R.string.appearance_category_clouds)
		waitUntil("Clouds detail") { !isVisible(R.string.settings_tab_weather) }
	}

	private fun openSky() {
		clickText(R.string.appearance_category_sky)
		waitUntil("Sky detail") { !isVisible(R.string.settings_tab_weather) }
	}

	private fun openAdvanced() {
		waitUntil("Advanced tab reachable") {
			if (isVisible(R.string.settings_tab_advanced)) {
				true
			} else {
				scrollTabStrip(forward = true)
				false
			}
		}

		clickText(R.string.settings_tab_advanced)
		waitUntil("Advanced tab selected") { isVisible(R.string.section_preview_tools) }
	}

	private fun assertTopLevelTabsPresent() {
		listOf(
			R.string.settings_tab_appearance,
			R.string.settings_tab_weather,
			R.string.settings_tab_wallpaper,
			R.string.settings_tab_advanced
		).forEach { label ->
			waitUntil("reachable tab ${text(label)}") {
				if (isVisible(label)) {
					true
				} else {
					scrollTabStrip(forward = true)
					false
				}
			}
		}

		waitUntil("initial tabs restored") {
			if (isVisible(R.string.settings_tab_appearance) && isVisible(R.string.settings_tab_weather)) {
				true
			} else {
				scrollTabStrip(forward = false)
				false
			}
		}
	}

	private fun assertTopLevelTabsAbsent() = listOf(
		R.string.settings_tab_appearance,
		R.string.settings_tab_weather,
		R.string.settings_tab_wallpaper,
		R.string.settings_tab_advanced
	).forEach { label -> assertAbsent(label) }

	private fun clickText(@StringRes label: Int) = click(waitForNode(text(label)) { matchesText(it, text(label)) })

	private fun clickDescription(@StringRes label: Int) = click(waitForNode(text(label)) { it.contentDescription == text(label) })

	private fun click(node: AccessibilityNodeInfo) {
		var target = node
		while (!target.isClickable && target.parent != null) {
			target = target.parent
		}

		assertTrue("Control is not clickable: ${node.text ?: node.contentDescription}", target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
	}

	private fun pressSystemBack() {
		val downTime = SystemClock.uptimeMillis()
		assertTrue(automation.injectInputEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0), true))
		assertTrue(automation.injectInputEvent(KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0), true))
	}

	private fun scrollBackTo(@StringRes label: Int) = waitUntil("reachable ${text(label)} above") {
		if (isVisible(label)) {
			true
		} else {
			verticalScroller()?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
			false
		}
	}

	private fun scrollTo(@StringRes label: Int, prefix: Boolean = false) = waitUntil("reachable ${text(label)}") {
		if (isVisible(label, prefix)) {
			true
		} else {
			verticalScroller()?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
			false
		}
	}

	private fun verticalScroller(root: AccessibilityNodeInfo? = automation.rootInActiveWindow) = findNode(root) {
		it.isScrollable && it.className == "android.widget.ScrollView"
	}

	private fun scrollTabStrip(forward: Boolean) {
		val action = if (forward) {
			AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
		} else {
			AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
		}

		val scroller = findNode(automation.rootInActiveWindow) { node ->
			node.isVisibleToUser && node.className != "android.widget.ScrollView" && node.actionList.any { it.id == action }
		}

		// Shell swipes can be interpreted as tab clicks when emulator input dispatch falls behind.
		scroller?.performAction(action)
	}

	private fun scrollAwayFromTop(@StringRes first: Int, @StringRes anchor: Int) {
		assertVisible(first)
		waitUntil("page scrolled past ${text(first)}") {
			if (isVisible(first)) {
				verticalScroller()?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
				false
			} else {
				true
			}
		}

		scrollTo(anchor)
		assertScrolledTo(first, anchor)
	}

	private fun assertScrolledTo(@StringRes first: Int, @StringRes anchor: Int) = waitUntil("restored ${text(anchor)} without resetting to ${text(first)}") {
		isVisible(anchor) && !isVisible(first)
	}

	private fun assertVisible(@StringRes label: Int, prefix: Boolean = false) {
		val expected = text(label, prefix)
		waitForNode(expected) { it.isVisibleToUser && matchesText(it, expected, prefix) }
	}

	private fun assertAbsent(@StringRes label: Int, prefix: Boolean = false) = assertFalse("Unexpected visible ${text(label)}", isVisible(label, prefix))

	private fun isVisible(@StringRes label: Int, prefix: Boolean = false, root: AccessibilityNodeInfo? = automation.rootInActiveWindow): Boolean {
		val expected = text(label, prefix)

		return findNode(root) {
			it.isVisibleToUser && matchesText(it, expected, prefix)
		} != null
	}

	private fun text(@StringRes label: Int, prefix: Boolean = false): String {
		val value = instrumentation.targetContext.getString(label)

		return if (prefix) {
			value.substringBefore('%').trimEnd()
		} else {
			value
		}
	}

	private fun matchesText(node: AccessibilityNodeInfo, label: String, prefix: Boolean = false): Boolean {
		val value = node.text?.toString() ?: return false

		return value == label || (value.startsWith(label) && (prefix || value.getOrNull(label.length) == '\n'))
	}

	private fun waitForNode(description: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
		var result: AccessibilityNodeInfo? = null
		// The destination can draw before its accessibility tree is ready on a software emulator.
		waitUntil(description, timeoutMillis = 45_000L) {
			result = findNode(automation.rootInActiveWindow) {
				it.packageName == instrumentation.targetContext.packageName && it.isVisibleToUser && predicate(it)
			}

			result != null
		}

		return checkNotNull(result)
	}

	private fun waitUntil(description: String, timeoutMillis: Long = 10_000L, condition: () -> Boolean) {
		val deadline = SystemClock.uptimeMillis() + timeoutMillis
		while (true) {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
				automation.clearCache()
			}

			if (condition()) {
				return
			}

			if (SystemClock.uptimeMillis() >= deadline) {
				throw AssertionError("Timed out waiting for $description\n${windowDiagnostics()}")
			}

			SystemClock.sleep(100L)
		}
	}

	private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use {
		it.bufferedReader().readText()
	}

	private fun windowDiagnostics() = buildString {
		appendLine("Activity state: ${scenario.state}")
		appendLine("Active accessibility tree:")
		appendTree(automation.rootInActiveWindow, 0)
		appendLine("Window manager:")
		appendLine(shell("dumpsys window displays"))
	}

	private fun StringBuilder.appendTree(node: AccessibilityNodeInfo?, depth: Int) {
		if (node == null) {
			appendLine("  ".repeat(depth) + "<no root>")

			return
		}

		val bounds = Rect().also { node.getBoundsInScreen(it) }

		appendLine("${"  ".repeat(depth)}${node.packageName}/${node.className} text=${node.text} description=${node.contentDescription} visible=${node.isVisibleToUser} bounds=$bounds")
		for (index in 0 until node.childCount) {
			appendTree(node.getChild(index), depth + 1)
		}
	}

	private fun findNode(node: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
		if (node == null || predicate(node)) {
			return node
		}

		for (index in 0 until node.childCount) {
			val found = findNode(node.getChild(index), predicate)
			if (found != null) {
				return found
			}
		}

		return null
	}

	@Test
	fun simulatorNextControlRemainsUsableWithLongLabelOnNarrowScreen() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()

		try {
			repository.update(
				listOf(
					SettingsMutation.SceneSimulatorEnabled(true),
					SettingsMutation.SceneModeSelection(SceneMode.FULL_SIMULATION),
					SettingsMutation.SceneSimulatorPresetIndex(13)
				)
			)

			scenario.onActivity { activity ->
				activity.window.setLayout((200 * activity.resources.displayMetrics.density).toInt(), (640 * activity.resources.displayMetrics.density).toInt())
			}

			pressSystemBack()

			val label = waitForNode("mid-level clouds") { matchesText(it, text(R.string.simulator_mid_clouds), prefix = true) }

			val labelBounds = Rect().also { label.getBoundsInScreen(it) }

			val next = waitForNode("next simulator condition") {
				val bounds = Rect().also { rect -> it.getBoundsInScreen(rect) }

				matchesText(it, ">") && bounds.centerY() in labelBounds.top..labelBounds.bottom && bounds.width() > 0
			}

			click(next)
			waitUntil("next simulator condition persisted") { runBlocking { repository.settings.first().sceneSimulatorPresetIndex == 14 } }
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun birthdayDescriptionStaysClearOfTheSwitchOnNarrowScreens() {
		openAdvanced()

		for (width in listOf(320, 200)) {
			scenario.onActivity { activity ->
				activity.window.setLayout((width * activity.resources.displayMetrics.density).toInt(), (640 * activity.resources.displayMetrics.density).toInt())
			}

			val hint = waitForNode("birthday hint at ${width}dp") { matchesText(it, text(R.string.birthday_hint)) }

			val label = waitForNode("birthday label at ${width}dp") { matchesText(it, text(R.string.birthday_enable)) }

			val labelBounds = Rect().also { label.getBoundsInScreen(it) }

			val hintBounds = Rect().also { hint.getBoundsInScreen(it) }

			val toggle = waitForNode("birthday switch at ${width}dp") {
				val bounds = Rect().also { rect -> it.getBoundsInScreen(rect) }

				it.isCheckable && bounds.centerY() in labelBounds.top..(labelBounds.bottom + labelBounds.height())
			}

			val toggleBounds = Rect().also { toggle.getBoundsInScreen(it) }

			assertTrue("Birthday description intersects its switch at ${width}dp: $hintBounds / $toggleBounds", hintBounds.top >= toggleBounds.bottom)
			assertTrue("Birthday description must retain width at ${width}dp", hintBounds.width() > 0)
		}
	}

	@Test
	fun seasonalCelebrationsToggleAndDebugControlsFunctionWithNightSimulator() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()

		try {
			openSky()
			scrollTo(R.string.label_seasonal_celebrations)
			assertVisible(R.string.label_seasonal_celebrations)
			assertTrue(repository.settings.first().seasonalCelebrationsEnabled)

			clickSettingSwitch(R.string.label_seasonal_celebrations)
			waitUntil("Seasonal celebrations disabled") { runBlocking { !repository.settings.first().seasonalCelebrationsEnabled } }

			clickSettingSwitch(R.string.label_seasonal_celebrations)
			waitUntil("Seasonal celebrations restored") { runBlocking { repository.settings.first().seasonalCelebrationsEnabled } }

			clickDescription(R.string.content_description_back)
			waitUntil("Hub visible") { isVisible(R.string.appearance_category_sky) }

			repository.update(
				listOf(
					SettingsMutation.SceneSimulatorEnabled(true),
					SettingsMutation.SceneModeSelection(SceneMode.FULL_SIMULATION),
					SettingsMutation.SceneSimulatorDayPhase(DayPhase.NIGHT),
					SettingsMutation.ForceHolidayCelebration(false),
					SettingsMutation.ForcedHolidayCelebration(HolidayCelebration.HALLOWEEN)
				)
			)

			openAdvanced()
			scrollTo(R.string.label_force_holiday_celebration)
			assertVisible(R.string.label_force_holiday_celebration)

			assertAbsent(R.string.holiday_celebration_halloween)
			assertAbsent(R.string.holiday_celebration_christmas)
			assertAbsent(R.string.holiday_celebration_new_year)

			clickText(R.string.label_force_holiday_celebration)
			waitUntil("Force celebration enabled") { runBlocking { repository.settings.first().forceHolidayCelebration } }

			waitUntil("Halloween option visible") { isVisible(R.string.holiday_celebration_halloween) }

			assertVisible(R.string.holiday_celebration_christmas)
			assertVisible(R.string.holiday_celebration_new_year)

			clickText(R.string.holiday_celebration_christmas)
			waitUntil("Christmas persisted") { runBlocking { repository.settings.first().forcedHolidayCelebration == HolidayCelebration.CHRISTMAS } }

			clickText(R.string.holiday_celebration_new_year)
			waitUntil("New Year persisted") { runBlocking { repository.settings.first().forcedHolidayCelebration == HolidayCelebration.NEW_YEAR } }

			clickText(R.string.label_force_holiday_celebration)
			waitUntil("Force celebration disabled") { runBlocking { !repository.settings.first().forceHolidayCelebration } }

			waitUntil("Halloween option hidden") { !isVisible(R.string.holiday_celebration_halloween) }
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun goldenUndergrassHidesWithGrassWhileKeepingChoiceAndPollenPersists() = runBlocking {
		val repository = EntryPointAccessors.fromApplication(
			instrumentation.targetContext.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()

		try {
			repository.save(original.copy(grassEnabled = false, goldenUndergrassEnabled = false, pollenEnabled = false))

			clickText(R.string.appearance_category_scenery)
			scrollTo(R.string.label_grass)
			assertAbsent(R.string.label_golden_undergrass)

			clickSettingSwitch(R.string.label_grass)
			waitUntil("Grass enabled") { runBlocking { repository.settings.first().grassEnabled } }

			scrollTo(R.string.label_golden_undergrass)
			assertVisible(R.string.label_golden_undergrass)
			clickSettingSwitch(R.string.label_golden_undergrass)
			waitUntil("Golden undergrass persisted") { runBlocking { repository.settings.first().goldenUndergrassEnabled } }

			scrollBackTo(R.string.label_grass)
			clickSettingSwitch(R.string.label_grass)
			waitUntil("Grass disabled") { runBlocking { !repository.settings.first().grassEnabled } }
			waitUntil("Golden undergrass hidden while Grass is off") { !isVisible(R.string.label_golden_undergrass) }
			assertTrue(repository.settings.first().goldenUndergrassEnabled)

			clickDescription(R.string.content_description_back)
			waitUntil("Hub visible") { isVisible(R.string.appearance_category_sky) }

			openSky()
			scrollTo(R.string.label_pollen)
			assertVisible(R.string.label_pollen)
			clickSettingSwitch(R.string.label_pollen)
			waitUntil("Pollen persisted") { runBlocking { repository.settings.first().pollenEnabled } }
		} finally {
			repository.save(original)
		}
	}

	@Test
	fun resetSkyGreetingHistoryClearsPrefsAndDisablesButton() = runBlocking {
		val context = instrumentation.targetContext
		val repository = EntryPointAccessors.fromApplication(
			context.applicationContext,
			ProviderEvaluationEntryPoint::class.java
		).settingsRepository()

		val original = repository.settings.first()
		val preferences = context.applicationContext.getSharedPreferences("sky_greetings", Context.MODE_PRIVATE)
		val resetLabel = context.getString(R.string.reset_sky_greeting_history)

		fun resetButtonContainer(): AccessibilityNodeInfo? {
			val root = automation.rootInActiveWindow ?: return null
			var target = findNode(root) { it.isVisibleToUser && matchesText(it, resetLabel) } ?: return null
			while (!target.isClickable && target.parent != null) {
				target = target.parent
			}

			return target.takeIf { it.isClickable }
		}

		try {
			preferences.edit().putLong("preview", 42L).putLong("wallpaper", 42L).commit()
			repository.save(original.copy(skyGreetingsEnabled = true))

			openSky()
			scrollTo(R.string.reset_sky_greeting_history)
			var enabledButton: AccessibilityNodeInfo? = null
			waitUntil("Enabled reset greeting history button") {
				enabledButton = resetButtonContainer()?.takeIf { it.isEnabled }
				enabledButton != null
			}

			click(enabledButton!!)
			waitUntil("Greeting history cleared") { !preferences.contains("preview") && !preferences.contains("wallpaper") }
			waitUntil("Reset greeting history button disabled") { resetButtonContainer()?.isEnabled == false }
		} finally {
			preferences.edit().clear().commit()
			repository.save(original)
		}
	}
}
