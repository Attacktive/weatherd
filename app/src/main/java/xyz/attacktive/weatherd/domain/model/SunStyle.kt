package xyz.attacktive.weatherd.domain.model

enum class SunStyle {
	CLASSIC,
	RADIANT,
	STARBURST,
	EDGE_RAYS,
	SOFT_GLOW
}

val DEFAULT_RAINBOW_STYLES = setOf(SunStyle.CLASSIC, SunStyle.RADIANT, SunStyle.STARBURST)
