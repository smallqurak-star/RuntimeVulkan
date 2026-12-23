#version 450

layout(location = 0) in vec3 inColor;
layout(location = 1) in vec3 inNormal;
layout(location = 0) out vec4 outColor;

void main() {
    const vec3 lightDirection = normalize(vec3(-0.45, 0.8, 0.55));
    const float ambient = 0.25;
    const float diffuse = max(dot(normalize(inNormal), lightDirection), 0.0);
    outColor = vec4(inColor * (ambient + 0.75 * diffuse), 1.0);
}
