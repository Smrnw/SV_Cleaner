"""Renders the SV Cleaner icon and TV banner.

Usage: python -I tools/brand.py <res dir> [preview dir]
Writes drawable-nodpi/ic_launcher.png (512x512) and
drawable-xhdpi/banner.png (640x360, = 320x180 dp).
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

SS = 4  # supersampling
TOP = (18, 200, 140)      # emerald
BOTTOM = (22, 104, 214)   # blue
WHITE = (255, 255, 255, 255)


def gradient(w, h):
    img = Image.new("RGB", (w, h))
    px = img.load()
    for y in range(h):
        for x in range(w):
            t = min(1.0, max(0.0, (x / w * 0.45 + y / h * 0.55)))
            px[x, y] = tuple(round(a + (b - a) * t) for a, b in zip(TOP, BOTTOM))
    return img


def sparkle(d, cx, cy, r):
    """Four-point star with concave sides."""
    pts = []
    for i in range(16):
        a = math.pi / 8 * i - math.pi / 2
        k = 1.0 if i % 4 == 0 else (0.22 if i % 2 == 0 else 0.30)
        pts.append((cx + math.cos(a) * r * k, cy + math.sin(a) * r * k))
    d.polygon(pts, fill=WHITE)


def broom(size):
    """White broom with sparkles on a transparent square, supersampled."""
    s = size * SS
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    u = s / 100.0
    # Handle: from the top right down to the head, round ends.
    w = 7 * u
    x0, y0, x1, y1 = 74 * u, 14 * u, 47 * u, 52 * u
    d.line([(x0, y0), (x1, y1)], fill=WHITE, width=round(w))
    for x, y in ((x0, y0), (x1, y1)):
        d.ellipse([x - w / 2, y - w / 2, x + w / 2, y + w / 2], fill=WHITE)
    # Ferrule: a short band across the handle.
    ang = math.atan2(y1 - y0, x1 - x0)
    nx, ny = -math.sin(ang), math.cos(ang)
    def quad(cx, cy, along, across):
        ax, ay = math.cos(ang) * along, math.sin(ang) * along
        bx, by = nx * across, ny * across
        return [(cx - ax - bx, cy - ay - by), (cx + ax - bx, cy + ay - by),
                (cx + ax + bx, cy + ay + by), (cx - ax + bx, cy - ay + by)]
    d.polygon(quad(45 * u, 55 * u, 5 * u, 9.5 * u), fill=WHITE)
    # Bristles: a fan that widens away from the handle, with gaps.
    base_c = (40.5 * u, 61.5 * u)
    dir_x, dir_y = math.cos(ang), math.sin(ang)
    for i in range(-3, 4):
        off = i * 3.0 * u
        sx, sy = base_c[0] + nx * off, base_c[1] + ny * off
        spread = i * 0.13
        ex = sx + (dir_x * math.cos(spread) - dir_y * math.sin(spread)) * 24 * u
        ey = sy + (dir_y * math.cos(spread) + dir_x * math.sin(spread)) * 24 * u
        bw = 2.6 * u
        d.line([(sx, sy), (ex, ey)], fill=WHITE, width=round(bw))
        d.ellipse([ex - bw / 2, ey - bw / 2, ex + bw / 2, ey + bw / 2], fill=WHITE)
    # Sparkles: the "clean" signal.
    sparkle(d, 70 * u, 62 * u, 13 * u)
    sparkle(d, 83 * u, 44 * u, 6.5 * u)
    sparkle(d, 22 * u, 30 * u, 7 * u)
    return img.resize((size, size), Image.LANCZOS)


def shadowed(mark, blur, alpha=70, dy=4):
    sh = Image.new("RGBA", mark.size, (0, 0, 0, 0))
    sh.paste((0, 20, 50, alpha), mask=mark.split()[3])
    sh = sh.filter(ImageFilter.GaussianBlur(blur))
    out = Image.new("RGBA", mark.size, (0, 0, 0, 0))
    out.alpha_composite(sh, (0, dy))
    out.alpha_composite(mark)
    return out


def rounded_mask(w, h, r):
    m = Image.new("L", (w * SS, h * SS), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, w * SS - 1, h * SS - 1], r * SS, fill=255)
    return m.resize((w, h), Image.LANCZOS)


def icon(path):
    n = 512
    bg = gradient(n, n).convert("RGBA")
    mark = shadowed(broom(380), 8, dy=6)
    bg.alpha_composite(mark, ((n - 380) // 2, (n - 380) // 2 + 6))
    out = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    out.paste(bg, (0, 0), rounded_mask(n, n, 112))
    out.save(path)
    return out


def banner(path):
    w, h = 640, 360
    bg = gradient(w, h).convert("RGBA")
    mark = shadowed(broom(250), 6, dy=5)
    bg.alpha_composite(mark, (28, (h - 250) // 2))
    d = ImageDraw.Draw(bg)
    fonts = "C:/Windows/Fonts/"
    big = ImageFont.truetype(fonts + "segoeuib.ttf", 76)
    small = ImageFont.truetype(fonts + "segoeui.ttf", 76)
    x = 282
    sv_w = d.textlength("SV ", font=big)
    d.text((x, 108), "SV", font=big, fill=WHITE)
    d.text((x, 186), "Cleaner", font=small, fill=WHITE)
    _ = sv_w
    bg.save(path)
    return bg


if __name__ == "__main__":
    res = sys.argv[1]
    os.makedirs(os.path.join(res, "drawable-nodpi"), exist_ok=True)
    os.makedirs(os.path.join(res, "drawable-xhdpi"), exist_ok=True)
    i = icon(os.path.join(res, "drawable-nodpi", "ic_launcher.png"))
    b = banner(os.path.join(res, "drawable-xhdpi", "banner.png"))
    if len(sys.argv) > 2:
        sheet = Image.new("RGBA", (1240, 420), (22, 24, 28, 255))
        sheet.alpha_composite(b, (20, 30))
        sheet.alpha_composite(i.resize((300, 300), Image.LANCZOS), (700, 60))
        sheet.alpha_composite(i.resize((48, 48), Image.LANCZOS), (1060, 100))
        sheet.save(os.path.join(sys.argv[2], "brand_preview.png"))
    print("ok")
