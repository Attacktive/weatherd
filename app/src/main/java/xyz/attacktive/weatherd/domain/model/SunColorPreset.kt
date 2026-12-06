package xyz.attacktive.weatherd.domain.model

enum class SunColorPreset {
	NATURAL,
	WHITE,
	GOLDEN,
	ORANGE,
	SOFT_YELLOW;

	companion object {
		fun fromName(value: String?) = entries.firstOrNull { it.name == value } ?: NATURAL
	}
}

val SUN_SIZE_SCALE_RANGE = 0.5f..2f
