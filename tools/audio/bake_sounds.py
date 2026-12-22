#!/usr/bin/env python3
"""Synthesises the sound after the click: an instant camera pushing out the print. No recordings and no samples are used.

Mechanical parts are modelled as knocks (a few damped resonances plus a noise burst); the motor as a buzzing pulse train with
gear noise whose pitch follows the motor speed. Output: app/src/main/res/raw/print_eject.ogg, mono 44.1 kHz.
The motor runs as long as the instant paper of PrintOverlay takes to come out (950 ms).

Needs: numpy, scipy, ffmpeg.   Usage: python3 tools/audio/bake_sounds.py [preview.mp3]
"""
import os, subprocess, sys, tempfile
import numpy as np
from scipy.io import wavfile
from scipy.signal import butter, sosfiltfilt

SR = 44100
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'res', 'raw')
PLASTIC = [(1150, 1.0, 260), (2350, 0.7, 380), (3900, 0.45, 520), (6100, 0.2, 700)]     # Hz, level, decay 1/s
CASE = [(170, 1.0, 55), (330, 0.7, 80), (610, 0.4, 130)]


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


def print_eject():
    """Instant camera: the pick arm grabs the sheet, the rollers squeeze it out at a steady speed, the gears stop."""
    k = Track(1.25, 4)
    k.knock(0.0, PLASTIC, 0.35)
    k.knock(0.004, CASE, 0.7, noise=0.1)
    k.motor(0.03, 0.94, 165, 0.24, attack=0.07, release=0.10, gears=9, load=0.12)
    k.hiss(0.10, 0.80, 2500, 8000, 0.04, 0.08, 0.08)   # paper between the rollers
    for i in range(24):                                # gear teeth
        k.knock(0.08 + i * 0.036, PLASTIC, 0.05, noise=0.4)
    k.knock(0.95, PLASTIC, 0.4)
    k.knock(0.955, CASE, 0.6, noise=0.1)
    return k.x


def master(x):
    """Softly limited, no rumble a phone speaker cannot play."""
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
    x = master(print_eject())
    p = os.path.join(OUT, 'print_eject.ogg')
    write(x, p, '-c:a', 'libvorbis', '-q:a', '4')
    print('%.2f s  peak %.2f  rms %.3f  %d bytes' % (len(x) / SR, np.abs(x).max(), np.sqrt((x ** 2).mean()), os.path.getsize(p)))
    if len(sys.argv) > 1:
        write(x, sys.argv[1], '-c:a', 'libmp3lame', '-q:a', '3')
