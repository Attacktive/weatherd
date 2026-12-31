# /// script
# requires-python = ">=3.12"
# dependencies = ["numpy==2.5.4", "pillow==13.0.0", "scipy==1.17.1"]
# ///
"""Prepare the Alpine Summit scenery cutout from the issue #509 attachment."""

import argparse
import hashlib
from io import BytesIO
from pathlib import Path

import numpy as np
from PIL import Image
from scipy.ndimage import distance_transform_edt, gaussian_filter, label

from artwork_download import download_asset


ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / 'app/src/main/res/drawable-nodpi/alpine_summit.webp'
SOURCE_URL = 'https://github.com/user-attachments/assets/b774d13d-e3f1-48eb-80a7-bbea53caf341'
SOURCE_SHA256 = '585d75202700a51a5e9dbab62309b635a03e834815e913fef5d592433e5167f4'


def load_source(path):
	if path is None:
		data = download_asset(SOURCE_URL)
	else:
		data = path.read_bytes()

	if hashlib.sha256(data).hexdigest() != SOURCE_SHA256:
		raise ValueError('source attachment does not match its pinned SHA-256')

	with Image.open(BytesIO(data)) as image:
		return image.convert('RGB')


def flood_fill_sky(rgb):
	min_channel = rgb.min(axis=2)
	max_channel = rgb.max(axis=2)
	candidate = (min_channel >= 244) & ((max_channel - min_channel) <= 12)
	labeled, _ = label(candidate)
	top_labels = np.unique(labeled[0])
	return np.isin(labeled, top_labels[top_labels > 0])


def build_alpha_and_decontaminate(rgb):
	sky = flood_fill_sky(rgb)
	dist_from_sky = distance_transform_edt(~sky)

	# Erode ~1.5 px into the JPEG white-matte fringe so dark rock ridges keep a clean, halo-free edge.
	alpha = np.clip((dist_from_sky - 1.2) / 1.8, 0.0, 1.0)
	rgb_f = rgb.astype(np.float32)

	# Estimate clean interior rock/snow colors strictly inside the uncontaminated mountain body.
	interior = dist_from_sky >= 3.5
	interior_f = interior.astype(np.float32)
	weight_blur = gaussian_filter(interior_f, sigma=2.5)
	safe_weight = np.maximum(weight_blur, 1e-4)
	interior_rgb = np.empty_like(rgb_f)
	for channel in range(3):
		interior_rgb[:, :, channel] = gaussian_filter(rgb_f[:, :, channel] * interior_f, sigma=2.5) / safe_weight

	# Replace white-contaminated silhouette pixels with the clean interior color before anti-aliasing.
	border_mix = np.clip((3.5 - dist_from_sky) / 1.8, 0.0, 1.0)
	for channel in range(3):
		cleaned = rgb_f[:, :, channel] * (1.0 - border_mix) + interior_rgb[:, :, channel] * border_mix
		rgb_f[:, :, channel] = np.where(alpha <= 0.0, 0.0, cleaned)

	rgba = np.empty((rgb.shape[0], rgb.shape[1], 4), dtype=np.uint8)
	rgba[:, :, :3] = np.rint(np.clip(rgb_f, 0.0, 255.0)).astype(np.uint8)
	rgba[:, :, 3] = np.rint(np.clip(alpha * 255.0, 0.0, 255.0)).astype(np.uint8)
	return rgba


def prepare(source):
	if source.size != (1080, 2150):
		raise ValueError(f'unexpected source dimensions: {source.size}')

	rgb = np.asarray(source)
	rgba = build_alpha_and_decontaminate(rgb)
	image = Image.fromarray(rgba)
	mountain = image.crop(image.getbbox())

	# The blended foreground replaces both screenshot artifacts and continues below the original framing.
	with Image.open(ROOT / 'scripts/assets/alpine_snowfield.webp') as snowfield:
		join = 788
		extended = Image.new('RGBA', (mountain.width, join + snowfield.height))
		extended.paste(mountain.crop((0, 0, mountain.width, join)))
		extended.paste(snowfield, (0, join))

		return extended


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument('--source', type=Path, help='use a local copy of the pinned attachment')
	parser.add_argument('--preview-dir', type=Path, help='write contrasting-background inspection composites')
	args = parser.parse_args()

	image = prepare(load_source(args.source))
	image.save(OUTPUT, format='WEBP', lossless=True, exact=True, method=6)
	print(f'{OUTPUT.relative_to(ROOT)}: {image.width}x{image.height}, sha256 {hashlib.sha256(OUTPUT.read_bytes()).hexdigest()}')

	if args.preview_dir:
		args.preview_dir.mkdir(parents=True, exist_ok=True)
		for name, color in (('light', '#eaf4ff'), ('dark', '#151936'), ('magenta', '#ff00ff')):
			background = Image.new('RGBA', image.size, color)
			background.alpha_composite(image)
			background.convert('RGB').save(args.preview_dir / f'alpine-summit-{name}.png')


if __name__ == '__main__':
	main()
