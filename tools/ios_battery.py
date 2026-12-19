"""Vector iOS 16-style percentage battery, mirroring BarRenderer.drawBattery.

The shell is always solid; the number is punched out of it. Used by the
preview scripts so the PNG mockups and the APK share one design.
"""
from PIL import Image, ImageDraw, ImageFont

SS = 4  # supersampling for smooth edges
FONT_BOLD = "assets/fonts/SF-Pro-Text-Bold.otf"


def _bolt_points(cx, cy, size):
    h = size
    return [
        (cx + h * 0.14, cy - h * 0.52),
        (cx - h * 0.32, cy + h * 0.07),
        (cx - h * 0.02, cy + h * 0.07),
        (cx - h * 0.13, cy + h * 0.52),
        (cx + h * 0.33, cy - h * 0.10),
        (cx + h * 0.03, cy - h * 0.10),
    ]


def _cubic_points(p0, p1, p2, p3, n=12):
    pts = []
    for i in range(n + 1):
        t = i / n
        mt = 1 - t
        x = (mt ** 3) * p0[0] + 3 * (mt ** 2) * t * p1[0] + 3 * mt * (t ** 2) * p2[0] + (t ** 3) * p3[0]
        y = (mt ** 3) * p0[1] + 3 * (mt ** 2) * t * p1[1] + 3 * mt * (t ** 2) * p2[1] + (t ** 3) * p3[1]
        pts.append((x, y))
    return pts


def _text_layer(size, center, txt, font, color, scale_x, stroke_width=0):
    lay = Image.new("RGBA", size, (0, 0, 0, 0))
    ImageDraw.Draw(lay).text(center, txt, font=font, fill=color, anchor="mm",
                             stroke_width=stroke_width,
                             stroke_fill=color if stroke_width else None)
    if scale_x != 1.0:
        nw = max(1, int(round(size[0] * scale_x)))
        lay = lay.resize((nw, size[1]), Image.LANCZOS)
        canvas = Image.new("RGBA", size, (0, 0, 0, 0))
        canvas.alpha_composite(lay, ((size[0] - nw) // 2, 0))
        lay = canvas
    return lay


def draw_battery(img, x, y, u, color, level, charging=False,
                 font_path=FONT_BOLD, alpha=255, text_pt=12.9, text_stroke=0.3,
                 low_power=False):
    """Draw at pixel origin (x, y), where u = one iOS point in pixels."""
    level = max(0, min(100, int(level)))
    color = tuple(color[:3])

    body_w = 27.9 * u
    body_h = 14.48 * u
    # iOS vector proportions: body 85x45, gap 3, nub 5x13.
    nub_gap = body_w * 3 / 85
    nub_w = body_w * 5 / 85
    nub_h = body_h * 13 / 45

    pad = 2.0 * u
    body_ox = 0.7 * u
    tile_w = int(round((body_ox + body_w + nub_gap + nub_w + 2 * pad) * SS))
    tile_h = int(round((body_h + 2 * pad) * SS))
    tile = Image.new("RGBA", (tile_w, tile_h), (0, 0, 0, 0))
    d = ImageDraw.Draw(tile)

    bx0 = (pad + body_ox) * SS
    by0 = pad * SS
    bx1 = bx0 + body_w * SS
    by1 = by0 + body_h * SS

    if charging:
        # Native vivo charge style: translucent body, green level fill,
        # white percentage + white bolt (not cut-out).
        body_rgba = (255, 255, 255, 76)
        green = (52, 199, 89, 255)
        d.rounded_rectangle([bx0, by0, bx1, by1], radius=(body_h * SS / 2),
                            fill=body_rgba)
        fx1 = int(round(bx0 + body_w * level / 100.0 * SS))
        gl = Image.new("RGBA", tile.size, (0, 0, 0, 0))
        ImageDraw.Draw(gl).rounded_rectangle(
            [bx0, by0, bx1, by1], radius=(body_h * SS / 2), fill=green)
        mask = Image.new("L", tile.size, 0)
        ImageDraw.Draw(mask).rectangle([0, 0, fx1, tile.size[1]], fill=255)
        gl.putalpha(Image.composite(gl.getchannel("A"),
                                    Image.new("L", tile.size, 0), mask))
        tile.alpha_composite(gl)
        # nub
        nx0 = bx0 + (body_w + nub_gap) * SS
        ny0 = by0 + (body_h - nub_h) / 2.0 * SS
        sx = nub_w * SS / 5.0
        sy = nub_h * SS / 13.0
        pts = []
        for (px, py) in _cubic_points((0, 13), (2.761, 13), (5, 10.09), (5, 6.5)):
            pts.append((nx0 + px * sx, ny0 + py * sy))
        for (px, py) in _cubic_points((5, 6.5), (5, 2.91), (2.761, 0), (0, 0)):
            pts.append((nx0 + px * sx, ny0 + py * sy))
        d.polygon(pts, fill=body_rgba)
        # white digits
        f = ImageFont.truetype(font_path, int(round(12.9 * u * SS)))
        tc = (int(round(bx0 + body_w * 0.40 * SS)), int(round(by0 + body_h * SS / 2)))
        maxw = body_w * 0.52 * SS
        tw = d.textlength(str(level), font=f)
        if tw > maxw:
            f = ImageFont.truetype(font_path, max(1, int(round(f.size * maxw / tw))))
        d.text(tc, str(level), font=f, fill=(255, 255, 255, 255), anchor="mm",
               stroke_width=max(1, int(round(0.3 * u * SS))),
               stroke_fill=(255, 255, 255, 255))
        # white bolt
        bh = body_h * 0.52 * SS
        d.polygon(_bolt_points(bx0 + body_w * 0.80 * SS,
                               by0 + body_h * SS / 2, bh),
                  fill=(255, 255, 255, 255))
        tile = tile.resize((max(1, int(round(tile_w / SS))),
                            max(1, int(round(tile_h / SS)))), Image.LANCZOS)
        img.alpha_composite(tile, (int(round(x - pad)), int(round(y - pad))))
        return

    # Typography: 12.9pt, 0.94 squeeze, auto-fit.
    txt = str(level)
    font_px = max(1, int(round(text_pt * u * SS)))
    font = ImageFont.truetype(font_path, font_px)
    stroke_px = int(round(text_stroke * u * SS))
    text_cx = bx0 + body_w * SS / 2
    max_w = (body_w - 4.5 * u) * SS
    if charging:
        text_cx = bx0 + body_w * 0.63 * SS
        max_w = body_w * 0.60 * SS
    probe = ImageDraw.Draw(Image.new("L", (1, 1)))
    tw = probe.textlength(txt, font=font) * 0.94
    if tw > max_w:
        font_px = max(1, int(round(font_px * max_w / tw)))
        font = ImageFont.truetype(font_path, font_px)
    center = (int(round(text_cx)), int(round(by0 + body_h * SS / 2)))

    # iOS 17 style: translucent track + proportional fill, digits punched
    # through both so they show the real background.
    track_alpha = int(round(255 * 0.32 * alpha / 255))
    layer = Image.new("RGBA", tile.size, (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    ld.rounded_rectangle([bx0, by0, bx1, by1], radius=(body_h * SS / 2),
                         fill=color + (track_alpha,))
    if level > 0:
        fx1 = int(round(bx0 + body_w * level / 100.0 * SS))
        fl = Image.new("RGBA", tile.size, (0, 0, 0, 0))
        ImageDraw.Draw(fl).rounded_rectangle(
            [bx0, by0, bx1, by1], radius=(body_h * SS / 2), fill=color + (alpha,))
        mask = Image.new("L", tile.size, 0)
        ImageDraw.Draw(mask).rectangle([0, 0, fx1, tile.size[1]], fill=255)
        fl.putalpha(Image.composite(fl.getchannel("A"),
                                    Image.new("L", tile.size, 0), mask))
        layer.alpha_composite(fl)

    if low_power:
        lum = (0.299 * color[0] + 0.587 * color[1] + 0.114 * color[2]) / 255.0
        digit = (0, 0, 0, 255) if lum > 0.6 else (255, 255, 255, 255)
        tile.alpha_composite(layer)
        tile.alpha_composite(_text_layer(tile.size, center, txt, font, digit,
                                         0.94, stroke_px))
    else:
        punch = _text_layer(tile.size, center, txt, font, (255, 255, 255, 255),
                            0.94, stroke_px).getchannel("A")
        layer.putalpha(Image.composite(Image.new("L", tile.size, 0),
                                       layer.getchannel("A"), punch))
        tile.alpha_composite(layer)

    # Nub last: exact iOS D path (flat left, pointed right).
    nx0 = bx0 + (body_w + nub_gap) * SS
    ny0 = by0 + (body_h - nub_h) / 2.0 * SS
    sx = nub_w * SS / 5.0
    sy = nub_h * SS / 13.0
    pts = []
    for (px, py) in _cubic_points((0, 13), (2.761, 13), (5, 10.09), (5, 6.5)):
        pts.append((nx0 + px * sx, ny0 + py * sy))
    for (px, py) in _cubic_points((5, 6.5), (5, 2.91), (2.761, 0), (0, 0)):
        pts.append((nx0 + px * sx, ny0 + py * sy))
    nub_a = alpha if level >= 96 else int(round(255 * 0.32 * alpha / 255))
    d.polygon(pts, fill=color + (nub_a,))

    tile = tile.resize((max(1, int(round(tile_w / SS))),
                        max(1, int(round(tile_h / SS)))), Image.LANCZOS)
    img.alpha_composite(tile, (int(round(x - pad)), int(round(y - pad))))
