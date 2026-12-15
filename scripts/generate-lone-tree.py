# /// script
# requires-python = ">=3.12"
# dependencies = ["numpy==2.5.3", "pillow==12.3.0"]
# ///
"""Paint an original seasonal meadow. All geometry is in a 1440 x 2560 portrait frame."""
from pathlib import Path
from random import Random
from math import cos, hypot, radians, sin

import numpy as np
from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parents[1] / 'app/src/main/res/drawable-nodpi'
W, H = 1440, 2560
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


def blade_color(index, ground, straw, depth, rng):
	if index == 3:
		return tuple(int(v) for v in (0.52 * ground + 0.48 * np.array(straw)))

	light = rng.triangular(-28, 37, 4) * (0.22 + 0.78 * depth ** 0.42)

	return tuple(int(v) for v in np.clip(ground + light * np.array([1.14, 1.0, 0.66]), 0, 255))


def paint_grass(land, rgb, index, rng, horizons):
	top = 1750
	height = H - top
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


def meadow(index):
	rng = np.random.default_rng(213)
	r = Random(4117)  # nosec B311 - reproducible grass placement, not security-sensitive randomness.
	top = 1750
	h = H - top
	distance, front, _ = PALETTES[index]
	y, x = np.ogrid[top:H, :W]
	horizons = horizon(x)
	depth = np.clip((y - horizons) / (H - top), 0, 1)
	ambient = field_noise(rng, 9, 14, h) * 16 + field_noise(rng, 34, 100, h) * 8
	# A lateral light across the meadow makes irregular shallow swales visible without stripes.
	shadow_center = ROOT[1] - top + (ROOT[0] - x) * 0.049
	shadow = np.exp(-((y - top - shadow_center) / (8 + np.maximum(0, ROOT[0] - x) * 0.038)) ** 2)
	shadow *= np.exp(-((x - 435) / 240) ** 4) * (x < ROOT[0])
	shadow += 0.8 * np.exp(-((x - ROOT[0] + 3) / 27) ** 2 - ((y - ROOT[1]) / 4.0) ** 2)
	shade = ambient * (0.15 + depth ** 0.35) - shadow * (15 if index == 3 else 32)
	blend = depth ** 0.65
	rgb = np.asarray(distance) + blend[..., None] * (np.asarray(front) - distance) + shade[..., None]
	land = Image.fromarray(np.uint8(np.clip(rgb, 0, 255))).convert('RGBA')
	paint_grass(land, rgb, index, r, horizons[0])
	alpha = np.uint8(255 * np.clip(y - horizons + 0.5, 0, 1))
	land.putalpha(Image.fromarray(alpha))

	return land


def extension(index, original):
	rng = np.random.default_rng(4821)
	r = Random(8346)  # nosec B311 - reproducible grass placement.
	top = 1750
	height = H - top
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
	mirrored = Image.new('RGBA', (W, height))
	mirrored.paste(original.crop((0, 0, half, height)).transpose(Image.Transpose.FLIP_LEFT_RIGHT), (0, 0))
	mirrored.paste(original.crop((half, 0, W, height)).transpose(Image.Transpose.FLIP_LEFT_RIGHT), (half, 0))
	columns = np.arange(W)
	distance_to_seam = np.where(columns < half, half - 1 - columns, columns - half)
	feather = np.uint8(255 * np.clip(1 - distance_to_seam / 90, 0, 1))
	mask = Image.fromarray(np.broadcast_to(feather, (height, W)).copy())

	return Image.composite(mirrored, land, mask)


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


def main():
	for i, season in enumerate(SEASONS):
		land = meadow(i)
		land.save(OUT / f'lone_tree_meadow_{season}.webp', lossless=True)
		with Image.open(OUT / f'lone_tree_meadow_{season}.webp') as original:
			extension(i, original.convert('RGBA')).save(OUT / f'lone_tree_extension_{season}.webp', lossless=True, exact=True)
		crown(season).save(OUT / f'lone_tree_crown_{season}.webp', lossless=True)


if __name__ == '__main__':
	main()
