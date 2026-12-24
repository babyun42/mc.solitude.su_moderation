#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};
layout(std140) uniform Projection { mat4 ProjMat; };

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec2 UV3;
layout(location = 6) in float LineWidth;

layout(location = 0) out vec2 local;
layout(location = 1) out vec4 scene;
layout(location = 2) flat out vec4 base;
layout(location = 3) flat out vec4 lens;
layout(location = 4) flat out vec4 other;
layout(location = 5) flat out vec4 optics;
layout(location = 6) flat out vec3 detail;
layout(location = 7) flat out vec2 bridge;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position.xy, 0.0, 1.0);
    local = UV0;
    scene = vec4(gl_Position.xy * 0.5 + 0.5, ProjMat[0][0] * 0.5, ProjMat[1][1] * 0.5);
    base = Color;
    int material = int(UV3.x);
    int shape = int(UV3.y);
    lens = vec4(abs(UV0) - 8.0, Position.z, float((shape >> 16) & 255) / 8.0);
    other = vec4(UV1, UV2) / 16.0;
    vec2 low = max(-lens.xy, other.xy - other.zw);
    vec2 high = min(lens.xy, other.xy + other.zw);
    vec2 span = high - low;
    // The spare scalar vertex channel carries the cursor's offset along the edge.
    bridge = (low + high) * 0.5 + (span.x >= span.y ? vec2(LineWidth, 0.0) : vec2(0.0, LineWidth));
    optics = vec4(material & 255, (material >> 8) & 255, (material >> 16) & 255, 0) / 100.0;
    detail = vec3(shape & 7, float((shape >> 3) & 31) / 31.0, float(((shape >> 8) & 255) - 128) / 6.0);
}
