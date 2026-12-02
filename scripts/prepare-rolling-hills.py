# /// script
# requires-python = ">=3.12"
# dependencies = ["numpy==2.5.4", "pillow==13.0.0"]
# ///
"""Repair the contributor's rolling-hills cutout using the matching original scene."""

import argparse
import hashlib
from io import BytesIO
from pathlib import Path
from urllib.request import urlopen

import numpy as np
from PIL import Image


ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / 'app/src/main/res/drawable-nodpi/rolling_hills.webp'
SOURCES = {
	'cutout': ('https://github.com/user-attachments/assets/4d96c2c9-afca-4910-ab8b-b5a2b364f287', '70ba0f3b180332a8c66c0b8a51c95a697125f8fe196bcc2f7fb057fa0434b9c6'),
	'reference': ('https://github.com/user-attachments/assets/8cd18f9d-bc06-4c66-a081-52aa67c35573', '1c5edb934adcfba04929e077cbf20c4bdb8efee46a7a1a21e0328bc6062b9c04'),
}

# The nearer ridge excludes the pale background mountains and sky.
RIDGE = (
	(0, 1299), (50, 1299), (100, 1298), (120, 1297), (150, 1296),
	(180, 1293), (200, 1290), (230, 1289), (250, 1286), (280, 1282),
	(300, 1279), (330, 1278), (350, 1276), (380, 1273), (400, 1270),
	(430, 1269), (450, 1270), (470, 1272), (490, 1275), (510, 1278),
	(540, 1283), (560, 1286), (580, 1290), (600, 1293), (620, 1297),
	(640, 1301), (660, 1305), (680, 1307), (700, 1304), (720, 1302),
	(740, 1304), (770, 1309), (800, 1313), (820, 1315), (844, 1316),
)


def load_source(name, path):
	url, expected = SOURCES[name]
	if path is None:
		with urlopen(url) as response:
			data = response.read()
	else:
		data = path.read_bytes()

	if hashlib.sha256(data).hexdigest() != expected:
		raise ValueError(f'{name} attachment does not match its pinned SHA-256')

	with Image.open(BytesIO(data)) as image:
		return image.convert('RGBA')


def prepare(cutout, reference):
	if cutout.size != (845, 1860) or reference.size != cutout.size:
		raise ValueError('unexpected source dimensions')

	# Restore missing ridge and foliage pixels from the matching uncut image.
	reference.alpha_composite(cutout)
	pixels = np.asarray(reference).copy()
	points = np.asarray(RIDGE)
	edge = np.interp(np.arange(reference.width), points[:, 0], points[:, 1])
	kernel = np.exp(-0.5 * (np.arange(-9, 10) / 3) ** 2)
	kernel /= kernel.sum()
	edge = np.convolve(np.pad(edge, (9, 9), mode='edge'), kernel, mode='valid') + 2
	rows = np.arange(reference.height)[:, None]
	pixels[:, :, 3] = np.rint(np.clip(rows - edge + 0.5, 0, 1) * 255).astype(np.uint8)
	# The foreground tree rises above the ridge; distinguish foliage from the blue backdrop.
	foliage = pixels[1272:1302, :150, :3].astype(np.int16)
	tree_alpha = np.clip((foliage[:, :, 1] - foliage[:, :, 2] + 12) / 14, 0, 1)
	pixels[1272:1302, :150, 3] = np.maximum(pixels[1272:1302, :150, 3], np.rint(tree_alpha * 255).astype(np.uint8))
	image = Image.fromarray(pixels, 'RGBA')

	return image.crop(image.getbbox())


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument('--cutout', type=Path, help='use a local copy of the pinned cutout')
	parser.add_argument('--reference', type=Path, help='use a local copy of the pinned original scene')
	parser.add_argument('--preview-dir', type=Path, help='write contrasting-background inspection composites')
	args = parser.parse_args()
	image = prepare(load_source('cutout', args.cutout), load_source('reference', args.reference))
	image.save(OUTPUT, format='WEBP', lossless=True, exact=True, method=6)
	print(f'{OUTPUT.relative_to(ROOT)}: {image.width}x{image.height}, sha256 {hashlib.sha256(OUTPUT.read_bytes()).hexdigest()}')

	if args.preview_dir:
		args.preview_dir.mkdir(parents=True, exist_ok=True)
		for name, color in (('light', '#eaf4ff'), ('dark', '#151936'), ('magenta', '#ff00ff')):
			background = Image.new('RGBA', image.size, color)
			background.alpha_composite(image)
			background.convert('RGB').save(args.preview_dir / f'rolling-hills-{name}.png')


if __name__ == '__main__':
	main()
