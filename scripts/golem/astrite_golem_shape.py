#!/usr/bin/env python3
"""
The astrite golem's shape and movements, from its rigged Blockbench project.

    scripts/golem/astrite_golem_shape.py <path to astrite_golem_rigged.bbmodel> <path to its texture>

Writes `client/AstriteGolemShape.kt`, its bones, cubes and animations as vanilla's entity models are written, and copies
the texture to `textures/entity/astrite_golem.png`. Run it again whenever the project or its texture changes.

The face is painted lit, white laid over a dark lens and the frame around it. That light is taken off it here, and laid
back on in each colour a charge can be as `astrite_golem_face_<colour>.png`: the lens as it is painted, and the frame
fading out from it, for the game to show at full bright over the unlit face.

What the game asks of the project, by name:
- bones `golem`, `hips`, `pelvis`, `torso`, `head`, `left_arm`, `right_arm`, and any named `charge_...` for what
  its charge lights;
- animations `walk` and `run`, each one whole stride, the right foot landing first; `idle`; `rest`, from standing to
  switched off; `strike_held`, `strike_bare` and `fire`. Keyframes are linear or smooth (catmull-rom);
- a null object `weapon_grasp_point` in the arm that holds what it is given, where the hand closes.
"""
import json
import re
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
SHAPE = ROOT / "common/src/main/kotlin/co/voik/agesandtheart/client/AstriteGolemShape.kt"
TEXTURE = ROOT / "common/src/main/resources/assets/agesandtheart/textures/entity/astrite_golem.png"
COLOURS = ROOT / "common/src/main/kotlin/co/voik/agesandtheart/content/RimeColour.kt"
GRASP = "weapon_grasp_point"
ANIMATIONS = ["walk", "run", "idle", "rest", "strike_held", "strike_bare", "fire"]
ORIGIN = [0.0, 0.0, 0.0]

# The face unlit: its frame, and the lens this far inside it.
FRAME = (0x8E, 0x71, 0x90)
LENS = (0x2C, 0x0A, 0x30)
FRAME_WIDTH = 2
WHITE = 255

# How much light on the frame shows as fully as the lens does, and how soon it fades where there is less.
FRAME_FULLY_LIT = 0.29
FRAME_FADES = 0.7

# Where an entity model's own origin lies, above the ground.
FEET_BELOW = 24.0
SMOOTHING = {"linear": "LINEAR", "catmullrom": "CATMULLROM"}


def number(value):
    value = round(float(value), 4)
    return f"{value + 0.0:g}f" if value else "0f"


def local(name):
    """[name] as the Kotlin value that holds the bone."""
    first, *rest = name.split("_")
    return first + "".join(word.capitalize() for word in rest)


def numbers(*values):
    return ", ".join(number(value) for value in values)


def placed(point, about):
    """[point] about [about], as entity models measure: down and to the left, where Blockbench has up and to the right."""
    return -(point[0] - about[0]), -(point[1] - about[1]), point[2] - about[2]


def turned(rotation):
    return -rotation[0], -rotation[1], rotation[2]


def box(cube, about):
    (x0, y0, z0), (x1, y1, z1) = cube["from"], cube["to"]
    x, y, z = placed((x1, y1, z0), about)
    u, v = cube.get("uv_offset") or (0, 0)
    grown = f", CubeDeformation({number(cube['inflate'])})" if cube.get("inflate") else ""
    return f"texOffs({u}, {v}).addBox({numbers(x, y, z, x1 - x0, y1 - y0, z1 - z0)}{grown})"


class Shape:
    def __init__(self, project):
        self.bones = {bone["uuid"]: bone for bone in project["groups"]}
        self.elements = {element["uuid"]: element for element in project["elements"]}
        self.animations = {animation["name"]: animation for animation in project.get("animations", [])}
        self.lines = []
        self.grasp = None
        self.head = None
        for child in project["outliner"]:
            self.bone(child, "root", ORIGIN, FEET_BELOW)

    def bone(self, node, parent, about, down=0.0):
        bone = self.bones[node["uuid"]]
        name, at = bone["name"], bone["origin"]
        children = node["children"]
        if name == "head":
            self.head = node
        elements = [self.elements[child] for child in children if isinstance(child, str)]
        cubes = [element for element in elements if element.get("type", "cube") == "cube"]
        upright = [cube for cube in cubes if not any(cube.get("rotation") or ORIGIN)]
        x, y, z = placed(at, about)
        pose = self.pose((x, y + down, z), bone.get("rotation") or ORIGIN)
        self.part(parent, name, upright, at, pose)
        for index, cube in enumerate(cube for cube in cubes if cube not in upright):
            hinge = cube["origin"]
            self.part(name, f"{name}_turned_{index + 1}", [cube], hinge, self.pose(placed(hinge, at), cube["rotation"]))
        for element in elements:
            if element["name"] == GRASP:
                self.grasp = name, placed(element["position"], at)
        for child in children:
            if not isinstance(child, str):
                self.bone(child, name, at)

    def pose(self, offset, rotation):
        if not any(rotation):
            return f"PartPose.offset({numbers(*offset)})"
        return f"turnedPose({numbers(*offset, *turned(rotation))})"

    def part(self, parent, name, cubes, about, pose):
        self.lines.append(f'        val {local(name)} = {local(parent)}.addOrReplaceChild(')
        self.lines.append(f'            "{name}",')
        self.lines.append("            CubeListBuilder.create()" + ("," if not cubes else ""))
        for index, cube in enumerate(cubes):
            self.lines.append(f"                .{box(cube, about)}" + ("," if index == len(cubes) - 1 else ""))
        self.lines.append(f"            {pose},")
        self.lines.append("        )")

    def animation(self, name):
        animation = self.animations[name]
        length = number(animation["length"])
        yield f"    val {name.upper()}: AnimationDefinition = AnimationDefinition.Builder.withLength({length})"
        if animation["loop"] == "loop":
            yield "        .looping()"
        for uuid, animator in animation["animators"].items():
            channels = {}
            for frame in animator["keyframes"]:
                channels.setdefault(frame["channel"], []).append(frame)
            for channel, frames in channels.items():
                yield f'        .addAnimation("{self.bones[uuid]["name"]}", {channel}('
                for frame in sorted(frames, key=lambda frame: frame["time"]):
                    yield f"            {self.keyframe(channel, frame)},"
                yield "        ))"
        yield "        .build()"

    @staticmethod
    def keyframe(channel, frame):
        point = frame["data_points"][0]
        x, y, z = (float(point[axis] or 0) for axis in "xyz")
        # Vanilla's `posVec` and `degreeVec` take Blockbench's older axes; its newer ones point the other way here.
        value = {"rotation": f"degreeVec({numbers(-x, -y, z)})", "position": f"posVec({numbers(-x, y, z)})"}[channel]
        return f"Keyframe({number(frame['time'])}, KeyframeAnimations.{value}, {SMOOTHING[frame['interpolation']]})"


def faces(texture, head):
    """[texture] with the [head]'s face unlit, and for each colour of light the face lit by it, at full bright."""
    unlit = texture.copy()
    lit = {colour: Image.new("RGBA", texture.size) for colour in tints()}
    width, height, depth = (int(end - start) for start, end in zip(head["from"], head["to"]))
    left, top = head["uv_offset"][0] + depth, head["uv_offset"][1] + depth
    for x in range(width):
        for y in range(height):
            at = left + x, top + y
            is_frame = min(x, y, width - 1 - x, height - 1 - y) < FRAME_WIDTH
            base = FRAME if is_frame else LENS
            light = sum(value - dark for value, dark in zip(texture.getpixel(at), base)) / sum(WHITE - dark for dark in base)
            light = min(max(light, 0), 1)
            shown = min(light / FRAME_FULLY_LIT, 1) ** FRAME_FADES if is_frame else 1
            unlit.putpixel(at, (*base, WHITE))
            for colour, tint in tints().items():
                lit[colour].putpixel(at, (*(round(dark + (bright - dark) * light) for dark, bright in zip(base, tint)), round(WHITE * shown)))
    return unlit, lit


def tints():
    """Each colour a charge can be, as `RimeColour` has it, with plain light pure white."""
    found = re.findall(r'^    [A-Z]+\("(\w+)", 0x([0-9A-F]{6}), \d+\)', COLOURS.read_text(), re.MULTILINE)
    return {key: tuple(bytes.fromhex(tint)) for key, tint in found} | {"white": (WHITE, WHITE, WHITE)}


def main(project_file, texture_file):
    project = json.loads(Path(project_file).read_text())
    shape = Shape(project)
    arm, grasp = shape.grasp
    size = project["resolution"]
    unused = {line.split()[1] for line in shape.lines if " = " in line}
    body = "\n".join(shape.lines)
    for name in unused:
        if f" {name}.addOrReplaceChild" not in body:
            body = body.replace(f"val {name} = ", "")
    animations = "\n\n".join("\n".join(shape.animation(name)) for name in ANIMATIONS)
    SHAPE.write_text(f'''package co.voik.agesandtheart.client

import net.minecraft.client.animation.AnimationChannel
import net.minecraft.client.animation.AnimationChannel.Interpolations.CATMULLROM
import net.minecraft.client.animation.AnimationChannel.Interpolations.LINEAR
import net.minecraft.client.animation.AnimationDefinition
import net.minecraft.client.animation.Keyframe
import net.minecraft.client.animation.KeyframeAnimations
import net.minecraft.client.model.geom.PartPose
import net.minecraft.client.model.geom.builders.CubeDeformation
import net.minecraft.client.model.geom.builders.CubeListBuilder
import net.minecraft.client.model.geom.builders.LayerDefinition
import net.minecraft.client.model.geom.builders.MeshDefinition
import net.minecraft.world.phys.Vec3

/**
 * The astrite golem's bones, cubes and animations. Written by scripts/golem/astrite_golem_shape.py from its Blockbench
 * project: change that and run it again, rather than this.
 */
internal object AstriteGolemShape {{

    /** The arm that holds what it was given, and where its hand closes, from that arm's shoulder. */
    const val HOLDING_ARM = "{arm}"
    val GRASP = Vec3({", ".join(str(round(float(value), 4)) for value in grasp)})

    fun createLayer(): LayerDefinition {{
        val mesh = MeshDefinition()
        val root = mesh.root
{body}
        return LayerDefinition.create(mesh, {size["width"]}, {size["height"]})
    }}

{animations}

    private fun rotation(vararg frames: Keyframe) = AnimationChannel(AnimationChannel.Targets.ROTATION, *frames)

    private fun position(vararg frames: Keyframe) = AnimationChannel(AnimationChannel.Targets.POSITION, *frames)

    private fun turnedPose(x: Float, y: Float, z: Float, xDegrees: Float, yDegrees: Float, zDegrees: Float): PartPose {{
        fun radians(degrees: Float) = Math.toRadians(degrees.toDouble()).toFloat()
        return PartPose.offsetAndRotation(x, y, z, radians(xDegrees), radians(yDegrees), radians(zDegrees))
    }}
}}
''')
    TEXTURE.parent.mkdir(parents=True, exist_ok=True)
    head = next(shape.elements[child] for child in shape.head["children"] if isinstance(child, str))
    unlit, lit = faces(Image.open(texture_file).convert("RGBA"), head)
    unlit.save(TEXTURE)
    for colour, face in lit.items():
        face.save(TEXTURE.with_name(f"astrite_golem_face_{colour}.png"))
    print(f"{len(shape.bones)} bones, {len(ANIMATIONS)} animations, held in the {arm} at {grasp}")


if __name__ == "__main__":
    main(*sys.argv[1:])
