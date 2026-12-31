#!/usr/bin/env python3
"""Four seasons of the same home landscape (photo-header.jpg, Kamil
Szerlag via Pexels, credit unchanged): colour grading + light overlays
only, so spring/summer/autumn/winter are recognisably one place.
Run: python3 tools/make_season_photos.py"""
import os, random
from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

SRC = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main",
                   "assets", "photo-header.jpg")
OUT = os.path.dirname(SRC)


def grade(im, fn):
    px = im.load()
    w, h = im.size
    for y in range(h):
        for x in range(w):
            px[x, y] = fn(*px[x, y], y / h)
    return im


def clamp(v):
    return max(0, min(255, int(v)))


def spring(r, g, b, t):
    # fresh green: lift greens, cool the golden haze a little
    return clamp(r * 0.92), clamp(g * 1.12 + 8), clamp(b * 0.95 + 6)


def summer(r, g, b, t):
    # bright warm midday
    return clamp(r * 1.10 + 10), clamp(g * 1.06 + 8), clamp(b * 0.88)


def autumn(r, g, b, t):
    # greens turn orange/gold, browns deepen
    greenish = g > r and g > b
    if greenish:
        return clamp(r + (g - r) * 1.5 + 34), clamp(g * 0.78), clamp(b * 0.55)
    return clamp(r * 1.12 + 14), clamp(g * 0.92), clamp(b * 0.72)


def winter(r, g, b, t):
    # pale blue-grey, desaturated; ground (lower third) snowy bright
    lum = 0.299 * r + 0.587 * g + 0.114 * b
    r, g, b = (lum + (r - lum) * 0.35, lum + (g - lum) * 0.35,
               lum + (b - lum) * 0.45)
    snow = max(0.0, (t - 0.58) / 0.42) ** 1.5 * 0.55
    return (clamp(r * 0.94 + 18 + (235 - r) * snow),
            clamp(g * 0.99 + 24 + (240 - g) * snow),
            clamp(b * 1.12 + 34 + (248 - b) * snow))


def dots(im, n, colors, rmin, rmax, seed, ymax=1.0):
    rnd = random.Random(seed)
    layer = Image.new("RGBA", im.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    w, h = im.size
    for _ in range(n):
        x, y = rnd.uniform(0, w), rnd.uniform(0, h * ymax)
        r = rnd.uniform(rmin, rmax)
        c = rnd.choice(colors)
        d.ellipse([x - r, y - r, x + r, y + r], fill=c)
    return Image.alpha_composite(im.convert("RGBA"),
                                 layer.filter(ImageFilter.GaussianBlur(1.2))
                                 ).convert("RGB")


def main():
    base = Image.open(SRC).convert("RGB").resize((900, 600),
                                                  Image.LANCZOS)
    seasons = {
        "spring": lambda im: dots(
            ImageEnhance.Color(grade(im.copy(), spring)).enhance(1.15),
            260, [(255, 183, 213, 150), (255, 220, 235, 130),
                  (255, 255, 255, 110)], 2, 5, 11, ymax=0.55),
        "summer": lambda im: ImageEnhance.Brightness(
            ImageEnhance.Color(grade(im.copy(), summer)).enhance(1.12)
        ).enhance(1.06),
        "autumn": lambda im: dots(
            ImageEnhance.Color(grade(im.copy(), autumn)).enhance(1.10),
            200, [(217, 122, 22, 140), (166, 75, 42, 130),
                  (240, 180, 60, 120)], 2, 5, 23),
        "winter": lambda im: dots(
            grade(im.copy(), winter),
            420, [(255, 255, 255, 190), (235, 245, 255, 160)], 1.5, 4, 37),
    }
    for name, fn in seasons.items():
        out = os.path.join(OUT, f"photo-header-{name}.jpg")
        fn(base).save(out, quality=82)
        print(out, os.path.getsize(out))


if __name__ == "__main__":
    main()
