#!/usr/bin/env python3
"""
New dinosaur textures (tiles 106..126). Draft art on purpose: clear shapes and colours that an AI image tool
can turn into a more polished picture. The finished 64 x 64 tiles are written as tools__newtex__NNN.png.
Usage:  python3 tools__newdino.py            (writes the tiles next to this file)
Needs numpy, scipy, Pillow and tools__make_atlas.py in the same folder.
"""
import importlib.util, os
import numpy as np
from PIL import Image

here = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location('make_atlas', os.path.join(here, 'tools__make_atlas.py'))
ma = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ma)
globals().update({k: getattr(ma, k) for k in dir(ma) if not k.startswith('__')})

ANKY = [(0, '#5a4630'), (0.5, '#7e6446'), (1, '#a88a62')]
SPINO = [(0, '#24483c'), (0.5, '#37705c'), (1, '#58a084')]
ALLO = [(0, '#6a2a1c'), (0.5, '#9a4a2c'), (1, '#c8784a')]
CARNO = [(0, '#7a1e14'), (0.5, '#b0382a'), (1, '#d86a4c')]
PARA = [(0, '#2c5a7a'), (0.5, '#4a88aa'), (1, '#80b8d0')]
DILO = [(0, '#5a3a78'), (0.5, '#8458a6'), (1, '#b48cd0')]
PACHY = [(0, '#6a5a2c'), (0.5, '#928042'), (1, '#c0aa66')]
GALLI = [(0, '#8a7448'), (0.5, '#b49a62'), (1, '#dcc68a')]


def anky_skin():
    return scales(ANKY, 7, 1001, wrinkle=0.6, bk=3.6, jit=0.55)


def t_anky_skin():
    return done(anky_skin())


def t_anky_face():
    rgb = reptile_face(anky_skin(), '#d89a20', ey=27, er=4.6, nostrils=((28, 46), (36, 46)), brow=False)
    for x in (14, 50):
        rgb = paint(rgb, disc(x, 9, 4.0) * 0.55, '#c8b48a')
        rgb = paint(rgb, disc(x - 1, 8, 1.6) * 0.4, '#f0e4c4')
    return done(rgb)


def t_anky_armor():
    f1, f2, v, _ = worley(5, 1011, jit=0.5)
    dome = np.clip(1 - f1 / 0.8, 0, 1)
    alb = ramp(np.clip(0.2 + 0.5 * dome + 0.2 * fbm(4, 3, 1012), 0, 1), [(0, '#4a3a28'), (0.5, '#7a6446'), (1, '#b09a72')])
    gap = sstep(0.0, 0.16, f2 - f1)
    alb = alb * (0.45 + 0.55 * gap)[..., None]
    spike = sstep(0.55, 0.9, dome)
    alb = alb * (1 - spike[..., None] * 0.0) + spike[..., None] * 0.35 * hexc('#e4d8b8')
    return done(grain(lit(alb, dome ** 0.6, 4.0, 1.4), 0.025, 1013))


def spino_skin():
    return scales(SPINO, 11, 1021, stripes=7, stripe_amt=0.5, stripe_col='#0c1c16')


def t_spino_skin():
    return done(spino_skin())


def t_spino_face():
    rgb = reptile_face(spino_skin(), '#e8c828', ey=22, er=4.6, nostrils=((30, 30), (34, 30)), mouth=False)
    rgb = paint(rgb, ((yy >= 46) & (yy < 61)).astype(float) * 0.92, '#2e1818')
    for k in range(10):
        cx = 4.5 + k * 6.1
        tri = ((np.abs(xx - cx) < 2.2 * (1 - (yy - 46) / 11.0)) & (yy >= 46) & (yy < 56.5)).astype(float)
        rgb = paint(rgb, tri, '#ece6d0')
        rgb = paint(rgb, tri * (xx > cx + 1) * 0.3, '#8a8470')
    rgb = line(rgb, 2, 46, 62, 46, 1.4, '#140a0a', 0.8)
    return done(rgb)


def t_spino_sail():
    cx, cy = 32, 70
    th = np.arctan2(yy - cy, xx - cx)
    r = np.hypot(xx - cx, yy - cy)
    rib = 0.5 + 0.5 * np.cos(th * 18)
    alb = ramp(np.clip(0.2 + 0.35 * rib + 0.3 * (1 - r / 80) + 0.15 * fbm(4, 3, 1031, fy=6), 0, 1),
               [(0, '#7a2214'), (0.5, '#c0482a'), (1, '#f08a4c')])
    band = sstep(0.4, 0.6, 0.5 + 0.5 * np.sin(r * TAU / 14))
    alb = alb * (1 - 0.2 * band)[..., None]
    rim = sstep(0, 5, np.minimum(np.minimum(xx, S - 1 - xx), yy))
    alb = alb * (0.6 + 0.4 * rim)[..., None]
    return done(grain(lit(alb, rib * 0.5 + rim * 0.3, 3.0, 1.2), 0.025, 1032))


def allo_skin():
    return scales(ALLO, 9, 1041, stripes=4, stripe_amt=0.55, stripe_col='#1c0c08')


def t_allo_skin():
    return done(allo_skin())


def t_allo_face():
    rgb = reptile_face(allo_skin(), '#f2c81c', ey=21, er=4.2, nostrils=((27, 38), (37, 38)), mouth=False)
    for x in (11, 53):
        rgb = paint(rgb, ell(x, 14, 9, 3.4, 0.0) * 0.8, '#4a2616')
        rgb = paint(rgb, ell(x, 13, 7, 1.6, 0.0) * 0.4, '#d89a6a')
    rgb = paint(rgb, ((yy >= 45) & (yy < 61)).astype(float) * 0.95, '#2e1414')
    for k in range(9):
        cx = 4.8 + k * 6.9
        tri = ((np.abs(xx - cx) < 3.0 * (1 - (yy - 45) / 11.5)) & (yy >= 45) & (yy < 56.5)).astype(float)
        rgb = paint(rgb, tri, '#ece6d0')
        rgb = paint(rgb, tri * (xx > cx + 1) * 0.3, '#8a8470')
    rgb = line(rgb, 2, 45, 62, 45, 1.5, '#1a0c0c', 0.8)
    return done(rgb)


def carno_skin():
    return scales(CARNO, 8, 1051, blotch='#4a0e08', bk=3.4)


def t_carno_skin():
    return done(carno_skin())


def t_carno_face():
    rgb = reptile_face(carno_skin(), '#f8e020', ey=24, er=4.0, nostrils=((28, 40), (36, 40)), mouth=False)
    rgb = paint(rgb, ((yy >= 46) & (yy < 61)).astype(float) * 0.95, '#2a1010')
    for k in range(7):
        cx = 5.5 + k * 8.8
        tri = ((np.abs(xx - cx) < 3.4 * (1 - (yy - 46) / 11.5)) & (yy >= 46) & (yy < 57)).astype(float)
        rgb = paint(rgb, tri, '#f0eadc')
        rgb = paint(rgb, tri * (xx > cx + 1) * 0.3, '#8a8470')
    rgb = line(rgb, 2, 46, 62, 46, 1.5, '#180808', 0.8)
    return done(rgb)


def para_skin():
    return scales(PARA, 10, 1061, stripes=7, stripe_amt=0.45, stripe_col='#0e2230', blotch=None, bk=3.0)


def t_para_skin():
    return done(para_skin())


def t_para_face():
    rgb = reptile_face(para_skin(), '#f0c030', ey=22, er=4.2, nostrils=((29, 36), (35, 36)), mouth=True, brow=False)
    rgb = paint(rgb, ell(32, 56, 24, 3) * 0.3, '#f0e4c8')
    return done(rgb)


def t_para_crest():
    rib = 0.5 + 0.5 * np.sin(yy * TAU * 5 / S + 0.6 * fbm(3, 3, 1071))
    sh = 1 - np.abs(xx - 28) / 40.0
    alb = ramp(np.clip(0.2 + 0.4 * sh + 0.35 * rib, 0, 1), [(0, '#a83a1c'), (0.5, '#e07838'), (1, '#f8c070')])
    return done(grain(lit(alb, rib * 0.5 + sh * 0.4, 3.0, 1.0), 0.025, 1072))


def dilo_skin():
    return scales(DILO, 10, 1081, stripes=6, stripe_amt=0.4, stripe_col='#1c0c2c')


def t_dilo_skin():
    return done(dilo_skin())


def t_dilo_face():
    return done(reptile_face(dilo_skin(), '#f4e020', ey=22, er=4.4, nostrils=((28, 38), (36, 38))))


def t_dilo_crest():
    cx, cy = 32, 66
    th = np.arctan2(yy - cy, xx - cx)
    r = np.hypot(xx - cx, yy - cy)
    rib = 0.5 + 0.5 * np.cos(th * 14)
    alb = ramp(np.clip(0.15 + 0.4 * rib + 0.3 * (1 - r / 72) + 0.1 * fbm(5, 3, 1091), 0, 1),
               [(0, '#8a1a2a'), (0.5, '#dc3a46'), (1, '#ffa070')])
    rim = sstep(0, 5, np.minimum(np.minimum(xx, S - 1 - xx), yy))
    alb = alb * (0.55 + 0.45 * rim)[..., None]
    return done(grain(lit(alb, rib * 0.5 + rim * 0.3, 3.0, 1.2), 0.025, 1092))


def pachy_skin():
    return scales(PACHY, 9, 1101, blotch='#3a3016', wrinkle=0.4, bk=3.2)


def t_pachy_skin():
    return done(pachy_skin())


def t_pachy_face():
    rgb = reptile_face(pachy_skin(), '#e0602a', ey=30, er=4.8, nostrils=((29, 48), (35, 48)), brow=False)
    cx, cy = 32, 8
    rgb = paint(rgb, ell(cx, cy, 26, 11) * 0.95, '#a8946a')
    for kx in range(10, 58, 8):
        rgb = paint(rgb, disc(kx, 10 + (kx % 16) * 0.25, 2.6) * 0.8, '#d2c298')
        rgb = paint(rgb, disc(kx - 0.7, 9.2 + (kx % 16) * 0.25, 1.0) * 0.7, '#fff2cc')
    return done(rgb)


def galli_skin():
    return scales(GALLI, 11, 1111, stripes=8, stripe_amt=0.45, stripe_col='#3a2c14', bk=2.8)


def t_galli_skin():
    return done(galli_skin())


def t_galli_face():
    rgb = reptile_face(galli_skin(), '#f2d440', ey=22, er=4.8, nostrils=((30, 42), (34, 42)), mouth=False)
    rgb = paint(rgb, ((yy >= 50) & (yy < 54)).astype(float) * 0.5, '#d8a85a')
    rgb = line(rgb, 6, 50, 58, 50, 1.4, '#2a1a0a', 0.7)
    return done(rgb)


def t_claw():
    sh = 1 - np.abs(xx - 28) / 40.0
    band = 0.5 + 0.5 * np.sin(yy * TAU * 3 / S + 0.5 * fbm(3, 3, 1121))
    alb = ramp(np.clip(0.2 + 0.5 * sh + 0.25 * band, 0, 1), [(0, '#3a3228'), (0.5, '#7a7060'), (1, '#c8bca0')])
    return done(grain(lit(alb, band * 0.4 + sh * 0.4, 3.0, 1.0), 0.02, 1122))


TILES = {
    106: t_anky_skin, 107: t_anky_face, 108: t_anky_armor,
    109: t_spino_skin, 110: t_spino_face, 111: t_spino_sail,
    112: t_allo_skin, 113: t_allo_face,
    114: t_carno_skin, 115: t_carno_face,
    116: t_para_skin, 117: t_para_face, 118: t_para_crest,
    119: t_dilo_skin, 120: t_dilo_face, 121: t_dilo_crest,
    122: t_pachy_skin, 123: t_pachy_face,
    124: t_galli_skin, 125: t_galli_face,
    126: t_claw,
}

if __name__ == '__main__':
    for idx, fn in TILES.items():
        t = np.asarray(fn())
        assert t.shape == (64, 64, 4), (idx, t.shape)
        Image.fromarray(t.astype(np.uint8), 'RGBA').save(os.path.join(here, 'tools__newtex__%03d.png' % idx))
        print('tile', idx)
