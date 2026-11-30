#!/usr/bin/env python3
"""
The beam merger's models and texture, from Jonah's Blockbench project.

    scripts/optics/merger_models.py <path to merger.bbmodel>

Writes `models/block/beam_merger.json`, `models/block/beam_merger_mirror.json`, the two focusers'
`models/block/beam_merger_left_focuser.json` and `models/block/beam_merger_right_focuser.json`,
`models/item/beam_merger.json`, `blockstates/beam_merger.json`, `blockstates/vertical_beam_merger.json`,
`items/vertical_beam_merger.json` and `textures/block/beam_merger.png` (the project's embedded texture). Run it again
whenever the project changes.

The project is modelled with its inputs across from each other, the T, and its handle up: the `output` group on the
south face, `input2` on the east, its left looking out along the output, and `input1` on the west, its right. The
housing and handle are drawn as `housed_models` says; the mirror and the output focuser are one piece and each input
focuser another, which its renderer turns (`BeamMergerRenderer`). The mirror is half-silvered astrite on every face,
the astrite block's texture drawn at [MIRROR_ALPHA]. Both mergers share the same blockstate, and the vertical one's
item is the level one's, turned onto its side.
"""
import sys

from housed_models import ASSETS, ON_ITS_SIDE, Project, comment, housing_parts, piece, write

TEXTURE = "agesandtheart:block/beam_merger"
COMMENT = comment("merger_models.py")
MIRROR_ALPHA = 128


def blockstate():
    """Both mergers': the housing turned along its pivot, and the pieces its renderer turns."""
    return {
        "multipart": housing_parts("faces", "agesandtheart:block/beam_merger") + [
            piece("mirror", "agesandtheart:block/beam_merger_mirror"),
            piece("left_focuser", "agesandtheart:block/beam_merger_left_focuser"),
            piece("right_focuser", "agesandtheart:block/beam_merger_right_focuser"),
        ]
    }


def main():
    project = Project(sys.argv[1])
    housing = project.written("housing") + project.written("handle")
    mirror = project.written("mirror") + project.written("output")
    left = project.written("input2")
    right = project.written("input1")

    textures = {"0": TEXTURE, "particle": TEXTURE}

    def model(elements):
        return {"_comment": COMMENT, "textures": textures, "elements": elements}

    write("models/block/beam_merger.json", model(housing))
    write("models/block/beam_merger_mirror.json", model(mirror))
    write("models/block/beam_merger_left_focuser.json", model(left))
    write("models/block/beam_merger_right_focuser.json", model(right))
    write("models/item/beam_merger.json", {"parent": "minecraft:block/block", **model(housing + mirror + left + right)})
    write("blockstates/beam_merger.json", blockstate())
    write("blockstates/vertical_beam_merger.json", blockstate())
    write(
        "items/vertical_beam_merger.json",
        {
            "model": {
                "type": "minecraft:model", "model": "agesandtheart:item/beam_merger", "transformation": ON_ITS_SIDE,
            }
        },
    )

    mirror_elements = project.group("mirror")
    everything_else = [e for e in project.project["elements"] if e not in mirror_elements]
    shared = project.pixels_of(mirror_elements) & project.pixels_of(everything_else)
    assert not shared, f"the mirror shares {len(shared)} pixels of the texture with other faces"
    silvered = project.textured_with_astrite(project.texture(), mirror_elements, lambda _: True, alpha=MIRROR_ALPHA)
    silvered.save(ASSETS / "textures/block/beam_merger.png")
    print(f"{len(housing)} housing elements, {len(mirror)} mirror and output, {len(left)} and {len(right)} focusing")


main()
