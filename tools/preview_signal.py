#!/usr/bin/env python3
"""Three signal styles matching the reference: bars/5G, dual/WiFi, dual/5G."""
from PIL import Image, ImageDraw, ImageFont

W, H = 1216, 420
BG = (242, 242, 247, 255)
FG = (0, 0, 0, 255)
U = 4.2
FONT = "assets/fonts/SF-Pro-Text-Bold.otf"
FONT_REG = "assets/fonts/SF-Pro-Text-Semibold.otf"


def font(path, size):
    try:
        return ImageFont.truetype(path, int(size))
    except Exception:
        return ImageFont.load_default()


def tint(im, color):
    solid = Image.new("RGBA", im.size, color)
    solid.putalpha(im.getchannel("A"))
    return solid


def vivo_signal(img, x, cy, u, top_lv, bot_lv):
    w, h = 25.2 * u, 20.0 * u
    top = cy - h / 2
    a = tint(Image.open(f"assets/signal/vivo/vivo_signal_strength_{top_lv}.png").convert("RGBA"), FG)
    a = a.resize((int(w), int(h)), Image.LANCZOS)
    b = tint(Image.open(f"assets/signal/vivo/vivo_signal_strength_{bot_lv}.png").convert("RGBA"), FG)
    b = b.resize((int(w), int(h)), Image.LANCZOS)
    split = int(h * 32 / 58)
    base = a.copy()
    base.paste(b.crop((0, split, b.width, b.height)), (0, split))
    img.alpha_composite(base, (int(x), int(top)))


img = Image.new("RGBA", (W, H), BG)
d = ImageDraw.Draw(img)
rows = [
    ("单卡 + 5G", "single", 3, 0),
    ("双卡 + Wi-Fi", "dual_wifi", 4, 4),
    ("双卡 + 5G", "dual_5g", 4, 2),
]
for i, (label, mode, top_lv, bot_lv) in enumerate(rows):
    cy = 80 + i * 130
    d.text((48, cy), label, font=font(FONT_REG, 26), fill=(60, 62, 70, 255), anchor="lm")
    x = 470
    if mode == "single":
        sw, sh = 22.76 * U, 14.4 * U
        s = Image.open("assets/signal/sf/color/3.png").convert("RGBA")
        s = tint(s, FG).resize((int(sw), int(sh)), Image.LANCZOS)
        img.alpha_composite(s, (int(x), int(cy - sh / 2)))
        x += sw + 4 * U
    else:
        vivo_signal(img, x, cy, U, top_lv, bot_lv)
        x += 25.2 * U + 4 * U
    if mode.endswith("wifi"):
        ww, wh = 18.3 * U, 14.4 * U
        w = Image.open("assets/wifi/sf/color/3.png").convert("RGBA")
        w = tint(w, FG).resize((int(ww), int(wh)), Image.LANCZOS)
        img.alpha_composite(w, (int(x), int(cy - wh / 2)))
    else:
        d.text((x, cy), "5G", font=font(FONT, 14 * U), fill=FG, anchor="lm")

img.convert("RGB").save("preview-signal.png")
print("saved preview-signal.png", img.size)
