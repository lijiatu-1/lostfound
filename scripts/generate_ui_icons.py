"""Generate the mini-program's local line icons.

Run with ``python scripts/generate_ui_icons.py`` (Pillow 11.x, no network).
All artwork is drawn from a 24×24 Lucide/Feather-style grid with 2-unit
strokes, rounded caps and a transparent background. The generated PNGs are
committed so the mini-program never loads an online icon font or library.
"""

from pathlib import Path

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parents[1]
UI_DIR = ROOT / "images" / "icons"
TAB_SIZE = 81
UI_SIZE = 96
SUPERSAMPLE = 8
GRID = 24
STROKE = 2.0
COLORS = {
    "gray": "#6B708F",
    "purple": "#5B5BD6",
    "white": "#FFFFFF",
}

# Only the variants used by pages are emitted; this keeps the package small.
UI_ICONS = {
    "shield-check": ("purple", "white"),
    "clipboard-check": ("purple",),
    "file-text": ("purple",),
    "message-circle": ("purple", "white"),
    "bell": ("purple",),
    "user": ("purple",),
    "trash-2": ("purple",),
    "alert-circle": ("purple",),
    "clock": ("purple",),
    "search": ("purple",),
    "arrow-up-right": ("purple",),
    "plus": ("purple",),
    "image": ("purple",),
    "x": ("gray", "white"),
    "chevron-right": ("gray",),
    "sparkles": ("purple",),
}


class Canvas:
    def __init__(self, size):
        self.size = size
        self.scale = size * SUPERSAMPLE / GRID
        self.image = Image.new("RGBA", (size * SUPERSAMPLE, size * SUPERSAMPLE), (0, 0, 0, 0))
        self.draw = ImageDraw.Draw(self.image)

    def point(self, x, y):
        return (x * self.scale, y * self.scale)

    def box(self, values):
        return tuple(value * self.scale for value in values)

    def width(self, value=STROKE):
        return max(1, round(value * self.scale))

    def line(self, points, color, width=STROKE):
        pixels = [self.point(x, y) for x, y in points]
        self.draw.line(pixels, fill=color, width=self.width(width), joint="curve")
        radius = self.width(width) / 2
        for x, y in (pixels[0], pixels[-1]):
            self.draw.ellipse((x - radius, y - radius, x + radius, y + radius), fill=color)

    def circle(self, values, color, width=STROKE):
        self.draw.ellipse(self.box(values), outline=color, width=self.width(width))

    def arc(self, values, start, end, color, width=STROKE):
        self.draw.arc(self.box(values), start, end, fill=color, width=self.width(width))

    def rounded_rect(self, values, radius, color, width=STROKE):
        self.draw.rounded_rectangle(
            self.box(values), radius=radius * self.scale,
            outline=color, width=self.width(width),
        )

    def dot(self, x, y, radius, color):
        self.draw.ellipse(self.box((x - radius, y - radius, x + radius, y + radius)), fill=color)

    def save(self, path):
        image = self.image.resize((self.size, self.size), Image.LANCZOS)
        assert image.getchannel("A").getbbox(), f"{path.name} is transparent"
        image.save(path, "PNG")


def shield_check(canvas, color):
    canvas.line([
        (12, 2.5), (20, 5.5), (20, 11), (18, 16), (14, 20), (12, 21.5),
        (10, 20), (6, 16), (4, 11), (4, 5.5), (12, 2.5),
    ], color)
    canvas.line([(8.5, 11.8), (11, 14.3), (15.5, 9.8)], color)


def clipboard_check(canvas, color):
    canvas.rounded_rect((4, 5, 20, 21), 2, color)
    canvas.rounded_rect((8, 2.5, 16, 6.5), 1.2, color)
    canvas.line([(8.5, 13.5), (11, 16), (15.5, 11.5)], color)


def file_text(canvas, color):
    canvas.line([
        (14, 2.5), (6, 2.5), (4, 4.5), (4, 20), (20, 20),
        (20, 8.5), (14, 2.5), (14, 8.5), (20, 8.5),
    ], color)
    canvas.line([(8, 12.5), (16, 12.5)], color)
    canvas.line([(8, 16.5), (14, 16.5)], color)


def message_circle(canvas, color):
    canvas.circle((3, 3, 21, 21), color)
    canvas.line([(3.8, 18.7), (2.5, 22), (7, 20.5)], color)


def bell(canvas, color):
    canvas.arc((5.5, 3, 18.5, 16), 180, 360, color)
    canvas.line([(5.5, 9.5), (4, 17), (20, 17), (18.5, 9.5)], color)
    canvas.arc((9.5, 17.5, 14.5, 22.5), 0, 180, color)


def user(canvas, color):
    canvas.circle((8, 3, 16, 11), color)
    canvas.line([
        (19, 21), (19, 19), (18, 17), (16, 15.5),
        (8, 15.5), (6, 17), (5, 19), (5, 21),
    ], color)


def trash_two(canvas, color):
    canvas.line([(3.5, 6.5), (20.5, 6.5)], color)
    canvas.line([(9, 6.5), (9, 3.5), (15, 3.5), (15, 6.5)], color)
    canvas.line([(5.5, 6.5), (6.5, 20.5), (17.5, 20.5), (18.5, 6.5)], color)
    canvas.line([(10, 10.5), (10, 17.5)], color)
    canvas.line([(14, 10.5), (14, 17.5)], color)


def alert_circle(canvas, color):
    canvas.circle((3, 3, 21, 21), color)
    canvas.line([(12, 7.5), (12, 13)], color)
    canvas.dot(12, 17, 1.1, color)


def clock(canvas, color):
    canvas.circle((3, 3, 21, 21), color)
    canvas.line([(12, 6.5), (12, 12), (16, 14)], color)


def more_horizontal(canvas, color):
    for x in (5, 12, 19):
        canvas.dot(x, 12, 1.5, color)


def search(canvas, color):
    canvas.circle((4.5, 4.5, 16.5, 16.5), color)
    canvas.line([(16, 16), (20.5, 20.5)], color)


def arrow_up_right(canvas, color):
    canvas.line([(7, 17), (17, 7)], color)
    canvas.line([(7, 7), (17, 7), (17, 17)], color)


def plus(canvas, color):
    canvas.line([(12, 5), (12, 19)], color)
    canvas.line([(5, 12), (19, 12)], color)


def image_icon(canvas, color):
    canvas.rounded_rect((3, 3, 21, 21), 2, color)
    canvas.circle((7.5, 7.5, 11, 11), color)
    canvas.line([(20, 15), (15.5, 10.5), (5, 21)], color)


def x(canvas, color):
    canvas.line([(6, 6), (18, 18)], color)
    canvas.line([(18, 6), (6, 18)], color)


def chevron_right(canvas, color):
    canvas.line([(9, 5.5), (15.5, 12), (9, 18.5)], color)


def sparkles(canvas, color):
    canvas.line([
        (12, 3), (13.8, 8.2), (19, 10), (13.8, 11.8),
        (12, 17), (10.2, 11.8), (5, 10), (10.2, 8.2), (12, 3),
    ], color)
    canvas.line([(19, 4), (19, 7)], color)
    canvas.line([(17.5, 5.5), (20.5, 5.5)], color)


def compass(canvas, color):
    canvas.circle((3, 3, 21, 21), color)
    canvas.line([(16.2, 7.8), (14.1, 14.1), (7.8, 16.2), (9.9, 9.9), (16.2, 7.8)], color)


def plus_square(canvas, color):
    canvas.rounded_rect((3, 3, 21, 21), 3, color)
    canvas.line([(12, 7.5), (12, 16.5)], color)
    canvas.line([(7.5, 12), (16.5, 12)], color)


UI_PAINTERS = {
    "shield-check": shield_check,
    "clipboard-check": clipboard_check,
    "file-text": file_text,
    "message-circle": message_circle,
    "bell": bell,
    "user": user,
    "trash-2": trash_two,
    "alert-circle": alert_circle,
    "clock": clock,
    "more-horizontal": more_horizontal,
    "search": search,
    "arrow-up-right": arrow_up_right,
    "plus": plus,
    "image": image_icon,
    "x": x,
    "chevron-right": chevron_right,
    "sparkles": sparkles,
    "compass": compass,
    "plus-square": plus_square,
}

TAB_PAINTERS = {
    "home": compass,
    "publish": plus_square,
    "mine": user,
}


def main():
    UI_DIR.mkdir(parents=True, exist_ok=True)
    for name, variants in UI_ICONS.items():
        for variant in variants:
            canvas = Canvas(UI_SIZE)
            UI_PAINTERS[name](canvas, COLORS[variant])
            canvas.save(UI_DIR / f"{name}-{variant}.png")
    for name, painter in TAB_PAINTERS.items():
        for active, variant in ((False, "gray"), (True, "purple")):
            canvas = Canvas(TAB_SIZE)
            painter(canvas, COLORS[variant])
            suffix = "-active" if active else ""
            canvas.save(ROOT / "images" / f"{name}{suffix}.png")
    print(f"generated {sum(len(v) for v in UI_ICONS.values())} UI icons and 6 tab icons")


if __name__ == "__main__":
    main()
