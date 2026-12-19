"""Vos 应用图标生成器。

设计依据（Apple HIG · App icons）：
  - 一个明确的核心概念、尽量少的形状，不为填满画布而堆元素；
  - 背景用简单的纯色/渐变，把注意力留给主体；
  - 不用文字堆信息（这里只用品牌首字母 V 做记忆点，HIG 允许 mnemonic）；
  - 避免细线和小细节，小尺寸下要仍然清晰。

同一套 108dp 坐标同时产出位图与矢量（自适应图标 / 单色主题图标），
位图用 SF Pro Bold 的真实字形，矢量用从同一字体抽取的轮廓，二者形状一致。
"""
import os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

SS = 8
SIZES = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}
FONT = 'assets/fonts/SF-Pro-Text-Bold.otf'

BG_TOP = (255, 255, 255)     # 白
BG_BOT = (240, 241, 246)     # #F0F1F6 极浅冷灰，给白底一点体积
FG_TOP = (10, 11, 16)        # 墨
FG_BOT = (35, 42, 58)        # 深藏青，尾端提亮一点，避免死黑

GLYPH_H = 56.0               # 字母高度（dp）
GLYPH_OPTICAL = 0.0          # 严格几何居中（之前的光学偏移在真机上看着偏）

# V 字形（SF Pro Text Bold, upem 2048, y 向上）
V_POINTS = [(553, 0), (925, 0), (1406, 1443), (1066, 1443),
            (748, 336), (730, 336), (411, 1443), (72, 1443)]
UPEM, V_YMAX = 2048, 1443

ADAPTIVE_VISIBLE = 72.0      # 自适应图标可见区（108 画布被裁到中间 72dp）

def v_svg_path():
    # 位图铺满 108 画布；自适应图标会被裁到中间 72dp，所以要按 72 反推等比缩小，
    # 否则在真机上字母会显得又大又挤（这是我们之前预览好看、装机难看的根因）
    s = (GLYPH_H * ADAPTIVE_VISIBLE / 108.0) / V_YMAX
    tx = (108.0 - (1406 - 72) * s) / 2.0 - 72 * s
    ty = 54.0 + (GLYPH_H * ADAPTIVE_VISIBLE / 108.0) / 2.0 + GLYPH_OPTICAL * ADAPTIVE_VISIBLE / 108.0          # V 底边的 y（向下坐标）
    pts = [(round(x * s + tx, 2), round(ty - y * s, 2)) for x, y in V_POINTS]
    d = 'M%s,%s' % pts[0]
    d += ' L%s,%s' % pts[1]
    d += ' L%s,%s' % pts[2]
    d += ' L%s,%s' % pts[3]
    d += ' L%s,%s' % pts[4]
    d += ' L%s,%s' % pts[5]
    d += ' L%s,%s' % pts[6]
    d += ' L%s,%s' % pts[7]
    return d + ' Z'

def render(size):
    W = size * SS
    k = W / 108.0
    im = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    bg = Image.new('RGBA', (W, W))
    d = ImageDraw.Draw(bg)
    for y in range(W):
        t = y / max(1, W - 1)
        d.line([(0, y), (W, y)], fill=tuple(int(BG_TOP[i] + (BG_BOT[i] - BG_TOP[i]) * t)
                                            for i in range(3)) + (255,))
    mask = Image.new('L', (W, W), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, W - 1, W - 1], radius=int(W * 0.225), fill=255)
    im.paste(bg, (0, 0), mask)

    # 字号按字形高度（cap height 1443/2048 em）反推，保证位图与矢量字母同高
    em = GLYPH_H * UPEM / V_YMAX
    font = ImageFont.truetype(FONT, int(em * k))
    l, t, r, b = d.textbbox((0, 0), 'V', font=font)
    x = (W - (r - l)) / 2.0 - l
    y = (W - (b - t)) / 2.0 - t + GLYPH_OPTICAL * k
    gly = Image.new('L', (W, W), 0)
    ImageDraw.Draw(gly).text((x, y), 'V', font=font, fill=255)
    grad = Image.new('RGBA', (W, W))
    gd = ImageDraw.Draw(grad)
    for yy in range(W):
        tt = yy / max(1, W - 1)
        gd.line([(0, yy), (W, yy)],
                fill=tuple(int(FG_TOP[i] + (FG_BOT[i] - FG_TOP[i]) * tt) for i in range(3)) + (255,))
    im.paste(grad, (0, 0), gly)
    return im.resize((size, size), Image.LANCZOS)

for name, size in SIZES.items():
    render(size).save('res/mipmap-%s/ic_launcher.png' % name, optimize=True)

os.makedirs('res/drawable', exist_ok=True)
open('res/drawable/ic_launcher_fg.xml', 'w').write(
'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:pathData="%s">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear"
                android:startX="0" android:startY="29"
                android:endX="0" android:endY="79"
                android:startColor="#FF0A0B10" android:endColor="#FF232A3A" />
        </aapt:attr>
    </path>
</vector>
''' % v_svg_path())
open('res/drawable/ic_launcher_fg_mono.xml', 'w').write(
'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#FFFFFFFF" android:pathData="%s" />
</vector>
''' % v_svg_path())
open('res/drawable/ic_launcher_bg.xml', 'w').write(
'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:pathData="M0,0 H108 V108 H0 Z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear"
                android:startX="0" android:startY="0"
                android:endX="0" android:endY="108"
                android:startColor="#FFFFFFFF" android:endColor="#FFF0F1F6" />
        </aapt:attr>
    </path>
</vector>
''')
os.makedirs('res/mipmap-anydpi-v26', exist_ok=True)
for fn in ('ic_launcher.xml', 'ic_launcher_round.xml'):
    open('res/mipmap-anydpi-v26/' + fn, 'w').write(
'''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_bg" />
    <foreground android:drawable="@drawable/ic_launcher_fg" />
    <monochrome android:drawable="@drawable/ic_launcher_fg_mono" />
</adaptive-icon>
''')
print('icon regenerated', v_svg_path())
