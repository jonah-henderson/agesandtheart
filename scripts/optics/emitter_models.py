#!/usr/bin/env python3
"""
The astrite emitter's models and texture, from Jonah's Blockbench project.

    scripts/optics/emitter_models.py <path to emitter.bbmodel>

Writes `models/block/astrite_emitter.json`, `models/block/astrite_emitter_crystal.json`,
`models/item/astrite_emitter.json`, `items/astrite_emitter.json`, `blockstates/astrite_emitter.json` and
`textures/block/astrite_emitter.png` (the project's embedded texture). Run it again whenever the project changes. A
conduit at its front tapers in to its lens by itself (`conduit_taper_models.py`).

The project is modelled facing north, its lens on the north face and a conduit port on each of the others, which the
blockstate turns to the way it faces. The `rime_crystal` group is the crystal slotted into it, drawn only while it holds
one and tinted its colour (`AgeTints`); everything else but the `reference` group is the block. The project's magenta
stands in for astrite: those pixels are written as the astrite block's, so run this again when either changes.
"""
import sys

from housed_models import ASSETS, Project, comment, crystal_parts, facing_parts, tinted, write

TEXTURE = "agesandtheart:block/astrite_emitter"
MAGENTA = (255, 0, 255)
COMMENT = comment("emitter_models.py")
BODY = ["conduit_connections", "main_body", "output_lens", "rime_crystal_slot"]
CRYSTAL = "rime_crystal"


def blockstate():
    """The block turned the way it faces, and the crystal in it while it holds one."""
    body = facing_parts("agesandtheart:block/astrite_emitter")
    crystal = crystal_parts("agesandtheart:block/astrite_emitter_crystal")
    return {"multipart": body + crystal}


def main():
    project = Project(sys.argv[1])
    body = [element for group in BODY for element in project.written(group)]
    crystal = [tinted(element) for element in project.written(CRYSTAL)]

    textures = {"0": TEXTURE, "particle": TEXTURE}
    write("models/block/astrite_emitter.json", {"_comment": COMMENT, "textures": textures, "elements": body})
    write("models/block/astrite_emitter_crystal.json", {"_comment": COMMENT, "textures": textures, "elements": crystal})
    item = {"_comment": COMMENT, "parent": "minecraft:block/block", "textures": textures, "elements": body}
    write("models/item/astrite_emitter.json", item)
    item_definition = {"type": "minecraft:model", "model": "agesandtheart:item/astrite_emitter"}
    write("items/astrite_emitter.json", {"model": item_definition})
    write("blockstates/astrite_emitter.json", blockstate())

    everything = [element for group in BODY + [CRYSTAL] for element in project.group(group)]
    textured = project.textured_with_astrite(project.texture(), everything, lambda pixel: pixel[:3] == MAGENTA)
    textured.save(ASSETS / "textures/block/astrite_emitter.png")
    print(f"{len(body)} elements in the block, {len(crystal)} in the crystal")


main()
