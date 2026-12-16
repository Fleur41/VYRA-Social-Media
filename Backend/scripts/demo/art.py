"""Original flat illustrations for demo content, drawn with Pillow, so the store screenshots use nothing anyone else
owns. Each scene takes a size and a seed and returns an RGB image."""

import math
import random

from PIL import Image, ImageDraw, ImageFilter

Color = tuple[int, int, int]


def _hex(value: str) -> Color:
    value = value.lstrip("#")
    return tuple(int(value[i : i + 2], 16) for i in (0, 2, 4))  # type: ignore[return-value]


def _mix(a: Color, b: Color, t: float) -> Color:
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b, strict=True))  # type: ignore[return-value]


def _sky(size: tuple[int, int], stops: list[str]) -> Image.Image:
    """A vertical gradient through the given colours."""
    w, h = size
    colors = [_hex(s) for s in stops]
    img = Image.new("RGB", size)
    draw = ImageDraw.Draw(img)
    for y in range(h):
        pos = y / (h - 1) * (len(colors) - 1)
        i = min(int(pos), len(colors) - 2)
        draw.line([(0, y), (w, y)], fill=_mix(colors[i], colors[i + 1], pos - i))
    return img


def _ridge(rng: random.Random, w: int, base: int, amp: int, roughness: int) -> list[tuple[int, int]]:
    """A mountain line across the width: a few summed sine waves."""
    waves = [
        (rng.uniform(0.6, 1.0) / (k + 1), rng.uniform(1, 3) * (k + 1), rng.uniform(0, 6.3)) for k in range(roughness)
    ]
    points = []
    for x in range(0, w + 8, 8):
        y = sum(a * math.sin(x / w * f * math.pi + p) for a, f, p in waves)
        points.append((x, round(base - y * amp)))
    return points


def _glow(img: Image.Image, center: tuple[int, int], radius: int, color: Color, strength: int = 140) -> None:
    layer = Image.new("RGB", img.size, color)
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).ellipse(
        [center[0] - radius, center[1] - radius, center[0] + radius, center[1] + radius], fill=strength
    )
    img.paste(layer, (0, 0), mask.filter(ImageFilter.GaussianBlur(radius // 2)))


def mountains(size: tuple[int, int], seed: int = 1, palette: str = "dusk") -> Image.Image:
    rng = random.Random(seed)
    w, h = size
    skies = {
        "dusk": (["#2b1055", "#7597de", "#ffb48f"], ["#5b3a8c", "#46307a", "#2f2160", "#1b1340"], "#ffe2b8"),
        "dawn": (["#0f2f5c", "#f28d77", "#ffd6a0"], ["#6b4a8f", "#4b3577", "#33255d", "#1d1640"], "#fff3d6"),
        "teal": (["#0b3d4f", "#2a9d8f", "#e9c46a"], ["#1f6f78", "#185a63", "#11444d", "#0a2c33"], "#fff1c1"),
    }
    stops, layers, sun = skies[palette]
    img = _sky(size, stops)
    sun_at = (round(w * rng.uniform(0.3, 0.7)), round(h * 0.52))
    _glow(img, sun_at, round(w * 0.3), _hex(sun), 110)
    draw = ImageDraw.Draw(img)
    r = round(w * 0.09)
    draw.ellipse([sun_at[0] - r, sun_at[1] - r, sun_at[0] + r, sun_at[1] + r], fill=_hex(sun))
    for i, color in enumerate(layers):
        base = round(h * (0.55 + i * 0.12))
        line = _ridge(rng, w, base, round(h * (0.1 - i * 0.015)), 4)
        draw.polygon([*line, (w, h), (0, h)], fill=_hex(color))
    return img


def savanna(size: tuple[int, int], seed: int = 2) -> Image.Image:
    """A sunset over grassland with flat-topped acacia trees."""
    rng = random.Random(seed)
    w, h = size
    img = _sky(size, ["#3d1c5c", "#c2416b", "#f6a04d", "#ffd27f"])
    ground = round(h * 0.72)
    sun_at = (round(w * 0.62), ground - round(h * 0.04))
    _glow(img, sun_at, round(w * 0.35), _hex("#ffe0a3"), 120)
    draw = ImageDraw.Draw(img)
    r = round(w * 0.16)
    draw.ellipse([sun_at[0] - r, sun_at[1] - r, sun_at[0] + r, sun_at[1] + r], fill=_hex("#ffdd9a"))
    dark = _hex("#2a1530")
    draw.polygon([*_ridge(rng, w, ground, round(h * 0.015), 3), (w, h), (0, h)], fill=dark)
    for x, scale in ((0.24, 1.0), (0.82, 0.6), (0.06, 0.45)):
        cx, s = round(w * x), w * 0.22 * scale
        top = ground - round(s * 1.15)
        draw.polygon(
            [
                (cx - s * 0.05, ground),
                (cx - s * 0.02, top + s * 0.2),
                (cx + s * 0.02, top + s * 0.2),
                (cx + s * 0.06, ground),
            ],
            fill=dark,
        )
        for dx, ln in ((-1, 0.35), (1, 0.4)):
            draw.line(
                [(cx, top + s * 0.5), (cx + dx * s * ln, top + s * 0.12)], fill=dark, width=max(3, round(s * 0.04))
            )
        draw.ellipse([cx - s * 0.75, top - s * 0.08, cx + s * 0.75, top + s * 0.2], fill=dark)
        draw.ellipse([cx - s * 0.5, top - s * 0.16, cx + s * 0.45, top + s * 0.08], fill=dark)
    for _ in range(5):
        bx, by = rng.uniform(0.15, 0.85) * w, rng.uniform(0.15, 0.4) * h
        span = w * rng.uniform(0.015, 0.03)
        draw.line(
            [(bx - span, by), (bx, by + span * 0.4), (bx + span, by)], fill=dark, width=max(2, w // 300), joint="curve"
        )
    return img


def ocean(size: tuple[int, int], seed: int = 3) -> Image.Image:
    rng = random.Random(seed)
    w, h = size
    img = _sky(size, ["#ff9a8b", "#ff6a88", "#ff99ac", "#fcd5ce"])
    horizon = round(h * 0.5)
    sun_at = (w // 2, horizon - round(h * 0.06))
    _glow(img, sun_at, round(w * 0.3), _hex("#fff0d9"), 120)
    draw = ImageDraw.Draw(img)
    r = round(w * 0.12)
    draw.ellipse([sun_at[0] - r, sun_at[1] - r, sun_at[0] + r, sun_at[1] + r], fill=_hex("#fff4e0"))
    sea = _sky((w, h - horizon), ["#6a4c93", "#2d3a6e", "#13203f"])
    img.paste(sea, (0, horizon))
    draw = ImageDraw.Draw(img)
    for i in range(26):
        y = horizon + round((h - horizon) * (i / 26) ** 1.4) + 6
        half = round(w * (0.04 + 0.22 * (1 - i / 26)) * rng.uniform(0.6, 1))
        draw.rounded_rectangle(
            [w // 2 - half, y, w // 2 + half, y + max(3, round(h * 0.004 * (1 + i / 8)))],
            radius=4,
            fill=_mix(_hex("#ffd6c9"), _hex("#6a4c93"), i / 30),
        )
    return img


def city(size: tuple[int, int], seed: int = 4) -> Image.Image:
    rng = random.Random(seed)
    w, h = size
    img = _sky(size, ["#0b0f2b", "#1d1b4f", "#5b2a86", "#d1478f"])
    draw = ImageDraw.Draw(img)
    for _ in range(90):
        x, y = rng.uniform(0, w), rng.uniform(0, h * 0.45)
        s = rng.choice((1, 1, 2, 3))
        draw.ellipse([x, y, x + s, y + s], fill=(255, 255, 255))
    moon = (round(w * 0.78), round(h * 0.16))
    _glow(img, moon, round(w * 0.14), _hex("#f8e9ff"), 90)
    draw = ImageDraw.Draw(img)
    r = round(w * 0.06)
    draw.ellipse([moon[0] - r, moon[1] - r, moon[0] + r, moon[1] + r], fill=_hex("#fbf1ff"))
    for layer, (color, lit, tall) in enumerate((("#2a1f5c", 0.25, 0.45), ("#160f36", 0.45, 0.32))):
        x = -rng.randint(0, 40)
        while x < w:
            bw = rng.randint(w // 14, w // 7)
            bh = round(h * rng.uniform(0.12, tall))
            top = h - bh - round(h * 0.02 * layer)
            draw.rectangle([x, top, x + bw, h], fill=_hex(color))
            for wy in range(top + 14, h - 10, 22):
                for wx in range(x + 8, x + bw - 10, 18):
                    if rng.random() < lit:
                        draw.rectangle(
                            [wx, wy, wx + 8, wy + 11], fill=_hex(rng.choice(("#ffd166", "#ffe8a3", "#ff9fd0")))
                        )
            x += bw + rng.randint(0, 12)
    return img


def dunes(size: tuple[int, int], seed: int = 5) -> Image.Image:
    rng = random.Random(seed)
    w, h = size
    img = _sky(size, ["#7ec8e3", "#b9e4f0", "#ffe9c7"])
    draw = ImageDraw.Draw(img)
    colors = ["#f2b880", "#e89a5d", "#d97b45", "#b85c33", "#8f4127"]
    for i, color in enumerate(colors):
        base = round(h * (0.45 + i * 0.12))
        draw.polygon([*_ridge(rng, w, base, round(h * 0.06), 2), (w, h), (0, h)], fill=_hex(color))
    return img


def forest(size: tuple[int, int], seed: int = 6) -> Image.Image:
    """Layers of pines fading into morning mist."""
    rng = random.Random(seed)
    w, h = size
    img = _sky(size, ["#c9e4de", "#e6f2ef", "#fdf6ec"])
    draw = ImageDraw.Draw(img)
    layers = ["#a8c5bb", "#7fa497", "#557f71", "#2f5a4d", "#16362d"]
    for i, color in enumerate(layers):
        base = h * (0.42 + i * 0.13)
        x = -rng.uniform(0, 40)
        while x < w + 40:
            tw = w * rng.uniform(0.05, 0.09) * (1 + i * 0.2)
            th = tw * rng.uniform(1.8, 2.6)
            draw.polygon([(x, base - th), (x - tw / 2, base), (x + tw / 2, base)], fill=_hex(color))
            x += tw * rng.uniform(1.0, 1.6)
        draw.rectangle([0, base - 2, w, h], fill=_hex(color))
        if i < len(layers) - 1:
            mist = Image.new("L", img.size, 0)
            ImageDraw.Draw(mist).rectangle([0, base - h * 0.04, w, base + h * 0.03], fill=110)
            img.paste(_hex("#f3faf7"), (0, 0), mist.filter(ImageFilter.GaussianBlur(h // 40)))
            draw = ImageDraw.Draw(img)
    return img


def blobs(
    size: tuple[int, int], seed: int = 7, palette: tuple[str, ...] = ("#7b2ff7", "#f107a3", "#00c2ff", "#ffb800")
) -> Image.Image:
    """Soft blurred colour shapes: abstract art, also used for avatars."""
    rng = random.Random(seed)
    w, h = size
    img = Image.new("RGB", size, _hex("#140c2e"))
    draw = ImageDraw.Draw(img)
    for _ in range(9):
        cx, cy = rng.uniform(0, w), rng.uniform(0, h)
        r = rng.uniform(0.2, 0.45) * min(w, h)
        draw.ellipse([cx - r, cy - r, cx + r, cy + r], fill=_hex(rng.choice(palette)))
    return img.filter(ImageFilter.GaussianBlur(min(w, h) // 9))


def coffee(size: tuple[int, int], seed: int = 8) -> Image.Image:
    """A flat-lay cup of coffee with latte art on a warm table."""
    rng = random.Random(seed)
    w, h = size
    img = Image.new("RGB", size, _hex("#e9d5c0"))
    draw = ImageDraw.Draw(img)
    for i in range(0, h, max(6, h // 60)):
        draw.line(
            [(0, i), (w, i + rng.randint(-8, 8))], fill=_mix(_hex("#e9d5c0"), _hex("#d8bea3"), rng.random()), width=2
        )
    cx, cy, r = w * 0.5, h * 0.48, min(w, h) * 0.3
    shadow = Image.new("L", size, 0)
    ImageDraw.Draw(shadow).ellipse(
        [cx - r * 1.35 + 30, cy - r * 1.35 + 40, cx + r * 1.35 + 30, cy + r * 1.35 + 40], fill=90
    )
    img.paste(_hex("#8a6a50"), (0, 0), shadow.filter(ImageFilter.GaussianBlur(40)))
    draw = ImageDraw.Draw(img)
    draw.ellipse([cx - r * 1.35, cy - r * 1.35, cx + r * 1.35, cy + r * 1.35], fill=_hex("#fbf7f2"))
    draw.ellipse(
        [cx + r * 0.95, cy - r * 0.25, cx + r * 1.65, cy + r * 0.25], outline=_hex("#fbf7f2"), width=round(r * 0.13)
    )
    draw.ellipse([cx - r * 1.05, cy - r * 1.05, cx + r * 1.05, cy + r * 1.05], fill=_hex("#f1e7dc"))
    draw.ellipse([cx - r, cy - r, cx + r, cy + r], fill=_hex("#7a4a2a"))
    foam = _hex("#f3e2c9")
    for k in range(5):
        s = r * (0.62 - k * 0.1)
        oy = cy + r * 0.25 - k * r * 0.13
        draw.ellipse([cx - s, oy - s * 0.75, cx + s, oy + s * 0.75], fill=foam if k % 2 == 0 else _hex("#9a6038"))
    draw.polygon(
        [(cx, cy + r * 0.55), (cx - r * 0.06, cy - r * 0.6), (cx + r * 0.06, cy - r * 0.6)], fill=_hex("#9a6038")
    )
    for lx, ly, lr, color in (
        (0.14, 0.15, 0.09, "#4f7942"),
        (0.86, 0.85, 0.07, "#c2703d"),
        (0.85, 0.12, 0.05, "#d9a441"),
    ):
        x, y, rr = w * lx, h * ly, min(w, h) * lr
        draw.ellipse([x - rr, y - rr * 0.55, x + rr, y + rr * 0.55], fill=_hex(color))
    return img


SCENES = {
    "mountains": mountains,
    "savanna": savanna,
    "ocean": ocean,
    "city": city,
    "dunes": dunes,
    "forest": forest,
    "blobs": blobs,
    "coffee": coffee,
}
