import unittest
from pathlib import Path

import numpy as np
from PIL import Image
from scipy.ndimage import binary_fill_holes


ROOT = Path(__file__).resolve().parents[2]
ARTWORK = ROOT / 'app/src/main/res/drawable-nodpi/rolling_hills.webp'


class RollingHillsArtworkTest(unittest.TestCase):
	def test_landscape_covers_width_and_bottom_without_mask_holes(self):
		with Image.open(ARTWORK) as image:
			alpha = np.asarray(image.convert('RGBA'))[:, :, 3]

		self.assertEqual(alpha.shape[1], 845)
		self.assertLess(alpha.shape[0], 650)
		self.assertTrue(np.all(alpha[-1] == 255))
		self.assertTrue(np.all(alpha[-100:] == 255))
		ground = alpha[-500:]
		self.assertFalse(np.any(binary_fill_holes(ground > 127) & (ground <= 127)))

	def test_trimmed_sky_and_distant_ridge(self):
		with Image.open(ARTWORK) as image:
			alpha = np.asarray(image.convert('RGBA'))[:, :, 3]

		top = 1860 - alpha.shape[0]
		self.assertTrue(np.any(alpha[0] > 0))
		self.assertEqual(alpha[1272 - top, 600], 0)
		self.assertEqual(alpha[1280 - top, 700], 0)
		self.assertGreater(alpha[1298 - top, 600], 0)
		self.assertGreater(alpha[1310 - top, 700], 0)
		self.assertGreater(alpha[1280 - top, 55], 0)
		self.assertEqual(alpha[1280 - top, 150], 0)


if __name__ == '__main__':
	unittest.main()
