#!/usr/bin/env python3
"""Alignment sheet: real preview strip + measured component boxes."""
from PIL import Image, ImageDraw, ImageFont

W, H = 1216, 300
BG = (242, 242, 247)
FONT = "assets/fonts/SF-Pro-Text-Semibold.otf"

img = Image.new("RGB", (W, H), BG)
img.paste(Image.open("preview-light.png").convert("RGB"), (0, 0))
d = ImageDraw.Draw(img, "RGBA")


def font(size):
    try:
        return ImageFont.truetype(FONT, size)
    except Exception:
        return ImageFont.load_default()


# shared centerline
y = 62
x = 0
while x < W:
    d.line([(x, y), (x + 7, y)], fill=(230, 60, 70, 160), width=1)
    x += 13

boxes = [
    (850, 40, 916, 81, (40, 150, 90), "66×41"),
    (941, 40, 994, 81, (40, 100, 210), "53×41"),
    (1019, 40, 1107, 82, (220, 130, 20), "89×42"),
]
for x0, y0, x1, y1, color, label in boxes:
    d.rectangle([x0, y0, x1, y1], outline=color, width=2)
    d.text(((x0 + x1) / 2, 24), label, font=font(17), fill=color, anchor="mm")

lines = [
    "Signal 66×41 · Wi-Fi 53×41 · Battery 89×42",
    "Signal–Wi-Fi gap ~18 px · Wi-Fi–battery gap ~16 px · right margin 109 px",
    "Battery shell 81×42 + nub 5×12 · SF Pro digits 28 px tall",
    "Red dashed line = shared centerline y≈62",
]
for i, line in enumerate(lines):
    d.text((48, 146 + i * 30), line, font=font(19), fill=(60, 62, 70))

img.save("preview-align.png")
print("saved preview-align.png", img.size)
