"""Synthesize the arsenal's mono spatial game cues. No input samples.

Run with Python 3, numpy, scipy and soundfile. The optional output directory
is useful for auditioning a set without changing the resources.
"""
import argparse
from pathlib import Path
import numpy as np
from scipy.signal import butter, sosfilt
import soundfile as sf

RATE = 32000
LENGTHS = {
    "carbine": .44, "support": .67, "breach": .66, "launch": 1.03,
    "seek": 1.11, "pressurize": 1.08, "ampoule": .74, "rapid": .65,
    "hellfire": 1.25, "chin": .77, "fragment": 1.14, "thrust_hit": 1.56,
    "guided_hit": 1.99, "heat_wave": 2.21, "steam": 1.63, "aerosol": 1.57,
    "jet_hit": .97, "airburst": 2.08,
}


def cue(key, seed):
    rng = np.random.default_rng(seed)
    n = int(RATE * LENGTHS[key])
    t = np.arange(n) / RATE
    y = np.zeros(n)

    def envelope(start, attack, decay):
        u = np.maximum(0, t - start)
        return -np.expm1(-u / attack) * np.exp(-u / decay)

    def noise(start, gain, low, high, decay, attack=.0007):
        filt = butter(2, (low, high), btype="bandpass", output="sos", fs=RATE)
        z = sosfilt(filt, rng.standard_normal(n))
        y[:] += gain * envelope(start, attack, decay) * z / max(.0001, z.std())

    def pitch(start, gain, a, b, rate, decay, attack=.00075):
        u = np.maximum(0, t - start)
        phase = b * u + (a - b) * rate * (-np.expm1(-u / rate))
        y[:] += gain * envelope(start, attack, decay) * np.sin(2 * np.pi * phase)

    def metal(start, gain, f):
        noise(start, gain * .38, 1100, 8900, .013)
        for fac, amp, tail in ((1, .34, .043), (1.57, .25, .03), (2.81, .19, .017)):
            pitch(start, gain * amp, f * fac, f * fac * .99, .02, tail)

    def crack(start, mass, scale):
        noise(start, .54 * scale, 770, 11500, .011 * mass, .00016)
        noise(start + .003, .57 * scale, 200, 2450, .03 * mass)
        noise(start + .012, .41 * scale, 82, 410, .063 * mass, .003)
        pitch(start + .002, .93 * scale, 320 / mass, 67 / mass, .017 * mass, .047 * mass)
        pitch(start + .008, .35 * scale, 142, 46, .033 * mass, .076 * mass)
        noise(start + .024, .19 * scale, 430, 5100, .084 * mass, .017)

    def jet(start, mass, scale):
        noise(start, .24 * scale, 155, 780, .18 * mass, .032)
        noise(start, .26 * scale, 800, 5150, .14 * mass, .024)
        pitch(start, .13 * scale, 1700, 310, .083 * mass, .093 * mass, .021)
        pitch(start, .19 * scale, 380, 106, .065 * mass, .19 * mass, .015)

    def boom(start, mass, scale):
        crack(start, 1.55 * mass, .85 * scale)
        pitch(start + .008, .91 * scale, 138, 41, .049 * mass, .149 * mass, .003)
        noise(start, .75 * scale, 35, 135, .19 * mass, .018)
        noise(start + .012, .55 * scale, 110, 550, .215 * mass, .038)
        noise(start + .048, .31 * scale, 530, 3800, .146 * mass, .028)

    def grit(start, count, spread, scale):
        for i in range(count):
            dt = spread * rng.random() ** 1.4
            g = scale * (.4 + rng.random() * .5) * (1 - dt / spread * .65)
            noise(start + dt, g, 950, 9300, .004 + .012 * rng.random(), .00025)
            if i % 4 == 0:
                metal(start + dt, g * .91, rng.uniform(720, 2360))

    if key in ("carbine", "support", "chin"):
        m = {"carbine": .74, "support": 1.08, "chin": 1.43}[key]
        crack(.001, m, 1)
        metal(.033 * m, .42, 1620 / m)
        metal(.077 * m, .21, 940 / m)
        noise(.046, .19, 200, 1350, .084 * m, .013)
        if key == "chin":
            pitch(.021, .55, 167, 51, .062, .078)
            noise(.037, .43, 74, 294, .083)
    elif key in ("breach", "ampoule"):
        metal(.001, .49, 622)
        crack(.018, 1.33, .48)
        pitch(.022, .63, 390, 86, .021, .067)
        noise(.055, .30, 530, 2340, .093, .031)
        metal(.136, .34, 880)
        if key == "ampoule":
            noise(.072, .19, 2490, 7140, .118, .02)
            for i in range(12):
                pitch(.06 + i * .019, .15, 310 + i * 34, 112, .018, .019)
    elif key in ("launch", "seek", "pressurize", "rapid", "hellfire"):
        m = {"launch": .97, "seek": 1.2, "pressurize": 1.13, "rapid": .63, "hellfire": 1.48}[key]
        metal(.001, .53, 870 / m)
        crack(.004, m, .95)
        jet(.014, m, 1.24)
        if key == "pressurize":
            pitch(.012, .7, 248, 57, .044, .15)
            noise(.075, .42, 88, 305, .193, .023)
        elif key in ("seek", "hellfire"):
            pitch(.023, .12, 650, 1740, .158, .171, .029)
            jet(.089, .82, .47)
    elif key == "heat_wave":
        # Fast contact, pressure thump, then a wide-band rushing swell and cooling embers.
        boom(.001, 1.07, .98)
        pitch(.078, .68, 92, 35, .135, .264, .02)
        noise(.061, .61, 61, 239, .36, .084)
        noise(.077, .57, 240, 1200, .294, .093)
        noise(.129, .39, 1150, 5510, .32, .125)
        noise(.207, .23, 221, 427, .45, .104)
        grit(.21, 32, 1.12, .116)
    elif key in ("aerosol", "steam"):
        wet = key == "steam"
        boom(.001, .78, .67 if wet else .45)
        noise(.028, .33, 1500 if wet else 380, 6700, .289, .048)
        for i in range(31):
            u = rng.uniform(.013, .94)
            f = rng.uniform(160, 765) * (1.6 if wet else .82)
            pitch(u, .158 * (1 - .55 * u), f, f * (2 if wet else .34), .016, .026)
            noise(u, .065, 210, 1380, .013)
    else:
        m = {"fragment": .74, "thrust_hit": 1.04, "guided_hit": 1.27,
             "jet_hit": .59, "airburst": 1.4}[key]
        boom(.001, m, 1)
        if key in ("guided_hit", "airburst"):
            boom(.135 if key == "guided_hit" else .095, .68 * m, .46)
            noise(.087, .33, 48, 206, .336, .065)
        if key == "thrust_hit":
            jet(.015, 1.13, .89)
        grit(.032, 25 if key == "fragment" else 12, .54 * m, .32 if key == "fragment" else .14)

    # Irregular early reflections, kept mono so the game can spatialize a distant shell.
    echo = sosfilt(butter(2, 2520, output="sos", fs=RATE), y)
    for delay, level in ((.047, .19), (.076, -.125), (.122, .091), (.171, .054)):
        j = int(RATE * delay)
        y[j:] += level * echo[:-j]
    y = sosfilt(butter(2, 33, btype="highpass", fs=RATE, output="sos"), y)
    y = np.tanh(y * 1.19)
    y *= np.minimum(1, np.maximum(0, (t[-1] - t) / .062))
    return y * (.706 / np.max(np.abs(y)))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, nargs="?",
                        default=Path(__file__).resolve().parents[1] / "src/main/resources/assets/blacklight/sounds/firearms")
    dest = parser.parse_args().output
    dest.mkdir(exist_ok=True, parents=True)
    for i, name in enumerate(LENGTHS):
        for j in range(2 if name in ("carbine", "support", "chin") else 1):
            path = dest / f"{name}_{j+1}.ogg"
            sf.write(path, cue(name, 123004 + i * 5 + j), RATE, format="OGG", subtype="VORBIS")
            a, sample_rate = sf.read(path)
            assert sample_rate == RATE and a.ndim == 1 and np.max(np.abs(a)) < 1
            print(path.name, len(a), f"peak {np.max(np.abs(a)):.3f}")


if __name__ == "__main__":
    main()
