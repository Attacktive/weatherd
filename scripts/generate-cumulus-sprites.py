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
FAR_FORMS = (
	('cloud_cumulus_far_veil_broad', 300, 1207, [(410, 494, -7, 182, 60, 67), (284, 469, 13, 67, 42, 46), (363, 449, 5, 70, 52, 51), (442, 465, 23, 66, 44, 38), (522, 453, -4, 61, 53, 44), (569, 481, 7, 42, 30, 30)]),
	('cloud_cumulus_far_veil_layered', 300, 1308, [(419, 497, -12, 171, 67, 69), (310, 454, -3, 52, 50, 54), (358, 448, 20, 67, 58, 52), (461, 418, 2, 65, 76, 60), (507, 434, -6, 51, 56, 52), (559, 474, 18, 48, 35, 36)]),
)

NEAR_FORMS = (
	('cloud_cumulus_hero_broad', 512, 528, True, [(259,151,-6,154,63,72), (198,144,18,87,57,57), (269,104,-4,78,72,64), (304,85,-8,53,52,50), (339,112,8,58,55,51), (385,135,-3,55,46,45), (135,161,19,77,42,46), (105,148,20,45,39,36), (60,169,0,38,23,28), (33,163,-8,20,15,18), (294,166,29,108,40,52)]),
	('cloud_cumulus_hero_broad_alt', 350, 133, False, [(234,150,-5,146,53,60), (180,122,-4,70,66,54), (214,88,-12,44,47,44), (262,120,-3,54,47,52), (297,134,5,51,47,41), (339,151,2,49,33,37), (147,151,30,65,40,35), (94,154,4,41,31,34), (72,149,-3,20,18,15), (229,162,26,90,33,47)]),
	('cloud_cumulus_hero_soft_broad', 350, 251, False, [(215,159,-4,152,52,62), (141,129,3,78,62,61), (182,121,-11,68,55,51), (234,143,24,69,48,53), (294,145,5,40,35,35), (325,152,2,28,30,34), (354,161,-1,29,16,25), (146,158,31,66,38,46)]),
	('cloud_cumulus_hero_soft_broad_alt', 350, 816, False, [(224,159,-12,145,39,57), (251,128,-11,65,52,47), (281,136,10,37,42,37), (185,147,8,58,36,42), (130,144,-2,34,31,32), (96,157,6,30,20,28), (68,166,-4,23,16,18), (226,168,18,83,28,40), (329,157,-5,41,32,35)]),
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


def create_cloud(lobes, variant, target_width):
	density, _, _ = cloud_density(lobes, variant)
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

	result = Image.new('RGBA', (size[0] + 2 * PADDING, size[1] + 2 * PADDING))
	result.paste(image, (PADDING, PADDING))

	return result


def sunlit_crown(image):
	lobes = [(578,783,9,75,62,59), (539,799,16,41,36,39), (558,753,7,36,39,34), (694,759,-14,77,74,59), (669,745,9,48,40,44), (720,725,-20,34,38,30), (755,827,-43,90,59,59), (777,812,-33,49,40,35), (817,836,-50,40,32,37), (632,822,-23,109,52,51), (512,838,-10,61,37,38), (689,863,-10,116,38,39)]
	z, y, x = np.ogrid[-120:127:6, 644:956:2, 398:926:2]
	x, y, z = (axis.astype('f') for axis in (x, y, z))
	shape = (z.size, y.size, x.size)
	u = x + 11 * wave(x, y, z, 164, 726)
	v = y + 10 * wave(x, y, z, 146, 913)
	body = np.full(shape, -170, dtype='f')
	for cx, cy, cz, rx, ry, rz in lobes:
		distance = (1 - np.sqrt(((u - cx) / rx) ** 2 + ((v - cy) / ry) ** 2 + ((z - cz) / rz) ** 2)) * min(rx, ry, rz)
		np.maximum(body, distance, out=body)

	for spacing, strength, seed in ((31, 15, 801), (13.5, 9, 349), (5.2, 5.8, 102), (2.1, 2.5, 418)):
		body += strength * vapor(shape, spacing, seed)

	density = ramp((body + 4) / 13)
	key = bank_illumination(density, .94, -.19, .054)
	fill = bank_illumination(density, -.26, -.50, .033)
	alpha = np.zeros(shape[1:], dtype='f')
	light = np.zeros_like(alpha)
	for slab, sun, sky in zip(density[::-1], key[::-1], fill[::-1]):
		weight = (1 - alpha) * -np.expm1(-.36 * slab)
		light += weight * (.74 * sun + .26 * sky)
		alpha += weight

	light = np.clip(light / np.maximum(.0001, alpha), 0, 1) ** .82

	def project(field):
		field = Image.fromarray(field).resize((528, 312), Image.Resampling.BICUBIC)

		return np.asarray(field.transform(image.size, Image.Transform.AFFINE, (837 / image.width, 0, 307 - 398, 0, 552 / image.height, 646 - 644), Image.Resampling.BICUBIC)).clip(0, 1)

	sun, volume = project(light), project(alpha)
	rgba = np.array(image)
	coverage = rgba[..., 3] / 255
	y, x = np.ogrid[:image.height, :image.width]
	x = 307 + x * 837 / image.width
	y = 646 + y * 552 / image.height
	base = 890 + 16 * np.sin((x - 577) / 66) + .055 * (x - 605)
	blend = .89 * ramp((coverage - .87) / .12) * ramp((base - y) / 65) * ramp((volume - .10) / .85)
	color = np.array([162, 181, 202]) + sun[..., None] * np.array([93, 74, 53])
	rgb = rgba[..., :3].astype(float)
	rgba[..., :3] = np.rint(rgb + blend[..., None] * (color - rgb)).clip(0, 255).astype('uint8')

	return Image.fromarray(rgba)


def underside(image):
	rgba = np.array(image)
	alpha = rgba[..., 3] / 255
	height, width = alpha.shape
	body = alpha > .58
	columns = np.flatnonzero(body.any(axis=0))
	y, x = np.ogrid[:height, :width]
	top = np.interp(x.ravel(), columns, np.argmax(body[:, columns], axis=0))
	base = np.interp(x.ravel(), columns, height - 1 - np.argmax(body[::-1, columns], axis=0))
	def envelope(trace, radius):
		offsets = np.arange(-radius, radius + 1)
		kernel = np.exp(-.5 * (offsets / (radius / 3)) ** 2)

		return np.convolve(np.pad(trace, radius, mode='edge'), kernel / kernel.sum(), mode='valid')

	top = envelope(top, max(1, round(width * .10)))
	base = envelope(base, max(1, round(width * .09)))
	u = (x - columns[0]) / (columns[-1] - columns[0])
	depth = (y - top) / np.maximum(1, base - top)
	start = .65 - .10 * np.exp(-((u - .53) / .27) ** 2) + .018 * np.sin(u * 10)
	shadow = ramp((depth - start) / .24) * (1 - .84 * ramp((depth - .82) / .21))
	shadow *= ramp((u - .075) / .22) * (1 - .32 * ramp((u - .79) / .22)) * ramp((alpha - .18) / .67)
	shelf = 9 * (1 - np.exp(-((u - .60) / .38) ** 2)) + 5 * np.sin(u * 6 + .8)
	rgb = rgba[..., :3].astype(float)
	rgb -= .64 * shadow[..., None] * np.maximum(rgb - (np.array([130., 150., 171.]) + shelf[..., None]), 0)
	rgba[..., :3] = np.rint(rgb).clip(0, 255).astype('uint8')

	return Image.fromarray(rgba)


def feather(image):
	width, height = image.size
	y, x = np.mgrid[:height, :width]
	t = (x / width - .52) / .46
	progress = np.clip(t, 0, 1)
	center = height * (.20 + .20 * progress + .035 * np.sin(6.1 * progress))
	spread = height * (.035 + .14 * progress)
	rng = np.random.default_rng(528)
	grain = np.asarray(Image.fromarray(rng.uniform(0, 1, (22, 47)).astype('f')).resize(image.size, Image.Resampling.BICUBIC))
	fiber = np.exp(-.5 * ((y - center + height * .025 * np.sin(x / 13)) / spread) ** 2)
	alpha = .34 * fiber * ramp((grain - .25) / .6) * ramp((t + .12) / .2) * ramp((1 - t) / .4)
	alpha *= ramp(y / 8) * ramp((height - 1 - y) / 8)
	pixels = np.empty((height, width, 4), dtype='uint8')
	pixels[..., :3] = (242, 245, 246)
	pixels[..., 3] = np.rint(255 * alpha).clip(0, 255).astype('uint8')
	background = Image.fromarray(pixels)
	background.alpha_composite(image)

	return background


def near_cloud(lobes, seed, flip, target_width):
	z, y, x = np.ogrid[-104:132:3, :260, -24:480]
	x, y, z = (axis.astype('f') for axis in (x, y, z))
	u = x + 5.6 * wave(x, y, z, 90, seed)
	v = y + 6.8 * wave(x, y, z, 107, seed + 1)
	body = np.full((z.size, y.size, x.size), -150, dtype='f')
	for cx, cy, cz, rx, ry, rz in lobes:
		distance = (1 - np.sqrt(((u - cx) / rx) ** 2 + ((v - cy) / ry) ** 2 + ((z - cz) / rz) ** 2)) * min(rx, ry, rz)
		np.maximum(body, distance, out=body)

	for spacing, strength in ((47, 13), (21, 8), (9, 5.5), (3.8, 2.8), (1.8, 1.4)):
		body += strength * vapor(body.shape, spacing, seed + round(spacing))

	_, soft_alpha = illuminate_cloud(ramp((body + 5) / 19))
	bounds = Image.fromarray(np.rint(255 * soft_alpha).astype('uint8')).point(lambda a: 255 if a > 3 else 0).getbbox()
	density = ramp((body - 4.5) / 5 + .5)
	base_rgb, opacity = illuminate_cloud(density)
	surface = np.clip((base_rgb[..., 0] - 140) / 112, 0, 1)
	x, y = x.reshape(1, -1), y.reshape(-1, 1)
	floor = 147 - 12 * np.sin((x - 107) / 78) + 5 * np.sin(x / 30 + seed)
	light = ramp((floor + 20 - y) / 70)
	overhang = np.exp(-((y - floor - 7) / 32) ** 2) * ramp((x - 95) / 72)
	lit = np.clip(.20 + .23 * light + .57 * surface - .115 * overhang, 0, 1)
	rgb = np.array([130, 152, 174]) + lit[..., None] * np.array([124, 102, 80])
	opacity *= 1 - .36 * ramp((105 - x) / 64) * ramp((y - 110) / 36)
	image = Image.fromarray(np.rint(np.dstack((rgb, 255 * opacity))).clip(0, 255).astype('uint8')).crop(bounds)
	if flip:
		image = image.transpose(Image.Transpose.FLIP_LEFT_RIGHT)

	size = (target_width, round(image.height * target_width / image.width))
	image = image.resize(size, Image.Resampling.LANCZOS)
	if seed == 528:
		image = sunlit_crown(underside(image))
	elif seed == 133:
		image = feather(image)

	result = Image.new('RGBA', (size[0] + 2 * PADDING, size[1] + 2 * PADDING))
	result.paste(image, (PADDING, PADDING))

	return result


def bank_illumination(density, sx, sz, extinction):
	depth, height, width = density.shape
	ray = np.zeros((depth, width), dtype='f')
	lit = np.empty_like(density)
	for row in range(height):
		for shift, axis in ((sx, 1), (sz, 0)):
			ray = (1 - abs(shift)) * ray + abs(shift) * np.roll(ray, int(np.sign(shift)), axis=axis)

		ray[[0, -1]] = 0
		ray[:, [0, -1]] = 0
		lit[:, row] = np.exp(-extinction * ray)
		ray += 2 * density[:, row]

	return lit


def bank_volume(lobes, seeds, left, right, top, bottom):
	z, y, x = np.ogrid[-160:162:5, top:bottom:2, left:right:2]
	x, y, z = (axis.astype('f') for axis in (x, y, z))
	shape = (z.size, y.size, x.size)
	u = x + 12 * wave(x, y, z, 202, 641)
	v = y + 9 * wave(x, y, z, 174, 731)
	body = np.full(shape, -300, dtype='f')
	for cx, cy, cz, rx, ry, rz in lobes:
		distance = (1 - np.sqrt(((u - cx) / rx) ** 2 + ((v - cy) / ry) ** 2 + ((z - cz) / rz) ** 2)) * min(rx, ry, rz)
		np.maximum(body, distance, out=body)

	for spacing, strength, seed in zip((31, 15, 6.5, 3, 1.5), (19, 12, 7.3, 3.3, 1.6), seeds):
		body += strength * vapor(shape, spacing, seed)

	density = ramp((body + 3) / 11)
	key = bank_illumination(density, .74, -.24, .038)
	fill = bank_illumination(density, -.46, -.53, .022)
	alpha = np.zeros(shape[1:], dtype='f')
	light = np.zeros_like(alpha)
	for slab, sun, sky in zip(density[::-1], key[::-1], fill[::-1]):
		weight = (1 - alpha) * -np.expm1(-.21 * slab)
		light += weight * (.72 * sun + .28 * sky)
		alpha += weight

	lit = np.clip(light / np.maximum(.0001, alpha), 0, 1) ** .78
	rgb = np.array([154, 177, 199]) + lit[..., None] * np.array([77, 63, 49])

	return Image.fromarray(np.rint(np.dstack((rgb, 255 * alpha))).clip(0, 255).astype('uint8'))


def rear_bank():
	cores = [(-55,807,-10,238,130,88), (125,834,2,195,139,92), (340,841,-33,221,90,85), (552,790,-36,243,79,81), (733,695,-29,174,99,73), (892,636,-19,187,116,85), (1063,529,-12,203,135,95), (1180,418,-33,154,116,83)]
	crowns = [(-43,718,3,126,114,79), (41,733,22,79,87,63), (117,761,30,75,68,55), (185,791,16,68,76,63), (276,789,-6,73,56,55), (368,802,10,83,43,51), (460,782,-1,97,59,58), (569,744,18,88,70,62), (667,692,-9,71,87,60), (770,628,13,93,101,66), (865,594,-22,109,79,64), (948,550,3,117,115,78), (1030,454,4,97,99,74), (1138,393,6,88,83,62)]
	rng = np.random.default_rng(5282)
	lobes = cores + crowns
	for cx, cy, cz, rx, ry, rz in crowns:
		for angle in rng.uniform(-2.95, -.14, 3):
			scale = rng.uniform(.24, .52)
			lobes.append((cx + .73 * rx * np.cos(angle), cy + .70 * ry * np.sin(angle), cz + rng.uniform(7, 27), rx * scale, ry * scale * rng.uniform(.8, 1.16), rz * scale))

	shoulder = [(-12,967,-31,159,135,92), (85,976,-41,91,106,72), (-36,1068,-27,182,132,98), (71,1104,-10,194,116,94), (163,1154,-6,176,92,82), (252,1154,-16,136,71,66), (329,1158,-26,95,46,49), (112,1055,14,80,78,68), (139,1025,5,51,55,43), (181,1073,11,79,75,60), (221,1089,10,56,53,41), (256,1112,21,74,57,62), (287,1092,8,39,38,37), (322,1121,13,49,42,34), (363,1134,-2,42,29,31), (397,1151,-12,37,26,25), (428,1157,-25,24,17,21), (198,1183,24,108,44,53), (30,1150,43,119,66,53)]
	image = Image.new('RGBA', (960, 630))
	image.alpha_composite(bank_volume(shoulder, (647, 283, 181, 713, 533), -420, 566, 792, 1344), (0, 351))
	image.alpha_composite(bank_volume(lobes, (136, 553, 417, 718, 805), -420, 1500, 264, 1128), (0, 87))
	image = image.resize((640, 420), Image.Resampling.LANCZOS)
	alpha = np.asarray(image.getchannel('A'))
	if alpha[0].any() or alpha[-1].any() or alpha[:, 0].any() or alpha[:, -1].any():
		raise ValueError('Rear bank touches its canvas')

	return image


def save_sprite(name, image, extension='webp'):
	path = OUTPUT / f'{name}.{extension}'
	if extension == 'webp':
		image.save(path, 'WEBP', lossless=True, quality=100, method=6)
	else:
		image.save(path, optimize=True)

	print(f'{path.name}: {image.width}x{image.height}, {path.stat().st_size} bytes')


def selected_sprites(bank_name):
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument('names', nargs='*')
	args = parser.parse_args()
	available = {name for name, *_ in NEAR_FORMS + FAR_FORMS} | {bank_name}
	selected = set(args.names) or available
	unknown = selected - available
	if unknown:
		parser.error(f'Unknown sprites: {", ".join(sorted(unknown))}')

	return selected


def main():
	bank_name = 'cloud_cumulus_rear_bank'
	selected = selected_sprites(bank_name)
	for name, width, seed, flip, lobes in NEAR_FORMS:
		if name in selected:
			save_sprite(name, near_cloud(lobes, seed, flip, width))

	for name, width, seed, lobes in FAR_FORMS:
		if name in selected:
			rgba = np.array(create_cloud(lobes, seed, width))
			rgba[..., :3] = np.rint(.56 * rgba[..., :3] + .44 * np.array([199, 217, 232])).astype('uint8')
			save_sprite(name, Image.fromarray(rgba), 'png')

	if bank_name in selected:
		save_sprite(bank_name, rear_bank())


if __name__ == '__main__':
	main()
