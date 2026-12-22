#!/usr/bin/env python3
"""Cuts app/src/main/res/raw/print_eject.ogg out of a real Polaroid 650 taking and printing a photo.

Source: freesound.org/s/444682 "taking a Polaroid photo" by larspriebe, CC0 1.0 (the site's preview MP3).
The gears lock with loud knocks at the end of the run. They are left out: the steady motor is cross-faded straight into the
moment after the last knock, where the motor spins down.

Needs: numpy, scipy, ffmpeg.   Usage: python3 tools/audio/cut_sound.py [preview.mp3]
"""
import os, subprocess, sys
import numpy as np
from scipy.signal import butter, sosfiltfilt

SR = 44100
HERE = os.path.dirname(os.path.abspath(__file__))
SOURCE = os.path.join(HERE, 'polaroid_650_freesound_444682_cc0.mp3')
OUT = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'res', 'raw', 'print_eject.ogg')
RUN = (0.755, 1.895)   # gears engage, motor runs; the first knock of the end comes at 1.91 s
TAIL = (2.315, 2.66)   # motor spinning down after the last knock
FADE = 0.06


def load(path):
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', path, '-ac', '1', '-ar', str(SR), '-f', 'f32le', '-'], check=True, capture_output=True).stdout
    return np.frombuffer(raw, np.float32).astype(float)


def cut(x, run, tail):
    x = sosfiltfilt(butter(2, 130, 'high', fs=SR, output='sos'), x)  # rumble a phone speaker cannot play
    a, b = (x[int(s * SR):int(e * SR)].copy() for s, e in (run, tail))
    n = int(FADE * SR)
    b *= min(1.6, np.sqrt((a[-n:] ** 2).mean() / (b[:n] ** 2).mean()))
    w = np.linspace(0, np.pi / 2, n)
    y = np.concatenate([a[:-n], a[-n:] * np.cos(w) + b[:n] * np.sin(w), b[n:]])
    motor = np.sqrt((a[len(a) // 3:] ** 2).mean())
    y = np.tanh(y * 0.12 / motor / 0.6) * 0.6                          # the knocks at the start stay, but do not startle
    y[:220] *= np.linspace(0, 1, 220)
    m = int(0.12 * SR)
    y[-m:] *= np.cos(np.linspace(0, np.pi / 2, m)) ** 2
    return y


def write(y, path, *codec):
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'f32le', '-ar', str(SR), '-ac', '1', '-i', '-', '-map_metadata', '-1',
                    '-fflags', '+bitexact', '-flags:a', '+bitexact', *codec, path], input=y.astype(np.float32).tobytes(), check=True)


if __name__ == '__main__':
    y = cut(load(SOURCE), RUN, TAIL)
    write(y, OUT, '-c:a', 'libvorbis', '-q:a', '5')
    print('%.2f s  peak %.2f  %d bytes' % (len(y) / SR, np.abs(y).max(), os.path.getsize(OUT)))
    if len(sys.argv) > 1:
        write(y, sys.argv[1], '-c:a', 'libmp3lame', '-q:a', '2')
