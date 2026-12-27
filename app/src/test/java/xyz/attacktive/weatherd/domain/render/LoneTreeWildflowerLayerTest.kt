package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoneTreeWildflowerLayerTest {
	@Test
	fun centralMeadowFlowersStaySparseBoundedAndClearOfPathAndTrunk() {
		val first = LoneTreeWildflowerField.centralMeadowFlowers()
		val second = LoneTreeWildflowerField.centralMeadowFlowers()

		assertEquals(first, second)
		assertTrue("expected sparse scatter in 45..60, got ${first.size}", first.size in 45..60)
		for (flower in first) {
			assertTrue("flower u=${flower.u} out of horizontal bounds", flower.u in 0.03f..0.97f)
			assertTrue("flower refY=${flower.refY} above meadow floor", flower.refY >= 1836f && flower.refY <= 2536f)
			assertFalse("flower collided with path or trunk at (${flower.u * 1440f}, ${flower.refY})", LoneTreeWildflowerField.isExcludedFromCentralMeadow(flower.u * 1440f, flower.refY))
		}
	}

	@Test
	fun summerBloomsKeepTheirPlacementAndLeaveTheTrailAndRootsClear() {
		val original = LoneTreeWildflowerField.centralMeadowFlowers()
		val summer = LoneTreeWildflowerField.summerFlowers(original, 0)
		assertEquals(summer, LoneTreeWildflowerField.summerFlowers(original, 0))
		assertTrue(summer.any { it.petalCount > 5 })
		assertTrue(summer.any { it.petalCount <= 5 })

		for (flower in summer) {
			assertFalse(LoneTreeWildflowerField.isExcludedFromCentralMeadow(flower.u * 1440f, flower.refY))
			assertTrue(original.none { abs(it.u - flower.u) < 0.006f && abs(it.refY - flower.refY) < 8f })
		}
	}

	@Test
	fun seasonalPaletteIncludesAllKindsInSpringAndSparseNonPurpleInAutumn() {
		val flowers = LoneTreeWildflowerField.centralMeadowFlowers()
		val kinds = flowers.map { it.kind }.toSet()
		assertEquals(setOf(0, 1, 2), kinds)

		val autumn = flowers.filter { it.autumnKeep }
		val ratio = autumn.size.toFloat() / flowers.size
		assertTrue("expected autumn ratio around 30%, got $ratio (${autumn.size}/${flowers.size})", ratio in 0.18f..0.42f)
		assertTrue("autumn should not include purple blooms", autumn.none { it.kind == 2 })
	}

	@Test
	fun extensionTilesVaryDeterministicallyByIndex() {
		val leftInner = LoneTreeWildflowerField.extensionTileFlowers(-1)
		val leftOuter = LoneTreeWildflowerField.extensionTileFlowers(-2)
		val rightInner = LoneTreeWildflowerField.extensionTileFlowers(1)

		assertEquals(leftInner, LoneTreeWildflowerField.extensionTileFlowers(-1))
		assertNotEquals(leftInner, leftOuter)
		assertNotEquals(leftInner, rightInner)
		assertTrue(leftInner.all { it.u in 0.06f..0.94f && it.refY in 1836f..2536f })
	}

	@Test
	fun windStrengthAndSwayRespondOnlyWhenWindy() {
		assertEquals(0f, LoneTreeWildflowerField.windStrength(0f, 1f), 0f)
		assertEquals(0f, LoneTreeWildflowerField.windStrength(0.6f, 0f), 0f)

		val flower = LoneTreeWildflowerField.centralMeadowFlowers().first()
		val calmZero = LoneTreeWildflowerField.tipOffset(flower, 120f, 180f, 294.4f, 12f, 0f, 0f)
		val calmLater = LoneTreeWildflowerField.tipOffset(flower, 120f, 180f, 294.4f, 12f, 0f, 1.5f)
		assertEquals(calmZero, calmLater)

		val breeze = LoneTreeWildflowerField.windStrength(0.3f, 0.6f)
		val gust = LoneTreeWildflowerField.windStrength(0.3f, 1.8f)
		assertTrue(gust > breeze)

		val breezeAtZero = LoneTreeWildflowerField.tipOffset(flower, 120f, 180f, 294.4f, 12f, breeze, 0f)
		val breezeAtLater = LoneTreeWildflowerField.tipOffset(flower, 120f, 180f, 294.4f, 12f, breeze, 1.5f)
		val gustAtZero = LoneTreeWildflowerField.tipOffset(flower, 120f, 180f, 294.4f, 12f, gust, 0f)
		assertNotEquals(breezeAtZero, breezeAtLater)
		assertTrue(abs(gustAtZero.first - calmZero.first) > abs(breezeAtZero.first - calmZero.first))
	}
}
