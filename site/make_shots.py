"""Make the website's and the README's screenshots, site/shots/<screen>-<lang>-<theme>.webp, from the real app
screenshots (PNG files named <screen>-<lang>-<theme>.png). Run it by hand when the screens change; the site's build
only copies the result, so the build itself needs no image library. This tool needs Pillow.

    python site/make_shots.py DIR_WITH_THE_PNG_FILES

A phone screen becomes 450 x 1000 and a car page 1200 x 540, both lossy WebP with no metadata chunk (no EXIF, XMP or
colour profile), which the tests check.
"""
import sys
from pathlib import Path

from PIL import Image

OUT = Path(__file__).resolve().parent / "shots"
PHONE = ("setup1", "setup2", "setup3", "setup4", "home", "settings", "help")
CAR = ("car-waiting", "car-closed")
SIZES = {"phone": (450, 1000), "car": (1200, 540)}
LANGS = ("en", "ar")


def convert(source, target, size):
    image = Image.open(source)
    if image.getchannel("A").getextrema() != (255, 255):
        raise SystemExit(f"{source} has see-through pixels")
    image = image.convert("RGB").resize(size, Image.LANCZOS)
    image.save(target, "WEBP", quality=78, method=6, exif=b"", icc_profile=None)


def main(folder):
    OUT.mkdir(exist_ok=True)
    for lang in LANGS:
        for screen in PHONE:
            for theme in ("light", "dark"):
                name = f"{screen}-{lang}-{theme}"
                convert(Path(folder) / f"{name}.png", OUT / f"{name}.webp", SIZES["phone"])
        for screen in CAR:
            name = f"{screen}-{lang}-dark"
            convert(Path(folder) / f"{name}.png", OUT / f"{name}.webp", SIZES["car"])


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    main(sys.argv[1])
