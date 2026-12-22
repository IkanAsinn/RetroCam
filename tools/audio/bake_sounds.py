#!/usr/bin/env python3
"""Synthesises what a camera does after the click: winding, ejecting, saving. No recordings and no samples are used.

Mechanical parts are modelled as knocks (a few damped resonances plus a noise burst); motors as a buzzing pulse train with
gear noise whose pitch follows the motor speed. Output: app/src/main/res/raw/wind_*.ogg, mono 44.1 kHz.
The instant camera's motor runs exactly as long as the paper of PrintOverlay takes to come out (950 ms).

Needs: numpy, scipy, ffmpeg.   Usage: python3 tools/audio/bake_sounds.py [preview.mp3]
"""
import os, subprocess, sys, tempfile
import numpy as np
from scipy.io import wavfile
from scipy.signal import butter, sosfiltfilt

SR = 44100
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'res', 'raw')
PLASTIC = [(1150, 1.0, 260), (2350, 0.7, 380), (3900, 0.45, 520), (6100, 0.2, 700)]     # Hz, level, decay 1/s
METAL = [(780, 0.6, 120), (1830, 1.0, 170), (3260, 0.7, 220), (5450, 0.5, 300), (7900, 0.25, 420)]
CASE = [(170, 1.0, 55), (330, 0.7, 80), (610, 0.4, 130)]
WOOD = [(210, 1.0, 60), (480, 0.8, 95), (930, 0.45, 160), (1700, 0.2, 260)]


class Track:
    def __init__(self, seconds, seed):
        self.x = np.zeros(int(seconds * SR))
        self.rng = np.random.default_rng(seed)

    def add(self, t, y, gain=1.0):
        i = int(t * SR)
        n = min(len(y), len(self.x) - i)
        if n > 0:
            self.x[i:i + n] += y[:n] * gain

    def knock(self, t, modes, gain=1.0, noise=0.5, spread=0.03):
        """One part hitting another; every hit is slightly different."""
        n = int(0.09 * SR)
        s = np.arange(n) / SR
        y = np.zeros(n)
        for f, a, d in modes:
            f *= 1 + self.rng.uniform(-spread, spread)
            y += a * np.exp(-d * s) * np.sin(2 * np.pi * f * s + self.rng.uniform(0, 0.6))
        y += noise * 1.6 * self.rng.normal(size=n) * np.exp(-900 * s)
        self.add(t, y * np.minimum(s / 0.0004, 1), gain)

    def hiss(self, t, seconds, lo, hi, gain, attack=0.03, release=0.05):
        """Friction: band-limited noise."""
        n = int(seconds * SR)
        y = sosfiltfilt(butter(2, [lo, hi], 'band', fs=SR, output='sos'), self.rng.normal(size=n))
        self.add(t, y / np.std(y) * envelope(n, attack, release), gain)

    def motor(self, t, seconds, hz, gain, attack=0.06, release=0.09, gears=11, load=0.0):
        """Small DC motor and its gear train; [load] slows it down in the middle."""
        n = int(seconds * SR)
        e = envelope(n, attack, release)
        mid = np.sin(np.linspace(0, np.pi, n))
        wobble = 1 + 0.012 * np.sin(2 * np.pi * 13 * np.arange(n) / SR)
        ph = 2 * np.pi * np.cumsum(hz * (0.45 + 0.55 * e) * (1 - load * mid) * wobble) / SR
        y = sum(np.sin(k * ph + k * k) / k ** 0.8 for k in range(1, 9))
        y += 0.55 * np.sin(gears * ph) + 0.35 * np.sin((gears * 2 + 1) * ph)
        grit = sosfiltfilt(butter(2, [900, 5200], 'band', fs=SR, output='sos'), self.rng.normal(size=n))
        y += 1.3 * grit / np.std(grit) * (0.65 + 0.35 * np.sin(2 * ph))
        self.add(t, y / np.std(y) * e, gain)


def envelope(n, attack, release):
    s = np.arange(n) / SR
    return np.clip(np.minimum(s / attack, (n / SR - s) / release), 0, 1) ** 0.8


def thumbwheel():
    """Disposable and toy cameras: two strokes of the thumb over a plastic ratchet, then the wheel locks."""
    k = Track(1.0, 1)
    for start, teeth, gap in ((0.0, 8, 0.036), (0.42, 8, 0.034)):
        t = start
        for i in range(teeth):
            k.knock(t, PLASTIC, 0.5 + 0.25 * np.sin(np.pi * i / teeth), noise=0.7, spread=0.05)
            t += gap * k.rng.uniform(0.88, 1.12) * (1.25 if i in (0, teeth - 2) else 1)
        k.hiss(start, teeth * gap, 1800, 6500, 0.045)
    k.knock(0.76, PLASTIC, 0.8)
    k.knock(0.762, CASE, 0.6, noise=0.1)
    return k.x


def motor():
    """Compact camera: the winder pulls the next frame and stops hard."""
    k = Track(1.0, 2)
    k.knock(0.0, PLASTIC, 0.35)
    k.motor(0.01, 0.72, 235, 0.2, load=0.08)
    k.knock(0.73, PLASTIC, 0.55)
    k.knock(0.735, CASE, 0.5, noise=0.1)
    return k.x


def lever():
    """SLR and rangefinder: one stroke of the metal advance lever, and the spring takes it home."""
    k = Track(1.0, 3)
    t = 0.0
    for i in range(13):
        k.knock(t, METAL, 0.16 + 0.16 * np.sin(np.pi * i / 12), noise=0.5)
        t += 0.030 - 0.010 * np.sin(np.pi * i / 12)
    k.hiss(0.0, t, 700, 4200, 0.06, 0.08, 0.05)
    k.knock(t + 0.015, METAL, 0.6)
    k.knock(t + 0.017, CASE, 0.8, noise=0.1)
    k.hiss(t + 0.12, 0.13, 1200, 6000, 0.05, 0.03, 0.02)
    k.knock(t + 0.255, METAL, 0.42)
    k.knock(t + 0.256, CASE, 0.35, noise=0.1)
    return k.x


def eject():
    """Instant camera: rollers push the print out at a steady speed."""
    k = Track(1.15, 4)
    k.knock(0.0, CASE, 0.6)
    k.motor(0.0, 0.95, 172, 0.24, attack=0.05, release=0.06, gears=9, load=0.10)
    k.hiss(0.06, 0.86, 2500, 9000, 0.05)
    k.knock(0.95, PLASTIC, 0.6)
    k.knock(0.955, CASE, 0.7, noise=0.1)
    return k.x


def reel():
    """Movie camera: the claw pulls frame after frame through the gate."""
    k = Track(0.95, 5)
    t = 0.0
    while t < 0.72:
        k.knock(t, METAL, 0.26, noise=0.8, spread=0.02)
        k.knock(t + 0.021, PLASTIC, 0.16, noise=0.6)
        t += 1 / 18 if t > 0.1 else 1 / 14
    k.motor(0.0, 0.78, 118, 0.09, attack=0.1, release=0.16)
    k.knock(0.80, CASE, 0.5)
    return k.x


def tape():
    """Camcorder: the solenoid drops, the head drum spins, the tape stops."""
    k = Track(1.0, 6)
    k.knock(0.0, CASE, 0.8)
    k.knock(0.03, PLASTIC, 0.4)
    k.motor(0.06, 0.66, 310, 0.09, attack=0.16, release=0.22, gears=6)
    k.hiss(0.08, 0.62, 3000, 9000, 0.035, 0.12, 0.2)
    k.knock(0.76, PLASTIC, 0.4)
    k.knock(0.775, CASE, 0.6)
    return k.x


def chip():
    """Digital camera: the lens motor twitches and the camera confirms the saved file."""
    k = Track(0.55, 7)
    k.motor(0.0, 0.12, 420, 0.06, attack=0.02, release=0.04)
    for t, f in ((0.20, 1568), (0.29, 2093)):
        n = int(0.075 * SR)
        s = np.arange(n) / SR
        k.add(t, (np.sin(2 * np.pi * f * s) + 0.25 * np.sin(6 * np.pi * f * s)) * envelope(n, 0.004, 0.03), 0.3)
    return k.x


def plate():
    """Plate camera: the wooden dark slide is pushed back in."""
    k = Track(0.95, 8)
    k.knock(0.0, WOOD, 0.4)
    k.hiss(0.05, 0.5, 350, 2600, 0.11, 0.15, 0.05)
    k.knock(0.56, WOOD, 1.0)
    k.knock(0.70, METAL, 0.22)
    return k.x


SOUNDS = [thumbwheel, motor, lever, eject, reel, tape, chip, plate]


def master(x):
    """Same loudness for every camera, softly limited, no rumble a phone speaker cannot play."""
    x = sosfiltfilt(butter(2, [140, 14000], 'band', fs=SR, output='sos'), x)
    frames = x[:len(x) // 1024 * 1024].reshape(-1, 1024)
    rms = np.sqrt((frames ** 2).mean(1))
    x = np.tanh(x * 0.11 / np.sqrt((rms[rms > rms.max() * 0.1] ** 2).mean()) * 1.1) / 1.1
    x *= min(1, 0.8 / np.abs(x).max())
    x[-400:] *= np.linspace(1, 0, 400)
    return x


def write(x, path, *codec):
    with tempfile.TemporaryDirectory() as d:
        wav = os.path.join(d, 'a.wav')
        wavfile.write(wav, SR, (x * 32767).astype(np.int16))
        subprocess.check_call(['ffmpeg', '-v', 'error', '-y', '-i', wav, '-map_metadata', '-1', '-fflags', '+bitexact', '-flags:a', '+bitexact', *codec, path])


if __name__ == '__main__':
    os.makedirs(OUT, exist_ok=True)
    reelout = []
    for f in SOUNDS:
        x = master(f())
        p = os.path.join(OUT, 'wind_%s.ogg' % f.__name__)
        write(x, p, '-c:a', 'libvorbis', '-q:a', '4')
        print('%-11s %.2f s  peak %.2f  rms %.3f  %d bytes' % (f.__name__, len(x) / SR, np.abs(x).max(), np.sqrt((x ** 2).mean()), os.path.getsize(p)))
        reelout += [x, np.zeros(int(0.8 * SR))]
    if len(sys.argv) > 1:
        write(np.concatenate(reelout), sys.argv[1], '-c:a', 'libmp3lame', '-q:a', '3')
