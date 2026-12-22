#version 150

// Same stereographic coordinates and art as the entity-pass fallback.
// This path uses filtered, precomputed fields instead of per-pixel ray marching.
uniform sampler2D Sampler0; // filaments
uniform sampler2D Sampler1; // thin membrane
uniform sampler2D Sampler2; // opaque vault
uniform vec4 ApexParams;    // display stage, seconds, one-shot pulse, day
uniform vec4 ApexSkyTint;   // horizon, celestial visibility
uniform vec3 EclipseDir;
uniform vec4 ColorModulator;
uniform vec4 FogColor;
in vec3 vDir;
out vec4 fragColor;

vec4 over(vec4 under, vec4 top) {
    return under * (1.0-top.a) + vec4(top.rgb*top.a,top.a);
}

vec4 voronoiFlesh(vec2 uv, float thickness) {
    // Sample warped, pre-baked cellular ridges with their original transparent openings.
    vec2 p = 0.5 + (uv - 0.5) * (1.0-0.12*thickness);
    return texture(Sampler1,p);
}

float evalCelestialBlacklightCoil(vec3 dir) {
    // Light leaking around the moving 3D branch network at the sun or moon.
    float d = 1.0-clamp(dot(dir,EclipseDir),0.0,1.0);
    return (1.0-smoothstep(0.0,0.081,d))*ApexSkyTint.a;
}

float evalRadialOcclusionRays(vec2 uv, float y) {
    // Broken shafts between the hanging lips of the canopy.
    float phase = fract(0.018*ApexParams.y);
    vec2 p = 0.5+(uv-0.5)*mix(0.80,0.94,0.5+0.5*sin(phase*6.283185));
    float covered = texture(Sampler1,p).a;
    return (1.0-covered) * smoothstep(0.0,0.12,y) * (1.0-smoothstep(0.12,0.47,y));
}

void main() {
    float stage=ApexParams.x;
    vec3 d=normalize(vDir);
    if (stage<=1.03 || d.y<=0.0) discard;
    float network=smoothstep(1.03,2.0,stage);
    float veil=smoothstep(2.03,3.0,stage);
    float thick=smoothstep(3.0,5.0,stage);
    float closure=smoothstep(4.0,5.0,stage);
    float day=ApexParams.w;
    float beat=ApexParams.z;
    float angle=0.018*sin(ApexParams.y*0.17);
    mat2 drift=mat2(cos(angle),sin(angle),-sin(angle),cos(angle));
    vec2 uv=0.5+drift*d.xz*(0.494/(1.0+d.y));
    vec4 layer=vec4(0.0);
    if (veil>0.0) {
        float sun=evalCelestialBlacklightCoil(d);
        float rays=evalRadialOcclusionRays(uv,d.y);
        vec3 sky=mix(FogColor.rgb,ApexSkyTint.rgb,0.66);
        vec3 band=mix(sky,vec3(1.0,0.48,0.27),0.62*day+0.17);
        float low=1.0-smoothstep(0.02,0.33,d.y);
        layer=over(layer,vec4(band,(0.26*rays*(1.0-closure)+0.57*low*closure)*veil));
        if (closure>0.0) {
            vec4 vault=texture(Sampler2,uv);
            vault.a*=closure;
            vault.rgb*=0.62+0.44*day;
            vault.rgb+=vec3(0.21,0.027,0.04)*beat;
            layer=over(layer,vault);
        }
        vec4 membrane=voronoiFlesh(uv,thick);
        membrane.a*=veil*(1.0-0.56*closure)*(1.0-0.24*sun);
        membrane.rgb*=0.55+0.45*day;
        membrane.rgb+=vec3(0.31,0.075,0.03)*sun*(1.0-closure);
        membrane.rgb+=vec3(0.17,0.03,0.04)*beat;
        layer=over(layer,membrane);
    }
    vec4 roots=texture(Sampler0,uv);
    roots.a*=network*(0.68-0.29*closure);
    layer=over(layer,roots);
    if (layer.a<0.001) discard;
    fragColor=vec4(layer.rgb/layer.a,layer.a)*ColorModulator;
}
