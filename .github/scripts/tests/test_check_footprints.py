"""Tests for .github/scripts/check_footprints.py.

Every bad sample is built at run time from the module's own data. This file names no tool, maker address or
footprint, so the check passes on the pull request that adds it (see test_this_file_is_clean).
"""
import importlib.util
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "check_footprints.py"
spec = importlib.util.spec_from_file_location("check_footprints", SCRIPT)
cf = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cf)

TOOL = cf.TOOLS.split("|")[0]
MAKER = cf.TOOLS.split("|")[1]
ROBOT = chr(0x1F916)
TRAILER = f"Co-Authored-By: {TOOL.title()} <noreply@{MAKER}.com>"
CLEAN = "fix(GH-1): handle empty list\n\nThe list was never checked."


def tags(text):
    return {tag for tag, _ in cf.scan(text)}


class ScanTest(unittest.TestCase):
    def test_tool_co_author_is_found(self):
        self.assertIn("co-author", tags(f"subject\n\n{TRAILER}"))

    def test_human_co_author_is_not_found(self):
        self.assertEqual(cf.scan("subject\n\nCo-Authored-By: Jane Doe <jane.doe@example.com>"), [])

    def test_maker_address_is_found(self):
        self.assertIn("maker-address", tags(f"write to someone@{MAKER}.com"))

    def test_made_with_is_found(self):
        self.assertIn("made-with", tags(f"Generated with {TOOL.title()}"))
        self.assertIn("made-with", tags(f"made by {TOOL}"))

    def test_robot_emoji_is_found(self):
        self.assertIn("robot-emoji", tags(f"{ROBOT} done"))

    def test_zero_width_split_is_found(self):
        split = TOOL[:2] + chr(0x200B) + TOOL[2:]
        self.assertIn("co-author", tags(f"Co-Authored-By: {split} <a@example.com>"))

    def test_clean_text_gives_nothing(self):
        self.assertEqual(cf.scan(CLEAN), [])
        self.assertEqual(cf.scan(""), [])

    def test_this_file_is_clean(self):
        self.assertEqual(cf.scan(Path(__file__).read_text(encoding="utf-8")), [])


class AddedLinesTest(unittest.TestCase):
    def test_allowed_file_is_skipped_and_others_kept(self):
        allowed = cf.ALLOWED[0]
        diff = "\n".join([
            f"diff --git a/{allowed} b/{allowed}", f"--- a/{allowed}", f"+++ b/{allowed}", "@@ -0,0 +1 @@",
            "+allowed line",
            "diff --git a/other.txt b/other.txt", "--- a/other.txt", "+++ b/other.txt", "@@ -0,0 +1 @@",
            "+kept line", " context", "-removed line",
        ])
        self.assertEqual(cf.added_lines(diff), "kept line")


class CommandTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.repo = cls.tmp.name
        cls.env = {k: v for k, v in os.environ.items() if not k.startswith(("PR_", "GIT_"))}
        cls.env["GIT_CONFIG_GLOBAL"] = os.devnull
        cls.env["GIT_CONFIG_SYSTEM"] = os.devnull
        cls.git("init", "-q")
        cls.base = cls.commit("a.txt", "one\n", CLEAN)
        cls.clean = cls.commit("b.txt", "two\n", CLEAN)
        cls.bad = cls.commit("c.txt", "three\n", f"feat(GH-2): add c\n\n{TRAILER}")

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    @classmethod
    def git(cls, *args):
        return subprocess.run(["git", "-c", "user.name=Test User", "-c", "user.email=test@example.com",
                               "-c", "commit.gpgsign=false", *args], cwd=cls.repo, env=cls.env,
                              capture_output=True, text=True, check=True).stdout.strip()

    @classmethod
    def commit(cls, name, content, message):
        Path(cls.repo, name).write_text(content, encoding="utf-8")
        cls.git("add", name)
        cls.git("commit", "-q", "-m", message)
        return cls.git("rev-parse", "HEAD")

    def run_check(self, base, head, **extra):
        env = {**self.env, **extra}
        return subprocess.run([sys.executable, str(SCRIPT), base, head], cwd=self.repo, env=env,
                              capture_output=True, text=True).returncode

    def test_clean_range_passes(self):
        self.assertEqual(self.run_check(self.base, self.clean), 0)

    def test_trailer_range_fails(self):
        self.assertEqual(self.run_check(self.clean, self.bad), 1)

    def test_footprint_in_body_fails(self):
        self.assertEqual(self.run_check(self.base, self.clean, PR_BODY=f"{ROBOT} text"), 1)

    def test_bot_body_is_skipped(self):
        self.assertEqual(self.run_check(self.base, self.clean, PR_BODY=f"{ROBOT} text", PR_AUTHOR_TYPE="Bot"), 0)

    def test_footprint_in_title_fails_even_for_bot(self):
        self.assertEqual(self.run_check(self.base, self.clean, PR_TITLE=f"{ROBOT} x", PR_AUTHOR_TYPE="Bot"), 1)

    def test_unknown_commit_exits_2(self):
        self.assertEqual(self.run_check("0" * 40, self.clean), 2)


if __name__ == "__main__":
    unittest.main()
