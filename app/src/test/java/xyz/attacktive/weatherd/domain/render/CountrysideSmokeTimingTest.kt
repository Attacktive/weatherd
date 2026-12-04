package xyz.attacktive.weatherd.domain.render

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase

class CountrysideSmokeTimingTest {
	@Test
	fun `ten second bursts keep the same cadence in the morning and evening`() {
		val morning = Instant.parse("2026-12-01T08:00:00Z").epochSecond
		fun slot(offset: Long) = countrysideSmokeSlotStartEpochSeconds(true, BackdropScene.LONE_TREE, morning + offset)

		assertNull(slot(-1))
		assertEquals(morning, slot(0))
		assertEquals(morning, slot(9))
		assertNull(slot(10))
		assertEquals(morning + 300, slot(300))
		assertEquals(morning + 10 * 3600L, slot(10 * 3600L))
	}

	@Test
	fun `smoke needs a supported opted in scene`() {
		val slotStart = Instant.parse("2026-06-01T12:00:00Z").epochSecond
		fun slot(enabled: Boolean = true, backdrop: BackdropScene = BackdropScene.ROLLING_HILLS) =
			countrysideSmokeSlotStartEpochSeconds(enabled, backdrop, slotStart)

		assertEquals(slotStart, slot())
		assertNull(slot(enabled = false))
		assertNull(slot(backdrop = BackdropScene.PHOTO))
	}

	@Test
	fun `a frozen frame cannot start a new plume or hold one after slot expires`() {
		val params = SceneParams(DayPhase.DAY, 0f, 0f, null, false, 0f, backdropScene = BackdropScene.LONE_TREE, countrysideSmokeSlotStartEpochSeconds = 100L)

		assertNull(countrysideSmokeAgeSeconds(params, 99_999L))
		assertEquals(0f, countrysideSmokeAgeSeconds(params, 100_000L))
		assertEquals(5.25f, countrysideSmokeAgeSeconds(params, 105_250L))
		assertNull(countrysideSmokeAgeSeconds(params, 110_000L))
		assertNull(countrysideSmokeAgeSeconds(params.copy(countrysideSmokeSlotStartEpochSeconds = null), 105_250L))
		assertNull(countrysideSmokeAgeSeconds(params.copy(dayPhase = DayPhase.NIGHT), 105_250L))
		assertNull(countrysideSmokeAgeSeconds(params.copy(thunder = true), 105_250L))
	}

	@Test
	fun `entering twilight does not restart a plume and night hides it immediately`() {
		val params = SceneParams(DayPhase.DAWN, 0f, 0f, null, false, 0f, backdropScene = BackdropScene.LONE_TREE, countrysideSmokeSlotStartEpochSeconds = 100L)

		assertEquals(5.25f, countrysideSmokeAgeSeconds(params, 105_250L))
		assertEquals(5.25f, countrysideSmokeAgeSeconds(params.copy(dayPhase = DayPhase.DAY), 105_250L))
		assertEquals(5.25f, countrysideSmokeAgeSeconds(params.copy(dayPhase = DayPhase.DUSK), 105_250L))
		assertNull(countrysideSmokeAgeSeconds(params.copy(dayPhase = DayPhase.NIGHT), 105_250L))
	}

	@Test
	fun `rain without thunder suppresses an active daylight plume`() {
		val dry = SceneParams(DayPhase.DAY, 0f, 0f, null, false, 0f, backdropScene = BackdropScene.LONE_TREE, countrysideSmokeSlotStartEpochSeconds = 100L)
		val rain = checkNotNull(SCENE_PRESETS.find { it.name == "RAIN" }?.precipitation)

		assertEquals(5.25f, countrysideSmokeAgeSeconds(dry, 105_250L))
		assertNull(countrysideSmokeAgeSeconds(dry.copy(precipitation = rain), 105_250L))
	}

	@Test
	fun `a settled wallpaper only wakes early to remove a displayed plume`() {
		assertEquals(4_750L, countrysideSmokeRefreshDelayMillis(100L, 105_250L, 60_000L))
		assertEquals(60_000L, countrysideSmokeRefreshDelayMillis(null, 105_250L, 60_000L))
		assertEquals(60_000L, countrysideSmokeRefreshDelayMillis(100L, 110_000L, 60_000L))
	}
}
