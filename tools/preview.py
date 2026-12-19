#!/usr/bin/env python3
"""Renders preview.png with the same geometry as BarRenderer (PIL only)."""
from PIL import Image, ImageDraw, ImageFont, ImageFilter
from ios_battery import draw_battery

W, H = 1216, 640
FONT_SEMI = "assets/fonts/SF-Pro-Text-Semibold.otf"
FONT_BOLD = "assets/fonts/SF-Pro-Text-Bold.otf"


def font(path, size):
    try:
        return ImageFont.truetype(path, int(size))
    except Exception:
        return ImageFont.load_default()


img = Image.new("RGB", (W, H), "#05060A")
for cx, cy, r, col in [(180, 120, 420, (30, 55, 120)), (1040, 520, 460, (120, 50, 70)),
                       (700, 700, 420, (80, 40, 90))]:
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    for i in range(24, 0, -1):
        rr = r * i / 24
        a = int(7 * (1 - i / 26))
        ld.ellipse((cx - rr, cy - rr, cx + rr, cy + rr), fill=col + (a,))
    img = Image.alpha_composite(img.convert("RGBA"), layer).convert("RGB")

px, py, pw, ph = 238, 34, 740, 572
phone = Image.new("RGBA", (pw, ph), (0, 0, 0, 0))
pd = ImageDraw.Draw(phone)
for y in range(ph):
    t = y / (ph - 1)
    if t < 0.45:
        k = t / 0.45
        c = tuple(int(a + (b - a) * k) for a, b in zip((12, 23, 43), (43, 36, 80)))
    elif t < 0.78:
        k = (t - 0.45) / 0.33
        c = tuple(int(a + (b - a) * k) for a, b in zip((43, 36, 80), (122, 63, 99)))
    else:
        k = (t - 0.78) / 0.22
        c = tuple(int(a + (b - a) * k) for a, b in zip((122, 63, 99), (197, 122, 82)))
    pd.line((0, y, pw, y), fill=c)

for cx, cy, r, col in [(pw * 0.18, ph * 0.34, pw * 0.30, (89, 167, 255, 60)),
                       (pw * 0.86, ph * 0.18, pw * 0.26, (255, 138, 91, 55)),
                       (pw * 0.74, ph * 0.78, pw * 0.34, (255, 255, 255, 30))]:
    gl = Image.new("RGBA", (pw, ph), (0, 0, 0, 0))
    gd = ImageDraw.Draw(gl)
    for i in range(18, 0, -1):
        rr = r * i / 18
        a = int(col[3] * (1 - i / 19))
        gd.ellipse((cx - rr, cy - rr, cx + rr, cy + rr), fill=col[:3] + (a,))
    phone = Image.alpha_composite(phone, gl)
pd = ImageDraw.Draw(phone)

u = pw / 390.0
bar_h = 54 * u
bar_cy = bar_h / 2 + 0.7 * u

# system island placeholder: module does not draw or touch it
iw, ih = 116 * u, 34 * u
ix, iy = pw / 2 - iw / 2, 7 * u
pd.rounded_rectangle((ix, iy, ix + iw, iy + ih), radius=ih / 2, fill=(4, 5, 8, 255))
pd.ellipse((ix + iw - 23 * u, iy + ih / 2 - 6 * u, ix + iw - 11 * u, iy + ih / 2 + 6 * u),
           fill=(10, 18, 28, 255))
pd.ellipse((ix + iw - 20 * u, iy + ih / 2 - 4 * u, ix + iw - 14 * u, iy + ih / 2 + 2 * u),
           fill=(22, 55, 80, 255))

# right cluster
right = pw - 36 * u
bw, bh = 32.4 * u, 15.2 * u
bx, by = right - bw, bar_cy - bh / 2

# battery: vector shell + fill + SF Pro cut-out digits
draw_battery(phone, bx, by, u, (255, 255, 255), 100)
pd = ImageDraw.Draw(phone)

# wifi: Apple SF Symbols, white + gray, full 3/3
ww, wh = 18.3 * u, 14.4 * u
wx, wy = bx - 6.5 * u - ww, bar_cy - wh / 2
wifi = Image.open("assets/wifi/sf/white/3.png").convert("RGBA").resize(
    (int(ww), int(wh)), Image.LANCZOS)
phone.alpha_composite(wifi, (int(wx), int(wy)))

# single-SIM cellular icon: data enabled, next to Wi-Fi
cw = 22.76 * u
ch = 14.4 * u
cx0 = wx - 6.0 * u - cw
sig = Image.open("assets/signal/sf/white/3.png").convert("RGBA").resize(
    (int(cw), int(ch)), Image.LANCZOS)
phone.alpha_composite(sig, (int(cx0), int(bar_cy - ch / 2)))


# time + location arrow
ft = font(FONT_BOLD, 17 * u)
txt = "23:31"
bb = pd.textbbox((0, 0), txt, font=ft)
tw0 = pd.textlength(txt, font=ft)
ty = bar_cy - (bb[3] - bb[1]) / 2 - bb[1]
layer = Image.new("RGBA", (int(tw0) + 8, ph), (0, 0, 0, 0))
ImageDraw.Draw(layer).text((0, ty), txt, font=ft, fill=(255, 255, 255, 255))
layer = layer.resize((int(layer.width * 1.046), ph), Image.LANCZOS)
phone.alpha_composite(layer, (int(36 * u), 0))
pd = ImageDraw.Draw(phone)
tw = tw0 * 1.046
acx, acy = 36 * u + tw + 6 * u + 6.5 * u, bar_cy
loc = Image.open("assets/location/location.png").convert("RGBA").resize(
    (int(13 * u), int(13 * u)), Image.LANCZOS)
solid = Image.new("RGBA", loc.size, (255, 255, 255, 255))
solid.putalpha(loc.getchannel("A"))
phone.alpha_composite(solid, (int(acx - 6.5 * u), int(acy - 6.5 * u)))

# lock clock
fl = font(FONT_SEMI, 96 * u)
bb = pd.textbbox((0, 0), "9:41", font=fl)
clk_y = ph * 0.46
pd.text((pw / 2 - (bb[2] - bb[0]) / 2 - bb[0], clk_y), "9:41", font=fl,
        fill=(255, 255, 255, 255))
fd2 = font(FONT_SEMI, 14.5 * u)
bb2 = pd.textbbox((0, 0), "Wednesday, December 2", font=fd2)
pd.text((pw / 2 - (bb2[2] - bb2[0]) / 2 - bb2[0], ph - 76),
        "Wednesday, December 2", font=fd2, fill=(255, 255, 255, 215))
pd.rounded_rectangle((pw / 2 - 60 * u, ph - 12 * u, pw / 2 + 60 * u, ph - 8 * u),
                     radius=2 * u, fill=(255, 255, 255, 110))

mask = Image.new("L", (pw, ph), 0)
ImageDraw.Draw(mask).rounded_rectangle((0, 0, pw - 1, ph - 1), radius=56, fill=255)
phone.putalpha(mask)
sh = Image.new("RGBA", (W, H), (0, 0, 0, 0))
sd = ImageDraw.Draw(sh)
sd.rounded_rectangle((px - 10, py + 18, px + pw + 10, py + ph + 30), radius=64,
                     fill=(0, 0, 0, 150))
sh = sh.filter(ImageFilter.GaussianBlur(28))
img = Image.alpha_composite(img.convert("RGBA"), sh).convert("RGB")
img.paste(phone, (px, py), phone)
img.save("preview.png")
print("saved preview.png", img.size)
