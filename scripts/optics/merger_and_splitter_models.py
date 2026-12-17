#!/usr/bin/env python3
"""
The beam merger's and beam splitter's models and their texture, from Jonah's Blockbench project of the merger.

    scripts/optics/merger_and_splitter_models.py <path to merger.bbmodel>

Writes, for each of `astrite_merger` and `astrite_splitter`, `models/block/<block>.json`, `models/block/<block>_mirror.json`,
the two turning focusers' `models/block/<block>_left_focuser.json` and `models/block/<block>_right_focuser.json`,
`models/item/<block>.json`, `blockstates/<block>.json`, `blockstates/vertical_<block>.json` and
`items/vertical_<block>.json`; and `textures/block/astrite_merger.png` (the project's embedded texture), which both
draw with. Run it again whenever the project changes.

The project is modelled with its inputs across from each other, the T, and its handle up: the `output` group on the
south face, `input2` on the east, its left looking out along the output, and `input1` on the west, its right. The
housing and handle are drawn as `housed_models` says; the mirror and the fixed focuser are one piece and each turning
focuser another, which its renderer turns (`FocuserRenderer`); a focuser's face lying on the block's own is drawn in
by [OFF_THE_FACE]. The mirror is half-silvered astrite on every face, the astrite block's texture drawn at
[MIRROR_ALPHA].

The splitter is the merger the other way about: its fixed focuser is an input, `input1` turned onto the south face,
and its turning ones are outputs, the `output` group turned onto the west face, its left looking in at its input, and
the east, its right.

Both forms of each block share the same blockstate, and the vertical one's item is the level one's, turned onto its
side.
"""
import sys

from housed_models import ASSETS, ON_ITS_SIDE, Project, comment, housing_parts, piece, write

TEXTURE = "agesandtheart:block/astrite_merger"
COMMENT = comment("merger_and_splitter_models.py")
MIRROR_ALPHA = 128

# Where a quarter turn about the vertical through the middle of the block takes each face, anticlockwise from above.
ANTICLOCKWISE = {"west": "south", "south": "east", "east": "north", "north": "west", "up": "up", "down": "down"}
CLOCKWISE = {after: before for before, after in ANTICLOCKWISE.items()}

# How far a focuser's face lying on the block's own face is drawn in from it, in pixels, so it does not fight the face
# of a block beside it for the same depth.
OFF_THE_FACE = 0.1


def turned(e, anticlockwise):
    """
    The Blockbench element [e] turned a quarter about the vertical through the middle of the block, anticlockwise from
    above or clockwise. Its sides keep their textures as they were; its top and bottom turn theirs with it.
    """
    assert not any(e.get("rotation") or []), f"{e.get('name')} is rotated, which turning it would have to carry"

    def moved(point):
        x, y, z = point
        return [z, y, 16 - x] if anticlockwise else [16 - z, y, x]

    corners = [moved(e["from"]), moved(e["to"])]
    faces_to = ANTICLOCKWISE if anticlockwise else CLOCKWISE
    top_turn, bottom_turn = (270, 90) if anticlockwise else (90, 270)
    faces = {}
    for name, face in e["faces"].items():
        face = dict(face)
        if name in ("up", "down"):
            face["rotation"] = (face.get("rotation", 0) + (top_turn if name == "up" else bottom_turn)) % 360
        faces[faces_to[name]] = face
    return {
        **e,
        "from": [min(a, b) for a, b in zip(*corners)],
        "to": [max(a, b) for a, b in zip(*corners)],
        "origin": moved(e.get("origin", [8, 8, 8])),
        "faces": faces,
    }


def drawn_in(element):
    """The Java model [element] with any side lying on the block's own face drawn in by [OFF_THE_FACE]."""
    def inward(coordinate):
        return OFF_THE_FACE if coordinate == 0 else 16 - OFF_THE_FACE if coordinate == 16 else coordinate
    return {**element, "from": [inward(c) for c in element["from"]], "to": [inward(c) for c in element["to"]]}


def blockstate(block):
    """Both forms' of [block]: the housing turned along its pivot, and the pieces its renderer turns."""
    return {
        "multipart": housing_parts("faces", f"agesandtheart:block/{block}") + [
            piece("mirror", f"agesandtheart:block/{block}_mirror"),
            piece("left_focuser", f"agesandtheart:block/{block}_left_focuser"),
            piece("right_focuser", f"agesandtheart:block/{block}_right_focuser"),
        ]
    }


def write_block(block, housing, mirror, left, right):
    textures = {"0": TEXTURE, "particle": TEXTURE}

    def model(elements):
        return {"_comment": COMMENT, "textures": textures, "elements": elements}

    write(f"models/block/{block}.json", model(housing))
    write(f"models/block/{block}_mirror.json", model(mirror))
    write(f"models/block/{block}_left_focuser.json", model(left))
    write(f"models/block/{block}_right_focuser.json", model(right))
    write(f"models/item/{block}.json", {"parent": "minecraft:block/block", **model(housing + mirror + left + right)})
    write(f"blockstates/{block}.json", blockstate(block))
    write(f"blockstates/vertical_{block}.json", blockstate(block))
    on_its_side = {"type": "minecraft:model", "model": f"agesandtheart:item/{block}", "transformation": ON_ITS_SIDE}
    write(f"items/vertical_{block}.json", {"model": on_its_side})


def main():
    project = Project(sys.argv[1])

    def written(elements):
        return [drawn_in(project.element_of(e)) for e in elements]

    housing = project.written("housing") + project.written("handle")
    mirror = project.written("mirror")
    output = project.group("output")
    write_block(
        "astrite_merger", housing, mirror + written(output), written(project.group("input2")),
        written(project.group("input1")),
    )
    write_block(
        "astrite_splitter",
        housing,
        mirror + written(turned(e, anticlockwise=True) for e in project.group("input1")),
        written(turned(e, anticlockwise=False) for e in output),
        written(turned(e, anticlockwise=True) for e in output),
    )

    mirror_elements = project.group("mirror")
    everything_else = [e for e in project.project["elements"] if e not in mirror_elements]
    shared = project.pixels_of(mirror_elements) & project.pixels_of(everything_else)
    assert not shared, f"the mirror shares {len(shared)} pixels of the texture with other faces"
    silvered = project.textured_with_astrite(project.texture(), mirror_elements, lambda _: True, alpha=MIRROR_ALPHA)
    silvered.save(ASSETS / "textures/block/astrite_merger.png")
    print(f"{len(housing)} housing elements, {len(output)} in a focuser")


main()
