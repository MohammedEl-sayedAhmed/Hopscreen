"""Offline checks of the user guide: docs/guide.md, docs/guide.ar.md and their pictures in docs/assets.

The site and the README link the guide, so these run with the site's tests:

    python -m unittest discover -s site/tests

They check that the links reach the guide, that each picture exists and carries nothing but the picture, that the two
languages have the same sections and pictures, that each link inside a guide reaches a heading or a file, and that
the Arabic guide reads right to left as GitHub shows it.
"""

import importlib.util
import re
import struct
import tempfile
import unicodedata
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
_spec = importlib.util.spec_from_file_location("site_build", ROOT / "site" / "build.py")
build = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(build)

DOCS = ROOT / "docs"
ASSETS = DOCS / "assets"
GUIDES = {"en": DOCS / "guide.md", "ar": DOCS / "guide.ar.md"}
ARABIC = re.compile(r"[؀-ۿ]")
RLM = "‏"
HEADING = re.compile(r"^(#{1,6}) (.+)$", re.M)
PICTURE = re.compile(r"(?<![\w/])(?:docs/)?assets/([a-z0-9-]+\.(?:webp|svg|png))")
MARKDOWN_PICTURE = re.compile(r"!\[([^\]]*)\]\(([^)\s]+)\)")
LINK = re.compile(r"(?<!!)\[([^\]]+)\]\(([^)\s]+)\)")
TAG = re.compile(r"<[^>]+>")
# a mark that ends one run of Latin words just before the next one: the two runs join into one left-to-right piece
JOINED_RUNS = re.compile("[A-Za-z0-9][)»]*[.,:;!?،؛]+(?!" + RLM + ")\\s+[(«]*[A-Za-z]")
PHONE = (432, 960)


def read(lang):
    return GUIDES[lang].read_text(encoding="utf-8")


def slug(heading):
    """The address GitHub gives a heading: lower case, letters, marks, digits, hyphens and underscores, and a hyphen
    for each space."""
    text = re.sub(r"<[^>]+>|\*\*|`", "", heading).strip().lower()
    return "".join(c for c in text if c in "-_ " or unicodedata.category(c)[0] in "LMN").replace(" ", "-")


def slugs(text):
    return {slug(m.group(2)) for m in HEADING.finditer(text)}


def shown(block):
    """A block of Markdown as the text a reader sees: no pictures, no tags, no marks of Markdown."""
    text = MARKDOWN_PICTURE.sub("", block)
    text = LINK.sub(r"\1", TAG.sub("", text)).replace("&rlm;", RLM)
    return re.sub(r"\*\*|`", "", text)


def first_strong(text):
    for c in text:
        kind = unicodedata.bidirectional(c)
        if kind == "L":
            return "left to right"
        if kind in ("R", "AL"):
            return "right to left"
    return None


def png_chunks(path):
    """The chunks of a PNG file, as (four-letter name, data)."""
    data, at, found = Path(path).read_bytes(), 8, []
    assert data[:8] == b"\x89PNG\r\n\x1a\n", f"{path} is not a PNG"
    while at < len(data):
        size = struct.unpack(">I", data[at:at + 4])[0]
        found.append((data[at + 4:at + 8].decode("ascii"), data[at + 8:at + 8 + size]))
        at += 12 + size
    return found


def webp_chunks(path):
    """The chunks of a WebP file, as (four-letter name, data), read with the RIFF layout."""
    data, at, found = Path(path).read_bytes(), 12, []
    assert data[:4] == b"RIFF" and data[8:12] == b"WEBP", f"{path} is not a WebP"
    while at < len(data):
        size = struct.unpack("<I", data[at + 4:at + 8])[0]
        found.append((data[at:at + 4].decode("ascii"), data[at + 8:at + 8 + size]))
        at += 8 + size + (size & 1)
    return found


class GuideTest(unittest.TestCase):
    def test_the_site_and_the_readme_link_the_guide_in_each_language(self):
        self.assertEqual(build.GUIDE, {"en": f"{build.REPO}/blob/main/docs/guide.md",
                                       "ar": f"{build.REPO}/blob/main/docs/guide.ar.md"})
        with tempfile.TemporaryDirectory() as folder:
            out = build.build(Path(folder) / "site")
            for lang in build.LANGS:
                with self.subTest(lang):
                    self.assertTrue(GUIDES[lang].is_file())
                    page = (out / build.PAGES[("home", lang)]).read_text(encoding="utf-8")
                    self.assertEqual(page.count(f'<a href="{build.GUIDE[lang]}">'), 1)
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        self.assertIn("## How to use", readme)
        self.assertIn("(docs/guide.md)", readme)
        self.assertIn("(docs/guide.ar.md)", readme)
        self.assertIn('<img src="docs/assets/hero-en.png"', readme)
        # each guide points to the other one
        self.assertIn("(guide.ar.md)", read("en"))
        self.assertIn("(guide.md)", read("ar"))

    def test_every_picture_exists_is_used_and_carries_nothing_extra(self):
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        used = set(PICTURE.findall(read("en") + read("ar") + readme))
        have = {p.name for p in ASSETS.iterdir()}
        self.assertEqual(used - have, set(), "a picture that is not in docs/assets")
        self.assertEqual(have - used, set(), "a file in docs/assets that nothing shows")
        self.assertLess(sum(p.stat().st_size for p in ASSETS.iterdir()), 1_000_000)
        for path in sorted(ASSETS.iterdir()):
            with self.subTest(path.name):
                self.assertLess(path.stat().st_size, 60_000)
                if path.suffix == ".webp":
                    ((kind, body),) = webp_chunks(path)  # one chunk: no EXIF, no XMP, no colour profile
                    self.assertEqual(kind, "VP8 ")
                    width, height = struct.unpack("<HH", body[6:10])
                    self.assertEqual((width & 0x3fff, height & 0x3fff), PHONE)
                elif path.suffix == ".png":
                    chunks = png_chunks(path)
                    self.assertEqual({kind for kind, _ in chunks} - {"IHDR", "PLTE", "tRNS", "IDAT", "IEND"}, set(),
                                     "a PNG chunk beyond the picture: text, time or a colour profile")
                    self.assertEqual(struct.unpack(">II", chunks[0][1][:8]), (1280, 640))
                else:
                    self.assertEqual(path.suffix, ".svg")
                    svg = path.read_text(encoding="utf-8")
                    # GitHub shows an SVG as an image: it must load nothing, run nothing and name no font file
                    for word in ("<script", "href", "<image", "<foreignObject", "url(", "@font-face", "@import",
                                 "<metadata", "<!--?", "<?xml", "/home/", "Users"):
                        self.assertNotIn(word, svg)
                    self.assertRegex(svg, r'^<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 960 \d+" ')
                    self.assertIn("<title>", svg)
                    self.assertRegex(svg, r'font-family="[^"]*sans-serif"', "a system font stack, no web font")

    def test_the_two_guides_have_the_same_sections_and_pictures(self):
        en, ar = read("en"), read("ar")
        self.assertEqual([len(m.group(1)) for m in HEADING.finditer(en)], [len(m.group(1)) for m in HEADING.finditer(ar)])
        for lang, text, other in (("en", en, "ar"), ("ar", ar, "en")):
            self.assertNotRegex(text, rf"assets/[a-z0-9-]+-{other}[-.]", f"the {lang} guide shows a picture in the other language")
        strip = lambda text, lang: [re.sub(rf"-{lang}(?=[-.])", "", name) for name in PICTURE.findall(text)]
        self.assertEqual(strip(en, "en"), strip(ar, "ar"))
        for lang, text in (("en", en), ("ar", ar)):
            # a phone screen comes in light and dark, and GitHub picks by the reader's theme
            shots = re.findall(r'<picture><source media="\(prefers-color-scheme: dark\)" srcset="assets/([a-z0-9-]+)-dark\.webp">'
                               r'<img src="assets/([a-z0-9-]+)-light\.webp" alt="([^"]+)" width="216" height="480"></picture>', text)
            self.assertEqual(len(shots), 9, lang)
            self.assertEqual(len(shots), text.count("<picture>"))
            for dark, light, _ in shots:
                self.assertEqual(dark, light)
            alts = [alt for _, _, alt in shots] + [alt for alt, _ in MARKDOWN_PICTURE.findall(text)]
            alts += re.findall(r'<img src="assets/[a-z0-9-]+\.svg" alt="([^"]+)" width="640">', text)
            self.assertEqual(len(alts), text.count("<img ") + text.count("]("+"assets/"))
            for alt in alts:
                with self.subTest(lang=lang, alt=alt[:40]):
                    self.assertGreaterEqual(len(alt.split()), 4)
                    self.assertEqual(bool(ARABIC.search(alt)), lang == "ar")

    def test_each_link_in_a_guide_reaches_a_heading_or_a_file(self):
        readme = slugs((ROOT / "README.md").read_text(encoding="utf-8"))
        for lang in build.LANGS:
            text = read(lang)
            own = slugs(text)
            self.assertEqual(len(own), len(HEADING.findall(text)), "two headings with the same address")
            for _, target in LINK.findall(text):
                with self.subTest(lang=lang, target=target):
                    if target.startswith("#"):
                        self.assertIn(target[1:], own)
                    elif target.startswith("../README.md#"):
                        self.assertIn(target.split("#")[1], readme)
                    elif target.startswith("https://"):
                        self.assertTrue(target.startswith(build.REPO + "/"))
                    else:
                        self.assertTrue((DOCS / target).is_file())

    def test_the_arabic_guide_reads_right_to_left(self):
        """GitHub gives each heading, paragraph and list its direction from its first strong letter (dir="auto"), so
        each of them starts with an Arabic letter or a right-to-left mark. A table takes the direction of the block
        around it. A mark between two runs of Latin words has a right-to-left mark after it, so the runs keep the
        order of the sentence."""
        ar = read("ar")
        self.assertTrue(ar.startswith('<div dir="rtl">\n\n'))
        self.assertTrue(ar.endswith("\n\n</div>\n"))
        self.assertNotIn(RLM, ar, "write the mark as &rlm;, so that it shows in the source")
        self.assertNotIn("‎", ar)
        self.assertNotRegex(ar, r"&amp;\s*&rlm;")
        self.assertNotIn("متبني", ar)
        blocks = [b for b in ar[len('<div dir="rtl">'):-len("</div>\n")].split("\n\n") if b.strip()]
        self.assertGreater(len(blocks), 100)
        for block in blocks:
            text = shown(block)
            with self.subTest(block=block[:50]):
                self.assertIsNone(JOINED_RUNS.search(text), "two runs of Latin words joined by a mark")
                if not block.lstrip().startswith("|"):
                    self.assertEqual(first_strong(re.sub(r"^\s*(#+|\d+\.|-)\s+", "", text)), "right to left")
        # the English guide has no direction marks at all
        self.assertNotRegex(read("en"), "&rlm;|&lrm;|[‎‏]")


if __name__ == "__main__":
    unittest.main()
