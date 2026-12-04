# /// script
# requires-python = ">=3.12"
# dependencies = ["numpy==2.5.3", "pillow==12.3.0"]
# ///
"""Paint an original seasonal meadow. All geometry is in a 1440 x 2560 portrait frame."""
from pathlib import Path
from random import Random
from math import cos, sin, radians

import numpy as np
from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parents[1] / 'app/src/main/res/drawable-nodpi'
W, H = 1440, 2560
ROOT = (W // 2, 1804)
SEASONS = ('spring', 'summer', 'autumn', 'winter')
# Distance, foreground, shaded leaves, illuminated leaves, dry seed heads.
PALETTES = (
	((159, 171, 106), (63, 94, 45), (49, 82, 41), (169, 191, 92), (206, 204, 132)),
	((183, 172, 109), (108, 111, 49), (40, 61, 29), (159, 164, 66), (215, 195, 119)),
	((176, 151, 101), (122, 89, 53), (94, 56, 36), (210, 133, 54), (209, 176, 122)),
	((211, 216, 214), (193, 206, 218), (82, 66, 55), (148, 129, 100), (146, 127, 104)),
)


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
	straw = PALETTES[index][4]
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
	distance, front, _, _, _ = PALETTES[index]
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
	distance, front, _, _, _ = PALETTES[index]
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


def tree_geometry():
	r = Random(19213)  # nosec B311 - the same branches must grow each season.
	segments, buds = [], []

	def limb(x, y, angle, length, radius, level, plane):
		a = radians(angle)
		end = (x + length * cos(a), y - length * sin(a))
		mid = (x + length * cos(a + r.uniform(-0.14, 0.14)) * 0.53, y - length * sin(a) * 0.51)
		segments.append(((x, y), mid, end, radius, plane))
		if level <= 1:
			buds.append((*end, plane, r.uniform(0.75, 1.3)))
		if level:
			spread = r.uniform(15, 36)
			for side in (-1, 1):
				child = angle * 0.9 + 9 + side * spread + r.uniform(-8, 8)
				limb(*end, child, length * r.uniform(0.62, 0.77), radius * r.uniform(0.56, 0.72), level - 1, plane * 0.74 + r.random() * 0.26)

	x, y = ROOT
	segments.append(((x, y), (x + 1, y - 28), (x - 2, y - 52), 7.4, 0.6))
	for angle, length, lift, plane in [(44, 51, 1, 0.34), (121, 48, 17, 0.14), (63, 60, 12, 0.82), (132, 58, 19, 0.52), (92, 67, 24, 0.69), (106, 63, 17, 0.28), (76, 53, 4, 0.92)]:
		limb(x - 1, y - 28 - lift, angle, length, 3.8, 6, plane)

	return segments, buds


def crown(index, segments, buds):
	# Local supersampling preserves bare winter twigs without supersampling the entire wallpaper.
	s = 3
	left, top = ROOT[0] - 235, ROOT[1] - 340
	im = Image.new('RGBA', (470 * s, 345 * s))
	d = ImageDraw.Draw(im)
	def pt(x, y):
		return ((x - left) * s, (y - top) * s)

	paint_branches(d, pt, segments)
	paint_foliage(d, pt, s, index, buds)

	return im.resize((470, 345), Image.Resampling.LANCZOS)


def paint_branches(d, pt, segments):
	for a, b, c, radius, plane in segments:
		color = tuple(int(v + 22 * plane) for v in (55, 46, 35))
		for start, end, wide, thin in [(a, b, radius, radius * 0.82), (b, c, radius * 0.83, radius * 0.66)]:
			dx, dy = end[0] - start[0], end[1] - start[1]
			length = max(1, (dx * dx + dy * dy) ** 0.5)
			nx, ny = -dy / length, dx / length
			points = [pt(start[0] + nx * wide, start[1] + ny * wide), pt(end[0] + nx * thin, end[1] + ny * thin), pt(end[0] - nx * thin, end[1] - ny * thin), pt(start[0] - nx * wide, start[1] - ny * wide)]
			d.polygon(points, fill=color)
			if radius >= 1.4:
				d.line([points[0], points[1]], fill=(123, 110, 83), width=max(1, int(radius * 0.43)))


def paint_foliage(d, pt, s, index, buds):
	_, _, dark, lit, _ = PALETTES[index]
	if index == 1:
		# Sprays on foreshortened boughs fill the middle of the summer crown, not its outline.
		interior = Random(7213)  # nosec B311 - reproducible summer foliage.
		for x, y, _, scale in sorted(buds, key=lambda bud: bud[2]):
			reach = interior.uniform(0.38, 0.95)
			cx = ROOT[0] + 7 + (x - ROOT[0] - 7) * reach
			cy = ROOT[1] - 107 + (y - ROOT[1] + 107) * reach
			lobe_light = max(0.02, min(0.68, 0.22 + (cx - ROOT[0]) / 580 - (cy - ROOT[1] + 150) / 360 + interior.uniform(-0.10, 0.10)))
			for _ in range(58):
				u, v = interior.gauss(0, 4.5) * scale, interior.gauss(0, 4.3) * scale
				tone = max(0, min(1, lobe_light + (u - v) / 65 + interior.uniform(-0.13, 0.14)))
				color = tuple(int(lo + (hi - lo) * tone) for lo, hi in zip(dark, lit))
				px, py = pt(cx + u, cy + v)
				size = interior.uniform(1.1, 2.9) * s * scale
				d.ellipse((px, py, px + size, py + size * 0.81), fill=color)

	paint_outer_leaves(d, pt, s, index, buds, dark, lit)


def paint_outer_leaves(d, pt, s, index, buds, dark, lit):
	r = Random(52213)  # nosec B311 - reproducible seasonal leaf sprays.
	for x, y, plane, scale in sorted(buds, key=lambda v: v[2]):
		# Neighboring leaf sprays share a local light direction; gaps expose the same forks every season.
		base = np.clip(0.27 + 0.23 * (x - ROOT[0]) / 135 + 0.28 * (ROOT[1] - y - 122) / 105 + 0.19 * plane + r.uniform(-0.14, 0.14), 0, 1)
		for _ in range(27):
			u, v = r.gauss(0, 4.5) * scale, r.gauss(0, 4.1) * scale
			chance, gleam, size = r.random(), r.uniform(-0.22, 0.20), r.uniform(0.8, 2.4) * scale
			if chance > (0.59, 0.98, 0.70, 0.006)[index]:
				continue
			mix = max(0, min(1, base + gleam + (u - v) / 32))
			color = tuple(int(lo + (hi - lo) * mix) for lo, hi in zip(dark, lit))
			px, py = pt(x + u, y + v)
			d.ellipse((px, py, px + size * s, py + size * (0.72 + chance) * s), fill=color)


def main():
	segments, buds = tree_geometry()
	for i, season in enumerate(SEASONS):
		land = meadow(i)
		land.save(OUT / f'lone_tree_meadow_{season}.webp', lossless=True)
		with Image.open(OUT / f'lone_tree_meadow_{season}.webp') as original:
			extension(i, original.convert('RGBA')).save(OUT / f'lone_tree_extension_{season}.webp', lossless=True, exact=True)
		crown(i, segments, buds).save(OUT / f'lone_tree_crown_{season}.webp', lossless=True)


if __name__ == '__main__':
	main()
