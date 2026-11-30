#!/usr/bin/env python3
"""
Lays the new textures over an existing atlas, leaving every other tile exactly as it was:
  - tile 0 (top grass) is drawn by t_grass_top() in tools__make_atlas.py
  - every tools__newtex__NNN.png (64 x 64, NNN = tile number) replaces that tile
Not replaced on purpose: tile 54 (mud) and tile 61 (dry grass cut-out plant).
Usage:  python3 tools__apply_newtex.py BASE_ATLAS.png OUT_ATLAS.png
Needs numpy, scipy and Pillow. Run it next to the other tools__ files.
"""
import glob, importlib.util, os, sys
import numpy as np
from PIL import Image

here = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location('make_atlas', os.path.join(here, 'tools__make_atlas.py'))
ma = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ma)

base = sys.argv[1]
out = sys.argv[2] if len(sys.argv) > 2 else base
img = np.asarray(Image.open(base).convert('RGBA')).copy()
assert img.shape == (1024, 1024, 4), 'atlas must be 1024 x 1024'


def put(idx, tile):
    ty, tx = divmod(idx, 16)
    img[ty * 64:(ty + 1) * 64, tx * 64:(tx + 1) * 64] = tile


put(0, ma.t_grass_top())
for p in sorted(glob.glob(os.path.join(here, 'tools__newtex__*.png'))):
    idx = int(os.path.basename(p)[:-4].split('__')[-1])
    im = Image.open(p).convert('RGBA')
    assert im.size == (64, 64), p
    put(idx, np.asarray(im))
Image.fromarray(img, 'RGBA').save(out, optimize=True)
print('wrote', out)
