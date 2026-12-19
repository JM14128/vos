#!/usr/bin/env python3
"""Battery state sheet rendered with the same vector code as BarRenderer."""
from PIL import Image, ImageDraw, ImageFont
from ios_battery import draw_battery

W, H = 1200, 420
BG = (5, 6, 10, 255)
FONT = "assets/fonts/SF-Pro-Text-Semibold.otf"

STATES = [
    ("Normal", 80, (255, 255, 255), False),
    ("Low Power", 60, (255, 214, 10), False),
    ("Low Battery", 15, (255, 69, 58), False),
    ("Charging", 45, (52, 199, 89), True),
]


def font(size):
    try:
        return ImageFont.truetype(FONT, size)
    except Exception:
        return ImageFont.load_default()


img = Image.new("RGBA", (W, H), BG)
d = ImageDraw.Draw(img)

title = font(24)
d.text((W / 2, 34), "iOS battery · track + proportional fill + SF Pro digits",
       font=title, fill=(150, 152, 160, 255), anchor="mm")

cell_w = W // len(STATES)
u = 5.4
for i, (label, level, color, charging) in enumerate(STATES):
    bx = i * cell_w + cell_w / 2 - 32.4 * u / 2
    draw_battery(img, bx, 86, u, color, level, charging=charging,
                 low_power=(label in ("Low Power", "Low Battery")))
    cx = i * cell_w + cell_w / 2
    d.text((cx, 236), label, font=font(30), fill=(245, 245, 247, 255), anchor="mm")
    d.text((cx, 278), f"{level}%", font=font(24), fill=(140, 142, 150, 255), anchor="mm")

img.convert("RGB").save("preview-battery.png")
print("saved preview-battery.png", img.size)
