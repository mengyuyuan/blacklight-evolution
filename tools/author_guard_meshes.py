"""Build both wrist-space shield meshes from splines using the weapon palette.

Run python tools/author_guard_meshes.py to check the shipped files.
Pass --write to regenerate both resource JSON files after editing.
The legacy author_shield_block.py exports the older cuboid study.
"""
import math, json, pathlib, argparse
from math import sin, cos, pi
root = pathlib.Path(__file__).resolve().parents[1]
right = (-0.5233, -0.8384, 0.1525)
up = (-0.3264, 0.0319, -0.9447)
front = (-0.7871, 0.5442, 0.2904)
faces = [[0, 3, 2, 1], [4, 5, 6, 7], [0, 4, 7, 3], [1, 2, 6, 5], [3, 7, 6, 2], [0, 1, 5, 4]]

def mix(a, b, t):
    return a + (b - a) * t

def clip(x):
    return min(1, max(0, x))

def transform(pt):
    return [round(sum((u * x for u, x in zip(row, pt))), 6) for row in zip(right, up, front)]

def mixpt(a, b, f):
    return tuple((mix(x, y, f) for x, y in zip(a, b)))

def curve(points, t):
    p = points
    while len(p) > 1:
        p = [mixpt(a, b, t) for a, b in zip(p, p[1:])]
    return p[0]

def profile(rows, y):
    for a, b in zip(rows, rows[1:]):
        if y <= b[0]:
            return mixpt(a[1:], b[1:], clip((y - a[0]) / (b[0] - a[0])))
    return rows[-1][1:]

def area(p):
    a, b, c, d = p
    return (c[0] - a[0]) * (d[1] - b[1]) - (c[1] - a[1]) * (d[0] - b[0])

class Mesh:

    def __init__(self, dual):
        self.dual = dual
        self.parts = []
        self.raw = []

    def append(self, Q, mat, stage, u0, u1, t0, t1, mask=63):
        # Each corner carries a front and back depth. Broken shards need both surfaces.
        if self.dual and (not hasattr(self, 'first_spike')):
            Q = [(x * (1.135 if x < 0 else 1.025), y * (1.238 if y > 0 else 1.285), f, z) for x, y, f, z in Q]
        if area(Q) > 0:
            Q = [Q[1], Q[0], Q[3], Q[2]]
            u0, u1 = (u1, u0)
            mask = mask & ~12 | (mask & 4) << 1 | (mask & 8) >> 1
        P = [(x, y, z) for x, y, f, z in Q] + [(x, y, f) for x, y, f, z in Q]
        uv = [round((mat % 4 + 0.018 + 0.964 * u0) / 4, 5), round((mat // 4 + 0.01 + 0.98 * t0) / 2, 5), round((mat % 4 + 0.018 + 0.964 * u1) / 4, 5), round((mat // 4 + 0.01 + 0.98 * t1) / 2, 5)]
        part = dict(points=list(map(transform, P)), material=[0, 1, 2, 3, 5, 5, 1, 0][mat], maxStage=stage, attachment=stage == 3, uv=uv, mask=mask, vein=mat == 4)
        self.parts.append(part)
        self.raw.append((P, mat, stage, uv, mask))

    def slab(self, points, mat, stage, thickness, cols=1, n=5, back=False):
        n = max(3, round(n * 0.65))
        cols = min(cols, 4)
        rows = []
        for i in range(n + 1):
            t = i / n
            x, y, z, w = curve(points, t)
            a, b = (curve(points, clip(t - 0.002)), curve(points, clip(t + 0.002)))
            dx, dy = (b[0] - a[0], b[1] - a[1])
            ll = math.hypot(dx, dy)
            row = []
            for j in range(cols + 1):
                q = j / cols * 2 - 1
                xx = x - dy * w * q / ll
                yy = y + dx * w * q / ll
                relief = abs(q) ** 1.4 * min(w * 0.36, thickness * 0.64) if cols > 1 else 0
                base = self.depth(xx, yy)
                h = base + z - relief
                scale = min(1, 0.09 + 3 * w / thickness)
                lo = base + z - thickness * scale
                if back:
                    h, lo = (base - 0.065 - z + thickness * scale, base - 0.065 - z + relief)
                row.append((xx, yy, h, lo))
            rows.append(row)
        for i in range(n):
            for j in range(cols):
                mask = 3 | (4 if j == 0 else 0) | (8 if j == cols - 1 else 0) | (16 if i == n - 1 else 0) | (32 if i == 0 else 0)
                self.append([rows[i][j], rows[i][j + 1], rows[i + 1][j + 1], rows[i + 1][j]], mat, stage, j / cols, (j + 1) / cols, i / n, (i + 1) / n, mask)

    def body(self):
        if self.dual:
            rows = [(-0.47, -0.222, -0.197), (-0.405, -0.248, 0.044), (-0.36, -0.259, 0.19), (-0.275, -0.284, 0.271), (-0.14, -0.315, 0.29), (-0.02, -0.321, 0.293), (0.1, -0.333, 0.285), (0.215, -0.301, 0.241), (0.302, -0.244, 0.155), (0.39, -0.213, 0.05), (0.418, -0.166, -0.09)]
        else:
            rows = [(-0.671, -0.011, 0.011), (-0.59, -0.078, 0.078), (-0.482, -0.141, 0.141), (-0.35, -0.221, 0.221), (-0.237, -0.285, 0.285), (-0.087, -0.326, 0.326), (0.05, -0.354, 0.354), (0.175, -0.339, 0.339), (0.293, -0.319, 0.319), (0.395, -0.283, 0.283), (0.495, -0.242, 0.242), (0.531, -0.138, 0.138), (0.559, -0.023, 0.023)]
        self.rows = rows

        def xyz(i, j):
            y, left, right = rows[i]
            x = mix(left, right, j / 6)
            h = self.depth(x, y)
            return (x, y, h, h - 0.067)
        for i in range(len(rows) - 1):
            for j in range(6):
                stage = 2 if j in (2, 3) else 1 if j in (1, 4) else (i // 3 + j) % 2
                self.append([xyz(i, j), xyz(i, j + 1), xyz(i + 1, j + 1), xyz(i + 1, j)], 0, stage, j / 6, (j + 1) / 6, i / (len(rows) - 1), (i + 1) / (len(rows) - 1))

    def cuff(self):
        for i in range(3):
            y = -0.128 + i * 0.116
            self.slab([(0, y - 0.056, 0.148, 0.083), (0, y, 0.174, 0.149), (0, y + 0.112, 0.118, 0.118)], 7 if i % 2 else 6, 3, 0.159, 4, 3, True)
        for s in (-1, 1):
            self.slab([(0.077 * s, -0.164, 0.15, 0.021), (0.123 * s, -0.035, 0.19, 0.039), (0.099 * s, 0.17, 0.127, 0.024)], 2, 3, 0.085, 2, 5, True)
            self.slab([(0.041 * s, -0.156, 0.16, 0.006), (0.095 * s, -0.03, 0.179, 0.014), (0.063 * s, 0.173, 0.145, 0.003)], 5, 3, 0.027, 1, 5, True)
            self.slab([(0.017 * s, -0.31, 0.016, 0.009), (0.18 * s, -0.14, 0.032, 0.053), (0.192 * s, 0.28, 0.021, 0.012)], 7, 2, 0.028, 2, 6, True)

    def depth(self, x, y):
        if self.dual:
            return 0.205 - 0.132 * ((0.196 - x) / 0.61) ** 2 - 0.067 * (y / 0.57) ** 2 + 0.017 * sin(8 * y + 5 * x)
        return 0.18 - 0.1 * (x / 0.43) ** 2 - 0.059 * (y / 0.68) ** 2 + 0.014 * sin(7 * y + 5 * x)

    def plate(self, L, R, mat, stage, bow=0.06, n=9, cols=6, thick=0.042, back=False):
        n = max(3, round(n * 0.65))
        cols = min(cols, 4)
        rows = []
        for i in range(n + 1):
            t = i / n
            a, b = (curve(L, t), curve(R, t))
            width = math.hypot(b[0] - a[0], b[1] - a[1])
            row = []
            for j in range(cols + 1):
                u = j / cols
                x, y, z = mixpt(a, b, u)
                h = sin(pi * u) ** 0.66 * (1 + 0.42 * cos(pi * u + t * 1.3)) if j not in (0, cols) else 0
                f = min(1, width * 6.4)
                d = self.depth(x, y)
                top = d + z + f * bow * h
                bottom = d + z - thick * (0.25 + f * 0.75)
                if back:
                    top, bottom = (2 * d - 0.12 - bottom, 2 * d - 0.12 - top)
                row.append((x, y, top, bottom))
            rows.append(row)
        for i in range(n):
            for j in range(cols):
                mask = 3 | (4 if j == 0 else 0) | (8 if j == cols - 1 else 0) | (16 if i == n - 1 else 0) | (32 if i == 0 else 0)
                self.append([rows[i][j], rows[i][j + 1], rows[i + 1][j + 1], rows[i + 1][j]], mat, stage, j / cols, (j + 1) / cols, i / n, (i + 1) / n, mask)

    def blood(self, pts, stage=2, back=False):
        self.slab(pts, 5, stage, 0.025, 2, 7, back)
        self.slab([(x, y, z + 0.007, w * 0.32) for x, y, z, w in pts], 4, stage, 0.009, 1, 8, back)

    def root(self):
        self.body()
        self.cuff()
        for s in (1, -1):
            top = 0.338 if self.dual else 0.48
            end = -0.329 if self.dual else -0.504
            self.plate([(0.012 * s, end, 0.014), (0.04 * s, 0.08, 0.021), (0.2 * s, top, 0.008)], [(0.062 * s, end, 0.014), (0.39 * s, 0.07, 0.012), (0.22 * s, top, 0.003)], 1, 2, 0.047, 8, 4, 0.044, True)
            self.blood([(0.009 * s, -0.12, 0.086, 0.021), (0.126 * s, 0.018, 0.071, 0.038), (0.086 * s, 0.21, 0.042, 0.018), (0.205 * s, top, 0.009, 0.002)], 2, True)

    def single(self):
        self.root()
        self.plate([(-0.004, -0.66, 0.02), (-0.263, -0.429, 0.044), (-0.57, 0.34, 0.055), (-0.133, 0.545, 0.029)], [(0.021, -0.64, 0.009), (0.469, -0.137, 0.019), (-0.152, 0.014, 0.043), (0.119, 0.501, 0.025)], 6, 2, 0.073, 13, 8, 0.061)
        self.plate([(0.034, -0.501, 0.009), (0.326, -0.052, 0.032), (-0.092, 0.045, 0.045), (0.13, 0.481, 0.016)], [(0.065, -0.49, 0.013), (0.341, -0.154, 0.011), (0.569, 0.303, 0.048), (0.161, 0.552, 0.035)], 1, 1, 0.072, 12, 6, 0.052)
        self.plate([(-0.204, -0.393, 0.009), (-0.393, -0.166, 0.039), (-0.496, 0.301, 0.054), (-0.05, 0.589, 0.012)], [(-0.182, -0.354, 0.01), (-0.248, -0.096, 0.089), (0.037, 0.21, 0.129), (-0.046, 0.575, 0.024)], 7, 1, 0.056, 10, 6)
        self.plate([(-0.41, 0.037, 0.036), (-0.429, 0.284, 0.108), (-0.241, 0.536, 0.081), (0.161, 0.631, 0.032)], [(-0.384, 0.029, 0.026), (-0.151, 0.309, 0.15), (0.019, 0.248, 0.09), (0.164, 0.624, 0.036)], 1, 0, 0.05, 9, 6)
        self.slab([(-0.396, 0.084, 0.056, 0.003), (-0.387, 0.41, 0.115, 0.042), (-0.139, 0.546, 0.115, 0.028), (0.16, 0.63, 0.031, 0.001)], 2, 0, 0.038, 2, 9)
        self.plate([(0.124, -0.44, 0.023), (0.339, -0.08, 0.106), (0.128, 0.123, 0.08), (0.334, 0.507, 0.05)], [(0.143, -0.433, 0.03), (0.388, -0.133, 0.07), (0.458, 0.103, 0.076), (0.339, 0.511, 0.057)], 6, 0, 0.064, 10, 5)
        self.slab([(0.159, -0.413, 0.039, 0.003), (0.373, -0.153, 0.096, 0.035), (0.425, 0.144, 0.082, 0.045), (0.339, 0.512, 0.059, 0.002)], 2, 0, 0.045, 2, 10)
        self.plate([(-0.01, -0.677, 0.028), (-0.121, -0.288, 0.097), (-0.316, -0.092, 0.138), (0.101, 0.391, 0.075)], [(0.005, -0.67, 0.03), (0.281, -0.169, 0.153), (-0.091, -0.02, 0.125), (0.108, 0.385, 0.078)], 1, 2, 0.079, 12, 5, 0.071)
        self.blood([(0.016, -0.549, 0.058, 0.002), (0.267, -0.093, 0.149, 0.034), (-0.024, -0.03, 0.121, 0.021), (0.151, 0.395, 0.072, 0.002)])
        self.blood([(0.079, 0.042, 0.132, 0.011), (0.125, 0.128, 0.131, 0.009), (0.22, 0.115, 0.108, 0.004), (0.265, 0.287, 0.093, 0.001)], 1)
        self.blood([(-0.3, -0.169, 0.075, 0.001), (-0.053, -0.168, 0.135, 0.032), (-0.208, 0.19, 0.156, 0.013), (0.074, 0.356, 0.081, 0.003)], 1)
        self.slab([(-0.08, -0.494, 0.084, 0.002), (-0.295, -0.06, 0.151, 0.056), (-0.196, 0.089, 0.135, 0.039), (-0.358, 0.202, 0.091, 0.001)], 6, 1, 0.06, 3, 8)
        self.slab([(0.004, -0.679, 0.027, 0.002), (0.113, -0.209, 0.202, 0.037), (-0.148, 0.031, 0.195, 0.049), (0.103, 0.316, 0.119, 0.001)], 2, 2, 0.048, 2, 10)
        self.slab([(-0.159, -0.378, 0.068, 0.002), (-0.285, -0.204, 0.087, 0.035), (-0.339, -0.069, 0.099, 0.014), (-0.432, -0.046, 0.11, 0.002)], 1, 0, 0.039, 3, 6)

    def pair(self):
        self.root()
        self.plate([(-0.206, -0.479, 0.026), (-0.356, -0.205, 0.055), (-0.344, 0.105, 0.029), (-0.124, 0.418, 0.036)], [(-0.19, -0.468, 0.032), (0.473, -0.315, 0.041), (0.391, 0.153, 0.034), (-0.067, 0.406, 0.034)], 6, 2, 0.07, 11, 7, 0.067)
        self.plate([(0.208, -0.339, 0.025), (-0.082, -0.14, 0.101), (-0.034, 0.358, 0.114), (-0.305, 0.518, 0.089)], [(0.226, -0.308, 0.015), (0.51, 0.201, 0.037), (-0.104, 0.349, 0.047), (-0.3, 0.525, 0.081)], 1, 1, 0.064, 11, 6, 0.069)
        self.plate([(-0.334, -0.184, 0.028), (-0.44, 0.175, 0.053), (-0.247, 0.326, 0.086), (-0.411, 0.598, 0.095)], [(-0.302, -0.201, 0.039), (-0.204, 0.04, 0.117), (0.211, 0.149, 0.175), (-0.402, 0.595, 0.094)], 1, 0, 0.065, 10, 6, 0.062)
        self.plate([(-0.302, -0.315, 0.068), (-0.378, -0.036, 0.099), (-0.515, 0.112, 0.123), (-0.475, 0.289, 0.197)], [(-0.29, -0.304, 0.064), (0.014, -0.01, 0.175), (-0.32, 0.167, 0.145), (-0.466, 0.293, 0.204)], 6, 0, 0.068, 9, 5)
        self.plate([(-0.286, -0.534, 0.062), (-0.385, -0.205, 0.077), (-0.055, -0.14, 0.145), (0.167, 0.216, 0.115)], [(-0.278, -0.531, 0.064), (-0.062, -0.372, 0.117), (0.308, -0.18, 0.136), (0.177, 0.202, 0.11)], 1, 2, 0.068, 10, 6, 0.063)
        self.slab([(-0.202, -0.312, 0.072, 0.004), (-0.297, -0.076, 0.157, 0.132), (-0.07, 0.057, 0.23, 0.11), (-0.294, 0.323, 0.338, 0.004)], 2, 1, 0.096, 4, 9)
        self.slab([(-0.104, -0.122, 0.123, 0.007), (-0.124, 0.101, 0.174, 0.117), (-0.124, 0.21, 0.221, 0.063), (-0.3, 0.43, 0.261, 0.002)], 6, 1, 0.085, 4, 8)
        self.slab([(0.177, -0.286, 0.061, 0.002), (0.299, -0.122, 0.126, 0.068), (0.316, 0.04, 0.19, 0.059), (0.271, 0.171, 0.26, 0.002)], 1, 1, 0.07, 3, 8)
        self.slab([(-0.361, 0.115, 0.108, 0.007), (-0.199, 0.269, 0.173, 0.046), (-0.253, 0.438, 0.168, 0.042), (-0.408, 0.597, 0.094, 0.002)], 2, 0, 0.045, 2, 7)
        self.slab([(-0.284, -0.534, 0.064, 0.003), (-0.188, -0.235, 0.197, 0.061), (0.064, -0.275, 0.139, 0.058), (0.173, 0.103, 0.185, 0.002)], 6, 2, 0.077, 3, 8)
        self.blood([(-0.243, -0.357, 0.135, 0.001), (-0.273, -0.167, 0.187, 0.016), (0.162, -0.051, 0.218, 0.032), (0.137, 0.258, 0.122, 0.002)])
        self.blood([(-0.094, -0.143, 0.205, 0.008), (0.153, -0.113, 0.191, 0.009), (0.144, -0.026, 0.165, 0.018), (0.253, -0.031, 0.147, 0.003)], 1)
        self.blood([(-0.191, 0.425, 0.12, 0.001), (-0.078, 0.266, 0.179, 0.02), (0.038, 0.277, 0.168, 0.011), (0.121, 0.168, 0.128, 0.001)], 1)
        self.blood([(-0.381, -0.036, 0.145, 0.002), (-0.25, 0.017, 0.217, 0.026), (-0.278, 0.165, 0.198, 0.015), (-0.313, 0.217, 0.206, 0.002)], 0)
        self.first_spike = len(self.parts)
        self.horn((-0.311, 0.329, 0.259), (-0.424, 0.475, 0.423), (-0.496, 0.794, 0.532), 0.12, 0)
        self.horn((-0.146, 0.418, 0.245), (-0.088, 0.627, 0.352), (-0.181, 0.726, 0.403), 0.081, 1)
        self.horn((-0.415, 0.12, 0.211), (-0.519, 0.187, 0.329), (-0.665, 0.388, 0.47), 0.085, 0)
        self.horn((-0.174, 0.083, 0.325), (-0.236, 0.257, 0.528), (-0.357, 0.405, 0.692), 0.149, 2)
        self.horn((0.116, 0.129, 0.295), (0.122, 0.265, 0.432), (0.033, 0.367, 0.557), 0.083, 1)
        self.horn((-0.291, -0.177, 0.263), (-0.454, -0.217, 0.446), (-0.593, -0.184, 0.569), 0.127, 1)
        self.horn((0.041, -0.166, 0.284), (-0.02, -0.159, 0.502), (-0.191, -0.107, 0.612), 0.11, 2)
        self.horn((-0.231, -0.369, 0.281), (-0.325, -0.493, 0.384), (-0.49, -0.511, 0.422), 0.079, 0)
        self.horn((0.143, -0.263, 0.219), (0.177, -0.378, 0.317), (0.15, -0.459, 0.417), 0.053, 1)

    def horn(self, base, mid, tip, width, stage):
        # Four sections, six facets per ring. Separate breakaway wedges share edges.

        def diff(a, b):
            return tuple((x - y for x, y in zip(a, b)))

        def unit(a):
            length = math.sqrt(sum((x * x for x in a)))
            return tuple((x / length for x in a))

        def cross(a, b):
            return tuple((a[(i + 1) % 3] * b[(i + 2) % 3] - a[(i + 2) % 3] * b[(i + 1) % 3] for i in range(3)))

        def add(a, b, s):
            return tuple((x + y * s for x, y in zip(a, b)))
        base = (base[0] * 0.951, base[1] * 0.97, base[2] - 0.104)
        axis = unit(diff(tip, base))
        side = unit(cross(axis, (0, 1, 0)))
        rows = []
        for t, w in [(0, 0.92), (0.18, 1.12), (0.38, 0.88), (0.74, 0.41), (1, 0.013)]:
            c = curve([base, mid, tip], t)
            tangent = unit(mixpt(diff(mid, base), diff(tip, mid), t))
            normal = unit(cross(tangent, side))
            lateral = unit(cross(normal, tangent))
            ring = []
            for i in range(6):
                a = pi * i / 3 + 0.22 * t
                r = width * w * (1.12 if i % 2 == 0 else 0.91)
                ring.append(add(add(c, lateral, r * cos(a)), normal, r * 0.72 * sin(a)))
            rows.append((ring, c, t))
        for k, ((a, p, t), (b, q, t1)) in enumerate(zip(rows, rows[1:])):
            for i in range(6):
                j = (i + 1) % 6
                quad = [a[j], a[i], b[i], b[j]]
                inner = [mixpt(c, v, 0.38) for c, v in zip([p, p, q, q], quad)]
                P = inner + quad
                mat = (5 if k == 0 and i % 3 else 7) if k < 2 else 2 if i in (0, 4) else 6 if i in (3, 7) else 1
                u0 = i % 4 / 4
                u1 = u0 + 0.25
                uv = [round((mat % 4 + 0.018 + 0.964 * u0) / 4, 5), round((mat // 4 + 0.01 + 0.98 * t) / 2, 5), round((mat % 4 + 0.018 + 0.964 * u1) / 4, 5), round((mat // 4 + 0.01 + 0.98 * t1) / 2, 5)]
                mask = 2 | (16 if k == 3 else 0) | (32 if k == 0 else 0)
                self.parts.append(dict(points=list(map(transform, P)), material=2, maxStage=stage, attachment=False, uv=uv, mask=mask, vein=False))
                self.raw.append((P, mat, stage, uv, mask))

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--write', action='store_true', help='Regenerate both models')
    options = parser.parse_args()
    dest = root / 'src/main/resources/assets/blacklight/models'
    tiles = list(json.loads((root / 'art/weapons-mc-v4/layout.json').read_text('utf8'))['palette'])
    assert tiles == ['core', 'shell', 'plate', 'ridge', 'edge', 'fiber', 'vein_bed', 'vein_red', 'vein_hot']
    for dual in [False, True]:
        mesh = Mesh(dual)
        if dual:
            mesh.pair()
        else:
            mesh.single()
        count = len(mesh.parts)
        for i, (part, (pts, mat, stage, uv, mask)) in enumerate(zip(mesh.parts, mesh.raw)):
            x, y, z = [sum(c) / 4 for c in zip(*pts[4:])]
            u = 0.5 * (uv[0] + uv[2]) * 4 - mat % 4
            v = 0.5 * (uv[1] + uv[3]) * 2 - mat // 4
            # Local UVs choose the swatch. Inset atlas UVs keep mip samples off borders.
            if dual and i >= mesh.first_spike:
                around = (i - mesh.first_spike) % 6
                row = (i - mesh.first_spike) // 6 % 4
                tile = [[0, 1, 0, 0, 1, 0], [2, 2, 1, 0, 1, 2], [3, 2, 1, 1, 2, 2], [4, 3, 2, 2, 3, 4]][row][around]
            elif mat == 0:
                tile = 0
            elif mat == 1:
                tile = 2 if u < 0.54 else 1
            elif mat == 2:
                tile = 4 if v > 0.83 and (abs(y) > 0.36 or abs(x) > 0.27) else 3 if u < 0.54 else 2
            elif mat == 4:
                tile = 8 if 0.31 < v < 0.54 else 7
            elif mat == 5:
                tile = 6 if u < 0.5 else 5
            elif mat == 6:
                tile = 2 if 0.2 < u < 0.54 else 1 if u < 0.8 else 0
            elif mat == 7:
                tile = 1 if u < 0.56 else 0
            else:
                tile = 3
            part['material'] = tile
            part['vein'] = tile in (7, 8)
            part['uv'] = [round((tile + 0.03125) / 9, 7), 0.03125, round((tile + 0.96875) / 9, 7), 0.96875]
        out = dict(revision=7, faces=faces, materials=tiles, texture='textures/entity/weapons_mc.png', emissiveTexture='textures/entity/weapons_mc_emissive.png', parts=mesh.parts, right=right, up=up, front=front)
        key = 'shield_heller_spiked' if dual else 'shield_block'
        path = dest / (key + '.json')
        blob = json.dumps(out, separators=(',', ':')).encode('utf8')
        if options.write:
            path.write_bytes(blob)
        elif path.read_bytes() != blob:
            raise SystemExit(f'Out of date: {path}')
        print(key, count, 'parts')
if __name__ == '__main__':
    main()
