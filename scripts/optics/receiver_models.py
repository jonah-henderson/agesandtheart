#!/usr/bin/env python3
"""
The beam receiver's models and texture, from Jonah's Blockbench project.

    scripts/optics/receiver_models.py <path to receiver.bbmodel>

Writes `models/block/astrite_receiver.json`, `models/block/astrite_receiver_crystal.json`, `models/item/astrite_receiver.json`,
`items/astrite_receiver.json`, `blockstates/astrite_receiver.json` and `textures/block/astrite_receiver.png` (the project's
embedded texture). Run it again whenever the project changes.

The project is modelled facing north, the face a beam lands on to the north and a conduit port on each of the others,
which the blockstate turns to the way it faces. The `rime_crystal` group is the crystal slotted into it, drawn only while
it holds one and tinted its colour (`AgeTints`), as the emitter's is; everything else but the `reference` group is the
block. The project's magenta stands in for astrite: those pixels are written as the astrite block's, so run this again
when either changes.
"""
import sys

from housed_models import ASSETS, Project, comment, crystal_parts, facing_parts, tinted, write

TEXTURE = "agesandtheart:block/astrite_receiver"
MAGENTA = (255, 0, 255)
COMMENT = comment("receiver_models.py")
BODY = ["conduit_connections", "main_body", "receiver", "rime_crystal_slot"]
CRYSTAL = "rime_crystal"


def blockstate():
    """The block turned the way it faces, and the crystal in it while it holds one."""
    body = facing_parts("agesandtheart:block/astrite_receiver")
    crystal = crystal_parts("agesandtheart:block/astrite_receiver_crystal")
    return {"multipart": body + crystal}


def main():
    project = Project(sys.argv[1])
    body = [element for group in BODY for element in project.written(group)]
    crystal = [tinted(element) for element in project.written(CRYSTAL)]

    textures = {"0": TEXTURE, "particle": TEXTURE}
    write("models/block/astrite_receiver.json", {"_comment": COMMENT, "textures": textures, "elements": body})
    write("models/block/astrite_receiver_crystal.json", {"_comment": COMMENT, "textures": textures, "elements": crystal})
    item = {"_comment": COMMENT, "parent": "minecraft:block/block", "textures": textures, "elements": body}
    write("models/item/astrite_receiver.json", item)
    item_definition = {"type": "minecraft:model", "model": "agesandtheart:item/astrite_receiver"}
    write("items/astrite_receiver.json", {"model": item_definition})
    write("blockstates/astrite_receiver.json", blockstate())

    everything = [element for group in BODY + [CRYSTAL] for element in project.group(group)]
    textured = project.textured_with_astrite(project.texture(), everything, lambda pixel: pixel[:3] == MAGENTA)
    textured.save(ASSETS / "textures/block/astrite_receiver.png")
    print(f"{len(body)} elements in the block, {len(crystal)} in the crystal")


main()
