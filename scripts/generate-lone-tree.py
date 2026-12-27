# /// script
# requires-python = ">=3.12"
# dependencies = ["numpy==2.5.3", "pillow==12.3.0"]
# ///
"""Paint an original seasonal meadow. All geometry is in a 1440 x 2560 portrait frame."""
from pathlib import Path
from random import Random
from math import cos, hypot, radians, sin

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

OUT = Path(__file__).resolve().parents[1] / 'app/src/main/res/drawable-nodpi'
W, H = 1440, 2560
ART_TOP = 1600
MEADOW_TOP = 1750
ART_HEIGHT = H - ART_TOP
MEADOW_HEIGHT = H - MEADOW_TOP
MEADOW_OFFSET = MEADOW_TOP - ART_TOP
SEAM_FEATHER = 90
ROOT = (W // 2, 1804)
SEASONS = ('spring', 'summer', 'autumn', 'winter')
# Distance, foreground, dry seed heads.
PALETTES = (
	((159, 171, 106), (63, 94, 45), (206, 204, 132)),
	((183, 172, 109), (108, 111, 49), (215, 195, 119)),
	((176, 151, 101), (122, 89, 53), (209, 176, 122)),
	((211, 216, 214), (193, 206, 218), (146, 127, 104)),
)

# Radius and branch paths relative to the root, positive y upward.
LIMBS = (
	(10, [(0, 0), (-2, 17), (1, 35), (-5, 54), (-5, 66), (4, 84), (9, 109), (5, 133), (9, 159), (0, 182), (-2, 202), (-14, 224)]),
	(6, [(-3, 47), (-19, 67), (-27, 84), (-47, 98), (-59, 117), (-78, 127), (-94, 148), (-112, 155)]),
	(4, [(-27, 84), (-49, 90), (-74, 91), (-94, 104), (-116, 108), (-138, 122)]),
	(3, [(-59, 117), (-61, 143), (-55, 160), (-62, 181), (-76, 196)]),
	(4, [(3, 82), (-12, 106), (-16, 132), (-32, 154), (-37, 177), (-32, 197), (-43, 217)]),
	(5.6, [(-1, 35), (12, 49), (23, 54), (39, 70), (55, 75), (70, 87), (90, 93), (103, 105), (126, 108), (143, 103)]),
	(3.6, [(39, 70), (48, 86), (49, 102), (61, 122), (62, 146), (77, 162), (85, 181)]),
	(4.7, [(7, 100), (24, 115), (27, 131), (43, 153), (45, 170), (60, 193), (57, 205)]),
	(2.6, [(70, 87), (78, 112), (99, 132), (110, 151)]),
	(2.8, [(9, 158), (21, 176), (22, 196), (34, 218), (32, 235)]),
	(2.1, [(-16, 132), (-34, 141), (-52, 170), (-76, 177), (-94, 188)]),
)

CROWN_SCALE = 4


def horizon(x):
	return 1760 + 4 * np.sin(2.8 * x / W + 0.3) - 5 * np.sin(7.6 * x / W + 1.4)


def field_noise(rng, cols, rows, height):
	low = Image.fromarray(rng.integers(0, 256, (rows, cols), dtype=np.uint8))

	return np.asarray(low.resize((W, height), Image.Resampling.BICUBIC), dtype=np.float32) / 255 - 0.5


def smooth_noise(cols, rows, size, rng):
	return np.asarray(Image.fromarray(rng.standard_normal((rows, cols)).astype(np.float32)).resize(size, Image.Resampling.BICUBIC))


def blade_color(index, ground, straw, depth, rng):
	if index == 3:
		return tuple(int(v) for v in (0.52 * ground + 0.48 * np.array(straw)))

	light = rng.triangular(-28, 37, 4) * (0.22 + 0.78 * depth ** 0.42)

	return tuple(int(v) for v in np.clip(ground + light * np.array([1.14, 1.0, 0.66]), 0, 255))


def paint_grass(land, rgb, index, rng, horizons):
	top = MEADOW_TOP
	height = MEADOW_HEIGHT
	straw = PALETTES[index][2]
	d = ImageDraw.Draw(land)
	for _ in range(107000 if index != 3 else 6000):
		x0 = rng.randrange(W)
		z = rng.random() ** 1.22
		y0 = (float(horizons[x0]) - top) * (1 - z) + height * z
		row = min(height - 1, int(y0))
		length = 0.7 + z ** 1.4 * rng.uniform(5, 27)
		bend = length * (0.23 * sin(x0 * 0.005 + z * 3.6) + rng.uniform(-0.34, 0.29))
		ground = rgb[row, x0]
		color = blade_color(index, ground, straw, z, rng)
		d.line([(x0, y0), (x0 + bend * 0.36, y0 - length * 0.57), (x0 + bend, y0 - length)], fill=color, width=1 + int(z * rng.random() > 0.7))
		if index != 3 and z > 0.24 and rng.random() < 0.025:
			tip = tuple(int(v) for v in (0.48 * ground + 0.52 * np.array(straw)))
			d.line((x0 + bend, y0 - length, x0 + bend + 1, y0 - length - z * 4), fill=tip, width=1)


def paint_trail(land, index):
	rng = np.random.default_rng(554)
	y, x = np.ogrid[MEADOW_TOP:H, :W]
	# Keep the bend past the roots and the approach in sync with LoneTreeWildflowerField.
	z = np.clip((y - 1760) / 800, 0, 1)
	center = 956 - 232 * z / (z + 0.08) - 420 * z ** 2
	width = 8 + 166 * z ** 1.1
	edge = smooth_noise(28, 68, land.size, rng) * 5 + smooth_noise(220, 380, land.size, rng) * 4 + smooth_noise(810, 260, land.size, rng) * 3
	d = (np.abs(x - center) + edge * (0.18 + z ** 0.6)) / width
	mask = np.clip((1.04 - d) * 5, 0, 1) * np.clip((y - horizon(x)) / 7, 0, 1)
	grain = smooth_noise(19, 50, land.size, rng) * 6 + smooth_noise(180, 350, land.size, rng) * 6 + smooth_noise(850, 770, land.size, rng) * 10
	soil = ((180, 148, 107), (190, 153, 106), (170, 126, 83), (169, 165, 157))[index]
	light = (grain - 13 * np.clip(d, 0, 1) ** 3) * (0.24 + z ** 0.55) + 13 * (1 - z)
	color = np.asarray(soil) + light[..., None]
	if index == 3:
		mask *= np.clip(0.52 + grain / 40, 0, 1)

	return Image.composite(Image.fromarray(np.uint8(np.clip(color, 0, 255))).convert('RGBA'), land, Image.fromarray(np.uint8(mask * 245)))


def ridge_profiles():
	rng = np.random.default_rng(194)
	t = np.arange(W, dtype=np.float32) / W
	far = 1664 - 25 * np.exp(-((t - 0.13) / 0.16) ** 2) - 31 * np.exp(-((t - 0.87) / 0.15) ** 2) + 16 * np.exp(-((t - 0.50) / 0.23) ** 2) - 8 * np.exp(-((t - 0.34) / 0.09) ** 2) - 9 * np.exp(-((t - 0.69) / 0.10) ** 2) + smooth_noise(14, 1, (W, 1), rng)[0] * 3.8 + smooth_noise(36, 1, (W, 1), rng)[0] * 1.4
	near = 1714 - 19 * np.exp(-((t - 0.21) / 0.15) ** 2) - 16 * np.exp(-((t - 0.63) / 0.12) ** 2) - 13 * np.exp(-((t - 0.92) / 0.12) ** 2) + 12 * np.exp(-((t - 0.43) / 0.14) ** 2) + 7 * np.exp(-((t - 0.78) / 0.10) ** 2) + smooth_noise(18, 1, (W, 1), rng)[0] * 3.2 + smooth_noise(48, 1, (W, 1), rng)[0] * 1.4 + smooth_noise(130, 1, (W, 1), rng)[0] * 0.45

	return far, near


def extension_ridge_profiles(source_x, distance_to_seam):
	center_far, center_near = ridge_profiles()
	rng = np.random.default_rng(294)
	t = np.arange(W, dtype=np.float32) / W
	ext_far = 1664 - 28 * np.exp(-((t - 0.16) / 0.14) ** 2) - 18 * np.exp(-((t - 0.36) / 0.11) ** 2) - 24 * np.exp(-((t - 0.68) / 0.13) ** 2) - 29 * np.exp(-((t - 0.88) / 0.15) ** 2) + 14 * np.exp(-((t - 0.27) / 0.10) ** 2) + 12 * np.exp(-((t - 0.78) / 0.11) ** 2) + smooth_noise(14, 1, (W, 1), rng)[0] * 3.8 + smooth_noise(36, 1, (W, 1), rng)[0] * 1.4
	ext_near = 1714 - 21 * np.exp(-((t - 0.11) / 0.13) ** 2) - 15 * np.exp(-((t - 0.31) / 0.12) ** 2) - 18 * np.exp(-((t - 0.62) / 0.12) ** 2) - 22 * np.exp(-((t - 0.83) / 0.14) ** 2) + 11 * np.exp(-((t - 0.22) / 0.10) ** 2) + 10 * np.exp(-((t - 0.73) / 0.11) ** 2) + smooth_noise(18, 1, (W, 1), rng)[0] * 3.2 + smooth_noise(48, 1, (W, 1), rng)[0] * 1.4 + smooth_noise(130, 1, (W, 1), rng)[0] * 0.45
	# Keep both skylines identical wherever the extension blends with the mirrored meadow.
	s = np.clip((distance_to_seam - SEAM_FEATHER) / 140.0, 0.0, 1.0).astype(np.float32)
	blend = s * s * (3.0 - 2.0 * s)
	far = center_far[source_x] * (1.0 - blend) + ext_far * blend
	near = center_near[source_x] * (1.0 - blend) + ext_near * blend

	return far, near


def paint_ridges(canvas, index, profiles=None, seed_offset=0):
	band_height = 180
	y = np.arange(ART_TOP, 1780, dtype=np.float32)[:, None]
	far_profile, near_profile = profiles if profiles is not None else ridge_profiles()
	far_noise = np.random.default_rng(701 + seed_offset)
	near_noise = np.random.default_rng(702 + seed_offset)
	far_relief = smooth_noise(10, 4, (W, band_height), far_noise) * 1.0 + smooth_noise(26, 8, (W, band_height), far_noise) * 0.45
	near_relief = smooth_noise(12, 5, (W, band_height), near_noise) * 1.0 + smooth_noise(30, 10, (W, band_height), near_noise) * 0.50 + smooth_noise(75, 20, (W, band_height), near_noise) * 0.22
	near_woods = smooth_noise(52, 16, (W, band_height), near_noise) * 0.65 + smooth_noise(140, 36, (W, band_height), near_noise) * 0.35
	far_palette = (((158, 178, 182), (124, 147, 160), (198, 215, 224)), ((162, 178, 176), (128, 147, 157), (201, 216, 222)), ((169, 168, 168), (132, 140, 152), (204, 209, 216)), ((196, 208, 218), (156, 173, 190), (220, 228, 236)))[index]
	near_palette = (((144, 170, 122), (98, 127, 108), (176, 196, 186)), ((158, 168, 114), (105, 122, 100), (186, 196, 180)), ((172, 142, 100), (114, 102, 94), (188, 180, 172)), ((209, 217, 225), (154, 171, 188), (212, 222, 232)))[index]
	layers = (
		(far_profile, far_relief, far_relief * 0.2, far_palette, 3.4, 54.0, 0.45),
		(near_profile, near_relief, near_woods, near_palette, 2.4, 42.0, 0.85),
	)
	for ridge_1d, relief_slice, woods_slice, (lit_color, shadow_color, mist_color), feather, mist_depth, texture_strength in layers:
		ridge = ridge_1d[None, :]
		depth = np.maximum(y - ridge, 0.0)
		# Fade the lower slopes into valley mist.
		skyline_slope = np.gradient(ridge_1d)[None, :]
		spur_dx = np.gradient(relief_slice, axis=1)
		spur_dy = np.gradient(relief_slice, axis=0)
		sun = np.tanh((skyline_slope * 0.70 + (spur_dx * 0.9 - spur_dy * 0.6) * 1.1) * 0.48 + 0.10)
		shade = np.clip(0.50 + 0.30 * sun + 0.12 * relief_slice * texture_strength, 0.0, 1.0)
		mottle = np.clip(woods_slice, -1.1, 1.1) * (0.065 * texture_strength)
		shade = np.clip(shade + mottle * np.exp(-depth / 28.0), 0.0, 1.0)
		rgb = np.asarray(shadow_color, dtype=np.float32) + shade[..., None] * (np.asarray(lit_color, dtype=np.float32) - np.asarray(shadow_color, dtype=np.float32))
		mist = np.clip(1.0 - np.exp(-depth / mist_depth), 0.0, 0.78)
		rgb = rgb * (1.0 - mist[..., None]) + np.asarray(mist_color, dtype=np.float32) * mist[..., None]
		arr = np.zeros((band_height, W, 4), dtype=np.uint8)
		arr[:, :, :3] = np.uint8(np.clip(rgb, 0, 255))
		arr[:, :, 3] = np.uint8(np.clip((y - ridge + 0.5) / feather, 0.0, 1.0) * 255)
		canvas.alpha_composite(Image.fromarray(arr), (0, 0))


# Anchors are in the same portrait coordinates as the trail and remain fixed as snow builds up.
WINTER_TUFTS = (
	(97, 1860, .30), (264, 1908, .42), (493, 1872, .32), (877, 1854, .28), (1170, 1890, .37), (1350, 1840, .29),
	(600, 1958, .46), (412, 2011, .67), (856, 2028, .56), (1055, 1973, .57), (1191, 2100, .78), (1280, 2107, .50),
	(169, 2090, .64), (253, 2162, .63), (451, 2202, .48), (803, 2170, .75), (965, 2257, .89), (1050, 2250, .55),
	(1380, 2230, .78), (127, 2315, 1.02), (205, 2333, .7), (308, 2371, .58), (840, 2400, .99), (1308, 2448, 1.09),
	(1131, 2485, .88), (637, 2517, 1.19), (83, 2519, .85),
)
WINTER_STONES = (
	(288, 1911, .48), (1018, 1981, .38), (1215, 2113, .86), (1255, 2119, .47), (244, 2169, .61),
	(953, 2265, .68), (156, 2337, 1.24), (207, 2344, .45), (1127, 2500, 1.1), (1190, 2502, .51),
)


def winter_point(x, y):
	return round(x * 2), round((y - ART_TOP) * 2)


def winter_tuft(draw, x, y, size, depth, rng):
	for i in range(25):
		root = x + rng.uniform(-16, 16) * size
		base = y + rng.uniform(-3, 3) * size
		height = rng.uniform(21, 66) * size
		dx = rng.uniform(-11, 31) * size
		color = rng.choice(('#9a7245', '#b9945f', '#7d623f', '#dfbf7e', '#ad824d'))
		hidden = min(1, depth * 19 * size / height)
		points = [winter_point(root + dx * t ** 1.6, base - height * t) for t in (hidden, (1 + hidden) / 2, 1)]
		if hidden < 1:
			draw.line(points, color, max(1, round(3 * size)))

		if i % 4 == 0 and hidden < 1:
			tip = winter_point(root + dx * 1.22, base - height - 10 * size)
			draw.line([points[-1], tip], '#ad8850', max(1, round(6 * size)))


def winter_stone(draw, x, y, size, depth):
	def face(points, color):
		draw.polygon([winter_point(x + i * size, y + j * size) for i, j in points], color)

	def oval(cx, cy, w, h, color):
		draw.ellipse([winter_point(x + (cx - w) * size, y + (cy - h) * size), winter_point(x + (cx + w) * size, y + (cy + h) * size)], color)

	oval(4, 0, 40, 6, (55, 74, 100, 88))
	face([(-32, -3), (-26, -17), (-9, -28), (14, -25), (30, -13), (34, -2), (12, 2), (-22, 1)], '#626575')
	face([(-32, -3), (-26, -17), (-9, -28), (2, -17), (-9, -3)], '#868592')
	face([(-9, -3), (1, -19), (22, -13), (13, 0)], '#747582')
	face([(-28, -15), (-12, -28), (12, -27), (25, -20), (28, -13 - depth), (9, -16 + depth), (-8, -13 + depth)], '#f0f5fa')
	if depth:
		oval(-2, 0, 40, 5 * depth, '#eaf1fa')


def fallen_branch(draw, x, y, size, angle, depth, fork):
	def stroke(points, color, width):
		coords = [winter_point(x + (i * cos(angle) - j * sin(angle)) * size, y + (i * sin(angle) + j * cos(angle)) * size) for i, j in points]
		draw.line(coords, color, max(1, round(width * size * 2)), joint='curve')

	bark = [(-72, 0), (-46, -5), (9, -2), (33, 1), (69, -5)]
	stroke([(i, j + 4) for i, j in bark], (52, 70, 98, 85), 15 - depth * 4)
	stroke([(-12, -1), (13 * fork, -20), (16 * fork, -32)], '#695043', 6)
	stroke([(13 * fork, -20), (34 * fork, -22)], '#7e6051', 4)
	stroke(bark, '#4e3b36', 14 - depth * 3)
	stroke([(i, j - 3) for i, j in bark], '#886449', 8 - depth * 2)
	stroke([(i, j - 6) for i, j in bark[1:]], '#edf4fa', 5 + depth * 3)
	if fork > 0:
		stroke([(-54, -4), (-50, -13), (-55, -17)], '#70503e', 5)


def winter_details(depth=0, side=False):
	image = Image.new('RGBA', (W * 2, ART_HEIGHT * 2))
	draw = ImageDraw.Draw(image)
	rng = Random(636)  # nosec B311 - fixed artwork seed.
	for x, y, size in WINTER_TUFTS:
		if not side or SEAM_FEATHER < x < W - SEAM_FEATHER and abs(x - W / 2) > SEAM_FEATHER:
			winter_tuft(draw, x, y, size, depth, rng)

	for x, y, size in WINTER_STONES:
		winter_stone(draw, x, y, size, depth)

	fallen_branch(draw, 453, 2027, .56, -.15, depth, 1)
	fallen_branch(draw, 876, 2201, .72, .22, depth, -1)
	if not side:
		fallen_branch(draw, 784, 2422, 1.18, -.20, depth, 1)

	return image.resize((W, ART_HEIGHT), Image.Resampling.LANCZOS)


def save_winter_details():
	# Match WinterSnowField: meadow and side tiles across, settled and deep blankets down.
	atlas = Image.new('RGBA', (960, 640))
	for depth in (1, 2):
		for side in (False, True):
			details = winter_details(depth, side).resize((480, 320), Image.Resampling.LANCZOS)
			atlas.paste(details, (480 if side else 0, (depth - 1) * 320))

	atlas.save(OUT / 'lone_tree_winter_details.webp', lossless=True)


def meadow(index):
	rng = np.random.default_rng(213)
	r = Random(4117)  # nosec B311 - reproducible grass placement, not security-sensitive randomness.
	top = MEADOW_TOP
	h = MEADOW_HEIGHT
	distance, front, _ = PALETTES[index]
	y, x = np.ogrid[top:H, :W]
	horizons = horizon(x)
	depth = np.clip((y - horizons) / h, 0, 1)
	ambient = field_noise(rng, 9, 14, h) * 16 + field_noise(rng, 34, 100, h) * 8
	# Only ambient contact shading stays in the field; sunlight moves with the scene.
	shadow = 0.8 * np.exp(-((x - ROOT[0] + 3) / 27) ** 2 - ((y - ROOT[1]) / 4.0) ** 2)
	shade = ambient * (0.15 + depth ** 0.35) - shadow * (15 if index == 3 else 32)
	blend = depth ** 0.65
	rgb = np.asarray(distance) + blend[..., None] * (np.asarray(front) - distance) + shade[..., None]
	land = Image.fromarray(np.uint8(np.clip(rgb, 0, 255))).convert('RGBA')
	paint_grass(land, rgb, index, r, horizons[0])
	alpha = np.uint8(255 * np.clip(y - horizons + 0.5, 0, 1))
	land.putalpha(Image.fromarray(alpha))
	land = paint_trail(land, index)
	scene = Image.new('RGBA', (W, ART_HEIGHT))
	paint_ridges(scene, index)
	scene.alpha_composite(land, (0, MEADOW_OFFSET))
	if SEASONS[index] == 'winter':
		scene.alpha_composite(winter_details())

	return scene


def extension(index, original):
	rng = np.random.default_rng(4821)
	r = Random(8346)  # nosec B311 - reproducible grass placement.
	top = MEADOW_TOP
	height = MEADOW_HEIGHT
	half = W // 2
	distance, front, _ = PALETTES[index]
	y, x = np.ogrid[top:H, :W]
	source_x = np.where(x < half, half - 1 - x, W - 1 - (x - half))
	horizons = horizon(source_x)
	depth = np.clip((y - horizons) / height, 0, 1)
	ambient = field_noise(rng, 9, 14, height) * 16 + field_noise(rng, 34, 100, height) * 8
	shade = ambient * (0.15 + depth ** 0.35)
	rgb = np.asarray(distance) + depth[..., None] ** 0.65 * (np.asarray(front) - distance) + shade[..., None]
	land = Image.fromarray(np.uint8(np.clip(rgb, 0, 255))).convert('RGBA')
	paint_grass(land, rgb, index, r, horizons[0])
	land.putalpha(Image.fromarray(np.uint8(255 * np.clip(y - horizons + 0.5, 0, 1))))
	columns = np.arange(W)
	distance_to_seam = np.where(columns < half, half - 1 - columns, columns - half)
	scene = Image.new('RGBA', (W, ART_HEIGHT))
	paint_ridges(scene, index, extension_ridge_profiles(source_x[0], distance_to_seam), seed_offset=100)
	scene.alpha_composite(land, (0, MEADOW_OFFSET))
	if SEASONS[index] == 'winter':
		scene.alpha_composite(winter_details(side=True))

	mirrored = Image.new('RGBA', (W, ART_HEIGHT))
	mirrored.paste(original.crop((0, 0, half, ART_HEIGHT)).transpose(Image.Transpose.FLIP_LEFT_RIGHT), (0, 0))
	mirrored.paste(original.crop((half, 0, W, ART_HEIGHT)).transpose(Image.Transpose.FLIP_LEFT_RIGHT), (half, 0))
	feather = np.uint8(255 * np.clip(1 - distance_to_seam / SEAM_FEATHER, 0, 1))
	mask = Image.fromarray(np.broadcast_to(feather, (ART_HEIGHT, W)).copy())

	return Image.composite(mirrored, scene, mask)


def crown_point(x, y):
	return round((235 + x) * CROWN_SCALE), round((340 - y) * CROWN_SCALE)


def blend_color(a, b, amount):
	t = min(1, max(0, amount))

	return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


def branch_brush(draw, winter, rng):
	def stroke(start, end, wide, thin):
		x, y = start
		dx, dy = end[0] - x, end[1] - y
		length = hypot(dx, dy)
		nx, ny = dy / length, -dx / length

		def at(t, offset):
			width = wide + (thin - wide) * t

			return crown_point(x + t * dx + offset * width * nx, y + t * dy + offset * width * ny)

		bark = (58, 42, 36)
		draw.polygon([at(0, -1), at(0, 1), at(1, 1), at(1, -1)], bark)
		if y > 0:
			cx, cy = crown_point(x, y)
			radius = wide * CROWN_SCALE
			draw.ellipse((cx - radius, cy - radius, cx + radius, cy + radius), bark)

		if wide > 1:
			for _ in range(int(wide * 5)):
				offset = rng.uniform(-0.9, 0.9)
				t = rng.uniform(0, 0.8)
				light = 0.35 + offset * (nx + ny) * 0.34 + rng.uniform(-0.23, 0.23)
				grain = [at(t, offset), at(t + 0.13, offset + 0.05), at(min(1, t + 0.52), offset - 0.04)]
				draw.line(grain, blend_color((33, 23, 25), (169, 132, 88), light), rng.randint(1, 4))

		if winter and abs(nx) < 0.84 and wide > 0.55:
			side = 1 if ny > 0 else -1
			draw.line([at(0.08, side), at(0.55, side * 1.12), at(0.91, side)], (240, 245, 250), max(2, round(CROWN_SCALE * wide * 0.65)))

	return stroke


def paint_roots(stroke):
	for side in (-1, 1):
		for i in range(3):
			x = side * (8 + i * 4)
			stroke((0, 10 + i * 2), (x, 1), 5, 2)
			stroke((x, 1), (x * 1.6, -1 + i), 2, 0.3)


def grow_branches(rng, stroke):
	buds = []

	def shoot(x, y, angle, length, radius, depth):
		a = radians(angle)
		u = x + cos(a) * length
		v = y + sin(a) * length
		if abs(u) > 153 or v > 260 or v < 64:
			return

		mid = (x + (u - x) * 0.51 + rng.uniform(-1.9, 1.9), y + (v - y) * 0.49 + rng.uniform(-2, 2))
		stroke((x, y), mid, radius, radius * 0.8)
		stroke(mid, (u, v), radius * 0.8, radius * 0.6)
		if depth == 0:
			buds.append((u, v, rng.random()))

			return

		for sign in (-1, 1):
			shoot(u, v, angle * 0.86 + 12 + sign * rng.uniform(12, 48), length * rng.uniform(0.55, 0.84), radius * 0.68, depth - 1)

	for radius, path in LIMBS:
		for i, (start, end) in enumerate(zip(path, path[1:])):
			wide = radius * (1 - i / len(path)) ** 1.35
			stroke(start, end, wide, max(0.32, radius * (1 - (i + 1) / len(path)) ** 1.35))
			if end[1] > 94:
				for sign in (-1, 1):
					shoot(*end, 90 + sign * rng.uniform(18, 108), rng.uniform(11, 26), rng.uniform(0.9, 1.8), 3)

	return buds


def paint_wood(draw, winter):
	geometry = Random(556)  # nosec B311 - identical branch structure in all seasons.
	grain = Random(556)  # nosec B311 - reproducible bark texture.
	paint = branch_brush(draw, winter, grain)

	def stroke(start, end, wide, thin):
		if wide > 1:
			grain.setstate(geometry.getstate())
			# The approved tree interleaved three uniform draws and one integer per grain mark.
			# Keep these geometry slots fixed even if the brush changes its sampling.
			for _ in range(int(wide * 5)):
				geometry.random()
				geometry.random()
				geometry.random()
				geometry.randint(1, 4)

		paint(start, end, wide, thin)

	buds = grow_branches(geometry, stroke)
	paint_roots(stroke)

	return buds


def leaf_palette(season, warmth):
	if season == 'spring':
		return (39, 78, 40), (198, 221, 100)

	if season == 'summer':
		return (17, 48, 34), (194, 211, 67)

	if warmth < -0.35:
		return (76, 19, 27), (244, 65, 19)

	if warmth > 0.92:
		return (131, 55, 13), (255, 222, 66)

	return (91, 30, 21), (255, 124, 23)


def paint_foliage(draw, season, buds):
	rng = Random(297)  # nosec B311 - reproducible leaf clusters.
	for x, y, plane in sorted(buds, key=lambda bud: bud[2]):
		size = rng.uniform(4, 11)
		warmth = sin(x * 0.076 + y * 0.04) + cos(y * 0.13 - x * 0.03) + rng.random() * 0.65
		base = 0.16 + 0.35 * plane + 0.22 * (y - 125) / 130 + 0.09 * x / 130 + rng.uniform(-0.15, 0.15)
		dark, lit = leaf_palette(season, warmth)
		for _ in range(68 if season == 'summer' else 43):
			u, v = rng.gauss(0, 0.63), rng.gauss(0, 0.54)
			px, py = crown_point(x + size * u, y + size * v)
			light = base + 0.21 * v + 0.09 * u + rng.uniform(-0.18, 0.18)
			if season == 'spring' and warmth + v * 0.48 > 0.25:
				color = blend_color((141, 60, 84), (255, 238, 231), light + 0.2)
			else:
				color = blend_color(dark, lit, light)

			if light > 0.92:
				color = blend_color(color, (255, 248, 177), 0.32)

			s = CROWN_SCALE * rng.uniform(0.65, 1.95)
			draw.ellipse((px - s, py - s * 0.78, px + s, py + s * 0.78), color)


def crown(season):
	image = Image.new('RGBA', (470 * CROWN_SCALE, 345 * CROWN_SCALE))
	draw = ImageDraw.Draw(image)
	buds = paint_wood(draw, season == 'winter')
	if season != 'winter':
		paint_foliage(draw, season, buds)

	return image.resize((470, 345), Image.Resampling.LANCZOS)


def cast_shadow(tree):
	# The penumbra grows with the distance from the ground. Keep the trunk crisp.
	alpha = tree.getchannel('A')
	height = np.clip((340 - np.arange(tree.height)) / 280, 0, 1)[:, None]
	soft = np.asarray(alpha.filter(ImageFilter.GaussianBlur(6)))
	contact = np.asarray(alpha.filter(ImageFilter.GaussianBlur(1)))
	opacity = (1 - height) * contact + height * soft
	mask = Image.new('RGBA', tree.size, (22, 32, 53, 0))
	mask.putalpha(Image.fromarray(np.uint8(np.rint(opacity))))

	return mask


def swing_crown(tree):
	# Sample farther right on the lower left bough, fading the displacement out before the trunk.
	def smooth(t):
		t = np.clip(t, 0, 1)

		return t * t * (3 - 2 * t)

	bough = tree.crop((0, 145, 213, tree.height))
	y, x = np.indices((bough.height, bough.width - 1))
	source = x + 26 * smooth((212 - x) / 84) * smooth(y / 92)
	left = source.astype(int)
	weight = (source - left)[..., None]
	pixels = np.asarray(bough.convert('RGBa'))
	extended = pixels[y, left] * (1 - weight) + pixels[y, left + 1] * weight
	result = tree.copy()
	result.paste(Image.frombytes('RGBa', (212, bough.height), np.uint8(np.rint(extended)).tobytes()).convert('RGBA'), (0, 145))

	return result


def save_swing(tree, season):
	extended = swing_crown(tree)
	extended.save(OUT / f'lone_tree_swing_{season}.webp', lossless=True)
	cast_shadow(extended).save(OUT / f'lone_tree_swing_shadow_{season}.webp', lossless=True)


def main():
	save_winter_details()
	for i, season in enumerate(SEASONS):
		land = meadow(i)
		land.save(OUT / f'lone_tree_meadow_{season}.webp', lossless=True)
		with Image.open(OUT / f'lone_tree_meadow_{season}.webp') as original:
			extension(i, original.convert('RGBA')).save(OUT / f'lone_tree_extension_{season}.webp', lossless=True, exact=True)
		tree = crown(season)
		tree.save(OUT / f'lone_tree_crown_{season}.webp', lossless=True)
		cast_shadow(tree).save(OUT / f'lone_tree_shadow_{season}.webp', lossless=True)
		save_swing(tree, season)


if __name__ == '__main__':
	main()
