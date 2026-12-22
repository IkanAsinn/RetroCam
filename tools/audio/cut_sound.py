#!/usr/bin/env python3
"""Cuts app/src/main/res/raw/print_eject.ogg out of a real Polaroid SX-70 taking and printing a photo.

Source: freesound.org/s/540889 "SX-70 Polaroid Land Camera Operation" by ExplosiveTamale, CC0 1.0; the file next to this
script is 14.0-17.2 s of the site's preview MP3. Shutter, motor and the gears locking are kept as they are; only the level is
evened out: the knocks are 25 dB louder than the motor, too much for a phone.

Needs: numpy, scipy, ffmpeg.   Usage: python3 tools/audio/cut_sound.py [preview.mp3]
"""
import os, subprocess, sys
import numpy as np
from scipy.signal import butter, sosfiltfilt

SR = 44100
HERE = os.path.dirname(os.path.abspath(__file__))
SOURCE = os.path.join(HERE, 'polaroid_sx70_freesound_540889_cc0.mp3')
OUT = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'res', 'raw', 'print_eject.ogg')
LENGTH = 2.0       # s, from the shutter to the last ring of the housing
MOTOR_RMS = 0.11
CEILING = 0.45


def load(path):
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', path, '-ac', '1', '-ar', str(SR), '-f', 'f32le', '-'], check=True, capture_output=True).stdout
    return np.frombuffer(raw, np.float32).astype(float)


def cut(x):
    x = sosfiltfilt(butter(2, 130, 'high', fs=SR, output='sos'), x)  # rumble a phone speaker cannot play
    start = max(0, int(np.argmax(np.abs(x) > 0.05 * np.abs(x).max()) - 0.01 * SR))
    y = x[start:start + int(LENGTH * SR)].copy()
    motor = np.sqrt((y[int(0.6 * SR):int(1.5 * SR)] ** 2).mean())
    y = np.tanh(y * MOTOR_RMS / motor / CEILING) * CEILING
    y[:220] *= np.linspace(0, 1, 220)
    m = int(0.15 * SR)
    y[-m:] *= np.cos(np.linspace(0, np.pi / 2, m)) ** 2
    return y


def write(y, path, *codec):
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'f32le', '-ar', str(SR), '-ac', '1', '-i', '-', '-map_metadata', '-1',
                    '-fflags', '+bitexact', '-flags:a', '+bitexact', *codec, path], input=y.astype(np.float32).tobytes(), check=True)


if __name__ == '__main__':
    y = cut(load(SOURCE))
    write(y, OUT, '-c:a', 'libvorbis', '-q:a', '5')
    print('%.2f s  peak %.2f  %d bytes' % (len(y) / SR, np.abs(y).max(), os.path.getsize(OUT)))
    if len(sys.argv) > 1:
        write(y, sys.argv[1], '-c:a', 'libmp3lame', '-q:a', '2')
