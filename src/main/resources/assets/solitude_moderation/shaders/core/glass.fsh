#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
layout(location = 0) in vec2 local;
layout(location = 1) in vec4 scene;
layout(location = 2) flat in vec4 base;
layout(location = 3) flat in vec4 lens;
layout(location = 4) flat in vec4 other;
layout(location = 5) flat in vec4 optics;
layout(location = 6) flat in vec3 detail;
layout(location = 7) flat in vec2 bridge;
layout(location = 0) out vec4 fragColor;

float roundedBox(vec2 p, vec2 halfSize, float r) {
    vec2 d = abs(p) - halfSize + r;
    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - r;
}

// Smooth union localised at the two facing edges. A long pair of parallel
// buttons makes a short liquid neck instead of fusing along its entire length.
vec2 field(vec2 p) {
    float a = roundedBox(p, lens.xy, lens.z);
    if (detail.z == 0.0) return vec2(a, -1.0);
    float b = roundedBox(p - other.xy, other.zw, lens.w);
    vec2 delta = p - bridge;
    float k = abs(detail.z) * exp(-dot(delta, delta) / 320.0);
    float h = max(0.0, k - abs(a - b));
    return vec2(min(a,b) - h * h * 0.25 / max(k, 0.001), a - b);
}

vec3 frost(vec2 uv, vec2 spread) {
    vec3 col = texture(Sampler0, uv).rgb;
    if (optics.x == 0.0) return col;
    vec2 d = spread * 0.53;
    vec3 taps = texture(Sampler0, uv + d).rgb + texture(Sampler0, uv - d).rgb;
    d.x = -d.x;
    taps += texture(Sampler0, uv + d).rgb + texture(Sampler0, uv - d).rgb;
    vec2 e = vec2(spread.x, 0.0), f = vec2(0.0, spread.y);
    vec3 rim = texture(Sampler0, uv + e).rgb + texture(Sampler0, uv - e).rgb
             + texture(Sampler0, uv + f).rgb + texture(Sampler0, uv - f).rgb;
    return col * 0.16 + taps * 0.13 + rim * 0.08;
}

void main() {
    vec2 sd = field(local);
    float d = sd.x;
    float aa = max(0.12, fwidth(local.x) * 0.6);
    // Partition a merged pair so that the bridge only receives one layer of light.
    if (detail.z != 0.0 && (sd.y > 0.0 || (sd.y == 0.0 && detail.z < 0.0))) discard;
    float coverage = 1.0 - smoothstep(-aa, aa, d);
    int finish = int(detail.x);
    if (finish == 7) {
        if (detail.y > 0.5) coverage *= smoothstep(-1.0 - aa, -1.0 + aa, d);
        fragColor = vec4(base.rgb, coverage * base.a);
        return;
    }
    float touch = detail.y;
    float shadow = exp(-max(0.0, d) * 0.67) * (local.y > 0.0 ? 0.31 : 0.13);
    if (coverage <= 0.0) {
        if (d > 6.0) discard;
        fragColor = vec4(0.01, 0.02, 0.05, base.a * shadow);
        return;
    }
    vec2 n = vec2(field(local + vec2(0.18, 0.0)).x, field(local + vec2(0.0, 0.18)).x) - d;
    n /= max(length(n), 0.001);
    float thickness = clamp(lens.z * 0.54, 2.0, 7.0);
    float edge = smoothstep(-thickness, 0.0, d);
    float bevel = 1.0 - smoothstep(-0.2, 0.70 + aa * 0.5, abs(d + 0.35));
    float light = dot(n, vec2(-0.54, -0.842));
    float shine = 0.17 + 0.48 * max(light, 0.0) + 0.35 * pow(abs(light), 5.0);
    vec2 shift = -n * edge * edge * (thickness + 2.5) * optics.y;
    vec2 uv = scene.xy + scene.zw * shift;
    vec3 col = frost(uv, scene.zw * optics.x * (3.4 - 2.6 * edge));
    float lum = dot(col, vec3(0.2126,0.7152,0.0722));
    col = mix(vec3(lum), col, 1.25);
    float density = 0.13 + 0.76 * optics.z;
    float facing = local.y / max(1.0, lens.y);
    vec3 ink = base.rgb;
    if (finish == 0 || finish == 2 || finish == 6) {
        // Keep white text readable over snow, lava and a bright sky.
        ink *= min(1.0, 0.39 / max(dot(ink,vec3(0.21,0.72,0.07)), 0.01));
        if (finish == 2) { ink *= 0.48; density += 0.09; }
        if (finish == 6) { ink *= 0.6; density = 0.93; }
        col = mix(col, ink, min(0.95, density));
        col *= min(1.0, 0.39 / max(dot(col, vec3(0.21,0.72,0.07)), 0.01));
        col += 0.048 + touch * 0.06 - facing * 0.038;
    } else if (finish == 4) {
        col = mix(col, ink, 0.97 - 0.48 * touch);
    } else {
        col = mix(col, ink, finish == 3 ? 0.96 : 0.86);
        col += 0.035 * touch - facing * 0.048;
    }
    col += edge * (0.05 + light * 0.065) + pow(max(0.0, -facing), 4.0) * 0.045;
    float specular = bevel * (shine + 0.11 * touch);
    if (finish == 5) col = mix(col, vec3(1.0,0.12,0.16), smoothstep(-2.2,-1.3,d));
    col = mix(col, vec3(1.0), clamp(specular, 0.0, 0.91));
    float alpha = coverage + (1.0 - coverage) * shadow;
    fragColor = vec4(col * coverage / alpha, base.a * alpha);
}
