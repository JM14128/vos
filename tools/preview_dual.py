#!/usr/bin/env python3
"""Right-cluster preview: iOS dual-SIM bars + dots, full Wi-Fi, 5G."""
from PIL import Image, ImageDraw, ImageFont
from ios_battery import draw_battery

W, H = 1216, 200
BG = (242, 242, 247, 255)
FG = (0, 0, 0, 255)
U = 2.9
FONT = "assets/fonts/SF-Pro-Text-Semibold.otf"


def font(size):
    try:
        return ImageFont.truetype(FONT, int(size))
    except Exception:
        return ImageFont.load_default()


def draw_cellular(d, x, cy, u, bars_level, dots_level):
    bar_w = 3.6 * u
    gap = 2.2 * u
    hs = [3.8 * u, 5.8 * u, 7.8 * u, 9.8 * u]
    bars_h = hs[3]
    row_gap = 1.2 * u
    dot_d = 2.9 * u
    top = cy - (bars_h + row_gap + dot_d) / 2
    bottom = top + bars_h
    for i in range(4):
        left = x + i * (bar_w + gap)
        c = FG if i < bars_level else (0, 0, 0, 77)
        d.rounded_rectangle([left, bottom - hs[i], left + bar_w, bottom],
                            radius=bar_w / 2, fill=c)
        dot = FG if i < dots_level else (0, 0, 0, 77)
        cx = left + bar_w / 2
        cy_dot = bottom + row_gap + dot_d / 2
        d.ellipse([cx - dot_d / 2, cy_dot - dot_d / 2,
                   cx + dot_d / 2, cy_dot + dot_d / 2], fill=dot)


img = Image.new("RGBA", (W, H), BG)
d = ImageDraw.Draw(img)
cy = 88

bw, bh = 32.4 * U, 15.2 * U
bx, by = W - 36.2 * U - bw, cy - bh / 2
draw_battery(img, bx, by, U, (0, 0, 0), 59)

ww, wh = 18.3 * U, 14.4 * U
wx, wy = bx - 7.7 * U - ww, cy - wh / 2
wifi = Image.open("assets/wifi/sf/color/3.png").convert("RGBA").resize(
    (int(ww), int(wh)), Image.LANCZOS)
img.alpha_composite(wifi, (int(wx), int(wy)))

cw = 21.0 * U
sx = wx - 8.7 * U - cw
draw_cellular(d, sx, cy, U, 4, 2)

# 5G label aligned with the data-SIM bars (top row).
f = font(11 * U)
label = "5G"
tw = d.textlength(label, font=f)
bb = f.getbbox(label)
ly = cy - (bb[3] - bb[1]) / 2 - bb[1]
d.text((sx - 6 * U - tw, ly), label, font=f, fill=FG)

f2 = font(18)
d.text((48, 145),
       "Dual SIM: SIM1 bars 4/4 · SIM2 dots 2/4 (independent) · Wi-Fi 3/3 · 5G",
       font=f2, fill=(60, 62, 70, 255))

img.convert("RGB").save("preview-dual.png")
print("saved preview-dual.png", img.size)
