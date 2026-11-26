#version 150

uniform sampler2D DiffuseSampler;
uniform vec2 InSize;
uniform float Strength;
uniform float TintR;
uniform float TintG;
uniform float TintB;
uniform float Desat;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec3 color = texture(DiffuseSampler, texCoord).rgb;
    float s = clamp(Strength, 0.0, 1.0);
    if (s <= 0.001) {
        fragColor = vec4(color, 1.0);
        return;
    }
    vec2 delta = texCoord - vec2(0.5, 0.5);
    float radius = length(delta * vec2(InSize.x / max(InSize.y, 1.0), 1.0));
    float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
    vec3 graded = mix(color, vec3(luma), clamp(Desat * s, 0.0, 0.45));
    // Subtle urban crisis color cast and contrast lift without crushing blacks
    graded = graded * mix(vec3(1.0), vec3(TintR, TintG, TintB), s * 0.42);
    graded = (graded - 0.5) * (1.0 + 0.08 * s) + 0.5;
    // Gentle atmospheric vignette on frame edge
    float vig = smoothstep(0.45, 1.05, radius) * s * 0.22;
    graded *= (1.0 - vig);
    fragColor = vec4(clamp(graded, 0.0, 1.0), 1.0);
}
