#!/usr/bin/env python3
"""
The light station's models and textures, from Jonah's Blockbench project.

    scripts/optics/station_models.py <path to optical_station.bbmodel>

Writes `models/block/astrite_terminal_lower.json` and `..._upper.json`, and `..._glow.json` for each;
`models/item/astrite_terminal.json`, `items/astrite_terminal.json` and `blockstates/astrite_terminal.json`; and two textures:
`astrite_terminal.png` (the project's) and `astrite_terminal_glow.png` (below). Run it again whenever the project changes.

The project is modelled two blocks tall and open to the north, a conduit port on the back of each block, and is split
here into the station's halves, each written as a block of its own. The `reference` group is never written.

The project's magenta stands in for astrite: those pixels are written as the astrite block's, so run this again when
either changes. The astrite on the pad and wings, where whoever rides stands, is drawn again just over itself and
glowing while the station is lit.
"""
import sys

from housed_models import ASSETS, Project, comment, write

TEXTURE = "agesandtheart:block/astrite_terminal"
GLOW_TEXTURE = "agesandtheart:block/astrite_terminal_glow"
MAGENTA = (255, 0, 255)
COMMENT = comment("station_models.py")
GROUPS = ["body", "wings", "ports"]
GLOWING_GROUPS = ["body", "wings"]
BLOCK = 16
HALVES = {"lower": 0, "upper": BLOCK}
TURNS = {"north": {}, "east": {"y": 90}, "south": {"y": 180}, "west": {"y": 270}}
BRIGHTEST = 15

# How far over the astrite its glow is drawn, in pixels.
GLOW_OVER = 0.01

# How the item is held and shown, both halves at once.
DISPLAY = {
    "gui": {"rotation": [30, 225, 0], "translation": [0, -3.5, 0], "scale": [0.45, 0.45, 0.45]},
    "ground": {"translation": [0, 2, 0], "scale": [0.2, 0.2, 0.2]},
    "fixed": {"translation": [0, -4, 0], "scale": [0.4, 0.4, 0.4]},
    "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 1.5, 0], "scale": [0.3, 0.3, 0.3]},
    "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, -1, 0], "scale": [0.3, 0.3, 0.3]},
    "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, -1, 0], "scale": [0.3, 0.3, 0.3]},
}


def is_magenta(pixel):
    return pixel[:3] == MAGENTA


def half_of(element):
    """Which half [element] is in, which must hold all of it."""
    bottom, top = element["from"][1], element["to"][1]
    found = [half for half, floor in HALVES.items() if floor <= bottom and top <= floor + BLOCK]
    assert len(found) == 1, f"{element.get('name')} from {bottom} to {top} is in one half"
    return found[0]


def lowered(element, by):
    """[element], which is written unturned, [by] lower."""
    assert "rotation" not in element, "no part of the station is turned"
    (x1, y1, z1), (x2, y2, z2) = element["from"], element["to"]
    return {**element, "from": [x1, y1 - by, z1], "to": [x2, y2 - by, z2]}


def glow_over(project, element):
    """The faces of [element] with astrite on them, glowing just over it, or none where it has none."""
    texture = project.texture()
    astrite = {
        name for _, name, (left, top, right, bottom) in project.drawn_faces([element])
        if any(is_magenta(texture.getpixel((u, v))) for v in range(top, bottom) for u in range(left, right))
    }
    if not astrite:
        return []
    written = project.element_of(element, "#glow")
    return [{
        "from": [c - GLOW_OVER for c in written["from"]],
        "to": [c + GLOW_OVER for c in written["to"]],
        "shade_direction_override": "up",
        "light_emission": BRIGHTEST,
        "faces": {name: face for name, face in written["faces"].items() if name in astrite},
    }]


def blockstate():
    """Each half turned the way the station opens, and its glow while it is lit."""
    parts = []
    for half in HALVES:
        for model, when in ((half, {}), (f"{half}_glow", {"lit": "true"})):
            parts += [
                {"when": {"half": half, "facing": facing, **when}, "apply": {"model": f"agesandtheart:block/astrite_terminal_{model}", **turn}}
                for facing, turn in TURNS.items()
            ]
    return {"multipart": parts}


def main():
    project = Project(sys.argv[1])
    elements = [element for group in GROUPS for element in project.group(group)]
    glowing = [element for group in GLOWING_GROUPS for element in project.group(group)]

    textures = {"0": TEXTURE, "particle": TEXTURE}
    glow_textures = {"glow": GLOW_TEXTURE, "particle": TEXTURE}
    for half, floor in HALVES.items():
        body = [lowered(project.element_of(e), floor) for e in elements if half_of(e) == half]
        write(f"models/block/astrite_terminal_{half}.json", {"_comment": COMMENT, "textures": textures, "elements": body})
        glow = [lowered(over, floor) for e in glowing if half_of(e) == half for over in glow_over(project, e)]
        write(f"models/block/astrite_terminal_{half}_glow.json", {"_comment": COMMENT, "textures": glow_textures, "elements": glow})
        print(f"{half}: {len(body)} elements, {len(glow)} of them glowing")

    item = {
        "_comment": COMMENT,
        "parent": "minecraft:block/block",
        "textures": textures,
        "elements": [project.element_of(e) for e in elements],
        "display": DISPLAY,
    }
    write("models/item/astrite_terminal.json", item)
    write("items/astrite_terminal.json", {"model": {"type": "minecraft:model", "model": "agesandtheart:item/astrite_terminal"}})
    write("blockstates/astrite_terminal.json", blockstate())

    textured = project.textured_with_astrite(project.texture(), elements, is_magenta)
    textured.save(ASSETS / "textures/block/astrite_terminal.png")
    astrite_alone, modelled = textured.copy(), project.texture()
    for at in ((u, v) for v in range(project.height) for u in range(project.width)):
        if not is_magenta(modelled.getpixel(at)):
            astrite_alone.putpixel(at, (0, 0, 0, 0))
    astrite_alone.save(ASSETS / "textures/block/astrite_terminal_glow.png")


main()
