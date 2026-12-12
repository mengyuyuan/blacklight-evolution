#version 150

uniform sampler2D DiffuseSampler;
uniform vec2 InSize;
uniform float BlurStrength;
uniform float WaveAge;
uniform float Pulse;
uniform float Heavy;
uniform float Side;
uniform float Time;
in vec2 texCoord;
in vec2 oneTexel;
out vec4 fragColor;

void main() {
    vec2 invSize = 1.0 / max(InSize, vec2(1.0));
    vec2 delta = texCoord - vec2(0.5);
    vec2 ds = delta * vec2(InSize.x * invSize.y, 1.0);
    float radius = length(ds);
    float edge = smoothstep(0.19, 0.68, radius);
    float amount = min(Pulse, 1.25);
    vec4 clean = texture(DiffuseSampler, texCoord);
    if (edge <= 0.0 || amount <= 0.0) {
        // Fog clears carry zero alpha. This pass replaces the entire world colour.
        fragColor = vec4(clean.rgb, 1.0);
        return;
    }

    // Sample in pixels. The edge displacement stays bounded on ultrawide displays.
    vec2 ray = ds / max(0.001, radius);
    vec2 motion = (ray - vec2(0.32 * Side, 0.0)) * invSize * edge * amount;
    float pixels = clamp(InSize.y / 1080.0, 0.6, 1.7);
    vec2 fringe = motion * pixels * 1.45;
    vec2 lo = 0.5 * invSize, hi = vec2(1.0) - lo;
    // Propagating pressure ring, bounded in screen pixels. Keep the aiming area clear.
    float age = clamp(WaveAge, 0.0, 1.0);
    float front = radius - mix(0.19, 0.88, age * (2.0 - age));
    float ring = 1.0 - smoothstep(0.0, 0.092, abs(front));
    float shift = min(3.5, 4.0 * amount * Heavy * edge * ring * (1.0 - age));
    vec2 uv = clamp(texCoord + ray * shift * invSize, lo, hi);
    clean = texture(DiffuseSampler, uv);
    vec3 scene = clean.rgb;
    scene.r = texture(DiffuseSampler, clamp(uv + fringe, lo, hi)).r;
    scene.b = texture(DiffuseSampler, clamp(uv - fringe, lo, hi)).b;

    // Light combos get a crisp edge accent. Only hard contacts pull the periphery.
    if (Heavy > 0.5 && Pulse > 0.11 && BlurStrength > 0.0) {
        vec2 travel = motion * pixels * (8.0 * Heavy * BlurStrength);
        vec3 smear = clean.rgb * 0.40;
        smear += texture(DiffuseSampler, clamp(uv - travel * 0.28, lo, hi)).rgb * 0.30;
        smear += texture(DiffuseSampler, clamp(uv - travel * 0.62, lo, hi)).rgb * 0.20;
        smear += texture(DiffuseSampler, clamp(uv - travel, lo, hi)).rgb * 0.10;
        scene = mix(scene, smear, min(0.76, edge * amount * smoothstep(0.5, 0.95, Heavy)));
    }
    float luma = dot(scene, vec3(0.2126, 0.7152, 0.0722));
    float pressure = edge * amount;
    scene = mix(scene, vec3(luma), 0.19 * pressure);
    float rim = smoothstep(0.32, 0.93, radius) * pressure;
    scene *= vec3(1.0) - vec3(0.10, 0.30, 0.27) * rim;
    // A brief warm rim on the side facing the swing, with no centre flash.
    float rimLight = (1.0 - 0.55 * ray.x * Side) * (1.0 - luma);
    scene += vec3(0.076, 0.021, 0.010) * rimLight * rim * amount;
    float grain = fract(52.982 * fract(dot(floor(texCoord * InSize), vec2(0.06711, 0.00584)) + floor(Time * 24.0) * 0.137));
    scene += (grain - 0.5) * 0.011 * pressure;
    fragColor = vec4(clamp(scene, 0.0, 1.0), 1.0);
}
