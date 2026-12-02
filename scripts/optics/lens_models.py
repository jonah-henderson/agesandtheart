#!/usr/bin/env python3
"""
The dispersion lens's models and textures, from Jonah's Blockbench project.

    scripts/optics/lens_models.py <path to dispersion_lens.bbmodel>

Writes `models/block/dispersion_lens.json`, `models/block/dispersion_lens_glass.json`,
`models/block/dispersion_lens_glass_lit.json`, `models/item/dispersion_lens.json`, `items/dispersion_lens.json`,
`blockstates/dispersion_lens.json` and four textures: `dispersion_lens.png` (the project's layers but its glints),
`dispersion_lens_glass_rim.png` and `dispersion_lens_glass_core.png` (the lens glass, split as below) and
`dispersion_lens_glints.png` (the `lens glints` layer). Run it again whenever the project changes.

The project is modelled facing north, the light spreading out of its north face, which the blockstate turns to the way
it faces. The `body` and `lenses` groups are the block; the `reference` and `reflector` groups are never written. The
glass is the lenses' white in the `base` layer, drawn again over the block in two parts: its rim, the glass touching
each lens's frame, and its core, the rest. While the lens is dark both are tinted (`AgeTints`) dark grey; while it
shines the core is white and the rim takes a faint tint of its light's colour, and both glow. The glints are drawn over
that, untinted, glowing with it. The project's magenta stands in for astrite: those pixels are written as the astrite
block's, so run this again when either changes.
"""
import sys

from PIL import Image

from housed_models import ASSETS, CRYSTAL_COLOURS, Project, comment, facing_parts, write

TEXTURE = "agesandtheart:block/dispersion_lens"
RIM_TEXTURE = "agesandtheart:block/dispersion_lens_glass_rim"
CORE_TEXTURE = "agesandtheart:block/dispersion_lens_glass_core"
GLINTS_TEXTURE = "agesandtheart:block/dispersion_lens_glints"
MAGENTA = (255, 0, 255)
GLASS_AT_LEAST = 224
COMMENT = comment("lens_models.py")
BODY = ["body", "lenses"]
LENSES = "lenses"
GLINTS_LAYER = "lens glints"
BASE_LAYER = "base"
BRIGHTEST = 15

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


def glowing(element):
    return {**element, "light_emission": BRIGHTEST}


def only(texture, pixels):
    """[texture] with every pixel but [pixels] cleared."""
    out = Image.new("RGBA", texture.size)
    for at in pixels:
        out.putpixel(at, texture.getpixel(at))
    return out


def blockstate():
    """The block turned the way it faces, and its glass, glowing while it shines."""
    body = facing_parts("agesandtheart:block/dispersion_lens")
    dark = facing_parts("agesandtheart:block/dispersion_lens_glass", {"shining": "none"})
    lit = facing_parts("agesandtheart:block/dispersion_lens_glass_lit", {"shining": "|".join(CRYSTAL_COLOURS)})
    return {"multipart": body + dark + lit}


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

    body = [element for group in BODY for element in project.written(group)]
    rim_elements = overlay(project, lenses, rim, "#rim", RIM_TINT)
    core_elements = overlay(project, lenses, core, "#core", CORE_TINT)
    glint_elements = overlay(project, lenses, glints, "#glints")
    over = rim_elements + core_elements + glint_elements

    textures = {"0": TEXTURE, "particle": TEXTURE}
    over_textures = {"rim": RIM_TEXTURE, "core": CORE_TEXTURE, "glints": GLINTS_TEXTURE, "particle": TEXTURE}
    write("models/block/dispersion_lens.json", {"_comment": COMMENT, "textures": textures, "elements": body})
    write("models/block/dispersion_lens_glass.json", {"_comment": COMMENT, "textures": over_textures, "elements": over})
    lit = {"_comment": COMMENT, "ambientocclusion": False, "textures": over_textures, "elements": [glowing(e) for e in over]}
    write("models/block/dispersion_lens_glass_lit.json", lit)
    item = {
        "_comment": COMMENT,
        "parent": "minecraft:block/block",
        "textures": {**textures, **over_textures},
        "elements": body + over,
    }
    write("models/item/dispersion_lens.json", item)
    dark_glass = {"type": "minecraft:constant", "value": (DARK_GLASS | OPAQUE) - (1 << 32)}
    tints = [dark_glass] * (max(RIM_TINT, CORE_TINT) + 1)
    item_definition = {"type": "minecraft:model", "model": "agesandtheart:item/dispersion_lens", "tints": tints}
    write("items/dispersion_lens.json", {"model": item_definition})
    write("blockstates/dispersion_lens.json", blockstate())

    without_glints = project.texture_without(GLINTS_LAYER)
    everything = project.group("body") + lenses
    textured = project.textured_with_astrite(without_glints, everything, lambda pixel: pixel[:3] == MAGENTA)
    textured.save(ASSETS / "textures/block/dispersion_lens.png")
    only(without_glints, rim).save(ASSETS / "textures/block/dispersion_lens_glass_rim.png")
    only(without_glints, core).save(ASSETS / "textures/block/dispersion_lens_glass_core.png")
    only(layers[GLINTS_LAYER], glints).save(ASSETS / "textures/block/dispersion_lens_glints.png")
    print(f"{len(body)} elements in the block; {len(rim)} rim, {len(core)} core and {len(glints)} glint pixels")


main()
