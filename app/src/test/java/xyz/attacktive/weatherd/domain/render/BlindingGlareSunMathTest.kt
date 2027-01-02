package xyz.attacktive.weatherd.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.SunColorPreset

class BlindingGlareSunMathTest {
	@Test
	fun `major ray sway oscillates smoothly over ten seconds`() {
		assertEquals(0f, blindingGlareMajorSwayDegrees(0f), 0.0001f)
		assertEquals(3.5f, blindingGlareMajorSwayDegrees(2.5f), 0.0001f)
		assertEquals(0f, blindingGlareMajorSwayDegrees(5f), 0.0001f)
		assertEquals(-3.5f, blindingGlareMajorSwayDegrees(7.5f), 0.0001f)
		assertEquals(blindingGlareMajorSwayDegrees(1.7f), blindingGlareMajorSwayDegrees(11.7f), 0.0001f)
	}

	@Test
	fun `minor ray sway counter-oscillates over fourteen seconds`() {
		assertEquals(0f, blindingGlareMinorSwayDegrees(0f), 0.0001f)
		assertEquals(-4.5f, blindingGlareMinorSwayDegrees(3.5f), 0.0001f)
		assertEquals(0f, blindingGlareMinorSwayDegrees(7f), 0.0001f)
		assertEquals(4.5f, blindingGlareMinorSwayDegrees(10.5f), 0.0001f)
		assertEquals(blindingGlareMinorSwayDegrees(2.3f), blindingGlareMinorSwayDegrees(16.3f), 0.0001f)
	}

	@Test
	fun `ray radial envelope vanishes inside the core and at the sprite boundary`() {
		val inner = 0.18f / 4.1f
		val fadeSpan = 0.50f / 4.1f
		assertEquals(0f, blindingGlareRayEnvelope(0f, inner, fadeSpan, 1f), 0f)
		assertEquals(0f, blindingGlareRayEnvelope(inner, inner, fadeSpan, 1f), 0f)
		assertTrue("Mid-ray envelope must be visible", blindingGlareRayEnvelope(0.35f, inner, fadeSpan, 1f) > 0.15f)
		assertEquals(0f, blindingGlareRayEnvelope(1f, inner, fadeSpan, 1f), 0f)
		assertEquals(0f, blindingGlareRayEnvelope(1.25f, inner, fadeSpan, 1f), 0f)
	}

	@Test
	fun `palette keeps blinding white core except orange and distinguishes every color preset`() {
		val natural = blindingGlarePalette(DayPhase.DAY, SunColorPreset.NATURAL)
		val white = blindingGlarePalette(DayPhase.DAY, SunColorPreset.WHITE)
		val golden = blindingGlarePalette(DayPhase.DAY, SunColorPreset.GOLDEN)
		val softYellow = blindingGlarePalette(DayPhase.DAY, SunColorPreset.SOFT_YELLOW)
		val orange = blindingGlarePalette(DayPhase.DAY, SunColorPreset.ORANGE)
		val dusk = blindingGlarePalette(DayPhase.DUSK, SunColorPreset.NATURAL)

		assertEquals(WHITE, natural.coreCenter)
		assertEquals(WHITE, white.coreCenter)
		assertEquals(WHITE, golden.coreCenter)
		assertEquals(WHITE, softYellow.coreCenter)
		assertNotEquals(WHITE, orange.coreCenter)

		assertNotEquals(golden.innerHalo, softYellow.innerHalo)
		assertNotEquals(golden.skyWash, softYellow.skyWash)
		assertNotEquals(natural.skyWash, white.skyWash)
		assertNotEquals(natural.skyWash, dusk.skyWash)

		val softHaloGreen = (softYellow.innerHalo shr 8) and 0xFF
		val softHaloBlue = softYellow.innerHalo and 0xFF
		assertTrue("Soft yellow halo must stay visibly yellow: G=$softHaloGreen B=$softHaloBlue", softHaloGreen - softHaloBlue >= 45)

		val softRimGreen = (softYellow.coreRim shr 8) and 0xFF
		val softRimBlue = softYellow.coreRim and 0xFF
		assertTrue("Soft yellow core rim must carry a yellow shoulder: G=$softRimGreen B=$softRimBlue", softRimGreen - softRimBlue >= 30)
	}

	@Test
	fun `phase changes reuse normalized keys and precomputed palettes for fixed presets while natural varies by phase`() {
		for (preset in listOf(SunColorPreset.WHITE, SunColorPreset.GOLDEN, SunColorPreset.SOFT_YELLOW, SunColorPreset.ORANGE)) {
			val dayKey = blindingGlarePaletteKey(DayPhase.DAY, preset)
			assertEquals("$preset must normalize to the same key at dawn", dayKey, blindingGlarePaletteKey(DayPhase.DAWN, preset))
			assertEquals("$preset must normalize to the same key at dusk", dayKey, blindingGlarePaletteKey(DayPhase.DUSK, preset))

			val dayPalette = blindingGlarePalette(DayPhase.DAY, preset)
			assertSame("$preset must reuse the same palette instance at dawn", dayPalette, blindingGlarePalette(DayPhase.DAWN, preset))
			assertSame("$preset must reuse the same palette instance at dusk", dayPalette, blindingGlarePalette(DayPhase.DUSK, preset))
		}

		val naturalDayKey = blindingGlarePaletteKey(DayPhase.DAY, SunColorPreset.NATURAL)
		val naturalDawnKey = blindingGlarePaletteKey(DayPhase.DAWN, SunColorPreset.NATURAL)
		val naturalDuskKey = blindingGlarePaletteKey(DayPhase.DUSK, SunColorPreset.NATURAL)
		assertNotEquals(naturalDayKey, naturalDawnKey)
		assertNotEquals(naturalDayKey, naturalDuskKey)
		assertNotEquals(naturalDawnKey, naturalDuskKey)

		val naturalDay = blindingGlarePalette(DayPhase.DAY, SunColorPreset.NATURAL)
		val naturalDawn = blindingGlarePalette(DayPhase.DAWN, SunColorPreset.NATURAL)
		val naturalDusk = blindingGlarePalette(DayPhase.DUSK, SunColorPreset.NATURAL)
		assertNotEquals(naturalDay, naturalDawn)
		assertNotEquals(naturalDay, naturalDusk)
		assertNotEquals(naturalDawn, naturalDusk)
	}

	@Test
	fun `shared ray alpha masks are color-independent and fade cleanly to zero at the edge`() {
		val masks = buildBlindingGlareAlphaMasks()
		val size = masks.size
		val center = size / 2
		assertEquals(size * size, masks.skyWash.size)
		assertEquals(size * size, masks.innerHalo.size)
		assertEquals(size * size, masks.majorRays.size)
		assertEquals(size * size, masks.minorRays.size)
		assertEquals(0, masks.majorRays[0].toInt() and 0xFF)
		assertEquals(0, masks.minorRays[0].toInt() and 0xFF)
		assertEquals(0, masks.majorRays[center * size + center].toInt() and 0xFF)
		assertTrue("Major rays must carry visible alpha outside the core", masks.majorRays.any { (it.toInt() and 0xFF) >= 40 })
		assertTrue("Minor rays must carry visible alpha outside the core", masks.minorRays.any { (it.toInt() and 0xFF) >= 25 })
	}

	private companion object {
		const val WHITE = 0xFFFFFFFF.toInt()
	}
}
