#version 150

uniform sampler2D Sampler0; // blacklight:textures/block/hive_flesh.png
uniform sampler2D Sampler1; // blacklight:textures/entity/consume_charcoal_skin.png
uniform sampler2D Sampler2; // blacklight:textures/entity/consume_charcoal_fiber.png

uniform vec4 ColorModulator;
uniform vec4 FogColor;
uniform vec4 ApexParams;   // x = stage [0..5], y = timeSeconds, z = burst [0..1], w = dayFactor [0..1]
uniform vec4 ApexSkyTint;  // rgb = horizonGlow, a = celestialVis [0..1]
uniform vec3 EclipseDir;   // live unit direction toward dominant Sun or Moon

in vec3 vDir;
out vec4 fragColor;

float safeAtan(float y, float x) {
    return (abs(x) + abs(y) > 1e-6) ? atan(y, x) : 0.0;
}

float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm3(vec2 p) {
    float v = 0.0;
    float a = 0.52;
    mat2 m = mat2(0.80, 0.60, -0.60, 0.80);
    for (int i = 0; i < 3; i++) {
        v += a * noise2(p);
        p = m * p * 2.07 + vec2(11.3, 23.9);
        a *= 0.5;
    }
    return v;
}

vec2 voronoiFlesh(vec2 p) {
    vec2 n = floor(p);
    vec2 f = fract(p);
    float f1 = 8.0;
    float f2 = 8.0;
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            vec2 g = vec2(float(i), float(j));
            vec2 o = vec2(hash21(n + g), hash21(n + g + vec2(37.2, 91.7)));
            vec2 r = g + (0.16 + 0.68 * o) - f;
            float d = dot(r, r);
            if (d < f1) {
                f2 = f1;
                f1 = d;
            } else if (d < f2) {
                f2 = d;
            }
        }
    }
    return vec2(sqrt(f1), sqrt(f2) - sqrt(f1));
}

const float CELESTIAL_ORB_R = 0.118;

// Evaluates authentic Player-Consume Blacklight tendrils on the Sun/Moon orb:
// Layer 1 — scrolling ConsumeBodySurface-style charcoal lacework web (Sampler1, 56% transparent cutout);
// Layer 2 — silky continuous ConsumeResidueKnot S-curve ribbons + outer sweeping tethers & clasp curves (Sampler2).
// Returns vec4(solidOccluder, blackLightAura, skinWebMix, cylSignedU), outputs alongCoord.
vec4 evalCelestialBlacklightCoil(vec2 localPos, float angDist, float stage, float t, out float outAlong) {
    outAlong = 0.0;
    float s1 = smoothstep(0.0, 1.0, stage);
    if (s1 <= 0.005 || angDist > 0.44) {
        return vec4(0.0);
    }

    float baseWidth = mix(0.0046, 0.0092, clamp(stage / 4.5, 0.0, 1.0)) * s1;
    float bestSolid = 0.0;
    float bestAura = 0.0;
    float bestSkinMix = 0.0;
    float bestCyl = 0.0;

    // 1. Layer 1: Scrolling ConsumeBodySurface charcoal lacework over the Sun/Moon front hemisphere
    float rNorm = angDist / CELESTIAL_ORB_R;
    if (rNorm <= 1.05) {
        float innerEdge = mix(0.68, 0.0, clamp((stage - 0.35) / 3.4, 0.0, 1.0));
        float webMask = smoothstep(innerEdge - 0.08, innerEdge + 0.14, rNorm);
        float azOrb = safeAtan(localPos.y, localPos.x) / 6.2831853 + 0.5;
        float radOrb = asin(clamp(rNorm, 0.0, 1.0)) / 1.5707963;
        vec2 skinUv = fract(vec2(azOrb * 3.0 + t * 0.006, radOrb * 1.8 + t * 0.22));
        float skinAlpha = texture(Sampler1, skinUv).a;
        float webSolid = smoothstep(0.30, 0.62, skinAlpha) * webMask * smoothstep(1.05, 0.96, rNorm);
        if (webSolid > bestSolid) {
            bestSolid = webSolid;
            outAlong = radOrb * 1.5;
            bestCyl = 0.0;
            bestSkinMix = 1.0;
        }
        bestAura = max(bestAura, webSolid * 0.35);
    }

    // 2. Layer 2A: Sinuous asymmetric S-curving ConsumeResidueKnot charcoal ribbons across the 3D sphere
    if (rNorm <= 1.24) {
        vec2 lp = localPos / CELESTIAL_ORB_R;
        vec2 xySphere = (rNorm > 1.0) ? (lp / max(rNorm, 1e-4)) : lp;
        float limbOverhang = max(0.0, rNorm - 1.0) * CELESTIAL_ORB_R;
        vec3 p3 = vec3(xySphere, -sqrt(max(0.0, 1.0 - dot(xySphere, xySphere))));

        for (int h = 0; h < 4; h++) {
            float fh = float(h);
            bool secondary = (h >= 2);
            float baseTilt = (h == 0) ? 0.34 : ((h == 1) ? 1.42 : ((h == 2) ? 2.38 : 0.88));
            float pitch = (h == 1) ? -0.38 : ((h == 0) ? 0.36 : ((h == 2) ? 0.32 : -0.44));
            float tilt = baseTilt + sin(t * 0.14 + fh * 1.37) * 0.05;
            float ca = cos(tilt);
            float sa = sin(tilt);

            float uPole = p3.x * ca + p3.y * sa;
            float uEqU = -p3.x * sa + p3.y * ca;
            float uEqV = -p3.z;

            float lat = asin(clamp(uPole, -0.999, 0.999));
            float lon = atan(uEqU, max(uEqV, 0.0001));
            float phase = lon * 3.2 - t * 3.8 + fh * 2.39;
            float sCurve = 0.22 * sin(lon * 2.4 + fh * 1.6) + 0.042 * sin(phase);

            for (int k = 0; k < 2; k++) {
                float fk = float(k);
                float latBase = (k == 0) ? -0.42 : 0.36;
                float turnVis = 1.0;
                if (h == 2) {
                    turnVis = (k == 0) ? smoothstep(1.25, 1.85, stage) : smoothstep(2.65, 3.25, stage);
                } else if (h == 3) {
                    turnVis = (k == 0) ? smoothstep(1.55, 2.25, stage) : smoothstep(2.85, 3.45, stage);
                }

                if (turnVis > 0.01) {
                    float bandLat = latBase + pitch * (lon / 1.5707963) + sCurve;
                    float dLatSigned = (lat - bandLat) * CELESTIAL_ORB_R;
                    float dist = (rNorm <= 1.0) ? abs(dLatSigned) : length(vec2(abs(dLatSigned), limbOverhang));
                    float limbTaper = 0.70 + 0.30 * cos(clamp(lon, -1.57, 1.57));
                    float pulse = 0.92 + 0.14 * sin(phase + fk * 1.7);
                    float widthScale = secondary ? 0.68 : 1.0;
                    float halfW = max(baseWidth * widthScale * limbTaper * pulse * turnVis, 0.0008);

                    float solid = smoothstep(halfW * 1.06, halfW * 0.58, dist) * turnVis;
                    float aura = secondary ? 0.0 : exp(-dist / max(halfW * 2.15, 0.0065)) * turnVis * 0.72;

                    if (solid > bestSolid) {
                        bestSolid = solid;
                        outAlong = lon;
                        bestCyl = clamp(dLatSigned / max(halfW, 1e-4), -1.0, 1.0);
                        bestSkinMix = 0.0;
                    }
                    bestAura = max(bestAura, aura);
                }
            }
        }
    }

    // 3. Layer 2B: Sweeping outer-sky absorption tethers + slim clasp curves
    float outerR = mix(2.50, 3.05, clamp(stage / 4.0, 0.0, 1.0));
    if (rNorm >= 0.78 && rNorm <= outerR) {
        float theta = safeAtan(localPos.y, localPos.x);
        for (int r = 0; r < 6; r++) {
            float fr = float(r);
            float rootVis = (r < 4) ? 1.0 : ((r == 4) ? smoothstep(1.55, 2.05, stage) : smoothstep(3.0, 3.5, stage));
            if (rootVis > 0.01) {
                float ang0 = (fr / 6.0) * 6.2831853 + 0.42 + sin(t * 0.16 + fr * 2.1) * 0.08;
                float spin = (mod(fr, 2.0) < 0.5) ? 1.0 : -1.0;
                float q = clamp((rNorm - 1.0) / max(outerR - 1.0, 0.2), 0.0, 1.0);
                float expectedAng = ang0 - spin * 1.18 * pow(q, 1.15) + 0.09 * sin(q * 3.14159 - t * 0.9 + fr);
                float dAng = mod(theta - expectedAng + 3.14159265, 6.2831853) - 3.14159265;
                float distPerp = abs(dAng) * angDist;

                float siphon = 0.88 + 0.22 * pow(0.5 + 0.5 * sin(rNorm * 12.0 + t * 4.4 + fr), 2.0);
                float edgeFade = smoothstep(outerR, outerR * 0.38, rNorm) * smoothstep(0.76, 0.96, rNorm);
                float halfW = max(baseWidth * (0.14 + 0.88 * smoothstep(outerR, 1.05, rNorm)) * siphon * rootVis, 0.0008);

                float solid = smoothstep(halfW * 1.06, halfW * 0.58, distPerp) * edgeFade * rootVis;
                float aura = exp(-distPerp / max(halfW * 2.15, 0.0065)) * edgeFade * rootVis * 0.72;

                if (solid > bestSolid) {
                    bestSolid = solid;
                    outAlong = rNorm * 1.8;
                    bestCyl = clamp((dAng * angDist) / max(halfW, 1e-4), -1.0, 1.0);
                    bestSkinMix = 0.0;
                }
                bestAura = max(bestAura, aura);

                if (rNorm >= 0.82 && rNorm <= 1.30) {
                    float twigEnv = smoothstep(1.30, 1.02, rNorm) * smoothstep(0.80, 0.96, rNorm);
                    for (int fork = 0; fork < 2; fork++) {
                        float sideSign = (fork == 0) ? -1.0 : 1.0;
                        float twigAng = ang0 + sideSign * (0.26 + 0.38 * (1.28 - rNorm));
                        float dTwig = mod(theta - twigAng + 3.14159265, 6.2831853) - 3.14159265;
                        float twigDist = abs(dTwig) * angDist;
                        float twigW = max(baseWidth * 0.42 * twigEnv * rootVis, 0.0006);
                        float twigSolid = smoothstep(twigW * 1.06, twigW * 0.58, twigDist) * twigEnv * rootVis;
                        if (twigSolid > bestSolid) {
                            bestSolid = twigSolid;
                            outAlong = rNorm * 2.4;
                            bestCyl = clamp((dTwig * angDist) / max(twigW, 1e-4), -1.0, 1.0);
                            bestSkinMix = 0.0;
                        }
                    }
                }
            }
        }
    }

    return vec4(clamp(bestSolid, 0.0, 1.0), clamp(bestAura, 0.0, 1.0), bestSkinMix, bestCyl);
}

// Fast analytic-only occluder test for the 8-step radial shadow & god-ray march (including ConsumeBodySurface lacework)
float evalCoilOcclusionOnly(vec2 p, float stage, float t) {
    float s1 = smoothstep(0.0, 1.0, stage);
    float angDist = length(p);
    float rNorm = angDist / CELESTIAL_ORB_R;
    if (s1 <= 0.005 || rNorm > 2.2) {
        return 0.0;
    }
    float baseWidth = mix(0.0048, 0.0096, clamp(stage / 4.5, 0.0, 1.0)) * s1;
    float occ = 0.0;

    if (rNorm <= 1.05) {
        float innerEdge = mix(0.68, 0.0, clamp((stage - 0.35) / 3.4, 0.0, 1.0));
        float webMask = smoothstep(innerEdge - 0.08, innerEdge + 0.14, rNorm);
        float azOrb = safeAtan(p.y, p.x) / 6.2831853 + 0.5;
        float radOrb = asin(clamp(rNorm, 0.0, 1.0)) / 1.5707963;
        float skinAlpha = texture(Sampler1, fract(vec2(azOrb * 3.0 + t * 0.006, radOrb * 1.8 + t * 0.22))).a;
        occ = max(occ, smoothstep(0.30, 0.62, skinAlpha) * webMask * smoothstep(1.05, 0.96, rNorm));
    }

    if (rNorm <= 1.24) {
        vec2 lp = p / CELESTIAL_ORB_R;
        vec2 xySphere = (rNorm > 1.0) ? (lp / max(rNorm, 1e-4)) : lp;
        float limbOverhang = max(0.0, rNorm - 1.0) * CELESTIAL_ORB_R;
        vec3 p3 = vec3(xySphere, -sqrt(max(0.0, 1.0 - dot(xySphere, xySphere))));

        for (int h = 0; h < 3; h++) {
            float fh = float(h);
            float baseTilt = (h == 0) ? 0.34 : ((h == 1) ? 1.42 : 2.38);
            float pitch = (h == 1) ? -0.38 : ((h == 0) ? 0.36 : 0.32);
            float tilt = baseTilt + sin(t * 0.14 + fh * 1.37) * 0.05;
            float ca = cos(tilt);
            float sa = sin(tilt);
            float lat = asin(clamp(p3.x * ca + p3.y * sa, -0.999, 0.999));
            float lon = atan(-p3.x * sa + p3.y * ca, max(-p3.z, 0.0001));
            float phase = lon * 3.2 - t * 3.8 + fh * 2.39;
            float sCurve = 0.22 * sin(lon * 2.4 + fh * 1.6) + 0.042 * sin(phase);

            for (int k = 0; k < 2; k++) {
                float latBase = (k == 0) ? -0.42 : 0.36;
                float turnVis = (h < 2) ? 1.0 : ((k == 0) ? smoothstep(1.25, 1.85, stage) : smoothstep(2.65, 3.25, stage));
                if (turnVis > 0.01) {
                    float bandLat = latBase + pitch * (lon / 1.5707963) + sCurve;
                    float dLat = abs(lat - bandLat) * CELESTIAL_ORB_R;
                    float dist = (rNorm <= 1.0) ? dLat : length(vec2(dLat, limbOverhang));
                    float halfW = max(baseWidth * (0.70 + 0.30 * cos(clamp(lon, -1.57, 1.57))) * turnVis, 0.0008);
                    occ = max(occ, smoothstep(halfW * 1.30, halfW * 0.60, dist) * turnVis);
                }
            }
        }
    }
    if (rNorm >= 0.78) {
        float theta = safeAtan(p.y, p.x);
        float outerR = mix(2.50, 3.05, clamp(stage / 4.0, 0.0, 1.0));
        for (int r = 0; r < 6; r++) {
            float fr = float(r);
            float rootVis = (r < 4) ? 1.0 : ((r == 4) ? smoothstep(1.55, 2.05, stage) : smoothstep(3.0, 3.5, stage));
            if (rootVis > 0.01) {
                float ang0 = (fr / 6.0) * 6.2831853 + 0.42 + sin(t * 0.16 + fr * 2.1) * 0.08;
                float spin = (mod(fr, 2.0) < 0.5) ? 1.0 : -1.0;
                float q = clamp((rNorm - 1.0) / max(outerR - 1.0, 0.2), 0.0, 1.0);
                float expectedAng = ang0 - spin * 1.18 * pow(q, 1.15) + 0.09 * sin(q * 3.14159 - t * 0.9 + fr);
                float dAng = mod(theta - expectedAng + 3.14159265, 6.2831853) - 3.14159265;
                float distPerp = abs(dAng) * angDist;
                float edgeFade = smoothstep(outerR, outerR * 0.38, rNorm) * smoothstep(0.76, 0.96, rNorm);
                float halfW = max(baseWidth * (0.14 + 0.88 * smoothstep(outerR, 1.05, rNorm)) * rootVis, 0.0008);
                occ = max(occ, smoothstep(halfW * 1.30, halfW * 0.60, distPerp) * edgeFade * rootVis);
            }
        }
    }
    return occ;
}

// 8-step radial volumetric light & blacklight shadow-ray march from Sun/Moon outward
vec2 evalRadialOcclusionRays(vec2 localPos, float angDist, float stage, float t) {
    if (angDist > 1.10 || angDist < 0.04) {
        return vec2(0.0, 0.0);
    }
    float rayOcc = 0.0;
    float beamVis = 0.0;
    for (int s = 1; s <= 8; s++) {
        float f = mix(0.045, 0.28, float(s) / 8.0);
        vec2 samplePos = normalize(localPos + vec2(1e-5)) * min(angDist, f);
        float hit = evalCoilOcclusionOnly(samplePos, stage, t);
        rayOcc += hit * (1.1 - float(s) * 0.06);
        beamVis += (1.0 - hit);
    }
    float shadowRay = clamp(rayOcc / 3.2, 0.0, 1.0) * exp(-angDist * 2.1);
    float lightRay = clamp(pow(beamVis / 8.0, 2.2), 0.0, 1.0) * exp(-angDist * 2.8);
    return vec2(lightRay, shadowRay);
}

// Stage 4-5 colossal Blacklight skyline tentacles: abyssal obsidian core + light-eating dark aura + wet crimson veins
vec4 evalBlacklightSkyTentacles(float az, float el, float t, float growT, float overDrive,
                                int count, float layerSeed, float wScale, float hazeMix, vec3 hazeCol) {
    float span = 6.2831853 / float(count);
    float baseIdx = floor(az / span);
    vec3 bestCol = vec3(0.0);
    float bestAlpha = 0.0;
    float bestAura = 0.0;

    for (int k = -1; k <= 1; k++) {
        float sector = baseIdx + float(k);
        float id = mod(sector, float(count));
        if (id < 0.0) id += float(count);
        float r0 = hash11(id * 3.17 + layerSeed);
        float r1 = hash11(id * 7.41 + layerSeed + 19.3);
        float r2 = hash11(id * 11.13 + layerSeed + 41.7);

        float rootAz = (sector + 0.5 + 0.34 * (r0 - 0.5)) * span;
        float rootEl = mix(0.60, 0.98, r1);
        float dropLen = mix(0.48, 0.84, r2) * growT * (1.0 + 0.22 * overDrive);

        if (dropLen > 0.05) {
            float p = clamp((rootEl - el) / dropLen, 0.0, 1.0);
            float inRange = step(el, rootEl) * step(rootEl - dropLen, el);
            if (inRange > 0.5) {
                float speed = 1.15 + 0.45 * overDrive + 0.35 * r1;
                float sway = sin(p * 4.4 - t * speed + r0 * 6.28) * (0.045 + 0.14 * p)
                           + cos(p * 2.7 - t * 0.75 + r2 * 6.28) * 0.05 * p;
                float centerAz = rootAz + sway;
                float cosEl = max(cos(el), 0.24);
                float perpDist = abs((az - centerAz) * cosEl);

                float segBulb = 0.90 + 0.12 * sin(p * 28.0 + id * 2.3);
                float width = wScale * mix(0.036, 0.058, r0) * (0.58 + 0.42 * growT) * segBulb
                            * pow(max(1.0 - p, 0.0), 0.84);
                width = max(width, 0.0014);
                float cylU = perpDist / width;

                float aura = exp(-perpDist / (width * 2.2)) * smoothstep(0.0, 0.14, p) * smoothstep(1.0, 0.84, p);
                bestAura = max(bestAura, aura * (1.0 - hazeMix * 0.5));

                if (cylU < 1.0) {
                    float cylZ = sqrt(max(1.0 - cylU * cylU, 0.0));
                    float rootMelt = smoothstep(0.0, 0.14, p);
                    float tipFade = smoothstep(1.0, 0.90, p);
                    float edgeAA = smoothstep(1.0, 0.82, cylU);
                    float a = rootMelt * tipFade * edgeAA;

                    vec2 uvF = fract(vec2(cylU * 0.55 + 0.5 + p * 0.45, p * 5.2 - t * 0.10));
                    vec2 uvSkin = fract(vec2(cylU * 0.65 + p * 1.1, p * 4.4 - t * 0.22));
                    vec2 uvFiber = vec2(clamp(abs(cylU) * 0.24 + 0.01, 0.01, 0.24), fract(p * 6.0 - t * 0.10));
                    vec3 flesh = texture(Sampler0, uvF).rgb;
                    vec4 skinWeb = texture(Sampler1, uvSkin);
                    vec3 fiber = texture(Sampler2, uvFiber).rgb;

                    float rim = pow(1.0 - cylZ, 2.2);
                    float wetSheen = pow(max(1.0 - abs(cylU - 0.30) * 1.35, 0.0), 10.0) * cylZ;

                    // Cool consume_body.fsh-style charcoal-graphite fiber core + wet specular glint
                    vec3 bodyCol = mix(flesh * vec3(0.08, 0.08, 0.10), fiber * vec3(0.92, 0.92, 0.96), 0.85) * (0.36 + 0.64 * cylZ);
                    bodyCol = mix(bodyCol, skinWeb.rgb * (0.45 + 0.55 * cylZ), skinWeb.a * 0.45);
                    bodyCol += vec3(0.18, 0.19, 0.22) * wetSheen * 0.65;
                    bodyCol += vec3(0.14, 0.14, 0.18) * rim * 0.55;
                    bodyCol = mix(bodyCol, hazeCol, hazeMix + p * 0.18 * hazeMix);

                    if (a > bestAlpha) {
                        bestAlpha = a;
                        bestCol = bodyCol;
                    }
                }
            }
        }
    }
    return vec4(bestCol, max(bestAlpha, bestAura * 0.62));
}

void main() {
    float stage = clamp(ApexParams.x, 0.0, 5.0);
    float t = ApexParams.y;
    float burst = clamp(ApexParams.z, 0.0, 1.0);
    if (stage <= 0.005 && burst <= 0.001) {
        discard;
    }

    vec3 dir = normalize(vDir);
    float upY = clamp(dir.y, 0.0, 1.0);
    float el = asin(clamp(dir.y, -1.0, 1.0));
    float az = safeAtan(dir.z, dir.x);
    float zenithPhi = acos(clamp(dir.y, -1.0, 1.0));

    float s1 = smoothstep(0.0, 1.0, stage);
    float s2 = smoothstep(0.9, 2.1, stage);
    float s3 = smoothstep(1.8, 3.0, stage);
    float s4 = smoothstep(2.8, 4.1, stage);
    float s5 = smoothstep(4.0, 5.0, stage);

    // Live Sun/Moon tangent plane basis
    vec3 cDir = normalize(EclipseDir);
    vec3 refAxis = abs(cDir.y) < 0.96 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 cRight = normalize(cross(refAxis, cDir));
    vec3 cUp = cross(cDir, cRight);
    float cosAng = clamp(dot(dir, cDir), -1.0, 1.0);
    float angDist = acos(cosAng);
    vec2 localPos = vec2(dot(dir, cRight), dot(dir, cUp));
    float celestialVis = clamp(ApexSkyTint.w, 0.0, 1.0);

    // 1. Restrained Eclipse Atmosphere & Storm Backdrop (keeps natural sky clear in Stage 1!)
    vec3 zenithCol = mix(vec3(0.04, 0.03, 0.06), vec3(0.015, 0.003, 0.008), smoothstep(0.5, 4.5, stage));
    vec3 midCol = mix(vec3(0.09, 0.04, 0.05), vec3(0.08, 0.014, 0.020), s3);
    vec3 horizonHaze = mix(ApexSkyTint.rgb * 0.72, vec3(0.45, 0.09, 0.05), s3);
    vec3 col = mix(horizonHaze, midCol, smoothstep(0.0, 0.30, upY));
    col = mix(col, zenithCol, smoothstep(0.18, 0.85, upY));

    float skyMask = smoothstep(-0.12, 0.10, dir.y);
    float cloudDensity = 0.0;
    if (s2 > 0.01 && skyMask > 0.001) {
        vec2 domeUv = dir.xz / (max(dir.y, 0.0) + 0.24);
        float cNoise = fbm3(domeUv * 1.45 + vec2(t * 0.025, t * 0.015));
        float cThreshold = mix(0.68, 0.44, s4);
        cloudDensity = smoothstep(cThreshold, cThreshold + 0.26, cNoise) * skyMask * s2;
        vec3 cloudCol = mix(vec3(0.022, 0.006, 0.012), vec3(0.32, 0.06, 0.04), pow(max(cosAng, 0.0), 4.0) * celestialVis);
        col = mix(col, cloudCol, cloudDensity * 0.78);
    }

    // 2. Stage 2.2+: Restrained Zenith Charcoal-Graphite Lacework Canopy (matching ConsumeBodySurface)
    if (s2 > 0.01 && skyMask > 0.001) {
        vec2 mUv = dir.xz / (max(dir.y, 0.0) + 0.34);
        float domeSpan = smoothstep(mix(0.70, 1.48, clamp((stage - 0.9) / 2.4, 0.0, 1.0)), 0.12, zenithPhi);
        vec2 vor = voronoiFlesh(mUv * 3.6 + vec2(sin(t * 0.05) * 0.12, cos(t * 0.04) * 0.12));
        float lobe = clamp(1.0 - vor.x * 1.08, 0.0, 1.0);
        float seam = smoothstep(0.22, 0.015, vor.y);
        vec3 mFlesh = texture(Sampler0, fract(mUv * 0.95)).rgb;
        vec4 mSkin = texture(Sampler1, fract(mUv * 1.25 - normalize(mUv + vec2(1e-4)) * (t * 0.16)));

        vec3 darkFlesh = mFlesh * vec3(0.24, 0.08, 0.10) * (0.45 + 0.55 * lobe);
        darkFlesh += vec3(0.38, 0.08, 0.08) * seam * s3 * 0.45;
        darkFlesh = mix(darkFlesh, mSkin.rgb * 0.82, mSkin.a * (0.45 + 0.40 * s3));
        col = mix(col, darkFlesh, clamp((0.18 * s2 + 0.40 * s3) * domeSpan * (1.0 - cloudDensity * 0.25), 0.0, 0.72));
    }

    // 3. Stage 4-5: Colossal Black-Light Skyline Tentacles (strictly behind buildings)
    if (s4 > 0.01 && dir.y > -0.04) {
        vec3 farHaze = mix(horizonHaze, vec3(0.20, 0.03, 0.03), 0.50);
        vec4 farT = evalBlacklightSkyTentacles(az + 0.14, el, t * 0.85, s4, s5, 12, 11.3, 1.28, 0.38, farHaze);
        col = mix(col, farT.rgb, farT.a * 0.92 * skyMask);
        vec4 midT = evalBlacklightSkyTentacles(az, el, t, s4, s5, 9, 37.9, 1.08, 0.08, farHaze);
        col = mix(col, midT.rgb, midT.a * 0.98 * skyMask);
    }

    // 4. CORE FEATURE: Light-Eating Blacklight Consume Tendrils on Real Sun/Moon + Volumetric God-Rays & Shadow Rays
    float occlusionAlpha = 0.0;
    if (s1 > 0.01 && celestialVis > 0.01) {
        float coilAlong = 0.0;
        vec4 coil = evalCelestialBlacklightCoil(localPos, angDist, stage, t, coilAlong);
        float solid = coil.x;
        float darkAura = coil.y;
        float skinMix = coil.z;
        float cylSigned = coil.w;
        float cylZ = sqrt(max(0.0, 1.0 - cylSigned * cylSigned));

        // 8-step radial light rays through lacework cutouts & tentacle gaps + blacklight shadow shafts
        vec2 rays = evalRadialOcclusionRays(localPos, angDist, stage, t);
        float lightRay = rays.x;
        float blackRay = rays.y;

        vec3 rayColor = mix(vec3(1.25, 0.84, 0.48), vec3(1.12, 0.34, 0.20), smoothstep(0.9, 3.8, stage));
        col *= (1.0 - blackRay * (0.56 + 0.28 * s2) * celestialVis);
        col += rayColor * lightRay * (0.74 + 0.32 * (1.0 - s4)) * celestialVis * (1.0 - solid);

        // Solar/lunar diffraction halo right behind foreground tentacles
        float solarRim = exp(-abs(angDist - 0.112) * 32.0) * (1.0 - solid * 0.85);
        col += mix(vec3(1.32, 0.74, 0.40), vec3(1.18, 0.28, 0.16), s2) * solarRim * 0.56 * celestialVis;

        // Sleek light-eating cold dark energy aura eating sky brightness around the orb & main tendrils
        float limbDarkHalo = exp(-pow((angDist - CELESTIAL_ORB_R * 1.04) / 0.032, 2.0)) * 0.48 * s1;
        float auraOnly = clamp(max(darkAura, limbDarkHalo) - solid * 0.70, 0.0, 1.0) * celestialVis;
        col = mix(col, vec3(0.008, 0.006, 0.015), auraOnly * 0.85);
        float grazingEdge = smoothstep(0.16, 0.04, angDist) * auraOnly * (1.0 - solid);
        col += mix(vec3(1.12, 0.52, 0.24), vec3(1.05, 0.26, 0.16), s2) * grazingEdge * 0.82;

        // Crisp consume_body.fsh-style cold charcoal-graphite core + wet sheen (no garish red wash)
        vec2 cSkinUv = fract(vec2((safeAtan(localPos.y, localPos.x) / 6.2831853 + 0.5) * 3.0 + t * 0.006,
                (asin(clamp(angDist / CELESTIAL_ORB_R, 0.0, 1.0)) / 1.5707963) * 1.8 + t * 0.22));
        vec2 cFiberUv = vec2(clamp(abs(cylSigned) * 0.24 + 0.01, 0.01, 0.24), fract(coilAlong * 2.4 - t * 0.12));
        vec3 cSkin = texture(Sampler1, cSkinUv).rgb;
        vec3 cFiber = texture(Sampler2, cFiberUv).rgb;
        vec3 rawCharcoal = mix(cFiber, cSkin, skinMix);

        float shade = mix(0.54 + 0.46 * cylZ, 0.88, skinMix);
        float wetEdge = pow(clamp(1.0 - cylZ, 0.0, 1.0), 3.0) * (1.0 - skinMix * 0.5);
        vec3 blackCore = rawCharcoal * shade + vec3(0.12, 0.13, 0.16) * wetEdge;
        col = mix(col, blackCore, solid * celestialVis);

        occlusionAlpha = max(solid * 0.995, max(darkAura * 0.84, max(lightRay * 0.64, blackRay * 0.58))) * celestialVis;
    }

    // 5. Stage-Up Shockwave
    if (burst > 0.001) {
        float shockR = burst * 2.4;
        float shockDist = abs(angDist - shockR);
        float shockBand = exp(-(shockDist * shockDist) / 0.0045) * (1.0 - smoothstep(0.65, 1.0, burst));
        col += vec3(1.25, 0.28, 0.14) * shockBand;
    }

    col = col / (1.0 + col * 0.36);
    float horizonBlend = smoothstep(-0.04, 0.10, dir.y);
    col = mix(FogColor.rgb, col, horizonBlend);

    // Restrained Stage 1 sky alpha so real sky & Sun stay crisp while Blacklight coils & rays dominate!
    float baseSkyAlpha = mix(0.18, 0.96, smoothstep(0.8, 3.2, stage)) * s1;
    float burstFade = burst > 0.001 ? smoothstep(0.0, 0.12, burst) * (1.0 - smoothstep(0.65, 1.0, burst)) : 0.0;
    float alpha = clamp(max(baseSkyAlpha, occlusionAlpha) + burstFade * 0.45, 0.0, 1.0);
    fragColor = vec4(col, alpha) * ColorModulator;
}
