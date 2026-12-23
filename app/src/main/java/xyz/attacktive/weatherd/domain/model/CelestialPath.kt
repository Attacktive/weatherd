package xyz.attacktive.weatherd.domain.model

enum class CelestialPath {
	FIXED,
	ARC,
	TOP_EDGE_ARC;

	val movesAcrossSky get() = this != FIXED

	companion object {
		fun fromStored(arcEnabled: Boolean, topEdgeArc: Boolean) = when {
			!arcEnabled -> FIXED
			topEdgeArc -> TOP_EDGE_ARC
			else -> ARC
		}
	}
}
