#!/usr/bin/env python3
"""Renders every physical-looking UI asset of RetroCam: housing materials, keys, shutter buttons and one camera per type.

Each asset is a height map + albedo + gloss + metalness, lit once with a studio set-up (key light top-left, overhead
softbox, ambient occlusion). The Scene renderer comes from the sister app RetroTape (tools/bake_assets.py). Nothing here is
traced from an existing product and no real brand appears.

Cameras are built from the profile JSON (card.body / bodyColor / accentColor / material), so a new camera type only needs its
JSON and a rerun. Materials and keys are rendered in neutral grey: the app multiplies them with the camera's own colour.

Needs: numpy, scipy, pillow.   Usage: python3 tools/ui/bake_assets.py [preview.jpg] [name-prefix]
"""
import json, os, sys
os.environ.setdefault('OMP_NUM_THREADS', '1')
from concurrent.futures import ProcessPoolExecutor
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy.ndimage import gaussian_filter as blur

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..')
OUT = os.path.join(ROOT, 'app/src/main/res/drawable-nodpi')
FONT = os.path.join(ROOT, 'app/src/main/res/font')
PROFILES = os.path.join(ROOT, 'profiles/src/main/assets/profiles')
SS = 2


def hexc(s):
    return (np.array([int(s[i:i + 2], 16) for i in (0, 2, 4)]) / 255.0) ** 2.2


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


class Scene:
    def __init__(self, w, h, bg=None, seed=1, wrap=False):
        self.w, self.h, self.wrap = w, h, wrap
        W, H = w * SS, h * SS
        self.y, self.x = np.mgrid[0:H, 0:W].astype(np.float32) / SS + 0.25
        self.z = np.zeros((H, W), np.float32)
        self.tex = np.zeros((H, W), np.float32)   # surface texture: parts mounted on top cover it
        self.alb = np.zeros((H, W, 3), np.float32)
        self.gloss = np.full((H, W), 0.25, np.float32)
        self.metal = np.zeros((H, W), np.float32)
        self.grain = np.zeros((H, W), np.float32)
        self.emit = np.zeros((H, W, 3), np.float32)
        self.a = np.zeros((H, W), np.float32)
        self.shadow = np.zeros((H, W), np.float32)
        self.rng = np.random.default_rng(seed)
        if bg:
            self.alb[:] = hexc(bg)
            self.a[:] = 1

    # signed distances ---------------------------------------------------
    def rr(self, cx, cy, w, h, r):
        qx, qy = np.abs(self.x - cx) - w / 2 + r, np.abs(self.y - cy) - h / 2 + r
        return np.hypot(np.maximum(qx, 0), np.maximum(qy, 0)) + np.minimum(np.maximum(qx, qy), 0) - r

    def circ(self, cx, cy, r):
        return np.hypot(self.x - cx, self.y - cy) - r

    def ell(self, cx, cy, rx, ry):
        k = np.hypot((self.x - cx) / rx, (self.y - cy) / ry)
        return (k - 1) * min(rx, ry)

    # building -------------------------------------------------------------
    def slab(self, d, dz, bevel, color, gloss=0.3, metal=0.0, grain=0.0, dish=0.0, absolute=None):
        """Raise (dz>0) or sink (dz<0) the region d<0 with a quarter-round edge."""
        m = smooth(0.5, -0.5, d)
        t = np.clip(-d / max(bevel, 0.5), 0, 1)
        prof = np.sqrt(np.clip(1 - (1 - t) ** 2, 0, 1)) if dz >= 0 else smooth(0, 1, t)
        nz = (self.z if absolute is None else absolute) + dz * prof
        if dish:                              # spherical dish (>0) or dome (<0)
            my, mx = np.where(d < 0)
            cy, cx = (my.min() + my.max()) / 2, (mx.min() + mx.max()) / 2
            ry, rx = (my.max() - my.min()) / 2, (mx.max() - mx.min()) / 2
            yy, xx = np.mgrid[0:d.shape[0], 0:d.shape[1]]
            nz = nz + dish * (np.clip(((xx - cx) / rx) ** 2 + ((yy - cy) / ry) ** 2, 0, 2) - 1)
        self.z = self.z * (1 - m) + nz * m
        self.tex *= 1 - m
        self.paint(m, color, gloss, metal, grain)
        self.a = np.maximum(self.a, m)
        return m

    def paint(self, m, color, gloss=None, metal=None, grain=None):
        c = hexc(color) if isinstance(color, str) else color
        self.alb = self.alb * (1 - m[..., None]) + c * m[..., None]
        for k, v in (('gloss', gloss), ('metal', metal), ('grain', grain)):
            if v is not None:
                setattr(self, k, getattr(self, k) * (1 - m) + v * m)

    def text(self, s, cx, cy, size, color, font='barlow_bold', rot=0, emboss=0.0, anchor='mm', gloss=None):
        im = Image.new('L', (self.w * SS, self.h * SS), 0)
        f = ImageFont.truetype(f'{FONT}/{font}.ttf', int(size * SS))
        ImageDraw.Draw(im).text((cx * SS, cy * SS), s, 255, font=f, anchor=anchor)
        if rot:
            im = im.rotate(rot, Image.BICUBIC, center=(cx * SS, cy * SS))
        m = np.asarray(im, np.float32) / 255
        self.paint(m, color, gloss)
        self.z += blur(m, 0.8 * SS) * emboss

    # lighting ---------------------------------------------------------------
    def render(self, ao=1.0, drop=0.0, expo=1.0):
        mode = 'wrap' if self.wrap else 'nearest'
        z = blur(self.z + self.tex, 0.55 * SS, mode=mode) * SS
        n = self.rng.standard_normal(z.shape).astype(np.float32)
        n = blur(n, 0.5 * SS, mode='wrap')
        z = z + n * self.grain * 2.2
        if self.wrap:
            gx, gy = (np.roll(z, -1, 1) - np.roll(z, 1, 1)) / 2, (np.roll(z, -1, 0) - np.roll(z, 1, 0)) / 2
        else:
            gy, gx = np.gradient(z)
        l = np.sqrt(gx * gx + gy * gy + 1)
        nx, ny, nz = -gx / l, -gy / l, 1 / l
        L = np.array([-0.42, -0.68, 0.60]); L /= np.linalg.norm(L)
        diff = np.clip(nx * L[0] + ny * L[1] + nz * L[2], 0, 1)
        sky = 0.5 - 0.5 * ny
        occ = 0
        for s, k in ((3, .5), (9, .35), (22, .25)):
            occ = occ + np.clip(blur(z, s * SS, mode=mode) - z, 0, None) / (s * SS) * k * 1.6
        occ = np.exp(-occ * ao * 1.7)
        # cast shadow from the key light
        sh = np.zeros_like(z)
        for i in range(1, 15):
            dx = i * 1.3 * SS
            o = np.roll(z, (int(dx * 0.68), int(dx * 0.42)), (0, 1))
            sh = np.maximum(sh, np.clip((o - z - dx * 0.75) / (3 * SS), 0, 1))
        sh = blur(sh, 1.6 * SS, mode=mode)
        light = (diff * 1.28 * (1 - 0.72 * sh) + 0.34 * sky + 0.10) * occ
        # reflection of the studio: big softbox above, thin strip left, dark floor
        rx, ry = 2 * nz * nx, 2 * nz * ny
        g = self.gloss
        wid = 0.10 + 0.5 * (1 - g) ** 1.5
        box = smooth(-0.30 + wid, -0.30 - wid, ry) * smooth(-1.05 - wid, -0.80 + wid * .3, ry) * smooth(0.95, 0.35, np.abs(rx))
        strip = np.exp(-((rx + 0.62) / (0.10 + wid * 0.5)) ** 2) * smooth(0.8, 0.2, np.abs(ry)) * 0.55
        rim = np.exp(-((ry - 0.80) / (0.10 + wid * 0.4)) ** 2) * 0.22
        env = 0.06 + box * 1.0 + strip + rim
        envm = 0.30 + 0.32 * (-ry) + box * 0.95 + strip * 0.9 + rim * 1.6 - 0.42 * smooth(0.02, 0.42, ry) * smooth(0.85, 0.5, ry)
        hx, hy, hz = L[0], L[1], L[2] + 1
        hl = np.sqrt(hx * hx + hy * hy + hz * hz)
        spec = np.clip((nx * hx + ny * hy + nz * hz) / hl, 0, 1) ** (12 + 320 * g ** 2)
        fres = 0.045 + 0.5 * (1 - nz) ** 3
        M = self.metal[..., None]
        plastic = self.alb * light[..., None] + ((env * (0.25 + g) * fres * 3.2 + spec * g * 0.55 * (1 - sh)) * occ)[..., None]
        metal = self.alb * ((np.clip(envm, 0.02, None) * 1.25 + spec * 0.6 * g + 0.10 * light) * (0.35 + 0.65 * occ))[..., None]
        c = plastic * (1 - M) + metal * M + self.emit
        c = np.clip(c * expo, 0, None)
        c = np.where(c < 0.7, c, 0.7 + (1 - np.exp(-(c - 0.7) * 2.2)) * 0.32)
        c = np.clip(c, 0, 1) ** (1 / 2.2)
        a = self.a
        if drop:
            s = blur(np.roll(self.a, int(3 * SS), 0), drop * SS) * 0.75
            a2 = a + s * (1 - a)
            c = c * (a / np.maximum(a2, 1e-4))[..., None]
            a = a2
        rgba = np.dstack([c, a])
        im = Image.fromarray((np.clip(rgba, 0, 1) * 255 + 0.5).astype(np.uint8), 'RGBA')
        # premultiplied resize keeps the edges clean
        p = np.asarray(im).astype(np.float32); p[..., :3] *= p[..., 3:] / 255
        p = p.reshape(self.h, SS, self.w, SS, 4).mean((1, 3))
        p[..., :3] /= np.maximum(p[..., 3:] / 255, 1e-3)
        return Image.fromarray(np.clip(p, 0, 255).astype(np.uint8), 'RGBA')


def glass(s, d):
    m = smooth(.5, -.5, d)
    sweep = smooth(26, -26, (s.x * .8 + s.y) % 330 - 110) * smooth(-60, -20, (s.x * .8 + s.y) % 330 - 110)
    s.emit += (m * (.012 + .05 * sweep))[..., None]


def screws(s, pts, r=8):
    for x, y in pts:
        s.slab(s.circ(x, y, r), -4, 2, '101010', .3)
        s.slab(s.circ(x, y, r - 2), 2, 2, '8e9092', .7, .9)
        s.paint(smooth(.6, -.6, np.minimum(s.rr(x, y, r * 1.5, 1.8, .4), s.rr(x, y, 1.8, r * 1.5, .4))), '151515', .1, 0)


def lens(s, cx, cy, R, ring='b9bcc0', name=''):
    s.slab(s.circ(cx, cy, R), 16, 8, ring, .75, 1)
    s.slab(s.circ(cx, cy, R * .86), -9, 4, '141416', .5)
    s.slab(s.circ(cx, cy, R * .80), 8, 5, '1d1d20', .5)
    if name:
        for i, ch in enumerate(name):
            a = -np.pi * .5 + (i - len(name) / 2) * .135
            s.text(ch, cx + np.cos(a) * R * .70, cy + np.sin(a) * R * .70, R * .115, 'd8d8d4', 'barlow_semibold', rot=-np.degrees(a) - 90)
    s.slab(s.circ(cx, cy, R * .60), -8, 5, '0a0a0c', .7)
    s.slab(s.circ(cx, cy, R * .48), 7, R * .40, '08080c', .97)
    d = np.hypot(s.x - cx, s.y - cy) / (R * .48)
    m = smooth(1.0, .92, d)
    dx, dy = (s.x - cx) / R, (s.y - cy) / R
    s.emit += (m * np.exp(-(((dx + .13) / .17) ** 2 + ((dy + .17) / .09) ** 2)))[..., None] * hexc('8fb4ff') * .85
    s.emit += (m * np.exp(-(((dx - .13) / .10) ** 2 + ((dy - .17) / .06) ** 2)))[..., None] * hexc('c06cff') * .5
    s.emit += (m * smooth(.35, .8, d) * .16)[..., None] * hexc('4a5cff')
    s.emit += (m * smooth(.36, .33, d) * .04)[..., None] * hexc('ff9a5a')


# ---------------------------------------------------------------- keys ----
def key(w, h, r, color, down, ring='black', gloss=0.4, metal=0.0, grain=0.04, dome=0.0, round_=False):
    """A key in its well; `down` = pressed. Neutral keys are tinted by the app, the black well stays black."""
    s = Scene(w, h)
    cx, cy, pad = w / 2, h / 2, 10
    f = (lambda k: s.circ(cx, cy, w / 2 - k)) if round_ else (lambda k: s.rr(cx, cy, w - 2 * k, h - 2 * k, max(r - k * .55, 5)))
    if ring == 'chrome':
        s.slab(f(pad), 8, 8, 'c9ccd0', .85, 1); s.slab(f(pad + 13), -11, 4, '08080a', .1); k = pad + 17
    elif ring == 'thick':
        s.slab(f(pad), 7, 9, '1b1b1d', .55, 0, .02); s.slab(f(pad + 20), -11, 5, '060607', .1); k = pad + 25
    else:
        s.slab(f(pad), 4, 4, '161617', .45, 0, .02); s.slab(f(pad + 6), -9, 4, '060607', .1); k = pad + 10
    s.slab(f(k + (1.5 if down else 0)), 5 if down else 14, 8 if down else 11, color, gloss, metal, grain, dish=-dome if dome else 4.0)
    return s.render(drop=4, expo=.74 if down else 1.0)


# -------------------------------------------------------------- materials ----
def surface(s, kind, n=None, mask=None):
    """Height and gloss of a material, as (height, albedo factor, gloss, metal)."""
    r, S = s.rng, s.z.shape
    def nz(k):
        a = blur(r.standard_normal(S).astype(np.float32), k * SS if np.isscalar(k) else (k[0] * SS, k[1] * SS), mode='wrap')
        return a / a.std()
    one = np.ones(S, np.float32)
    if kind == 'PEBBLE': return np.clip(nz(2.4), -1.2, 2.2) * .55 + nz(1.0) * .14, one, .30, 0
    if kind == 'SATIN': return nz(.9) * .06, 1 + nz(.8) * .03, .45, .30
    if kind == 'BRUSHED':
        a = nz((.45, 60)); return a * .035, 1 + a * .09, .6, .5
    if kind == 'LEATHER':
        from scipy.spatial import cKDTree
        H, W = S; N = int(3400 * H * W / (1024 * 1024))
        p = r.random((N, 2)) * (H, W)
        yx = np.mgrid[0:H, 0:W].reshape(2, -1).T
        d, _ = cKDTree(p, boxsize=(H, W)).query(yx, k=2)
        e = (d[:, 1] - d[:, 0]).reshape(H, W) / SS
        return smooth(0, 3.0, e).astype(np.float32) * 1.15 + nz(1.0) * .08, one, .42, 0
    if kind == 'ENAMEL': return nz(3.2) * .36, 1 + nz(14) * .03, .4, 0
    if kind == 'WOOD':
        a, b = nz((1.1, 90)), nz((7, 120)); return a * .10, np.clip(1 + a * .10 + b * .16, .4, 1.5), .5, 0
    if kind == 'CARD': return nz(1.1) * .05 + nz((.6, 8)) * .03, 1 + nz(.9) * .02, .22, 0
    return nz(.8) * .05, 1 + nz(.7) * .02, .46, 0           # SOFT


def material(kind):
    s = Scene(512, 512, wrap=True, seed=7)
    s.a[:] = 1
    z, a, g, m = surface(s, kind)
    s.z = z; s.alb[:] = hexc('dcdcdc') * a[..., None]; s.gloss[:] = g; s.metal[:] = m
    im = np.asarray(s.render(ao=1.0).convert('RGB'), np.float32)
    im *= 205 / im.mean()                                   # equal brightness, so a tint gives the same colour on each
    return Image.fromarray(np.clip(im, 0, 255).astype(np.uint8))


# ---------------------------------------------------------------- cameras ----
W, H = 440, 330


def lum(c):
    return float(hexc(c) @ np.array([.21, .72, .07]))


def mix(a, b, t):
    A, B = (np.array([int(x[i:i + 2], 16) for i in (0, 2, 4)]) for x in (a, b))
    return ''.join('%02x' % int(round(v)) for v in A * (1 - t) + B * t)


def wrap(s, d, kind, color):
    """Cover the region d<0 with a material."""
    z, a, g, m = surface(s, kind)
    k = smooth(.5, -.5, d)
    s.tex = s.tex * (1 - k) + z * k
    s.paint(k, hexc(color) * a[..., None], g, m)


def ink(c):
    return '1d1c1a' if lum(c) > .22 else 'f2efe6'


def label(s, name, cx, cy, size, color, width=None):
    f = ImageFont.truetype(f'{FONT}/barlow_bold.ttf', 100)
    if width: size = min(size, width / (f.getlength(name) / 100))
    s.text(name, cx, cy, size, color)


def flash_window(s, cx, cy, w, h):
    s.slab(s.rr(cx, cy, w + 10, h + 10, 7), -3, 2, '101012', .5)
    s.slab(s.rr(cx, cy, w, h, 5), 3, 3, 'e8eaec', .92)
    for i in range(int(w // 6)): s.paint(smooth(.5, -.5, s.rr(cx - w / 2 + 4 + i * 6, cy, 1.3, h - 4, .3)), 'b2b8c0')


def finder(s, cx, cy, w, h, ring='17181a'):
    s.slab(s.rr(cx, cy, w + 12, h + 12, 6), 3, 3, ring, .5)
    s.slab(s.rr(cx, cy, w, h, 4), -5, 2, '07080a', .95)
    s.emit += (smooth(.5, -.5, s.rr(cx, cy, w, h, 4)) * smooth(cy + h / 2, cy - h / 2, s.y) * .10)[..., None] * hexc('8fb4ff')


def small_lens(s, cx, cy, R, ring='1a1a1c'):
    s.slab(s.circ(cx, cy, R), 8, 7, ring, .5); s.slab(s.circ(cx, cy, R * .74), -7, 5, '101012', .6)
    s.slab(s.circ(cx, cy, R * .46), 4, R * .34, '08080c', .97)
    d = np.hypot(s.x - cx, s.y - cy) / (R * .46); m = smooth(1, .9, d)
    s.emit += (m * np.exp(-(((s.x - cx + R * .13) / (R * .17)) ** 2 + ((s.y - cy + R * .17) / (R * .09)) ** 2)))[..., None] * hexc('9fc0ff') * .8


def c_disposable(s, p, col, acc, kind, name):
    s.slab(s.rr(358, 62, 54, 26, 8), 8, 5, '1c1c1e', .4)                         # film counter / shutter hump
    s.slab(s.rr(220, 178, 396, 232, 20), 14, 12, '1d1d1f', .4, 0, .05)
    w = s.rr(220, 184, 384, 196, 10)
    s.slab(w, 3, 2, col, .22); wrap(s, w, kind, col)
    wave = s.y - (238 + 14 * np.sin(s.x / 48.0) - (s.x - 220) * .10)
    s.paint(smooth(.6, -.6, np.maximum(w, -wave)), acc)
    s.paint(smooth(.6, -.6, np.maximum(w, np.abs(wave + 9) - 3)), mix(col, 'ffffff', .65))
    label(s, name.upper(), 92, 118, 34, ink(col), 118)
    s.text('27 EXP', 92, 146, 17, ink(col), 'barlow_semibold')
    s.slab(s.circ(216, 176, 72), 8, 8, '19191b', .45, 0, .04)
    small_lens(s, 216, 176, 50)
    finder(s, 216, 74, 46, 24)
    flash_window(s, 340, 128, 72, 42)
    s.slab(s.circ(398, 206, 15), 5, 5, '2a2a2c', .4)
    for a in np.linspace(0, 6.2, 20): s.slab(s.circ(398 + 14 * np.cos(a), 206 + 14 * np.sin(a), 2), 2, 1.5, '111111', .3)


def c_compact(s, p, col, acc, kind, name):
    s.slab(s.rr(118, 50, 58, 22, 9), 9, 6, 'cfd2d6', .8, 1)
    s.slab(s.rr(220, 180, 404, 236, 34), 17, 16, col, .45); wrap(s, s.rr(220, 180, 388, 220, 28), kind, col)
    s.slab(s.rr(62, 180, 54, 190, 20), 5, 9, mix(col, '101010', .72), .4); wrap(s, s.rr(62, 180, 48, 184, 18), 'PEBBLE', mix(col, '101010', .75))
    s.paint(smooth(.6, -.6, s.rr(262, 283, 280, 5, 2)), acc, .5)
    lens(s, 226, 190, 88, 'c4c7cb', name='RT AF ZOOM 35-70mm')
    finder(s, 226, 82, 44, 22)
    flash_window(s, 356, 98, 66, 34)
    s.slab(s.circ(352, 150, 6), -3, 2, '0b0b0d', .8); s.slab(s.circ(372, 150, 4), 2, 3, 'd8432b', .8)
    label(s, name.upper(), 356, 262, 21, ink(col), 92)


def c_rangefinder(s, p, col, acc, kind, name):
    s.slab(s.rr(92, 52, 44, 26, 6), 12, 6, 'c9ccd0', .8, 1); s.slab(s.rr(318, 54, 52, 24, 6), 12, 6, 'c9ccd0', .8, 1)
    s.slab(s.rr(368, 58, 24, 16, 6), 8, 5, 'dfe2e5', .85, 1)
    s.slab(s.rr(220, 184, 408, 236, 24), 16, 13, 'bfc2c6', .62, .8, .01)
    band = s.rr(220, 194, 404, 142, 3)
    s.slab(band, 3, 2, col, .4); wrap(s, band, kind, col)
    s.slab(s.rr(220, 98, 396, 3, 1), -1.5, 1, '6a6d72', .5, .6)
    finder(s, 342, 98, 42, 26, '2a2b2e'); finder(s, 222, 92, 30, 14, '2a2b2e'); s.slab(s.circ(122, 98, 9), -3, 2, '0a0b0d', .95)
    label(s, name, 172, 72, 17, '2a2c30', 88)
    lens(s, 214, 196, 92, 'c9ccd0', name='RT 40mm 1:1.7')
    s.slab(np.abs(s.circ(214, 196, 84)) - 2.2, 1, 1, acc, .5)
    s.slab(s.circ(372, 156, 7), 3, 4, acc, .7)


def c_slr(s, p, col, acc, kind, name):
    top = mix(col, '1c1c1e', .72)
    s.slab(np.maximum(s.rr(220, 74, 148, 92, 16), -(s.y - 34) + np.abs(s.x - 220) * .0), 14, 13, top, .5)
    s.slab(s.rr(84, 74, 56, 26, 7), 10, 6, '2a2a2d', .5); s.slab(s.rr(350, 72, 60, 24, 7), 12, 6, '2a2a2d', .5)
    for i in range(12): s.slab(s.rr(324 + i * 4.7, 72, 1.6, 20, .5), -1.5, .8, '101010', .3)
    s.slab(s.rr(396, 74, 20, 16, 6), 9, 5, 'cfd2d6', .85, 1)
    s.slab(s.rr(220, 192, 412, 224, 24), 15, 12, top, .5)
    band = s.rr(220, 200, 408, 146, 3)
    s.slab(band, 3, 2, col, .4); wrap(s, band, kind, col)
    label(s, name.upper(), 220, 58, 19, 'f0eee6', 118)
    lens(s, 220, 206, 104, '26272a', name='RT MULTI COATED 50mm 1:1.4')
    s.slab(np.abs(s.circ(220, 206, 95)) - 2.4, 1, 1, acc, .5)
    for a in np.linspace(0, 2 * np.pi, 60, endpoint=False):
        s.slab(s.circ(220 + 101 * np.cos(a), 206 + 101 * np.sin(a), 1.5), -2, 1, '0d0d0e', .3)
    s.slab(s.rr(66, 206, 34, 128, 14), 6, 9, mix(top, '000000', .3), .4); s.slab(s.circ(372, 152, 6), 3, 4, acc, .7)


def c_instant(s, p, col, acc, kind, name):
    s.slab(s.rr(220, 172, 330, 296, 58), 20, 26, col, .5, 0, .01); wrap(s, s.rr(220, 172, 306, 272, 46), kind, col)
    s.slab(s.rr(220, 286, 236, 14, 6), -5, 3, '0c0c0e', .3)
    s.slab(s.circ(208, 176, 90), 7, 12, mix(col, 'ffffff', .45), .55)
    lens(s, 208, 176, 74, acc, name='RT INSTANT 60mm')
    flash_window(s, 314, 82, 62, 44); finder(s, 128, 66, 36, 30)
    s.slab(s.circ(336, 170, 21), 7, 6, 'd5d8dc', .8, 1); s.slab(s.circ(336, 170, 16), 4, 9, acc, .7)
    for i, c in enumerate((acc, mix(acc, col, .4), mix(acc, col, .7))):
        s.paint(smooth(.5, -.5, np.maximum(s.rr(220, 172, 326, 292, 56), np.abs(s.y - 262 - i * 6) - 2.2)), c, .4)
    label(s, name, 330, 246, 17, ink(col), 82)


def c_folding(s, p, col, acc, kind, name):
    wood = kind == 'WOOD'; trim = 'c89b4a' if wood else 'c9ccd0'
    s.slab(s.rr(220, 166, 330, 296, 14), 14, 9, trim if not wood else col, .6, 0 if wood else 1)
    if wood: wrap(s, s.rr(220, 166, 326, 292, 12), kind, col)
    inner = s.rr(220, 166, 300, 266, 8); s.slab(inner, 3, 2, col, .4); wrap(s, inner, kind, col)
    for i in range(9):                                       # bellows
        k = 200 - i * 11
        s.slab(s.rr(220, 160, k + 20, k + 8, 9), 5 if i % 2 == 0 else -1, 5, '231d1c' if not wood else '3a1512', .35)
    s.slab(s.rr(220, 160, 118, 118, 8), 8, 5, col if wood else trim, .6, 0 if wood else 1)
    if wood: wrap(s, s.rr(220, 160, 112, 112, 6), kind, mix(col, 'ffffff', .12))
    lens(s, 220, 160, 50, trim)
    for x, y in ((82, 42), (358, 42), (82, 290), (358, 290)):
        s.slab(s.rr(x, y, 34, 34, 5), 3, 3, trim, .8, 1); s.slab(s.circ(x, y, 5), 2, 3, mix(trim, '000000', .3), .8, 1)
    if not wood: finder(s, 220, 26, 40, 18)
    s.slab(s.rr(220, 280, 124, 24, 5), 3, 2, trim, .75, 1); label(s, name.upper(), 220, 280, 16, '2a2118', 108)


def c_toy(s, p, col, acc, kind, name):
    s.slab(s.rr(92, 46, 58, 26, 10), 10, 7, acc, .6)
    for i in range(9): s.slab(s.rr(68 + i * 6, 46, 2, 20, .8), -1.5, 1, mix(acc, '000000', .35), .4)
    s.slab(s.rr(330, 50, 66, 18, 5), 6, 4, '1c1c1e', .5)
    s.slab(s.rr(220, 180, 392, 240, 30), 18, 18, col, .55); wrap(s, s.rr(220, 180, 372, 220, 24), kind, col)
    top = np.maximum(s.rr(220, 180, 384, 232, 26), s.y - 112)
    s.slab(top, 3, 4, '1f1f22', .45, 0, .05)
    s.slab(s.circ(212, 194, 96), 9, 10, mix(col, 'ffffff', .25), .55)
    small_lens(s, 212, 194, 80, '1d1d20')
    s.slab(np.abs(s.circ(212, 194, 87)) - 3, 2, 2, acc, .6)
    for i, t in enumerate(('B', 'N')): s.text(t, 128 + i * 168, 268, 18, ink(col))
    finder(s, 212, 86, 44, 26); flash_window(s, 334, 88, 60, 28)
    label(s, name.upper(), 104, 88, 24, 'f4f0e4', 104)
    s.slab(s.circ(356, 170, 14), 6, 7, acc, .7)


def c_movie(s, p, col, acc, kind, name):
    pro = kind == 'PEBBLE'
    if pro:
        for x in (188, 300):                                 # two magazines
            s.slab(s.circ(x, 82, 62), 12, 8, col, .45); s.slab(s.circ(x, 82, 52), -2, 2, mix(col, '000000', .25), .45)
            s.slab(s.circ(x, 82, 18), 5, 5, 'b9bcc0', .8, 1); s.slab(s.circ(x, 82, 6), -3, 2, '101010', .4)
    else:
        s.slab(s.rr(252, 272, 74, 100, 20), 12, 12, '1e1e20', .4, 0, .10)          # pistol grip
        s.slab(s.rr(212, 250, 16, 28, 6), 6, 5, 'd0141d', .7)
    y = 200 if pro else 146
    s.slab(s.rr(262, y, 262, 142 if pro else 172, 16), 16, 11, col, .45); wrap(s, s.rr(262, y, 246, 126 if pro else 156, 12), kind, col)
    d = s.rr(300, y + 4, 128, 104 if pro else 122, 12); s.slab(np.abs(d) - 1.6, -2, 1, '0d0d0e', .4)
    s.slab(s.circ(300, y + 4, 36), 3, 4, 'c4c7cb', .75, 1); s.slab(s.circ(300, y + 4, 28), 1, 2, acc, .5); s.slab(s.circ(300, y + 4, 7), -3, 2, '141414', .4)
    s.slab(s.rr(404, y - 40, 46, 38, 9), 12, 9, '1c1c1e', .45)                       # eyecup
    for i, (x, w_, h_, c) in enumerate(((112, 60, 112, '202124'), (78, 34, 96, 'b9bcc0'), (50, 30, 116, '1a1b1d'))):   # lens barrel from the side
        k = np.sqrt(np.clip(1 - ((s.y - (y - 8)) / (h_ / 2)) ** 2, 0, 1)) * 26
        m = smooth(.5, -.5, s.rr(x, y - 8, w_, h_, 5)); s.z = s.z * (1 - m) + (k + 4) * m; s.tex *= 1 - m
        s.paint(m, c, .6, 1 if c == 'b9bcc0' else 0, 0); s.a = np.maximum(s.a, m)
        for j in range(int(w_ // 6)): s.z -= smooth(.6, -.6, s.rr(x - w_ / 2 + 4 + j * 6, y - 8, 1.4, h_, .3)) * (1.5 if c != 'b9bcc0' else 0)
    label(s, name.upper(), 214, y - (44 if pro else 58), 22, 'f0e8d6' if lum(col) < .3 else '222222', 86)


def c_digital(s, p, col, acc, kind, name):
    s.slab(s.rr(336, 50, 66, 24, 9), 10, 6, 'd5d7d9', .8, 1); s.slab(s.rr(276, 54, 26, 14, 6), 6, 4, 'aeb2b7', .8, 1)
    s.slab(s.rr(220, 184, 404, 236, 30), 18, 16, col, .5, .5); wrap(s, s.rr(220, 184, 390, 222, 26), kind, col)
    s.slab(s.rr(60, 184, 62, 232, 26), 3, 8, mix(col, '000000', .15), .5, .6)
    lens(s, 246, 194, 96, 'b9bcc0', name='RT ZOOM LENS 5.8-17.4mm')
    flash_window(s, 146, 100, 70, 32); finder(s, 366, 98, 28, 18)
    s.slab(s.circ(386, 146, 6), 2, 3, 'd8432b', .8)
    label(s, name.upper(), 60, 184, 20, '2c3036', 48); s.text('CCD', 134, 282, 22, acc); s.text('3.2 MEGA PIXELS', 398, 284, 13, '3a3e44', anchor='rm')


def c_phone(s, p, col, acc, kind, name):
    cx = 220
    s.slab(s.rr(cx, 88, 150, 160, 24), 18, 14, col, .6, .2); wrap(s, s.rr(cx, 88, 140, 150, 20), kind, col)
    s.slab(s.rr(cx, 248, 150, 156, 26), 18, 14, col, .6, .2); wrap(s, s.rr(cx, 248, 140, 146, 22), kind, col)
    s.slab(s.rr(cx, 169, 128, 15, 7), 9, 7, 'c4c9cf', .8, .9)
    s.slab(s.rr(cx, 90, 122, 112, 9), -2, 3, '0c0e11', .9)
    scr = s.rr(cx, 90, 100, 82, 2); m = s.slab(scr, -1, 1, '000000', .9)
    t = np.clip((s.y[..., None] - 49) / 82, 0, 1)
    hill = smooth(1, -1, 112 + 7 * np.sin(s.x * .07) - s.y)[..., None]
    q = (np.floor(s.x / 3) + np.floor(s.y / 3)) % 2
    s.emit += m[..., None] * ((hexc('3d78c4') * (1 - t) + hexc('e8b06a') * t) * (1 - hill) + hexc('27452c') * hill) * (.75 + .05 * q[..., None])
    s.slab(s.rr(cx, 22, 34, 6, 3), -4, 2, '050505', .2)
    s.slab(s.ell(cx, 200, 28, 17), 4, 8, acc, .85, .9); s.slab(s.ell(cx, 200, 11, 7), 3, 5, 'f0f2f4', .9, .9)
    for x, c in ((-50, '2e9a4c'), (50, 'c23530')):
        s.slab(s.ell(cx + x, 204, 17, 9), 4, 6, acc, .8, .8); s.paint(smooth(.6, -.6, s.rr(cx + x, 204, 11, 4, 2)), c, .5, 0)
    for j in range(4):
        for i in range(3):
            y = 230 + j * 23
            s.slab(s.rr(cx + (i - 1) * 43, y, 36, 16, 7), 4, 5, acc, .8, .7); s.text('123456789*0#'[j * 3 + i], cx + (i - 1) * 43, y, 13, '1c2430')


def c_camcorder(s, p, col, acc, kind, name):
    s.slab(s.rr(256, 62, 210, 24, 11), 10, 9, mix(col, '000000', .3), .45, 0, .05)   # carrying handle
    for x in (170, 342): s.slab(s.rr(x, 84, 22, 46, 6), 8, 6, mix(col, '000000', .3), .45)
    s.slab(s.rr(258, 192, 320, 188, 20), 17, 13, col, .45); wrap(s, s.rr(258, 192, 302, 170, 15), kind, col)
    s.slab(s.rr(404, 124, 56, 44, 10), 12, 9, '1c1c1e', .45)                         # eyepiece
    for x, w_, h_, c in ((98, 40, 122, '1d1e20'), (68, 26, 108, 'a9acb1'), (40, 40, 134, '18191b')):
        k = np.sqrt(np.clip(1 - ((s.y - 182) / (h_ / 2)) ** 2, 0, 1)) * 28
        m = smooth(.5, -.5, s.rr(x, 182, w_, h_, 6)); s.z = s.z * (1 - m) + (k + 4) * m; s.tex *= 1 - m
        s.paint(m, c, .6, 1 if c == 'a9acb1' else 0, 0); s.a = np.maximum(s.a, m)
        if c != 'a9acb1':
            for j in range(int(w_ // 7)): s.z -= smooth(.6, -.6, s.rr(x - w_ / 2 + 5 + j * 7, 182, 1.6, h_, .3)) * 1.6
    door = s.rr(272, 190, 176, 116, 9); s.slab(np.abs(door) - 1.8, -2.5, 1.2, '0d0d0e', .4)
    s.slab(s.rr(272, 176, 142, 62, 7), -3, 2, '101012', .5); s.slab(s.rr(272, 176, 136, 56, 6), 2, 2, '0b0b0d', .92)
    for x, r in ((238, 23), (306, 17)):
        s.slab(s.circ(x, 176, r), 1, 1, '1c1410', .75); s.slab(s.circ(x, 176, 9), 3, 2, 'e4e2da', .35); s.slab(s.circ(x, 176, 5), -3, 1.5, '1a1a1a', .2)
    glass(s, s.rr(272, 176, 136, 56, 6))
    for i, c in enumerate((acc, 'e88a2a', 'efc23f') if lum(col) < .2 else (acc,)): s.paint(smooth(.5, -.5, s.rr(272, 226 + i * 6, 150, 6, .5)), c, .5)
    label(s, name.upper(), 386, 236, 20, ink(col), 46)
    s.slab(s.circ(386, 184, 15), 6, 5, '1a1a1c', .5); s.slab(s.circ(386, 184, 11), 4, 7, 'd0141d', .8)


BODIES = {k[2:].upper(): v for k, v in list(globals().items()) if k.startswith('c_')}


def camera(pid):
    p = json.load(open(f'{PROFILES}/{pid}.json')); c = p['card']
    s = Scene(W, H, seed=3)
    BODIES[c['body']](s, p, c['bodyColor'][1:].lower(), c['accentColor'][1:].lower(), c.get('material', 'PEBBLE'), p['name'])
    return s.render(drop=7)


def icon():
    s = Scene(432, 432, bg='242529', seed=3)
    z, a, g, m = surface(s, 'LEATHER'); s.z = z; s.gloss[:] = g
    for i, c in enumerate(('d6452c', 'e88a2a', 'efc23f', '3c8f86')):
        s.paint(smooth(.6, -.6, np.abs(s.y - 196 - i * 14) - 7), c, .45)
    d = smooth(2, -2, s.circ(216, 216, 124)); s.z *= 1 - d
    lens(s, 216, 216, 118, 'c9ccd0')
    return s.render()


# ------------------------------------------------------------------- jobs ----
def jobs():
    J = {}
    for d in (0, 1):
        n = 'down' if d else 'up'
        J[f'key_rect_{n}'] = (key, (300, 190, 34, 'd6d6d4', d), {})
        J[f'key_round_metal_{n}'] = (key, (220, 220, 0, 'c9ccd0', d), dict(round_=True, dome=11, metal=.85, gloss=.7, grain=0))
        J[f'shutter_red_{n}'] = (key, (320, 320, 0, 'd0141d', d), dict(round_=True, ring='thick', dome=16, gloss=.72, grain=0))
        J[f'shutter_chrome_{n}'] = (key, (320, 320, 0, 'd4d7da', d), dict(round_=True, ring='chrome', dome=16, metal=1, gloss=.8, grain=0))
        J[f'shutter_color_{n}'] = (key, (320, 320, 0, 'dcdcda', d), dict(round_=True, ring='thick', dome=16, gloss=.65, grain=0))
    for k in ('CARD', 'PEBBLE', 'SATIN', 'BRUSHED', 'LEATHER', 'ENAMEL', 'SOFT', 'WOOD'): J[f'mat_{k.lower()}'] = (material, (k,), {})
    for pid in json.load(open(f'{PROFILES}/index.json')): J[f'cam_{pid}'] = (camera, (pid,), {})
    J['ic_launcher_art'] = (icon, (), {})
    return J


def run(kv):
    n, (f, a, k) = kv
    f(*a, **k).save(f'{OUT}/{n}.webp', quality=88, method=5)
    return n


if __name__ == '__main__':
    os.makedirs(OUT, exist_ok=True)
    J = {n: j for n, j in jobs().items() if len(sys.argv) < 3 or n.startswith(sys.argv[2])}
    with ProcessPoolExecutor(os.cpu_count()) as ex:
        names = list(ex.map(run, J.items()))
    if len(sys.argv) > 1:
        cols, cw, ch = 7, 300, 236
        sheet = Image.new('RGB', (cols * cw, -(-len(names) // cols) * ch), (92, 88, 82))
        for i, n in enumerate(names):
            im = Image.open(f'{OUT}/{n}.webp').convert('RGBA'); im.thumbnail((cw - 8, ch - 8), Image.LANCZOS)
            sheet.paste(im, (i % cols * cw + 4, i // cols * ch + 4), im)
        sheet.save(sys.argv[1], quality=88)
