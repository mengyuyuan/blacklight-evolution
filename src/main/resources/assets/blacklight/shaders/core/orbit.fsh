#version 150

in vec2 texCoord;
in vec4 tint;
uniform sampler2D Sampler0;
out vec4 fragColor;

void main() {
    // Preserve sub-10% alpha in the corona, sparse stars, and the final wisps of cloud.
    // Only the glow and star tiles are smooth. Planet surfaces stay pixel sharp.
    vec2 uv = texCoord * 8.0;
    ivec2 tile = ivec2(uv);
    if (tile.y == 3 && (tile.x == 2 || tile.x == 4)) {
        vec2 d = abs(fract(uv) * 2.0 - 1.0);
        float r = length(d);
        float a = tile.x == 2 ? exp(-4.75 * pow(r, 1.55))
                              : exp(-7.0*r) + 0.48*exp(-3.0*r-48.0*min(d.x,d.y));
        fragColor = vec4(tint.rgb, tint.a * a * (1.0-smoothstep(0.8,1.0,r)));
    } else {
        fragColor = texture(Sampler0, texCoord) * tint;
    }
    if (fragColor.a < 0.001) discard;
}
