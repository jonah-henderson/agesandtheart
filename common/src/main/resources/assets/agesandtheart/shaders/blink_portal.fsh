#version 330
// SPIR-V since 26.3: every stage-crossing declaration needs a location.
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:fog.glsl>
#include <ephemeris:noise.glsl>
// Sorted transparency compiles this source once more per OIT stage -- see `SandColumnRenderer`'s pipeline set.
#include <minecraft:oit.glsl>

layout(location = 0) in vec2 acrossAndUp;
layout(location = 1) in vec4 layer;
layout(location = 2) in float sphericalVertexDistance;
layout(location = 3) in float cylindricalVertexDistance;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

const float TAU = 6.28318530718;

// Phasmium's blue (`PhasmiumBlink.PHASMIUM_BLUE`), and the dark and the light it swirls between.
const vec3 DEEP = vec3(0.04, 0.09, 0.34);
const vec3 PHASMIUM = vec3(0.353, 0.549, 1.0);
const vec3 BRIGHT = vec3(0.82, 0.93, 1.0);

// The portal is drawn in pixels of a block's own size, sixteen to the block: this many across it and up it.
const vec2 PIXELS = vec2(26.0, 40.0);

// `GameTime` is a day fraction and wraps at dawn, so each of these is a whole number of turns, or of the noise's own
// periods, a day, and nothing jumps when it does.
const float TURNS_A_DAY = 2400.0;
const float DRAWN_IN_A_DAY = 130.0;
const float RAGGED_A_DAY = 110.0;

// How many arms the swirl has, whole so it meets itself, and how tightly they wind toward the middle.
const float ARMS = 3.0;
const float WINDS = 1.1;

// The noise's cells round the portal, whole for the same reason, and before it repeats inward.
const vec2 STREAKS = vec2(7.0, 16.0);

// How far in the rough edge bites.
const float ROUGHNESS = 0.24;

// How much of the world shows through the ghost between its arms, and how little through its arms and rim.
const float GHOST_LEAST = 0.22;
const float GHOST_MOST = 0.8;
const float OPEN_SOLIDITY = 0.96;

// What of the ghost lies behind something is one flat colour, so a wall between is never in doubt.
const vec3 BEHIND = vec3(0.24, 0.42, 0.92);
const float BEHIND_SOLIDITY = 0.95;

// A mote and a glow are drawn in pixels too, this many across.
const float MOTE_PIXELS = 5.0;
const float GLOW_PIXELS = 11.0;
const float GLOW_SOLIDITY = 0.85;

// How near the middle of a disc this is, nought at its edge and one at its middle, in so many pixels across.
float inDisc(float pixels) {
    vec2 at = (floor((acrossAndUp * 0.5 + 0.5) * pixels) + 0.5) / pixels * 2.0 - 1.0;
    return clamp(1.0 - length(at), 0.0, 1.0);
}

void main() {
    float open = layer.g;
    vec3 tone;
    float alpha;
    if (layer.r > 0.75) {
        float near = inDisc(MOTE_PIXELS);
        tone = mix(PHASMIUM, BRIGHT, smoothstep(0.2, 0.8, near));
        alpha = smoothstep(0.0, 0.6, near);
    } else if (layer.r > 0.25) {
        float near = inDisc(GLOW_PIXELS);
        tone = mix(PHASMIUM, BRIGHT, near * near);
        alpha = smoothstep(0.0, 0.9, near) * GLOW_SOLIDITY;
    } else {
        vec2 at = (floor(acrossAndUp * PIXELS * 0.5) + 0.5) / (PIXELS * 0.5);
        float around = atan(at.y, at.x) / TAU;
        float bite = ephemerisFbm(vec2(around * 9.0, GameTime * RAGGED_A_DAY * 16.0), vec2(9.0, 16.0), 2);
        float outward = length(at) / (1.0 - ROUGHNESS * bite);
        if (outward > 1.0) discard;

        // Winding faster the nearer the middle, as a drain's does.
        float wound = around + WINDS * log(outward + 0.12) * 0.5;
        float arms = 0.5 + 0.5 * cos(TAU * (wound * ARMS + GameTime * TURNS_A_DAY));
        float streaks = ephemerisFbm(
            vec2(wound * STREAKS.x, outward * 4.0 + GameTime * DRAWN_IN_A_DAY * STREAKS.y), STREAKS, 3);
        float swirl = smoothstep(0.30, 0.85, arms * 0.5 + streaks * 0.62);
        float rim = smoothstep(0.74, 0.95, outward);
        // The middle falls away into the dark.
        float depth = smoothstep(0.0, 0.5, outward);

        tone = mix(DEEP, PHASMIUM, swirl * mix(0.45, 1.0, depth));
        tone = mix(tone, PHASMIUM, rim);
        tone = mix(tone, BRIGHT, clamp(swirl * swirl * 0.45 * depth + rim * 0.75, 0.0, 1.0));
        float ghost = mix(GHOST_LEAST, GHOST_MOST, max(swirl * depth, rim));
        alpha = mix(ghost, OPEN_SOLIDITY, open);
        if (layer.b > 0.5) alpha = BEHIND_SOLIDITY;
    }
    if (layer.b > 0.5) tone = BEHIND;
    alpha *= layer.a;
    // Only the portal open in the world is lost in its fog. The ghost is a sign to one player and always shows.
    float fogged = total_fog_value(
        sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    alpha *= 1.0 - fogged * open;
    if (alpha < 0.02) discard;

#ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, alpha);
#else
    vec4 colour = vec4(tone, alpha) * ColorModulator;
#ifdef OIT_ACCUMULATE
    colour = sampleColorForAccumulation(colour);
#endif
    fragColor = colour;
#endif
}
