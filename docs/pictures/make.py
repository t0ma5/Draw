"""Makes phone.png for the README. Needs Pillow.

    python make.py <folder with the screenshots of ScreenTest>

The bars and panels are the real ones, from the screenshots that the tests make (the "reports" file of a build on GitHub).
What is on the canvas was drawn for the picture, with the lines and colors of the app.
"""
import math
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

here = Path(__file__).parent
shots = Path(sys.argv[1])
FONT = here.parent.parent / "app/src/main/res/font/montserrat_medium.ttf"

WHITE, GRAY, RED, ORANGE, YELLOW = "#FFFFFF", "#9E9E9E", "#E53935", "#FB8C00", "#FDD835"
GREEN, BLUE, TEAL = "#43A047", "#1E88E5", "#4DB6AC"
FINE = 3


class Canvas:
    def __init__(self, width, height):
        self.size = (width, height)
        self.image = Image.new("RGB", (width * FINE, height * FINE), "#000000")
        self.draw = ImageDraw.Draw(self.image)

    def path(self, points, color=WHITE, width=8):
        points = [(x * FINE, y * FINE) for x, y in points]
        radius = width * FINE / 2
        for (x, y), (to_x, to_y) in zip(points, points[1:] or points):
            steps = max(1, int(math.hypot(to_x - x, to_y - y) / 2))
            for step in range(steps + 1):
                at_x, at_y = x + (to_x - x) * step / steps, y + (to_y - y) * step / steps
                self.draw.ellipse((at_x - radius, at_y - radius, at_x + radius, at_y + radius), fill=color)

    # A smooth line through all points, like one that a finger draws
    def line(self, points, color=WHITE, width=8):
        ends = [points[0], *points, points[-1]]
        smooth = []
        for a, b, c, d in zip(ends, ends[1:], ends[2:], ends[3:]):
            for step in range(16):
                t = step / 16
                smooth.append(tuple(
                    0.5 * (2 * q + (r - p) * t + (2 * p - 5 * q + 4 * r - s) * t * t + (3 * q - p - 3 * r + s) * t ** 3)
                    for p, q, r, s in zip(a, b, c, d)))
        self.path([*smooth, points[-1]], color, width)

    def oval(self, x, y, across, down=None, color=WHITE, width=8, start=0, end=360):
        down = down or across
        self.path([(x + across * math.cos(math.radians(a)), y + down * math.sin(math.radians(a))) for a in range(start, end + 1, 3)], color, width)

    def box(self, x, y, to_x, to_y, color=WHITE, width=8):
        self.path([(x, y), (to_x, y), (to_x, to_y), (x, to_y), (x, y)], color, width)

    # The arrow of the app: the head is five times as long as the line is thick
    def arrow(self, x, y, to_x, to_y, color=WHITE, width=8):
        self.path([(x, y), (to_x, to_y)], color, width)
        angle, head = math.atan2(to_y - y, to_x - x), width * 5
        for side in (-math.pi / 6, math.pi / 6):
            self.path([(to_x - head * math.cos(angle + side), to_y - head * math.sin(angle + side)), (to_x, to_y)], color, width)

    def finished(self):
        return self.image.resize(self.size, Image.LANCZOS)


def night(height):
    c = Canvas(720, height)
    # Moon and stars
    c.oval(545, 215, 72, start=40, end=320)
    c.line([(600, 261), (556, 250), (532, 215), (556, 180), (600, 169)])
    for x, y in ((130, 150), (300, 95), (400, 260), (215, 300), (655, 390), (70, 400)):
        c.path([(x - 11, y), (x + 11, y)], width=5)
        c.path([(x, y - 11), (x, y + 11)], width=5)
    for x, y in ((220, 180), (455, 120), (330, 380), (640, 90), (120, 270)):
        c.path([(x, y)], width=8)
    # Mountains
    c.line([(28, 735), (95, 655), (150, 560), (205, 478), (232, 462), (262, 500), (318, 590), (362, 648)])
    c.line([(300, 624), (372, 520), (430, 430), (470, 398), (505, 432), (560, 530), (620, 610), (694, 716)])
    c.line([(178, 520), (205, 548), (226, 522), (250, 556), (282, 530)], width=5)
    c.line([(414, 455), (445, 492), (470, 460), (498, 500), (534, 480)], width=5)
    # Shore
    c.line([(24, 772), (150, 758), (300, 770), (450, 756), (590, 768), (698, 758)])
    # Trees
    for x, size in ((92, 1.0), (152, 0.72), (632, 0.9)):
        base = 764
        c.path([(x, base), (x, base - 150 * size)], width=6)
        for row in range(4):
            y, wide = base - (28 + row * 30) * size, (46 - row * 9) * size
            c.line([(x - wide, y + 10 * size), (x, y - 16 * size), (x + wide, y + 10 * size)], width=6)
    # Boat
    c.line([(300, 912), (318, 950), (360, 964), (430, 964), (468, 948), (486, 912), (392, 918), (300, 912)])
    c.path([(390, 912), (390, 800)])
    c.line([(398, 806), (440, 850), (466, 896), (398, 898)])
    c.line([(380, 822), (352, 862), (334, 896), (380, 898)])
    # Water
    for x, y, length in ((60, 860, 130), (540, 850, 120), (110, 990, 150), (520, 1000, 140), (300, 1050, 170), (40, 1120, 120), (510, 1140, 150)):
        c.line([(x + length * i / 6, y + (8 if i % 2 else -4)) for i in range(7)], width=5)
    return c.finished()


def flowers(height):
    c = Canvas(720, height)
    c.oval(590, 120, 48, color=YELLOW, width=9)
    for turn in range(0, 360, 45):
        a = math.radians(turn)
        c.path([(590 + 68 * math.cos(a), 120 + 68 * math.sin(a)), (590 + 92 * math.cos(a), 120 + 92 * math.sin(a))], YELLOW, 9)

    def flower(x, y, petal, color, middle, stem, count):
        c.line(stem, GREEN, 10)
        for turn in range(count):
            a = 2 * math.pi * turn / count - math.pi / 2
            side = 0.62 * math.pi / count * 2
            c.line([(x + 16 * math.cos(a), y + 16 * math.sin(a)),
                    (x + petal * 0.72 * math.cos(a - side), y + petal * 0.72 * math.sin(a - side)),
                    (x + petal * math.cos(a), y + petal * math.sin(a)),
                    (x + petal * 0.72 * math.cos(a + side), y + petal * 0.72 * math.sin(a + side)),
                    (x + 16 * math.cos(a), y + 16 * math.sin(a))], color, 9)
        c.oval(x, y, 15, color=middle, width=9)

    flower(200, 210, 88, RED, YELLOW, [(204, 300), (214, 400), (200, 500), (206, 610)], 6)
    flower(400, 290, 72, TEAL, ORANGE, [(402, 362), (394, 450), (408, 530), (398, 610)], 5)
    flower(560, 380, 58, BLUE, WHITE, [(560, 440), (568, 500), (556, 560), (562, 610)], 6)
    for x, y, way in ((206, 470, 1), (205, 540, -1), (400, 500, -1), (562, 540, 1)):
        c.line([(x, y), (x + 34 * way, y - 36), (x + 74 * way, y - 40), (x + 52 * way, y - 8), (x, y)], GREEN, 8)
    c.line([(30, 616), (150, 606), (300, 618), (460, 606), (600, 616), (694, 608)], GREEN, 10)
    return c.finished()


def shapes(height):
    c = Canvas(720, height)
    # A sketch of a plan: idea, then making it, then a check
    c.oval(360, 200, 125, color=YELLOW)
    c.oval(360, 180, 44, 46, YELLOW, start=-220, end=40)
    c.line([(326, 210), (342, 236), (344, 258)], YELLOW)
    c.line([(394, 210), (378, 236), (376, 258)], YELLOW)
    c.path([(344, 260), (376, 260)], YELLOW)
    c.path([(350, 278), (370, 278)], YELLOW)
    c.arrow(360, 350, 360, 458)
    c.box(170, 490, 550, 720)
    c.line([(225, 660), (262, 575), (292, 552), (300, 590), (286, 648), (312, 650), (352, 580), (376, 572), (374, 620), (392, 652), (420, 640)], TEAL, 10)
    c.path([(450, 565), (505, 565)], GRAY, 6)
    c.path([(450, 605), (505, 605)], GRAY, 6)
    c.path([(450, 645), (490, 645)], GRAY, 6)
    c.arrow(360, 745, 360, 853)
    c.oval(360, 1000, 118, color=GREEN)
    c.line([(306, 1002), (344, 1042), (420, 950)], GREEN, 12)
    # And back to the start
    c.line([(550, 610), (640, 560), (662, 400), (620, 260), (520, 210)], GRAY, 6)
    c.path([(548, 228), (516, 208), (550, 192)], GRAY, 6)
    return c.finished()


def shot(name):
    return Image.open(shots / f"{name}.png").convert("RGB")


def screen(name, art, bottom=1358):
    """The app with something on its canvas. Undo and share are bright, as they are when something was drawn."""
    app = shot(name)
    top = shot("line").crop((0, 0, 720, 122))
    if name == "light":
        # The same bar in the colors of the light theme
        top = top.convert("L").point(lambda v: max(0, min(255, round(250 - (v - 17) * (250 - 26) / (230 - 17))))).convert("RGB")
        ImageDraw.Draw(top).rectangle((0, 120, 720, 121), fill="#DCDCDC")
    app.paste(top, (0, 0))
    app.paste(art(bottom - 122), (0, 122))
    # The places of the clock and of the line for going home
    whole = Image.new("RGB", (720, 1480 + 60 + 44), app.getpixel((2, 2)))
    whole.paste(app, (0, 60))
    return whole


SCALE = 2
page = Image.new("RGB", (1760 * SCALE, 1200 * SCALE), "#E3E4DF")
phones = [
    ("A CANVAS WITHOUT EDGES", screen("line", night)),
    ("COLORS", screen("colors", flowers, 793)),
    ("SHAPES, LIGHT THEME", screen("light", shapes)),
]
width, frame = 452, 18
height = round(width * phones[0][1].height / 720)
places = [90 + 564 * at for at in range(3)]
top = 78

shadow = Image.new("L", page.size, 0)
for x in places:
    ImageDraw.Draw(shadow).rounded_rectangle([v * SCALE for v in (x - frame, top + 14, x + width + frame, top + height + 2 * frame + 8)], 62 * SCALE, fill=70)
page.paste("#000000", (0, 0), shadow.filter(ImageFilter.GaussianBlur(26 * SCALE)))

font = ImageFont.truetype(str(FONT), 22 * SCALE)
pen = ImageDraw.Draw(page)
for x, (name, picture) in zip(places, phones):
    pen.rounded_rectangle([v * SCALE for v in (x - frame, top - frame, x + width + frame, top + height + frame)], 62 * SCALE, fill="#000000")
    size = (width * SCALE, height * SCALE)
    corners = Image.new("L", size, 0)
    ImageDraw.Draw(corners).rounded_rectangle((0, 0, size[0] - 1, size[1] - 1), 44 * SCALE, fill=255)
    page.paste(picture.resize(size, Image.LANCZOS), (x * SCALE, top * SCALE), corners)
    spacing = 0.12 * 22 * SCALE
    long = sum(pen.textlength(letter, font) + spacing for letter in name) - spacing
    at = (x + width / 2) * SCALE - long / 2
    for letter in name:
        pen.text((at, (top + height + frame + 26) * SCALE), letter, "#1A1A1A", font)
        at += pen.textlength(letter, font) + spacing

page.resize((1760, 1200), Image.LANCZOS).save(here / "phone.png", optimize=True)
