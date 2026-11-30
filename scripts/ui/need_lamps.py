#!/usr/bin/env python3
"""
The requirements panel's lamps (`client/ui/RequirementsPanel`), drawn from the shapes below.

    scripts/ui/need_lamps.py

Writes, under `textures/gui/sprites/need/`, each 12 by 12, a 10 by 10 shape with a pixel round it for its groove:

- `<need>.png`, the groove: the shape in vanilla's shadow grey, edged as a slot is, dark above and to the left and
  white below and to the right. Every lamp draws it.
- `<need>_fill.png`, the shape in white, which the panel tints with the need's colour while it is met.
- `<need>_glow.png`, the shape in white, opaque at its edge and fading inward, faintest where the shape is thin, which
  the panel tints and flickers while a near miss stands in for the need.
- `power_supercharged.png`, the bolt filled whole: electric blue, lit pale blue along its top and left edges.

Run it again whenever a shape changes.
"""
import math
import pathlib

from PIL import Image

SHAPES = {
    'power': [
        ".....####.",
        "....####..",
        "...####...",
        "..####....",
        ".########.",
        "..#######.",
        "....####..",
        "...####...",
        "..###.....",
        "..#.......",
    ],
    'heat': [
        ".....#....",
        "....##....",
        "....###.#.",
        "...#####..",
        "..######..",
        "..#######.",
        ".###.####.",
        ".##...###.",
        ".##...##..",
        "..#####...",
    ],
    'cold': [
        "....#.....",
        ".#..#..#..",
        "..#.#.#...",
        "...###....",
        "#########.",
        "...###....",
        "..#.#.#...",
        ".#..#..#..",
        "....#.....",
        "..........",
    ],
    'grindstone': [
        "...####...",
        ".########.",
        ".###..###.",
        "##..##..##",
        "##.####.##",
        "##.####.##",
        "##..##..##",
        ".###..###.",
        ".########.",
        "...####...",
    ],
    'water': [
        "....##....",
        "....##....",
        "...####...",
        "...####...",
        "..######..",
        ".########.",
        ".########.",
        ".########.",
        "..######..",
        "...####...",
    ],
    'light': [
        "....#.....",
        ".#..#..#..",
        "..#####...",
        "..#####...",
        "#########.",
        "..#####...",
        "..#####...",
        ".#..#..#..",
        "....#.....",
        "..........",
    ],
}

GROOVE = (85, 85, 85, 255)
SHADOW = (55, 55, 55, 255)
HIGHLIGHT = (255, 255, 255, 255)
WHITE = (255, 255, 255, 255)
SUPERCHARGED = (99, 129, 210, 255)
SUPERCHARGED_HIGHLIGHT = (190, 235, 255, 255)

# How strongly the edge of a near miss glows, and how fast that falls away inward, in pixels.
GLOW_AT_THE_EDGE = 0.8
GLOW_FALLS_OVER = 0.55
# How much of its glow a pixel keeps where the shape is at its thinnest.
THINNEST_KEEPS = 0.45

SIZE = 12
OUT = pathlib.Path(__file__).resolve().parents[2] / 'common/src/main/resources/assets/agesandtheart/textures/gui/sprites/need'


def inside_of(shape):
    n = len(shape)
    return lambda x, y: 0 <= x < n and 0 <= y < n and shape[y][x] == '#'


def blank():
    return Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))


def groove(shape):
    inside = inside_of(shape)
    image = blank()
    pixels = image.load()
    for y in range(-1, len(shape) + 1):
        for x in range(-1, len(shape) + 1):
            if inside(x, y):
                colour = GROOVE
            elif inside(x + 1, y) or inside(x, y + 1):
                colour = SHADOW
            elif inside(x - 1, y) or inside(x, y - 1):
                colour = HIGHLIGHT
            else:
                continue
            pixels[x + 1, y + 1] = colour
    return image


def filled(shape, colour_at):
    inside = inside_of(shape)
    image = blank()
    pixels = image.load()
    for y in range(len(shape)):
        for x in range(len(shape)):
            if inside(x, y):
                pixels[x + 1, y + 1] = colour_at(x, y)
    return image


def glow(shape):
    inside = inside_of(shape)
    n = len(shape)
    outside = [(x, y) for y in range(-1, n + 1) for x in range(-1, n + 1) if not inside(x, y)]
    depth = {(x, y): min(math.hypot(x - ox, y - oy) for ox, oy in outside) for y in range(n) for x in range(n) if inside(x, y)}

    def strength(x, y):
        room = max(depth.get((x + dx, y + dy), 0) for dx in (-1, 0, 1) for dy in (-1, 0, 1))
        falloff = math.exp(-(depth[(x, y)] - 1) / GLOW_FALLS_OVER)
        thinness = min(1.0, max(THINNEST_KEEPS, (room - 1) / 1.5))
        return round(255 * GLOW_AT_THE_EDGE * falloff * thinness)

    return filled(shape, lambda x, y: (255, 255, 255, strength(x, y)))


def supercharged(shape):
    inside = inside_of(shape)
    image = groove(shape)

    def lit(x, y):
        return SUPERCHARGED_HIGHLIGHT if not inside(x - 1, y) or not inside(x, y - 1) else SUPERCHARGED

    image.alpha_composite(filled(shape, lit))
    return image


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for need, shape in SHAPES.items():
        groove(shape).save(OUT / f'{need}.png')
        filled(shape, lambda x, y: WHITE).save(OUT / f'{need}_fill.png')
        glow(shape).save(OUT / f'{need}_glow.png')
    supercharged(SHAPES['power']).save(OUT / 'power_supercharged.png')


if __name__ == '__main__':
    main()
