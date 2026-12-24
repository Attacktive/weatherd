# /// script
# requires-python = ">=3.12"
# dependencies = ["numpy==2.5.3", "pillow==12.3.0"]
# ///
"""Paint an original seasonal countryside village backdrop. All geometry is in a 1440 x 2560 portrait frame."""
from dataclasses import dataclass
from math import cos, hypot, pi, radians, sin
from pathlib import Path
from random import Random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

OUT = Path(__file__).resolve().parents[1] / 'app/src/main/res/drawable-nodpi'
W, H = 1440, 2560
ART_TOP = 1600
ART_HEIGHT = H - ART_TOP
MEADOW_TOP = 1750
MEADOW_HEIGHT = H - MEADOW_TOP
MEADOW_OFFSET = MEADOW_TOP - ART_TOP
SEASONS = ('spring', 'summer', 'autumn', 'winter')

MEADOW_PALETTES = {
	'spring': ((155, 174, 108), (62, 96, 46), (206, 204, 132)),
	'summer': ((164, 170, 100), (76, 100, 44), (212, 194, 118)),
	'autumn': ((174, 146, 94), (110, 80, 46), (212, 176, 120)),
	'winter': ((212, 220, 228), (184, 198, 214), (144, 128, 108)),
}

FAR_RIDGE_PALETTES = {
	'spring': ((154, 174, 184), (120, 144, 160), (196, 214, 224)),
	'summer': ((158, 175, 178), (124, 144, 156), (199, 215, 222)),
	'autumn': ((168, 165, 168), (130, 138, 152), (202, 208, 216)),
	'winter': ((196, 208, 220), (154, 172, 190), (220, 228, 236)),
}

MID_RIDGE_PALETTES = {
	'spring': ((134, 164, 116), (92, 122, 102), (174, 194, 186)),
	'summer': ((142, 160, 108), (94, 116, 92), (180, 192, 178)),
	'autumn': ((166, 136, 94), (110, 96, 88), (186, 178, 170)),
	'winter': ((206, 216, 226), (152, 169, 188), (214, 224, 234)),
}

SOIL_PALETTES = {
	'spring': (176, 146, 110),
	'summer': (184, 150, 108),
	'autumn': (166, 126, 86),
	'winter': (168, 166, 162),
}

SPRUCE_PALETTES = {
	'spring': ((28, 56, 40), (46, 86, 54), (80, 124, 72)),
	'summer': ((22, 48, 36), (38, 76, 50), (66, 110, 66)),
	'autumn': ((32, 52, 40), (50, 74, 52), (76, 98, 66)),
	'winter': ((30, 48, 48), (48, 70, 68), (78, 100, 96)),
}

BUSH_PALETTES = {
	'spring': ((42, 78, 42), (124, 166, 80)),
	'summer': ((30, 64, 38), (98, 140, 60)),
	'autumn': ((86, 62, 40), (168, 124, 62)),
}

GRASS_TUFT_PALETTES = {
	'spring': ((78, 112, 54), (132, 158, 86)),
	'summer': ((84, 110, 50), (138, 152, 78)),
	'autumn': ((118, 90, 52), (166, 134, 82)),
	'winter': ((206, 218, 230), (236, 244, 252)),
}

BACK_TREES = (
	('spruce', 58, 1782, 62, 0.24),
	('spruce', 92, 1786, 48, 0.23),
	('decid', 142, 1788, 56, 0.22, False),
	('decid', 284, 1796, 54, 0.20, True),
	('spruce', 320, 1794, 46, 0.20),
	('spruce', 525, 1800, 62, 0.19),
	('spruce', 558, 1802, 48, 0.19),
	('decid', 606, 1802, 54, 0.18, False),
	('decid', 816, 1798, 56, 0.19, True),
	('spruce', 862, 1796, 60, 0.19),
	('spruce', 1085, 1798, 66, 0.19),
	('spruce', 1124, 1794, 52, 0.20),
	('decid', 1172, 1794, 52, 0.21, False),
	('spruce', 1326, 1786, 68, 0.23),
	('spruce', 1368, 1784, 52, 0.24),
)

MID_FOLIAGE = (
	('decid', 278, 1862, 72, 0.10, True),
	('spruce', 536, 1858, 78, 0.10),
	('decid', 836, 1864, 68, 0.09, False),
	('spruce', 1128, 1868, 82, 0.10),
	('bush', 242, 1844, 24, 13, 0.12),
	('bush', 610, 1846, 22, 13, 0.11),
	('bush', 782, 1848, 22, 12, 0.11),
	('bush', 1178, 1852, 22, 13, 0.12),
)

FRONT_FOLIAGE = (
	('bush', 306, 1906, 22, 12, 0.03),
	('bush', 498, 1908, 22, 13, 0.03),
	('bush', 892, 1914, 21, 13, 0.03),
	('bush', 1080, 1912, 22, 13, 0.03),
	('decid', 112, 1898, 82, 0.06, False),
	('spruce', 1318, 1902, 92, 0.06),
	('spruce', 1364, 1894, 68, 0.07),
)

FENCE_SEGMENTS = (
	((218, 1904), (312, 1908), 5, 15, 0.04),
	((506, 1910), (618, 1916), 6, 16, 0.03),
	((796, 1920), (896, 1916), 6, 16, 0.03),
	((1082, 1914), (1188, 1906), 6, 15, 0.04),
)


@dataclass(frozen=True)
class PaintContext:
	draw: ImageDraw.ImageDraw
	shadow_draw: ImageDraw.ImageDraw
	season: str
	rng: Random
	scale: int = 2


@dataclass(frozen=True)
class BranchStyle:
	bark: tuple[int, int, int]
	bark_lit: tuple[int, int, int]
	snow_col: tuple[int, int, int]
	tips: list[tuple[float, float]]


@dataclass(frozen=True)
class WindowStyle:
	glass_day: tuple[int, int, int]
	frame_col: tuple[int, int, int]
	shutter_col: tuple[int, int, int]
	scale: float


def clamp(value, lo=0.0, hi=1.0):
	return max(lo, min(hi, value))


def mist_color(season):
	return (182, 198, 206) if season != 'winter' else (210, 220, 232)


def blend_color(a, b, amount):
	t = clamp(amount)

	return tuple(int(round(x + (y - x) * t)) for x, y in zip(a, b))


def smooth_noise(cols, rows, size, rng):
	return np.asarray(
		Image.fromarray(rng.standard_normal((rows, cols)).astype(np.float32)).resize(size, Image.Resampling.BICUBIC),
		dtype=np.float32,
	)


def field_noise(rng, cols, rows, height):
	low = Image.fromarray(rng.integers(0, 256, (rows, cols), dtype=np.uint8))

	return np.asarray(low.resize((W, height), Image.Resampling.BICUBIC), dtype=np.float32) / 255.0 - 0.5


def ridge_profiles():
	rng = np.random.default_rng(5771)
	t = np.arange(W, dtype=np.float32) / W
	far = (
		1666
		- 36 * np.exp(-((t - 0.14) / 0.18) ** 2)
		- 34 * np.exp(-((t - 0.87) / 0.16) ** 2)
		+ 16 * np.exp(-((t - 0.54) / 0.25) ** 2)
		- 11 * np.exp(-((t - 0.36) / 0.11) ** 2)
		- 10 * np.exp(-((t - 0.72) / 0.10) ** 2)
		+ smooth_noise(14, 1, (W, 1), rng)[0] * 3.6
		+ smooth_noise(36, 1, (W, 1), rng)[0] * 1.4
	)
	mid = (
		1722
		- 28 * np.exp(-((t - 0.15) / 0.17) ** 2)
		- 22 * np.exp(-((t - 0.86) / 0.17) ** 2)
		+ 14 * np.exp(-((t - 0.50) / 0.22) ** 2)
		- 9 * np.exp(-((t - 0.34) / 0.10) ** 2)
		- 10 * np.exp(-((t - 0.68) / 0.11) ** 2)
		+ smooth_noise(18, 1, (W, 1), rng)[0] * 3.0
		+ smooth_noise(48, 1, (W, 1), rng)[0] * 1.3
		+ smooth_noise(140, 1, (W, 1), rng)[0] * 0.6
	)

	return far, mid


def village_horizon(x):
	u = x / W

	return (
		1786
		- 24 * np.exp(-((u - 0.09) / 0.21) ** 2)
		- 22 * np.exp(-((u - 0.91) / 0.21) ** 2)
		+ 12 * np.exp(-((u - 0.48) / 0.23) ** 2)
		- 5 * np.sin(2.4 * pi * u + 0.35)
		+ 3 * np.sin(5.2 * pi * u + 1.1)
	)


def extension_ridge_profiles(source_x, distance_to_seam):
	center_far, center_near = ridge_profiles()
	rng = np.random.default_rng(5772)
	t = np.arange(W, dtype=np.float32) / W
	ext_far = (
		1666
		- 26 * np.exp(-((t - 0.20) / 0.16) ** 2)
		- 18 * np.exp(-((t - 0.45) / 0.14) ** 2)
		- 24 * np.exp(-((t - 0.72) / 0.15) ** 2)
		- 22 * np.exp(-((t - 0.90) / 0.14) ** 2)
		+ smooth_noise(14, 1, (W, 1), rng)[0] * 3.2
		+ smooth_noise(36, 1, (W, 1), rng)[0] * 1.2
	)
	ext_near = (
		1722
		- 20 * np.exp(-((t - 0.16) / 0.15) ** 2)
		- 15 * np.exp(-((t - 0.38) / 0.13) ** 2)
		- 18 * np.exp(-((t - 0.66) / 0.14) ** 2)
		- 17 * np.exp(-((t - 0.85) / 0.14) ** 2)
		+ smooth_noise(18, 1, (W, 1), rng)[0] * 2.8
		+ smooth_noise(48, 1, (W, 1), rng)[0] * 1.1
	)
	s = np.clip((distance_to_seam - 30.0) / 150.0, 0.0, 1.0).astype(np.float32)
	blend = s * s * (3.0 - 2.0 * s)

	return (
		center_far[source_x] * (1.0 - blend) + ext_far * blend,
		center_near[source_x] * (1.0 - blend) + ext_near * blend,
	)


def paint_ridges(canvas, season, profiles=None, seed_offset=0):
	band_height = 240
	y = np.arange(ART_TOP, ART_TOP + band_height, dtype=np.float32)[:, None]
	far_profile, near_profile = profiles if profiles is not None else ridge_profiles()
	far_noise = np.random.default_rng(711 + seed_offset)
	near_noise = np.random.default_rng(712 + seed_offset)
	far_relief = (
		smooth_noise(10, 4, (W, band_height), far_noise) * 1.0
		+ smooth_noise(26, 8, (W, band_height), far_noise) * 0.45
	)
	near_relief = (
		smooth_noise(12, 5, (W, band_height), near_noise) * 1.0
		+ smooth_noise(30, 10, (W, band_height), near_noise) * 0.50
		+ smooth_noise(75, 20, (W, band_height), near_noise) * 0.22
	)
	near_woods = (
		smooth_noise(64, 18, (W, band_height), near_noise) * 0.65
		+ smooth_noise(160, 40, (W, band_height), near_noise) * 0.35
	)
	layers = (
		(far_profile, far_relief, far_relief * 0.2, FAR_RIDGE_PALETTES[season], 145, 3.4, 58.0, 0.45),
		(near_profile, near_relief, near_woods, MID_RIDGE_PALETTES[season], 208, 2.3, 46.0, 0.90),
	)
	for ridge_1d, relief_slice, woods_slice, (lit_color, shadow_color, mist_color), max_alpha, feather, mist_depth, tex in layers:
		ridge = ridge_1d[None, :]
		depth = np.maximum(y - ridge, 0.0)
		skyline_slope = np.gradient(ridge_1d)[None, :]
		spur_dx = np.gradient(relief_slice, axis=1)
		spur_dy = np.gradient(relief_slice, axis=0)
		sun = np.tanh((skyline_slope * 0.72 + (spur_dx * 0.9 - spur_dy * 0.6) * 1.1) * 0.48 + 0.12)
		shade = np.clip(0.50 + 0.30 * sun + 0.12 * relief_slice * tex, 0.0, 1.0)
		mottle = np.clip(woods_slice, -1.1, 1.1) * (0.075 * tex)
		shade = np.clip(shade + mottle * np.exp(-depth / 30.0), 0.0, 1.0)
		rgb = np.asarray(shadow_color, dtype=np.float32) + shade[..., None] * (
			np.asarray(lit_color, dtype=np.float32) - np.asarray(shadow_color, dtype=np.float32)
		)
		mist = np.clip(1.0 - np.exp(-depth / mist_depth), 0.0, 0.76)
		rgb = rgb * (1.0 - mist[..., None]) + np.asarray(mist_color, dtype=np.float32) * mist[..., None]
		arr = np.zeros((band_height, W, 4), dtype=np.uint8)
		arr[:, :, :3] = np.uint8(np.clip(rgb, 0, 255))
		arr[:, :, 3] = np.uint8(np.clip((y - ridge + 0.5) / feather, 0.0, 1.0) * max_alpha)
		canvas.alpha_composite(Image.fromarray(arr), (0, 0))


def blade_color(season, ground, straw, depth, rng):
	if season == 'winter':
		return tuple(int(v) for v in (0.50 * ground + 0.50 * np.array(straw)))

	light = rng.triangular(-26, 36, 4) * (0.20 + 0.80 * depth ** 0.42)

	return tuple(int(v) for v in np.clip(ground + light * np.array([1.12, 1.0, 0.68]), 0, 255))


def paint_meadow_blade(draw, rgb, season, straw, rng, horizons):
	x0 = rng.randrange(W)
	z = rng.random() ** 1.18
	y0 = (float(horizons[x0]) - MEADOW_TOP) * (1.0 - z) + MEADOW_HEIGHT * z
	if y0 < 0 or y0 >= MEADOW_HEIGHT:
		return

	row = min(MEADOW_HEIGHT - 1, int(y0))
	length = 0.7 + z ** 1.38 * rng.uniform(4.5, 25.0)
	bend = length * (0.22 * sin(x0 * 0.005 + z * 3.4) + rng.uniform(-0.34, 0.28))
	ground = rgb[row, x0]
	color = blade_color(season, ground, straw, z, rng)
	draw.line(
		[(x0, y0), (x0 + bend * 0.36, y0 - length * 0.57), (x0 + bend, y0 - length)],
		fill=color,
		width=1 + int(z * rng.random() > 0.72),
	)
	if season != 'winter' and z > 0.26 and rng.random() < 0.022:
		tip = tuple(int(v) for v in (0.48 * ground + 0.52 * np.array(straw)))
		draw.line((x0 + bend, y0 - length, x0 + bend + 1, y0 - length - z * 3.8), fill=tip, width=1)


def paint_meadow_blades(land, rgb, season, rng, horizons):
	straw = MEADOW_PALETTES[season][2]
	draw = ImageDraw.Draw(land)
	count = 96000 if season != 'winter' else 4800
	for _ in range(count):
		paint_meadow_blade(draw, rgb, season, straw, rng, horizons)


def door_approach(spec):
	geom = build_cottage_geometry(spec)
	u = spec['door_u']
	x, y = quad_lerp(geom['s_tl'], geom['s_tr'], geom['s_br'], geom['s_bl'], u, 1.0)

	return x, y + ART_TOP


def add_footpath(dist, edge, points, width):
	# Stamp overlapping, foreshortened footprints into the same soil mask as the lane.
	for start, end in zip(points, points[1:]):
		length = hypot(end[0] - start[0], end[1] - start[1])
		for x, y in np.linspace(start, end, round(length) + 1):
			radius = width * (0.72 + (y - 1820) * 0.005)
			col, row = round(x), round(y) - MEADOW_TOP
			patch = np.s_[row - 9:row + 10, col - 20:col + 21]
			dy, dx = np.ogrid[patch]
			distance = np.hypot(dx - x, (dy + MEADOW_TOP - y) * 2) + edge[patch] * 0.24
			np.minimum(dist[patch], distance / radius, out=dist[patch])


def add_village_square(dist, edge):
	# Pull the near-left corner back from the end of the fence.
	patch = np.s_[80:210, 528:877]
	y, x = np.ogrid[patch]
	y = y + MEADOW_TOP - 1886
	dx = (x - 698) / 125
	inset = 14 * np.clip(-dx * 1.5, 0, 1) * np.clip(y / 20, 0, 1)
	dy = (y + dx * 3 + inset) / 37
	square = (abs(dx) ** 2.45 + abs(dy) ** 2.45) ** (1 / 2.45) + edge[patch] * 0.008 + 0.038 * np.sin(dx * 5.5 + dy * 1.4)
	np.minimum(dist[patch], square, out=dist[patch])

	(_, middle, back_right), (front_left, _) = cottage_specs()
	add_footpath(dist, edge, [(219, 1809), (283, 1824), (395, 1834), (481, 1855), (536, 1882), (611, 1880)], 10)
	add_footpath(dist, edge, [door_approach(front_left), (423, 1904), (468, 1899), (520, 1882), (541, 1882)], 8)
	add_footpath(dist, edge, [door_approach(middle), (687, 1862)], 10)
	add_footpath(dist, edge, [(791, 1884), (869, 1881), (980, 1832), (1040, 1863), (1108, 1850), (1160, 1839), (1198, 1836), door_approach(back_right)], 10)
	add_footpath(dist, edge, [(869, 1881), (971, 1865)], 7)


def paint_village_lane(land, season):
	rng = np.random.default_rng(5779)
	y, x = np.ogrid[MEADOW_TOP:H, :W]
	z = np.clip((y - 1795) / (H - 1795), 0.0, 1.0)
	# Slip left of the middle cottage, keeping the animals' greeting on the broad lower bend.
	center = 665 + 190 * ((y - 2025) / 535) ** 2 - 121 * np.exp(-((y - 1822) / 68) ** 2)
	width = 5 + 135 * z
	edge = (
		smooth_noise(28, 64, land.size, rng) * 4.5
		+ smooth_noise(200, 340, land.size, rng) * 3.5
		+ smooth_noise(720, 260, land.size, rng) * 2.5
	)
	dist = (np.abs(x - center) + edge * (0.20 + z ** 0.6)) / width
	add_village_square(dist, edge)
	rut = 1.0 - 0.28 * np.exp(-((np.abs(x - center) / np.maximum(width * 0.24, 1.0)) ** 2)) * np.clip((z - 0.18) / 0.5, 0.0, 1.0)
	mask = np.clip((1.03 - dist) * 4.6, 0.0, 1.0) * np.clip((y - village_horizon(x)) / 7, 0.0, 1.0) * rut
	grain = (
		smooth_noise(18, 48, land.size, rng) * 6.0
		+ smooth_noise(170, 330, land.size, rng) * 6.0
		+ smooth_noise(760, 680, land.size, rng) * 9.0
	)
	soil = SOIL_PALETTES[season]
	light = (grain - 13.0 * np.clip(dist, 0.0, 1.0) ** 3) * (0.25 + z ** 0.55) + 12.0 * (1.0 - z)
	color = np.asarray(soil, dtype=np.float32) + light[..., None]
	if season == 'winter':
		mask *= np.clip(0.45 + grain / 38.0, 0.0, 1.0)

	return Image.composite(
		Image.fromarray(np.uint8(np.clip(color, 0, 255))).convert('RGBA'),
		land,
		Image.fromarray(np.uint8(mask * 238)),
	)


def paint_meadow_base(season, include_lane=True):
	rng = np.random.default_rng(5773)
	r = Random(5774)  # nosec B311 - reproducible grass placement, not security-sensitive randomness.
	distance, front, _ = MEADOW_PALETTES[season]
	y, x = np.ogrid[MEADOW_TOP:H, :W]
	horizons = village_horizon(x)
	depth = np.clip((y - horizons) / MEADOW_HEIGHT, 0.0, 1.0)
	ambient = field_noise(rng, 9, 14, MEADOW_HEIGHT) * 17.0 + field_noise(rng, 34, 96, MEADOW_HEIGHT) * 8.0
	hill_roll = 10.0 * np.sin(x * 0.0042 + y * 0.011) * (1.0 - 0.65 * depth)
	shade = ambient * (0.16 + depth ** 0.35) + hill_roll
	blend = depth ** 0.62
	rgb = np.asarray(distance, dtype=np.float32) + blend[..., None] * (np.asarray(front, dtype=np.float32) - distance) + shade[..., None]
	if season == 'winter':
		snow_shadow = np.clip(-hill_roll / 16.0, 0.0, 1.0)
		rgb[:, :, 0] -= snow_shadow * 14.0
		rgb[:, :, 1] -= snow_shadow * 7.0
		rgb[:, :, 2] += snow_shadow * 5.0

	land = Image.fromarray(np.uint8(np.clip(rgb, 0, 255))).convert('RGBA')
	paint_meadow_blades(land, rgb, season, r, horizons[0])
	alpha = np.uint8(255 * np.clip(y - horizons + 0.5, 0.0, 1.0))
	land.putalpha(Image.fromarray(alpha))
	if include_lane:
		land = paint_village_lane(land, season)

	return land


def paint_ground_shadow(ctx, cx, base_y, rx, ry, haze=0.0, strength=1.0):
	s = ctx.scale
	base = (34, 48, 36) if ctx.season != 'winter' else (118, 134, 156)
	col = blend_color(base, mist_color(ctx.season), haze)
	alpha = int(clamp(92 * strength * (1.0 - haze * 0.5), 10, 140))
	ctx.shadow_draw.ellipse(((cx - rx) * s, (base_y - ry) * s, (cx + rx) * s, (base_y + ry) * s), fill=(*col, alpha))


def paint_spruce_tier(ctx, origin, size, frac, colors):
	cx_t, ty = origin
	height, half_w, bough_h = size
	dark, mid, lit, snow_sh, snow_hi = colors
	s = ctx.scale
	rng = ctx.rng
	for _ in range(14 + int(frac * 18)):
		u = rng.uniform(-1.0, 1.0)
		droop = (u * u) * bough_h * 0.55
		px = (cx_t + u * half_w) * s
		py = (ty + droop + rng.uniform(-0.18, 0.35) * bough_h) * s
		rx = height * rng.uniform(0.032, 0.068) * (0.55 + 0.45 * frac) * s
		ry = rx * rng.uniform(0.55, 0.90)
		l_val = clamp(0.42 - 0.38 * u - 0.18 * frac + rng.uniform(-0.18, 0.20))
		col = blend_color(dark, lit, l_val) if l_val > 0.48 else blend_color(dark, mid, l_val * 2.0)
		ctx.draw.ellipse((px - rx, py - ry, px + rx, py + ry), fill=(*col, 255))

	if ctx.season != 'winter':
		return

	for _ in range(6 + int(frac * 9)):
		u = rng.uniform(-0.88, 0.82)
		droop = (u * u) * bough_h * 0.46
		px = (cx_t + u * half_w * 0.86) * s
		py = (ty + droop - bough_h * 0.08 + rng.uniform(-0.08, 0.10) * bough_h) * s
		rx = height * rng.uniform(0.038, 0.072) * (0.52 + 0.48 * frac) * s
		ry = rx * 0.46
		scol = blend_color(snow_sh, snow_hi, clamp(0.62 - 0.35 * u + rng.uniform(-0.1, 0.1)))
		ctx.draw.ellipse((px - rx, py - ry, px + rx, py + ry), fill=(*scol, 255))


def paint_spruce(ctx, cx, base_y, height, haze=0.0):
	s = ctx.scale
	paint_ground_shadow(ctx, cx + height * 0.04, base_y + 1.5, height * 0.28, height * 0.07, haze, 0.85)
	mist_col = mist_color(ctx.season)
	bark = blend_color((62, 46, 36), mist_col, haze)
	tw = max(1.5, height * 0.042) * s
	lean = ctx.rng.uniform(-0.04, 0.04) * height
	ctx.draw.polygon(
		[
			((cx - tw / s) * s, base_y * s),
			((cx + tw / s) * s, base_y * s),
			((cx + lean * 0.4 + tw * 0.45 / s) * s, (base_y - height * 0.35) * s),
			((cx + lean * 0.4 - tw * 0.45 / s) * s, (base_y - height * 0.35) * s),
		],
		fill=(*bark, 255),
	)

	raw_dark, raw_mid, raw_lit = SPRUCE_PALETTES[ctx.season]
	colors = (
		blend_color(raw_dark, mist_col, haze),
		blend_color(raw_mid, mist_col, haze),
		blend_color(raw_lit, mist_col, haze),
		blend_color((196, 212, 228), mist_col, haze * 0.6),
		blend_color((244, 249, 255), mist_col, haze * 0.4),
	)

	tiers = 8
	for t in range(tiers - 1, -1, -1):
		frac = t / (tiers - 1)
		ty = base_y - height * (0.94 - 0.78 * frac)
		cx_t = cx + lean * (1.0 - frac)
		half_w = height * (0.06 + 0.25 * (frac ** 0.85)) * ctx.rng.uniform(0.88, 1.12)
		bough_h = height * (0.14 + 0.05 * frac)
		paint_spruce_tier(ctx, (cx_t, ty), (height, half_w, bough_h), frac, colors)

	tip_x = (cx + lean) * s
	tip_y = (base_y - height) * s
	ctx.draw.polygon(
		[(tip_x, tip_y), (tip_x - height * 0.045 * s, tip_y + height * 0.12 * s), (tip_x + height * 0.045 * s, tip_y + height * 0.12 * s)],
		fill=(*colors[1], 255),
	)
	if ctx.season == 'winter':
		ctx.draw.polygon(
			[(tip_x, tip_y), (tip_x - height * 0.032 * s, tip_y + height * 0.07 * s), (tip_x + height * 0.025 * s, tip_y + height * 0.07 * s)],
			fill=(*colors[4], 255),
		)


def paint_branch_snow(ctx, pts, width, snow_col):
	s = ctx.scale
	x0, y0, xm, ym, x1, y1 = pts
	ctx.draw.line(
		[(x0 * s, (y0 - width * 0.55) * s), (xm * s, (ym - width * 0.55) * s), (x1 * s, (y1 - width * 0.45) * s)],
		fill=(*snow_col, 255),
		width=max(1, int(round(width * 0.45 * s))),
	)


def paint_branch(ctx, style, origin, angle_deg, length, width, depth):
	x0, y0 = origin
	s = ctx.scale
	rng = ctx.rng
	ang = radians(angle_deg)
	xm = x0 + cos(ang) * length * 0.52 + rng.uniform(-0.08, 0.08) * length
	ym = y0 - sin(ang) * length * 0.52
	x1 = x0 + cos(ang) * length + rng.uniform(-0.06, 0.06) * length
	y1 = y0 - sin(ang) * length
	w_px = max(1, int(round(width * s)))
	ctx.draw.line([(x0 * s, y0 * s), (xm * s, ym * s), (x1 * s, y1 * s)], fill=(*style.bark, 255), width=w_px)
	if width > 1.4:
		ctx.draw.line([((x0 - 0.5) * s, y0 * s), ((xm - 0.5) * s, ym * s)], fill=(*style.bark_lit, 255), width=max(1, w_px // 2))

	if ctx.season == 'winter' and abs(cos(ang)) > 0.25 and width >= 0.9:
		paint_branch_snow(ctx, (x0, y0, xm, ym, x1, y1), width, style.snow_col)

	if depth <= 0:
		style.tips.append((x1, y1))

		return

	directions = (-1, 1) if depth > 1 else (-1, 1, 0)[:rng.choice((2, 3))]
	for sign in directions:
		spread = sign * rng.uniform(18, 36) + rng.uniform(-10, 10)
		child_ang = clamp(angle_deg + spread, 18, 162)
		paint_branch(ctx, style, (x1, y1), child_ang, length * rng.uniform(0.62, 0.80), width * 0.64, depth - 1)


def deciduous_palette(season, blossom, rng):
	if season == 'spring':
		return ((144, 80, 98), (250, 228, 232)) if blossom else ((48, 88, 44), (156, 194, 92))

	if season == 'summer':
		return (30, 68, 38), (124, 162, 68)

	tone = rng.random()
	if tone < 0.36:
		return (110, 44, 30), (228, 130, 52)

	if tone < 0.72:
		return (126, 70, 32), (238, 188, 72)

	return (94, 34, 34), (208, 86, 56)


def paint_deciduous_crown(ctx, cx, base_y, height, tips, palette):
	dark, lit = palette
	s = ctx.scale
	rng = ctx.rng
	crown_center_y = base_y - height * 0.65
	dabs = []
	for (tx, ty) in tips:
		for _ in range(9):
			px = tx + rng.gauss(0, height * 0.085)
			py = ty + rng.gauss(0, height * 0.070)
			r = height * rng.uniform(0.036, 0.082)
			light = clamp(0.46 - (px - cx) / (height * 0.55) * 0.35 - (py - crown_center_y) / (height * 0.45) * 0.40 + rng.uniform(-0.18, 0.18))
			dabs.append((light, px, py, r))

	dabs.sort(key=lambda item: item[0])
	for light, px, py, r in dabs:
		col = blend_color(dark, lit, light)
		ctx.draw.ellipse(((px - r) * s, (py - r * 0.84) * s, (px + r) * s, (py + r * 0.84) * s), fill=(*col, 255))


def paint_deciduous_tree(ctx, cx, base_y, height, haze=0.0, blossom=False):
	s = ctx.scale
	paint_ground_shadow(ctx, cx + height * 0.05, base_y + 1.5, height * 0.30, height * 0.07, haze, 0.75)
	mist_col = mist_color(ctx.season)
	style = BranchStyle(
		bark=blend_color((66, 50, 38), mist_col, haze),
		bark_lit=blend_color((104, 82, 64), mist_col, haze),
		snow_col=blend_color((238, 246, 254), mist_col, haze * 0.5),
		tips=[],
	)

	trunk_top_x = cx + ctx.rng.uniform(-0.05, 0.05) * height
	trunk_top_y = base_y - height * 0.36
	tw_b = height * 0.048
	tw_t = height * 0.028
	ctx.draw.polygon(
		[
			((cx - tw_b) * s, base_y * s),
			((cx + tw_b) * s, base_y * s),
			((trunk_top_x + tw_t) * s, trunk_top_y * s),
			((trunk_top_x - tw_t) * s, trunk_top_y * s),
		],
		fill=(*style.bark, 255),
	)
	for base_ang in (62 + ctx.rng.uniform(-8, 8), 94 + ctx.rng.uniform(-8, 8), 124 + ctx.rng.uniform(-8, 8)):
		paint_branch(ctx, style, (trunk_top_x, trunk_top_y + 1.5), base_ang, height * ctx.rng.uniform(0.22, 0.28), height * 0.024, 3)

	if ctx.season == 'winter':
		return

	raw_dark, raw_lit = deciduous_palette(ctx.season, blossom, ctx.rng)
	palette = (blend_color(raw_dark, mist_col, haze), blend_color(raw_lit, mist_col, haze))
	paint_deciduous_crown(ctx, cx, base_y, height, style.tips, palette)


def paint_winter_bush(ctx, cx, base_y, rx, ry, haze):
	s = ctx.scale
	rng = ctx.rng
	mist_col = mist_color(ctx.season)
	twig = blend_color((78, 66, 56), mist_col, haze)
	for _ in range(9):
		ang = radians(rng.uniform(35, 145))
		ln = ry * rng.uniform(0.9, 1.55)
		x0 = cx + rng.uniform(-rx * 0.55, rx * 0.55)
		y0 = base_y - ry * 0.15
		ctx.draw.line([(x0 * s, y0 * s), ((x0 + cos(ang) * ln) * s, (y0 - sin(ang) * ln) * s)], fill=(*twig, 255), width=max(1, int(1.1 * s)))

	s_dark = blend_color((178, 194, 212), mist_col, haze)
	s_lit = blend_color((238, 246, 254), mist_col, haze)
	for _ in range(24):
		u = rng.gauss(0, 0.46)
		v = rng.gauss(-0.15, 0.30)
		px = (cx + u * rx) * s
		py = (base_y + v * ry) * s
		r = min(rx, ry) * rng.uniform(0.32, 0.62) * s
		col = blend_color(s_dark, s_lit, clamp(0.55 - 0.25 * u - 0.45 * v))
		ctx.draw.ellipse((px - r, py - r * 0.65, px + r, py + r * 0.65), fill=(*col, 255))


def paint_bush(ctx, cx, base_y, rx, ry, haze=0.0):
	s = ctx.scale
	rng = ctx.rng
	paint_ground_shadow(ctx, cx + 2, base_y + 1.5, rx * 1.05, ry * 0.38, haze, 0.7)
	if ctx.season == 'winter':
		paint_winter_bush(ctx, cx, base_y, rx, ry, haze)

		return

	mist_col = mist_color(ctx.season)
	raw_dark, raw_lit = BUSH_PALETTES[ctx.season]
	dark = blend_color(raw_dark, mist_col, haze)
	lit = blend_color(raw_lit, mist_col, haze)
	dabs = []
	for _ in range(38):
		u = rng.gauss(0, 0.50)
		v = rng.gauss(-0.22, 0.38)
		px = cx + u * rx
		py = base_y + v * ry
		r = min(rx, ry) * rng.uniform(0.30, 0.62)
		light = clamp(0.45 - 0.26 * u - 0.46 * v + rng.uniform(-0.16, 0.16))
		dabs.append((light, px, py, r))

	dabs.sort(key=lambda item: item[0])
	for light, px, py, r in dabs:
		col = blend_color(dark, lit, light)
		ctx.draw.ellipse(((px - r) * s, (py - r * 0.80) * s, (px + r) * s, (py + r * 0.80) * s), fill=(*col, 255))


def paint_base_grass_tufts(ctx, start, end, haze=0.0):
	x0, y0 = start
	x1, y1 = end
	s = ctx.scale
	rng = ctx.rng
	mist_col = mist_color(ctx.season)
	raw_c0, raw_c1 = GRASS_TUFT_PALETTES[ctx.season]
	c0 = blend_color(raw_c0, mist_col, haze)
	c1 = blend_color(raw_c1, mist_col, haze)
	steps = max(12, int(hypot(x1 - x0, y1 - y0) * 0.55))
	for i in range(steps):
		t = (i + rng.uniform(-0.3, 0.3)) / max(1, steps - 1)
		px = x0 + (x1 - x0) * t
		py = y0 + (y1 - y0) * t + rng.uniform(0.0, 2.5)
		if ctx.season == 'winter':
			rx = rng.uniform(2.5, 5.5) * s
			ry = rng.uniform(1.4, 2.8) * s
			col = blend_color(c0, c1, rng.random())
			ctx.draw.ellipse((px * s - rx, py * s - ry, px * s + rx, py * s + ry), fill=(*col, 255))
		else:
			ln = rng.uniform(3.5, 8.5)
			bend = rng.uniform(-2.5, 2.5)
			col = blend_color(c0, c1, rng.random())
			ctx.draw.line([(px * s, (py + 1.0) * s), ((px + bend) * s, (py - ln) * s)], fill=(*col, 255), width=max(1, int(1.2 * s)))


def quad_lerp(tl, tr, br, bl, u, v):
	top_x = tl[0] + (tr[0] - tl[0]) * u
	top_y = tl[1] + (tr[1] - tl[1]) * u
	bot_x = bl[0] + (br[0] - bl[0]) * u
	bot_y = bl[1] + (br[1] - bl[1]) * u

	return (top_x + (bot_x - top_x) * v, top_y + (bot_y - top_y) * v)


def scaled_point(pt, scale):
	return (pt[0] * scale, pt[1] * scale)


def scaled_points(points, scale):
	return [(pt[0] * scale, pt[1] * scale) for pt in points]


def quad_rect(quad, u0, u1, v0, v1):
	tl, tr, br, bl = quad

	return (
		quad_lerp(tl, tr, br, bl, u0, v0),
		quad_lerp(tl, tr, br, bl, u1, v0),
		quad_lerp(tl, tr, br, bl, u1, v1),
		quad_lerp(tl, tr, br, bl, u0, v1),
	)


def cottage_color(rgb, season, haze, extra_haze=0.0):
	return blend_color(rgb, mist_color(season), clamp(haze + extra_haze))


def build_cottage_geometry(spec):
	cx, base_y = spec['x'], spec['y']
	sc = spec['scale']
	f = float(spec['facing'])
	gable_w = spec.get('gable_w', 76.0) * sc
	side_w = spec.get('side_w', 98.0) * sc
	wall_h = spec.get('wall_h', 56.0) * sc
	roof_h = spec.get('roof_h', 48.0) * sc
	persp_rise = 10.5 * sc

	corner_x = cx - f * (side_w * 0.18)
	g_far_x = corner_x - f * gable_w
	s_far_x = corner_x + f * side_w
	y_g_far = base_y - persp_rise * 0.85
	y_s_far = base_y - persp_rise * 1.15
	apex_x = (g_far_x + corner_x) * 0.5 - f * 1.8 * sc
	apex_y = min(y_g_far, base_y) - wall_h - roof_h
	overhang_x = 9.5 * sc
	overhang_y = 7.5 * sc

	return {
		'cx': cx,
		'base_y': base_y,
		'sc': sc,
		'f': f,
		'gable_w': gable_w,
		'roof_h': roof_h,
		'g_bl': (g_far_x, y_g_far),
		'g_br': (corner_x, base_y),
		'g_tr': (corner_x, base_y - wall_h),
		'g_tl': (g_far_x, y_g_far - wall_h),
		's_bl': (corner_x, base_y),
		's_br': (s_far_x, y_s_far),
		's_tr': (s_far_x, y_s_far - wall_h),
		's_tl': (corner_x, base_y - wall_h),
		'apex': (apex_x, apex_y),
		'ridge_front': (apex_x, apex_y),
		'ridge_back': (apex_x + f * (side_w + overhang_x * 0.35), apex_y - persp_rise * 1.05),
		'eave_front': (corner_x - f * overhang_x * 0.28, base_y - wall_h + overhang_y),
		'eave_back': (s_far_x + f * overhang_x * 0.62, y_s_far - wall_h + overhang_y * 0.85),
		'eave_gable_far': (g_far_x - f * overhang_x * 0.72, y_g_far - wall_h + overhang_y * 0.85),
		'shadow_cx': (g_far_x + s_far_x) * 0.5 + 4.0 * sc,
		'shadow_rx': abs(s_far_x - g_far_x) * 0.56,
	}


def paint_wall_face(ctx, quad, base_rgb, timber_col, sc, is_timber):
	tl, tr, br, bl = quad
	s = ctx.scale
	if is_timber:
		for i in range(1, 7):
			v = i / 7.0
			a_pt = quad_lerp(tl, tr, br, bl, 0.0, v)
			b_pt = quad_lerp(tl, tr, br, bl, 1.0, v)
			line_c = blend_color(base_rgb, timber_col, 0.36)
			hi_c = blend_color(base_rgb, (242, 224, 194), 0.14)
			ctx.draw.line([scaled_point(a_pt, s), scaled_point(b_pt, s)], fill=(*line_c, 255), width=max(1, int(1.3 * sc * s)))
			ctx.draw.line(
				[scaled_point((a_pt[0], a_pt[1] + 1.1 * sc), s), scaled_point((b_pt[0], b_pt[1] + 1.1 * sc), s)],
				fill=(*hi_c, 255),
				width=max(1, int(0.9 * sc * s)),
			)

		return

	for _ in range(30):
		u = ctx.rng.uniform(0.06, 0.94)
		v = ctx.rng.uniform(0.08, 0.84)
		pt = quad_lerp(tl, tr, br, bl, u, v)
		delta = ctx.rng.uniform(-0.075, 0.065)
		target = (255, 248, 232) if delta > 0 else (98, 86, 72)
		c = blend_color(base_rgb, target, abs(delta))
		rad = ctx.rng.uniform(2.5, 6.0) * sc * s
		ctx.draw.ellipse((pt[0] * s - rad, pt[1] * s - rad * 0.7, pt[0] * s + rad, pt[1] * s + rad * 0.7), fill=(*c, 255))


def paint_cottage_plinth(ctx, quad, stone_col, stone_dark, shade_mult):
	s = ctx.scale
	tl, tr, br, bl = quad
	plinth_col = blend_color(stone_col, stone_dark, shade_mult)
	p0 = quad_lerp(tl, tr, br, bl, 0.0, 0.82)
	p1 = quad_lerp(tl, tr, br, bl, 1.0, 0.82)
	ctx.draw.polygon(scaled_points((p0, p1, br, bl), s), fill=(*plinth_col, 255))
	for k in range(4):
		u0, u1 = k / 4.0 + 0.03, (k + 1) / 4.0 - 0.03
		sc_b = blend_color(plinth_col, (220, 214, 206) if k % 2 == 0 else (64, 60, 56), 0.14)
		ctx.draw.polygon(scaled_points(quad_rect(quad, u0, u1, 0.84, 0.96), s), fill=(*sc_b, 255))


def paint_cottage_masonry(ctx, geom, spec, colors):
	s = ctx.scale
	sc = geom['sc']
	gable_quad = (geom['g_tl'], geom['g_tr'], geom['g_br'], geom['g_bl'])
	side_quad = (geom['s_tl'], geom['s_tr'], geom['s_br'], geom['s_bl'])

	ctx.draw.polygon(scaled_points((geom['g_bl'], geom['g_br'], geom['g_tr'], geom['apex'], geom['g_tl']), s), fill=(*colors['gable'], 255))
	ctx.draw.polygon(scaled_points((geom['s_bl'], geom['s_br'], geom['s_tr'], geom['s_tl']), s), fill=(*colors['side'], 255))

	is_timber = spec.get('log_cabin', False)
	paint_wall_face(ctx, gable_quad, colors['gable'], colors['timber'], sc, is_timber)
	paint_wall_face(ctx, side_quad, colors['side'], colors['timber'], sc, is_timber)
	paint_cottage_plinth(ctx, gable_quad, colors['stone'], colors['stone_dark'], 0.0)
	paint_cottage_plinth(ctx, side_quad, colors['stone'], colors['stone_dark'], 0.24)

	timber = colors['timber']
	ctx.draw.line(scaled_points((geom['g_br'], geom['g_tr']), s), fill=(*timber, 255), width=max(1, int(2.6 * sc * s)))
	ctx.draw.line(scaled_points((geom['g_bl'], geom['g_tl']), s), fill=(*timber, 255), width=max(1, int(2.0 * sc * s)))
	ctx.draw.line(scaled_points((geom['s_br'], geom['s_tr']), s), fill=(*timber, 255), width=max(1, int(2.0 * sc * s)))
	ctx.draw.line(scaled_points((geom['g_tl'], geom['g_tr']), s), fill=(*timber, 255), width=max(1, int(2.2 * sc * s)))

	eave_shadow = blend_color(colors['side'], (34, 30, 36), 0.36)
	ctx.draw.polygon(scaled_points(quad_rect(side_quad, 0.0, 1.0, 0.0, 0.15), s), fill=(*eave_shadow, 255))

	if 'door_u' not in spec:
		return

	door_u = spec['door_u']
	d_pts = quad_rect(side_quad, door_u - 0.08, door_u + 0.08, 0.36, 0.92)
	ctx.draw.polygon(scaled_points(d_pts, s), fill=(*colors['door'], 255))
	ctx.draw.line(scaled_points((d_pts[3], d_pts[0], d_pts[1], d_pts[2]), s), fill=(*timber, 255), width=max(1, int(1.7 * sc * s)))


def paint_cottage_window(ctx, quad, uv, style, meta, windows_out):
	u0, u1, v0, v1 = uv
	glow_weight, lit, shutters = meta
	s = ctx.scale
	sc = style.scale
	w0, w1, w2, w3 = quad_rect(quad, u0, u1, v0, v1)
	if shutters:
		sw = (u1 - u0) * 0.30
		for su0, su1 in ((max(0.04, u0 - sw), u0), (u1, min(0.96, u1 + sw))):
			ctx.draw.polygon(scaled_points(quad_rect(quad, su0, su1, v0, v1), s), fill=(*style.shutter_col, 255))

	ctx.draw.polygon(scaled_points((w0, w1, w2, w3), s), fill=(*style.glass_day, 255))
	ctx.draw.line(scaled_points((w0, w1, w2, w3, w0), s), fill=(*style.frame_col, 255), width=max(1, int(1.8 * sc * s)))
	m_top = ((w0[0] + w1[0]) * 0.5, (w0[1] + w1[1]) * 0.5)
	m_bot = ((w3[0] + w2[0]) * 0.5, (w3[1] + w2[1]) * 0.5)
	m_l = ((w0[0] + w3[0]) * 0.5, (w0[1] + w3[1]) * 0.5)
	m_r = ((w1[0] + w2[0]) * 0.5, (w1[1] + w2[1]) * 0.5)
	mullion_w = max(1, int(1.2 * sc * s))
	ctx.draw.line(scaled_points((m_top, m_bot), s), fill=(*style.frame_col, 255), width=mullion_w)
	ctx.draw.line(scaled_points((m_l, m_r), s), fill=(*style.frame_col, 255), width=mullion_w)
	if ctx.season == 'winter':
		ctx.draw.line(scaled_points((w3, w2), s), fill=(242, 248, 254, 255), width=max(2, int(2.6 * sc * s)))

	windows_out.append({
		'quad': [w0, w1, w2, w3],
		'cx': (w0[0] + w1[0] + w2[0] + w3[0]) * 0.25,
		'cy': (w0[1] + w1[1] + w2[1] + w3[1]) * 0.25,
		'radius': hypot(w2[0] - w0[0], w2[1] - w0[1]) * 0.5,
		'weight': glow_weight,
		'lit': lit,
	})


def paint_cottage_windows(ctx, geom, spec, style, windows_out):
	gable_quad = (geom['g_tl'], geom['g_tr'], geom['g_br'], geom['g_bl'])
	side_quad = (geom['s_tl'], geom['s_tr'], geom['s_br'], geom['s_bl'])
	lit_flags = spec.get('window_lit', (True, True, True, True))
	if spec.get('two_story', False):
		paint_cottage_window(ctx, gable_quad, (0.20, 0.42, 0.26, 0.58), style, (1.0, lit_flags[0], True), windows_out)
		paint_cottage_window(ctx, gable_quad, (0.58, 0.80, 0.26, 0.58), style, (0.85, lit_flags[1], True), windows_out)
		apex_x, apex_y = geom['apex']
		attic_y0 = apex_y + geom['roof_h'] * 0.44
		attic_y1 = apex_y + geom['roof_h'] * 0.76
		aw = geom['gable_w'] * 0.13
		attic_quad = ((apex_x - aw, attic_y0), (apex_x + aw, attic_y0), (apex_x + aw, attic_y1), (apex_x - aw, attic_y1))
		paint_cottage_window(ctx, attic_quad, (0.0, 1.0, 0.0, 1.0), style, (0.75, lit_flags[2], False), windows_out)
	else:
		paint_cottage_window(ctx, gable_quad, (0.34, 0.66, 0.26, 0.62), style, (1.0, lit_flags[0], not spec.get('log_cabin', False)), windows_out)

	for idx, (u0, u1) in enumerate(spec.get('side_windows', ((0.52, 0.68), (0.76, 0.90)))):
		is_lit = lit_flags[min(len(lit_flags) - 1, idx + 1)]
		paint_cottage_window(ctx, side_quad, (u0, u1, 0.28, 0.60), style, (0.92, is_lit, False), windows_out)


def paint_cottage_chimney(ctx, geom, spec, chimneys_out):
	s = ctx.scale
	sc = geom['sc']
	haze = spec['haze']
	rf, rb = geom['ridge_front'], geom['ridge_back']
	ch_u = spec.get('chimney_u', 0.62)
	ch_x = rf[0] + (rb[0] - rf[0]) * ch_u
	ch_y = rf[1] + (rb[1] - rf[1]) * ch_u
	ch_w = 11.0 * sc
	ch_h = 21.0 * sc
	brick_lit = cottage_color((148, 86, 72), ctx.season, haze)
	brick_shade = cottage_color((102, 58, 48), ctx.season, haze)
	cap_col = cottage_color((92, 86, 82), ctx.season, haze)

	ctx.draw.rectangle(((ch_x - ch_w * 0.5) * s, (ch_y - ch_h) * s, (ch_x + ch_w * 0.15) * s, (ch_y + 10 * sc) * s), fill=(*brick_lit, 255))
	ctx.draw.rectangle(((ch_x + ch_w * 0.15) * s, (ch_y - ch_h) * s, (ch_x + ch_w * 0.55) * s, (ch_y + 10 * sc) * s), fill=(*brick_shade, 255))
	ctx.draw.rectangle(((ch_x - ch_w * 0.62) * s, (ch_y - ch_h - 3.0 * sc) * s, (ch_x + ch_w * 0.65) * s, (ch_y - ch_h) * s), fill=(*cap_col, 255))
	if ctx.season == 'winter':
		ctx.draw.ellipse(((ch_x - ch_w * 0.66) * s, (ch_y - ch_h - 6.5 * sc) * s, (ch_x + ch_w * 0.68) * s, (ch_y - ch_h - 1.0 * sc) * s), fill=(242, 248, 254, 255))

	chimneys_out.append({
		'x': ch_x,
		'y': ch_y - ch_h - 3.0 * sc,
		'scale': sc,
		'weight': spec.get('chimney_smoke_weight', 0.0),
		'phase': spec.get('chimney_smoke_phase', 0.0),
	})


def paint_cottage_roof_tiles(ctx, roof_quad, roof_hi, roof_base, sc):
	s = ctx.scale
	for r_i in range(8):
		v0 = r_i / 8.0
		v1 = (r_i + 1) / 8.0
		course_col = blend_color(roof_hi, roof_base, 0.22 + 0.68 * v0)
		c_pts = quad_rect(roof_quad, 0.0, 1.0, v0, v1)
		ctx.draw.polygon(scaled_points(c_pts, s), fill=(*course_col, 255))
		for ti in range(10):
			u0, u1 = ti / 10.0, (ti + 1) / 10.0
			t_delta = ctx.rng.uniform(-0.10, 0.10)
			t_col = blend_color(course_col, roof_hi if t_delta > 0 else (34, 26, 26), abs(t_delta))
			ctx.draw.polygon(scaled_points(quad_rect(roof_quad, u0, u1, v0 + 0.01, v1 - 0.01), s), fill=(*t_col, 255))

		line_c = blend_color(course_col, (26, 20, 22), 0.26)
		ctx.draw.line(scaled_points((c_pts[3], c_pts[2]), s), fill=(*line_c, 255), width=max(1, int(1.0 * sc * s)))


def paint_cottage_roof_snow(ctx, geom, spec):
	s = ctx.scale
	sc = geom['sc']
	haze = spec['haze']
	rf, rb = geom['ridge_front'], geom['ridge_back']
	ef, eb = geom['eave_front'], geom['eave_back']
	snow_lit = cottage_color((244, 249, 255), ctx.season, haze, -haze * 0.3)
	snow_shade = cottage_color((206, 220, 236), ctx.season, haze, -haze * 0.2)
	snow_col = snow_shade if spec['facing'] > 0 else snow_lit
	eave_pts = [scaled_point(quad_lerp(rf, rb, eb, ef, i / 14.0, 0.96 + 0.055 * sin(i * 1.9 + geom['cx'])), s) for i in range(15)]
	snow_poly = [scaled_point((rf[0], rf[1] - 3.5 * sc), s), scaled_point((rb[0], rb[1] - 3.5 * sc), s)] + list(reversed(eave_pts))
	ctx.draw.polygon(snow_poly, fill=(*snow_col, 255))
	ctx.draw.line(scaled_points(((rf[0], rf[1] - 2.5 * sc), (rb[0], rb[1] - 2.5 * sc)), s), fill=(*snow_lit, 255), width=max(2, int(4.5 * sc * s)))


def paint_cottage_roof(ctx, geom, spec):
	s = ctx.scale
	sc = geom['sc']
	haze = spec['haze']
	rf, rb = geom['ridge_front'], geom['ridge_back']
	ef, eb = geom['eave_front'], geom['eave_back']
	egf = geom['eave_gable_far']
	roof_lit = cottage_color(spec['roof_lit'], ctx.season, haze)
	roof_shade = cottage_color(spec['roof_shade'], ctx.season, haze)
	roof_base = roof_shade if spec['facing'] > 0 else roof_lit
	roof_hi = roof_lit if spec['facing'] > 0 else blend_color(roof_lit, (255, 240, 220), 0.16)

	ctx.draw.polygon(scaled_points((rf, rb, eb, ef), s), fill=(*roof_base, 255))
	paint_cottage_roof_tiles(ctx, (rf, rb, eb, ef), roof_hi, roof_base, sc)
	if ctx.season == 'winter':
		paint_cottage_roof_snow(ctx, geom, spec)

	fascia_col = cottage_color((72, 50, 40), ctx.season, haze)
	ctx.draw.line(scaled_points((egf, rf, ef), s), fill=(*fascia_col, 255), width=max(2, int(4.0 * sc * s)))
	if ctx.season == 'winter':
		ctx.draw.line(
			scaled_points(((egf[0], egf[1] - 2.5 * sc), (rf[0], rf[1] - 3.2 * sc), (ef[0], ef[1] - 2.5 * sc)), s),
			fill=(244, 250, 255, 255),
			width=max(2, int(3.8 * sc * s)),
		)

	ctx.draw.line(scaled_points((rf, rb), s), fill=(*blend_color(fascia_col, roof_hi, 0.25), 255), width=max(1, int(2.6 * sc * s)))


def paint_cottage(ctx, spec, windows_out, chimneys_out):
	geom = build_cottage_geometry(spec)
	sc = geom['sc']
	haze = spec['haze']
	paint_ground_shadow(ctx, geom['shadow_cx'], geom['base_y'] - 2.0 * sc, geom['shadow_rx'], 10.0 * sc, haze, 1.15)

	wall_lit = cottage_color(spec['wall_lit'], ctx.season, haze)
	wall_shade = cottage_color(spec['wall_shade'], ctx.season, haze)
	colors = {
		'gable': wall_lit if spec['facing'] > 0 else wall_shade,
		'side': wall_shade if spec['facing'] > 0 else wall_lit,
		'timber': cottage_color(spec['timber'], ctx.season, haze),
		'stone': cottage_color((124, 118, 110) if ctx.season != 'winter' else (140, 142, 148), ctx.season, haze),
		'stone_dark': cottage_color((88, 84, 78), ctx.season, haze),
		'door': cottage_color(spec.get('door_col', (92, 62, 44)), ctx.season, haze),
	}
	is_timber = spec.get('log_cabin', False)
	window_style = WindowStyle(
		glass_day=cottage_color((42, 54, 68), ctx.season, haze),
		frame_col=cottage_color((198, 178, 148) if is_timber else (228, 220, 206), ctx.season, haze),
		shutter_col=cottage_color(spec.get('shutter_col', (74, 96, 78)), ctx.season, haze),
		scale=sc,
	)

	paint_cottage_masonry(ctx, geom, spec, colors)
	paint_cottage_windows(ctx, geom, spec, window_style, windows_out)
	paint_cottage_chimney(ctx, geom, spec, chimneys_out)
	paint_cottage_roof(ctx, geom, spec)
	paint_base_grass_tufts(ctx, geom['g_bl'], geom['g_br'], haze)
	paint_base_grass_tufts(ctx, geom['s_bl'], geom['s_br'], haze)


def paint_fence(ctx, start, end, posts, height, haze=0.0):
	x0, y0 = start
	x1, y1 = end
	s = ctx.scale
	mist_col = mist_color(ctx.season)
	wood = blend_color((94, 74, 56), mist_col, haze)
	wood_hi = blend_color((136, 112, 88), mist_col, haze)
	for frac in (0.35, 0.72):
		ry0 = y0 - height * frac
		ry1 = y1 - height * frac
		ctx.draw.line([(x0 * s, ry0 * s), (x1 * s, ry1 * s)], fill=(*wood, 255), width=max(1, int(2.4 * s)))
		if ctx.season == 'winter' and frac > 0.5:
			ctx.draw.line([(x0 * s, (ry0 - 1.4) * s), (x1 * s, (ry1 - 1.4) * s)], fill=(238, 246, 254, 255), width=max(1, int(1.8 * s)))

	for i in range(posts):
		t = i / max(1, posts - 1)
		px = x0 + (x1 - x0) * t
		py = y0 + (y1 - y0) * t
		ctx.draw.line([(px * s, py * s), (px * s, (py - height) * s)], fill=(*wood, 255), width=max(2, int(3.0 * s)))
		ctx.draw.line([((px - 0.8) * s, py * s), ((px - 0.8) * s, (py - height) * s)], fill=(*wood_hi, 255), width=max(1, int(1.2 * s)))

	paint_base_grass_tufts(ctx, start, end, haze)


def paint_foliage_group(ctx, items):
	for item in items:
		kind = item[0]
		if kind == 'spruce':
			paint_spruce(ctx, item[1], item[2] - ART_TOP, item[3], item[4])
		elif kind == 'decid':
			paint_deciduous_tree(ctx, item[1], item[2] - ART_TOP, item[3], item[4], item[5])
		else:
			paint_bush(ctx, item[1], item[2] - ART_TOP, item[3], item[4], item[5])


def cottage_specs():
	back_cottages = (
		{
			'x': 195, 'y': 1832 - ART_TOP, 'scale': 0.65, 'facing': -1, 'haze': 0.16,
			'gable_w': 91, 'side_w': 73, 'wall_h': 50, 'roof_h': 44,
			'wall_lit': (228, 214, 190), 'wall_shade': (178, 166, 148),
			'roof_lit': (152, 92, 74), 'roof_shade': (112, 66, 56),
			'timber': (92, 72, 56), 'chimney_u': 0.66,
			'side_windows': ((0.28, 0.55),), 'window_lit': (False, True),
		},
		{
			'x': 694, 'y': 1834 - ART_TOP, 'scale': 0.74, 'facing': -1, 'haze': 0.13,
			'gable_w': 82, 'side_w': 102, 'wall_h': 64, 'roof_h': 52, 'two_story': True,
			'wall_lit': (236, 226, 206), 'wall_shade': (184, 174, 158),
			'roof_lit': (112, 118, 128), 'roof_shade': (76, 82, 94),
			'timber': (84, 64, 50), 'door_u': 0.24, 'chimney_u': 0.36,
			'chimney_smoke_weight': 0.72, 'chimney_smoke_phase': 0.37,
			'side_windows': ((0.52, 0.68), (0.76, 0.90)), 'window_lit': (True, True, False, True),
		},
		{
			'x': 1234, 'y': 1840 - ART_TOP, 'scale': 0.67, 'facing': -1, 'haze': 0.15,
			'gable_w': 74, 'side_w': 94, 'wall_h': 52, 'roof_h': 46, 'log_cabin': True,
			'wall_lit': (178, 138, 98), 'wall_shade': (132, 98, 68),
			'roof_lit': (122, 94, 72), 'roof_shade': (86, 66, 52),
			'timber': (78, 54, 38), 'door_u': 0.28, 'chimney_u': 0.58,
			'side_windows': ((0.56, 0.78),), 'window_lit': (True, True),
		},
	)
	front_cottages = (
		{
			'x': 404, 'y': 1896 - ART_TOP, 'scale': 0.90, 'facing': 1, 'haze': 0.04,
			'gable_w': 82, 'side_w': 112, 'wall_h': 58, 'roof_h': 50,
			'wall_lit': (236, 222, 190), 'wall_shade': (186, 170, 144),
			'roof_lit': (174, 92, 66), 'roof_shade': (124, 64, 48),
			'timber': (86, 62, 46), 'shutter_col': (68, 94, 72),
			'door_u': 0.26, 'chimney_u': 0.64,
			'chimney_smoke_weight': 1.00, 'chimney_smoke_phase': 0.00,
			'side_windows': ((0.52, 0.68), (0.76, 0.90)), 'window_lit': (True, True, True),
		},
		{
			'x': 988, 'y': 1910 - ART_TOP, 'scale': 0.87, 'facing': -1, 'haze': 0.04,
			'gable_w': 80, 'side_w': 106, 'wall_h': 56, 'roof_h': 48, 'log_cabin': True,
			'wall_lit': (190, 146, 102), 'wall_shade': (138, 102, 68),
			'roof_lit': (108, 114, 124), 'roof_shade': (74, 80, 90),
			'timber': (78, 54, 38), 'chimney_u': 0.60,
			'chimney_smoke_weight': 0.88, 'chimney_smoke_phase': 0.64,
			'side_windows': ((0.21, 0.37), (0.65, 0.81)), 'window_lit': (True, False, True),
		},
	)

	return back_cottages, front_cottages


def paint_well(ctx, x, y):
	s = ctx.scale
	draw = ctx.draw
	paint_ground_shadow(ctx, x - 4, y, 22, 6, strength=1.15)

	def point(u, v):
		return ((x + u) * s, (y + v) * s)

	def line(start, end, color, width=1):
		draw.line([point(*start), point(*end)], fill=color, width=round(width * s))

	def oval(top, bottom, radius, color):
		draw.ellipse([point(-radius, top), point(radius, bottom)], fill=color)

	oval(-6, 4, 15, '#645a4c')
	draw.rectangle([point(-15, -11), point(15, -1)], fill='#625948')
	for row in range(2):
		for block in range(-1, 9):
			a = max(0, (block + row * 0.45) * pi / 9)
			b = min(pi, (block + 1 + row * 0.45) * pi / 9)
			if b <= a:
				continue

			top = -11 + 5 * row
			shade = int(14 * sin(block * 4 + row) - 16 * cos(a))
			color = (154 + shade, 145 + shade, 125 + shade)
			corners = [(a, top), (b, top), (b, top + 4.5), (a, top + 4.5)]
			draw.polygon([point(15 * cos(t), v + 5 * sin(t)) for t, v in corners], fill=color)

	oval(-16, -6, 16, '#c8bda5')
	oval(-15, -7, 12, '#423f37')
	oval(-13, -7, 11, '#5f7877')
	for post in (-12, 12):
		line((post, -8), (post, -34), '#513a2b', 3)
		line((post - 1, -9), (post - 1, -34), '#987151')

	line((-16, -26), (17, -26), '#634530', 3)
	line((-15, -27), (17, -27), '#ac8250')
	line((17, -26), (17, -20), '#523c2a', 1.5)
	line((17, -20), (21, -20), '#6d4e36', 1.5)
	line((0, -26), (0, -11), '#554632')
	draw.polygon([point(-21, -30), point(-10, -45), point(17, -45), point(7, -30)], fill='#a8543a')
	draw.polygon([point(7, -30), point(17, -45), point(22, -32)], fill='#713f2a')
	for offset in range(3):
		v = -34 - offset * 4
		line((-17 + offset * 3, v), (9 + offset * 3, v), '#874230')

	line((-10, -45), (17, -45), '#ce8661', 2)
	line((-21, -30), (8, -30), '#5e382b', 2)
	if ctx.season == 'winter':
		draw.polygon([point(-21, -31), point(-10, -47), point(17, -47), point(7, -32)], fill='#e2ecf6')
		line((-10, -47), (17, -47), '#f7fbff', 2)


def paint_village_structures(season):
	s = 2
	shadow_layer = Image.new('RGBA', (W * s, ART_HEIGHT * s), (0, 0, 0, 0))
	overlay = Image.new('RGBA', (W * s, ART_HEIGHT * s), (0, 0, 0, 0))
	ctx = PaintContext(
		draw=ImageDraw.Draw(overlay, 'RGBA'),
		shadow_draw=ImageDraw.Draw(shadow_layer, 'RGBA'),
		season=season,
		rng=Random(57702),  # nosec B311 - reproducible village artwork generation, not security-sensitive randomness.
		scale=s,
	)
	windows = []
	chimneys = []
	back_cottages, front_cottages = cottage_specs()

	paint_foliage_group(ctx, BACK_TREES)
	for spec in back_cottages:
		paint_cottage(ctx, spec, windows, chimneys)

	paint_foliage_group(ctx, MID_FOLIAGE)
	for spec in front_cottages:
		paint_cottage(ctx, spec, windows, chimneys)

	for (x0, y0), (x1, y1), posts, height, haze in FENCE_SEGMENTS:
		paint_fence(ctx, (x0, y0 - ART_TOP), (x1, y1 - ART_TOP), posts, height, haze)

	paint_well(ctx, 739, 1893 - ART_TOP)
	paint_foliage_group(ctx, FRONT_FOLIAGE)
	shadow_soft = shadow_layer.filter(ImageFilter.GaussianBlur(radius=4))
	combined = Image.alpha_composite(shadow_soft, overlay)

	return combined.resize((W, ART_HEIGHT), Image.Resampling.LANCZOS), windows, chimneys


def build_village_scene(season):
	scene = Image.new('RGBA', (W, ART_HEIGHT), (0, 0, 0, 0))
	paint_ridges(scene, season)
	land = paint_meadow_base(season, include_lane=True)
	scene.alpha_composite(land, (0, MEADOW_OFFSET))
	structures, windows, chimneys = paint_village_structures(season)
	scene.alpha_composite(structures, (0, 0))

	return scene, windows, chimneys


def build_extension(season):
	rng = np.random.default_rng(5781)
	r = Random(5782)  # nosec B311 - reproducible grass placement, not security-sensitive randomness.
	half = W // 2
	distance, front, _ = MEADOW_PALETTES[season]
	y, x = np.ogrid[MEADOW_TOP:H, :W]
	source_x = np.where(x < half, half - 1 - x, W - 1 - (x - half))
	horizons = village_horizon(source_x)
	depth = np.clip((y - horizons) / MEADOW_HEIGHT, 0.0, 1.0)
	ambient = field_noise(rng, 9, 14, MEADOW_HEIGHT) * 16.0 + field_noise(rng, 34, 96, MEADOW_HEIGHT) * 8.0
	shade = ambient * (0.15 + depth ** 0.35)
	rgb = np.asarray(distance, dtype=np.float32) + depth[..., None] ** 0.62 * (np.asarray(front, dtype=np.float32) - distance) + shade[..., None]
	land = Image.fromarray(np.uint8(np.clip(rgb, 0, 255))).convert('RGBA')
	paint_meadow_blades(land, rgb, season, r, horizons[0])
	land.putalpha(Image.fromarray(np.uint8(255 * np.clip(y - horizons + 0.5, 0.0, 1.0))))

	columns = np.arange(W)
	distance_to_seam = np.where(columns < half, half - 1 - columns, columns - half)
	scene = Image.new('RGBA', (W, ART_HEIGHT), (0, 0, 0, 0))
	paint_ridges(scene, season, extension_ridge_profiles(source_x[0], distance_to_seam), seed_offset=100)
	scene.alpha_composite(land, (0, MEADOW_OFFSET))

	base_terrain = Image.new('RGBA', (W, ART_HEIGHT), (0, 0, 0, 0))
	paint_ridges(base_terrain, season)
	base_terrain.alpha_composite(paint_meadow_base(season, include_lane=False), (0, MEADOW_OFFSET))
	mirrored = Image.new('RGBA', (W, ART_HEIGHT))
	mirrored.paste(base_terrain.crop((0, 0, half, ART_HEIGHT)).transpose(Image.Transpose.FLIP_LEFT_RIGHT), (0, 0))
	mirrored.paste(base_terrain.crop((half, 0, W, ART_HEIGHT)).transpose(Image.Transpose.FLIP_LEFT_RIGHT), (half, 0))
	feather = np.uint8(255 * np.clip(1.0 - distance_to_seam / 100.0, 0.0, 1.0))
	mask = Image.fromarray(np.broadcast_to(feather, (ART_HEIGHT, W)).copy())

	return Image.composite(mirrored, scene, mask)


def print_anchors(windows, chimneys):
	for w in windows:
		if w['lit']:
			coords = ', '.join(f'{x / W:.5f}f, {y / ART_HEIGHT:.5f}f' for (x, y) in w['quad'])
			print(f'VillageWindow({coords}, {w["cx"] / W:.5f}f, {w["cy"] / ART_HEIGHT:.5f}f, {w["radius"] / W:.5f}f, {w["weight"]:.2f}f)')

	for c in chimneys:
		if c['weight'] > 0.0:
			print(f'VillageChimney({c["x"] / W:.5f}f, {c["y"] / ART_HEIGHT:.5f}f, {c["scale"]:.2f}f, {c["weight"]:.2f}f, {c["phase"]:.2f}f)')


def main():
	windows_snapshot = None
	chimneys_snapshot = None
	for season in SEASONS:
		scene, windows, chimneys = build_village_scene(season)
		if windows_snapshot is None:
			windows_snapshot = windows
			chimneys_snapshot = chimneys

		scene.save(OUT / f'village_scene_{season}.webp', lossless=True)
		build_extension(season).save(OUT / f'village_extension_{season}.webp', lossless=True, exact=True)

	print_anchors(windows_snapshot, chimneys_snapshot)


if __name__ == '__main__':
	main()
