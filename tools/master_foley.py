"""Render recorded takes in docs/assets/foley-1.60.json.

Run python tools/master_foley.py INPUTS OUTPUT using NumPy, SciPy and SoundFile.
INPUTS holds the CC0 recordings listed under sources as <id>.<extension>.
The library contains no synthesized layers. Trims refer to milliseconds in the
decoded originals, including the specific public HQ files used for Freesound.
OUTPUT must be a new directory. Review the OGGs before updating the sound pack.
"""
from pathlib import Path
from functools import lru_cache
from hashlib import sha256
from fractions import Fraction
import argparse
import io
import json
import numpy as np
from scipy import signal
import soundfile as sf

# [source, in ms, out ms, offset ms, playback speed, relative dB, low cut, high cut]
def render(cue, loader):
    rate, duration, level, layers, ceiling_db, cut_ms = cue
    length = round(rate * duration / 1000)
    channel = np.zeros(length, dtype=np.float64)
    for key, start, end, offset, speed, gain, lo, hi in layers:
        pcm, hz = loader(key)
        x = pcm[round(start * hz / 1000):round(end * hz / 1000)]
        if len(x) < 20 or x.ndim != 1:
            raise ValueError((key, start, end))
        # Bounded rational resampling for playback rate. No procedural oscillators.
        ratio = Fraction(rate / (hz * speed)).limit_denominator(384)
        x = signal.resample_poly(x, ratio.numerator, ratio.denominator)
        first = round(rate * offset / 1000)
        x = x[:length-first]
        if len(x) < 16:
            raise ValueError((key, first, length))
        if lo:
            x = signal.sosfilt(signal.butter(2, lo, fs=rate, btype='highpass', output='sos'), x)
        if hi and hi < rate * .49:
            x = signal.sosfilt(signal.butter(2, hi, fs=rate, btype='lowpass', output='sos'), x)
        fade = min(int(rate * .0012), len(x) // 5)
        tail = min(int(rate * .075), len(x) // 3)
        x[:fade] *= np.linspace(0, 1, fade)**.8
        x[-tail:] *= np.linspace(1, 0, tail)**1.5
        if np.max(np.abs(x)) < 1e-5:
            raise ValueError("Silent input " + key)
        # Match the strongest 24 ms, not the quiet tail of the sample.
        volume = window_rms(x, int(rate * .024))
        channel[first:first+len(x)] += x * (10**(gain/20)) / max(volume, .00001)
    weight = window_rms(channel, int(rate * .065))
    channel *= (10**(level/20)) / max(.0001, weight)
    peak = np.max(np.abs(channel))
    if peak > .77:
        # Rounded knee only on isolated peaks. Preserve the attack below the knee.
        amp = np.abs(channel)
        mask = amp > .58
        channel[mask] = np.sign(channel[mask]) * (.58 + .20 * np.tanh((amp[mask] - .58)/.20))
    if cut_ms:
        cut = round(rate * cut_ms / 1000)
        channel = channel[cut:]
        fade = min(int(rate * .0018), len(channel))
        channel[:fade] *= np.linspace(0, 1, fade)
    channel[:6] = 0
    channel[-6:] = 0
    return channel.astype('float32'), rate

def render_loop(cue, loader):
    rate = cue['rate']
    length = round(rate * cue['ms'] / 1000)
    overlap = round(rate * cue['overlapMs'] / 1000)
    channel = np.zeros(length, dtype=np.float64)
    for key, start, speed, gain, lo, hi in cue['layers']:
        pcm, hz = loader(key)
        start = round(hz * start / 1000)
        # Extra head and tail for resampling and filter settling, outside the loop.
        count = int((length + overlap + rate * .09) * hz * speed / rate) + 4
        samples = pcm[start:start+count]
        ratio = Fraction(rate / (hz * speed)).limit_denominator(384)
        x = signal.resample_poly(samples, ratio.numerator, ratio.denominator)
        sos = signal.butter(2, [lo, hi], fs=rate, btype='bandpass', output='sos')
        x = signal.sosfilt(sos, x)[round(.046 * rate):][:length+overlap]
        if len(x) != length + overlap:
            raise ValueError('Short loop input ' + key)
        # The period boundary lies in the continuous middle of the take. Blend the
        # extra tail over the head in equal power, with no silent pad at either end.
        theta = np.linspace(0, np.pi / 2, overlap)
        x[:overlap] = x[length:] * np.cos(theta) + x[:overlap] * np.sin(theta)
        x = x[:length]
        x -= np.mean(x)
        channel += x * (10**(gain / 20)) / max(1e-5, np.sqrt(np.mean(x*x)))
    channel *= 10**(cue['rmsDb'] / 20) / np.sqrt(np.mean(channel*channel))
    # Choose a quiet zero crossing for the codec boundary.
    mid = length // 2
    span = rate // 10
    segment = channel[mid-span:mid+span]
    score = np.abs(segment[1:]) + np.abs(segment[:-1]) + np.abs(np.diff(segment))
    first = mid - span + 1 + np.argmin(score)
    channel = np.roll(channel, -first)
    return (.79 * np.tanh(channel / .79)).astype('float32'), rate

def window_rms(x, count):
    count = min(count, len(x))
    squared = np.concatenate(([0.], np.cumsum(x*x, dtype=np.float64)))
    return float(np.sqrt(np.max(squared[count:] - squared[:-count]) / count))

def pcm_file(f):
    samples, hz = sf.read(f, dtype='float64', always_2d=True)
    return samples.mean(axis=1), hz

def encode(cue, loader):
    loop = isinstance(cue, dict)
    x, rate = render_loop(cue, loader) if loop else render(cue, loader)
    for _ in range(7):
        buffer = io.BytesIO()
        sf.write(buffer, x, rate, format='OGG', subtype='VORBIS', compression_level=.62)
        # Keep decoded intersample peaks below -0.9 dB. Re-encode only the original mix.
        decoded, _rate = sf.read(io.BytesIO(buffer.getvalue()))
        true_peak = float(np.max(np.abs(signal.resample_poly(decoded, 3, 1))))
        hot_rms = window_rms(decoded, int(rate * .065))
        ceiling = 1 if loop else 10**(cue[4] / 20)
        if true_peak <= .898 and hot_rms <= ceiling:
            return buffer.getvalue()
        scale = min(.898 / true_peak, ceiling / hot_rms)
        x = x * (.96 * scale)
    raise ValueError('Decoded audio exceeds the peak limit')

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('inputs', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    sheet = Path(__file__).resolve().parents[1] / 'docs/assets/foley-1.60.json'
    plan = json.loads(sheet.read_text(encoding='utf8'))
    args.output.mkdir(parents=True, exist_ok=False)

    @lru_cache(maxsize=128)
    def load(key):
        entry = plan['sources'][key]
        src = args.inputs / (key + '.' + entry['extension'])
        if not src.resolve().is_relative_to(args.inputs.resolve()):
            raise ValueError('Invalid source path')
        if sha256(src.read_bytes()).hexdigest() != entry['sha256']:
            raise ValueError('Unexpected source digest for ' + key)
        return pcm_file(src)

    for name, cue in (plan['cues'] | plan['loops']).items():
        target = args.output / (name + '.ogg')
        if not target.resolve().is_relative_to(args.output.resolve()):
            raise ValueError('Invalid cue path')
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(encode(cue, load))
    print('Rendered', len(plan['cues']) + len(plan['loops']), 'recorded cues')

if __name__ == '__main__':
    main()
