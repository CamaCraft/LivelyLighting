#version 330 core
// Bloom: the color a pixel of a shining thing shines with, and an alpha of 1 where a resource pack said that it does.
in vec3 v_Place;
in vec2 v_Uv;
in vec4 v_Color;
// whether it is drawn with full light
flat in int v_Full;
out vec4 fragColor;

const int ALL = 0, COLOR = 1, BRIGHT = 2, BRIGHT_TEXTURE = 3, TOLD = 4;

uniform sampler2D u_Texture;
uniform sampler2D u_Told;
uniform sampler2D u_Depth;
// what is known of particles by their place in the atlas: 1 for a flame, which shines however old it is, a half for one that is
// bright and yet no light
uniform sampler2D u_Known;
uniform bool u_Particles;
uniform int u_Way;
// drawn onto the picture by adding its color, whatever the alpha
uniform bool u_Added;
uniform float u_Strength;
// the brightness from which a pixel shines, and that at which it does in full
uniform vec2 u_Between;
uniform vec2 u_Fog;

// By how strong a color is, or how near it is to white.
float shining(vec3 color) {
    float most = max(color.r, max(color.g, color.b)), least = min(color.r, min(color.g, color.b));
    float luminance = dot(color, vec3(0.299, 0.587, 0.114)), white = luminance * luminance;
    return (luminance + most) * 0.5 * max(most - least, white * white);
}

void main() {
    float known = u_Particles ? texelFetch(u_Known, ivec2(v_Uv * vec2(textureSize(u_Known, 0))), 0).r : 0.0;
    if (known < 0.75 && (known > 0.25 || v_Full == 0)) discard;
    vec4 texel = u_Way == COLOR ? vec4(1.0) : texture(u_Texture, v_Uv);
    vec4 color = texel * v_Color;
    float seen = u_Added ? 1.0 : min(color.a * u_Strength, 1.0);
    if (seen < 0.03) discard;

    // it was drawn before, so where nothing hides it the picture has its own depth, but for the last bits
    float away = length(v_Place), left = 1.0 - gl_FragCoord.z;
    if (gl_FragCoord.z > texelFetch(u_Depth, ivec2(gl_FragCoord.xy), 0).r + (0.03 + away * 0.002) * left * left / 0.05) discard;

    float shines = 1.0;
    if (u_Way == BRIGHT) shines = smoothstep(u_Between.x, u_Between.y, shining(color.rgb));
    else if (u_Way == BRIGHT_TEXTURE) shines = smoothstep(u_Between.x, u_Between.y, shining(texel.rgb));
    else if (u_Way == TOLD) shines = texture(u_Told, v_Uv).r;
    // as the game's own fog hides it
    float clear = 1.0 - smoothstep(u_Fog.x, max(u_Fog.y, u_Fog.x + 0.01), away);
    fragColor = vec4(color.rgb * (shines * seen * clear), u_Way == TOLD && shines > 0.02 ? 1.0 : 0.0);
}
