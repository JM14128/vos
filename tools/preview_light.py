#!/usr/bin/env python3
"""Light-scene status bar preview, matching the user's ideal image."""
from PIL import Image, ImageDraw, ImageFont
from ios_battery import draw_battery

W, H = 1216, 120
U = 2.9
BG = (242, 242, 247, 255)
FG = (0, 0, 0, 255)
FONT_BOLD = "assets/fonts/SF-Pro-Text-Bold.otf"

img = Image.new("RGBA", (W, H), BG)
d = ImageDraw.Draw(img)
cy = H / 2 + 0.7 * U


def font(size):
    try:
        return ImageFont.truetype(FONT_BOLD, int(size))
    except Exception:
        return ImageFont.load_default()


# Time + location arrow (Apple SF Symbols location.fill, tinted black)
f = font(17 * U)
txt = "23:31"
bb = f.getbbox(txt)
tw0 = d.textlength(txt, font=f)
time_y = cy - (bb[3] - bb[1]) / 2 - bb[1]
layer = Image.new("RGBA", (int(tw0) + 8, H), (0, 0, 0, 0))
ImageDraw.Draw(layer).text((0, time_y), txt, font=f, fill=FG)
layer = layer.resize((int(layer.width * 1.046), H), Image.LANCZOS)
img.alpha_composite(layer, (int(36 * U), 0))
d = ImageDraw.Draw(img)
tw = tw0 * 1.046
acx = 36 * U + tw + 6 * U + 6.5 * U
loc = Image.open("assets/location/location.png").convert("RGBA").resize(
    (int(13 * U), int(13 * U)), Image.LANCZOS)
solid = Image.new("RGBA", loc.size, FG)
solid.putalpha(loc.getchannel("A"))
img.alpha_composite(solid, (int(acx - 6.5 * U), int(cy - 6.5 * U)))

# Battery: vector shell + fill + SF Pro cut-out digits.
bw, bh = 32.4 * U, 15.2 * U
bx, by = W - 36 * U - bw, cy - bh / 2
draw_battery(img, bx, by, U, (0, 0, 0), 100)

# Wi-Fi: Apple SF Symbols, black + light gray, full 3/3.
ww, wh = 18.3 * U, 14.4 * U
wx, wy = bx - 6.5 * U - ww, cy - wh / 2
wifi = Image.open("assets/wifi/sf/color/3.png").convert("RGBA").resize((int(ww), int(wh)), Image.LANCZOS)
img.alpha_composite(wifi, (int(wx), int(wy)))

# Single-SIM cellular icon: data is enabled, so it stays next to Wi-Fi.
cw, ch = 22.76 * U, 14.4 * U
sx = wx - 6.0 * U - cw
sig = Image.open("assets/signal/sf/color/3.png").convert("RGBA").resize(
    (int(cw), int(ch)), Image.LANCZOS)
img.alpha_composite(sig, (int(sx), int(cy - ch / 2)))

img.convert("RGB").save("preview-light.png")
print("saved preview-light.png", img.size)
