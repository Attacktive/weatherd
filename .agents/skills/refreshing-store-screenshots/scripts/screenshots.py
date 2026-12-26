# /// script
# requires-python = ">=3.12"
# dependencies = ["pillow==12.3.0"]
# ///
"""Stage native Weatherd screenshots without overwriting existing files."""

import argparse
import os
import subprocess
import sys
from io import BytesIO
from pathlib import Path

from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[4] / 'scripts'))
from provider_evaluation.instrumentation_safety import read_devices, select_ordinary_device
from provider_evaluation.runner import adb, require_emulator_serial, write_once


VIEWPORTS = {'phone': (1080, 1920), 'tablet': (2560, 1440)}


def capture(output):
	serial = os.environ.get('ANDROID_SERIAL')
	if not serial:
		raise ValueError('Set ANDROID_SERIAL to the disposable emulator serial')

	require_emulator_serial(serial)
	select_ordinary_device(read_devices(), [serial])
	data = adb(serial, 'exec-out', 'screencap', '-p')
	with Image.open(BytesIO(data), formats=['PNG']) as image:
		image.load()
		print(f'{serial}: {image.width} × {image.height}')

	write_once(output, data)


def save_png(image, path):
	with path.open('xb') as stream:
		image.save(stream, format='PNG')


def validate_preview(device, output, preview):
	if device != 'phone':
		raise ValueError('Only phone screenshots have README previews')

	if preview.resolve() == output.resolve() or preview.exists() or preview.is_symlink():
		raise ValueError('Choose a separate, unused preview path')


def validate_screenshot(device, stream, image):
	# PNG IHDR stores bit depth at byte 24; Pillow discards the low alpha byte of 16-bit RGBA.
	position = stream.tell()
	stream.seek(24)
	if stream.read(1) != b'\x08':
		raise ValueError('Expected an 8-bit-per-channel PNG')

	stream.seek(position)
	if image.size != VIEWPORTS[device]:
		raise ValueError(f'Expected {VIEWPORTS[device]} for {device}, got {image.size}; recapture at native size')

	if image.mode not in ('RGB', 'RGBA') or 'transparency' in image.info or image.is_animated:
		raise ValueError('Expected a single opaque RGB or RGBA screenshot')

	image.load()
	if image.mode == 'RGBA' and image.getchannel('A').getextrema() != (255, 255):
		raise ValueError('Screenshot has transparent pixels')


def export(device, source, output, preview):
	if preview is not None:
		validate_preview(device, output, preview)

	with source.open('rb') as stream, Image.open(stream, formats=['PNG']) as image:
		validate_screenshot(device, stream, image)
		if image.mode == 'RGBA':
			image = image.convert('RGB')

		image.info.clear()
		save_png(image, output)
		if preview is not None:
			save_png(image.resize((720, 1280), Image.Resampling.LANCZOS), preview)


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	commands = parser.add_subparsers(dest='command', required=True)
	capture_parser = commands.add_parser('capture', help='Capture the selected emulator to a new raw PNG')
	capture_parser.add_argument('output', type=Path)
	export_parser = commands.add_parser('export', help='Create a native RGB upload and optional phone preview')
	export_parser.add_argument('device', choices=VIEWPORTS)
	export_parser.add_argument('source', type=Path)
	export_parser.add_argument('output', type=Path)
	export_parser.add_argument('--preview', type=Path)
	args = parser.parse_args()
	try:
		if args.command == 'capture':
			capture(args.output)
		else:
			export(args.device, args.source, args.output, args.preview)
	except (ValueError, OSError, subprocess.SubprocessError) as error:
		parser.error(str(error))


if __name__ == '__main__':
	main()
