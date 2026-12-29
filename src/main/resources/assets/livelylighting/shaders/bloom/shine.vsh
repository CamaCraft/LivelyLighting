#version 330 core
// Bloom: what shines by itself, drawn once more. Its corners are in the space of the view.
layout(location = 0) in vec3 a_Place;
layout(location = 1) in vec2 a_Uv;
layout(location = 2) in vec4 a_Color;

uniform mat4 u_Projection;

out vec3 v_Place;
out vec2 v_Uv;
out vec4 v_Color;
flat out int v_Full;

void main() {
    gl_Position = u_Projection * vec4(a_Place, 1.0);
    v_Place = a_Place;
    v_Uv = a_Uv;
    v_Color = a_Color;
    v_Full = 1;
}
