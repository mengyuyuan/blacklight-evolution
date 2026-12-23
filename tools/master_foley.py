"""Render recorded takes in docs/assets/foley-1.60.json.

Run python tools/master_foley.py INPUTS OUTPUT using NumPy, SciPy and SoundFile.
INPUTS holds the CC0 recordings listed under sources as <id>.<extension>.
The library contains no synthesized layers. Trims refer to milliseconds in the
decoded originals, including the specific public HQ files used for Freesound.
The project also holds source archives under art/weapon-audio. Entries marked
preserved are kept byte-for-byte in the game assets with gain in sounds.json.
OUTPUT must be a new directory. Review the OGGs before updating the sound pack.
"""
from pathlib import Path
from functools import lru_cache
from hashlib import sha256
from fractions import Fraction
import argparse
import io
import json
import zipfile
import numpy as np
from scipy import signal, ndimage
import soundfile as sf

# Offline mastering only. No filtering, resampling or analysis on a game thread.
# K-weighting and a sliding 400 ms window, including silence after short sounds.
def momentary(x, hz):
    k = np.tan(np.pi * 1681.974450955533 / hz)
    v = 10 ** (3.999843853973347 / 20)
    b = v ** .4996667741545416
    q = .7071752369554196
    y = signal.lfilter([v+b*k/q+k*k, 2*(k*k-v), v-b*k/q+k*k],
                       [1+k/q+k*k, 2*(k*k-1), 1-k/q+k*k], x)
    k = np.tan(np.pi * 38.13547087602444 / hz)
    q = .5003270373238773
    den = np.array([1+k/q+k*k, 2*(k*k-1), 1-k/q+k*k])
    y = signal.lfilter([1, -2, 1], den / den[0], y)
    n = round(hz * .4)
    return -0.691 + 20*np.log10(max(1e-10, window_rms(np.pad(y, (0, max(0, n-len(y)))), n)))


def master(x, hz, profile):
    # Use octave-wide bands. Leave narrow steel partials and low punch intact.
    low, body_db, edge_db, air_db, target, release = profile
    x = signal.sosfilt(signal.butter(2, low, fs=hz, btype='highpass', output='sos'), x)
    for f, q, db in ((295, .87, body_db), (2670, .83, edge_db), (6620, .82, air_db)):
        if not db:
            continue
        a = 10 ** (db / 40)
        w = 2*np.pi*f/hz
        alpha = np.sin(w) / (2*q)
        mid = -2*np.cos(w)
        x = signal.lfilter([1+alpha*a, mid, 1-alpha*a],
                           [1+alpha/a, mid, 1-alpha/a], x)
    if release > 0:
        # Leave the transient alone. Keep repeated impacts from sustaining a low bed.
        t = np.arange(len(x)) / hz
        x *= 10 ** (-release * np.clip((t-.052)/.24, 0, 1) / 20)
    # Brief safety margins keep Vorbis preroll off the clip boundary. Remove
    # dead air at the very end, well after the last audible release.
    edge = np.flatnonzero(abs(x)>np.max(abs(x))*.002)
    if len(edge):
        x = x[:min(len(x), edge[-1]+round(hz*.084))]
    x = np.pad(x, (round(hz*.005), 0))
    loudness = momentary(x, hz)
    scale = 10 ** ((target-loudness) / 20)
    # Short look-ahead gain envelope on the original waveform. Isolated
    # peaks are ridden down locally, leaving the following body audible.
    pk = np.abs(signal.resample_poly(x, 4, 1)).reshape(-1, 4).max(axis=1)
    radius = max(2, round(hz*.00085))
    pk = ndimage.maximum_filter1d(pk, 2*radius+1)
    for i in range(3):
        gain = np.minimum(scale, .745/np.maximum(pk, 1e-9))
        gain = ndimage.uniform_filter1d(gain, 2*radius-1)
        out = x*gain
        shortfall = target - momentary(out, hz)
        if shortfall < .25:
            break
        scale *= 10 ** (min(shortfall, 2) / 20)
    return out


# [source, in ms, out ms, offset ms, playback speed, relative dB, low cut, high cut]
def render(cue, loader):
    rate, duration, level, layers, ceiling_db, cut_ms = cue[:6]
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
    if len(cue) == 6:
        weight = window_rms(channel, int(rate * .065))
        channel *= (10**(level/20)) / max(.0001, weight)
        if np.max(np.abs(channel)) > .77:
            amp = np.abs(channel)
            mask = amp > .58
            channel[mask] = np.sign(channel[mask]) * (.58 + .20 * np.tanh((amp[mask] - .58)/.20))
    if cut_ms:
        cut = round(rate * cut_ms / 1000)
        channel = channel[cut:]
        fade = min(int(rate * .0018), len(channel))
        channel[:fade] *= np.linspace(0, 1, fade)
    if len(cue) > 6:
        channel = master(channel, rate, cue[6])
        tail = min(len(channel)//4, round(rate*.012))
        channel[-tail:] *= np.linspace(1, 0, tail)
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
        # Keep decoded intersample peaks below -1.0 dB. Re-encode only the original mix.
        decoded, _rate = sf.read(io.BytesIO(buffer.getvalue()))
        true_peak = float(np.max(np.abs(signal.resample_poly(decoded, 4, 1))))
        hot_rms = window_rms(decoded, int(rate * .065))
        ceiling = 1 if loop else 10**(cue[4] / 20)
        if true_peak <= .889 and hot_rms <= ceiling:
            return buffer.getvalue()
        scale = min(.889 / true_peak, ceiling / hot_rms)
        x = x * (.96 * scale)
    raise ValueError('Decoded audio exceeds the peak limit')

def source_bytes(key, entry, project, inputs):
    if 'archive' in entry:
        root = project / 'art/weapon-audio'
        src = root / entry['archive']
        if not src.resolve().is_relative_to(root.resolve()):
            raise ValueError('Invalid archive')
        with zipfile.ZipFile(src) as z:
            data = z.read(entry['input'])
    elif entry['input'].startswith('assets/'):
        root = project / 'src/main/resources'
        src = root / entry['input']
        if not src.resolve().is_relative_to(root.resolve()):
            raise ValueError('Invalid asset')
        data = src.read_bytes()
    else:
        src = inputs / (key + '.' + entry['extension'])
        if not src.resolve().is_relative_to(inputs.resolve()):
            raise ValueError('Invalid source path')
        data = src.read_bytes()
    if sha256(data).hexdigest() != entry['sha256']:
        raise ValueError('Unexpected source digest for ' + key)
    return data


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
        return pcm_file(io.BytesIO(source_bytes(key, entry, sheet.parents[2], args.inputs)))

    for name, item in plan.get('preserved', {}).items():
        target = args.output / (name + '.ogg')
        root = sheet.parents[2] / plan['format']['base']
        src = root / (name + '.ogg')
        if not target.resolve().is_relative_to(args.output.resolve()) or not src.resolve().is_relative_to(root.resolve()):
            raise ValueError('Invalid preserved cue path')
        data = src.read_bytes()
        if sha256(data).hexdigest() != item['sha256']:
            raise ValueError('Unexpected original ' + name)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)

    for name, cue in (plan['cues'] | plan['loops']).items():
        target = args.output / (name + '.ogg')
        if not target.resolve().is_relative_to(args.output.resolve()):
            raise ValueError('Invalid cue path')
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(encode(cue, load))
    print('Rendered', len(plan['cues']) + len(plan['loops']), 'recorded cues')

if __name__ == '__main__':
    main()
