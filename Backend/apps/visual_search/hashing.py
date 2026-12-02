"""
Perceptual "difference hash" (dHash): a 64-bit fingerprint robust to resizing,
re-compression and small edits. Similar images have a small Hamming distance.
"""

from PIL import Image, ImageOps

HASH_SIZE = 8


def dhash(image_file) -> str:
    image_file.seek(0)
    with Image.open(image_file) as img:
        img = ImageOps.exif_transpose(img).convert("L").resize((HASH_SIZE + 1, HASH_SIZE), Image.Resampling.LANCZOS)
        pixels = list(img.getdata())
    bits = 0
    for row in range(HASH_SIZE):
        for col in range(HASH_SIZE):
            left = pixels[row * (HASH_SIZE + 1) + col]
            right = pixels[row * (HASH_SIZE + 1) + col + 1]
            bits = (bits << 1) | (left > right)
    return f"{bits:016x}"


def hamming(a: str, b: str) -> int:
    return (int(a, 16) ^ int(b, 16)).bit_count()


def similarity(a: str, b: str) -> float:
    """1.0 = identical fingerprint, 0.0 = completely different."""
    return 1 - hamming(a, b) / (HASH_SIZE * HASH_SIZE)
