#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 local;
layout(location = 1) flat in vec4 paint;
layout(location = 2) flat in vec4 box;
layout(location = 3) flat in float angle;
layout(location = 0) out vec4 fragColor;

// Radial contours have a common centre, so interpolating two radii never
// folds a petal across another or moves the indicator off its axis.
float contour(int i, float t) {
    if (i == 0) return 0.81 + 0.16 * cos(10.0 * t);
    if (i == 1) return 0.91 + 0.075 * cos(9.0 * t);
    if (i == 2) {
        float side = mod(t + 0.314159, 1.256637) - 0.628319;
        return 0.81 / cos(side * 0.94);
    }
    vec2 p = abs(vec2(cos(t), sin(t)));
    if (i == 3) return p.x < 0.60 ? 0.56 / p.y : 0.42*p.x + sqrt(0.3136 - 0.1764*p.y*p.y);
    if (i == 4) return 0.82 + 0.15 * cos(7.0 * t);
    if (i == 5) return 0.83 - 0.14 * cos(4.0 * t);
    return inversesqrt(2.6 * p.x*p.x + 1.04 * p.y*p.y);
}

void main() {
    float d;
    if (box.z >= 0.0) {
        float r = local.y < 0.0 ? box.z : box.w;
        vec2 q = abs(local) - box.xy + r;
        d = length(max(q,0.0)) + min(max(q.x,q.y),0.0) - r;
    } else {
        float t = atan(local.y, local.x + 0.00001) - angle;
        int i = int(box.w) % 7;
        float r = mix(contour(i,t), contour((i+1)%7,t), fract(box.w));
        d = length(local) - r * box.x;
    }
    float aa = max(0.08, 0.55 * fwidth(d));
    fragColor = vec4(paint.rgb, paint.a * (1.0 - smoothstep(-aa,aa,d)));
}
