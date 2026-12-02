"""Generate the six local WeChat tab-bar icons at retina resolution.

Run once with ``python scripts/generate_tab_icons.py`` after changing the
palette or shapes. The generated PNGs are committed; Pillow is not needed by
the mini-program at runtime.
"""

from pathlib import Path

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "images"
SIZE = 81
SCALE = 4
INK = {False: "#6c8277", True: "#176f60"}


def point(value):
    return round(value * SIZE * SCALE / 24)


def box(coords):
    return tuple(point(value) for value in coords)


def line(draw, coords, color, width=1.8, joint="curve"):
    draw.line([box(pair) for pair in coords], fill=color, width=point(width), joint=joint)


def home(draw, active):
    color = INK[active]
    roof = [(3.5, 10.5), (12, 3.7), (20.5, 10.5)]
    if active:
        draw.polygon([box(p) for p in [*roof, (20.5, 20), (3.5, 20)]], fill=color)
        draw.rounded_rectangle(box((10, 13.5, 14, 20.7)), radius=point(0.5), fill=(0, 0, 0, 0))
    else:
        line(draw, roof, color, 1.9)
        line(draw, [(5.5, 9), (5.5, 20), (18.5, 20), (18.5, 9)], color, 1.9)
        line(draw, [(10, 20), (10, 14), (14, 14), (14, 20)], color, 1.9)


def publish(draw, active):
    color = INK[active]
    draw.rounded_rectangle(
        box((3.4, 3.4, 20.6, 20.6)), radius=point(4.4),
        fill=color if active else None,
        outline=None if active else color,
        width=point(1.9),
    )
    plus_color = "#ffffff" if active else color
    line(draw, [(12, 7.7), (12, 16.3)], plus_color, 2.1)
    line(draw, [(7.7, 12), (16.3, 12)], plus_color, 2.1)


def mine(draw, active):
    color = INK[active]
    draw.ellipse(
        box((8.2, 3.3, 15.8, 10.9)),
        fill=color if active else None,
        outline=None if active else color,
        width=point(1.9),
    )
    if active:
        draw.rounded_rectangle(box((3.8, 13, 20.2, 20.7)), radius=point(3.9), fill=color)
    else:
        draw.arc(box((3.8, 12.2, 20.2, 27.8)), 180, 360, fill=color, width=point(1.9))
        line(draw, [(3.8, 20), (20.2, 20)], color, 1.9)


def main():
    for name, painter in (("home", home), ("publish", publish), ("mine", mine)):
        for active in (False, True):
            image = Image.new("RGBA", (SIZE * SCALE, SIZE * SCALE), (0, 0, 0, 0))
            painter(ImageDraw.Draw(image), active)
            image = image.resize((SIZE, SIZE), Image.LANCZOS)
            assert image.getchannel("A").getbbox(), f"{name} icon is transparent"
            image.save(OUTPUT / f"{name}{'-active' if active else ''}.png")


if __name__ == "__main__":
    main()
