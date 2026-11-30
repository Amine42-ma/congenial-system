#!/usr/bin/env python3
"""
Builds the game's dinosaur assets from the GLB models.

  python3 tools__build_dino.py  <folder with the GLB files>  <output folder>  [--tex 2048]

For every dinosaur it writes
  dino_<key>.bin   mesh (smooth normals), skeleton, skin weights and the animation table
  dino_<key>.png   texture: the seams are padded (no dark lines when the picture is filtered),
                   enlarged with Lanczos and sharpened a little
The Kotlin class SkinModel reads these two files.  Only needs numpy, scipy and Pillow.

Conventions: game forward is -Z, Y is up, feet at y = 0.  +X rotation tips a hanging leg forward and
lifts a forward pointing bone (head, arm) up.
"""
import io, json, math, os, struct, sys
import numpy as np
from PIL import Image, ImageFilter
from scipy import ndimage, sparse

# key -> (glb file, True if the head of the GLB looks to +Z and the model must be turned around)
MODELS = {
    'BRACH': ('sample.glb', True),
    'SPINO': ('sample__2_.glb', False),
    'TREX': ('sample__3_.glb', True),
    'RAPTOR': ('sample__4_.glb', False),
    'TRIC': ('sample__5_.glb', True),
}

# ----------------------------------------------------------------------------------------- animation table
T_SIN, T_SIN2, T_POS, T_STRIKE, T_WIND, T_SNAP, T_HURT, T_CONST = range(8)
ROT, TRN = 0, 1
AX, AY, AZ = 0, 1, 2
PI = math.pi


def sstep(a, b, v):
    t = min(1.0, max(0.0, (v - a) / (b - a)))
    return t * t * (3.0 - 2.0 * t)


def curve(kind, u):
    if kind == T_STRIKE:
        return sstep(0.18, 0.42, u) * (1.0 - sstep(0.55, 0.95, u))
    if kind == T_WIND:
        return sstep(0.0, 0.2, u) * (1.0 - sstep(0.2, 0.4, u))
    if kind == T_SNAP:
        return sstep(0.04, 0.32, u) * (1.0 - sstep(0.40, 0.50, u))
    return 0.0


# ----------------------------------------------------------------------------------------- rig descriptions
# Joint positions are in model units after the model was turned to look at -Z (length of the model = 1).
# neck: joints from the shoulders to the head.  legs: hip, knee (or None), ankle, toe.  side = sign of x.
RIGS = {}

RIGS['TREX'] = dict(
    root=(0, 0.29, -0.03), body_r=0.15,
    tail=[(0, 0.28, 0.06), (0, 0.27, 0.20), (0, 0.26, 0.34)], tail_tip=(0, 0.25, 0.50),
    neck=[(0, 0.37, -0.24), (0, 0.41, -0.30)], head=(0, 0.43, -0.35), head_tip=(0, 0.45, -0.50),
    jaw=dict(hinge=(0, 0.33, -0.37), split=[(-0.50, 0.378), (-0.42, 0.378), (-0.37, 0.345), (-0.345, 0.33)], zmax=-0.345, close=0.45),
    legs=[dict(side=s, hip=(0.115 * s, 0.27, -0.04), knee=(0.115 * s, 0.17, -0.095), ankle=(0.115 * s, 0.07, -0.085),
               toe=(0.13 * s, 0.025, -0.255), r=0.07) for s in (-1, 1)],
    arms=[dict(side=s, chain=[(0.10 * s, 0.285, -0.20), (0.105 * s, 0.22, -0.265)], r=0.045) for s in (-1, 1)],
    height_extra=0.0,
)

RIGS['RAPTOR'] = dict(
    root=(0, 0.31, 0.0), body_r=0.14,
    tail=[(0, 0.32, 0.12), (0, 0.33, 0.26), (0, 0.345, 0.38)], tail_tip=(0, 0.36, 0.50),
    neck=[(0, 0.37, -0.20), (0, 0.43, -0.29)], head=(0, 0.455, -0.34), head_tip=(0, 0.46, -0.50),
    jaw=dict(hinge=(0, 0.36, -0.37), split=[(-0.50, 0.40), (-0.42, 0.40), (-0.38, 0.375), (-0.355, 0.36)], zmax=-0.355, close=0.45),
    legs=[dict(side=s, hip=(0.11 * s, 0.27, 0.03), knee=(0.11 * s, 0.15, 0.125), ankle=(0.115 * s, 0.075, 0.03),
               toe=(0.14 * s, 0.025, -0.11), r=0.065) for s in (-1, 1)],
    arms=[dict(side=s, chain=[(0.09 * s, 0.28, -0.19), (0.12 * s, 0.245, -0.32), (0.125 * s, 0.155, -0.31)], r=0.05) for s in (-1, 1)],
)

RIGS['TRIC'] = dict(
    root=(0, 0.25, -0.02), body_r=0.19,
    tail=[(0, 0.24, 0.20), (0, 0.22, 0.33), (0, 0.19, 0.43)], tail_tip=(0, 0.165, 0.50),
    neck=[(0, 0.27, -0.24)], head=(0, 0.26, -0.31), head_tip=(0, 0.28, -0.50),
    jaw=dict(hinge=(0, 0.23, -0.36), split=[(-0.50, 0.295), (-0.42, 0.285), (-0.38, 0.26), (-0.35, 0.235)], zmax=-0.35, close=0.35),
    legs=[dict(side=s, hip=(0.15 * s, 0.20, z0), knee=None, ankle=(0.16 * s, 0.065, z0 - 0.005),
               toe=(0.165 * s, 0.02, z0 - 0.06), r=0.09) for z0 in (-0.21, 0.09) for s in (-1, 1)],
    arms=[],
)

RIGS['SPINO'] = dict(
    root=(0, 0.17, -0.10), body_r=0.14,
    tail=[(0, 0.17, 0.12), (0, 0.15, 0.28), (0, 0.135, 0.41)], tail_tip=(0, 0.125, 0.50),
    neck=[(0, 0.22, -0.22)], head=(0, 0.25, -0.31), head_tip=(0, 0.29, -0.50),
    jaw=dict(hinge=(0, 0.215, -0.34), split=[(-0.50, 0.215), (-0.42, 0.217), (-0.36, 0.22), (-0.33, 0.215)], zmax=-0.33, close=0.45),
    legs=[dict(side=s, hip=(0.15 * s, 0.14, z0), knee=None, ankle=(0.17 * s, 0.05, z0 - 0.01),
               toe=(0.19 * s, 0.015, z0 - 0.07), r=0.08) for z0 in (-0.23, 0.03) for s in (-1, 1)],
    arms=[],
)

RIGS['BRACH'] = dict(
    root=(0, 0.19, -0.05), body_r=0.14,
    tail=[(0, 0.19, 0.12), (0, 0.17, 0.26), (0, 0.15, 0.37), (0, 0.135, 0.45)], tail_tip=(0, 0.125, 0.50),
    neck=[(0, 0.22, -0.20), (0, 0.29, -0.27), (0, 0.36, -0.32), (0, 0.42, -0.38)], head=(0, 0.45, -0.42),
    head_tip=(0, 0.43, -0.495),
    jaw=None,
    legs=[dict(side=s, hip=(0.095 * s, 0.13, z0), knee=None, ankle=(0.095 * s, 0.045, z0),
               toe=(0.095 * s, 0.015, z0 - 0.025), r=0.075) for z0 in (-0.235, 0.0) for s in (-1, 1)],
    arms=[],
)


# ----------------------------------------------------------------------------------------- animation (per model)
def gait_legs(ch, names, phases, A, B, foot_c=0.8, bob=None):
    """names: list of (thigh, shin or None, foot) bone names, phases: phase of each leg."""
    for (th, sh, ft), ph in zip(names, phases):
        ch.append((th, ROT, AX, T_SIN, A, ph))
        if sh:
            ch.append((sh, ROT, AX, T_POS, -B, ph + PI / 2))
            ch.append((ft, ROT, AX, T_SIN, -foot_c * A, ph))
            ch.append((ft, ROT, AX, T_POS, foot_c * B, ph + PI / 2))
        else:
            ch.append((ft, ROT, AX, T_SIN, -foot_c * A, ph))
            ch.append((ft, ROT, AX, T_POS, foot_c * B, ph + PI / 2))


def build_anim(key, bones):
    """Returns (channels, atk_time, stride_main_amp).  channels: (bone name, target, axis, type, amp, phase)."""
    ch = []
    has = lambda n: n in bones

    def tail_sway(n, a0, lag, ampg=1.0):
        for i in range(n):
            ch.append(('tail%d' % i, ROT, AY, T_SIN, a0 * (1 + 0.5 * i) * ampg, PI / 2 + lag * i))

    if key == 'TREX':
        gait_legs(ch, [('legL_0', 'legL_1', 'legL_2'), ('legR_0', 'legR_1', 'legR_2')], [0, PI], 0.50, 0.70)
        ch.append(('body', TRN, AY, T_SIN2, 0.006, PI / 2))
        ch.append(('body', ROT, AZ, T_SIN, 0.035, 0.0))
        ch.append(('body', ROT, AY, T_SIN, 0.05, PI / 2))
        tail_sway(3, 0.10, 0.7)
        ch.append(('neck0', ROT, AX, T_SIN2, 0.03, 0.0))
        ch.append(('neck0', ROT, AY, T_SIN, -0.06, PI / 2))
        ch.append(('head', ROT, AY, T_SIN, 0.05, PI / 2))
        ch.append(('armL_0', ROT, AX, T_SIN, 0.25, PI / 2))
        ch.append(('armR_0', ROT, AX, T_SIN, 0.25, PI / 2))
        # attack: rear back, then lunge forward and snap the jaws
        ch.append(('body', ROT, AX, T_WIND, 0.07, 0))
        ch.append(('body', ROT, AX, T_STRIKE, -0.12, 0))
        ch.append(('body', TRN, AZ, T_STRIKE, -0.05, 0))
        ch.append(('body', TRN, AZ, T_WIND, 0.025, 0))
        ch.append(('neck0', ROT, AX, T_WIND, 0.25, 0))
        ch.append(('neck0', ROT, AX, T_STRIKE, -0.45, 0))
        ch.append(('neck1', ROT, AX, T_WIND, 0.18, 0))
        ch.append(('neck1', ROT, AX, T_STRIKE, -0.22, 0))
        ch.append(('head', ROT, AX, T_STRIKE, -0.15, 0))
        for s in 'LR':
            ch.append(('leg%s_0' % s, ROT, AX, T_STRIKE, 0.12, 0))
            ch.append(('arm%s_0' % s, ROT, AX, T_STRIKE, -0.55, 0))
        ch.append(('tail0', ROT, AX, T_STRIKE, 0.12, 0))
        ch.append(('tail1', ROT, AX, T_STRIKE, 0.10, 0))
        ch.append(('jaw', ROT, AX, T_CONST, 0.45, 0))
        ch.append(('jaw', ROT, AX, T_SNAP, -(0.45 + 0.30), 0))
        # hurt: head and neck jerk back
        ch.append(('neck0', ROT, AX, T_HURT, 0.22, 0))
        ch.append(('head', ROT, AX, T_HURT, 0.20, 0))
        ch.append(('body', TRN, AZ, T_HURT, 0.015, 0))
        return ch, 0.85

    if key == 'RAPTOR':
        gait_legs(ch, [('legL_0', 'legL_1', 'legL_2'), ('legR_0', 'legR_1', 'legR_2')], [0, PI], 0.55, 0.85)
        ch.append(('body', TRN, AY, T_SIN2, 0.007, PI / 2))
        ch.append(('body', ROT, AZ, T_SIN, 0.04, 0.0))
        ch.append(('body', ROT, AY, T_SIN, 0.06, PI / 2))
        tail_sway(3, 0.10, 0.7)
        ch.append(('neck0', ROT, AX, T_SIN2, 0.04, 0.0))
        ch.append(('head', ROT, AY, T_SIN, 0.06, PI / 2))
        for s, ph in (('L', PI), ('R', 0.0)):
            ch.append(('arm%s_0' % s, ROT, AX, T_SIN, 0.45, ph))
            ch.append(('arm%s_1' % s, ROT, AX, T_SIN, 0.25, ph + 0.6))
        # attack: pounce, rake with both claws and bite
        ch.append(('body', ROT, AX, T_WIND, 0.10, 0))
        ch.append(('body', ROT, AX, T_STRIKE, -0.20, 0))
        ch.append(('body', TRN, AZ, T_STRIKE, -0.09, 0))
        ch.append(('body', TRN, AZ, T_WIND, 0.03, 0))
        ch.append(('body', TRN, AY, T_STRIKE, 0.03, 0))
        ch.append(('neck0', ROT, AX, T_WIND, 0.22, 0))
        ch.append(('neck0', ROT, AX, T_STRIKE, -0.42, 0))
        ch.append(('neck1', ROT, AX, T_STRIKE, -0.20, 0))
        ch.append(('head', ROT, AX, T_STRIKE, -0.12, 0))
        for s in 'LR':
            ch.append(('arm%s_0' % s, ROT, AX, T_WIND, 0.9, 0))
            ch.append(('arm%s_0' % s, ROT, AX, T_STRIKE, -1.0, 0))
            ch.append(('arm%s_1' % s, ROT, AX, T_STRIKE, -0.5, 0))
            ch.append(('leg%s_0' % s, ROT, AX, T_STRIKE, 0.55, 0))
            ch.append(('leg%s_1' % s, ROT, AX, T_STRIKE, -0.55, 0))
        ch.append(('tail0', ROT, AX, T_STRIKE, 0.18, 0))
        ch.append(('tail1', ROT, AX, T_STRIKE, 0.12, 0))
        ch.append(('jaw', ROT, AX, T_CONST, 0.45, 0))
        ch.append(('jaw', ROT, AX, T_SNAP, -(0.45 + 0.30), 0))
        ch.append(('neck0', ROT, AX, T_HURT, 0.25, 0))
        ch.append(('head', ROT, AX, T_HURT, 0.22, 0))
        ch.append(('body', TRN, AZ, T_HURT, 0.02, 0))
        return ch, 0.6

    if key == 'TRIC':
        # trot: front-left with hind-right, front-right with hind-left
        names = [('leg0_0', None, 'leg0_1'), ('leg1_0', None, 'leg1_1'), ('leg2_0', None, 'leg2_1'), ('leg3_0', None, 'leg3_1')]
        # legs are listed (front, s=-1), (front, s=+1), (hind, s=-1), (hind, s=+1)
        gait_legs(ch, names, [0, PI, PI, 0], 0.34, 0.0, foot_c=0.7)
        ch.append(('body', TRN, AY, T_SIN2, 0.005, PI / 2))
        ch.append(('body', ROT, AZ, T_SIN, 0.025, 0.0))
        ch.append(('body', ROT, AY, T_SIN, 0.04, PI / 2))
        tail_sway(3, 0.09, 0.7)
        ch.append(('neck0', ROT, AX, T_SIN2, 0.03, 0.0))
        ch.append(('neck0', ROT, AY, T_SIN, -0.05, PI / 2))
        # attack: lower the horns, charge and toss the head up
        ch.append(('neck0', ROT, AX, T_WIND, -0.30, 0))
        ch.append(('head', ROT, AX, T_WIND, -0.18, 0))
        ch.append(('neck0', ROT, AX, T_STRIKE, 0.38, 0))
        ch.append(('head', ROT, AX, T_STRIKE, 0.22, 0))
        ch.append(('body', TRN, AZ, T_WIND, 0.02, 0))
        ch.append(('body', TRN, AZ, T_STRIKE, -0.07, 0))
        ch.append(('body', ROT, AX, T_WIND, 0.04, 0))
        ch.append(('body', ROT, AX, T_STRIKE, -0.06, 0))
        for i in (0, 1):
            ch.append(('leg%d_0' % i, ROT, AX, T_WIND, 0.30, 0))
            ch.append(('leg%d_0' % i, ROT, AX, T_STRIKE, -0.25, 0))
        for i in (2, 3):
            ch.append(('leg%d_0' % i, ROT, AX, T_STRIKE, 0.12, 0))
        ch.append(('tail0', ROT, AX, T_STRIKE, 0.10, 0))
        ch.append(('jaw', ROT, AX, T_CONST, 0.35, 0))
        ch.append(('jaw', ROT, AX, T_SNAP, -(0.35 + 0.15), 0))
        ch.append(('neck0', ROT, AX, T_HURT, 0.22, 0))
        ch.append(('head', ROT, AX, T_HURT, 0.15, 0))
        ch.append(('body', TRN, AZ, T_HURT, 0.012, 0))
        return ch, 0.8

    if key == 'SPINO':
        names = [('leg0_0', None, 'leg0_1'), ('leg1_0', None, 'leg1_1'), ('leg2_0', None, 'leg2_1'), ('leg3_0', None, 'leg3_1')]
        gait_legs(ch, names, [0, PI, PI, 0], 0.42, 0.0, foot_c=0.7)
        ch.append(('body', TRN, AY, T_SIN2, 0.004, PI / 2))
        ch.append(('body', ROT, AZ, T_SIN, 0.03, 0.0))
        ch.append(('body', ROT, AY, T_SIN, 0.09, PI / 2))
        tail_sway(3, 0.16, 0.8)
        ch.append(('neck0', ROT, AY, T_SIN, -0.10, PI / 2))
        ch.append(('head', ROT, AY, T_SIN, -0.06, PI / 2))
        # attack: crocodile lunge with a wide snap
        ch.append(('body', TRN, AZ, T_WIND, 0.03, 0))
        ch.append(('body', TRN, AZ, T_STRIKE, -0.07, 0))
        ch.append(('body', ROT, AX, T_STRIKE, -0.06, 0))
        ch.append(('neck0', ROT, AX, T_WIND, 0.22, 0))
        ch.append(('neck0', ROT, AX, T_STRIKE, -0.38, 0))
        ch.append(('head', ROT, AX, T_WIND, 0.12, 0))
        ch.append(('head', ROT, AX, T_STRIKE, -0.12, 0))
        for i in range(4):
            ch.append(('leg%d_0' % i, ROT, AX, T_STRIKE, 0.06 if i > 1 else -0.10, 0))
        ch.append(('tail0', ROT, AY, T_STRIKE, 0.22, 0))
        ch.append(('tail1', ROT, AY, T_STRIKE, 0.30, 0))
        ch.append(('tail2', ROT, AY, T_STRIKE, 0.34, 0))
        ch.append(('jaw', ROT, AX, T_CONST, 0.45, 0))
        ch.append(('jaw', ROT, AX, T_SNAP, -(0.45 + 0.25), 0))
        ch.append(('neck0', ROT, AX, T_HURT, 0.22, 0))
        ch.append(('head', ROT, AX, T_HURT, 0.15, 0))
        ch.append(('body', TRN, AZ, T_HURT, 0.014, 0))
        return ch, 0.8

    if key == 'BRACH':
        names = [('leg0_0', None, 'leg0_1'), ('leg1_0', None, 'leg1_1'), ('leg2_0', None, 'leg2_1'), ('leg3_0', None, 'leg3_1')]
        gait_legs(ch, names, [0, PI, PI, 0], 0.22, 0.0, foot_c=0.6)
        ch.append(('body', TRN, AY, T_SIN2, 0.003, PI / 2))
        ch.append(('body', ROT, AZ, T_SIN, 0.015, 0.0))
        ch.append(('body', ROT, AY, T_SIN, 0.025, PI / 2))
        tail_sway(4, 0.07, 0.6)
        for i in range(4):
            ch.append(('neck%d' % i, ROT, AX, T_SIN2, 0.018, i * 0.5))
            ch.append(('neck%d' % i, ROT, AY, T_SIN, -0.035, PI / 2 + i * 0.4))
        for i in range(4):
            ch.append(('neck%d' % i, ROT, AX, T_HURT, 0.10, 0))
        ch.append(('head', ROT, AX, T_HURT, 0.12, 0))
        ch.append(('body', TRN, AZ, T_HURT, 0.008, 0))
        return ch, 0.8
    raise KeyError(key)


# ----------------------------------------------------------------------------------------- geometry helpers
def read_glb(path):
    d = open(path, 'rb').read()
    off = 12
    js = None
    bins = None
    while off < len(d):
        cl, ct = struct.unpack('<II', d[off:off + 8])
        chunk = d[off + 8:off + 8 + cl]
        if ct == 0x4E4F534A:
            js = json.loads(chunk)
        elif ct == 0x004E4942:
            bins = chunk
        off += 8 + cl
    pr = js['meshes'][0]['primitives'][0]

    def acc(i):
        a = js['accessors'][i]
        bv = js['bufferViews'][a['bufferView']]
        o = bv.get('byteOffset', 0) + a.get('byteOffset', 0)
        dt = {5126: '<f4', 5123: '<u2', 5125: '<u4'}[a['componentType']]
        n = {'VEC3': 3, 'VEC2': 2, 'SCALAR': 1}[a['type']]
        arr = np.frombuffer(bins, dtype=dt, count=a['count'] * n, offset=o)
        return arr.reshape(-1, n) if n > 1 else arr

    P = acc(pr['attributes']['POSITION']).astype(np.float64)
    UV = acc(pr['attributes']['TEXCOORD_0']).astype(np.float64)
    I = acc(pr['indices']).reshape(-1, 3).astype(np.int64)
    img = js['images'][0]
    bv = js['bufferViews'][img['bufferView']]
    tex = Image.open(io.BytesIO(bins[bv.get('byteOffset', 0):bv.get('byteOffset', 0) + bv['byteLength']])).convert('RGB')
    return P, UV, I, tex


def load_oriented(folder, key):
    fn, flip = MODELS[key]
    P, UV, I, tex = read_glb(os.path.join(folder, fn))
    if flip:                       # turn 180 degrees about Y: the head looks to -Z
        P[:, 0] *= -1
        P[:, 2] *= -1
    P[:, 1] -= P[:, 1].min()
    return P, UV, I, tex


def weld(P, q=1e-5):
    keys = np.round(P / q).astype(np.int64)
    _, first, inv = np.unique(keys, axis=0, return_index=True, return_inverse=True)
    return inv.reshape(-1), len(first)


def smooth_normals(P, I, inv, nw, crease_deg=55.0):
    fn = np.cross(P[I[:, 1]] - P[I[:, 0]], P[I[:, 2]] - P[I[:, 0]])
    area = np.linalg.norm(fn, axis=1)
    fnu = fn / np.maximum(area[:, None], 1e-20)
    N = np.zeros((len(P), 3))
    # own normal: area weighted over the faces that use the vertex
    own = np.zeros((len(P), 3))
    for k in range(3):
        np.add.at(own, I[:, k], fnu * area[:, None])
    own /= np.maximum(np.linalg.norm(own, axis=1, keepdims=True), 1e-20)
    # welded accumulation for the faces whose normal is close to the vertex's own normal
    faces_at = [[] for _ in range(nw)]
    for f in range(len(I)):
        for k in range(3):
            faces_at[inv[I[f, k]]].append(f)
    cosc = math.cos(math.radians(crease_deg))
    for v in range(len(P)):
        fs = np.array(faces_at[inv[v]])
        d = fnu[fs] @ own[v]
        sel = fs[d > cosc]
        if len(sel) == 0:
            N[v] = own[v]
            continue
        s = (fnu[sel] * area[sel][:, None]).sum(0)
        n = np.linalg.norm(s)
        N[v] = s / n if n > 1e-12 else own[v]
    return N


def seg_closest(P, A, B):
    AB = B - A
    L2 = max(float(AB @ AB), 1e-12)
    t = np.clip(((P - A) @ AB) / L2, 0, 1)
    C = A + t[:, None] * AB
    return np.linalg.norm(P - C, axis=1), t, math.sqrt(L2)


def poly_project(P, pts):
    """arclength coordinate and distance to a polyline"""
    pts = [np.array(p, float) for p in pts]
    best_d = np.full(len(P), 1e9)
    best_a = np.zeros(len(P))
    acc = 0.0
    for i in range(len(pts) - 1):
        d, t, L = seg_closest(P, pts[i], pts[i + 1])
        m = d < best_d
        best_d[m] = d[m]
        best_a[m] = acc + t[m] * L
        acc += L
    return best_a, best_d


def arclen_at(pts, idx):
    pts = [np.array(p, float) for p in pts]
    return float(sum(np.linalg.norm(pts[i + 1] - pts[i]) for i in range(idx)))


def chain_weights(a, bounds, widths):
    """weights of len(bounds)+1 consecutive bones along a coordinate; bounds increasing."""
    m = len(bounds)
    hw = []
    for k in range(m):
        lo = bounds[k] - bounds[k - 1] if k > 0 else 1e9
        hi = bounds[k + 1] - bounds[k] if k < m - 1 else 1e9
        hw.append(min(widths[k], 0.45 * min(lo, hi)))
    u = [np.clip((a - (bounds[k] - hw[k])) / (2 * hw[k]), 0, 1) for k in range(m)]
    u = [x * x * (3 - 2 * x) for x in u]
    W = np.zeros((len(a), m + 1))
    W[:, 0] = 1 - u[0]
    for k in range(m - 1):
        W[:, k + 1] = u[k] - u[k + 1]
    W[:, m] = u[m - 1]
    return W


# ----------------------------------------------------------------------------------------- skeleton + weights
class Rig:
    pass


def build_rig(key, P, inv, nw, I, spec):
    bones = []          # dict(name, parent, joint)

    def add(name, parent, joint):
        bones.append(dict(name=name, parent=parent, joint=np.array(joint, float)))
        return len(bones) - 1

    body = add('body', -1, spec['root'])
    tails = []
    prev = body
    for i, j in enumerate(spec['tail']):
        prev = add('tail%d' % i, prev, j)
        tails.append(prev)
    necks = []
    prev = body
    for i, j in enumerate(spec['neck']):
        prev = add('neck%d' % i, prev, j)
        necks.append(prev)
    head = add('head', prev, spec['head'])
    jaw = add('jaw', head, spec['jaw']['hinge']) if spec['jaw'] else None
    limbs = []          # (list of bone indices, polyline, radius)
    for li, lg in enumerate(spec['legs']):
        s = 'L' if lg['side'] < 0 else 'R'
        if len(spec['legs']) == 2:
            names = ['leg%s_%d' % (s, k) for k in range(3)]
            pts = [lg['hip'], lg['knee'], lg['ankle'], lg['toe']]
        else:
            names = ['leg%d_%d' % (li, k) for k in range(2)]
            pts = [lg['hip'], lg['ankle'], lg['toe']]
        idx = []
        prev = body
        for n, p in zip(names, pts[:-1]):
            prev = add(n, prev, p)
            idx.append(prev)
        limbs.append((idx, pts, lg['r']))
    for ag in spec['arms']:
        s = 'L' if ag['side'] < 0 else 'R'
        pts = ag['chain']
        idx = []
        prev = body
        for k, p in enumerate(pts[:-1]):
            prev = add('arm%s_%d' % (s, k), prev, p)
            idx.append(prev)
        limbs.append((idx, pts, ag['r']))

    nb = len(bones)
    Pw = np.zeros((nw, 3))
    Pw[inv] = P
    # ---- axial chain: head tip -> head -> necks (tip to base) -> body -> tails -> tail tip
    axis_pts = [spec['head_tip'], spec['head']] + [spec['neck'][i] for i in range(len(spec['neck']) - 1, -1, -1)] + \
               [spec['root']] + list(spec['tail']) + [spec['tail_tip']]
    axis_bones = [head] + necks[::-1] + [body] + tails
    # boundaries: head|neck_last at the head joint (index 1); neck joints; body|tail0 at the first tail joint
    bound_idx = [1] + list(range(2, 2 + len(necks))) + [2 + len(necks) + 1 + k for k in range(len(tails))]
    # axis_pts index: 0 tip, 1 head, 2.. necks (last -> first), then root, then tails
    bounds = [arclen_at(axis_pts, i) for i in bound_idx]
    widths = []
    for i, b in enumerate(bound_idx):
        widths.append(0.012 if i == 0 else 0.035)
    a_ax, d_ax = poly_project(Pw, axis_pts)
    Wax = chain_weights(a_ax, bounds, widths)         # (nw, len(axis_bones))
    W = np.zeros((nw, nb))
    for k, b in enumerate(axis_bones):
        W[:, b] = Wax[:, k]
    ax_scaled = d_ax / spec['body_r']
    # ---- limbs
    best = np.full(nw, 1e9)
    best_l = np.full(nw, -1)
    limb_w = []
    for li, (idx, pts, r) in enumerate(limbs):
        a, d = poly_project(Pw, pts)
        bnd = [arclen_at(pts, k) for k in range(1, len(pts) - 1)]
        if bnd:
            Wl = chain_weights(a, bnd, [0.03] * len(bnd))
        else:
            Wl = np.ones((nw, 1))
        limb_w.append(Wl)
        sc = d / r
        m = sc < best
        best[m] = sc[m]
        best_l[m] = li
    in_limb = best < ax_scaled
    for li, (idx, pts, r) in enumerate(limbs):
        m = in_limb & (best_l == li)
        W[m] = 0
        for k, b in enumerate(idx):
            W[m, b] = limb_w[li][m, k]
    # ---- jaw
    if jaw is not None:
        js = spec['jaw']
        sp = np.array(js['split'])
        ysplit = np.interp(Pw[:, 2], sp[:, 0], sp[:, 1])
        below = Pw[:, 1] < ysplit
        front = Pw[:, 2] < js['zmax']
        # soft edge near the cut line
        mask = np.where(below & front, 1.0, 0.0)
        mask = np.clip(mask, 0, 1)
        move = W[:, head] * mask
        W[:, jaw] = move
        W[:, head] -= move
    # ---- smooth over the surface
    rows = []
    cols = []
    for f in I:
        a, b, c = inv[f[0]], inv[f[1]], inv[f[2]]
        for u, v in ((a, b), (b, c), (c, a)):
            if u != v:
                rows += [u, v]
                cols += [v, u]
    A = sparse.coo_matrix((np.ones(len(rows)), (rows, cols)), shape=(nw, nw)).tocsr()
    A.data[:] = 1.0
    deg = np.asarray(A.sum(1)).reshape(-1)
    A = sparse.diags(1.0 / np.maximum(deg, 1)) @ A
    for _ in range(5):
        W = 0.5 * W + 0.5 * (A @ W)
    W = np.maximum(W, 0)
    W /= np.maximum(W.sum(1, keepdims=True), 1e-9)
    # keep the 4 strongest
    idx4 = np.argsort(-W, axis=1)[:, :4]
    W4 = np.take_along_axis(W, idx4, axis=1)
    W4[W4 < 0.02] = 0
    W4 /= np.maximum(W4.sum(1, keepdims=True), 1e-9)
    r = Rig()
    r.bones = bones
    r.bi = idx4[inv]          # per original vertex
    r.bw = W4[inv]
    r.spec = spec
    return r


# ----------------------------------------------------------------------------------------- pose evaluation (reference for the Kotlin code)
def euler_matrix(ax, ay, az):
    cx, sx = math.cos(ax), math.sin(ax)
    cy, sy = math.cos(ay), math.sin(ay)
    cz, sz = math.cos(az), math.sin(az)
    return np.array([
        [cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx],
        [sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx],
        [-sy, cy * sx, cy * cx]])


def eval_pose(bones, channels, g, mv, atk_u, hurt):
    """returns per-bone (R 3x3, t 3) skinning transforms.  mv: movement amplitude, atk_u: attack progress or None."""
    n = len(bones)
    rot = np.zeros((n, 3))
    trn = np.zeros((n, 3))
    name_idx = {b['name']: i for i, b in enumerate(bones)}
    for (bn, tgt, axis, typ, amp, ph) in channels:
        if bn not in name_idx:
            continue
        i = name_idx[bn]
        if typ == T_SIN:
            v = amp * math.sin(g + ph) * mv
        elif typ == T_SIN2:
            v = amp * math.sin(2 * g + ph) * mv
        elif typ == T_POS:
            v = amp * max(0.0, math.sin(g + ph)) * mv
        elif typ in (T_STRIKE, T_WIND, T_SNAP):
            v = amp * curve(typ, atk_u) if atk_u is not None else 0.0
        elif typ == T_HURT:
            v = amp * hurt
        else:
            v = amp
        (rot if tgt == ROT else trn)[i, axis] += v
    WR = [None] * n
    WT = [None] * n
    out = []
    for i, b in enumerate(bones):
        R = euler_matrix(*rot[i])
        if b['parent'] < 0:
            t = b['joint'] + trn[i]
            WR[i] = R
            WT[i] = t
        else:
            p = b['parent']
            lt = b['joint'] - bones[p]['joint'] + trn[i]
            WR[i] = WR[p] @ R
            WT[i] = WR[p] @ lt + WT[p]
        out.append((WR[i], WT[i] - WR[i] @ b['joint']))
    return out


def skin(P, N, rig, pose):
    Ps = np.zeros_like(P)
    Ns = np.zeros_like(N)
    for k in range(4):
        for b in range(len(rig.bones)):
            m = (rig.bi[:, k] == b) & (rig.bw[:, k] > 0)
            if not m.any():
                continue
            R, t = pose[b]
            w = rig.bw[m, k][:, None]
            Ps[m] += w * (P[m] @ R.T + t)
            Ns[m] += w * (N[m] @ R.T)
    Ns /= np.maximum(np.linalg.norm(Ns, axis=1, keepdims=True), 1e-9)
    return Ps, Ns


# ----------------------------------------------------------------------------------------- texture
def process_texture(tex, UV, I, size):
    w = tex.size[0]
    a = np.array(tex).astype(np.float64)
    # which texels are covered by the UV islands
    mask = Image.new('L', (w, w), 0)
    from PIL import ImageDraw
    dr = ImageDraw.Draw(mask)
    for f in I:
        pts = [(UV[v][0] * w, UV[v][1] * w) for v in f]
        dr.polygon(pts, fill=255)
    m = np.array(mask) > 0
    m = ndimage.binary_dilation(m, iterations=1)
    # push the colours of the islands outwards (so the filtered picture never mixes in the dark background)
    dist, (iy, ix) = ndimage.distance_transform_edt(~m, return_indices=True)
    pad = a[iy, ix]
    far = dist > 24
    a = np.where(m[..., None], a, pad)
    if far.any():
        a[far] = a[far].mean(0)
    img = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))
    if size != w:
        img = img.resize((size, size), Image.LANCZOS)
    img = img.filter(ImageFilter.UnsharpMask(radius=1.6 * size / 1024.0, percent=70, threshold=2))
    return img


# ----------------------------------------------------------------------------------------- export
def export(key, folder, out, tex_size):
    P, UV, I, tex = load_oriented(folder, key)
    inv, nw = weld(P)
    N = smooth_normals(P, I, inv, nw)
    spec = RIGS[key]
    rig = build_rig(key, P, inv, nw, I, spec)
    # centre the model on z and put the feet on y = 0
    zc = 0.5 * (P[:, 2].min() + P[:, 2].max())
    shift = np.array([0.0, 0.0, zc])
    P = P - shift
    for b in rig.bones:
        b['joint'] = b['joint'] - shift
    names = [b['name'] for b in rig.bones]
    channels, atk_time = build_anim(key, names)
    # stride: model units walked per gait cycle without sliding (4 * leg length * sin(swing))
    hip_h = max(l['hip'][1] for l in spec['legs'])
    main_amp = [c[4] for c in channels if c[3] == T_SIN and c[0].endswith('_0') and c[0].startswith('leg')][0]
    stride = 4.0 * hip_h * math.sin(main_amp)
    nb = len(names)
    assert nb <= 24, nb
    # ground lift: how far the lowest vertex dips below the feet over a walk cycle at full speed (applied by the game * move)
    lift = 0.0
    Nv = N
    for gi in range(24):
        g = 2 * PI * gi / 24
        pose = eval_pose(rig.bones, channels, g, 1.0, None, 0.0)
        Ps, _ = skin(P, Nv, rig, pose)
        lift = max(lift, -float(Ps[:, 1].min()))
    lift = min(lift, 0.06)
    ext = dict(minx=P[:, 0].min(), maxx=P[:, 0].max(), miny=0.0, maxy=P[:, 1].max(), minz=P[:, 2].min(), maxz=P[:, 2].max())
    # vertices
    buf = bytearray()
    for i in range(len(P)):
        buf += struct.pack('<3f', *P[i])
        n = np.clip(N[i], -1, 1)
        buf += struct.pack('<4h', int(round(n[0] * 32767)), int(round(n[1] * 32767)), int(round(n[2] * 32767)), 0)
        buf += struct.pack('<2f', UV[i][0], UV[i][1])
        bi = rig.bi[i]
        bw = rig.bw[i]
        q = np.round(bw * 255).astype(int)
        q[np.argmax(q)] += 255 - q.sum()
        buf += struct.pack('<4B', *[int(x) for x in bi])
        buf += struct.pack('<4B', *[int(x) for x in q])
    assert len(buf) == len(P) * 36
    bone_bytes = bytearray()
    for b in rig.bones:
        bone_bytes += struct.pack('<i3f', b['parent'], *b['joint'])
    ch_bytes = bytearray()
    for (bn, tgt, axis, typ, amp, ph) in channels:
        if bn not in names:
            continue
        ch_bytes += struct.pack('<4Bff', names.index(bn), tgt, axis, typ, amp, ph)
    nch = len(ch_bytes) // 12
    head = bytearray()
    head += b'DINO' + struct.pack('<H', 1)
    head += struct.pack('<IIHH', len(P), len(I) * 3, nb, nch)
    head += struct.pack('<9f', ext['maxy'], ext['minx'], ext['maxx'], ext['minz'], ext['maxz'], stride, atk_time, hip_h, lift)
    idx = I.astype('<u2').tobytes()
    with open(os.path.join(out, 'dino_%s.bin' % key.lower()), 'wb') as f:
        f.write(bytes(head))
        f.write(bytes(bone_bytes))
        f.write(bytes(ch_bytes))
        f.write(bytes(buf))
        f.write(idx)
    img = process_texture(tex, UV, I, tex_size)
    img.save(os.path.join(out, 'dino_%s.png' % key.lower()), optimize=True)
    print(key, 'lift %.3f' % lift, 'verts', len(P), 'tris', len(I), 'bones', nb, 'channels', nch, 'stride %.3f' % stride, 'height %.3f' % ext['maxy'])


if __name__ == '__main__':
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    size = 2048
    if '--tex' in sys.argv:
        size = int(sys.argv[sys.argv.index('--tex') + 1])
        args = [a for a in args if a != str(size)]
    folder, out = args[0], args[1]
    os.makedirs(out, exist_ok=True)
    for k in MODELS:
        export(k, folder, out, size)
