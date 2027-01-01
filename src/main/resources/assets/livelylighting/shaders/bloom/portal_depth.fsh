#version 330 core
// Bloom: where the land behind a portal was drawn. Drawn onto the pixels that show it, as soon as it is drawn: its depth, the
// number of its portal, and the depth of its solid world from before its glass and water were drawn (0 when there is none).
out vec4 fragColor;

uniform sampler2D u_Depth;
uniform sampler2D u_SolidDepth;
uniform int u_Solid;
uniform float u_Number;

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    fragColor = vec4(texelFetch(u_Depth, px, 0).r, u_Number, u_Solid > 0 ? texelFetch(u_SolidDepth, px, 0).r : 0.0, 1.0);
}
