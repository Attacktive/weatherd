#!/usr/bin/env python3
# /// script
# requires-python = ">=3.12"
# dependencies = ["pillow==13.0.0", "numpy==2.5.5"]
# ///
"""Grow three stationary conifer ridges and a separate mirrored valley mist tile."""

from pathlib import Path
from random import Random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

OUTPUT = Path(__file__).resolve().parents[1] / 'app/src/main/res/drawable-nodpi'
WIDTH = 1600
SCENE_HEIGHT = 2560
rng = Random(297)  # nosec B311 - deterministic artwork
noise = np.random.default_rng(297)


def field(cols, rows, width, height):
	grid = Image.fromarray(noise.normal(size=(rows, cols)).astype('f'))

	return np.asarray(grid.resize((width, height), Image.Resampling.BICUBIC))


def pine(draw, center, tip, size, tone):
	spread = rng.uniform(.105,.21)*size
	lean = rng.uniform(-.035,.035)*size
	draw.line((center,tip,center+lean,tip+size),tone,max(1,int(size*.009)))
	for side in (-1,1):
		for _ in range(int(14+size*.09)):
			t = rng.uniform(.012,.94)
			length = spread * side * t**.72 * rng.uniform(.46,1.12)
			px = center+lean*t
			py = tip+size*t
			drop = abs(length)*rng.uniform(.18,.92)
			points = [(px,py-size*.038)]
			for j in range(1,10):
				f = j/9
				points.append((px+length*f,py+drop*f+rng.uniform(-.038,.009)*size))
				points.append((px+length*f*.85,py+drop*f))
			points.append((px,py+size*.087))
			draw.polygon(points,tone)


def understory(profile, size, height, layer):
	# Keep the canopy and mist seeds independent of the shaded ground.
	ground = np.random.default_rng(297 + layer)
	shade = np.zeros((height, WIDTH), dtype='f')
	for scale, strength in [(12, 5), (39, 3), (120, 2)]:
		grid = Image.fromarray(ground.normal(size=(scale, scale)).astype('f'))
		shade += strength * np.asarray(grid.resize((WIDTH, height), Image.Resampling.BICUBIC))

	depth = (np.arange(height)[:, None] - profile) / size
	opacity = np.clip((depth - .22) * 3 + shade * .02, 0, 1)
	tone = 117 + shade - np.clip(depth, 0, 2) * 6

	return Image.merge('LA', (Image.fromarray(tone.astype('uint8')), Image.fromarray((opacity * 255).astype('uint8'))))


def ridge(layer, level, amplitude, size, blur):
	# Only the nearest ridge needs the extra 15% below the normal viewport.
	height = round(SCENE_HEIGHT * (.55 if layer == 2 else .4))
	x = np.arange(WIDTH) / WIDTH
	profile = level + amplitude*np.sin(x*5.5-1.0+layer*2.6) + .008*np.sin(16*x+layer) + .004*field(26, 1, WIDTH, 1)[0]
	profile = (profile - .6) * SCENE_HEIGHT
	image = understory(profile, size, height, layer)
	draw = ImageDraw.Draw(image)
	for row in range(4):
		for center in range(-100, WIDTH+100, int(size*.078)):
			cx = center + rng.uniform(-.05, .05)*size
			tree = size*rng.uniform(.62, 1.3)
			foot = profile[min(WIDTH-1, max(0, int(cx)))] + size*(.98+row*.52)
			tone = (int(128 + rng.uniform(-13, 15) - row*4), 255)
			pine(draw, cx, foot-tree, tree, tone)

	return image.convert('RGBA').convert('RGBa').filter(ImageFilter.GaussianBlur(blur)).resize((1000, height * 1000 // WIDTH), Image.Resampling.LANCZOS).convert('RGBA')


def generate():
	palettes = {
		'spring': [(142, 171, 165), (53, 98, 89), (24, 69, 57)],
		'summer': [(123, 157, 162), (36, 79, 84), (10, 52, 54)],
		'autumn': [(170, 154, 137), (104, 77, 54), (65, 49, 38)],
		'winter': [(165, 183, 204), (81, 107, 135), (39, 64, 89)],
	}
	layers = [('far', .702, .035, 95, 3.2), ('middle', .712, .016, 180, 1.3), ('near', .862, .054, 338, .35)]
	for index, (name, *geometry) in enumerate(layers):
		trees = ridge(index, *geometry)
		shade = np.asarray(trees.getchannel('R')).astype('f') - 128
		for season, colors in palettes.items():
			color = colors[index] + shade[..., None] * (1.65 if season == 'winter' else 1)
			art = Image.fromarray(np.clip(color, 0, 255).astype('uint8'))
			art.putalpha(trees.getchannel('A'))
			art.save(OUTPUT / f'misty_forest_{name}_{season}.webp', quality=88, method=6)

	width, height = 512, 160
	y = np.linspace(-1, 1, height)[:, None]
	wave = sum(field(4*2**i, 2*2**i, width, height)*.55**i for i in range(5))
	profile = np.exp(-((y - .12*wave)/.42)**2) * (1-y*y)**2
	mist = Image.new('RGB', (width, height), (225, 235, 228))
	mist.putalpha(Image.fromarray(np.clip(profile*(200+36*wave), 0, 255).astype('uint8')))
	mist.save(OUTPUT / 'misty_forest_mist.webp', lossless=True)


if __name__ == '__main__':
	generate()
