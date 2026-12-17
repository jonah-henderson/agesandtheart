#!/usr/bin/env python3
"""
The dispersion lens's models and textures, from Jonah's Blockbench project.

    scripts/optics/lens_models.py <path to dispersion_lens.bbmodel>

Writes, for the housing and each set of petals (below), `models/block/astrite_disperser[_<petals>].json` and its glass,
`..._glass.json` and `..._glass_lit.json`; `models/item/astrite_disperser.json`, `items/astrite_disperser.json` and
`blockstates/astrite_disperser.json`; and four textures: `astrite_disperser.png` (the project's layers but its glints),
`astrite_disperser_glass_rim.png` and `astrite_disperser_glass_core.png` (the lens glass, split as below) and
`astrite_disperser_glints.png` (the `lens glints` layer). Run it again whenever the project changes.

The project is modelled facing north, the light spreading out of its north face, which the blockstate turns to the way
it faces. The `body` group and the middle lens of the `lenses` group are the housing, which the world draws; the other
lenses are petals, which `DispersionLensRenderer` draws, sliding each set out as the aperture opens to it: the side
petals (turned about y), then the upright ones (turned about x), then the diagonal ones (turned about both). Each is
drawn as the `piece` of the block named for it. Retracted, a petal is drawn `RETRACTED_BY` pixels back, which must put
all of it behind the front plate; this checks so. The `reference` and `reflector` groups are never written.

The glass is the lenses' white in the `base` layer, drawn again over each lens in two parts: its rim, the glass touching
the lens's frame, and its core, the rest. While the lens is dark both are tinted (`AgeTints`) dark grey; while it
shines the core is white and the rim takes a faint tint of its light's colour, and both glow. The glints are drawn over
that, untinted, glowing with it. The project's magenta stands in for astrite: those pixels are written as the astrite
block's, so run this again when either changes.
"""
import itertools
import math
import sys

from PIL import Image

from housed_models import ASSETS, CRYSTAL_COLOURS, Project, comment, facing_parts, write

TEXTURE = "agesandtheart:block/astrite_disperser"
RIM_TEXTURE = "agesandtheart:block/astrite_disperser_glass_rim"
CORE_TEXTURE = "agesandtheart:block/astrite_disperser_glass_core"
GLINTS_TEXTURE = "agesandtheart:block/astrite_disperser_glints"
MAGENTA = (255, 0, 255)
GLASS_AT_LEAST = 224
COMMENT = comment("lens_models.py")
LENSES = "lenses"
GLINTS_LAYER = "lens glints"
BASE_LAYER = "base"
BRIGHTEST = 15

# The pieces of the block, as its `piece` property names them: the housing the world draws, and each set of petals.
HOUSING = "housing"
PETALS = ["side_petals", "upright_petals", "diagonal_petals"]

# How far a retracted petal is drawn back from where it is modelled, as DispersionLensRenderer.RETRACTED_BY, and where
# the front plate's face is that it must be behind, in pixels from the north face.
RETRACTED_BY = 3.1
FRONT_PLATE = 3.0

# Which of the block's tints each part of the glass takes, as AgeTints gives them.
RIM_TINT = 0
CORE_TINT = 1

# The glass of a dark lens, as AgeTints tints it, for the item, which has no state to ask.
DARK_GLASS = 0x3C3C3C
OPAQUE = 0xFF000000

NEIGHBOURS = [(1, 0), (-1, 0), (0, 1), (0, -1)]


def faces_drawing(project, element, pixels):
    """The names of [element]'s faces whose part of the texture holds any of [pixels]."""
    return {name for e, name, (left, top, right, bottom) in project.drawn_faces([element])
            if any((u, v) in pixels for v in range(top, bottom) for u in range(left, right))}


def overlay(project, elements, pixels, texture, tint=None):
    """
    [elements] again with only their faces drawing any of [pixels], drawn with [texture] and tinted by the block's tint
    [tint] where one is given, over what is beneath.
    """
    out = []
    for element in elements:
        keep = faces_drawing(project, element, pixels)
        if not keep:
            continue
        written = project.element_of(element, texture)
        faces = {name: face for name, face in written["faces"].items() if name in keep}
        if tint is not None:
            faces = {name: {**face, "tintindex": tint} for name, face in faces.items()}
        out.append({**written, "faces": faces})
    return out


def is_glass(pixel):
    """Whether [pixel] is the glass's white: opaque, and a grey brighter than any of the frame's."""
    red, green, blue, alpha = pixel
    return alpha == 255 and red == green == blue >= GLASS_AT_LEAST


def rim_of(glass, glints):
    """The pixels of [glass] beside a lens's frame: beside anything that is neither glass nor a glint."""
    within = glass | glints

    def is_beside_the_frame(at):
        u, v = at
        return any((u + du, v + dv) not in within for du, dv in NEIGHBOURS)

    return {at for at in glass if is_beside_the_frame(at)}


def piece_of(element):
    """Which piece a lens is: the housing's middle lens, unturned, or the petals it is turned as."""
    turned = [angle != 0 for angle in element.get("rotation") or [0, 0, 0]]
    if not any(turned):
        return HOUSING
    if turned == [False, True, False]:
        return "side_petals"
    if turned == [True, False, False]:
        return "upright_petals"
    assert not turned[2], f"a petal turned about z: {element.get('name')}"
    return "diagonal_petals"


def corners(element):
    """[element]'s corners where the game draws them: turned about its origin by z, then y, then x, as CuboidRotation."""
    angle_x, angle_y, angle_z = (math.radians(a) for a in element.get("rotation") or [0, 0, 0])
    origin = element.get("origin", [0, 0, 0])
    for corner in itertools.product(*zip(element["from"], element["to"])):
        x, y, z = (c - o for c, o in zip(corner, origin))
        y, z = y * math.cos(angle_x) - z * math.sin(angle_x), y * math.sin(angle_x) + z * math.cos(angle_x)
        x, z = x * math.cos(angle_y) + z * math.sin(angle_y), -x * math.sin(angle_y) + z * math.cos(angle_y)
        x, y = x * math.cos(angle_z) - y * math.sin(angle_z), x * math.sin(angle_z) + y * math.cos(angle_z)
        yield x + origin[0], y + origin[1], z + origin[2]


def check_retracted_petals_hide(petals):
    """Every petal drawn RETRACTED_BY back lies behind the front plate, and inside the block's width."""
    for element in petals:
        points = list(corners(element))
        frontmost = min(z for _, _, z in points)
        assert frontmost + RETRACTED_BY >= FRONT_PLATE, (
            f"{element.get('name')} retracted reaches {frontmost + RETRACTED_BY:.2f} pixels in, in front of the plate: "
            f"RETRACTED_BY wants to be at least {FRONT_PLATE - frontmost:.2f}"
        )
        assert all(0 <= x <= 16 and 0 <= y <= 16 for x, y, _ in points), f"{element.get('name')} reaches past the block"


def glowing(element):
    return {**element, "light_emission": BRIGHTEST}


def only(texture, pixels):
    """[texture] with every pixel but [pixels] cleared."""
    out = Image.new("RGBA", texture.size)
    for at in pixels:
        out.putpixel(at, texture.getpixel(at))
    return out


def model_name(piece, part=""):
    name = "astrite_disperser" if piece == HOUSING else f"astrite_disperser_{piece}"
    return f"{name}{part}"


def blockstate():
    """Each piece turned the way the block faces, and its glass, glowing while it shines."""
    parts = []
    for piece in [HOUSING] + PETALS:
        def model(part=""):
            return f"agesandtheart:block/{model_name(piece, part)}"
        parts += facing_parts(model(), {"piece": piece})
        parts += facing_parts(model("_glass"), {"piece": piece, "shining": "none"})
        parts += facing_parts(model("_glass_lit"), {"piece": piece, "shining": "|".join(CRYSTAL_COLOURS)})
    return {"multipart": parts}


def main():
    project = Project(sys.argv[1])
    layers = project.layers()
    lenses = project.group(LENSES)
    on_lenses = project.pixels_of(lenses)
    glints = {at for at in on_lenses if layers[GLINTS_LAYER].getpixel(at)[3]}
    glass = {at for at in on_lenses if is_glass(layers[BASE_LAYER].getpixel(at))} - glints
    assert glass, "the lenses have white glass in the base layer"
    rim = rim_of(glass, glints)
    core = glass - rim

    lenses_of = {piece: [e for e in lenses if piece_of(e) == piece] for piece in [HOUSING] + PETALS}
    assert all(lenses_of.values()), f"each piece has lenses: {[p for p, found in lenses_of.items() if not found]}"
    check_retracted_petals_hide([e for piece in PETALS for e in lenses_of[piece]])

    textures = {"0": TEXTURE, "particle": TEXTURE}
    over_textures = {"rim": RIM_TEXTURE, "core": CORE_TEXTURE, "glints": GLINTS_TEXTURE, "particle": TEXTURE}
    every_body, every_over = [], []
    for piece, its_lenses in lenses_of.items():
        housing = project.written("body") if piece == HOUSING else []
        body = housing + [project.element_of(e) for e in its_lenses]
        over = (
            overlay(project, its_lenses, rim, "#rim", RIM_TINT)
            + overlay(project, its_lenses, core, "#core", CORE_TINT)
            + overlay(project, its_lenses, glints, "#glints")
        )
        write(f"models/block/{model_name(piece)}.json", {"_comment": COMMENT, "textures": textures, "elements": body})
        dark = {"_comment": COMMENT, "textures": over_textures, "elements": over}
        write(f"models/block/{model_name(piece, '_glass')}.json", dark)
        lit = {"_comment": COMMENT, "ambientocclusion": False, "textures": over_textures, "elements": [glowing(e) for e in over]}
        write(f"models/block/{model_name(piece, '_glass_lit')}.json", lit)
        every_body += body
        every_over += over

    item = {
        "_comment": COMMENT,
        "parent": "minecraft:block/block",
        "textures": {**textures, **over_textures},
        "elements": every_body + every_over,
    }
    write("models/item/astrite_disperser.json", item)
    dark_glass = {"type": "minecraft:constant", "value": (DARK_GLASS | OPAQUE) - (1 << 32)}
    tints = [dark_glass] * (max(RIM_TINT, CORE_TINT) + 1)
    item_definition = {"type": "minecraft:model", "model": "agesandtheart:item/astrite_disperser", "tints": tints}
    write("items/astrite_disperser.json", {"model": item_definition})
    write("blockstates/astrite_disperser.json", blockstate())

    without_glints = project.texture_without(GLINTS_LAYER)
    everything = project.group("body") + lenses
    textured = project.textured_with_astrite(without_glints, everything, lambda pixel: pixel[:3] == MAGENTA)
    textured.save(ASSETS / "textures/block/astrite_disperser.png")
    only(without_glints, rim).save(ASSETS / "textures/block/astrite_disperser_glass_rim.png")
    only(without_glints, core).save(ASSETS / "textures/block/astrite_disperser_glass_core.png")
    only(layers[GLINTS_LAYER], glints).save(ASSETS / "textures/block/astrite_disperser_glints.png")
    counts = ", ".join(f"{len(found)} {piece}" for piece, found in lenses_of.items())
    print(f"lenses: {counts}; {len(rim)} rim, {len(core)} core and {len(glints)} glint pixels")


main()
