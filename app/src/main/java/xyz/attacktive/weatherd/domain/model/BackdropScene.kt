package xyz.attacktive.weatherd.domain.model

/** What stands on the horizon behind the weather; [NONE] keeps the bare sky the app launched with, [PHOTO] hands the whole backdrop to the user's own images. */
enum class BackdropScene {
	NONE,
	METROPOLIS,
	BEACH,
	MOUNTAINS,
	COUNTRYSIDE,
	PHOTO,
	CLOUD_MOUNTAINS,
	TREESCAPE,
	LAKE,
	ROLLING_HILLS,
	LONE_TREE,
	VILLAGE,
	ALPINE_SUMMIT,
	MISTY_FOREST;

	val ownsTrees get() = this == TREESCAPE || this == LONE_TREE || this == MISTY_FOREST
	val hasSeasons get() = ownsTrees || this == VILLAGE
	val supportsCountrysideSmoke get() = this == ROLLING_HILLS || this == LONE_TREE

	companion object {
		/** The scene stored under [name], or [NONE] when the value is absent or unrecognized (e.g. read by an older build after a downgrade). */
		fun fromName(name: String?) = entries.firstOrNull { it.name == name } ?: NONE
	}
}

/**
 * Whether this scene uses one of the legacy procedural silhouette renderers.
 * Bitmap scenery has dedicated layers; the bare sky and photos have no generated silhouette.
 */
val BackdropScene.drawsScenery
	get() = when (this) {
		BackdropScene.NONE, BackdropScene.PHOTO, BackdropScene.CLOUD_MOUNTAINS, BackdropScene.TREESCAPE, BackdropScene.LAKE, BackdropScene.ROLLING_HILLS, BackdropScene.LONE_TREE, BackdropScene.VILLAGE, BackdropScene.ALPINE_SUMMIT, BackdropScene.MISTY_FOREST -> false
		BackdropScene.METROPOLIS, BackdropScene.BEACH, BackdropScene.MOUNTAINS, BackdropScene.COUNTRYSIDE -> true
	}
