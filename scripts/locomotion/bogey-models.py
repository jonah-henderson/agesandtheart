"""Writes the placeholder bogey models into the locomotion assets: for each gauge one standing on its rails, one beside them and one hanging from them, each in
two parts: the plate fixed to the car, and the wheels and all they carry, which turn under it to follow the track.

Model space: 16 to a block, the track's line through the middle of the cell (x = 8) running along z, except wide track whose
line runs along the cell's east edge (x = 16), its partner beyond. Standing: the car is above (+y), rails' tops at y = 8.
Beside: the same, rotated by the blockstate, rails centred on the line so their face is half a rail above the middle.
Hanging: the car below (-y), rails centred on the line, wheels running on top of them.
"""
import json, sys, os

PX = 16
RAIL = 0.14 * PX              # a rail's thickness
MONORAIL = 0.3 * PX
GAPS = {'narrow': 0.76, 'standard': 1.0, 'wide': 2.0}
AXLES_AT = (4.0, 12.0)        # along z
WHEEL_HALF_LENGTH = 2.5
WHEEL_HEIGHT = 5.0
WHEEL_HALF_WIDTH = 1.0
FLANGE = 0.75

def box(frm, to, tex):
    faces = {f: {"texture": f"#{tex}"} for f in ("down", "up", "north", "south", "west", "east")}
    return {"from": [round(v, 3) for v in frm], "to": [round(v, 3) for v in to], "faces": faces}

def rail_middles(gauge):
    """The x of each rail's middle; for wide, only the rail on this block's side, its partner holding the other."""
    if gauge == 'one_rail':
        return [8.0]
    middle = (GAPS[gauge] * PX) / 2 + RAIL / 2
    if gauge == 'wide':
        return [16.0 - middle]
    return [8.0 - middle, 8.0 + middle]

def two_rail(gauge, top, hanging):
    """Elements for track of two rails whose faces toward the wheels are at y = top; hanging wheels run on top of them."""
    middles = rail_middles(gauge)
    inner_edges = [m + RAIL / 2 if m < 8 else m - RAIL / 2 for m in middles]
    elements = []
    wheel_bottom = top
    for middle, inner in zip(middles, inner_edges):
        inward = 1 if middle < 8 else -1
        for z in AXLES_AT:
            elements.append(box((middle - WHEEL_HALF_WIDTH, wheel_bottom, z - WHEEL_HALF_LENGTH),
                                (middle + WHEEL_HALF_WIDTH, wheel_bottom + WHEEL_HEIGHT, z + WHEEL_HALF_LENGTH), "wheel"))
            flange_x = sorted((inner, inner + inward * FLANGE))
            elements.append(box((flange_x[0], wheel_bottom - 1.5, z - WHEEL_HALF_LENGTH + 0.5),
                                (flange_x[1], wheel_bottom + WHEEL_HEIGHT - 0.5, z + WHEEL_HALF_LENGTH - 0.5), "wheel"))
    # Axles across, to the partner's side for wide track.
    axle_from = min(middles)
    axle_to = 16.0 if gauge == 'wide' else max(middles)
    for z in AXLES_AT:
        elements.append(box((axle_from, wheel_bottom + 2, z - 0.5), (axle_to, wheel_bottom + 3, z + 0.5), "frame"))
    frame_from = max(0.0, min(inner_edges) + 1) if gauge != 'wide' else max(0.0, inner_edges[0] + 1)
    frame_to = 16.0 if gauge == 'wide' else min(16.0, max(inner_edges) - 1)
    if hanging:
        # From the axles down between the rails to the plate the car hangs from.
        elements.append(box((frame_from, 2, 2), (frame_to, wheel_bottom + 3, 14), "frame"))
    else:
        elements.append(box((frame_from, wheel_bottom + 3, 2), (frame_to, 14, 14), "frame"))
    return elements

def one_rail(top, hanging):
    """Elements for a monorail whose face toward the running wheels is at y = top, guide wheels hugging its sides."""
    left, right = 8 - MONORAIL / 2, 8 + MONORAIL / 2
    beam_far = top - MONORAIL
    elements = []
    for z in AXLES_AT:
        elements.append(box((6.5, top, z - WHEEL_HALF_LENGTH), (9.5, top + WHEEL_HEIGHT, z + WHEEL_HALF_LENGTH), "wheel"))
        for side_from, side_to in ((left - 1.2, left), (right, right + 1.2)):
            elements.append(box((side_from, beam_far + 0.8, z - 2), (side_to, top - 0.8, z + 2), "wheel"))
    if hanging:
        elements.append(box((3, top + 3, 2), (13, 15, 14), "frame"))
        for arm_from, arm_to in ((3, left - 1.2), (right + 1.2, 13)):
            elements.append(box((arm_from, 2, 3), (arm_to, top + 3, 13), "frame"))
    else:
        for arm_from, arm_to in ((left - 2.2, left - 1.2), (right + 1.2, right + 2.2)):
            for z in AXLES_AT:
                elements.append(box((arm_from, beam_far + 0.8, z - 1), (arm_to, top + 3, z + 1), "frame"))
        elements.append(box((3, top + 3, 2), (13, 14, 14), "frame"))
    return elements

def plate(hanging):
    """The solid plate the car is fixed to."""
    return [box((0, 0, 0), (16, 2, 16), "frame") if hanging else box((0, 14, 0), (16, 16, 16), "frame")]

def model(gauge, kind, part):
    thickness = MONORAIL if gauge == 'one_rail' else RAIL
    if kind == 'standing':
        top = 8.0
    else:
        top = 8.0 + thickness / 2          # beside: the face of rails centred on the line; hanging: their top
    hanging = kind == 'hanging'
    wheels = one_rail(top, hanging) if gauge == 'one_rail' else two_rail(gauge, top, hanging)
    elements = plate(hanging) if part == 'plate' else wheels
    return {
        "_comment": f"The {part} of a placeholder {gauge.replace('_', ' ')} bogey {kind} {'from' if hanging else 'on' if kind == 'standing' else 'beside'} its rails, in the track's own cell; written by scripts/locomotion/bogey-models.py.",
        "textures": {"particle": "minecraft:block/iron_block", "frame": "minecraft:block/polished_blackstone", "wheel": "minecraft:block/iron_block"},
        "elements": elements,
    }

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
    ROOT, "locomotion/common/src/main/resources/assets/agesandtheart_locomotion/models/block")
for gauge in ('one_rail', 'narrow', 'standard', 'wide'):
    for kind, suffix in (('standing', ''), ('beside', '_beside'), ('hanging', '_hanging')):
        for part in ('plate', 'wheels'):
            with open(os.path.join(out, f"{gauge}_bogey{suffix}_{part}.json"), 'w') as f:
                f.write(json.dumps(model(gauge, kind, part), indent=2) + "\n")
