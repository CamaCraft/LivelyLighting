#version 330 core
// Bloom: particles that lie in a buffer on the graphics card, drawn once more. Those that can't shine are moved out of the picture.
layout(location = 0) in vec3 a_Place;
layout(location = 1) in vec2 a_Uv;
layout(location = 2) in vec4 a_Color;
layout(location = 3) in ivec2 a_Light;

uniform mat4 u_View;
uniform mat4 u_Projection;

out vec3 v_Place;
out vec2 v_Uv;
out vec4 v_Color;
flat out int v_Full;

// As the client tells it (OwnLight): the game's highest block light, or a channel of a colored light at its highest.
bool isFull(int light) {
    if (light < 0) return (light & 0xFF) == 0xFF || (light >> 8 & 0xFF) == 0xFF || (light >> 20 & 0xFF) == 0xFF;
    int block = light & 0xFFFF;
    return block == 240 || block == 242;
}

// Bright enough for a glow that is seen, on a flame.
bool isStrong(int light) {
    if (light < 0) return max(light & 0xFF, max(light >> 8 & 0xFF, light >> 20 & 0xFF)) >= 85;
    return (light & 0xFFFF) >= 80;
}

void main() {
    v_Place = (u_View * vec4(a_Place, 1.0)).xyz;
    v_Uv = a_Uv;
    v_Color = a_Color;
    int light = (a_Light.x & 0xFFFF) | a_Light.y << 16;
    v_Full = isFull(light) ? 1 : 0;
    gl_Position = isStrong(light) ? u_Projection * vec4(v_Place, 1.0) : vec4(2.0, 2.0, 2.0, 1.0);
}
