"""Offline checks of the README and docs/building.md. They run with the site's tests:

    python -m unittest discover -s site/tests

They check that every relative link and picture in the two files reaches a file in the repository (and a heading,
when the link names one), that the README keeps its sections in order, and that docs/building.md names every Gradle
task that a workflow runs.
"""

import re
import unicodedata
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FILES = ("README.md", "docs/building.md")
HEADING = re.compile(r"^(#{1,6}) (.+)$", re.M)
FENCE = re.compile(r"^```.*?^```", re.M | re.S)
# [text](target) and ![alt](target), and the href, src and srcset of HTML tags
MARKDOWN_TARGET = re.compile(r"\]\(([^)\s]+)\)")
HTML_TARGET = re.compile(r'\b(?:href|src|srcset)="([^"]+)"')
AUTOLINK = re.compile(r"<(https?://[^>]+)>")
SECTIONS = ["How it works", "How to use", "Screenshots", "Download", "Will it work in my car?", "What you need",
            "If something goes wrong", "Known limits", "Privacy and usage counts", "Building", "Credits", "License"]


def slug(heading):
    """The address GitHub gives a heading: lower case, letters, marks, digits, hyphens and underscores, and a hyphen
    for each space."""
    text = re.sub(r"<[^>]+>|\*\*|`", "", heading).strip().lower()
    return "".join(c for c in text if c in "-_ " or unicodedata.category(c)[0] in "LMN").replace(" ", "-")


def targets(text):
    """Every link and picture target in a Markdown file, outside code blocks."""
    text = FENCE.sub("", text)
    return MARKDOWN_TARGET.findall(text) + HTML_TARGET.findall(text) + AUTOLINK.findall(text)


class ReadmeTest(unittest.TestCase):
    def test_every_relative_link_and_picture_reaches_a_file(self):
        for name in FILES:
            path = ROOT / name
            text = path.read_text(encoding="utf-8")
            found = targets(text)
            self.assertGreater(len(found), 5, name)
            for target in found:
                with self.subTest(file=name, target=target):
                    if target.startswith(("https://", "mailto:")):
                        continue
                    self.assertFalse(target.startswith(("http://", "/", "../../")), "an absolute or repository-page path")
                    file, _, anchor = target.partition("#")
                    goal = (path.parent / file).resolve() if file else path
                    self.assertTrue(goal.is_relative_to(ROOT), "a path outside the repository")
                    self.assertTrue(goal.is_file(), f"{goal.relative_to(ROOT)} is not a file")
                    if anchor:
                        self.assertEqual(goal.suffix, ".md")
                        headings = {slug(m.group(2)) for m in HEADING.finditer(FENCE.sub("", goal.read_text(encoding="utf-8")))}
                        self.assertIn(anchor, headings)

    def test_the_readme_has_its_sections_in_order(self):
        text = FENCE.sub("", (ROOT / "README.md").read_text(encoding="utf-8"))
        self.assertEqual([m.group(2) for m in HEADING.finditer(text) if len(m.group(1)) == 2], SECTIONS)
        self.assertEqual([m.group(2) for m in HEADING.finditer(text) if len(m.group(1)) != 2], [])
        self.assertFalse((ROOT / "README.ar.md").exists())
        # the hero and the badges come before the first section
        top = text.split("\n## ", 1)[0]
        self.assertIn('<img src="docs/assets/hero-en.png"', top)
        self.assertLess(top.index("docs/assets/hero-en.png"), top.index("img.shields.io"))
        self.assertEqual(top.count("<img "), 14)
        # the Building section is one sentence that links docs/building.md
        building = text.split("\n## Building\n", 1)[1].split("\n## ", 1)[0].strip()
        self.assertEqual(building.count(". "), 0)
        self.assertIn("(docs/building.md)", building)

    def test_the_readme_has_its_badges_in_order_and_each_links_its_page(self):
        top = (ROOT / "README.md").read_text(encoding="utf-8").split("\n## ", 1)[0]
        badges = re.findall(r'<a href="([^"]+)"><img src="([^"]+)" alt="([^"]+)" /></a>', top)
        repo = "https://github.com/MohammedEl-sayedAhmed/Hopscreen"
        expected = [  # the link, a part of the picture's address, and the text for screen readers
            # for users
            (f"{repo}/releases/latest", "/github/v/release/", "Latest release"),
            (f"{repo}/releases", "/github/downloads/", "Downloads"),
            ("#what-you-need", "/badge/Android-", "Needs Android 10 or newer"),
            ("#will-it-work-in-my-car", "/badge/works%20with-", "Works with CarbitLink and QDLink"),
            ("#how-to-use", "/badge/languages-", "In English and Arabic"),
            ("docs/guide.md#privacy", "/badge/ads-", "No ads"),
            (f"{repo}/releases", "&label=preview&", "Newest preview"),
            # for developers
            (f"{repo}/actions/workflows/android-ci.yml", "/android-ci.yml/badge.svg", "Android CI"),
            (f"{repo}/actions/workflows/codeql.yml", "/codeql.yml/badge.svg", "CodeQL"),
            ("https://scorecard.dev/viewer/?uri=github.com/MohammedEl-sayedAhmed/Hopscreen", "//api.scorecard.dev/",
             "OpenSSF Scorecard"),
            ("LICENSE", "/github/license/", "License: GPL-3.0"),
            ("docs/building.md", "/badge/Kotlin-", "Written in Kotlin with Jetpack Compose"),
            (f"{repo}/commits/main", "/github/last-commit/", "Last commit"),
        ]
        self.assertEqual([(href, alt) for href, _, alt in badges], [(href, alt) for href, _, alt in expected])
        for (_, src, alt), (_, part, _) in zip(badges, expected):
            self.assertIn(part, src, alt)
            self.assertTrue(src.startswith((
                "https://img.shields.io/", f"{repo}/actions/workflows/",
                "https://api.scorecard.dev/projects/github.com/MohammedEl-sayedAhmed/Hopscreen/")), src)

    def test_building_names_every_gradle_task_that_a_workflow_runs(self):
        building = (ROOT / "docs" / "building.md").read_text(encoding="utf-8")
        tasks = set()
        for workflow in (ROOT / ".github" / "workflows").glob("*.yml"):
            for line in re.findall(r"\./gradlew ([^\n]+)", workflow.read_text(encoding="utf-8")):
                tasks |= {word for word in line.split() if re.fullmatch(r"[a-z][A-Za-z]+", word)}
        self.assertGreaterEqual(len(tasks), 7)
        for task in sorted(tasks):
            with self.subTest(task=task):
                self.assertRegex(building, rf"\b{task}\b")


if __name__ == "__main__":
    unittest.main()
