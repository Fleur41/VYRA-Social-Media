"""Play Store graphics: captioned phone screenshots, the 512 px icon and the 1024 × 500 feature graphic.

    python scripts/demo/store_art.py --shots <folder of raw screenshots> --font Roboto-Regular.ttf --out <folder>

The raw screenshots are 1080 × 1920 captures named as in CAPTIONS (home.png, reels.png, …); how to take them is in
docs/PLAY_RELEASE.md. The font is Roboto (Apache 2.0), the font the app itself uses; copy it from any Android
device or emulator: adb pull /system/fonts/Roboto-Regular.ttf
"""

import argparse
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

sys.path.insert(0, str(Path(__file__).parent))
from art import SCENES  # noqa: E402

NIGHT = (5, 7, 26)
SIZE = (1080, 1920)

# Order is the order on the store page: the first two or three are what most people see.
CAPTIONS = {
    "home": ("Share your world", "Shiriki dunia yako"),
    "reels": ("Watch and make reels", "Tazama na utengeneze reels"),
    "thread": ("Chat and call for free", "Gumzo na simu bila malipo"),
    "story": ("Stories that last a day", "Hadithi zinazodumu siku moja"),
    "explore": ("Discover what you love", "Gundua unachopenda"),
    "profile": ("Your profile, your highlights", "Wasifu wako, vivutio vyako"),
    "auri": ("AURI, your AI companion", "AURI, mwenzi wako wa AI"),
    "notifications": ("Never miss a moment", "Usikose tukio lolote"),
}


def font(path: str, size: int, weight: int) -> ImageFont.FreeTypeFont:
    f = ImageFont.truetype(path, size)
    try:
        axes = f.get_variation_axes()
        f.set_variation_by_axes([weight if a["name"] == b"Weight" else a["default"] for a in axes])
    except OSError:
        pass  # not a variable font: use it as it is
    return f


def gradient(size, top, bottom) -> Image.Image:
    img = Image.new("RGB", size)
    draw = ImageDraw.Draw(img)
    for y in range(size[1]):
        t = y / (size[1] - 1)
        draw.line([(0, y), (size[0], y)], fill=tuple(round(a + (b - a) * t) for a, b in zip(top, bottom, strict=True)))
    return img


def glow(img: Image.Image, center, radius: int, color, strength: int) -> None:
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).ellipse(
        [center[0] - radius, center[1] - radius, center[0] + radius, center[1] + radius], fill=strength
    )
    img.paste(color, (0, 0), mask.filter(ImageFilter.GaussianBlur(radius // 2)))


def rounded(img: Image.Image, radius: int) -> Image.Image:
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, img.size[0] - 1, img.size[1] - 1], radius, fill=255)
    out = img.convert("RGBA")
    out.putalpha(mask)
    return out


def background(size) -> Image.Image:
    img = gradient(size, (38, 14, 96), NIGHT)
    glow(img, (round(size[0] * 0.15), round(size[1] * 0.08)), round(size[0] * 0.5), (209, 61, 255), 70)
    glow(img, (round(size[0] * 0.9), round(size[1] * 0.35)), round(size[0] * 0.45), (58, 31, 200), 90)
    return img


def wrap(draw: ImageDraw.ImageDraw, text: str, f, width: int) -> list[str]:
    lines, line = [], ""
    for word in text.split():
        trial = f"{line} {word}".strip()
        if draw.textlength(trial, font=f) <= width or not line:
            line = trial
        else:
            lines.append(line)
            line = word
    return [*lines, line]


def framed(shot: Image.Image, caption: str, font_path: str) -> Image.Image:
    img = background(SIZE)
    draw = ImageDraw.Draw(img)
    f = font(font_path, 78, 800)
    y = 120
    for line in wrap(draw, caption, f, SIZE[0] - 140):
        draw.text((SIZE[0] // 2, y), line, font=f, fill="white", anchor="mt")
        y += 96
    phone_w = 800
    phone = shot.convert("RGB").resize((phone_w, round(shot.height * phone_w / shot.width)), Image.LANCZOS)
    top = max(y + 50, 380)
    x = (SIZE[0] - phone_w) // 2
    shadow = Image.new("L", SIZE, 0)
    ImageDraw.Draw(shadow).rounded_rectangle([x - 6, top + 24, x + phone_w + 6, top + phone.height + 40], 60, fill=170)
    img.paste((0, 0, 0), (0, 0), shadow.filter(ImageFilter.GaussianBlur(30)))
    bezel = 14
    ImageDraw.Draw(img).rounded_rectangle(
        [x - bezel, top - bezel, x + phone_w + bezel, top + phone.height + bezel],
        62,
        fill=(20, 22, 44),
        outline=(70, 60, 130),
        width=3,
    )
    img.paste(rounded(phone, 48), (x, top), rounded(phone, 48))
    return img


def _quad(p0, p1, p2, steps=16):
    return [
        (
            (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
            (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1],
        )
        for t in (i / steps for i in range(1, steps + 1))
    ]


# The launcher icon's two strokes (app/src/main/res/drawable/ic_launcher_foreground.xml), in its 506 × 315 space.
LEFT = [(5, 5), (103, 5), *_quad((103, 5), (141, 5), (161, 38)), (255, 181), (190, 290)]
RIGHT = [
    (190, 290),
    (348, 38),
    *_quad((348, 38), (368, 5), (403, 5)),
    (506, 5),
    (333, 278),
    *_quad((333, 278), (310, 315), (258, 315)),
    *_quad((258, 315), (208, 315), (190, 290)),
]


def _linear(size, start, end, c0, c1) -> Image.Image:
    """A linear gradient from start (colour c0) to end (colour c1), drawn small and scaled up."""
    w, h = size
    small = (max(2, w // 4), max(2, h // 4))
    img = Image.new("RGB", small)
    px = img.load()
    dx, dy = end[0] - start[0], end[1] - start[1]
    length = dx * dx + dy * dy
    for y in range(small[1]):
        for x in range(small[0]):
            X, Y = x * w / small[0], y * h / small[1]
            t = min(1, max(0, ((X - start[0]) * dx + (Y - start[1]) * dy) / length))
            px[x, y] = tuple(round(a + (b - a) * t) for a, b in zip(c0, c1, strict=True))
    return img.resize(size, Image.BILINEAR)


def logo(width: int) -> Image.Image:
    """The V mark, width pixels wide, on a transparent background."""
    s = width / 511
    size = (width, round(320 * s))
    out = Image.new("RGBA", size, (0, 0, 0, 0))
    for shape, start, end, c0, c1 in (
        (LEFT, (20, 5), (235, 250), (0xD1, 0x3D, 0xFF), (0x3A, 0x1F, 0xC8)),
        (RIGHT, (230, 315), (470, 5), (0xA0, 0x4B, 0xFF), (0x6A, 0x3D, 0xFB)),
    ):
        fill = _linear(size, (start[0] * s, start[1] * s), (end[0] * s, end[1] * s), c0, c1)
        mask = Image.new("L", (size[0] * 4, size[1] * 4), 0)
        ImageDraw.Draw(mask).polygon([(x * s * 4, y * s * 4) for x, y in shape], fill=255)
        out.paste(fill, (0, 0), mask.resize(size, Image.LANCZOS))
    return out


def icon() -> Image.Image:
    """512 × 512, full square: Play rounds the corners itself."""
    img = Image.new("RGB", (512, 512), NIGHT)
    mark = logo(300)
    img.paste(mark, ((512 - mark.width) // 2, (512 - mark.height) // 2 + 6), mark)
    return img


def feature(font_path: str) -> Image.Image:
    size = (1024, 500)
    img = background(size)
    mark = logo(170)
    img.paste(mark, (70, 120), mark)
    draw = ImageDraw.Draw(img)
    draw.text((70, 255), "VYRA", font=font(font_path, 112, 900), fill="white")
    draw.text((74, 385), "Your world. Your people. Your vibe.", font=font(font_path, 30, 500), fill=(214, 208, 255))
    for i, (scene, seed, angle) in enumerate((("ocean", 16, 8), ("savanna", 18, -4), ("city", 14, 6))):
        card = rounded(SCENES[scene]((520, 680), seed), 56).rotate(angle, expand=True, resample=Image.BICUBIC)
        card = card.resize((card.width // 2, card.height // 2), Image.LANCZOS)  # drawn twice as big for smooth edges
        img.paste(card, (560 + i * 135, 70 + (i % 2) * 40), card)
    return img


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--shots", required=True, type=Path)
    parser.add_argument("--font", required=True)
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    for language, index in (("en", 0), ("sw", 1)):
        folder = args.out / f"phone-{language}"
        folder.mkdir(parents=True, exist_ok=True)
        for n, (name, captions) in enumerate(CAPTIONS.items(), start=1):
            shot = args.shots / f"{name}.png"
            if shot.exists():
                framed(Image.open(shot), captions[index], args.font).save(folder / f"{n}-{name}.png")
    icon().save(args.out / "icon-512.png")
    feature(args.font).save(args.out / "feature-graphic.png")
    print(f"written to {args.out}")


if __name__ == "__main__":
    main()
