#!/usr/bin/env python3
"""
BlockWorld texture atlas generator.
Top grass (tile 0) is drawn here by hand-written code: seamless, no directional stripes.
Run tools__apply_newtex.py afterwards to lay the imported tiles (dinosaurs, ground) over the result.
Writes app/src/main/assets/atlas.png: 16 x 16 tiles of 64 x 64 pixels (1024 x 1024).
Tile numbers are the same as in Blocks.kt (0..62) and Tiles in Creatures.kt (64..105).
Usage:  python3 tools__make_atlas.py [out.png] [preview.png]
Needs numpy, scipy and Pillow.
"""
import sys
import numpy as np
from scipy import ndimage
from PIL import Image

S = 64
N = 16
yy, xx = np.mgrid[0:S, 0:S].astype(np.float64)
TAU = np.pi * 2


def hexc(h):
    if isinstance(h, (tuple, list, np.ndarray)):
        return np.array(h, float)
    h = h.lstrip('#')
    return np.array([int(h[i:i + 2], 16) for i in (0, 2, 4)], float)


def smooth5(t):
    return t * t * t * (t * (t * 6 - 15) + 10)


def sstep(a, b, x):
    t = np.clip((x - a) / (b - a + 1e-9), 0, 1)
    return t * t * (3 - 2 * t)


def nrm(a):
    return (a - a.min()) / (a.max() - a.min() + 1e-9)


def vn(fx, fy, seed):
    """Tileable value noise with fx x fy lattice cells, range 0..1."""
    fx = int(fx)
    fy = int(fy)
    g = np.random.RandomState(seed).rand(fy, fx)
    u = xx / S * fx
    v = yy / S * fy
    x0 = np.floor(u).astype(int)
    y0 = np.floor(v).astype(int)
    tx = smooth5(u - x0)
    ty = smooth5(v - y0)
    x1 = (x0 + 1) % fx
    y1 = (y0 + 1) % fy
    x0 %= fx
    y0 %= fy
    a = g[y0, x0]
    b = g[y0, x1]
    c = g[y1, x0]
    d = g[y1, x1]
    return (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty


def fbm(fx, octs=4, seed=0, gain=0.5, fy=None):
    fy = fx if fy is None else fy
    tot = np.zeros((S, S))
    a = 1.0
    s = 0.0
    for o in range(octs):
        tot += a * vn(min(fx * 2 ** o, S), min(fy * 2 ** o, S), seed * 7 + o * 131 + 1)
        s += a
        a *= gain
    return tot / s


def worley(n, seed, jit=0.95, ny=None):
    """Tileable cellular noise. Returns F1, F2 (cell units), a random value per cell, and the cell id."""
    ny = n if ny is None else ny
    r = np.random.RandomState(seed)
    jx = (r.rand(ny, n) - 0.5) * jit
    jy = (r.rand(ny, n) - 0.5) * jit
    val = r.rand(ny, n).flatten()
    cx = np.floor(xx / S * n).astype(int)
    cy = np.floor(yy / S * ny).astype(int)
    f1 = np.full((S, S), 9.0)
    f2 = np.full((S, S), 9.0)
    cid = np.zeros((S, S), int)
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            ix = cx + dx
            iy = cy + dy
            px = (ix + 0.5 + jx[iy % ny, ix % n]) / n * S
            py = (iy + 0.5 + jy[iy % ny, ix % n]) / ny * S
            d = np.hypot(xx - px, yy - py) / (S / n)
            closer = d < f1
            f2 = np.where(closer, f1, np.minimum(f2, d))
            cid = np.where(closer, (iy % ny) * n + (ix % n), cid)
            f1 = np.where(closer, d, f1)
    return f1, f2, val[cid], cid


def ramp(v, stops):
    p = [s[0] for s in stops]
    c = np.array([hexc(s[1]) for s in stops])
    v = np.clip(v, p[0], p[-1])
    return np.stack([np.interp(v, p, c[:, i]) for i in range(3)], -1)


def blur(a, s):
    if a.ndim == 3:
        return ndimage.gaussian_filter(a, (s, s, 0), mode=('wrap', 'wrap', 'nearest'))
    return ndimage.gaussian_filter(a, s, mode='wrap')


def lit(alb, h, bk=3.0, ck=1.5, cs=2.5):
    """Bake light from the top left plus cavity darkening from a height map."""
    gx = (np.roll(h, -1, 1) - np.roll(h, 1, 1)) * 0.5
    gy = (np.roll(h, -1, 0) - np.roll(h, 1, 0)) * 0.5
    f = 1 + bk * 0.7 * (gx + gy)
    f = f * (1 + ck * np.clip(h - blur(h, cs), -0.5, 0.5))
    return alb * np.clip(f, 0.45, 1.6)[..., None]


def grain(rgb, amt=0.04, seed=1):
    r = np.random.RandomState(seed).rand(S, S)
    return rgb * (1 + amt * (r - 0.5) * 2)[..., None]


def tint(rgb, c, t):
    return rgb * (1 - t) + hexc(c) * t


def mixc(c1, c2, t):
    return hexc(c1) * (1 - t[..., None]) + hexc(c2) * t[..., None]


# ---- drawing helpers (anti-aliased, not tileable) ----
def aa(d, w=0.8):
    return np.clip(0.5 - d / w, 0, 1)


def disc(cx, cy, r):
    return aa(np.hypot(xx - cx, yy - cy) - r)


def ell(cx, cy, rx, ry, ang=0.0):
    c, s = np.cos(ang), np.sin(ang)
    u = (xx - cx) * c + (yy - cy) * s
    v = -(xx - cx) * s + (yy - cy) * c
    return aa((np.hypot(u / rx, v / ry) - 1) * min(rx, ry))


def seg(x0, y0, x1, y1, w):
    dx, dy = x1 - x0, y1 - y0
    t = np.clip(((xx - x0) * dx + (yy - y0) * dy) / (dx * dx + dy * dy + 1e-9), 0, 1)
    d = np.hypot(xx - (x0 + t * dx), yy - (y0 + t * dy))
    return aa(d - w / 2)


def paint(img, cov, col):
    col = hexc(col) if isinstance(col, str) else np.asarray(col, float)
    c = cov[..., None]
    return img * (1 - c) + col * c


def tw(dx):
    """Wrap a coordinate difference into -S/2..S/2 (for tileable drawing)."""
    return (dx + S / 2) % S - S / 2


def tdisc(cx, cy, r):
    return aa(np.hypot(tw(xx - cx), tw(yy - cy)) - r)


def tell(cx, cy, rx, ry, ang=0.0):
    c, s = np.cos(ang), np.sin(ang)
    dx, dy = tw(xx - cx), tw(yy - cy)
    u = dx * c + dy * s
    v = -dx * s + dy * c
    return aa((np.hypot(u / rx, v / ry) - 1) * min(rx, ry))


def shift(a, dx, dy):
    return np.roll(np.roll(a, int(dy), 0), int(dx), 1)


def rgba(rgb, a=255):
    out = np.zeros((S, S, 4), np.uint8)
    out[..., :3] = np.clip(rgb + 0.5, 0, 255).astype(np.uint8)
    out[..., 3] = np.clip(a + 0.5, 0, 255).astype(np.uint8) if np.ndim(a) else int(a)
    return out


def cutout(rgb, cov):
    """Binary alpha cut-out (the world shader discards alpha < 0.5)."""
    return rgba(rgb, np.where(cov > 0.5, 255, 0))


# =====================================================================
#  BLOCKS (tiles 0..62)
# =====================================================================
def bumpf(h, bk):
    gx = (np.roll(h, -1, 1) - np.roll(h, 1, 1)) * 0.5
    gy = (np.roll(h, -1, 0) - np.roll(h, 1, 0)) * 0.5
    return 1 + bk * 0.7 * (gx + gy)


def tseg(cx, cy, x0, y0, x1, y1, w):
    """Tileable segment drawn relative to a centre."""
    dx, dy = tw(xx - cx), tw(yy - cy)
    ex, ey = x1 - x0, y1 - y0
    t = np.clip(((dx - x0) * ex + (dy - y0) * ey) / (ex * ex + ey * ey + 1e-9), 0, 1)
    d = np.hypot(dx - (x0 + t * ex), dy - (y0 + t * ey))
    return aa(d - w / 2)


# ---------- stone family ----------
def stone_base(seed=3):
    h = 0.55 * nrm(fbm(4, 5, seed)) + 0.45 * fbm(16, 3, seed + 1)
    alb = ramp(nrm(h), [(0, '#68686e'), (0.5, '#85858b'), (1, '#a4a4aa')])
    alb = alb * (1 + 0.14 * (vn(32, 32, seed + 2) - 0.5))[..., None]
    f1, f2, _, _ = worley(4, seed + 6)
    crack = (1 - sstep(0.02, 0.09, f2 - f1)) * sstep(0.52, 0.68, vn(6, 6, seed + 8))
    alb = alb * (1 - 0.42 * crack)[..., None]
    pit = (vn(40, 40, seed + 9) > 0.86).astype(float)
    alb = alb * (1 - 0.25 * pit)[..., None]
    return alb, h - 0.3 * crack - 0.1 * pit


def t_stone():
    a, h = stone_base()
    return rgba(grain(lit(a, h, 3.2, 1.6), 0.035, 2))


def ore(seed, cols, clusters, size, facets=False, halo=None, spec=0.0):
    a, h = stone_base()
    r = np.random.RandomState(seed)
    wob = vn(6, 6, seed + 1)
    wob2 = vn(12, 12, seed + 4)
    M = np.zeros((S, S))
    for c in range(clusters):
        cx = 12 + r.rand() * (S - 24)
        cy = 12 + r.rand() * (S - 24)
        for k in range(r.randint(3, 6)):
            ox = cx + (r.rand() - 0.5) * 16
            oy = cy + (r.rand() - 0.5) * 16
            rad = size * (0.65 + 0.7 * r.rand())
            d = np.hypot(xx - ox, yy - oy) - rad * (0.7 + 0.5 * wob + 0.25 * wob2)
            M = np.maximum(M, aa(d, 0.9))
    solid = M > 0.5
    din = ndimage.distance_transform_edt(solid)
    hb = np.clip(din / 4.0, 0, 1)
    if facets:
        f1, f2, v, _ = worley(8, seed + 2, jit=0.9)
        t = 0.3 + 0.4 * hb ** 0.7 + 0.5 * (v - 0.5) + 0.2 * (1 - sstep(0, 0.25, f2 - f1))
    else:
        t = 0.3 + 0.4 * hb ** 0.7 + 0.3 * (vn(10, 10, seed + 3) - 0.5)
    oa = ramp(np.clip(t, 0, 1), cols)
    ol = (solid & (din < 1.6)).astype(float)
    oa = oa * (1 - 0.45 * ol)[..., None]
    shadow = shift(blur(M, 1.4), 2, 2) * (1 - M)
    a = a * (1 - 0.55 * shadow)[..., None]
    alb = a * (1 - M)[..., None] + oa * M[..., None]
    hh = h * 0.4 * (1 - M) + (0.45 + hb * 0.9) * M
    out = lit(alb, hh, 4.5, 2.0)
    if spec:
        f = np.clip(bumpf(hh, 6) - 1.1, 0, 1)
        out = out + (f * M * spec * 255 * (1 - ol))[..., None]
    if halo:
        out = out + (blur(M, 4) * (1 - M) * 0.5)[..., None] * hexc(halo)
    return rgba(grain(out, 0.03, seed))


def t_bedrock():
    f1, f2, v, _ = worley(6, 201, jit=1.0)
    alb = ramp(v, [(0, '#27272a'), (0.5, '#444449'), (1, '#65656b')])
    gap = sstep(0.0, 0.14, f2 - f1)
    alb = alb * (0.45 + 0.55 * gap)[..., None] * (0.9 + 0.2 * vn(24, 24, 202))[..., None]
    h = np.clip((f2 - f1) * 2.2, 0, 1) * 0.8 + 0.2 * fbm(10, 3, 203)
    return rgba(grain(lit(alb, h, 4.5, 2.0), 0.05, 204))


def t_basalt():
    f1, f2, v, _ = worley(4, 211, jit=0.45)
    alb = ramp(v * 0.6 + 0.4 * fbm(8, 3, 212), [(0, '#26262c'), (0.5, '#3a3a42'), (1, '#505059')])
    gap = sstep(0.0, 0.1, f2 - f1)
    alb = alb * (0.5 + 0.5 * gap)[..., None]
    p1, p2, pv, _ = worley(16, 213, jit=0.9)
    pits = (1 - sstep(0.12, 0.3, p1)) * (pv > 0.62)
    alb = alb * (1 - 0.5 * pits)[..., None]
    h = np.clip((f2 - f1) * 3, 0, 1) * 0.7 + 0.3 * fbm(6, 3, 214) - 0.3 * pits
    return rgba(grain(lit(alb, h, 3.5, 2.0), 0.045, 215))


def t_obsidian():
    n = fbm(3, 3, 221)
    d = np.sin(TAU * ((xx + yy) / S * 2) + 4 * n)
    pk = sstep(0.82, 1.0, d)
    alb = ramp(0.35 * n + 0.25 * vn(8, 8, 222), [(0, '#0b0616'), (0.5, '#1c0f38'), (1, '#331a62')])
    alb = alb + (pk * 70)[..., None] * np.array([0.55, 0.35, 1.0])
    f1, f2, _, _ = worley(3, 223)
    alb = alb + ((1 - sstep(0.0, 0.05, f2 - f1)) * 25)[..., None] * np.array([0.5, 0.3, 1.0])
    sp = (vn(48, 48, 224) > 0.93).astype(float)
    alb = alb + (sp * 90)[..., None] * np.array([0.6, 0.45, 1.0])
    h = n * 0.5 + pk * 0.2
    return rgba(lit(alb, h, 2.5, 1.0))


def t_lava():
    f1, f2, v, _ = worley(4, 231, jit=1.0)
    glow = 1 - sstep(0.0, 0.4, f2 - f1)
    n = fbm(5, 4, 232)
    w = fbm(3, 3, 233)
    heat = np.clip(0.5 * glow + 0.55 * n + 0.25 * w + 0.12 * v - 0.05, 0, 1)
    alb = ramp(heat, [(0, '#3a0a00'), (0.25, '#8e1d00'), (0.5, '#e24c00'), (0.75, '#ff9712'), (1, '#ffe27a')])
    h = (1 - heat) * 0.8
    return rgba(grain(lit(alb, h, 1.5, 0.8), 0.04, 234))


# ---------- earth ----------
def dirt_base():
    h = fbm(5, 4, 21)
    alb = ramp(nrm(h), [(0, '#57391f'), (0.5, '#7a5232'), (1, '#98703f')])
    f1, f2, v, _ = worley(8, 23, jit=0.8)
    pm = sstep(0.42, 0.3, f1) * (v > 0.7)
    pc = mixc('#7c7064', '#ab9d88', np.clip((v - 0.7) / 0.3, 0, 1))
    alb = alb * (1 - pm)[..., None] + pc * pm[..., None]
    alb = alb * (1 - 0.3 * (vn(24, 24, 25) > 0.82))[..., None]
    alb = alb * (1 + 0.12 * (vn(40, 40, 26) - 0.5))[..., None]
    return alb, h * 0.5 + pm * (0.35 + 0.4 * (1 - f1))


def t_dirt():
    a, h = dirt_base()
    return rgba(grain(lit(a, h, 3.5, 1.6), 0.04, 24))


def grass_base():
    n = nrm(fbm(6, 4, 31))
    b1 = vn(40, 12, 32)
    b2 = vn(48, 20, 33)
    t = 0.4 * n + 0.38 * b1 + 0.22 * b2
    alb = ramp(nrm(t), [(0, '#2d6a1c'), (0.35, '#4a9a2a'), (0.7, '#68b435'), (1, '#94d24e')])
    alb = alb * (1 + 0.1 * (vn(32, 32, 34) - 0.5))[..., None]
    return alb, 0.6 * b1 + 0.4 * b2


def tblade(cx, cy, ang, L, w0):
    """Tileable tapered blade seen from above. Returns coverage and position along the blade (0 base .. 1 tip)."""
    dx, dy = tw(xx - cx), tw(yy - cy)
    ux, uy = np.cos(ang), np.sin(ang)
    t = np.clip((dx * ux + dy * uy) / L, 0, 1)
    px, py = ux * L * t, uy * L * t
    d = np.hypot(dx - px, dy - py)
    w = w0 * (1 - 0.88 * t) + 0.25
    return aa(d - w / 2, 0.7), t

def jgrid(n, seed):
    """n blade centres spread evenly over the tile (jittered grid, wraps)."""
    r = np.random.RandomState(seed)
    g = int(np.ceil(np.sqrt(n)))
    pts = [((i + r.rand()) / g * S, (j + r.rand()) / g * S) for i in range(g) for j in range(g)]
    r.shuffle(pts)
    return pts[:n], r

def t_grass_top():
    # 1. soft meadow colour field: big patches + medium mottling (non-directional, wraps)
    f = 0.5 * nrm(fbm(2, 3, 71)) + 0.3 * nrm(fbm(5, 3, 72)) + 0.2 * nrm(fbm(11, 2, 73))
    rgb = ramp(nrm(f), [(0, '#2d6a1c'), (0.5, '#44902a'), (1, '#62ae38')])
    h = np.zeros((S, S))
    # 2. three layers of blades: dark undergrowth, body, soft tips (limited contrast so it stays calm at a distance)
    layers = [
        (200, 5.5, 9.0, 2.6, [(0, '#24591a'), (0.6, '#38832a'), (1, '#4a962f')], 0.30, 81),
        (230, 4.5, 8.0, 2.3, [(0, '#2f7020'), (0.55, '#4c9f2f'), (1, '#6dba38')], 0.55, 82),
        (70, 3.5, 6.0, 1.8, [(0, '#4c9c2a'), (0.5, '#72c238'), (1, '#9ddc4c')], 0.85, 83),
    ]
    for n, lmin, lmax, w0, cols, lvl, seed in layers:
        pts, r = jgrid(n, seed)
        for (cx, cy) in pts:
            L = lmin + (lmax - lmin) * r.rand()
            ang = r.rand() * TAU
            cov, t = tblade(cx, cy, ang, L, w0)
            tone = r.rand()
            col = ramp(np.clip(t * 0.8 + (tone - 0.5) * 0.3 + 0.1, 0, 1), cols)
            rgb = rgb * (1 - cov[..., None]) + col * cov[..., None]
            h = np.where(cov > 0.5, lvl + 0.25 * t, h)
    # 3. a few soil-shadow spots and tiny bright flecks so big fields do not look flat
    r = np.random.RandomState(91)
    for _ in range(6):
        cx, cy = r.rand() * S, r.rand() * S
        rgb = paint(rgb, tell(cx, cy, 3.2, 2.0, r.rand() * TAU) * 0.22, '#1b4a12')
    for _ in range(8):
        cx, cy = r.rand() * S, r.rand() * S
        rgb = paint(rgb, tdisc(cx, cy, 0.8) * 0.45, '#bde86c')
    out = lit(rgb, blur(h, 0.7), 1.6, 0.7)
    out = grain(out * 1.07, 0.02, 92)
    return rgba(out)


def cap_side(base_a, base_h, cap_a, cap_h, seed, depth, wig, drip, shadow=0.5):
    d1 = vn(8, 1, seed)[0]
    d2 = vn(24, 1, seed + 1)[0]
    d3 = vn(48, 1, seed + 2)[0]
    dep = depth + wig * (d1 - 0.5) * 2 + wig * 0.5 * (d2 - 0.5) * 2 + drip * sstep(0.55, 0.78, d3)
    m = np.clip(dep[None, :] - yy + 0.5, 0, 1)
    sh = shift(blur(m, 1.8), 0, 2) * (1 - m)
    alb = base_a * (1 - 0.5 * sh)[..., None]
    edge = np.clip(1 - (dep[None, :] - yy) / 3.0, 0, 1) * m
    ca = cap_a * (1 - 0.2 * edge)[..., None]
    alb = alb * (1 - m)[..., None] + ca * m[..., None]
    h = base_h * (1 - m) + (cap_h + 0.35) * m
    return alb, h


def t_grass_side():
    da, dh = dirt_base()
    ga, gh = grass_base()
    a, h = cap_side(da, dh, ga, gh, 41, 15, 5, 6)
    return rgba(grain(lit(a, h, 3.2, 1.4), 0.04, 42))


def snow_base():
    n = nrm(fbm(6, 4, 71))
    alb = ramp(n, [(0, '#d2e0f1'), (0.5, '#e8f0f9'), (1, '#fcfeff')])
    sp = (np.random.RandomState(72).rand(S, S) > 0.985).astype(float)
    alb = alb + (sp * 25)[..., None]
    return alb, n


def t_snow():
    a, h = snow_base()
    return rgba(lit(a, h * 0.8, 2.2, 1.4))


def t_snowgrass_side():
    da, dh = dirt_base()
    sa, sh = snow_base()
    a, h = cap_side(da, dh, sa, sh, 73, 18, 5, 5, 0.4)
    return rgba(grain(lit(a, h, 3.0, 1.4), 0.03, 74))


def sand_like(cols, seed):
    n = nrm(fbm(5, 4, seed))
    alb = ramp(n, cols)
    wave = 0.5 + 0.5 * np.sin(TAU * (2 * xx / S + yy / S + 0.6 * fbm(3, 3, seed + 1)))
    g = np.random.RandomState(seed + 2).rand(S, S)
    alb = alb * (1 + 0.05 * (wave - 0.5) + 0.10 * (g - 0.5))[..., None]
    dark = (vn(36, 36, seed + 3) > 0.84).astype(float)
    alb = alb * (1 - 0.12 * dark)[..., None]
    return rgba(lit(alb, n * 0.35 + 0.15 * wave + 0.5 * g * 0.1, 2.2, 1.0))


def t_sand():
    return sand_like([(0, '#cabb86'), (0.5, '#dccd96'), (1, '#ece0ae')], 301)


def t_redsand():
    return sand_like([(0, '#ae5428'), (0.5, '#c66a36'), (1, '#dc8a4c')], 311)


def t_gravel():
    f1, f2, v, _ = worley(9, 91, jit=0.8)
    dome = np.clip(1 - f1 / 0.66, 0, 1)
    col = ramp(v, [(0, '#5e5a57'), (0.35, '#86817c'), (0.65, '#a59c8e'), (1, '#7c6c5a')])
    col = col * (0.85 + 0.3 * vn(24, 24, 92))[..., None]
    m = sstep(0.0, 0.1, dome)
    alb = hexc('#3a3734') * (1 - m)[..., None] + col * m[..., None]
    return rgba(grain(lit(alb, dome ** 0.6, 4.0, 1.8), 0.05, 93))


def t_clay():
    n = nrm(fbm(3, 3, 171))
    alb = ramp(n, [(0, '#8a95a7'), (0.5, '#99a3b3'), (1, '#aab4c3')])
    st = vn(2, 22, 172)
    alb = alb * (1 + 0.06 * (st - 0.5))[..., None]
    f1, _, v, _ = worley(6, 173)
    dim = (1 - sstep(0.1, 0.34, f1)) * (v > 0.55)
    return rgba(grain(lit(alb, n * 0.4 - 0.15 * dim, 2.0, 1.0), 0.025, 174))


def t_mud():
    n = nrm(fbm(6, 4, 241))
    alb = ramp(n, [(0, '#33241a'), (0.5, '#4b3624'), (1, '#68492e')])
    pud = sstep(0.3, 0.2, vn(4, 4, 242))
    alb = alb * (1 - 0.25 * pud)[..., None]
    h = n * 0.7 + 0.3 * vn(12, 12, 243) - 0.3 * pud
    out = lit(alb, h, 4.0, 1.5)
    sp = np.clip(bumpf(h, 7) - 1.05, 0, 1)
    out = out + (sp * 140)[..., None] * np.array([0.8, 0.7, 0.55])
    return rgba(grain(out, 0.03, 244))


def t_terra(c1, c2, c3, seed):
    band = vn(1, 16, seed)
    band2 = vn(1, 32, seed + 1)
    n = nrm(fbm(6, 3, seed + 2))
    t = 0.45 * band + 0.25 * band2 + 0.3 * n
    alb = ramp(nrm(t), [(0, c1), (0.5, c2), (1, c3)])
    alb = alb * (1 + 0.1 * (vn(40, 40, seed + 3) - 0.5))[..., None]
    f1, f2, _, _ = worley(3, seed + 4)
    crack = (1 - sstep(0.0, 0.05, f2 - f1)) * (vn(4, 4, seed + 5) > 0.65)
    alb = alb * (1 - 0.25 * crack)[..., None]
    return rgba(grain(lit(alb, t * 0.7 - 0.2 * crack, 2.0, 1.2), 0.03, seed + 6))


# ---------- wood ----------
def bark(seed, cols, moss=False):
    n = fbm(8, 4, seed, fy=2)
    fur = 1 - sstep(0.0, 0.07, np.abs(n - 0.5))
    plate = fbm(12, 3, seed + 2, fy=3)
    alb = ramp(0.55 * plate + 0.45 * vn(20, 6, seed + 3), cols)
    alb = alb * (1 - 0.6 * fur)[..., None]
    h = 0.6 * plate + 0.4 * n - 0.9 * fur
    if moss:
        mm = sstep(0.55, 0.75, fbm(4, 3, seed + 9)) * (0.5 + 0.5 * vn(16, 16, seed + 10))
        mc = ramp(vn(20, 20, seed + 11), [(0, '#2d5a1e'), (1, '#5a9a38')])
        alb = alb * (1 - mm)[..., None] + mc * mm[..., None]
        h = h + 0.25 * mm
    return alb, h


def t_wood_side():
    a, h = bark(51, [(0, '#30210f'), (0.5, '#553b20'), (1, '#7c5b34')])
    return rgba(grain(lit(a, h, 3.5, 1.8), 0.04, 52))


def t_jlog_side():
    a, h = bark(61, [(0, '#2a1e12'), (0.5, '#4b3520'), (1, '#6e5030')], moss=True)
    return rgba(grain(lit(a, h, 3.5, 1.8), 0.04, 62))


def wood_top(seed, cols, bark_cols, moss=False):
    c = (S - 1) / 2
    dx, dy = xx - c, yy - c
    r = np.hypot(dx, dy) + (fbm(3, 3, seed) - 0.5) * 6
    rings = 0.5 + 0.5 * np.sin(r * TAU / 5.4)
    t = 0.6 * rings + 0.25 * fbm(14, 2, seed + 1) + 0.15 * vn(40, 6, seed + 2)
    alb = ramp(nrm(t), cols)
    alb = alb * (1 - 0.25 * sstep(5.5, 3, r))[..., None]
    alb = alb * (1 - 0.18 * (1 - sstep(0.0, 0.1, np.abs(vn(2, 2, seed + 3) - 0.5))) * sstep(3, 12, r))[..., None]
    cheb = np.maximum(np.abs(dx), np.abs(dy))
    bd = sstep(26.5, 28.5, cheb)
    ba = ramp(fbm(10, 3, seed + 4), bark_cols)
    ba = ba * (1 - 0.35 * sstep(30, 31.5, cheb))[..., None]
    if moss:
        mm = sstep(0.55, 0.7, fbm(5, 3, seed + 7)) * bd
        ba = ba * (1 - mm)[..., None] + hexc('#3f7a2a') * mm[..., None]
    alb = alb * (1 - bd)[..., None] + ba * bd[..., None]
    h = rings * 0.35 + bd * 0.5 + 0.2 * fbm(10, 3, seed + 5)
    return rgba(grain(lit(alb, h, 3.0, 1.4), 0.04, seed + 6))


def t_wood_top():
    return wood_top(53, [(0, '#8c6535'), (0.5, '#b48c56'), (1, '#cfa96f')], [(0, '#2e1f0e'), (1, '#5e4326')])


def t_jlog_top():
    return wood_top(63, [(0, '#6a4a28'), (0.5, '#8a6a40'), (1, '#a68458')], [(0, '#251a0e'), (1, '#4e3822')], True)


def planks(seed, cols, boards=4):
    bh = S // boards
    rgb = np.zeros((S, S, 3))
    h = np.zeros((S, S))
    r = np.random.RandomState(seed)
    dots = []
    for i in range(boards):
        y0 = i * bh
        sl = slice(y0, y0 + bh)
        tone = 0.25 + 0.5 * r.rand()
        g1 = vn(3, 14, seed + i * 3)[sl]
        g2 = vn(2, 44, seed + i * 3 + 1)[sl]
        g3 = vn(10, 40, seed + i * 3 + 2)[sl]
        t = np.clip(tone + 0.32 * (g1 - 0.5) + 0.2 * (g2 - 0.5) + 0.1 * (g3 - 0.5), 0, 1)
        rgb[sl] = ramp(t, cols)
        h[sl] = 0.5 + 0.25 * (g2 - 0.5) + 0.2 * (g1 - 0.5)
        rgb[y0, :] *= 0.55
        h[y0, :] = 0.0
        rgb[y0 + 1, :] *= 1.1
        jx = int(r.rand() * S)
        rgb[sl, jx] *= 0.55
        h[sl, jx] = 0.0
        rgb[sl, (jx + 1) % S] *= 1.08
        dots.append((jx, y0 + bh // 2))
    out = lit(rgb, h, 3.5, 1.2)
    for jx, jy in dots:
        for ddx in (-6, 6):
            cx = (jx + ddx) % S
            cov = tdisc(cx, jy, 1.2)
            out = paint(out, cov, '#3a2a18')
            out = paint(out, tdisc(cx - 0.5, jy - 0.5, 0.5) * 0.7, '#b9a27c')
    return rgba(grain(out, 0.03, seed + 40))


def t_planks():
    return planks(81, [(0, '#855c32'), (0.5, '#a07845'), (1, '#bc9760')])


def t_darkplanks():
    return planks(83, [(0, '#33291a'), (0.5, '#4e4026'), (1, '#6a5a38')])


# ---------- masonry ----------
def bricks(seed, rows, bw, cols, mortar, crack=0.0, moss=0.0, edge=1.0):
    bh = S // rows
    nx = S // bw
    r = np.random.RandomState(seed)
    rgb = hexc(mortar) * (0.88 + 0.24 * vn(32, 32, seed + 90))[..., None]
    h = np.zeros((S, S))
    bn = fbm(8, 4, seed + 1)
    gr = vn(48, 48, seed + 2)
    fine = vn(20, 20, seed + 3)
    for j in range(rows):
        off = (bw // 2) if j % 2 else 0
        for i in range(nx):
            x0 = i * bw + off
            y0 = j * bh
            tone = r.rand()
            X = (np.arange(x0 + 2, x0 + bw)) % S
            Y = np.arange(y0 + 2, y0 + bh)
            ix, iy = np.meshgrid(X, Y)
            t = np.clip(0.55 * tone + 0.3 * (bn[iy, ix]) + 0.25 * (fine[iy, ix] - 0.5) + 0.12 * (gr[iy, ix] - 0.5), 0, 1)
            rgb[iy, ix] = ramp(t, cols)
            lx = np.arange(bw - 2)[None, :]
            ly = np.arange(bh - 2)[:, None]
            de = np.minimum(np.minimum(lx, bw - 3 - lx), np.minimum(ly, bh - 3 - ly))
            h[iy, ix] = np.clip(de / (2.2 * edge), 0, 1) * 0.8 + 0.2 * bn[iy, ix]
    out = lit(rgb, h, 5.0, 1.5, 2.0)
    if crack:
        f1, f2, _, _ = worley(5, seed + 7)
        c = (1 - sstep(0.0, 0.05, f2 - f1)) * sstep(0.6, 0.72, vn(4, 4, seed + 8)) * (h > 0.1)
        out = out * (1 - crack * c)[..., None]
    if moss:
        mm = sstep(0.6, 0.72, fbm(4, 3, seed + 12)) * (0.4 + 0.6 * vn(24, 24, seed + 13))
        mc = ramp(vn(24, 24, seed + 14), [(0, '#2f5e22'), (1, '#5f9a3c')])
        out = out * (1 - mm)[..., None] + mc * mm[..., None] * (0.7 + 0.5 * np.clip(h, 0, 1))[..., None]
    return rgba(grain(out, 0.035, seed + 20))


def t_bricks():
    return bricks(101, 8, 16, [(0, '#8e3626'), (0.5, '#a84a38'), (1, '#c46a52')], '#b6ae9f')


def t_stonebricks():
    return bricks(111, 4, 32, [(0, '#6c6c72'), (0.5, '#86868d'), (1, '#a1a1a8')], '#46464b', crack=0.6, edge=1.6)


def t_sandbrick():
    return bricks(121, 4, 32, [(0, '#d2c28c'), (0.5, '#e4d6a2'), (1, '#f2e8bc')], '#b4a270', crack=0.3, edge=1.6)


def t_cobble():
    f1, f2, v, _ = worley(5, 131, jit=0.85)
    gap = sstep(0.0, 0.2, f2 - f1)
    col = ramp(v * 0.7 + 0.3 * fbm(10, 3, 132), [(0, '#4a4a50'), (0.5, '#66666c'), (1, '#85858b')])
    col = col * (1 + 0.14 * (vn(30, 30, 133) - 0.5))[..., None]
    alb = hexc('#2f2f33') * (1 - gap)[..., None] + col * gap[..., None]
    h = np.clip((f2 - f1) * 1.7, 0, 1) ** 0.7 + 0.1 * fbm(8, 3, 134)
    return rgba(grain(lit(alb, h, 4.5, 2.0), 0.04, 135)), alb, h, gap


def t_mosscobble():
    _, alb, h, gap = t_cobble()
    mm = sstep(0.5, 0.68, fbm(4, 4, 141)) * (0.45 + 0.55 * vn(20, 20, 142))
    mc = ramp(vn(26, 26, 143), [(0, '#2c5a20'), (0.5, '#4a8a30'), (1, '#74b048')])
    alb2 = alb * (1 - mm)[..., None] + mc * mm[..., None]
    h2 = h + 0.25 * mm
    return rgba(grain(lit(alb2, h2, 4.5, 2.0), 0.04, 144))


def t_marble():
    n = fbm(3, 4, 161)
    v1 = 1 - sstep(0.0, 0.05, np.abs(n - 0.5))
    n2 = fbm(5, 4, 162)
    v2 = (1 - sstep(0.0, 0.03, np.abs(n2 - 0.5))) * 0.55
    alb = ramp(fbm(4, 3, 163), [(0, '#e0dfe9'), (1, '#f8f8fc')])
    vc = ramp(fbm(6, 2, 164), [(0, '#7d7f94'), (1, '#a9abbc')])
    v = np.clip(v1 + v2, 0, 1)
    alb = alb * (1 - v)[..., None] + vc * v[..., None]
    return rgba(grain(lit(alb, fbm(6, 3, 165) * 0.3, 1.5, 0.5), 0.02, 166))


def t_sandstone_side():
    warp = (fbm(3, 3, 181, fy=2) - 0.5) * 6
    band = 0.5 + 0.5 * np.sin((yy + warp) * TAU * 7 / S)
    ln = 1 - sstep(0.0, 0.16, band)
    t = 0.5 * vn(2, 14, 182) + 0.35 * band + 0.15 * fbm(10, 3, 183)
    alb = ramp(nrm(t), [(0, '#bba978'), (0.5, '#cdbf8c'), (1, '#e0d3a0')])
    alb = alb * (1 - 0.3 * ln)[..., None] * (1 + 0.1 * (vn(40, 40, 184) - 0.5))[..., None]
    return rgba(grain(lit(alb, band * 0.5 + 0.2 * fbm(8, 3, 185) - 0.4 * ln, 3.0, 1.2), 0.04, 186))


def t_sandstone_top():
    n = nrm(fbm(6, 4, 191))
    alb = ramp(n, [(0, '#cabc8a'), (0.5, '#dacd9c'), (1, '#eadfb0')])
    pit = (vn(38, 38, 192) > 0.85).astype(float)
    alb = alb * (1 - 0.15 * pit)[..., None]
    return rgba(grain(lit(alb, n * 0.4 - 0.1 * pit, 2.0, 1.0), 0.05, 193))


def t_glow():
    f1, f2, v, _ = worley(5, 121, jit=0.9)
    cell = ramp(v, [(0, '#d08c1c'), (0.5, '#f4bc3c'), (1, '#ffdc6e')])
    edge = sstep(0.0, 0.2, f2 - f1)
    alb = hexc('#8c500a') * (1 - edge)[..., None] + cell * edge[..., None]
    core = 1 - sstep(0.0, 0.35, f1)
    alb = alb + (core * 70)[..., None] * np.array([1.0, 0.95, 0.6])
    sp = (np.random.RandomState(122).rand(S, S) > 0.985).astype(float)
    alb = alb + (sp * 80)[..., None]
    return rgba(lit(alb, (1 - f1) * 0.6 + edge * 0.3, 2.5, 0.8))


def t_amber():
    n = fbm(3, 3, 251)
    alb = ramp(n, [(0, '#b4600c'), (0.5, '#e48e1e'), (1, '#ffc450')])
    st = 1 - sstep(0.0, 0.07, np.abs(vn(3, 3, 252) - 0.5))
    alb = alb + (st * 45)[..., None] * np.array([1.0, 0.8, 0.4])
    bub = np.zeros((S, S))
    r = np.random.RandomState(253)
    for _ in range(7):
        cx, cy = 6 + r.rand() * 52, 6 + r.rand() * 52
        rad = 1.2 + r.rand() * 2.2
        alb = paint(alb, disc(cx, cy, rad) * 0.5, '#ffe9a8')
        alb = paint(alb, disc(cx - rad * 0.3, cy - rad * 0.3, rad * 0.4) * 0.8, '#fffbe0')
    bug = ell(38, 38, 6, 2.6, 0.5)
    alb = paint(alb, ell(34, 33, 7, 3, -0.7) * 0.55, '#ffe9b0')
    alb = paint(alb, ell(42, 33, 7, 3, 0.8) * 0.55, '#ffe9b0')
    alb = paint(alb, bug, '#2e1708')
    alb = paint(alb, disc(31, 41, 2.2), '#2e1708')
    alb = paint(alb, seg(41, 41, 47, 46, 0.9) * 0.9, '#2e1708')
    alb = paint(alb, seg(37, 41, 39, 48, 0.9) * 0.9, '#2e1708')
    return rgba(lit(alb, n * 0.6, 2.0, 0.8))


def t_ice():
    n = nrm(fbm(3, 4, 81))
    alb = ramp(n, [(0, '#7ebde6'), (0.5, '#a8dcf6'), (1, '#d8f2fd')])
    f1, f2, _, _ = worley(4, 82)
    cr = (1 - sstep(0.0, 0.06, f2 - f1)) * sstep(0.35, 0.55, vn(5, 5, 83))
    alb = alb + (cr * 70)[..., None]
    fr = 0.5 + 0.5 * np.sin(TAU * (xx - yy) / S * 3 + 3 * fbm(3, 3, 84))
    alb = alb + (sstep(0.85, 1.0, fr) * 22)[..., None]
    r = np.random.RandomState(85)
    for _ in range(6):
        cx, cy, rad = r.rand() * S, r.rand() * S, 1.0 + r.rand() * 1.8
        alb = paint(alb, tdisc(cx, cy, rad) * 0.45, '#eefaff')
    return rgba(lit(alb, n * 0.5 - cr * 0.2, 2.0, 0.8), 215)


def t_water():
    f1, f2, _, _ = worley(5, 61)
    caus = 1 - sstep(0.0, 0.35, f2 - f1)
    n = fbm(4, 3, 62)
    alb = ramp(n, [(0, '#1f55b8'), (0.5, '#2f6fd6'), (1, '#4a8ee8')])
    alb = alb + (caus * 55)[..., None]
    return rgba(alb, 205)


def t_glass():
    rgb = np.ones((S, S, 3)) * hexc('#cfe9f2')
    a = np.full((S, S), 38.0)
    m = np.minimum(np.minimum(xx, yy), np.minimum(S - 1 - xx, S - 1 - yy))
    fr = m < 3
    rgb[fr] = hexc('#e8f6fb')
    rgb[m == 0] = hexc('#ffffff')
    rgb[m == 2] = hexc('#9fcadb')
    a[fr] = 238
    pane = m >= 3
    for c, w in ((46, 2.6), (58, 1.0)):
        sk = (np.abs((xx + yy) - c) < w) & pane
        rgb[sk] = hexc('#f4fcff')
        a[sk] = 200
    sh = (m == 3)
    rgb[sh] = hexc('#a9d3e1')
    a[sh] = 70
    return rgba(rgb, a)


def t_cactus_side():
    ph = xx / S * 4 * TAU
    rib = 0.5 + 0.5 * np.cos(ph)
    t = 0.2 + 0.55 * rib ** 0.8 + 0.2 * fbm(12, 3, 261, fy=6)
    alb = ramp(np.clip(t, 0, 1), [(0, '#0e4020'), (0.45, '#1c6e2e'), (1, '#3a9440')])
    h = rib ** 0.8 * 0.8 + 0.1 * fbm(10, 3, 262)
    out = lit(alb, h, 4.0, 1.5)
    for i in range(4):
        for j in range(8):
            cx = i * 16
            cy = j * 8 + (4 if i % 2 else 0)
            for (ax, ay, bx, by) in ((-2.2, -2.2, 2.2, 2.2), (-2.2, 2.2, 2.2, -2.2), (0, -3, 0, 3)):
                out = paint(out, tseg(cx, cy, ax, ay, bx, by, 0.9) * 0.9, '#efe6b4')
            out = paint(out, tdisc(cx, cy, 1.0), '#6a5530')
    return rgba(grain(out, 0.03, 263))


def t_cactus_top():
    c = (S - 1) / 2
    dx, dy = xx - c, yy - c
    r = np.hypot(dx, dy)
    th = np.arctan2(dy, dx)
    rad = 0.5 + 0.5 * np.cos(th * 8)
    cheb = np.maximum(np.abs(dx), np.abs(dy))
    t = 0.35 + 0.3 * rad * sstep(4, 24, r) + 0.2 * fbm(8, 3, 271)
    alb = ramp(np.clip(t, 0, 1), [(0, '#1d6a2e'), (0.5, '#3a9a46'), (1, '#6cc25a')])
    alb = alb * (1 - 0.3 * sstep(20, 27, cheb))[..., None]
    alb = paint(alb, aa(r - 4.5) * 0 + (1 - sstep(3, 5, r)), '#c2e08e')
    bd = sstep(27, 28.5, cheb)
    alb = alb * (1 - bd)[..., None] + (hexc('#14582a') * (0.85 + 0.3 * vn(12, 12, 272))[..., None]) * bd[..., None]
    out = lit(alb, rad * 0.4 + (1 - bd) * 0.3, 3.0, 1.2)
    for k in range(8):
        a = k * TAU / 8 + TAU / 16
        out = paint(out, disc(c + np.cos(a) * 21, c + np.sin(a) * 21, 1.3), '#efe6b4')
    return rgba(grain(out, 0.03, 273))


def t_wool(col, seed, dark=False):
    base = hexc(col)
    pat = 0.5 + 0.25 * np.sin(xx * TAU / 4) + 0.25 * np.sin(yy * TAU / 4 + (xx // 4) * 1.3)
    r = np.random.RandomState(seed)
    fib = np.zeros((S, S))
    n = 260
    sx, sy = r.rand(n) * S, r.rand(n) * S
    ang = r.rand(n) * TAU
    amt = r.choice([-1.0, 1.0], n)
    for s in range(7):
        px = (sx + np.cos(ang) * s).astype(int) % S
        py = (sy + np.sin(ang) * s).astype(int) % S
        np.add.at(fib, (py, px), amt * (1 - s / 8.0))
    fib = blur(fib, 0.55)
    fib = fib / (np.abs(fib).max() + 1e-9)
    k = 0.30 if not dark else 0.55
    f = 0.80 + 0.28 * pat + k * 0.22 * fib + 0.08 * (fbm(6, 3, seed + 3) - 0.5)
    alb = base * (f * (1.0 if dark else 1.1))[..., None]
    if dark:
        alb = alb + (np.clip(fib, 0, 1) * 18 + pat * 8)[..., None]
    return rgba(lit(alb, pat * 0.5 + fib * 0.3, 2.0, 1.2), 255)


# ---------- cut-out foliage ----------
def leaves_tile(seed, count, la, lb, cols, bg, hole_pct, round_=0.7):
    r = np.random.RandomState(seed)
    bgn = fbm(5, 3, seed + 3)
    cov = (bgn > np.percentile(bgn, hole_pct)).astype(float)
    rgb = hexc(bg) * (0.8 + 0.4 * vn(16, 16, seed + 4))[..., None]
    h = 0.1 * np.ones((S, S))
    for i in range(count):
        cx, cy = r.rand() * S, r.rand() * S
        ang = r.rand() * TAU
        a = la * (0.8 + 0.4 * r.rand())
        b = lb * (0.8 + 0.4 * r.rand())
        dx, dy = tw(xx - cx), tw(yy - cy)
        c, s = np.cos(ang), np.sin(ang)
        u = dx * c + dy * s
        v = -dx * s + dy * c
        un = u / a
        wid = b * np.clip(1 - un * un, 0, 1) ** round_ + 1e-6
        m = (np.abs(un) < 1) & (np.abs(v) < wid)
        t0 = 0.15 + 0.7 * r.rand()
        t = np.clip(t0 * 0.8 + 0.25 * (0.5 - 0.5 * v / wid) + 0.08 * un, 0, 1)
        col = ramp(t, cols)
        rib = (np.abs(v) < 0.55) & (un > -0.8)
        col = col * np.where(rib, 0.78, 1.0)[..., None]
        rgb[m] = col[m]
        cov[m] = 1
        h[m] = 0.3 + 0.5 * i / count + 0.2 * (1 - (v[m] / wid[m]) ** 2)
    out = lit(rgb, h, 3.0, 1.6, 2.0)
    return cutout(grain(out, 0.04, seed + 9), cov)


def t_leaves():
    return leaves_tile(401, 38, 9.5, 4.2, [(0, '#3a7428'), (0.5, '#62a83a'), (1, '#94d052')], '#1f4a18', 36)


def t_jleaves():
    return leaves_tile(411, 26, 13, 5.8, [(0, '#2a7a26'), (0.5, '#46aa38'), (1, '#80d650')], '#16501a', 26)


def t_spruce():
    r = np.random.RandomState(421)
    bgn = fbm(6, 3, 422)
    cov = (bgn > np.percentile(bgn, 9)).astype(float)
    rgb = hexc('#17361f') * (0.8 + 0.4 * vn(16, 16, 423))[..., None]
    h = 0.1 * np.ones((S, S))
    cols = [(0, '#1a4126'), (0.5, '#2c6a3a'), (1, '#4c9254')]
    for layer in range(3):
        for i in range(75):
            cx, cy = r.rand() * S, r.rand() * S
            ang = (r.rand() - 0.5) * 1.3 + (1.2 if r.rand() > 0.5 else -1.2) + 0.2
            L = 7 + r.rand() * 6
            m = tseg(cx, cy, 0, 0, np.cos(ang) * L, np.sin(ang) * L, 1.9)
            t = 0.2 + 0.7 * r.rand()
            rgb = paint(rgb, m, ramp(np.array(t), cols))
            cov = np.maximum(cov, m)
            h = np.where(m > 0.5, 0.3 + layer * 0.25 + 0.2 * r.rand(), h)
    out = lit(rgb, h, 3.5, 1.5, 1.5)
    return cutout(grain(out, 0.04, 424), cov)


def blades(seed, n, cols, hmin, hmax, w0, lean, base_rgb):
    r = np.random.RandomState(seed)
    rgb = np.ones((S, S, 3)) * hexc(base_rgb)
    cov = np.zeros((S, S))
    hh = np.zeros((S, S))
    order = sorted(range(n), key=lambda _: r.rand())
    for bi in order:
        bx = 6 + r.rand() * (S - 12)
        H = (hmin + (hmax - hmin) * r.rand()) * S
        ln = (r.rand() - 0.5) * 2 * lean * S
        cb = np.zeros((S, S))
        tb = np.zeros((S, S))
        for t in np.linspace(0, 1, 70):
            px = bx + ln * t * t
            py = S - 1.5 - t * H
            rad = w0 * (1 - t) ** 0.75 * 0.5 + 0.45
            m = disc(px, py, rad)
            up = m > cb
            cb = np.where(up, m, cb)
            tb = np.where(up, t, tb)
        tone = 0.15 + 0.85 * r.rand()
        col = ramp(np.clip(tb * 0.75 + tone * 0.3, 0, 1), cols)
        top = cb > 0.0
        rgb = np.where(top[..., None], rgb * (1 - cb[..., None]) + col * cb[..., None], rgb)
        cov = np.maximum(cov, cb)
        hh = np.where(cb > 0.4, 0.4 + 0.6 * r.rand() * 0.4 + 0.3 * (S - yy) / S, hh)
    return rgb, cov, hh


def t_tallgrass():
    rgb, cov, h = blades(441, 9, [(0, '#1c4c12'), (0.5, '#2f7a1e'), (1, '#5aaa34')], 0.45, 0.9, 3.4, 0.12, '#1c4c12')
    out = lit(rgb, blur(cov, 0.8) * 0.5 + h * 0.5, 2.5, 1.0)
    return cutout(out, cov)


def t_drygrass():
    rgb, cov, h = blades(461, 9, [(0, '#40361a'), (0.5, '#6a5c2a'), (1, '#9a8640')], 0.4, 0.86, 3.4, 0.16, '#40361a')
    out = lit(rgb, blur(cov, 0.8) * 0.5 + h * 0.5, 2.5, 1.0)
    return cutout(out, cov)


def stem_and_leaves(cov_rgb, stem_pts, leaf_specs, w=3.0):
    rgb, cov = cov_rgb
    gc = [(0, '#1f5a1c'), (0.5, '#3a8a2e'), (1, '#6cba48')]
    for (x0, y0, x1, y1) in zip(stem_pts[:-1, 0], stem_pts[:-1, 1], stem_pts[1:, 0], stem_pts[1:, 1]):
        m = seg(x0, y0, x1, y1, w)
        rgb = paint(rgb, m, '#2f7a2a')
        rgb = paint(rgb, seg(x0 - 0.7, y0, x1 - 0.7, y1, 1.0) * 0.8, '#4c9a3c')
        cov = np.maximum(cov, m)
    for (cx, cy, rx, ry, ang) in leaf_specs:
        m = ell(cx, cy, rx, ry, ang)
        rgb = paint(rgb, m, '#2f7e2c')
        rgb = paint(rgb, ell(cx - 0.8, cy - 0.8, rx * 0.8, ry * 0.5, ang) * 0.7, '#58a840')
        rgb = paint(rgb, seg(cx - np.cos(ang) * rx, cy - np.sin(ang) * rx, cx + np.cos(ang) * rx, cy + np.sin(ang) * rx, 0.8) * 0.8, '#1f5a1c')
        cov = np.maximum(cov, m)
    return rgb, cov


def t_rose():
    rgb = np.ones((S, S, 3)) * hexc('#1f5a1c')
    cov = np.zeros((S, S))
    ts = np.linspace(0, 1, 16)
    pts = np.stack([32 + 3 * np.sin(ts * 2.4), 62 - ts * 40], 1)
    rgb, cov = stem_and_leaves((rgb, cov), pts, [(23, 47, 8, 3.2, -0.55), (42, 40, 8, 3.2, 0.55), (25, 55, 6, 2.6, -0.4)])
    cx, cy = 32 + 3 * np.sin(2.4), 21
    rgb = paint(rgb, ell(cx, cy + 7, 6, 3, 0) , '#2f7e2c'); cov = np.maximum(cov, ell(cx, cy + 7, 6, 3, 0))
    for ring, (rad, nn, col, rx, ry) in enumerate([(8, 6, '#8e1018', 6.5, 5.5), (5.2, 5, '#c41f2a', 5.5, 4.6), (2.6, 4, '#e83a44', 4.2, 3.5)]):
        for k in range(nn):
            a = k * TAU / nn + ring * 0.5
            px, py = cx + np.cos(a) * rad, cy + np.sin(a) * rad * 0.9
            m = ell(px, py, rx, ry, a)
            rgb = paint(rgb, m, col)
            rgb = paint(rgb, ell(px - np.cos(a) * 1.3 - 0.6, py - np.sin(a) * 1.2 - 0.6, rx * 0.6, ry * 0.5, a) * 0.5, '#ff7a80')
            rgb = paint(rgb, aa(np.abs(np.hypot((xx - px) / rx, (yy - py) / ry) - 1) * min(rx, ry), 0.8) * 0.35, '#4a0408')
            cov = np.maximum(cov, m)
    rgb = paint(rgb, disc(cx, cy, 1.6) * 0.9, '#5a060c')
    return cutout(grain(rgb, 0.03, 481), cov)


def t_daisy():
    rgb = np.ones((S, S, 3)) * hexc('#1f5a1c')
    cov = np.zeros((S, S))
    ts = np.linspace(0, 1, 16)
    pts = np.stack([32 - 2 * np.sin(ts * 2.2), 62 - ts * 40], 1)
    rgb, cov = stem_and_leaves((rgb, cov), pts, [(24, 48, 8, 3.0, -0.6), (41, 42, 7, 3.0, 0.6)], 2.6)
    cx, cy = 32 - 2 * np.sin(2.2), 21
    for k in range(10):
        a = k * TAU / 10
        px, py = cx + np.cos(a) * 8, cy + np.sin(a) * 8
        m = ell(px, py, 5.2, 2.7, a)
        rgb = paint(rgb, m, '#f2b810')
        rgb = paint(rgb, ell(px - np.cos(a) * 0.6, py - np.sin(a) * 0.6 - 0.5, 3.6, 1.2, a) * 0.7, '#ffe36a')
        rgb = paint(rgb, seg(px - np.cos(a) * 4, py - np.sin(a) * 4, px + np.cos(a) * 4, py + np.sin(a) * 4, 0.5) * 0.25, '#a86a00')
        cov = np.maximum(cov, m)
    m = disc(cx, cy, 5.2)
    rgb = paint(rgb, m, '#c47a08')
    rgb = paint(rgb, disc(cx - 0.8, cy - 0.8, 3.6) * 0.9, '#e89a14')
    rgb = paint(rgb, disc(cx - 1.6, cy - 1.6, 1.5) * 0.8, '#ffd060')
    cov = np.maximum(cov, m)
    return cutout(grain(rgb, 0.03, 491), cov)


def t_fern():
    rgb = np.ones((S, S, 3)) * hexc('#1c5a20')
    cov = np.zeros((S, S))
    cols = [(0, '#103a14'), (0.5, '#27702a'), (1, '#52a438')]
    for fi, (ang, L) in enumerate([(-1.05, 40), (-0.55, 48), (0.0, 54), (0.55, 48), (1.05, 40)]):
        bx, by = 32, 62
        for t in np.linspace(0.08, 1, 26):
            a = -np.pi / 2 + ang * (0.6 + 0.4 * t)
            px = bx + np.sin(ang) * L * t * 0.9 + 3 * ang * t * t
            py = by - np.cos(ang) * L * t * 0.95
            m = disc(px, py, 1.3 * (1 - t * 0.4))
            rgb = paint(rgb, m, ramp(np.array(t * 0.6 + 0.2), cols))
            cov = np.maximum(cov, m)
            if t > 0.18 and int(t * 100) % 2 == 0:
                ll = 9 * (1 - t) ** 0.7 + 1.5
                for sd in (-1, 1):
                    la = -np.pi / 2 + ang * 0.9 + sd * 1.15
                    ex, ey = px + np.cos(la) * ll, py + np.sin(la) * ll
                    m2 = seg(px, py, ex, ey, 2.2 * (1 - t * 0.5))
                    rgb = paint(rgb, m2, ramp(np.array(0.3 + 0.6 * t + 0.1 * (sd + 1) * 0.5), cols))
                    cov = np.maximum(cov, m2)
    out = lit(rgb, blur(cov, 0.8), 2.5, 1.0)
    return cutout(out, cov)


def t_mushroom():
    rgb = np.ones((S, S, 3)) * hexc('#7a1a18')
    cov = np.zeros((S, S))

    def one(cx, cy, cw, ch, sw, sh):
        nonlocal rgb, cov
        stem = (np.abs(xx - cx) < sw * (1 + 0.25 * (yy - cy) / sh)) & (yy >= cy) & (yy < cy + sh)
        sc = np.clip(1 - np.abs(xx - cx) / (sw * 1.3), 0, 1)
        scol = ramp(0.35 + 0.5 * sc + 0.1 * (xx - cx) / sw * -1, [(0, '#b8a888'), (0.5, '#e2d8bc'), (1, '#f6efdc')])
        rgb = np.where(stem[..., None], scol, rgb)
        cov = np.maximum(cov, stem.astype(float))
        under = ell(cx, cy + 0.5, cw, ch * 0.3)
        rgb = paint(rgb, under, '#e6d6a8')
        cov = np.maximum(cov, under)
        cap = ell(cx, cy, cw, ch) * (yy <= cy + 0.5)
        d = np.hypot((xx - cx) / cw, (yy - cy) / ch)
        cc = ramp(np.clip(0.75 - d * 0.4 + 0.35 * (-(xx - cx) / cw) * 0.5 + 0.35 * (-(yy - cy) / ch) * 0.5, 0, 1),
                  [(0, '#7a1214'), (0.5, '#c4262a'), (1, '#f0504a')])
        rgb = paint(rgb, cap, cc)
        rgb = paint(rgb, cap * aa(d * min(cw, ch) - min(cw, ch) * 0.98, 1.2) * 0.4, '#3a0608')
        cov = np.maximum(cov, cap)
        for (sx, sy, sr) in ((-0.45, -0.35, 0.2), (0.1, -0.6, 0.22), (0.5, -0.3, 0.18), (-0.1, -0.2, 0.14), (0.28, -0.08, 0.13), (-0.62, -0.08, 0.12)):
            px, py = cx + sx * cw, cy + sy * ch
            if np.hypot(sx, sy) < 0.8:
                m = ell(px, py, sr * cw, sr * ch * 1.1) * cap
                rgb = paint(rgb, m, '#f8f4ea')
                rgb = paint(rgb, ell(px + 0.6, py + 0.6, sr * cw * 0.8, sr * ch * 0.8) * m * 0.3, '#b8a8a0')

    one(18, 52, 8, 6.5, 2.6, 10)
    one(36, 36, 17, 13, 4.4, 26)
    return cutout(grain(rgb, 0.03, 471), cov)


def t_fossil():
    a, h = stone_base()
    cx, cy = 24, 40
    dx, dy = xx - cx, yy - cy
    r = np.hypot(dx, dy)
    th = np.arctan2(dy, dx)
    ph = (r / 5.0 - th / TAU) % 1.0
    shell = (r < 17) & (r > 1.0)
    band = 0.5 + 0.5 * np.cos(ph * TAU)
    sc = ramp(0.3 + 0.55 * band, [(0, '#8d806a'), (0.5, '#cdbfa2'), (1, '#f0e6cc')])
    rib = 0.5 + 0.5 * np.cos(th * 18 + r * 0.8)
    sc = sc * (0.88 + 0.12 * rib)[..., None]
    sm = aa(r - 17, 0.9) * (r > 1.0)
    alb = a * (1 - 0.5 * shift(blur(sm, 1.5), 2, 2) * (1 - sm))[..., None]
    alb = alb * (1 - sm[..., None]) + sc * sm[..., None]
    hh = h * 0.4 * (1 - sm) + sm * (0.6 + 0.3 * band)
    bone = seg(36, 20, 56, 8, 3.2)
    for (ex, ey) in ((36, 20), (56, 8)):
        for o in (-1.6, 1.6):
            bone = np.maximum(bone, disc(ex + 0.5 * o, ey + o * 0.9, 2.5))
    alb = alb * (1 - 0.5 * shift(blur(bone, 1.3), 2, 2) * (1 - bone))[..., None]
    alb = paint(alb, bone, '#ece2c8')
    alb = paint(alb, seg(36, 19, 56, 7, 1.2) * bone * 0.7, '#fffaf0')
    alb = paint(alb, seg(37, 22, 57, 10, 1.0) * bone * 0.5, '#a89a7c')
    hh = hh + bone * 0.7
    rib2 = seg(30, 58, 52, 48, 2.6)
    alb = paint(alb, rib2, '#d8ccb0')
    alb = paint(alb, seg(30, 57, 52, 47, 0.9) * rib2 * 0.6, '#f6eed8')
    hh = hh + rib2 * 0.5
    return rgba(grain(lit(alb, hh, 4.0, 1.8), 0.03, 505))


# =====================================================================
#  CREATURES (tiles 64..105)
# =====================================================================
def strokes(seed, count, lmin, lmax, ang0, spread):
    r = np.random.RandomState(seed)
    fib = np.zeros((S, S))
    sx, sy = r.rand(count) * S, r.rand(count) * S
    ang = ang0 + (r.rand(count) - 0.5) * spread
    L = r.randint(lmin, lmax + 1, count)
    amt = r.choice([-1.0, 1.0], count) * (0.5 + 0.5 * r.rand(count))
    for s in range(lmax):
        ok = s < L
        px = (sx + np.cos(ang) * s).astype(int) % S
        py = (sy + np.sin(ang) * s).astype(int) % S
        np.add.at(fib, (py[ok], px[ok]), amt[ok] * (1 - 0.5 * s / lmax))
    fib = blur(fib, 0.5)
    return fib / (np.abs(fib).max() + 1e-9)


def fur(cols, seed, hair=0.16, count=900, lmin=3, lmax=6, mott=0.55, ang0=np.pi / 2, spread=0.5, bk=2.0):
    n = nrm(fbm(5, 4, seed))
    m = vn(7, 7, seed + 1)
    t = 0.5 * (1 - mott) + mott * (0.6 * n + 0.4 * m)
    alb = ramp(np.clip(t, 0, 1), cols)
    fib = strokes(seed + 2, count, lmin, lmax, ang0, spread)
    alb = alb * (1 + hair * fib)[..., None]
    return grain(lit(alb, n * 0.3 + fib * 0.5, bk, 1.0), 0.02, seed + 3)


def scales(cols, n, seed, stripes=0, stripe_amt=0.4, stripe_col='#241208', blotch=None, bk=3.2, jit=0.7, wrinkle=0.0):
    f1, f2, v, _ = worley(n, seed, jit=jit)
    dome = np.clip(1 - f1 / 0.75, 0, 1)
    t = 0.5 * v + 0.5 * nrm(fbm(4, 3, seed + 1))
    alb = ramp(np.clip(t, 0, 1), cols)
    gap = sstep(0.0, 0.14, f2 - f1)
    alb = alb * (0.6 + 0.4 * gap)[..., None]
    if stripes:
        st = sstep(0.58, 0.78, 0.5 + 0.5 * np.sin(xx * TAU * stripes / S + 3 * fbm(3, 3, seed + 5)))
        alb = alb * (1 - stripe_amt * st)[..., None] + hexc(stripe_col) * (stripe_amt * 0.35 * st)[..., None]
    if blotch:
        bl = sstep(0.52, 0.62, fbm(3, 3, seed + 6))
        alb = alb * (1 - 0.7 * bl)[..., None] + hexc(blotch) * (0.7 * bl)[..., None]
    h = dome ** 0.7 + wrinkle * fbm(5, 3, seed + 7)
    return grain(lit(alb, h, bk, 1.5), 0.025, seed + 8)


def eye(rgb, cx, cy, r, iris, pupil='round', sclera=None, ry=None, hl=True, ang=0.0):
    ry = r if ry is None else ry
    rgb = rgb * (1 - 0.32 * ell(cx, cy, r * 1.55, ry * 1.55, ang))[..., None]
    if sclera:
        rgb = paint(rgb, ell(cx, cy, r * 1.22, ry * 1.12, ang), sclera)
    rgb = paint(rgb, ell(cx, cy, r, ry, ang), hexc(iris) * 0.6)
    rgb = paint(rgb, ell(cx, cy + ry * 0.08, r * 0.82, ry * 0.82, ang), iris)
    if pupil == 'round':
        rgb = paint(rgb, ell(cx, cy, r * 0.46, ry * 0.5, ang), '#0c0806')
    elif pupil == 'slit':
        rgb = paint(rgb, ell(cx, cy, max(r * 0.2, 0.9), ry * 0.95, ang), '#0c0806')
    elif pupil == 'bar':
        rgb = paint(rgb, ell(cx, cy, r * 0.8, max(ry * 0.28, 1.0), ang), '#0c0806')
    if hl:
        rgb = paint(rgb, disc(cx - r * 0.35, cy - ry * 0.38, max(r * 0.2, 0.8)) * 0.95, '#ffffff')
    return rgb


def nostril(rgb, cx, cy, rx, ry, col='#33161a'):
    rgb = paint(rgb, ell(cx, cy + 1.0, rx * 1.15, ry * 1.1) * 0.25, '#ffffff')
    return paint(rgb, ell(cx, cy, rx, ry), col)


def line(rgb, x0, y0, x1, y1, w, col, a=0.9):
    return paint(rgb, seg(x0, y0, x1, y1, w) * a, col)


def done(rgb):
    return rgba(rgb)


# ---- farm animals ----
def t_pig_skin():
    return done(fur([(0, '#d8737c'), (0.5, '#e8929a'), (1, '#f4b0b4')], 701, hair=0.05, count=500, mott=0.45, bk=1.6))


def t_pig_face():
    rgb = fur([(0, '#d8737c'), (0.5, '#e8929a'), (1, '#f4b0b4')], 701, hair=0.05, count=500, mott=0.45, bk=1.6)
    rgb = paint(rgb, ell(10, 40, 9, 7) * 0.3, '#f06a80')
    rgb = paint(rgb, ell(54, 40, 9, 7) * 0.3, '#f06a80')
    for ex in (18, 46):
        rgb = eye(rgb, ex, 27, 3.6, '#2a1412', 'none')
        rgb = line(rgb, ex - 5, 20, ex + 5, 21.5 if ex < 32 else 18.5, 1.4, '#a8505a', 0.6)
    return done(rgb)


def t_pig_snout():
    rgb = fur([(0, '#c9626c'), (0.5, '#da7d86'), (1, '#ea9aa2')], 711, hair=0.04, count=300, mott=0.4, bk=1.8)
    rgb = paint(rgb, ell(32, 32, 28, 22) * 0.18, '#f4a8b0')
    for nx in (21, 43):
        rgb = nostril(rgb, nx, 32, 4.2, 7.2, '#5e2230')
        rgb = paint(rgb, ell(nx - 1.2, 29, 1.2, 2.4) * 0.2, '#ffffff')
    return done(rgb)


def cow_patches(seed, white='#ecebe8', black='#222020', thr=0.5):
    n = nrm(fbm(3, 3, seed)) + 0.12 * vn(8, 8, seed + 1)
    m = sstep(thr, thr + 0.05, n)
    base = fur([(0, '#d8d6d2'), (0.5, '#ecebe8'), (1, '#fbfaf8')], seed + 2, hair=0.1, mott=0.3)
    dark = fur([(0, '#141212'), (0.5, '#262323'), (1, '#3c3837')], seed + 3, hair=0.2, mott=0.3)
    return base * (1 - m)[..., None] + dark * m[..., None]


def t_cow_skin():
    return done(cow_patches(721))


def t_cow_face():
    rgb = cow_patches(723, thr=0.55)
    rgb = paint(rgb, ell(32, 53, 23, 12), '#d9a3a0')
    rgb = paint(rgb, ell(30, 51, 18, 7) * 0.4, '#f0c4c0')
    for nx in (24, 40):
        rgb = nostril(rgb, nx, 52, 2.6, 3.4, '#6a3038')
    for ex in (14, 50):
        rgb = eye(rgb, ex, 24, 3.6, '#2e2016', 'round', sclera='#e6dcc8')
    return done(rgb)


def t_sheep_wool():
    f1, f2, v, _ = worley(10, 731, jit=0.9)
    dome = np.clip(1 - f1 / 0.8, 0, 1)
    alb = ramp(0.35 * v + 0.65 * dome, [(0, '#cfc9bb'), (0.5, '#ebe7db'), (1, '#fffdf6')])
    return done(grain(lit(alb, dome ** 0.6, 4.2, 1.5), 0.02, 732))


SHEEP_DARK = [(0, '#4c413a'), (0.5, '#6e645d'), (1, '#8e8279')]


def t_sheep_skin():
    return done(fur(SHEEP_DARK, 741, hair=0.12, mott=0.5))


def t_sheep_face():
    rgb = fur(SHEEP_DARK, 741, hair=0.12, mott=0.5)
    rgb = paint(rgb, ell(32, 52, 18, 10) * 0.5, '#9a8f86')
    for ex in (16, 48):
        rgb = eye(rgb, ex, 26, 4.4, '#d8c070', 'bar', ry=3.4)
    for nx in (27, 37):
        rgb = nostril(rgb, nx, 50, 1.8, 2.4, '#241816')
    return done(rgb)


def t_chicken_body():
    row = (yy // 8).astype(int)
    fx = ((xx + 4 * (row % 2)) % 8) - 4
    fy = (yy % 8) - 1.0
    d = np.hypot(fx, fy * 0.9) / 4.6
    n = fbm(5, 3, 751)
    sh = 1 - 0.13 * sstep(0.55, 1.1, d) - 0.04 * (1 - n)
    alb = hexc('#f3f2ef') * sh[..., None]
    alb = alb * (1 + 0.05 * (vn(30, 30, 752) - 0.5))[..., None]
    return done(grain(lit(alb, (1 - d) * 0.6, 2.5, 1.0), 0.015, 753))


def t_chicken_face():
    rgb = t_chicken_body()[..., :3].astype(float)
    rgb = paint(rgb, ell(32, 58, 7, 6) * 0.9, '#cc2424')
    rgb = paint(rgb, ell(30, 56, 4, 2.4) * 0.5, '#ff7a70')
    for ex in (18, 46):
        rgb = eye(rgb, ex, 26, 3.3, '#d89a18', 'round')
    return done(rgb)


def t_beak():
    n = fbm(4, 3, 761)
    ridge = 1 - np.abs(xx - 32) / 32.0
    alb = ramp(np.clip(0.3 + 0.5 * ridge + 0.2 * n, 0, 1), [(0, '#c27a10'), (0.5, '#f0aa26'), (1, '#ffd25c')])
    alb = paint(alb, ell(24, 32, 2.0, 3.0) * 0.8, '#7a4a08')
    alb = paint(alb, ell(40, 32, 2.0, 3.0) * 0.8, '#7a4a08')
    return done(grain(lit(alb, ridge * 0.6, 2.5, 1.0), 0.02, 762))


def t_comb():
    f1, f2, v, _ = worley(5, 771, jit=0.9)
    dome = np.clip(1 - f1 / 0.8, 0, 1)
    alb = ramp(0.3 + 0.5 * dome + 0.2 * v, [(0, '#8c1010'), (0.5, '#d02222'), (1, '#f4605a')])
    return done(grain(lit(alb, dome ** 0.7, 4.0, 1.5), 0.02, 772))


# ---- wild animals ----
RABBIT = [(0, '#7a5a40'), (0.5, '#9c7b5b'), (1, '#baa07e')]


def t_rabbit_fur():
    return done(fur(RABBIT, 781, hair=0.2, count=1100, mott=0.6))


def t_rabbit_face():
    rgb = fur(RABBIT, 781, hair=0.2, count=1100, mott=0.6)
    rgb = paint(rgb, ell(32, 50, 17, 12) * 0.55, '#d0b898')
    for ex in (17, 47):
        rgb = eye(rgb, ex, 25, 4.2, '#2c1a10', 'none')
    rgb = paint(rgb, ell(32, 42, 3.8, 3.0), '#e8949c')
    rgb = paint(rgb, ell(31, 41, 1.6, 1.0) * 0.6, '#ffd4d8')
    for (a, b, c, d) in ((32, 45, 32, 49), (32, 49, 27, 53), (32, 49, 37, 53)):
        rgb = line(rgb, a, b, c, d, 1.1, '#4a3022', 0.8)
    for sx in (13, 17, 47, 51):
        rgb = paint(rgb, disc(sx, 49 + (sx % 3), 0.7) * 0.5, '#3a2418')
    return done(rgb)


def spots(rgb, seed, n=7, thr=0.55, rad=(0.12, 0.28), col='#f2e6d0'):
    f1, f2, v, _ = worley(n, seed, jit=0.8)
    m = (1 - sstep(rad[0], rad[1], f1)) * (v > thr)
    return rgb * (1 - 0.85 * m)[..., None] + hexc(col) * (0.85 * m)[..., None]


DEER = [(0, '#8a5a32'), (0.5, '#b27c4c'), (1, '#cc9a62')]


def t_deer_fur():
    return done(spots(fur(DEER, 791, hair=0.14, mott=0.55), 792))


def t_deer_face():
    rgb = fur(DEER, 791, hair=0.14, mott=0.55)
    rgb = paint(rgb, ell(32, 50, 16, 12) * 0.6, '#dcc08e')
    rgb = paint(rgb, ell(32, 56, 9, 4.4), '#1c1210')
    rgb = paint(rgb, ell(30, 54.6, 4, 1.4) * 0.35, '#ffffff')
    for ex in (16, 48):
        rgb = paint(rgb, ell(ex, 26, 7.0, 5.4) * 0.35, '#e8d0a8')
        rgb = eye(rgb, ex, 26, 4.0, '#2a1a10', 'none')
    return done(rgb)


WOLF = [(0, '#54545c'), (0.5, '#76767c'), (1, '#9c9ca2')]


def t_wolf_fur():
    return done(fur(WOLF, 801, hair=0.24, count=1000, lmin=4, lmax=8, mott=0.6))


def t_wolf_face():
    rgb = fur(WOLF, 801, hair=0.24, count=1000, lmin=4, lmax=8, mott=0.6)
    rgb = paint(rgb, ell(32, 48, 18, 15) * 0.55, '#bcbcc0')
    rgb = paint(rgb, ell(32, 46, 6, 4.2), '#141214')
    rgb = paint(rgb, ell(30, 45, 2.2, 1.2) * 0.5, '#ffffff')
    rgb = line(rgb, 32, 49, 32, 56, 1.3, '#2a2428', 0.8)
    for (ex, s) in ((16, 1), (48, -1)):
        rgb = eye(rgb, ex, 25, 3.8, '#e8a820', 'round', ry=3.0, ang=0.25 * s)
        rgb = line(rgb, ex - 7 * s, 18, ex + 6 * s, 21, 2.2, '#2e2e34', 0.8)
    return done(rgb)


HORSE = [(0, '#5a3519'), (0.5, '#82532d'), (1, '#a46d3c')]


def t_horse_fur():
    return done(fur(HORSE, 811, hair=0.07, count=600, mott=0.4, bk=2.6))


def t_horse_face():
    rgb = fur(HORSE, 811, hair=0.07, count=600, mott=0.4, bk=2.6)
    blaze = np.clip(1 - np.abs(xx - 32 - 2 * np.sin(yy / 12.0)) / 7.0, 0, 1)
    blaze = sstep(0.0, 0.5, blaze)
    rgb = rgb * (1 - blaze)[..., None] + hexc('#f2ede4') * blaze[..., None] * (0.92 + 0.08 * vn(10, 10, 812))[..., None]
    rgb = paint(rgb, ell(32, 56, 24, 9) * 0.55, '#3e2616')
    for nx in (20, 44):
        rgb = nostril(rgb, nx, 54, 3.4, 4.6, '#1e100c')
    for ex in (11, 53):
        rgb = eye(rgb, ex, 26, 3.9, '#2a1a10', 'none')
    return done(rgb)


def t_mane():
    rgb = fur([(0, '#0e0a07'), (0.5, '#1c1510'), (1, '#322922')], 821, hair=0.5, count=1400, lmin=6, lmax=14, mott=0.5, spread=0.2)
    return done(rgb)


def t_horn():
    band = 0.5 + 0.5 * np.sin(yy * TAU * 6 / S + 0.8 * fbm(3, 3, 831))
    sh = 1 - np.abs(xx - 28) / 40.0
    alb = ramp(np.clip(0.25 + 0.45 * sh + 0.3 * band, 0, 1), [(0, '#a89c80'), (0.5, '#d6cbae'), (1, '#f2ead2')])
    return done(grain(lit(alb, band * 0.5 + sh * 0.4, 3.0, 1.0), 0.02, 832))


def t_tail_white():
    return done(fur([(0, '#d6d3cc'), (0.5, '#f1efe9'), (1, '#ffffff')], 841, hair=0.18, count=1000, lmin=5, lmax=10, mott=0.4, spread=0.25))


# ---- dinosaurs ----
def reptile_face(skin, eye_col, ex=16, ey=24, er=4.0, pupil='slit', nostrils=((27, 44), (37, 44)), mouth=True, brow=True):
    rgb = skin
    if brow:
        for (x, s) in ((ex, 1), (64 - ex, -1)):
            rgb = line(rgb, x - 8 * s, ey - 8, x + 7 * s, ey - 4, 2.4, '#1c1a12', 0.55)
    for (x, ang) in ((ex, 0.2), (64 - ex, -0.2)):
        rgb = eye(rgb, x, ey, er, eye_col, pupil, ang=ang)
    for (nx, ny) in nostrils:
        rgb = nostril(rgb, nx, ny, 1.9, 2.5, '#1a1410')
    if mouth:
        rgb = line(rgb, 6, 56, 58, 56, 1.6, '#1a0e0c', 0.8)
        rgb = line(rgb, 6, 57.4, 58, 57.4, 1.0, '#ffffff', 0.12)
    return rgb


COMPY = [(0, '#357a54'), (0.5, '#52a074'), (1, '#7cc89a')]


def t_compy_skin():
    return done(scales(COMPY, 10, 851, stripes=6, stripe_amt=0.3, stripe_col='#14301f'))


def t_compy_face():
    return done(reptile_face(scales(COMPY, 10, 851, stripes=6, stripe_amt=0.3, stripe_col='#14301f'), '#f0d020'))


RAPTOR = [(0, '#8a4a1e'), (0.5, '#b8682c'), (1, '#dc9040')]


def t_raptor_skin():
    return done(scales(RAPTOR, 10, 861, stripes=5, stripe_amt=0.4))


def t_raptor_face():
    return done(reptile_face(scales(RAPTOR, 10, 861, stripes=5, stripe_amt=0.4), '#f6d418', er=4.2))


TREX = [(0, '#3a4a24'), (0.5, '#546634'), (1, '#78904a')]


def t_trex_skin():
    return done(scales(TREX, 9, 871, blotch='#222c14'))


def t_trex_face():
    rgb = scales(TREX, 9, 871, blotch='#222c14')
    rgb = reptile_face(rgb, '#f2d41c', ey=20, er=4.4, nostrils=((27, 36), (37, 36)), mouth=False)
    rgb = paint(rgb, ((yy >= 44) & (yy < 61)).astype(float) * 0.95, '#2e1414')
    for k in range(8):
        cx = 5.5 + k * 7.6
        tri = ((np.abs(xx - cx) < 3.3 * (1 - (yy - 44) / 12.5)) & (yy >= 44) & (yy < 56.5)).astype(float)
        rgb = paint(rgb, tri, '#ece6d0')
        rgb = paint(rgb, tri * (xx < cx) * 0.25, '#ffffff')
        rgb = paint(rgb, tri * (xx > cx + 1) * 0.3, '#8a8470')
    rgb = line(rgb, 2, 44, 62, 44, 1.5, '#1a0c0c', 0.8)
    return done(rgb)


def t_teeth():
    col = (xx // 8).astype(int)
    lx = (xx % 8) / 8.0
    sh = 1 - 0.35 * np.abs(lx - 0.4) * 2
    alb = ramp(np.clip(0.3 + 0.6 * sh - 0.15 * (yy / S), 0, 1), [(0, '#a89f84'), (0.5, '#dfdbc9'), (1, '#f6f2e0')])
    alb = alb * np.where((xx % 8) < 1, 0.55, 1.0)[..., None]
    alb = alb * (1 - 0.35 * sstep(52, 64, yy))[..., None]
    return done(grain(alb, 0.02, 881))


def t_belly():
    band = 0.5 + 0.5 * np.sin(yy * TAU * 8 / S + 0.6 * fbm(4, 3, 891, fy=2))
    n = fbm(6, 3, 892)
    alb = ramp(np.clip(0.3 + 0.35 * band + 0.3 * n, 0, 1), [(0, '#a89868'), (0.5, '#c3b482'), (1, '#dccf9c')])
    alb = alb * (1 - 0.3 * (1 - sstep(0.0, 0.14, band)))[..., None]
    return done(grain(lit(alb, band * 0.5, 2.5, 1.0), 0.03, 893))


TRIC = [(0, '#4c5a44'), (0.5, '#72806a'), (1, '#96a886')]


def t_tric_skin():
    return done(scales(TRIC, 8, 901, wrinkle=0.5, bk=3.5))


def t_tric_face():
    rgb = scales(TRIC, 8, 901, wrinkle=0.5, bk=3.5)
    rgb = reptile_face(rgb, '#e6c428', ey=26, er=4.0, nostrils=((26, 46), (38, 46)))
    for x in (16, 48):
        rgb = paint(rgb, ell(x, 18, 8, 3.2) * 0.35, '#2a3224')
    return done(rgb)


def t_frill():
    cx, cy = 32, 62
    th = np.arctan2(yy - cy, xx - cx)
    r = np.hypot(xx - cx, yy - cy)
    rad = 0.5 + 0.5 * np.cos(th * 16)
    ring = 0.5 + 0.5 * np.sin(r * TAU / 9)
    alb = ramp(np.clip(0.25 + 0.3 * rad + 0.25 * ring + 0.2 * fbm(5, 3, 911), 0, 1), [(0, '#7a3a20'), (0.5, '#ae6138'), (1, '#d68c58')])
    for k in range(13):
        a = np.pi + (k + 0.5) * np.pi / 13
        px, py = cx + np.cos(a) * 41, cy + np.sin(a) * 41
        alb = paint(alb, disc(px, py, 3.0) * (py > -2), '#e8d6b0')
        alb = paint(alb, disc(px - 0.6, py - 0.6, 1.2) * 0.7 * (py > -2), '#fff6e0')
    alb = alb * (1 - 0.35 * sstep(44, 52, r))[..., None]
    return done(grain(lit(alb, rad * 0.5 + ring * 0.3, 3.0, 1.0), 0.025, 912))


BRACH = [(0, '#4f6a68'), (0.5, '#6c8482'), (1, '#8fa8a6')]


def t_brach_skin():
    return done(scales(BRACH, 12, 921, bk=2.8, wrinkle=0.3))


def t_brach_face():
    rgb = scales(BRACH, 12, 921, bk=2.8, wrinkle=0.3)
    rgb = reptile_face(rgb, '#e8c830', ey=20, er=4.2, nostrils=((27, 40), (37, 40)), brow=False)
    return done(rgb)


STEGO = [(0, '#5c5232'), (0.5, '#7c6e42'), (1, '#a0905a')]


def t_stego_skin():
    return done(scales(STEGO, 9, 931, blotch='#2e2818'))


def t_stego_plate():
    cx, cy = 32, 66
    th = np.arctan2(yy - cy, xx - cx)
    r = np.hypot(xx - cx, yy - cy)
    rad = 0.5 + 0.5 * np.cos(th * 11)
    alb = ramp(np.clip(0.25 + 0.4 * rad + 0.25 * (1 - r / 70) + 0.15 * fbm(4, 3, 941, fy=6), 0, 1), [(0, '#8c3a18'), (0.5, '#be5b2c'), (1, '#e48c4c')])
    vein = sstep(0.8, 1.0, rad)
    alb = alb * (1 - 0.25 * vein)[..., None]
    rim = sstep(0, 5, np.minimum(np.minimum(xx, S - 1 - xx), yy))
    alb = alb * (0.6 + 0.4 * rim)[..., None]
    return done(grain(lit(alb, rad * 0.5 + rim * 0.4, 3.0, 1.2), 0.025, 942))


def t_stego_face():
    rgb = scales(STEGO, 9, 931, blotch='#2e2818')
    rgb = reptile_face(rgb, '#d8b830', ey=26, er=3.2, nostrils=((28, 44), (36, 44)), brow=False)
    return done(rgb)


PTERO = [(0, '#684e3e'), (0.5, '#846855'), (1, '#a48a72')]


def t_ptero_skin():
    return done(scales(PTERO, 14, 951, bk=2.0, wrinkle=0.4, jit=0.9))


def t_ptero_face():
    rgb = scales(PTERO, 14, 951, bk=2.0, wrinkle=0.4, jit=0.9)
    rgb = paint(rgb, ell(32, 50, 14, 10) * 0.35, '#c8ae94')
    rgb = reptile_face(rgb, '#e8b020', ey=25, er=3.6, pupil='round', nostrils=((28, 42), (36, 42)), brow=False)
    return done(rgb)


def t_ptero_wing():
    n = fbm(4, 4, 961)
    alb = ramp(0.2 + 0.6 * n + 0.2 * vn(18, 18, 962), [(0, '#86603f'), (0.5, '#a07a5c'), (1, '#c49a78')])
    h = np.zeros((S, S))
    for k, y1 in enumerate((4, 18, 32, 46, 60)):
        m = seg(0, 32, 63, y1, 1.8)
        alb = paint(alb, m * 0.8, '#4e3222')
        alb = paint(alb, seg(0, 31, 63, y1 - 1, 0.7) * 0.25, '#d6b090')
        h = np.maximum(h, m * 0.6)
    alb = alb * (0.78 + 0.22 * sstep(0, 6, np.minimum(yy, S - 1 - yy)))[..., None]
    return done(grain(lit(alb, h + n * 0.2, 3.0, 1.0), 0.02, 963))


def build_creatures():
    return {
        64: t_pig_skin(), 65: t_pig_face(), 66: t_pig_snout(), 67: t_cow_skin(), 68: t_cow_face(),
        69: t_sheep_wool(), 70: t_sheep_face(), 71: t_sheep_skin(), 72: t_chicken_body(), 73: t_chicken_face(),
        74: t_beak(), 75: t_comb(), 76: t_rabbit_fur(), 77: t_rabbit_face(), 78: t_deer_fur(), 79: t_deer_face(),
        80: t_wolf_fur(), 81: t_wolf_face(), 82: t_horse_fur(), 83: t_horse_face(), 84: t_mane(), 85: t_horn(),
        86: t_tail_white(), 87: t_compy_skin(), 88: t_compy_face(), 89: t_raptor_skin(), 90: t_raptor_face(),
        91: t_trex_skin(), 92: t_trex_face(), 93: t_teeth(), 94: t_belly(), 95: t_tric_skin(), 96: t_tric_face(),
        97: t_frill(), 98: t_brach_skin(), 99: t_brach_face(), 100: t_stego_skin(), 101: t_stego_plate(),
        102: t_stego_face(), 103: t_ptero_skin(), 104: t_ptero_face(), 105: t_ptero_wing(),
    }


# =====================================================================
#  ASSEMBLY
# =====================================================================
def build_tiles():
    T = {}
    T[0] = t_grass_top()
    T[1] = t_grass_side()
    T[2] = t_dirt()
    T[3] = t_stone()
    T[4] = t_sand()
    T[5] = t_wood_side()
    T[6] = t_wood_top()
    T[7] = t_leaves()
    T[8] = t_planks()
    T[9] = t_water()
    T[10] = t_cobble()[0]
    T[11] = t_bricks()
    T[12] = t_glass()
    T[13] = t_snow()
    T[14] = t_snowgrass_side()
    T[15] = t_ice()
    T[16] = t_gravel()
    T[17] = ore(301, [(0, '#0a0a0e'), (0.5, '#232329'), (1, '#4a4a54')], 3, 4.4, spec=0.3)
    T[18] = ore(311, [(0, '#9a6a4c'), (0.5, '#d4a284'), (1, '#f0cdb2')], 3, 3.6, spec=0.3)
    T[19] = ore(321, [(0, '#c07a08'), (0.5, '#f2c42e'), (1, '#fff0a0')], 3, 3.6, facets=True, spec=0.4)
    T[20] = ore(331, [(0, '#0e96a6'), (0.5, '#3fdcd8'), (1, '#e0ffff')], 3, 3.8, facets=True, spec=0.45)
    T[21] = t_bedrock()
    T[22] = t_sandstone_side()
    T[23] = t_sandstone_top()
    T[24] = t_cactus_side()
    T[25] = t_cactus_top()
    T[26] = t_glow()
    T[27] = t_tallgrass()
    T[28] = t_rose()
    T[29] = t_daisy()
    T[30] = t_spruce()
    T[31] = ore(341, [(0, '#7a0808'), (0.5, '#cc1a1a'), (1, '#ff6050')], 4, 3.0, facets=True, halo='#ff2a20', spec=0.35)
    T[32] = ore(351, [(0, '#08702f'), (0.5, '#28d066'), (1, '#c0ffd6')], 3, 3.8, facets=True, spec=0.45)
    T[33] = t_basalt()
    T[34] = t_obsidian()
    T[35] = t_lava()
    T[36] = t_mosscobble()
    T[37] = t_clay()
    T[38] = t_redsand()
    T[39] = t_terra('#7e3424', '#9c4632', '#b95c46', 501)
    T[40] = t_terra('#a85a24', '#c56e33', '#de8a4c', 511)
    T[41] = t_terra('#b8913c', '#d1a950', '#e6c470', 521)
    T[42] = t_terra('#bca892', '#d5c2ae', '#e8dac8', 531)
    T[43] = t_terra('#553524', '#6d4632', '#87604a', 541)
    T[44] = t_jlog_side()
    T[45] = t_jlog_top()
    T[46] = t_jleaves()
    T[47] = t_fern()
    T[48] = t_stonebricks()
    T[49] = t_darkplanks()
    T[50] = t_fossil()
    T[51] = t_amber()
    T[52] = t_marble()
    T[53] = t_sandbrick()
    T[54] = t_mud()
    T[55] = t_wool('#eeeeec', 551)
    T[56] = t_wool('#c2302e', 561)
    T[57] = t_wool('#344cc6', 571)
    T[58] = t_wool('#eacc34', 581)
    T[59] = t_wool('#3e993e', 591)
    T[60] = t_wool('#2a2a32', 601, dark=True)
    T[61] = t_drygrass()
    T[62] = t_mushroom()
    T[63] = np.zeros((S, S, 4), np.uint8)
    try:
        T.update(build_creatures())
    except NameError:
        pass
    return T


def assemble(T):
    img = np.zeros((S * N, S * N, 4), np.uint8)
    for idx, tile in T.items():
        ty, tx = divmod(idx, N)
        img[ty * S:(ty + 1) * S, tx * S:(tx + 1) * S] = tile
    return img


def preview(img, path):
    bg = np.zeros(img.shape[:2] + (3,), np.uint8)
    chk = ((np.arange(img.shape[0])[:, None] // 8 + np.arange(img.shape[1])[None, :] // 8) % 2)
    bg[...] = np.where(chk[..., None] == 1, 70, 110).astype(np.uint8)
    a = img[..., 3:4] / 255.0
    out = (img[..., :3] * a + bg * (1 - a)).astype(np.uint8)
    Image.fromarray(out).save(path)


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else 'atlas.png'
    prev = sys.argv[2] if len(sys.argv) > 2 else None
    T = build_tiles()
    img = assemble(T)
    Image.fromarray(img, 'RGBA').save(out, optimize=True)
    if prev:
        preview(img, prev)
    print('wrote', out, img.shape, len(T), 'tiles')
