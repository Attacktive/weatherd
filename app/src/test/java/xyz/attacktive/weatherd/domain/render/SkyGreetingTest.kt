package xyz.attacktive.weatherd.domain.render

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.AnimationIdleTimeout

class SkyGreetingTest {
	@Test
	fun `local day parts change at the hour but not at midnight or a repeated hour`() {
		val zone = ZoneId.of("Europe/Rome")
		fun greeting(time: String, later: Boolean = false): SkyGreeting {
			val local = LocalDateTime.parse(time).atZone(zone)
			val instant = if (later) { local.withLaterOffsetAtOverlap() } else { local }

			return skyGreetingAt(instant.toEpochSecond(), 5, zone) { id ->
				when (id) {
					R.string.sky_greeting_morning -> "BUONGIORNO"
					R.string.sky_greeting_afternoon -> "BUON POMERIGGIO"
					R.string.sky_greeting_evening -> "BUONASERA"
					R.string.sky_greeting_night -> "BUONANOTTE"
					else -> error("Not a greeting: $id")
				}
			}
		}

		val morning = greeting("2026-10-24T05:00")
		val afternoon = greeting("2026-10-24T12:00")
		val evening = greeting("2026-10-24T18:00")
		val night = greeting("2026-10-24T22:00")

		assertEquals("BUONGIORNO", morning.text)
		assertEquals(morning, greeting("2026-10-24T11:59:59"))
		assertEquals("BUON POMERIGGIO", afternoon.text)
		assertEquals(afternoon, greeting("2026-10-24T17:59:59"))
		assertEquals("BUONASERA", evening.text)
		assertEquals(evening, greeting("2026-10-24T21:59:59"))
		assertEquals("BUONANOTTE", night.text)
		assertEquals(night, greeting("2026-10-25T02:30"))
		assertEquals(night, greeting("2026-10-25T02:30", later = true))
		assertEquals(night, greeting("2026-10-25T04:59:59"))
		assertNotEquals(morning.slot, greeting("2026-10-25T05:00").slot)
		assertEquals(4, setOf(morning.slot, afternoon.slot, evening.slot, night.slot).size)
	}

	@Test
	fun `settled and short windows defer without spending a greeting`() {
		val shown = mutableSetOf<Long>()
		val playback = SkyGreetingPlayback(shown::add)
		val greeting = SkyGreeting(10, "GOOD NIGHT", 10)
		val idle = AnimationIdleTimeout.SECONDS_15
		assertTrue(playback.elapsedMillis(greeting, 3_000_000_000L, 0L, idle) < 0L)
		assertTrue(playback.elapsedMillis(greeting, 16_000_000_000L, 0L, idle) < 0L)
		assertTrue(playback.elapsedMillis(null, 17_000_000_000L, 17_000_000_000L, idle) < 0L)
		assertTrue(playback.elapsedMillis(greeting, 17_500_000_000L, 17_000_000_000L, idle) { false } < 0L)
		assertEquals(0L, playback.elapsedMillis(greeting, 18_000_000_000L, 17_000_000_000L, idle))
		assertEquals(12_399L, playback.elapsedMillis(greeting, 30_399_000_000L, 17_000_000_000L, idle))
		assertTrue(playback.elapsedMillis(greeting, 30_400_000_000L, 17_000_000_000L, idle) < 0L)
	}

	@Test
	fun `disabling recreation and duration edits never replay a consumed slot`() {
		val shown = mutableSetOf<Long>()
		val playback = SkyGreetingPlayback(shown::add)
		val greeting = SkyGreeting(20, "GOOD MORNING", 2)
		val idle = AnimationIdleTimeout.NEVER
		assertEquals(0L, playback.elapsedMillis(greeting, 0L, 0L, idle))
		assertEquals(700L, playback.elapsedMillis(greeting, 700_000_000L, 0L, idle))
		assertTrue(playback.elapsedMillis(null, 800_000_000L, 0L, idle) < 0L)
		assertTrue(playback.elapsedMillis(greeting, 900_000_000L, 0L, idle) < 0L)

		val recreated = SkyGreetingPlayback(shown::add)
		assertTrue(recreated.elapsedMillis(greeting, 1_000_000_000L, 0L, idle) < 0L)

		val afternoon = SkyGreeting(21, "GOOD AFTERNOON", 2)
		assertEquals(0L, recreated.elapsedMillis(afternoon, 2_000_000_000L, 0L, idle))
		assertTrue(recreated.elapsedMillis(afternoon, 6_400_000_000L, 0L, idle) < 0L)
		assertTrue(recreated.elapsedMillis(afternoon.copy(holdSeconds = 10), 7_000_000_000L, 0L, idle) < 0L)
	}

	@Test
	fun `resetting history generation allows the same slot to replay`() {
		val shown = mutableSetOf<Long>()
		var generation = 0L
		val playback = SkyGreetingPlayback(claim = shown::add, generation = { generation })
		val greeting = SkyGreeting(30, "GOOD EVENING", 2)
		val idle = AnimationIdleTimeout.NEVER
		assertEquals(0L, playback.elapsedMillis(greeting, 0L, 0L, idle))
		assertTrue(playback.elapsedMillis(greeting, 4_500_000_000L, 0L, idle) < 0L)

		shown.clear()
		generation++
		assertEquals(0L, playback.elapsedMillis(greeting, 5_000_000_000L, 5_000_000_000L, idle))
		assertEquals(500L, playback.elapsedMillis(greeting, 5_500_000_000L, 5_000_000_000L, idle))
	}
}
