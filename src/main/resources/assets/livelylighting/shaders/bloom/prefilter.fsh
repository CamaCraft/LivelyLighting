#version 330 core
// Bloom, the first pass: what of the finished picture glows, at half its size.
// A pixel glows when what it shows gives light: its place in the world comes from the depth, and a volume of cells round the
// camera says what light each block gives (rgb the light's color, black when nobody knows it; a, in sixteenths, its level in
// eight steps, 15 for a lamp all through or 14 where the game doesn't shade its faces). How much it glows is the block's level
// times how bright the pixel itself is, where the block shines: a torch's flame does and its stick does not (u_Lamps). A lamp all
// through (glowstone, a sea lantern) glows all over and from its darker pixels too: colored light deepens a lamp's own texture,
// and the whole block is the light there. The game draws a block's faces darker by where they point, half as bright below as
// above; a lamp's light goes the same way to every side, so that is taken out of the glow (u_Shade).
// What shines without giving light (a mob's eyes, a particle, a laser) is drawn into a mask of its own before (u_Shine).
// Under blacklight a pixel glows too when it is a saturated color shown brightly: that is what ultraviolet lit up.
in vec2 v_Uv;
out vec4 fragColor;

uniform sampler2D u_Color;
uniform sampler2D u_Depth;
// the depth of the solid world, before glass, water and the like were drawn over it; the same as u_Depth where there is no copy
uniform sampler2D u_SolidDepth;
// -Dlivelylighting.bloomDebug=1
uniform int u_Debug;
uniform ivec2 u_Size;
// clip space to the place relative to the camera along the world's axes
uniform mat4 u_InvViewProj;

uniform int u_Volume;
uniform sampler3D u_Emitters;
uniform vec3 u_VolumeSize;
// the camera's place modulo the volume's size (the volume wraps), and the corner of what it holds relative to the camera
uniform vec3 u_CamInVolume;
uniform vec3 u_WindowMin;
// Light sources that don't shine all over (LampMasks). The cell of one has an alpha of 9 sixteenths and the number of its entry
// in the place of the color. An entry is two texels of u_Lamps, 64 entries to a line: its light's color and strength, then the
// number of its mask in two bytes, what kind it is, and 1 when the game shades what shines of it by where it points, 2 more when
// it draws it with full light, 4 more when it glows in the light's color where the game draws it dark. A mask is a square of 64
// texels in u_Masks, 16 to a line: how much each place of the block shines, in 254 steps.
uniform sampler2D u_Lamps;
uniform sampler2D u_Masks;
// 1 when there is one that glows in the dark, and from where to where the game's fog hides the world
uniform int u_AnyDark;
uniform vec2 u_Fog;
// 1 when nothing comes from the particles (u_Shine): a torch's flame is told by its brightness then
uniform int u_Flames;
// The share of its brightness the game leaves a block's face that points down, up, north or south, and west or east.
uniform vec4 u_Shade;
// How bright the game shows a block in light of each of a lamp's eight strengths.
uniform vec4 u_Shown[2];
// Lamps on ships and contraptions, and behind portals: boxes of such cells, each in its carrier's own block grid. A box begins 64 texels further on
// for every slot (the size's w, 64 more for a contraption, whose faces are shaded by where they point in the world); the matrix
// takes a place relative to the camera into its cells, the ball lies round it.
uniform int u_Moving;
uniform sampler3D u_MovingEmitters;
uniform mat4 u_MovingFromRel[12];
uniform vec4 u_MovingBall[12];
uniform vec4 u_MovingSize[12];
// What a portal shows is drawn where it is seen and lies in another place. Where the picture shows such land, u_PortalDepth
// has the depth it was drawn at in its red, the number of its portal in its green and the depth of its solid world in its blue
// (0 when that isn't known); the picture's own depth is the portal's there. A carrier with that number (u_MovingPortal's x)
// is the land behind that portal: its lamps are looked up there and nowhere else. u_Portals is 1 when there is any.
uniform int u_Portals;
uniform sampler2D u_PortalDepth;
uniform vec4 u_MovingPortal[12];
// Items and single blocks that give light: a ball round each, its cell, and what takes a place onto its model.
uniform int u_Items;
uniform vec4 u_ItemBall[16];
uniform vec4 u_ItemCell[16];
uniform mat4 u_ItemFromRel[16];
// Screens: the boxes their pictures are drawn in, relative to the camera, with how strongly each glows. A pixel there that is no
// light source glows faintly by its own brightness.
uniform int u_Screens;
uniform vec4 u_ScreenMin[8];
uniform vec4 u_ScreenMax[8];
uniform float u_Threshold;
uniform float u_Gain;
// What shines by itself, in the color it shines with; the alpha is 1 where a resource pack said so. A gain of 0: there is none.
uniform sampler2D u_Shine;
uniform float u_ShineGain;

uniform float u_UvStrength;
uniform float u_UvGain;
uniform int u_UvField;
uniform sampler3D u_UvFieldTex;
uniform vec3 u_UvFieldOrigin;
uniform float u_UvFieldSize;
uniform int u_UvLights;
uniform vec4 u_UvPos[4];
uniform vec4 u_UvDir[4];

// The glow of the frame before: this pass's own output then, read where the pixel's place in the world was on the screen
// (u_PrevViewProj over the place relative to that frame's camera, u_CamDelta further on). u_Keep is the share of it that stays,
// 0 for none.
uniform sampler2D u_History;
uniform mat4 u_PrevViewProj;
uniform vec3 u_CamDelta;
uniform float u_Keep;

// The place a pixel shows at a depth, relative to the camera.
vec3 placeAt(vec2 ndc, float depth) {
    vec4 h = u_InvViewProj * vec4(ndc, depth * 2.0 - 1.0, 1.0);
    return h.xyz / h.w;
}

// A light source at a place: its light's color, how much of that light the place gives (0 for none), from how bright on a pixel
// glows there, and whether the whole of it is light. Which share of its brightness the game shows it with, whether it shades the
// face seen there too, and which way that points in the source's own grid where it is known. At last what it shows at least,
// however dark the game draws it.
struct Source {
    vec3 color;
    float strength;
    float from;
    bool through;
    float shown;
    bool shaded;
    vec3 facing;
    vec3 least;
};

const vec3 UNKNOWN = vec3(0.0);
const vec3 NOTHING = vec3(0.0);
const Source NO_SOURCE = Source(vec3(0.0), 0.0, 1.0, false, 1.0, false, UNKNOWN, NOTHING);
// The brightness every face of a lamp glows with: about what the game's shading leaves them on average.
const float EVEN = 0.8;

float maskAt(int square, ivec2 texel) {
    return texelFetch(u_Masks, ivec2(square % 16, square / 16) * 64 + texel, 0).r * (255.0 / 254.0);
}

// The side of its cell a place on a full block lies on.
vec3 sideAt(vec3 at) {
    vec3 off = at - 0.5, far = abs(off);
    if (far.y >= far.x && far.y >= far.z) return vec3(0.0, sign(off.y), 0.0);
    return far.z >= far.x ? vec3(0.0, 0.0, sign(off.z)) : vec3(sign(off.x), 0.0, 0.0);
}

// A light source out of its cell, seen at a place in that cell (0 to 1 each way); under is that place a little way into the
// surface seen there. An item is alone in its cell, and a block is not: a mob may stand beside a torch. An item is lit by where it
// is turned, as a mob is. In the hand a lamp all through is large, so there only its bright parts glow and it keeps its texture.
Source lampAt(vec4 cell, vec3 at, vec3 under, bool item) {
    ivec4 nibbles = ivec4(cell * 15.0 + 0.5);
    bool beside = item && any(greaterThan(abs(at - 0.5), vec3(0.53)));
    if (nibbles.a != 9) {
        if (nibbles.a <= 7) return Source(cell.rgb, float(nibbles.a) / 7.0, u_Threshold, false, 1.0, false, UNKNOWN, NOTHING);
        // what lies round the item is no part of it
        if (beside) return NO_SOURCE;
        return Source(cell.rgb, 1.0, item ? u_Threshold : u_Threshold * 0.25, true, 1.0, nibbles.a == 15 && !item, sideAt(at), NOTHING);
    }
    int number = nibbles.r * 256 + nibbles.g * 16 + nibbles.b;
    ivec2 texel = ivec2(number % 64 * 2, number / 64);
    vec4 light = texelFetch(u_Lamps, texel, 0);
    ivec4 what = ivec4(texelFetch(u_Lamps, texel + ivec2(1, 0), 0) * 255.0 + 0.5);
    int square = what.r + what.g * 256;
    bool shaded = what.a % 2 == 1 && !item;
    // it isn't known what the pixel shows: what is bright enough for a flame
    if (what.b == 3) return Source(light.rgb, light.a, max(u_Threshold, 0.5), false, 1.0, false, UNKNOWN, NOTHING);
    if (what.b == 0) {
        if (beside) return NO_SOURCE;
        // the faces in the order of the game's directions: down, up, north, south, west, east
        vec3 side = sideAt(at);
        int face = side.y != 0.0 ? 0 : side.z != 0.0 ? 2 : 4;
        vec2 on = face == 0 ? at.xz : face == 2 ? at.xy : at.zy;
        if (side.x + side.y + side.z > 0.0) face++;
        ivec2 corner = ivec2(face % 4 % 2, face % 4 / 2) * 32;
        float shines = maskAt(square + face / 4, corner + clamp(ivec2(on * 32.0), ivec2(0), ivec2(31)));
        return Source(light.rgb, light.a * shines, u_Threshold * 0.25, true, 1.0, shaded, side, what.a >= 4 ? light.rgb : NOTHING);
    }
    ivec3 part = ivec3(floor(under * 16.0)), inside = clamp(part, ivec3(0), ivec3(15));
    if (item && any(greaterThan(abs(part - inside), ivec3(1)))) return NO_SOURCE;
    float shines = maskAt(square, ivec2(inside.y % 4, inside.y / 4) * 16 + inside.xz);
    if (shines > 1.001) {
        // the model has nothing there
        if (item || u_Flames == 0) return NO_SOURCE;
        return Source(light.rgb, light.a, u_Threshold, false, 1.0, false, UNKNOWN, NOTHING);
    }
    // where a resource pack says it shines it may be dark
    bool told = what.b == 1;
    int level = int(light.a * 7.0 + 0.5);
    float shown = item || what.a >= 2 ? 1.0 : u_Shown[level / 4][level % 4];
    return Source(light.rgb, light.a * shines, told ? u_Threshold * 0.25 : u_Threshold, told, shown, shaded, UNKNOWN, what.a >= 4 ? light.rgb : NOTHING);
}

// The cell whose block a place shows. A full block's face lies on the side between two cells, and there it is the one behind that
// side; slack is how near to it counts.
vec3 cellAt(vec3 at, vec3 forward, float slack) {
    vec3 side = round(at), off = abs(at - side);
    vec3 axis = off.x <= off.y && off.x <= off.z ? vec3(1.0, 0.0, 0.0) : off.y <= off.z ? vec3(0.0, 1.0, 0.0) : vec3(0.0, 0.0, 1.0);
    return dot(off, axis) < slack ? mix(floor(at), side - step(forward, vec3(0.0)), axis) : floor(at);
}

// The block of a carrier's box in a cell of it, nothing outside the box.
vec4 carriedIn(int i, vec3 cell) {
    if (any(lessThan(cell, vec3(0.0))) || any(greaterThanEqual(cell, u_MovingSize[i].xyz))) return vec4(0.0);
    return texelFetch(u_MovingEmitters, ivec3(cell) + ivec3(0, 0, 64 * (int(u_MovingSize[i].w) % 64)), 0);
}

// The light source a place shows on a carrier, false when it shows none there. Facing and turn as below.
bool carried(int i, vec3 rel, vec3 forward, vec3 under, out Source lamp, inout mat3 turn) {
    vec3 off = rel - u_MovingBall[i].xyz;
    if (dot(off, off) >= u_MovingBall[i].w * u_MovingBall[i].w) return false;
    float dist = length(rel);
    vec3 at = (u_MovingFromRel[i] * vec4(rel, 1.0)).xyz, cell;
    vec4 block;
    if (u_MovingPortal[i].x > 0.0) {
        // the land behind a portal lies as still as the world does: the same cells as there
        vec3 along = mat3(u_MovingFromRel[i]) * forward;
        cell = cellAt(at, along, 0.002 + dist * dist * 4.0e-6);
        block = carriedIn(i, cell);
        if (block.a <= 0.0) {
            cell = cellAt(at, along, 0.01);
            block = carriedIn(i, cell);
        }
    } else {
        // on what moves the place is less exact: a little way into what the pixel shows
        cell = floor((u_MovingFromRel[i] * vec4(rel + forward * (0.03 + dist * dist * 4.0e-6), 1.0)).xyz);
        block = carriedIn(i, cell);
    }
    if (block.a <= 0.0) return false;
    lamp = lampAt(block, at - cell, (u_MovingFromRel[i] * vec4(under, 1.0)).xyz - cell, false);
    if (int(u_MovingSize[i].w) < 64) turn = mat3(u_MovingFromRel[i]);
    else if (lamp.shaded && lamp.facing != UNKNOWN) lamp.facing = normalize(lamp.facing * mat3(u_MovingFromRel[i]));
    return true;
}

// The light source a place shows. Where a face of it is shaded, facing is turned to the axes it is shaded along; while it is
// unknown, turn takes a direction in the world to those axes.
Source sourceAt(vec3 rel, out mat3 turn) {
    turn = mat3(1.0);
    float dist = length(rel);
    vec3 forward = rel / max(dist, 1.0e-4);
    vec3 under = rel + forward * (0.008 + dist * 0.0002);

    // no more than the depth is off by: a carpet on a lamp is no part of it, and what hangs flat on a wall is
    float slack = 0.002 + dist * dist * 4.0e-6;
    vec3 at = rel + u_CamInVolume, cell = cellAt(at, forward, slack), w = cell + 0.5 - u_CamInVolume - u_WindowMin;
    if (u_Volume > 0 && all(greaterThanEqual(w, vec3(0.0))) && all(lessThan(w, u_VolumeSize))) {
        vec4 block = texelFetch(u_Emitters, ivec3(mod(cell, u_VolumeSize)), 0);
        if (block.a <= 0.0) {
            // a lamp's model may reach a little out of its block
            vec3 behind = cellAt(at, forward, 0.01);
            if (behind != cell) {
                cell = behind;
                block = texelFetch(u_Emitters, ivec3(mod(cell, u_VolumeSize)), 0);
            }
        }
        if (block.a > 0.0) return lampAt(block, at - cell, under + u_CamInVolume - cell, false);
    }
    Source lamp;
    for (int i = 0; i < u_Moving; i++) {
        if (u_MovingPortal[i].x <= 0.0 && carried(i, rel, forward, under, lamp, turn)) return lamp;
    }
    for (int i = 0; i < u_Items; i++) {
        vec3 off = rel - u_ItemBall[i].xyz;
        if (dot(off, off) >= u_ItemBall[i].w * u_ItemBall[i].w) continue;
        Source item = lampAt(u_ItemCell[i], (u_ItemFromRel[i] * vec4(rel, 1.0)).xyz, (u_ItemFromRel[i] * vec4(rel + forward * 0.002, 1.0)).xyz, true);
        if (item.strength > 0.0) return item;
    }
    return NO_SOURCE;
}

// The light source a place shows in the land behind a portal, of that portal's number.
Source sourceBehind(float portal, vec3 rel, out mat3 turn) {
    turn = mat3(1.0);
    float dist = length(rel);
    vec3 forward = rel / max(dist, 1.0e-4);
    Source lamp;
    for (int i = 0; i < u_Moving; i++) {
        if (u_MovingPortal[i].x == portal && carried(i, rel, forward, rel + forward * (0.008 + dist * 0.0002), lamp, turn)) return lamp;
    }
    return NO_SOURCE;
}

// The depth of a pixel: of all the picture shows (0), of its solid world (1), of the land behind a portal (2), or of that
// land's solid world (3).
float depthAt(ivec2 px, int of) {
    px = clamp(px, ivec2(0), u_Size - 1);
    if (of >= 2) return of == 2 ? texelFetch(u_PortalDepth, px, 0).r : texelFetch(u_PortalDepth, px, 0).b;
    return of == 1 ? texelFetch(u_SolidDepth, px, 0).r : texelFetch(u_Depth, px, 0).r;
}

// Which way the surface a pixel shows faces, from the places the pixels beside it show: of two across from each other the nearer
// one, for the other may show something else.
vec3 facingAt(ivec2 px, int of, vec3 rel) {
    vec3 edges[2];
    for (int i = 0; i < 2; i++) {
        ivec2 next = ivec2(1 - i, i);
        vec2 ndc = (vec2(px) + 0.5) / vec2(u_Size) * 2.0 - 1.0, further = vec2(next) / vec2(u_Size) * 2.0;
        vec3 on = placeAt(ndc + further, depthAt(px + next, of)) - rel, back = rel - placeAt(ndc - further, depthAt(px - next, of));
        edges[i] = dot(on, on) < dot(back, back) ? on : back;
    }
    vec3 facing = cross(edges[0], edges[1]);
    float size = length(facing);
    if (size < 1.0e-12) return -normalize(rel);
    return facing * ((dot(facing, rel) > 0.0 ? -1.0 : 1.0) / size);
}

// How much brighter a lamp's face glows than the game has shaded it.
float liftOf(vec3 facing) {
    vec3 part = facing * facing;
    float left = part.x * u_Shade.w + part.y * (facing.y < 0.0 ? u_Shade.x : u_Shade.y) + part.z * u_Shade.z;
    return EVEN / max(left, 0.2);
}

// How strongly the screen whose picture lies at a place glows, 0 where there is none.
float screenAt(vec3 rel) {
    vec3 margin = vec3(0.03 + length(rel) * 0.001);
    for (int i = 0; i < u_Screens; i++) {
        if (all(greaterThanEqual(rel, u_ScreenMin[i].xyz - margin)) && all(lessThanEqual(rel, u_ScreenMax[i].xyz + margin))) return u_ScreenMin[i].w;
    }
    return 0.0;
}

// How bright a pixel is: half by its luminance, half by its strongest channel, so a deep red or blue lamp still glows and a
// lamp's brown frame does not.
float brightness(vec3 col, float mx) {
    return mix(dot(col, vec3(0.299, 0.587, 0.114)), mx, 0.5);
}

vec3 glowAt(ivec2 px) {
    px = clamp(px, ivec2(0), u_Size - 1);
    vec3 col = texelFetch(u_Color, px, 0).rgb;
    float mx = max(col.r, max(col.g, col.b));
    vec3 own = vec3(0.0);
    if (u_ShineGain > 0.0) {
        // no more of it than the picture shows, unless a resource pack says that it shines: it may be drawn dark then
        vec4 shine = texelFetch(u_Shine, px, 0);
        own = (shine.a > 0.5 ? shine.rgb : min(shine.rgb, col)) * u_ShineGain;
    }
    float depth = texelFetch(u_Depth, px, 0).r;
    bool dark = mx < 0.08;
    if (depth >= 1.0 || dark && u_AnyDark == 0 && u_Debug == 0) return own;
    vec2 ndc = (vec2(px) + 0.5) / vec2(u_Size) * 2.0 - 1.0;
    vec3 rel = placeAt(ndc, depth);
    vec3 glow = vec3(0.0);

    // glass, water, ice, a particle: nothing there gives light, so what it is seen in front of may
    float solid = texelFetch(u_SolidDepth, px, 0).r;
    bool covered = solid > depth && solid < 1.0;
    mat3 turn;
    Source source = sourceAt(rel, turn);
    bool behind = source.strength <= 0.0 && covered;
    vec3 shown = behind ? placeAt(ndc, solid) : rel;
    if (behind) source = sourceAt(shown, turn);
    // a portal: what it shows lies where the land behind it was drawn
    int layer = behind ? 1 : 0;
    bool through = false;
    if (source.strength <= 0.0 && u_Portals > 0) {
        vec3 portal = texelFetch(u_PortalDepth, px, 0).rgb;
        if (portal.g > 0.0 && portal.r < 1.0) {
            vec3 there = placeAt(ndc, portal.r);
            mat3 turned;
            Source lamp = sourceBehind(portal.g, there, turned);
            // glass or water on the far side
            bool glass = lamp.strength <= 0.0 && portal.b > portal.r && portal.b < 1.0;
            if (glass) {
                there = placeAt(ndc, portal.b);
                lamp = sourceBehind(portal.g, there, turned);
            }
            if (lamp.strength > 0.0) {
                source = lamp;
                shown = there;
                turn = turned;
                through = true;
                layer = glass ? 3 : 2;
                // or of this side, before the portal
                behind = glass || covered;
            }
        }
    }
    // for finding a fault: red where the pixel's own place is a light source, green where it is taken for glass before one,
    // both where it is one behind a portal, blue wherever the solid world lies behind what the pixel shows
    if (u_Debug > 0) return vec3(source.strength > 0.0 && (!behind || through) ? 0.6 : 0.0, source.strength > 0.0 && (behind || through) ? 0.6 : 0.0, covered ? 0.6 : 0.0);
    if (dark && source.least == NOTHING) return own;
    if (source.strength > 0.0) {
        float lift = 1.0 / source.shown;
        if (source.shaded) lift *= liftOf(source.facing != UNKNOWN ? source.facing : normalize(turn * facingAt(px, layer, shown)));
        vec3 seen = min(col * lift, vec3(1.0));
        if (source.least != NOTHING) seen = max(seen, source.least * (1.0 - smoothstep(u_Fog.x, max(u_Fog.y, u_Fog.x + 0.01), length(shown))));
        mx = max(seen.r, max(seen.g, seen.b));
        // A lamp shines more than the picture can show, so its glow is taken at more than the pixel's own color (u_Gain); the
        // last pass folds that back into the picture. Seen through something, the pixel has that thing's tint already and is
        // darker for it, so there its strongest channel counts, from half as bright: deep red glass passes a red light. A lamp
        // all through counts in full sooner there: behind water it is never bright.
        float from = source.from;
        float bright = smoothstep(from, from + 0.4, brightness(seen, mx));
        if (behind) bright = smoothstep(from * 0.5, from * 0.5 + (source.through ? 0.25 : 0.4), mx);
        float most = max(source.color.r, max(source.color.g, source.color.b));
        vec3 tint = most > 0.0 ? source.color / most : seen / mx;
        glow = (behind ? seen : mix(seen, tint * mx, 0.3)) * (bright * source.strength * u_Gain);
    } else if (u_Screens > 0) {
        // a screen's picture glows all over, evenly by its own color and brightness (from half the threshold, so its mid-tones
        // count too), at the screen's own faint strength
        float strength = screenAt(rel);
        if (strength <= 0.0 && covered) strength = screenAt(placeAt(ndc, solid));
        float from = u_Threshold * 0.5;
        glow = col * (smoothstep(from, from + 0.5, brightness(col, mx)) * strength * u_Gain);
    }

    if (u_UvStrength > 0.0) {
        float uv = 0.0;
        mx = max(col.r, max(col.g, col.b));
        if (u_UvField > 0) {
            // the open cell in front of what the pixel shows
            vec3 tc = (rel - normalize(rel) * 0.5 - u_UvFieldOrigin) / u_UvFieldSize;
            if (all(greaterThan(tc, vec3(0.0))) && all(lessThan(tc, vec3(1.0)))) {
                vec2 f = textureLod(u_UvFieldTex, tc, 0.0).rg;
                if (f.g > 0.02) uv = f.r / f.g;
            }
        }
        for (int i = 0; i < u_UvLights; i++) {
            vec3 to = rel - u_UvPos[i].xyz;
            float d = length(to);
            float a = clamp(1.0 - d / max(u_UvPos[i].w, 1.0), 0.0, 1.0);
            float cone = u_UvDir[i].w;
            if (cone < 1.0) a *= smoothstep(cone, mix(cone, 1.0, 0.25), dot(to / max(d, 1.0e-4), u_UvDir[i].xyz));
            uv = max(uv, a);
        }
        if (uv > 0.0) {
            float mn = min(col.r, min(col.g, col.b));
            float vivid = smoothstep(0.5, 0.85, (mx - mn) / mx) * smoothstep(0.45, 0.85, mx);
            // the picture shows the blacklight's falloff already: here it only says whether the pixel is under one
            glow += col * (vivid * min(uv * 4.0, 1.0) * u_UvStrength * u_UvGain);
        }
    }
    return max(glow, own);
}

void main() {
    // the four pixels this one covers, each judged by itself: a flame one pixel wide neither flickers nor is lost
    ivec2 base = ivec2(gl_FragCoord.xy) * 2;
    vec3 sum = glowAt(base) + glowAt(base + ivec2(1, 0)) + glowAt(base + ivec2(0, 1)) + glowAt(base + ivec2(1, 1));
    vec3 glow = sum * 0.25;
    if (u_Keep > 0.0) {
        float depth = texelFetch(u_Depth, clamp(base, ivec2(0), u_Size - 1), 0).r;
        vec2 ndc = (vec2(base) + 1.0) / vec2(u_Size) * 2.0 - 1.0;
        vec4 before = u_PrevViewProj * vec4(placeAt(ndc, depth) + u_CamDelta, 1.0);
        if (before.w > 1.0e-4) {
            vec2 at = before.xy / before.w * 0.5 + 0.5;
            if (all(greaterThan(at, vec2(0.0))) && all(lessThan(at, vec2(1.0)))) {
                glow = mix(glow, texture(u_History, at).rgb, u_Keep);
            }
        }
    }
    fragColor = vec4(glow, 1.0);
}
