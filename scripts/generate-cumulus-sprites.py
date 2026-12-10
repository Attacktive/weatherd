# /// script
# requires-python = ">=3.12"
# dependencies = ["numpy==2.5.3", "pillow==12.3.0"]
# ///
"""Generate the shared fair-weather sprites with `uv run scripts/generate-cumulus-sprites.py`."""

import argparse
from pathlib import Path

import numpy as np
from PIL import Image

OUTPUT = Path(__file__).resolve().parents[1] / 'app/src/main/res/drawable-nodpi'
PADDING = 4

# Coordinates describe overlapping volumes in a common, unscaled authoring space.
FORMATIONS = (
	('cloud_cumulus_hero_broad', 512, 0, [(527, 501, 0, 195, 107, 88), (620, 475, 10, 140, 102, 99), (514, 408, -5, 78, 66, 68), (453, 423, 15, 53, 61, 47), (569, 403, 25, 43, 49, 47), (685, 441, -4, 68, 67, 72), (341, 488, 20, 83, 61, 47), (304, 461, 34, 44, 38, 47), (267, 516, 0, 47, 26, 36), (403, 496, 46, 60, 65, 57), (575, 534, 23, 77, 71, 50), (657, 539, 0, 61, 53, 52)]),
	('cloud_cumulus_hero_broad_alt', 350, 803, [(400, 496, -6, 181, 71, 80), (285, 459, 29, 68, 64, 57), (349, 420, 2, 71, 78, 66), (417, 431, -6, 73, 68, 70), (473, 466, 38, 65, 53, 46), (563, 484, 0, 61, 42, 39)]),
	('cloud_cumulus_hero_soft_broad', 350, 904, [(419, 494, -8, 170, 83, 83), (474, 410, 1, 72, 78, 65), (521, 435, 22, 64, 64, 56), (398, 435, 49, 59, 55, 44), (323, 468, 4, 71, 51, 55), (262, 476, 22, 42, 34, 32)]),
	('cloud_cumulus_hero_soft_broad_alt', 350, 1106, [(404, 497, -8, 162, 76, 78), (311, 464, -1, 71, 56, 55), (377, 406, 10, 68, 74, 66), (416, 448, 40, 65, 63, 52), (487, 468, 12, 61, 50, 49), (552, 488, -3, 55, 34, 32)]),
	('cloud_cumulus_far_veil_broad', 300, 1207, [(410, 494, -7, 182, 60, 67), (284, 469, 13, 67, 42, 46), (363, 449, 5, 70, 52, 51), (442, 465, 23, 66, 44, 38), (522, 453, -4, 61, 53, 44), (569, 481, 7, 42, 30, 30)]),
	('cloud_cumulus_far_veil_layered', 300, 1308, [(419, 497, -12, 171, 67, 69), (310, 454, -3, 52, 50, 54), (358, 448, 20, 67, 58, 52), (461, 418, 2, 65, 76, 60), (507, 434, -6, 51, 56, 52), (559, 474, 18, 48, 35, 36)]),
)


def wave(x, y, z, wavelength, seed):
	rng = np.random.default_rng(seed)
	value = 0
	for direction in rng.normal(size=(5, 3)):
		a, b, c = direction / np.linalg.norm(direction) * (2 * np.pi / wavelength)
		value += np.sin(a * x + b * y + c * z + rng.uniform(0, 6.28))

	return value * .55


def vapor(shape, spacing, seed):
	rng = np.random.default_rng(seed)
	rotation, _ = np.linalg.qr(rng.normal(size=(3, 3)))
	rotation = rotation.astype('f') / spacing
	grid = rng.uniform(-1, 1, (64, 64, 64)).astype('f')
	y, x = np.ogrid[:shape[1], :shape[2]]
	planes = [a * x.astype('f') + b * y.astype('f') + rng.uniform(0, 64) for a, b, _ in rotation]
	field = np.empty(shape, dtype='f')
	for row in range(shape[0]):
		coords = [plane + row * 3 * c for plane, c in zip(planes, rotation[:, 2])]
		sample_vapor_plane(field[row], grid, coords)

	return field


def sample_vapor_plane(layer, grid, coords):
	ix, iy, iz = [np.floor(coord).astype('int32') for coord in coords]
	fx, fy, fz = [f * f * (3 - 2 * f) for f in (coords[0] - ix, coords[1] - iy, coords[2] - iz)]
	layer.fill(0)
	for dz, wz in enumerate((1 - fz, fz)):
		for dy, wy in enumerate((1 - fy, fy)):
			for dx, wx in enumerate((1 - fx, fx)):
				layer += grid[(iz + dz) % 64, (iy + dy) % 64, (ix + dx) % 64] * wx * wy * wz


def ramp(value):
	value = np.clip(value, 0, 1)

	return value * value * (3 - 2 * value)


def refine_hero_opacity(opacity, left, top):
	height, width = opacity.shape
	y, x = np.ogrid[top:top + height, left:left + width]
	solid = opacity > .48
	crown_top = np.argmax(solid, axis=0) + top
	left_edge = np.argmax(solid, axis=1)[:, None] + left
	crown = ramp((x - 369) / 54) * ramp((464 - y) / 34) * ramp((19 - np.abs(y - crown_top)) / 12) * solid.any(axis=0)
	tip = ramp((342 - x) / 55) * ramp((y - 414) / 34) * ramp((563 - y) / 27)
	edge = tip * ramp((32 - (x - left_edge)) / 22) * solid.any(axis=1)[:, None]
	fields = []
	for size, seed in (((22, 31), 528), ((54, 81), 61), ((112, 175), 43)):
		rng = np.random.default_rng(seed)
		coarse = Image.fromarray(rng.uniform(0, 1, size).astype('f'))
		fields.append(np.asarray(coarse.resize((width, height), Image.Resampling.BICUBIC)))

	mist = .66 * fields[0] + .24 * fields[1] + .10 * fields[2]
	curl = np.exp(-((x - 222) / 17) ** 2 - ((y - 518 - 4 * np.sin((x - 207) / 9)) / 5.5) ** 2)
	opening = np.clip(.12 + .67 * ramp((mist - .16) / .69) + .34 * curl, 0, .95)
	defined = ramp((opacity - .19) / .62)

	return (opacity + .60 * crown * (defined - opacity)) * (1 - edge * opening)


def cloud_density(lobes, variant):
	margin = 90
	left = int(min(cx - rx for cx, _, _, rx, _, _ in lobes)) - margin
	right = int(max(cx + rx for cx, _, _, rx, _, _ in lobes)) + margin
	top = int(min(cy - ry for _, cy, _, _, ry, _ in lobes)) - margin
	bottom = int(max(cy + ry for _, cy, _, _, ry, _ in lobes)) + margin
	width, height = right - left, bottom - top
	z, y, x = np.ogrid[:100, top:bottom, left:right]
	x, y, z = x.astype('f'), y.astype('f'), z.astype('f') * 3 - 120
	u = x + 7 * wave(x, y, z, 104, 42)
	v = y + 8 * wave(x, y, z, 93, 19)
	body = np.full((100, height, width), -150, dtype='f')
	for cx, cy, cz, rx, ry, rz in lobes:
		distance = (1 - np.sqrt(((u - cx) / rx) ** 2 + ((v - cy) / ry) ** 2 + ((z - cz) / rz) ** 2)) * min(rx, ry, rz)
		np.maximum(body, distance, out=body)

	for spacing, weight, seed in ((41, 18, 26), (19, 11, 18), (9, 6, 7), (4.5, 3.2, 2), (2.2, 1.6, 9)):
		body += weight * vapor(body.shape, spacing, seed + variant)

	return np.clip((body + 3) / 15, 0, 1), left, top


def illuminate_cloud(density):
	depth_count, height, width = density.shape
	ray = np.zeros((depth_count, width), dtype='f')
	light = np.empty_like(density)
	for row in range(height):
		ray = .60 * ray + .40 * np.roll(ray, 1, axis=1)
		ray = .88 * ray + .12 * np.roll(ray, -1, axis=0)
		ray[-1] = 0
		ray[:, 0] = 0
		light[:, row] = np.exp(-.034 * ray)
		ray += density[:, row]

	trans = np.ones((height, width), dtype='f')
	lum = np.zeros_like(trans)
	for depth, lit in zip(density[::-1], light[::-1]):
		alpha = -np.expm1(-.145 * depth)
		lum += trans * alpha * lit
		trans *= 1 - alpha

	opacity = 1 - trans
	shade = (lum / np.maximum(.00001, opacity)).clip(0, 1) ** .83
	rgb = np.array((140, 159, 180)) + shade[..., None] * np.array((112, 95, 75))

	return rgb, opacity


def create_cloud(lobes, variant, target_width, refine_hero):
	density, left, top = cloud_density(lobes, variant)
	rgb, opacity = illuminate_cloud(density)
	height, width = opacity.shape
	pixels = np.rint(np.dstack((rgb, 255 * opacity)).clip(0, 255)).astype('uint8')
	image = Image.fromarray(pixels)
	bounds = image.getchannel('A').getbbox()
	if bounds is None or bounds[0] == 0 or bounds[1] == 0 or bounds[2] == width or bounds[3] == height:
		raise ValueError('Cloud touches the authoring canvas')

	image = image.crop(bounds)
	size = (target_width, round(image.height * target_width / image.width))
	image = image.resize(size, Image.Resampling.LANCZOS)
	if refine_hero:
		refined = refine_hero_opacity(opacity, left, top)
		alpha = Image.fromarray(np.rint(255 * refined).clip(0, 255).astype('uint8'))
		image.putalpha(alpha.crop(bounds).resize(size, Image.Resampling.LANCZOS))

	result = Image.new('RGBA', (size[0] + 2 * PADDING, size[1] + 2 * PADDING))
	result.paste(image, (PADDING, PADDING))

	return result


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument('names', nargs='*')
	args = parser.parse_args()
	unknown = set(args.names) - {name for name, *_ in FORMATIONS}
	if unknown:
		parser.error(f'Unknown sprites: {", ".join(sorted(unknown))}')

	for name, width, seed, lobes in FORMATIONS:
		if args.names and name not in args.names:
			continue

		image = create_cloud(lobes, seed, width, name == 'cloud_cumulus_hero_broad')
		extension = 'png' if 'far_veil' in name else 'webp'
		path = OUTPUT / f'{name}.{extension}'
		if extension == 'webp':
			image.save(path, 'WEBP', lossless=True, quality=100, method=6)
		else:
			image.save(path, optimize=True)

		print(f'{path.name}: {image.width}x{image.height}, {path.stat().st_size} bytes')


if __name__ == '__main__':
	main()
