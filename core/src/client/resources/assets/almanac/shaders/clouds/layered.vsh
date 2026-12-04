#version 330
#extension GL_ARB_separate_shader_objects : require

// Almanac's Layered clouds (client.clouds.LayeredSky): boxes in vanilla's Fancy style, one quad per
// face, four vertices each, read from a list of faces in a texel buffer (Layered Clouds'
// LayeredFaces, two 32-bit words a face; keep the bits in step with it). Lit flat per face as
// vanilla's Fancy clouds are, in vanilla's cloud colour, which follows the time of day and the
// weather; the lower faces of tall and stormy clouds sink into their shade. Drawn twice with the same
// shader (a depth pass, then the colour where the depth matches), so the position must come out bit
// for bit the same both times.

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

invariant gl_Position;

layout(std140) uniform AlmanacLayeredInfo {
    vec4 CloudOrigin;   // xyz the build's origin, camera-relative (the wind's drift included), y at the floor; w a step's height
    vec4 CloudCells;    // each grid's box width in blocks
    vec4 CloudBottoms;  // each grid's lowest step, in blocks over the floor
    vec4 CloudAlphas;   // each grid's opacity
    vec4 CloudColour;   // vanilla's cloud colour now
    vec4 CloudChange;   // x the change's progress 0..1, y where the reach's fade starts, z where it ends (blocks)
    vec4 CloudWhole;    // the whole build shows where the dither is under x and at or over y: (1, 0) all of it; a build
                        // fading in over another has (p, 0) and the one it replaces (1, p) (Layered Clouds' LayeredFade)
};

uniform usamplerBuffer AlmanacLayeredFaces;

layout(location = 0) out vec4 vertexColor;
// x how much of the reach's fade is left; y an appearing box shows where the dither is under this
// (2: not appearing); z a going box shows where it is at or over this (-1: not going).
layout(location = 1) out vec3 vertexShown;
layout(location = 2) out float vertexDistance;

const int UP = 1;
const int DOWN = 0;
const int WEST = 4;
const uint APPEARING = 1u;
const uint GOING = 2u;

// Each side's corners in the unit box, wound counter-clockwise seen from outside (down, up,
// north, south, west, east).
const vec3 CORNERS[24] = vec3[](
    vec3(0.0, 0.0, 0.0), vec3(1.0, 0.0, 0.0), vec3(1.0, 0.0, 1.0), vec3(0.0, 0.0, 1.0),
    vec3(0.0, 1.0, 0.0), vec3(0.0, 1.0, 1.0), vec3(1.0, 1.0, 1.0), vec3(1.0, 1.0, 0.0),
    vec3(0.0, 0.0, 0.0), vec3(0.0, 1.0, 0.0), vec3(1.0, 1.0, 0.0), vec3(1.0, 0.0, 0.0),
    vec3(0.0, 0.0, 1.0), vec3(1.0, 0.0, 1.0), vec3(1.0, 1.0, 1.0), vec3(0.0, 1.0, 1.0),
    vec3(0.0, 0.0, 0.0), vec3(0.0, 0.0, 1.0), vec3(0.0, 1.0, 1.0), vec3(0.0, 1.0, 0.0),
    vec3(1.0, 0.0, 0.0), vec3(1.0, 1.0, 0.0), vec3(1.0, 1.0, 1.0), vec3(1.0, 0.0, 1.0)
);

// Vanilla's Fancy shade by side: bottoms darkest, north and south a little darker than west and east.
const float SIDE_SHADE[6] = float[](0.7, 1.0, 0.8, 0.8, 0.9, 0.9);

// The shade on one face: vanilla's by side, and under a tall or stormy cloud the lower faces sink
// into its shade; a storm's tops stay light, its sides and base darken.
float faceShade(int side, float stepsOver, float storm) {
    float under = side == UP ? 0.2 : (side == DOWN ? 1.0 : 0.45);
    float mass = smoothstep(0.0, 22.0, stepsOver) * under * 0.36;
    float stormy = storm * (side == UP ? 0.06 : mix(0.18, 0.6, under));
    return SIDE_SHADE[side] * (1.0 - min(mass + stormy, 0.8));
}

void hide() {
    gl_Position = vec4(0.0, 0.0, -2.0, 1.0);
    vertexColor = vec4(0.0);
    vertexShown = vec3(0.0);
    vertexDistance = 0.0;
}

void main() {
    uvec2 face = texelFetch(AlmanacLayeredFaces, gl_VertexIndex / 4).xy;
    uint look = face.y;
    int step = int(look & 127u);
    int side = int((look >> 7u) & 7u);
    int shift = int((look >> 10u) & 7u);
    int run = int((look >> 13u) & 31u) + 1;
    int grid = int((look >> 18u) & 3u);
    uint change = (look >> 20u) & 3u;
    float stepsOver = float((look >> 22u) & 31u);
    float storm = float((look >> 27u) & 31u) / 31.0;
    float progress = CloudChange.x;
    // An appearing box before any of it shows, or a going one after it has gone, draws nothing; nor does a build
    // before any of it shows or after it has gone.
    if (change == APPEARING && progress <= 0.0 || change == GOING && progress >= 1.0 || CloudWhole.x <= 0.0 || CloudWhole.y >= 1.0) {
        hide();
        return;
    }

    // The box's place in its grid's cells, signed 14 bits each, and how deep the face is: rows for a
    // top or bottom, steps for a wall.
    int cellX = int(face.x << 18u) >> 18;
    int cellZ = int(face.x << 4u) >> 18;
    float depth = float((face.x >> 28u) + 1u);
    float cell = CloudCells[grid];
    float width = cell * float(1 << shift);
    vec3 size = vec3(width, CloudOrigin.w, width);
    if (side < WEST) {
        size.x *= float(run);
    } else {
        size.z *= float(run);
    }
    if (side <= UP) {
        size.z *= depth;
    } else {
        size.y *= depth;
    }
    vec3 boxCorner = vec3(float(cellX) * cell, CloudBottoms[grid] + float(step) * CloudOrigin.w, float(cellZ) * cell);
    vec3 position = CloudOrigin.xyz + boxCorner + CORNERS[side * 4 + gl_VertexIndex % 4] * size;
    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    float fade = smoothstep(CloudChange.y, CloudChange.z, length(position.xz));
    float alpha = mix(CloudAlphas[grid], 0.96, storm) * CloudColour.a;
    vertexColor = vec4(CloudColour.rgb * faceShade(side, stepsOver, storm), alpha);
    vertexShown = vec3(1.0 - fade, min(change == APPEARING ? progress : 2.0, CloudWhole.x), max(change == GOING ? progress : -1.0, CloudWhole.y));
    vertexDistance = fog_spherical_distance(position);
}
