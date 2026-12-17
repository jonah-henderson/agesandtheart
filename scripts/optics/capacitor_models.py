#!/usr/bin/env python3
"""
The capacitor's models and textures, from Jonah's Blockbench project.

    scripts/optics/capacitor_models.py <path to capacitor.bbmodel>

Writes `models/block/astrite_capacitor.json`, `models/block/astrite_capacitor_joined_left.json` and `..._right.json`,
`models/block/astrite_capacitor_glow/<fill>.json`, `models/item/astrite_capacitor.json`, `items/astrite_capacitor.json`,
`blockstates/astrite_capacitor.json`, and three textures: `astrite_capacitor.png` (the project's), `astrite_capacitor_glow.png` and
`astrite_capacitor_glints.png` (below). Run it again whenever the project changes.

The project is modelled with its output port to the north and its input port to the south, which the blockstate turns to
the way the block faces, so its east is on the left of the way it faces. The `adjacent connection` group reaches from
its east side to a capacitor beside it, and is mirrored for its west. The `reference` group is never written.

The inset on each side is the light it holds: the white there is drawn tinted (`AgeTints`) from dark to white and
glowing more strongly the fuller it is, one model to each `fill`. The other colours there are glints on its glass, drawn
just over the light and always the same. The project's magenta stands in for astrite: those pixels are written as the
astrite block's, so run this again when either changes.
"""
import sys

from PIL import Image

from housed_models import ASSETS, Project, comment, write

TEXTURE = "agesandtheart:block/astrite_capacitor"
GLOW_TEXTURE = "agesandtheart:block/astrite_capacitor_glow"
GLINTS_TEXTURE = "agesandtheart:block/astrite_capacitor_glints"
MAGENTA = (255, 0, 255)
WHITE = (255, 255, 255)
COMMENT = comment("capacitor_models.py")
BODY = ["body", "input port", "output port"]
JOIN = "adjacent connection"

# The fullest a capacitor shows itself, as CapacitorBlock.FILL, which is also as strongly as a face can glow.
FULLEST = 15

# Its light when empty, as AgeTints tints it, for the item, which has no state to ask.
DARK_GLASS = 0x3C3C3C
OPAQUE = 0xFF000000

# How far over the light its glints are drawn, in pixels.
GLINTS_OVER = 0.01

# How the blockstate turns a block modelled facing south to face each way.
TURNS = {
    "south": {},
    "west": {"y": 90},
    "north": {"y": 180},
    "east": {"y": 270},
    "up": {"x": 90},
    "down": {"x": 270},
}


def faces_lit(project, element):
    """The names of [element]'s faces with any of the light's white on them."""
    texture = project.texture()
    return {
        name for _, name, (left, top, right, bottom) in project.drawn_faces([element])
        if any(texture.getpixel((u, v))[:3] == WHITE for v in range(top, bottom) for u in range(left, right))
    }


def light_in(project, body):
    """The one element of [body] that is the light, drawn at its ends to the east and west."""
    lit = [element for element in body if faces_lit(project, element)]
    assert len(lit) == 1 and faces_lit(project, lit[0]) == {"east", "west"}, "one element is white to the east and west"
    return lit[0]


def ends_of(project, light, texture):
    written = project.element_of(light, texture)
    return {**written, "faces": {name: written["faces"][name] for name in ("east", "west")}}


def glow(element, fill):
    """The light at [fill], tinted by it and lit alike on every side however the block is turned."""
    faces = {name: {**face, "tintindex": 0} for name, face in element["faces"].items()}
    return {**element, "faces": faces, "shade_direction_override": "up", "light_emission": fill}


def widened(element, by):
    (x1, y1, z1), (x2, y2, z2) = element["from"], element["to"]
    return {**element, "from": [x1 - by, y1, z1], "to": [x2 + by, y2, z2]}


def mirrored(element):
    """[element] on the other side of the block, east for west."""
    assert "rotation" not in element, "the connection is not turned"
    (x1, y1, z1), (x2, y2, z2) = element["from"], element["to"]
    swapped = {"east": "west", "west": "east"}

    def flipped(face):
        u1, v1, u2, v2 = face["uv"]
        return {**face, "uv": [u2, v1, u1, v2]}

    faces = {swapped.get(name, name): flipped(face) for name, face in element["faces"].items()}
    return {**element, "from": [16 - x2, y1, z1], "to": [16 - x1, y2, z2], "faces": faces}


def parts(model, when=None):
    return [{"when": {"facing": facing, **(when or {})}, "apply": {"model": model, **turn}} for facing, turn in TURNS.items()]


def blockstate():
    """The block turned the way it faces, its light as full as it is, and its connection to each side it is joined on."""
    every = parts("agesandtheart:block/astrite_capacitor")
    for fill in range(FULLEST + 1):
        every += parts(f"agesandtheart:block/astrite_capacitor_glow/{fill}", {"fill": str(fill)})
    for side in ("left", "right"):
        every += parts(f"agesandtheart:block/astrite_capacitor_joined_{side}", {f"joined_{side}": "true"})
    return {"multipart": every}


def light_textures(project, light):
    """The light's white, under its glints too, and the glints on their own."""
    texture = project.texture()
    white, glints = (Image.new("RGBA", texture.size) for _ in range(2))
    ends = {name: corners for _, name, corners in project.drawn_faces([light])}
    for left, top, right, bottom in (ends["east"], ends["west"]):
        for at in ((u, v) for v in range(top, bottom) for u in range(left, right)):
            pixel = texture.getpixel(at)
            white.putpixel(at, WHITE + (255,))
            if pixel[:3] != WHITE:
                glints.putpixel(at, pixel)
    return white, glints


def main():
    project = Project(sys.argv[1])
    body = [element for group in BODY for element in project.group(group)]
    light = light_in(project, body)
    join = project.group(JOIN)

    glints = widened(ends_of(project, light, "#glints"), GLINTS_OVER)
    housing = [project.element_of(element) for element in body if element is not light] + [glints]
    textures = {"0": TEXTURE, "glints": GLINTS_TEXTURE, "particle": TEXTURE}
    write("models/block/astrite_capacitor.json", {"_comment": COMMENT, "textures": textures, "elements": housing})

    glass = ends_of(project, light, "#glow")
    glow_textures = {"glow": GLOW_TEXTURE, "particle": TEXTURE}
    for fill in range(FULLEST + 1):
        model = {"_comment": COMMENT, "textures": glow_textures, "elements": [glow(glass, fill)]}
        write(f"models/block/astrite_capacitor_glow/{fill}.json", model)

    to_the_left = [project.element_of(element) for element in join]
    to_the_right = [mirrored(element) for element in to_the_left]
    join_textures = {"0": TEXTURE, "particle": TEXTURE}
    for side, elements in (("left", to_the_left), ("right", to_the_right)):
        write(f"models/block/astrite_capacitor_joined_{side}.json", {"_comment": COMMENT, "textures": join_textures, "elements": elements})

    item = {
        "_comment": COMMENT,
        "parent": "minecraft:block/block",
        "textures": {**textures, **glow_textures},
        "elements": housing + [glow(glass, 0)],
    }
    write("models/item/astrite_capacitor.json", item)
    dark_glass = {"type": "minecraft:constant", "value": (DARK_GLASS | OPAQUE) - (1 << 32)}
    item_definition = {"type": "minecraft:model", "model": "agesandtheart:item/astrite_capacitor", "tints": [dark_glass]}
    write("items/astrite_capacitor.json", {"model": item_definition})
    write("blockstates/astrite_capacitor.json", blockstate())

    textured = project.textured_with_astrite(project.texture(), body + join, lambda pixel: pixel[:3] == MAGENTA)
    textured.save(ASSETS / "textures/block/astrite_capacitor.png")
    white, glints_alone = light_textures(project, light)
    white.save(ASSETS / "textures/block/astrite_capacitor_glow.png")
    glints_alone.save(ASSETS / "textures/block/astrite_capacitor_glints.png")
    print(f"{len(housing)} elements in the block, {len(join)} in its connection, {FULLEST + 1} models of its light")


main()
