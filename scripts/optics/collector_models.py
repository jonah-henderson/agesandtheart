#!/usr/bin/env python3
"""
The sunlight collector's models, from Jonah's Blockbench project.

    scripts/optics/collector_models.py <path to sunlight_collector.bbmodel>

Writes `models/block/sunlight_collector.json` (the base and collar, which the world draws, the same whichever way it
faces),
`models/block/sunlight_collector_<piece>.json` for each piece its renderer turns (`SunlightCollectorRenderer`),
`models/item/sunlight_collector.json` (folded away, its leaves stowed) and `blockstates/sunlight_collector.json`; and,
once the project has a texture, `textures/block/sunlight_collector.png`. Until then each piece stands in a vanilla
texture of its own. The top faces of the centre and the leaves are always the astrite block's own texture, laid as a
block's top would be, centred. Run it again whenever the project changes.

The project's groups, modelled with the output on the north face and the dish posed facing the sun:

    base, collar                 the stand, which never moves
    output_focuser, mirror       the `focuser` piece, turned a quarter at a time to the output face
    neck                         the `neck` piece, turned about the vertical toward the sun, and sunk into the base
                                 at rest, its foot to the bottom of the block (the item is drawn so)
    centre                       the `centre` piece, the dish's storage, tilted toward the sun on top of the neck
    leaves                       the eight leaves around the centre, drawn from one `leaf` piece
    reference                    never written

The dish is drawn flat, and the renderer turns it with the neck and tilts it on its hinge; the centre may be posed
turned about any axis. Each leaf must be the south one, turned about the dish's normal to its own eighth of the circle, inclined,
and then turned with the centre; one leaf is written, flat and south, and the pose the renderer rebuilds from it is
checked against every one, so a leaf moved in Blockbench and not in `SunlightCollectorRenderer` is caught here. And
every pose the dish may take is checked to keep to the room `CollectorRoom` asks for: above the collector's own layer
beside it, so a conduit may stand against it, and inside the three by three columns, under three blocks up.
"""
import sys

import numpy as np

from housed_models import ASSETS, Project, comment, write

TEXTURE = "agesandtheart:block/sunlight_collector"
COMMENT = comment("collector_models.py")

# The vanilla texture each piece wears until the project has its own.
STAND_INS = {
    "base": "minecraft:block/polished_deepslate",
    "focuser": "minecraft:block/cut_copper",
    "mirror": "agesandtheart:block/astrite_block",
    "collar": "minecraft:block/iron_block",
    "neck": "minecraft:block/chiseled_copper",
    "centre": "minecraft:block/gold_block",
    "leaf": "minecraft:block/light_blue_concrete",
}

# What the centre's and the leaves' top faces always wear.
ASTRITE = "agesandtheart:block/astrite_block"

# What `SunlightCollectorRenderer` and `CollectorMotion` take the pose to be, in pixels and degrees.
DISH_PIVOT = (8, 29.93232, 8)
STEEPEST_TILT = 50
LEAF_INCLINE = 15
STOWED_SHIFT = 11.24106
FLAT_LIFT = 2.90008
NECK_SINK = 12
LEAF_STACKING = 0.1
UP = np.array([0, 1, 0])
LEAF_SLOTS = 8

TOLERANCE = 0.02


def rotation_x(degrees):
    c, s = np.cos(np.radians(degrees)), np.sin(np.radians(degrees))
    return np.array([[1, 0, 0], [0, c, -s], [0, s, c]])


def rotation_y(degrees):
    c, s = np.cos(np.radians(degrees)), np.sin(np.radians(degrees))
    return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])


def rotation_z(degrees):
    c, s = np.cos(np.radians(degrees)), np.sin(np.radians(degrees))
    return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])


def blockbench_rotation(e):
    """How Blockbench turns [e]: about z, then y, then x, outermost first."""
    x, y, z = e.get("rotation") or (0, 0, 0)
    return rotation_z(z) @ rotation_y(y) @ rotation_x(x)


def corners(e):
    f, t = e["from"], e["to"]
    return [np.array([a[0], b[1], c[2]]) for a in (f, t) for b in (f, t) for c in (f, t)]


def posed_corners(e, turn, about):
    return sorted(tuple(np.round(turn @ (p - about) + about, 2)) for p in corners(e))


def topped_with_astrite(element):
    """The Java model [element] with its top face the astrite block's, centred on it."""
    (x1, _, z1), (x2, _, z2) = element["from"], element["to"]
    width, depth = x2 - x1, z2 - z1
    assert width <= 16 and depth <= 16, "a top face wider than a block cannot wear one block's texture"
    left, top = (16 - width) / 2, (16 - depth) / 2
    up = {"uv": [left, top, left + width, top + depth], "texture": "#astrite"}
    return {**element, "faces": {**element["faces"], "up": up}}


def unrotated(e):
    return {**e, "rotation": [0, 0, 0]}


def same_pivot(e):
    return np.allclose(e["origin"], DISH_PIVOT, atol=TOLERANCE)


def the_centre(project):
    """The centre, and how it is posed turned."""
    centre = project.group("centre")
    assert len(centre) == 1, "the centre is one element"
    element = centre[0]
    assert same_pivot(element), (
        f"the centre turns about {element['origin']}; SunlightCollectorRenderer.DISH_PIVOT says {DISH_PIVOT}"
    )
    return element, blockbench_rotation(element)


def tilt_of(turn):
    return np.degrees(np.arccos(np.clip((turn @ UP)[1], -1, 1)))


def the_south_leaf(leaves, centre_turn):
    """The leaf posed in the south eighth: lying south of the pivot, and turned from the centre about x alone."""
    def lies_south(e):
        return (e["from"][2] + e["to"][2]) / 2 > DISH_PIVOT[2]

    def turned_from_the_centre(e):
        return centre_turn.T @ blockbench_rotation(e)

    def turned_about_x_alone(e):
        return np.allclose(turned_from_the_centre(e) @ [1, 0, 0], [1, 0, 0], atol=1e-3)

    south = [e for e in leaves if lies_south(e) and turned_about_x_alone(e)]
    assert len(south) == 1, f"one leaf posed south, turned from the centre about x alone (found {len(south)})"
    from_the_centre = turned_from_the_centre(south[0])
    incline = -np.degrees(np.arctan2(from_the_centre[2][1], from_the_centre[1][1]))
    assert abs(incline - LEAF_INCLINE) < TOLERANCE, (
        f"the south leaf is inclined {incline:.2f} degrees from the centre; CollectorMotion.LEAF_INCLINE says {LEAF_INCLINE}"
    )
    return south[0]


def check_flat_leaf_fits_the_centre(centre, south):
    """
    The renderer's stowed and flat leaf, as the project has them: drawn in until its outer edge meets the centre's, and
    up into the middle of the centre's thickness.
    """
    stowed_shift = south["to"][2] - centre["to"][2]
    flat_lift = (centre["from"][1] + centre["to"][1]) / 2 - (south["from"][1] + south["to"][1]) / 2
    assert abs(stowed_shift - STOWED_SHIFT) < TOLERANCE, (
        f"a stowed leaf is drawn in {stowed_shift:.5f}; SunlightCollectorRenderer.STOWED_SHIFT says {STOWED_SHIFT}"
    )
    assert abs(flat_lift - FLAT_LIFT) < TOLERANCE, (
        f"a flat leaf is drawn up {flat_lift:.5f}; SunlightCollectorRenderer.FLAT_LIFT says {FLAT_LIFT}"
    )


def points_through(element, steps=(13, 2, 25)):
    """Points through [element]'s box, flat, about the dish's pivot."""
    axes = [np.linspace(f, t, n) for f, t, n in zip(element["from"], element["to"], steps)]
    grid = np.stack(np.meshgrid(*axes, indexing="ij"), axis=-1).reshape(-1, 3)
    return grid - np.array(DISH_PIVOT)


def check_dish_keeps_to_its_room(centre, south):
    """
    Everywhere the dish may be, tracking or unfolding, stays in the room `CollectorRoom` asks for: inside the three by
    three columns about the collector and under three blocks up, and above the collector's own layer except over its own
    block, so that nothing standing beside it is reached.
    """
    pivot = np.array(DISH_PIVOT)
    leaf, plate = points_through(unrotated(south)), points_through(unrotated(centre), (8, 2, 8))
    stacked = (LEAF_SLOTS - 1) / 2 * LEAF_STACKING
    poses = []
    for yaw in np.arange(0, 360, 7.5):
        for tilt in np.arange(-STEEPEST_TILT, STEEPEST_TILT + 1, 5):
            dish = rotation_y(yaw) @ rotation_x(-tilt)
            poses.append(plate @ dish.T)
            poses += [leaf @ (dish @ rotation_y(slot * 45) @ rotation_x(-LEAF_INCLINE)).T for slot in range(LEAF_SLOTS)]
        turned = rotation_y(yaw)
        for swing in np.arange(0, 360, 15):
            for inclined in (0, 0.5, 1):
                for slid_out in (0.5, 1):
                    lifted = (1 - inclined) * (FLAT_LIFT + stacked)
                    moved = leaf + [0, lifted, -(1 - slid_out) * STOWED_SHIFT]
                    poses.append(moved @ (turned @ rotation_y(swing) @ rotation_x(-LEAF_INCLINE * inclined)).T)
    reached = np.concatenate(poses) + pivot
    beside = (reached[:, 0] < 0) | (reached[:, 0] > 16) | (reached[:, 2] < 0) | (reached[:, 2] > 16)
    lowest_beside = reached[beside, 1].min()
    assert lowest_beside >= 16, (
        f"the dish reaches down to {lowest_beside:.2f} pixels beside the collector, into its own layer, where a conduit "
        f"stands; raise it {16 - lowest_beside:.2f} pixels more"
    )
    assert reached[:, 1].max() <= 48, f"the dish reaches {reached[:, 1].max():.2f} pixels up, past three blocks"
    widest = max(-reached[:, [0, 2]].min(), reached[:, [0, 2]].max() - 16)
    assert widest <= 16, f"the dish reaches {widest:.2f} pixels out from the collector's block, past the next"
    return lowest_beside, reached[:, 1].max()


def check_neck_sinks_to_the_ground(project):
    """The neck sinks at rest until its foot meets the bottom of the block, as `SunlightCollectorRenderer` lowers it."""
    foot = min(e["from"][1] for e in project.group("neck"))
    assert abs(foot - NECK_SINK) < TOLERANCE, (
        f"the neck's foot stands {foot} pixels up; SunlightCollectorRenderer.NECK_SINK says {NECK_SINK}"
    )


def sunk_by_the_neck(element):
    """The Java model [element] lowered as the neck lowers it at rest."""
    def lowered(corner):
        return [corner[0], corner[1] - NECK_SINK, corner[2]]
    rotation = element.get("rotation")
    moved = {**element, "from": lowered(element["from"]), "to": lowered(element["to"])}
    if rotation:
        moved["rotation"] = {**rotation, "origin": lowered(rotation["origin"])}
    return moved


def check_leaves(leaves, south, centre_turn):
    """Every leaf is the south one in the pose the renderer rebuilds, and every eighth of the circle has one."""
    assert len(leaves) == LEAF_SLOTS, f"{LEAF_SLOTS} leaves (found {len(leaves)})"
    pivot = np.array(DISH_PIVOT)
    flat_south = unrotated(south)
    slots_filled = []
    for leaf in leaves:
        assert same_pivot(leaf), f"a leaf turns about {leaf['origin']}, not the dish's pivot {DISH_PIVOT}"
        posed = posed_corners(leaf, blockbench_rotation(leaf), pivot)

        def rebuilt(slot):
            turn = centre_turn @ rotation_y(slot * 360 / LEAF_SLOTS) @ rotation_x(-LEAF_INCLINE)
            return posed_corners(flat_south, turn, pivot)

        matching = [slot for slot in range(LEAF_SLOTS) if np.allclose(rebuilt(slot), posed, atol=TOLERANCE)]
        assert matching, (
            f"the leaf from {leaf['from']} turned {leaf.get('rotation')} is not the south leaf turned to an eighth, "
            f"inclined {LEAF_INCLINE} and turned with the centre, as SunlightCollectorRenderer draws it"
        )
        slots_filled.append(matching[0])
    assert sorted(slots_filled) == list(range(LEAF_SLOTS)), f"each eighth holds one leaf (holding {slots_filled})"


def main():
    project = Project(sys.argv[1])
    is_textured = bool(project.project["textures"])

    def written(group, key):
        return project.written(group, texture=f"#{key}", untextured_too=not is_textured)

    def flat_and_topped_with_astrite(element, key):
        written_flat = project.element_of(unrotated(element), texture=f"#{key}", untextured_too=not is_textured)
        return topped_with_astrite(written_flat)

    centre, centre_turn = the_centre(project)
    leaves = project.group("leaves")
    south = the_south_leaf(leaves, centre_turn)
    check_leaves(leaves, south, centre_turn)
    check_flat_leaf_fits_the_centre(centre, south)
    check_neck_sinks_to_the_ground(project)
    lowest_beside, highest = check_dish_keeps_to_its_room(centre, south)

    pieces = {
        "base": ({"base", "collar"}, written("base", "base") + written("collar", "collar")),
        "focuser": ({"focuser", "mirror"}, written("output_focuser", "focuser") + written("mirror", "mirror")),
        "neck": ({"neck"}, written("neck", "neck")),
        "centre": ({"centre", "astrite"}, [flat_and_topped_with_astrite(centre, "centre")]),
        "leaf": ({"leaf", "astrite"}, [flat_and_topped_with_astrite(south, "leaf")]),
    }

    def textures(keys):
        def texture_of(key):
            return ASTRITE if key == "astrite" else TEXTURE if is_textured else STAND_INS[key]

        named = {key: texture_of(key) for key in sorted(keys)}
        return {**named, "particle": TEXTURE if is_textured else STAND_INS["base"]}

    def model(keys, elements):
        return {"_comment": COMMENT, "textures": textures(keys), "elements": elements}

    for name, (keys, elements) in pieces.items():
        path = "models/block/sunlight_collector.json" if name == "base" else f"models/block/sunlight_collector_{name}.json"
        write(path, model(keys, elements))

    folded = ["base", "focuser", "neck", "centre"]
    sunk = {"neck", "centre"}
    item_keys = set().union(*(pieces[name][0] for name in folded))
    item_elements = [sunk_by_the_neck(e) if name in sunk else e for name in folded for e in pieces[name][1]]
    write("models/item/sunlight_collector.json", {"parent": "minecraft:block/block", **model(item_keys, item_elements)})

    def variant(name):
        return {"model": "agesandtheart:block/sunlight_collector" + ("" if name == "base" else f"_{name}")}

    write("blockstates/sunlight_collector.json", {"variants": {f"piece={name}": variant(name) for name in pieces}})

    if is_textured:
        project.texture().save(ASSETS / "textures/block/sunlight_collector.png")
    counts = ", ".join(f"{len(elements)} {name}" for name, (_, elements) in pieces.items())
    print(f"{counts}; {'textured' if is_textured else 'standing in vanilla textures'}")
    print(f"the dish reaches down to {lowest_beside:.2f} pixels beside the collector and up to {highest:.2f}")
    print(f"the dish is posed tilted {tilt_of(centre_turn):.1f} degrees; CollectorMotion.STEEPEST_TILT is {STEEPEST_TILT}")


main()
