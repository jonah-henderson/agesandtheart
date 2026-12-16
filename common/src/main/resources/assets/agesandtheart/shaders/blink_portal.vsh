#version 330
// SPIR-V since 26.3: every stage-crossing declaration needs a location.
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:fog.glsl>

// A portal of phasmium boots, a mote sinking from one or the glow where it lands. Position arrives camera-relative, so what a vertex is part of
// rides in UV0 and Color -- see `BlinkPortals`.
layout(location = 0) in vec3 Position;
// Across and up whichever it is, each from minus one to one.
layout(location = 1) in vec2 UV0;
// r: nought for the portal, a half for a glow and one for a mote. g: how solid, nought for the ghost and one for the portal open. b: what of the ghost
// lies behind something. a: how strong.
layout(location = 2) in vec4 Color;

layout(location = 0) out vec2 acrossAndUp;
layout(location = 1) out vec4 layer;
layout(location = 2) out float sphericalVertexDistance;
layout(location = 3) out float cylindricalVertexDistance;

void main() {
    vec4 inView = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * inView;

    sphericalVertexDistance = fog_spherical_distance(inView.xyz);
    cylindricalVertexDistance = fog_cylindrical_distance(inView.xyz);

    acrossAndUp = UV0;
    layer = Color;
}
