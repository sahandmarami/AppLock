#!/usr/bin/env python3
"""Generate launcher icons (legacy + adaptive) and drawable vectors for AppLock."""
import math, os

from PIL import Image, ImageDraw

ROOT = "/home/z/my-project/AppLock/res"

GRAD_TOP = (99, 102, 241)   # indigo-400
GRAD_BOT = (55, 48, 163)    # indigo-700


def vertical_gradient(size, top, bot, radius_ratio=0.24):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    grad = Image.new("RGBA", (1, size))
    for y in range(size):
        t = y / max(1, size - 1)
        r = int(top[0] + (bot[0] - top[0]) * t)
        g = int(top[1] + (bot[1] - top[1]) * t)
        b = int(top[2] + (bot[2] - top[2]) * t)
        grad.putpixel((0, y), (r, g, b, 255))
    grad = grad.resize((size, size))
    mask = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(mask)
    rad = int(size * radius_ratio)
    d.rounded_rectangle([0, 0, size - 1, size - 1], radius=rad, fill=255)
    img.paste(grad, (0, 0), mask)
    return img


def draw_lock(img, scale, stroke_color=(255, 255, 255, 255)):
    """Draw a padlock centered on img; scale = body width as fraction of size."""
    size = img.size[0]
    d = ImageDraw.Draw(img)
    bw = size * scale                      # body width
    bh = bw * 0.78                         # body height
    cx = size / 2
    body_top = size * 0.5 - bh * 0.30
    body_bot = body_top + bh
    # shackle (ring arc), thickness ~ 11% of body width
    st = max(2, int(bw * 0.13))
    r = bw * 0.36
    scx = cx
    scy = body_top + 2                     # shackle center
    bbox = [scx - r, scy - r, scx + r, scy + r]
    d.arc(bbox, start=180, end=360, fill=stroke_color, width=st)
    # legs of the shackle down into the body
    leg_top = scy
    leg_bot = body_top + bh * 0.18
    d.line([scx - r, leg_top, scx - r, leg_bot], fill=stroke_color, width=st)
    d.line([scx + r, leg_top, scx + r, leg_bot], fill=stroke_color, width=st)
    # body
    bx0, by0 = cx - bw / 2, body_top
    bx1, by1 = cx + bw / 2, body_bot
    rad = bw * 0.18
    d.rounded_rectangle([bx0, by0, bx1, by1], radius=rad, fill=stroke_color)
    # keyhole (cut out with the bg-ish dark color of indigo-700)
    hole = (79, 70, 229, 255)
    kr = bw * 0.115
    ky = by0 + bh * 0.38
    d.ellipse([cx - kr, ky - kr, cx + kr, ky + kr], fill=hole)
    d.rounded_rectangle([cx - kr * 0.42, ky, cx + kr * 0.42, ky + bh * 0.30],
                        radius=kr * 0.4, fill=hole)
    return img


LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
FOREG  = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}

for dpi, px in LEGACY.items():
    out = os.path.join(ROOT, f"mipmap-{dpi}")
    os.makedirs(out, exist_ok=True)
    img = vertical_gradient(px, GRAD_TOP, GRAD_BOT)
    draw_lock(img, 0.52)
    img.save(os.path.join(out, "ic_launcher.png"))
    print("ic_launcher", dpi, px)

for dpi, px in FOREG.items():
    out = os.path.join(ROOT, f"mipmap-{dpi}")
    os.makedirs(out, exist_ok=True)
    # transparent foreground; lock must fit the 66% safe circle -> ~46% width
    img = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    draw_lock(img, 0.46)
    img.save(os.path.join(out, "ic_launcher_foreground.png"))
    print("foreground", dpi, px)


# ---- fingerprint vector: concentric arcs around (12,12) ----
def pt(cx, cy, r, deg):
    a = math.radians(deg)
    return f"{cx + r * math.cos(a):.2f},{cy + r * math.sin(a):.2f}"


def arc(cx, cy, r, a0, a1, color, w=1.5):
    large = 1 if (a1 - a0) % 360 > 180 else 0
    d = (f"M{pt(cx, cy, r, a0)} A{r},{r} 0 {large} 1 {pt(cx, cy, r, a1)}")
    return (f'    <path android:strokeColor="{color}" android:strokeWidth="{w}" '
            f'android:strokeLineCap="round" android:fillColor="#00000000" '
            f'android:pathData="{d}"/>')


COLOR = "@color/lock_accent"
paths = [
    arc(12, 12, 9.0, 170, 350, COLOR, 1.6),
    arc(12, 12, 7.0, 10, 190, COLOR, 1.5),
    arc(12, 12, 5.0, 190, 340, COLOR, 1.4),
    arc(12, 12, 3.0, 20, 175, COLOR, 1.3),
    '    <path android:fillColor="%s" android:pathData="M12,12 m-0.9,0 a0.9,0.9 0 1,0 1.8,0 a0.9,0.9 0 1,0 -1.8,0"/>' % COLOR,
]
vec = ('<?xml version="1.0" encoding="utf-8"?>\n'
       '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
       '    android:width="32dp" android:height="32dp"\n'
       '    android:viewportWidth="24" android:viewportHeight="24">\n'
       + "\n".join(paths) + "\n</vector>\n")
with open(os.path.join(ROOT, "drawable", "ic_fingerprint.xml"), "w") as f:
    f.write(vec)
print("ic_fingerprint.xml")

print("DONE")
