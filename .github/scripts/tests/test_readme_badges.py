"""The badges of the README with a fixed text must match the app.

shields.io draws these badges from the text in their address, so only these tests keep them right. They are here and
not in site/tests, because the site's tests run only when a file of the site or of the docs changes. The tests in this
folder run on every pull request, so a change of the app that makes a badge wrong fails at once.
"""

import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]


class ReadmeBadgesTest(unittest.TestCase):
    def setUp(self):
        self.readme = (ROOT / "README.md").read_text(encoding="utf-8")
        self.badges = self.readme.split("\n## ", 1)[0]
        self.gradle = (ROOT / "app" / "build.gradle.kts").read_text(encoding="utf-8")

    def test_the_android_badge_names_the_oldest_android_the_app_installs_on(self):
        self.assertIn("/badge/Android-10%2B-", self.badges)
        self.assertRegex(self.gradle, r"\bminSdk = 29\b")  # Android 10

    def test_the_languages_badge_names_the_languages_of_the_app(self):
        self.assertIn("/badge/languages-English%20%7C%20Arabic-", self.badges)
        texts = (ROOT / "app" / "src" / "main" / "res").glob("values-*/strings.xml")
        self.assertEqual([path.parent.name for path in texts], ["values-ar"])

    def test_the_car_badge_names_the_links_that_the_readme_asks_for(self):
        self.assertIn("/badge/works%20with-CarbitLink%20%7C%20QDLink-", self.badges)
        needs = self.readme.split("\n## What you need\n", 1)[1].split("\n## ", 1)[0]
        self.assertRegex(needs, r"\bCarbitLink\b.*\bQDLink\b")

    def test_the_guide_also_says_that_the_app_has_no_ads(self):
        self.assertIn("/badge/ads-none-", self.badges)
        self.assertIn("no ads", (ROOT / "docs" / "guide.md").read_text(encoding="utf-8"))

    def test_the_kotlin_badge_names_what_the_app_is_built_with(self):
        self.assertIn("/badge/Kotlin-Jetpack%20Compose-", self.badges)
        self.assertIn('"androidx.compose:compose-bom:', self.gradle)

    def test_the_preview_badge_never_shows_a_stable_release(self):
        """Without the filter, it would show a stable release that is newer than the last preview."""
        self.assertIn("?include_prereleases&filter=*-preview*&label=preview&", self.badges)


if __name__ == "__main__":
    unittest.main()
