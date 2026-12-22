"""Synthesize short mono suspension sounds. Requires numpy, scipy and FFmpeg."""
from pathlib import Path
import subprocess
import numpy as np
from scipy import signal

RATE = 44100
OUT = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/blacklight/sounds/vehicles'
RNG = np.random.default_rng(1375)
TAU = 2 * np.pi


def time(seconds):
    return np.arange(round(seconds * RATE)) / RATE


def noise(t, low, high):
    band = signal.butter(3, (low, high), btype='bandpass', fs=RATE, output='sos')
    y = signal.sosfilt(band, RNG.standard_normal(t.shape))
    return y / np.std(y)


def tail(t, delay, attack, decay):
    dt = np.maximum(0, t - delay)
    return (1 - np.exp(-dt / attack)) * np.exp(-dt / decay)


def joint(t, start, fundamental, weight):
    dt = t - start
    thump = np.sin(TAU * (fundamental * dt - .34 * np.exp(-dt.clip(0) * 85)))
    ring = sum(g * np.sin(TAU * f * dt) for f, g in
               [(343, .37), (718, .27), (982, .19), (1650, .13), (2750, .07)])
    return weight * (tail(t, start, .0018, .074) * (thump + .29 * noise(t, 56, 189))
                     + tail(t, start, .00065, .031) * (ring + .24 * noise(t, 760, 4600)))


def save(cue, y):
    y[:45] *= np.linspace(0, 1, 45)
    y[-882:] *= np.linspace(1, 0, 882)
    y = signal.sosfilt(signal.butter(2, 37, fs=RATE, btype='highpass', output='sos'), y)
    y = .82 * np.tanh(y / np.max(np.abs(y)) * 1.56)
    target = OUT / (cue + '.ogg')
    subprocess.run(['ffmpeg', '-nostdin', '-loglevel', 'error', '-y', '-bitexact',
                    '-ar', str(RATE), '-ac', '1', '-f', 'f32le', '-i', 'pipe:0',
                    '-map_metadata', '-1', '-c:a', 'libvorbis', '-q:a', '4',
                    '-bitexact', str(target)], input=y.astype('<f4').tobytes(), check=True)
    print(cue, target.stat().st_size)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    # Valve movement, air dump, then the rubber makes a short scuff.
    t = time(.59)
    y = .46 * joint(t, .002, 121, 1) + .37 * joint(t, .297, 83, 1)
    y += noise(t, 762, 6230) * tail(t, .017, .025, .127) * .47
    y += noise(t, 118, 720) * tail(t, 0, .027, .093) * .43
    save('brake_air', y)

    # The last few links roll over a sprocket at falling cadence.
    t = time(.5)
    y = noise(t, 78, 860) * tail(t, .001, .012, .116) * .18
    for i, (at, gain) in enumerate(((.001, .78), (.067, .65), (.153, .54), (.277, .31))):
        y += joint(t, at, 103 - i * 9, gain)
    y += np.sin(TAU * (820 * t - 475 * t * t)) * tail(t, .006, .04, .103) * .21
    save('brake_tread', y)

    t = time(.38)
    save('strut', joint(t, .001, 82, .91) + joint(t, .041, 128, .62)
         + joint(t, .137, 96, .25) + noise(t, 320, 1540) * tail(t, .024, .018, .071) * .11)
    t = time(.64)
    y = joint(t, .002, 63, 1) + joint(t, .049, 87, .62) + joint(t, .168, 104, .28)
    y += noise(t, 179, 3900) * tail(t, .076, .056, .119) * .18
    save('gear_touch', y)


if __name__ == '__main__':
    main()
