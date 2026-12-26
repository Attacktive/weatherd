package xyz.attacktive.weatherd.domain.render

import android.graphics.Paint
import android.graphics.Path

/** A single small sprite shared by all four seasons, prepared with the Village artwork. */
internal fun villageGrandparentsSprite() = renderImmutableBitmap(128, 96) { canvas ->
	val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
	val wood = 0xFF674737.toInt()
	val skin = 0xFFE1A87B.toInt()
	val hair = 0xFFECE4D3.toInt()
	val boots = 0xFF302A2A.toInt()
	val coat = 0xFF365055.toInt()
	val shawl = 0xFF9E4941.toInt()

	fun line(x: Float, y: Float, endX: Float, endY: Float, width: Float, color: Int) {
		paint.color = color
		paint.strokeWidth = width
		canvas.drawLine(x, y, endX, endY, paint)
	}

	fun oval(x: Float, y: Float, radiusX: Float, radiusY: Float, color: Int) {
		paint.color = color
		canvas.drawOval(x - radiusX, y - radiusY, x + radiusX, y + radiusY, paint)
	}

	oval(64f, 87f, 62f, 7f, 0x441B211F)
	line(14f, 39f, 14f, 84f, 5f, wood)
	line(114f, 39f, 114f, 84f, 5f, wood)
	for (y in listOf(40f, 51f, 63f)) {
		line(9f, y, 119f, y, 8f, wood)
		line(8f, y - 3f, 120f, y - 3f, 2f, 0xFFBE8B58.toInt())
	}

	// Grandfather in a flat cap, leaning on his cane.
	line(35f, 61f, 29f, 83f, 10f, 0xFF424044.toInt())
	line(51f, 61f, 52f, 84f, 10f, 0xFF34343A.toInt())
	line(27f, 85f, 35f, 85f, 6f, boots)
	line(51f, 86f, 60f, 86f, 6f, boots)
	line(40f, 38f, 43f, 55f, 30f, coat)
	line(34f, 61f, 52f, 61f, 10f, coat)
	line(47f, 32f, 49f, 45f, 5f, 0xFFCA9449.toInt())
	oval(44f, 21f, 11f, 13f, skin)
	oval(54f, 23f, 3f, 2f, skin)
	oval(36f, 20f, 4f, 8f, hair)
	oval(48f, 28f, 8f, 4f, hair)
	oval(50f, 20f, 1.5f, 1.5f, boots)
	oval(41f, 12f, 14f, 7f, 0xFF655041.toInt())
	line(31f, 15f, 57f, 16f, 4f, boots)
	line(31f, 39f, 33f, 54f, 10f, 0xFF48676B.toInt())
	line(34f, 54f, 50f, 50f, 9f, 0xFF48676B.toInt())
	line(52f, 51f, 63f, 51f, 3f, wood)
	line(61f, 51f, 63f, 87f, 3f, wood)
	oval(54f, 50f, 5f, 4f, skin)

	// Grandmother in a wool shawl with a folded skirt and a silver bun.
	line(73f, 86f, 81f, 86f, 6f, boots)
	line(89f, 86f, 95f, 86f, 6f, boots)
	val skirt = Path().apply {
		moveTo(75f, 52f)
		lineTo(99f, 53f)
		lineTo(106f, 80f)
		quadTo(84f, 87f, 68f, 80f)
		close()
	}

	paint.color = 0xFF433855.toInt()
	canvas.drawPath(skirt, paint)
	line(83f, 62f, 79f, 79f, 4f, 0xFF6D546D.toInt())
	line(88f, 40f, 87f, 50f, 30f, shawl)
	oval(95f, 16f, 7f, 7f, 0xFFB4AFAD.toInt())
	oval(85f, 22f, 12f, 13f, hair)
	oval(81f, 26f, 9f, 10f, skin)
	oval(73f, 26f, 2.5f, 2f, skin)
	oval(77f, 24f, 1.5f, 1.5f, boots)
	line(78f, 36f, 91f, 41f, 6f, 0xFFE5B074.toInt())
	line(96f, 42f, 94f, 54f, 10f, 0xFFB75945.toInt())
	line(94f, 54f, 79f, 57f, 9f, 0xFFB75945.toInt())
	oval(77f, 57f, 6f, 4f, skin)
}
