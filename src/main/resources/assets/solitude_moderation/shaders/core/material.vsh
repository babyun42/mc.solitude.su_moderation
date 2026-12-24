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
layout(location = 3) in vec2 UV3;
layout(location = 0) out vec2 local;
layout(location = 1) flat out vec4 paint;
layout(location = 2) flat out vec4 box;
layout(location = 3) flat out float angle;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position.xy, 0.0, 1.0);
    local = UV0;
    paint = Color;
    box = vec4(abs(UV0) - 1.0, Position.z, UV3.x);
    angle = UV3.y;
}
