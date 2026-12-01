# /// script
# requires-python = ">=3.12"
# dependencies = ["numpy==2.5.3", "pillow==12.3.0"]
# ///
"""Preview the clear-sky cloud decks with `uv run scripts/preview-clear-sky.py [out.png]`."""

# This is a design aid, not a test.
# It re-implements just enough of SceneRenderer.drawScatteredClouds, CloudLayer fair-weather sprite geometry, and skyGradientFor to judge a cloud change in seconds instead of a build-and-install round trip.
# Only the resting frame is drawn: wind is zero, so drift, bob and swell all sit at their timeSeconds = 0 values.
# Placement jitter, mirroring, and morphology-variant choice vary by epoch day on-device; this preview uses nominal anchor centers plus a fixed representative variant layout because size/count tuning does not depend on that daily variation.
# Whenever the cloud geometry, coverage ramp, alpha ramp, or cumulus tint changes in Kotlin, mirror it here, and treat any disagreement with the device as Kotlin being right.

import argparse
from dataclasses import dataclass
from pathlib import Path

import numpy as np
from PIL import Image

DRAWABLE = Path(__file__).resolve().parents[1] / 'app/src/main/res/drawable-nodpi'
WIDTH = 1080
HEIGHT = 2340

# Mirrors CLOUD_SIZE_SCALE_RANGE and CLOUD_COUNT_SCALE_RANGE.
CLOUD_SIZE_SCALE_MIN = 0.5
CLOUD_SIZE_SCALE_MAX = 1.5
CLOUD_COUNT_SCALE_MIN = 0.5
CLOUD_COUNT_SCALE_MAX = 2.0

# Mirrors SceneRenderer: CLOUD_TEXTURE_VIEWPORTS, CUMULUS_FAR_VIEWPORTS, CLOUD_DECK_THRESHOLD, SCATTERED_CLOUD_FLOOR.
NEAR_VIEWPORTS = 4.0
FAR_VIEWPORTS = 2.5
DECK_THRESHOLD = 0.75
SCATTERED_FLOOR = 0.1
CLOUD_FORMATION_PORTRAIT_LIFT = 0.12

# Mirrors CloudLayer.cumulusStyle and nearCompositionAlpha.
NEAR_BASE_HEIGHT_TO_WIDTH = 0.22
NEAR_BASE_HEIGHT_TO_DECK = 0.48
NEAR_ALPHA = 248
NEAR_ALPHA_SCALE = 0.92
NEAR_BLEND_START = 0.50
FAR_BASE_HEIGHT_TO_WIDTH = 0.082
FAR_BASE_HEIGHT_TO_DECK = 0.24
FAR_WIDTH_SCALE = 1.72
FAR_HEIGHT_SCALE = 0.52
FAR_ALPHA_SCALE = 1.18 * 1.12
FAR_RISE = 0.12
FAR_TINT_LIFT = 0.16

# Mirrors ScenePalette.basePhaseGradient, phaseGray, and the dry OVERCAST_GRAY_FLOOR.
SKY_TOP = np.array([74, 144, 217], dtype=np.float32)
SKY_BOTTOM = np.array([169, 214, 245], dtype=np.float32)
SKY_MIDDLE = None
SKY_MIDDLE_POSITION = 0.5
SKY_END_POSITION = 1.0
PHASE_GRAY = np.array([150, 160, 170], dtype=np.float32)
GRAY_FLOOR = 0.75
GRAY_FULL = 0.85
CUMULUS_TINT = np.array([255, 255, 255], dtype=np.float32)
CIRRUS_TINT = np.array([249, 251, 255], dtype=np.float32)
MATERIAL_GRADE = (np.array([89, 121, 153], dtype=np.float32), np.array([255, 246, 213], dtype=np.float32), 0.0)


def smoothstep(start, end, val):
	raw = np.clip((val - start) / (end - start), 0.0, 1.0)

	return raw * raw * (3.0 - 2.0 * raw)


def cloud_grade(phase, progress):
	warm_shadow = np.array([89, 121, 153], dtype=np.float32)
	warm_highlight = np.array([255, 246, 213], dtype=np.float32)
	if phase == 'dawn':
		sunrise = smoothstep(0, 0.5, progress)
		daylight = smoothstep(0.5, 0.85, progress)
		strength = sunrise * (1 - daylight)

		return warm_shadow, warm_highlight, float(max(strength, 0.0))
	if phase == 'dusk':
		sunset_warmth = smoothstep(0.15, 0.5, progress)
		nightfall = smoothstep(0.65, 1.0, progress)
		strength = sunset_warmth * (1 - nightfall)

		return warm_shadow, warm_highlight, float(max(strength, 0.0))

	return warm_shadow, warm_highlight, 0.0


def phase_cumulus_tint(phase, progress):
	if phase == 'day':
		return np.array([255, 255, 255], dtype=np.float32)
	if phase == 'night':
		return np.array([86, 96, 120], dtype=np.float32)
	if phase == 'dawn':
		sunrise = smoothstep(0.0, 0.5, progress)

		return lerp(np.array([86, 96, 120], dtype=np.float32), np.array([255, 255, 255], dtype=np.float32), sunrise)
	if phase == 'dusk':
		nightfall = smoothstep(0.65, 1.0, progress)

		return lerp(np.array([255, 255, 255], dtype=np.float32), np.array([86, 96, 120], dtype=np.float32), nightfall)

	return np.array([255, 255, 255], dtype=np.float32)


def phase_sky(phase, progress):
	gradients = {
		'day': ((74, 144, 217), (169, 214, 245)),
		'dawn': ((58, 103, 151), (246, 169, 132)),
		'dusk': ((38, 49, 79), (232, 130, 91)),
		'night': ((11, 16, 38), (27, 36, 80)),
	}

	grays = {'day': (150, 160, 170), 'dawn': (120, 120, 140), 'dusk': (110, 110, 130), 'night': (28, 32, 42)}
	top, bottom = (np.array(color, dtype=np.float32) for color in gradients[phase])
	day_top, day_bottom = (np.array(color, dtype=np.float32) for color in gradients['day'])
	if phase == 'dawn':
		daylight = smoothstep(0.5, 0.85, progress)
		top, bottom = lerp(top, day_top, daylight), lerp(bottom, day_bottom, daylight)
	elif phase == 'dusk':
		warmth = smoothstep(0.15, 0.5, progress)
		nightfall = smoothstep(0.65, 1.0, progress)
		night_top, night_bottom = (np.array(color, dtype=np.float32) for color in gradients['night'])
		top = lerp(lerp(day_top, top, warmth), night_top, nightfall)
		bottom = lerp(lerp(day_bottom, bottom, warmth), night_bottom, nightfall)

	return top, bottom, np.array(grays[phase], dtype=np.float32)

def phase_sky_middle(phase, progress):
	if phase != 'dawn':
		return None, 0.5, 1.0

	daylight = float(smoothstep(0.5, 0.85, progress))
	if daylight >= 1.0:
		return None, 0.5, 1.0

	position = 0.4 + 0.1 * daylight
	day_top = np.array([74, 144, 217], dtype=np.float32)
	day_bottom = np.array([169, 214, 245], dtype=np.float32)
	day_middle = lerp(day_top, day_bottom, position)
	middle = lerp(np.array([132, 147, 179], dtype=np.float32), day_middle, daylight)

	return middle, position, 0.88 + 0.12 * daylight


NEAR_SPRITES = (
	'cloud_cumulus_hero_broad.webp',
	'cloud_cumulus_hero_broad_alt.webp',
	'cloud_cumulus_hero_soft_broad.webp',
	'cloud_cumulus_hero_soft_broad_alt.webp',
)

FAR_SPRITES = ('cloud_cumulus_far_veil_broad.png', 'cloud_cumulus_far_veil_layered.png')
PARTLY_BANK_SPRITE = 'cloud_overcast_hero.webp'
# These thresholds use effective low-cloud cover, not the normalized scattered-cumulus population weight.
PARTLY_BANK_START_COVERAGE = 0.70
PARTLY_BANK_FULL_COVERAGE = 0.75
PARTLY_BANK_VIEWPORTS = 1.72
PARTLY_BANK_HEIGHT_SCALE = 0.58
PARTLY_BANK_TOP = 0.27
PARTLY_BANK_PHASE = 0.34
PARTLY_BANK_HAZE = 0.34
PARTLY_BANK_ALPHA = 0.055
BROKEN_BLEND_START = 0.90
BROKEN_MAX_BLEND = 0.90

CIRRUS_SPRITES = ('cloud_cirrus_sparse.webp', 'cloud_cirrus_scattered.webp', 'cloud_cirrus_broken.webp')
CIRRUS_FLOOR = 0.1
CIRRUS_VIEWPORTS = 3.0
CIRRUS_TOP = 0.04
CIRRUS_HEIGHT = 0.30
CIRRUS_ALPHA = 230

# The preview intentionally pins representative near-variant choices instead of reproducing daily runtime randomness.
# Runtime cycles through neighboring morphology variants from a daily random offset; these fixed sequences exercise the same vocabulary in a stable preview.
REPRESENTATIVE_SPARSE_VARIANTS = (0, 1)
REPRESENTATIVE_SCATTERED_VARIANTS = (2, 3, 4, 5, 6, 0, 1, 2, 3, 4)
REPRESENTATIVE_PARTLY_VARIANTS = (4, 5, 6, 0, 1, 2, 3, 4, 5, 6, 0, 1, 2, 3, 4, 5, 6, 0)
REPRESENTATIVE_BROKEN_VARIANTS = (5, 6, 0, 1, 2, 3, 4, 5, 6, 0, 1, 2, 3, 4, 5, 6, 0, 1, 2, 3)

# Nominal CloudLayer anchors before its small seeded day-to-day jitter.
SPARSE_ANCHORS = (
	(0.18, 0.34, 1.00, 1.00),
	(0.72, 0.45, 0.82, 0.96),
)

SCATTERED_ANCHORS = (
	(0.03, 0.31, 0.78, 0.94),
	(0.14, 0.50, 0.88, 1.00),
	(0.25, 0.24, 0.72, 0.96),
	(0.36, 0.57, 0.90, 1.00),
	(0.47, 0.38, 0.78, 0.94),
	(0.58, 0.20, 0.70, 0.92),
	(0.69, 0.54, 0.84, 1.00),
	(0.80, 0.32, 0.76, 0.94),
	(0.91, 0.47, 0.82, 0.92),
	(0.99, 0.27, 0.68, 0.90),
)

PARTLY_ANCHORS = (
	(0.03, 0.29, 0.88, 0.94),
	(0.085, 0.65, 0.74, 0.90),
	(0.125, 0.39, 0.76, 0.92),
	(0.17, 0.55, 0.92, 1.00),
	(0.24, 0.31, 0.80, 0.93),
	(0.31, 0.73, 0.78, 0.86),
	(0.38, 0.51, 0.76, 0.90),
	(0.415, 0.21, 0.72, 0.90),
	(0.46, 0.38, 0.96, 1.00),
	(0.535, 0.75, 0.72, 0.88),
	(0.60, 0.64, 0.84, 0.90),
	(0.665, 0.43, 0.78, 0.92),
	(0.73, 0.24, 0.80, 0.92),
	(0.795, 0.63, 0.74, 0.90),
	(0.86, 0.49, 0.92, 1.00),
	(0.925, 0.29, 0.77, 0.90),
	(0.955, 0.55, 0.73, 0.89),
	(0.985, 0.70, 0.80, 0.88),
)

BROKEN_ANCHORS = (
	(0.02, 0.42, 0.86, 1.00),
	(0.08, 0.23, 0.68, 0.96),
	(0.115, 0.64, 0.74, 0.93),
	(0.15, 0.58, 0.78, 1.00),
	(0.22, 0.34, 0.92, 1.00),
	(0.29, 0.18, 0.65, 0.94),
	(0.325, 0.62, 0.71, 0.92),
	(0.36, 0.50, 0.82, 1.00),
	(0.43, 0.29, 0.72, 0.94),
	(0.50, 0.61, 0.76, 0.90),
	(0.57, 0.40, 0.88, 1.00),
	(0.64, 0.25, 0.69, 0.94),
	(0.675, 0.37, 0.79, 0.94),
	(0.71, 0.54, 0.80, 1.00),
	(0.78, 0.17, 0.64, 0.92),
	(0.85, 0.46, 0.84, 1.00),
	(0.885, 0.18, 0.70, 0.92),
	(0.91, 0.31, 0.70, 0.92),
	(0.96, 0.59, 0.73, 0.90),
	(0.995, 0.38, 0.77, 0.92),
)

FAR_ANCHORS = (
	(0.06, 0.38, 0.92, 0.94),
	(0.14, 0.51, 0.72, 0.78),
	(0.23, 0.56, 0.78, 0.88),
	(0.42, 0.30, 0.84, 0.92),
	(0.61, 0.61, 0.74, 0.86),
	(0.70, 0.54, 0.70, 0.80),
	(0.79, 0.43, 0.90, 0.94),
	(0.95, 0.27, 0.70, 0.84),
)
@dataclass(frozen=True)
class CumulusProfile:
	kind: str
	sprite_names: tuple[str, ...]
	anchors: tuple[tuple[float, float, float, float], ...]
	viewports: float
	variant_indices: tuple[int, ...] | None = None


@dataclass(frozen=True)
class CumulusGeometry:
	deck_height: float
	offset: float
	top: float
	size_scale: float


@dataclass(frozen=True)
class SpriteGeometry:
	center_x: float
	center_y: float
	width: float
	height: float


@dataclass(frozen=True)
class HeroPart:
	sprite_index: int
	offset_x: float = 0.0
	offset_y: float = 0.0
	scale: float = 1.0
	width_scale: float = 1.0
	height_scale: float = 1.0
	alpha_scale: float = 1.0


@dataclass(frozen=True)
class HeroVariant:
	parts: tuple[HeroPart, ...]


HERO_VARIANTS = (
	HeroVariant((HeroPart(0),)),
	HeroVariant((
		HeroPart(0, offset_y=0.06, scale=0.92, width_scale=0.96, height_scale=0.98),
		HeroPart(2, offset_x=-0.08, offset_y=-0.30, scale=0.58, width_scale=0.84, height_scale=1.16, alpha_scale=0.92),
	)),
	HeroVariant((HeroPart(2, scale=0.84, alpha_scale=0.82),)),
	HeroVariant((
		HeroPart(1, scale=0.90, width_scale=1.24, height_scale=0.72),
		HeroPart(3, offset_x=0.30, offset_y=0.08, scale=0.62, width_scale=1.16, height_scale=0.68, alpha_scale=0.72),
	)),
	HeroVariant((HeroPart(1),)),
	HeroVariant((
		HeroPart(2, offset_x=-0.20, offset_y=0.02, scale=0.70, width_scale=0.90, height_scale=0.86, alpha_scale=0.78),
		HeroPart(3, offset_x=0.24, offset_y=-0.07, scale=0.64, width_scale=0.88, height_scale=0.82, alpha_scale=0.74),
	)),
	HeroVariant((HeroPart(3, scale=0.84, alpha_scale=0.82),)),
)


FAR_PROFILE = CumulusProfile('far', FAR_SPRITES, FAR_ANCHORS, FAR_VIEWPORTS)
COVERAGE_STEPS = (
	CumulusProfile('sparse', NEAR_SPRITES, SPARSE_ANCHORS, NEAR_VIEWPORTS, REPRESENTATIVE_SPARSE_VARIANTS),
	CumulusProfile('scattered', NEAR_SPRITES, SCATTERED_ANCHORS, NEAR_VIEWPORTS, REPRESENTATIVE_SCATTERED_VARIANTS),
	CumulusProfile('partly', NEAR_SPRITES, PARTLY_ANCHORS, NEAR_VIEWPORTS, REPRESENTATIVE_PARTLY_VARIANTS),
	CumulusProfile('broken', NEAR_SPRITES, BROKEN_ANCHORS, NEAR_VIEWPORTS, REPRESENTATIVE_BROKEN_VARIANTS),
)


def lerp(a, b, fraction):
	return a + (b - a) * float(np.clip(fraction, 0, 1))


def kotlin_round(value):
	return int(np.floor(value + 0.5))


def lift_toward_white(color, amount):
	return color + (255 - color) * amount


def effective_cloudiness(cloudiness, cloud_count_scale):
	clamped_scale = float(np.clip(cloud_count_scale, CLOUD_COUNT_SCALE_MIN, CLOUD_COUNT_SCALE_MAX))

	return float(np.clip(cloudiness * clamped_scale, 0, 1))


def near_cumulus_step(coverage):
	partly_index = 2.0
	linear_step = coverage * (len(COVERAGE_STEPS) - 1)
	if linear_step <= partly_index:
		return linear_step

	if coverage <= BROKEN_BLEND_START:
		return partly_index

	return partly_index + BROKEN_MAX_BLEND * float(np.clip((coverage - BROKEN_BLEND_START) / (1.0 - BROKEN_BLEND_START), 0, 1))


def sky(cloudiness):
	"""Mirrors the dry phase palette, including explicit Natural dawn stops, without solar glow or vignette."""
	overcast = float(np.clip((cloudiness - GRAY_FLOOR) / (GRAY_FULL - GRAY_FLOOR), 0, 1))
	top = lerp(SKY_TOP, PHASE_GRAY, overcast)
	bottom = lerp(SKY_BOTTOM, PHASE_GRAY, overcast)
	middle = None
	if SKY_MIDDLE is not None:
		middle = lerp(SKY_MIDDLE, PHASE_GRAY, overcast)

	if cloudiness > DECK_THRESHOLD:
		top *= 0.93
		bottom *= 0.93
		if middle is not None:
			middle *= 0.93

	ramp = np.linspace(0, 1, HEIGHT, dtype=np.float32)
	if middle is None:
		column = top[None, :] * (1 - ramp[:, None]) + bottom[None, :] * ramp[:, None]
	else:
		stops = (0.0, SKY_MIDDLE_POSITION, SKY_END_POSITION)
		column = np.stack(
			[
				np.interp(ramp, stops, (top[channel], middle[channel], bottom[channel]))
				for channel in range(3)
			],
			axis=1
		).astype(np.float32)

	return np.repeat(column[:, None, :], WIDTH, axis=1), top, bottom


def near_composition_alpha(kind, alpha):
	if kind == 'sparse':
		return alpha

	floor = int(255 * NEAR_BLEND_START)
	if alpha <= floor:
		return 0

	return min(int((alpha - floor) / (1 - NEAR_BLEND_START)), 255)

def apply_sprite_lighting(patch_rgb, multiply, grade):
	if grade is not None and grade[2] > 0:
		shadow, highlight, strength = grade
		mult = multiply / 255.0
		luma = patch_rgb @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
		slope = strength * (highlight - shadow) / 127.0
		rgb = np.empty_like(patch_rgb)
		for c in range(3):
			rgb[:, :, c] = (slope[c] * luma + (1.0 - strength) * patch_rgb[:, :, c] + (strength * shadow[c] - 128.0 * slope[c])) * mult[c]

		return np.clip(rgb, 0, 255)

	return np.clip(patch_rgb * (multiply[None, None, :] / 255.0), 0, 255)


@dataclass(frozen=True)
class BankPlacement:
	viewports: float
	height: float
	offset: float
	top: float



def composite_sprite(destination, source, geometry, multiply, alpha, grade=None):
	if alpha <= 0 or geometry.width <= 0 or geometry.height <= 0:
		return

	resized = source.resize((max(round(geometry.width), 1), max(round(geometry.height), 1)), Image.Resampling.BILINEAR)
	patch = np.asarray(resized, dtype=np.float32)
	rgb = apply_sprite_lighting(patch[:, :, :3], multiply, grade)

	opacity = patch[:, :, 3:4] / 255.0 * (alpha / 255.0)

	left = round(geometry.center_x - patch.shape[1] * 0.5)
	top = round(geometry.center_y - patch.shape[0] * 0.5)
	right = left + patch.shape[1]
	bottom = top + patch.shape[0]

	dst_left = max(left, 0)
	dst_top = max(top, 0)
	dst_right = min(right, WIDTH)
	dst_bottom = min(bottom, HEIGHT)
	if dst_left >= dst_right or dst_top >= dst_bottom:
		return

	src_left = dst_left - left
	src_top = dst_top - top
	src_right = src_left + (dst_right - dst_left)
	src_bottom = src_top + (dst_bottom - dst_top)
	patch_rgb = rgb[src_top:src_bottom, src_left:src_right]
	patch_opacity = opacity[src_top:src_bottom, src_left:src_right]
	destination[dst_top:dst_bottom, dst_left:dst_right] = patch_rgb * patch_opacity + destination[dst_top:dst_bottom, dst_left:dst_right] * (1 - patch_opacity)


def draw_bank(destination, sprite_name, placement, multiply, alpha, grade=None):
	period = WIDTH * placement.viewports
	wrapped_offset = placement.offset % period
	sprite = Image.open(DRAWABLE / sprite_name).convert('RGBA')
	for shift in (-1, 0, 1):
		left = wrapped_offset + shift * period
		center_x = left + period * 0.5
		if left >= WIDTH or left + period <= 0:
			continue

		geometry = SpriteGeometry(center_x, placement.top + placement.height * 0.5, period, placement.height)
		composite_sprite(destination, sprite, geometry, multiply, alpha, grade)

def draw_cirrus(destination, high_cloudiness, cloud_scale):
	if high_cloudiness <= CIRRUS_FLOOR or cloud_scale <= 0:
		return

	coverage = float(np.clip((high_cloudiness - CIRRUS_FLOOR) / (1 - CIRRUS_FLOOR), 0, 1))
	progress = coverage * len(CIRRUS_SPRITES)
	full_populations = min(int(progress), len(CIRRUS_SPRITES))
	partial = progress - full_populations
	alpha = min(max(kotlin_round(CIRRUS_ALPHA * cloud_scale), 0), 255)
	for index in range(full_populations):
		draw_bank(
			destination,
			CIRRUS_SPRITES[index],
			BankPlacement(CIRRUS_VIEWPORTS, HEIGHT * CIRRUS_HEIGHT, -WIDTH * 0.13, HEIGHT * CIRRUS_TOP),
			CIRRUS_TINT,
			alpha
		)

	if full_populations < len(CIRRUS_SPRITES) and partial > 0:
		draw_bank(
			destination,
			CIRRUS_SPRITES[full_populations],
			BankPlacement(CIRRUS_VIEWPORTS, HEIGHT * CIRRUS_HEIGHT, -WIDTH * 0.13, HEIGHT * CIRRUS_TOP),
			CIRRUS_TINT,
			kotlin_round(alpha * partial)
		)

def cumulus_style(profile, geometry, multiply, alpha):
	if profile.kind == 'far':
		base_height = min(WIDTH * FAR_BASE_HEIGHT_TO_WIDTH, geometry.deck_height * FAR_BASE_HEIGHT_TO_DECK) * geometry.size_scale

		return base_height, geometry.deck_height * FAR_RISE, FAR_WIDTH_SCALE, FAR_HEIGHT_SCALE, FAR_ALPHA_SCALE, lift_toward_white(multiply, FAR_TINT_LIFT), alpha

	base_height = min(WIDTH * NEAR_BASE_HEIGHT_TO_WIDTH, geometry.deck_height * NEAR_BASE_HEIGHT_TO_DECK) * geometry.size_scale

	return base_height, 0, 1.0, 1.0, NEAR_ALPHA_SCALE, multiply, near_composition_alpha(profile.kind, alpha)


def cumulus_variant_parts(profile, index, sprite_count):
	if profile.kind == 'far':
		return (HeroPart(index % sprite_count),)

	variant_index = index % sprite_count if profile.variant_indices is None else profile.variant_indices[index]

	return HERO_VARIANTS[variant_index].parts



def draw_cumulus(destination, profile, geometry, multiply, alpha):
	"""Mirror CloudLayer's center-preserving sprite geometry; size changes each body, never the repeat span or anchor centers."""
	base_height, top_offset, width_scale, height_scale, style_alpha, tint, comp_alpha = cumulus_style(profile, geometry, multiply, alpha)
	if comp_alpha <= 0:
		return

	period = WIDTH * profile.viewports
	sprites = [Image.open(DRAWABLE / name).convert('RGBA') for name in profile.sprite_names]
	wrapped_offset = geometry.offset % period
	for index, (x_fraction, y_fraction, placement_scale, alpha_scale) in enumerate(profile.anchors):
		base_center_x = (wrapped_offset + period * x_fraction) % period
		base_center_y = geometry.top - top_offset + geometry.deck_height * y_fraction
		parts = cumulus_variant_parts(profile, index, len(sprites))

		for part in parts:
			sprite = sprites[part.sprite_index]
			sprite_height = base_height * placement_scale * height_scale * part.scale * part.height_scale
			sprite_width = sprite_height * sprite.width / sprite.height * width_scale * part.width_scale
			center_x = base_center_x + part.offset_x * base_height * placement_scale
			center_y = base_center_y + part.offset_y * base_height * placement_scale
			sprite_alpha = int(comp_alpha * style_alpha * alpha_scale * part.alpha_scale)

			for shift in (-1, 0, 1):
				wrapped_x = center_x + shift * period
				if wrapped_x + sprite_width * 0.5 < 0 or wrapped_x - sprite_width * 0.5 > WIDTH:
					continue

				sprite_geometry = SpriteGeometry(wrapped_x, center_y, sprite_width, sprite_height)
				composite_sprite(destination, sprite, sprite_geometry, tint, sprite_alpha, MATERIAL_GRADE)


def preview_cloud_layers(cloudiness, cloud_count_scale, cloud_layers):
	effective = effective_cloudiness(cloudiness, cloud_count_scale)
	if cloud_layers is None:
		return effective, effective, effective, 0.0

	return (
		effective,
		effective_cloudiness(cloud_layers[0], cloud_count_scale),
		effective_cloudiness(cloud_layers[1], cloud_count_scale),
		effective_cloudiness(cloud_layers[2], cloud_count_scale),
	)


def draw_preview_far_clouds(destination, mid_cloudiness, cloud_scale, size_scale, far_color, cloud_top):
	if mid_cloudiness <= SCATTERED_FLOOR:
		return

	mid_coverage = float(np.clip((mid_cloudiness - SCATTERED_FLOOR) / (DECK_THRESHOLD - SCATTERED_FLOOR), 0, 1))
	far_coverage = mid_coverage * mid_coverage
	far_alpha = min(max(kotlin_round((60 + 120 * far_coverage) * cloud_scale), 0), 255)
	far_geometry = CumulusGeometry(HEIGHT * 0.34, -WIDTH * 0.34, cloud_top + HEIGHT * 0.22, size_scale)
	draw_cumulus(destination, FAR_PROFILE, far_geometry, far_color, far_alpha)


def draw_preview_partly_bank(destination, low_cloudiness, cloud_scale, top):
	partly_bank_weight = float(np.clip((low_cloudiness - PARTLY_BANK_START_COVERAGE) / (PARTLY_BANK_FULL_COVERAGE - PARTLY_BANK_START_COVERAGE), 0, 1))
	if partly_bank_weight <= 0:
		return

	partly_bank_height = min(WIDTH * PARTLY_BANK_VIEWPORTS / 3.0 * PARTLY_BANK_HEIGHT_SCALE, HEIGHT * 0.55)
	partly_bank_color = lerp(CUMULUS_TINT, top, PARTLY_BANK_HAZE)
	partly_bank_alpha = kotlin_round(255 * PARTLY_BANK_ALPHA * partly_bank_weight * cloud_scale)
	draw_bank(
		destination,
		PARTLY_BANK_SPRITE,
		BankPlacement(PARTLY_BANK_VIEWPORTS, partly_bank_height, -WIDTH * PARTLY_BANK_PHASE, HEIGHT * (PARTLY_BANK_TOP - CLOUD_FORMATION_PORTRAIT_LIFT)),
		partly_bank_color,
		partly_bank_alpha,
		MATERIAL_GRADE
	)


def draw_preview_near_clouds(destination, low_cloudiness, coverage, cloud_scale, size_scale, cloud_top):
	step = near_cumulus_step(coverage)
	lower = int(np.floor(step))
	blend = step - lower
	if low_cloudiness <= SCATTERED_FLOOR:
		return lower, blend

	near_alpha = min(max(kotlin_round(NEAR_ALPHA * cloud_scale), 0), 255)
	near_geometry = CumulusGeometry(HEIGHT * 0.46, -WIDTH * 0.78, cloud_top, size_scale)
	for index, weight in ((lower, 1.0), (lower + 1, blend)):
		if index >= len(COVERAGE_STEPS) or weight < 0.02:
			continue

		profile = COVERAGE_STEPS[index]
		alpha = near_alpha if weight == 1.0 else min(max(kotlin_round(NEAR_ALPHA * cloud_scale * weight), 0), 255)
		draw_cumulus(destination, profile, near_geometry, CUMULUS_TINT, alpha)

	return lower, blend


def clear_sky(cloudiness, cloud_scale=1.0, cloud_size_scale=1.0, cloud_count_scale=1.0, cloud_layers=None):
	"""Mirrors layered dry-cloud rendering at timeSeconds = 0 with no wind."""
	effective, low, mid, high = preview_cloud_layers(cloudiness, cloud_count_scale, cloud_layers)
	opaque = max(low, mid)
	canvas, top, _ = sky(opaque)
	coverage = float(np.clip((low - SCATTERED_FLOOR) / (DECK_THRESHOLD - SCATTERED_FLOOR), 0, 1))
	size_scale = float(np.clip(cloud_size_scale, CLOUD_SIZE_SCALE_MIN, CLOUD_SIZE_SCALE_MAX))
	cloud_top = HEIGHT * (0.10 - CLOUD_FORMATION_PORTRAIT_LIFT)
	far_color = lerp(CUMULUS_TINT, top, 0.35)

	draw_cirrus(canvas, high, cloud_scale)
	draw_preview_far_clouds(canvas, mid, cloud_scale, size_scale, far_color, cloud_top)
	draw_preview_partly_bank(canvas, low, cloud_scale, top)
	lower, blend = draw_preview_near_clouds(canvas, low, coverage, cloud_scale, size_scale, cloud_top)

	luma = 0.2126 * canvas[:, :, 0] + 0.7152 * canvas[:, :, 1] + 0.0722 * canvas[:, :, 2]
	print(f'cloudiness={cloudiness:.2f} effective={effective:.2f} low={low:.2f} mid={mid:.2f} high={high:.2f} coverage={coverage:.2f} size={size_scale:.2f} count={cloud_count_scale:.2f} step={COVERAGE_STEPS[lower].kind}+{blend:.2f}', end=' ')
	print(f'luma p5={np.percentile(luma, 5):5.1f} p99={np.percentile(luma, 99):5.1f} above200={(luma > 200).mean() * 100:5.2f}%')

	return canvas

def main():
	parser = argparse.ArgumentParser(description='Preview Weatherd clear-sky cloud rendering.')
	parser.add_argument('out', nargs='?', type=Path, default=Path('clear-sky-preview.png'))
	parser.add_argument('--cloud-size', type=float, default=1.0, help='Cloud body size scale (0.5–1.5).')
	parser.add_argument('--cloud-count', type=float, default=1.0, help='Rendered cloud coverage scale (0.5–2.0).')
	parser.add_argument('--phase', choices=('dawn', 'day', 'dusk', 'night'), default='day')
	parser.add_argument('--progress', type=float, default=0.5)
	parser.add_argument('--cover', type=float, help='Export a single aspect-correct portrait for this cover.')
	args = parser.parse_args()

	global MATERIAL_GRADE, SKY_TOP, SKY_BOTTOM, SKY_MIDDLE, SKY_MIDDLE_POSITION, SKY_END_POSITION, PHASE_GRAY, CUMULUS_TINT, CIRRUS_TINT
	MATERIAL_GRADE = cloud_grade(args.phase, args.progress)
	SKY_TOP, SKY_BOTTOM, PHASE_GRAY = phase_sky(args.phase, args.progress)
	SKY_MIDDLE, SKY_MIDDLE_POSITION, SKY_END_POSITION = phase_sky_middle(args.phase, args.progress)
	CUMULUS_TINT = phase_cumulus_tint(args.phase, args.progress)
	CIRRUS_TINT = np.array({'day': (249, 251, 255), 'dawn': (246, 230, 234), 'dusk': (238, 216, 226), 'night': (116, 132, 164)}[args.phase], dtype=np.float32)

	if args.cover is not None:
		canvas = clear_sky(args.cover, cloud_size_scale=args.cloud_size, cloud_count_scale=args.cloud_count)
		image = Image.fromarray(np.clip(canvas, 0, 255).astype(np.uint8))
		image.save(args.out)
		print(f'{args.out}: {image.width}x{image.height}')

		return

	legacy = [
		clear_sky(cloudiness, cloud_size_scale=args.cloud_size, cloud_count_scale=args.cloud_count)
		for cloudiness in (0.2, 0.4, 0.55, 0.7, 0.75)
	]
	# LOW and MID stay inside the runtime scattered-cloud range because this clear-sky design aid does not implement overcast banks.
	layered = [
		clear_sky(
			0.8,
			cloud_size_scale=args.cloud_size,
			cloud_count_scale=args.cloud_count,
			cloud_layers=layers
		)
		for layers in ((0.7, 0.05, 0.05), (0.05, 0.7, 0.05), (0.05, 0.05, 0.8))
	]

	strip = np.concatenate(legacy + layered, axis=1)
	image = Image.fromarray(np.clip(strip, 0, 255).astype(np.uint8))
	image = image.resize((image.width // 8, image.height // 5), Image.Resampling.LANCZOS)
	image.save(args.out)
	print(f'{args.out}: {image.width}x{image.height}')

if __name__ == '__main__':
	main()
