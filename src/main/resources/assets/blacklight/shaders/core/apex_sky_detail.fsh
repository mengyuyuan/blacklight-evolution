#version 150

in vec2 texCoord;
in vec4 tint;
uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform vec4 DiscExposure;
out vec4 fragColor;

void main() {
    fragColor = texture(Sampler0, texCoord) * tint;
    if (abs(DiscExposure.w)>0.001) {
        vec2 uv=(gl_FragCoord.xy-DiscExposure.xy)*DiscExposure.z;
        if (all(greaterThanEqual(uv,vec2(0.0))) && all(lessThanEqual(uv,vec2(1.0)))) {
            vec3 screen=texture(Sampler1,uv).rgb;
            float luma=dot(vec3(.30,.57,.13),screen);
            float disc=DiscExposure.w>0.0 ? smoothstep(.915,.987,luma) : smoothstep(.30,.68,luma);
            fragColor.a*=mix(1.0,disc,abs(DiscExposure.w));
        }
    }
    if (fragColor.a < 0.001) discard;
}
