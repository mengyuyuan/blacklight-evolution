#version 150

uniform sampler2D DiffuseSampler;
uniform vec2 InSize;
uniform float BlurStrength;
uniform float Time;
uniform float Intensity;
uniform float BiasX;
uniform float BiasY;
in vec2 texCoord;
in vec2 oneTexel;
out vec4 fragColor;

const float PI = 3.14159265359;
const float SECTORS = 112.0;

float hash(float value) {
    return fract(sin(value * 91.3458 + 17.173) * 47453.5453);
}

void main() {
    vec2 invSize = 1.0 / max(InSize, vec2(1.0));
    vec2 aspect = vec2(InSize.x * invSize.y, 1.0);
    vec2 delta = (texCoord - vec2(0.5 + BiasX, 0.5 + BiasY)) * aspect;
    float radius = length(delta);
    float safeZone = length((texCoord - vec2(0.5)) * aspect);
    float edge = smoothstep(0.22, 0.57, safeZone) * smoothstep(0.16, 0.46, radius);
    vec4 clean = texture(DiffuseSampler, texCoord);
    float drive = clamp(Intensity, 0.0, 1.0);
    if (edge <= 0.0 || drive <= 0.0) {
        // Fog clears carry zero alpha. This pass replaces the entire world colour.
        fragColor = vec4(clean.rgb, 1.0);
        return;
    }

    // The displaced vanishing point conveys strafing without blurring the reticle.
    vec2 direction = delta / max(0.001, radius);
    vec2 trail = direction * invSize * clamp(InSize.y * 0.006, 3.0, 10.0) * edge * drive;
    vec3 scene = clean.rgb;
    if (BlurStrength > 0.0) {
        vec3 sweep = texture(DiffuseSampler, texCoord - trail * 0.40).rgb * 0.65
               + texture(DiffuseSampler, texCoord - trail).rgb * 0.35;
        scene = mix(scene, sweep, drive * edge * 0.28 * BlurStrength);
    }

    // Each spoke has a stable phase and velocity. Hide the wrap at both ends of travel.
    float angle = (atan(delta.y, delta.x) + PI) * (SECTORS / (2.0 * PI));
    float sector = mod(floor(angle), SECTORS);
    float distanceToLine = abs(fract(angle) - 0.5) * 2.0;
    float seed = hash(sector);
    float phase = hash(sector + 281.0);
    float travel = fract(Time * (1.65 + seed * 1.55) + phase);
    float centre = mix(0.19, 1.13, travel * (0.80 + 0.20 * travel));
    float width = mix(0.035, 0.11, phase) * (0.7 + drive * 0.6);
    float segment = 1.0 - smoothstep(0.0, width * 1.7, abs(radius - centre));
    float fade = smoothstep(0.0, 0.12, travel) * (1.0 - smoothstep(0.84, 1.0, travel));
    float line = 1.0 - smoothstep(0.01, 0.10 + phase * 0.09, distanceToLine);
    float activity = smoothstep(0.53, 0.91, seed);
    float luma = dot(scene, vec3(0.2126, 0.7152, 0.0722));
    float contrast = mix(0.34, 1.0, smoothstep(0.05, 0.68, luma));
    float streak = activity * line * segment * fade * edge * contrast * drive;
    vec3 tint = mix(vec3(0.82, 0.87, 0.88), vec3(0.56, 0.033, 0.051), step(0.81, phase));
    scene = mix(scene, tint, streak * 0.54);
    float vignette = smoothstep(0.48, 0.98, safeZone) * drive;
    scene *= 1.0 - vignette * 0.10;
    fragColor = vec4(scene, 1.0);
}
