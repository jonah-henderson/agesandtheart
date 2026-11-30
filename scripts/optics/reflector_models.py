#!/usr/bin/env python3
"""
The reflector's models and texture, from Jonah's Blockbench project.

    scripts/optics/reflector_models.py <path to reflector.bbmodel>

Writes `models/block/reflector.json`, `models/block/reflector_mirror.json`, `models/item/reflector.json`,
`blockstates/reflector.json`, `blockstates/vertical_reflector.json`, `items/vertical_reflector.json` and
`textures/block/reflector.png` (the project's embedded texture). Run it again whenever the project changes.

Its housing is drawn as `housed_models` says. The `mirror` and `handle` groups are the piece its renderer turns
(`OpticMirrorRenderer`), the mirror standing between the north and east faces, as `MirrorTurning` expects. The
project's magenta marks where the mirror is silvered: those pixels are written as the astrite block's, so run this again
when either changes. Both reflectors share the same blockstate, and the vertical one's item is the level one's, turned
onto its side.
"""
import sys

from housed_models import ON_ITS_SIDE, Project, comment, housing_parts, piece, write, ASSETS

TEXTURE = "agesandtheart:block/reflector"
SILVERED = (255, 0, 242)
COMMENT = comment("reflector_models.py")


def blockstate():
    """Both reflectors': the housing turned along its mirror's pivot, the mirror piece, and the lens it never shows."""
    return {
        "multipart": housing_parts("mirror", "agesandtheart:block/reflector") + [
            piece("mirror", "agesandtheart:block/reflector_mirror"),
            piece("lens", "agesandtheart:block/optic_lens"),
        ]
    }


def main():
    project = Project(sys.argv[1])
    housing = project.written("housing")
    turning = project.written("mirror") + project.written("handle")

    textures = {"0": TEXTURE, "particle": TEXTURE}
    write("models/block/reflector.json", {"_comment": COMMENT, "textures": textures, "elements": housing})
    write("models/block/reflector_mirror.json", {"_comment": COMMENT, "textures": textures, "elements": turning})
    item = {"_comment": COMMENT, "parent": "minecraft:block/block", "textures": textures, "elements": housing + turning}
    write("models/item/reflector.json", item)
    write("blockstates/reflector.json", blockstate())
    write("blockstates/vertical_reflector.json", blockstate())
    write(
        "items/vertical_reflector.json",
        {"model": {"type": "minecraft:model", "model": "agesandtheart:item/reflector", "transformation": ON_ITS_SIDE}},
    )

    silvered = project.textured_with_astrite(
        project.texture(), project.group("mirror"), lambda pixel: pixel[:3] == SILVERED,
    )
    silvered.save(ASSETS / "textures/block/reflector.png")
    print(f"{len(housing)} housing elements, {len(turning)} turning")


main()
