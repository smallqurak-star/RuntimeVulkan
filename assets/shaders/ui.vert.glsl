#version 450
layout(location = 0) in vec2 inPosition;
layout(location = 1) in vec4 inColor;
layout(push_constant) uniform ScreenSize { vec2 resolution; } screen;
layout(location = 0) out vec4 vertexColor;
void main() {
    vec2 ndc = inPosition / screen.resolution * 2.0 - 1.0;
    gl_Position = vec4(ndc.x, -ndc.y, 0.0, 1.0);
    vertexColor = inColor;
}
