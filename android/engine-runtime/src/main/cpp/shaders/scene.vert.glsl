#version 450

layout(location = 0) in vec3 inPosition;
layout(location = 1) in vec3 inColor;
layout(location = 2) in vec3 inNormal;

layout(push_constant) uniform DrawConstants {
    mat4 mvp;
    mat3 normalMatrix;
} drawConstants;

layout(location = 0) out vec3 outColor;
layout(location = 1) out vec3 outNormal;

void main() {
    gl_Position = drawConstants.mvp * vec4(inPosition, 1.0);
    outColor = inColor;
    outNormal = drawConstants.normalMatrix * inNormal;
}
