"""Tests for .github/scripts/check_footprints.py.

Every bad sample is built at run time, from the module's tool list or from character codes. This file names no
tool, maker address or footprint, so the check passes on the pull request that adds it (see test_this_file_is_clean).
"""
import hashlib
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

TOOL_LIST = cf.TOOLS.split("|")
TOOL = TOOL_LIST[0]
ROBOT = chr(0x1F916)
CLEAN = "fix(GH-1): handle empty list\n\nThe list was never checked."


def tags(text):
    return {tag for tag, _ in cf.scan(text)}


# The maker is the first tool whose address the maker-address pattern matches, not a fixed position.
MAKER = next(t for t in TOOL_LIST if "maker-address" in tags(f"a@{t}.com"))
# An address that is not a maker address, so a trailer is found by its own pattern only.
PLAIN_TRAILER = f"Co-Authored-By: {TOOL.title()} <noreply@example.com>"
MAKER_TRAILER = f"Co-Authored-By: {TOOL.title()} <noreply@{MAKER}.com>"
LINK_TOOL = next(t for t in TOOL_LIST if "tool-link" in tags(f"https://{t}.ai/code"))
AI_WORD = "".join(["a", "i"])

# One sample per tag in PATTERNS
SAMPLES = {
    "co-author": PLAIN_TRAILER,
    "assisted-by": f"Assisted-by: {TOOL}",
    "maker-address": f"write to someone@{MAKER}.com",
    "made-with": f"Generated with {TOOL.title()}",
    "made-with-ai": f"written with an {AI_WORD} tool",
    "powered-by": f"Powered by {TOOL}",
    "with-help-of": f"done with the help of {TOOL}",
    "tool-link": f"https://{LINK_TOOL}.ai/code/session",
    "robot-emoji": f"{ROBOT} done",
}


class ScanTest(unittest.TestCase):
    def test_tool_list_is_pinned(self):
        # A change to TOOLS has to change these two values on purpose.
        self.assertEqual(len(TOOL_LIST), 7)
        self.assertEqual(hashlib.sha256(cf.TOOLS.encode()).hexdigest(),
                         "ab41267495d954bfa63825544349be9df5f09d300ca109980e2de452ec4c8899")

    def test_every_pattern_has_a_sample(self):
        self.assertEqual(set(SAMPLES), {tag for tag, _ in cf.PATTERNS})

    def test_each_sample_is_found_by_its_own_tag(self):
        for tag, sample in SAMPLES.items():
            with self.subTest(tag=tag):
                self.assertIn(tag, tags(sample))

    def test_tool_co_author_is_found_without_a_maker_address(self):
        self.assertEqual(tags(PLAIN_TRAILER), {"co-author"})

    def test_tool_co_author_with_maker_address_is_found(self):
        self.assertIn("co-author", tags(f"subject\n\n{MAKER_TRAILER}"))

    def test_human_co_author_is_not_found(self):
        self.assertEqual(cf.scan("subject\n\nCo-Authored-By: Jane Doe <jane.doe@example.com>"), [])

    def test_made_by_is_found(self):
        self.assertIn("made-with", tags(f"made by {TOOL}"))

    def test_zero_width_split_is_found(self):
        split = TOOL[:2] + chr(0x200B) + TOOL[2:]
        self.assertIn("co-author", tags(f"Co-Authored-By: {split} <a@example.com>"))

    def test_clean_text_gives_nothing(self):
        self.assertEqual(cf.scan(CLEAN), [])
        self.assertEqual(cf.scan(""), [])

    def test_this_file_is_clean(self):
        self.assertEqual(cf.scan(Path(__file__).read_text(encoding="utf-8")), [])


class AddedLinesTest(unittest.TestCase):
    @staticmethod
    def file_diff(path, *added):
        return ["diff --git a/%s b/%s" % (path, path), "--- a/" + path, "+++ b/" + path, "@@ -0,0 +1 @@",
                *["+" + a for a in added]]

    def test_allowed_file_is_skipped_and_others_kept(self):
        diff = "\n".join([*self.file_diff(cf.ALLOWED[0], "allowed line"),
                          *self.file_diff("other.txt", "kept line"), " context", "-removed line"])
        self.assertEqual(cf.added_lines(diff), "kept line")

    def test_added_line_starting_with_two_pluses_is_kept(self):
        # An added "++ text" line shows in the diff as "+++ text", which is not a header inside a hunk.
        diff = "\n".join(self.file_diff("other.txt", "++ text", "next"))
        self.assertEqual(cf.added_lines(diff), "++ text\nnext")

    def test_two_pluses_line_in_allowed_file_keeps_the_skip(self):
        diff = "\n".join([*self.file_diff(cf.ALLOWED[0], "++ text", "next"),
                          *self.file_diff("other.txt", "kept")])
        self.assertEqual(cf.added_lines(diff), "kept")

    def test_combined_diff_keeps_only_lines_new_to_every_parent(self):
        # A merge's own line is "++"; "+ " and " +" lines are in one parent already. "++++ text" is an own line whose
        # text starts with "++ ".
        diff = "\n".join(["diff --cc x", "index 1,2..3", "--- a/x", "+++ b/x", "@@@ -1,1 -1,1 +1,4 @@@",
                          "++own", "+ from second", " +from first", "++++ text", "- -removed"])
        self.assertEqual(cf.added_lines(diff), "own\n++ text")

    def test_combined_diff_of_allowed_file_is_skipped(self):
        diff = "\n".join(["diff --cc " + cf.ALLOWED[0], "--- a/" + cf.ALLOWED[0], "+++ b/" + cf.ALLOWED[0],
                          "@@@ -1 -1 +1 @@@", "++allowed", "diff --cc y", "--- a/y", "+++ b/y", "@@@ -1 -1 +1 @@@",
                          "++kept"])
        self.assertEqual(cf.added_lines(diff), "kept")

    def test_deleted_file_header_is_not_an_added_line(self):
        diff = "\n".join(["diff --git a/x b/x", "--- a/x", "+++ /dev/null", "@@ -1 +0,0 @@", "-gone"])
        self.assertEqual(cf.added_lines(diff), "")


class RepoCase(unittest.TestCase):
    """A throwaway git repo for one test class. A subclass makes its commits in build()."""

    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.repo = cls.tmp.name
        cls.env = {k: v for k, v in os.environ.items() if not k.startswith(("PR_", "GIT_"))}
        cls.env["GIT_CONFIG_GLOBAL"] = os.devnull
        cls.env["GIT_CONFIG_SYSTEM"] = os.devnull
        cls.git("init", "-q")
        cls.build()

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
        path = Path(cls.repo, name)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        cls.git("add", name)
        cls.git("commit", "-q", "-m", message)
        return cls.git("rev-parse", "HEAD")

    def run_check(self, base, head, **extra):
        return subprocess.run([sys.executable, str(SCRIPT), base, head], cwd=self.repo, env={**self.env, **extra},
                              capture_output=True, text=True)

    def assert_found(self, result, tag, where):
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertNotIn("Traceback", result.stderr)
        self.assertRegex(result.stdout, rf"::error::{where}.*\[{tag}\]")

    def assert_clean(self, result):
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertNotIn("::error::", result.stdout)


class CommandTest(RepoCase):
    @classmethod
    def build(cls):
        cls.base = cls.commit("a.txt", "one\n", CLEAN)
        cls.clean = cls.commit("b.txt", "two\n", CLEAN)
        cls.trailer = cls.commit("c.txt", "three\n", f"feat(GH-2): add c\n\n{PLAIN_TRAILER}")
        cls.added = cls.commit("d.txt", f"{SAMPLES['powered-by']}\n", CLEAN)
        cls.plus = cls.commit("e.txt", f"++ {SAMPLES['powered-by']}\n", CLEAN)
        cls.allowed = cls.commit(cf.ALLOWED[0], f"{SAMPLES['powered-by']}\n", CLEAN)

    def test_clean_range_passes(self):
        self.assert_clean(self.run_check(self.base, self.clean))

    def test_trailer_range_fails(self):
        self.assert_found(self.run_check(self.clean, self.trailer), "co-author", "commit .*\\(message\\)")

    def test_footprint_in_added_line_fails(self):
        self.assert_found(self.run_check(self.trailer, self.added), "powered-by", "commit .*\\(added lines\\)")

    def test_footprint_in_line_starting_with_two_pluses_fails(self):
        self.assert_found(self.run_check(self.added, self.plus), "powered-by", "commit .*\\(added lines\\)")

    def test_footprint_in_allowed_file_passes(self):
        self.assert_clean(self.run_check(self.plus, self.allowed))

    def test_footprint_in_body_fails(self):
        self.assert_found(self.run_check(self.base, self.clean, PR_BODY=SAMPLES["robot-emoji"]), "robot-emoji",
                          "the pull request description")

    def test_bot_body_is_skipped(self):
        self.assert_clean(self.run_check(self.base, self.clean, PR_BODY=SAMPLES["robot-emoji"],
                                         PR_AUTHOR_TYPE="Bot"))

    def test_footprint_in_title_fails_even_for_bot(self):
        self.assert_found(self.run_check(self.base, self.clean, PR_TITLE=SAMPLES["robot-emoji"],
                                         PR_AUTHOR_TYPE="Bot"), "robot-emoji", "the pull request title")

    def test_unknown_commit_exits_2(self):
        result = self.run_check("0" * 40, self.clean)
        self.assertEqual(result.returncode, 2)
        self.assertNotIn("Traceback", result.stderr)


BODY = "".join(f"line {n}\n" for n in range(40))
OTHER = "".join(f"other {n}\n" for n in range(40))
THIRD = "".join(f"third {n}\n" for n in range(40))
# A line of the base branch with a footprint, which a merge keeps from that parent
MAIN_LINE = SAMPLES["powered-by"]


class RenameTest(RepoCase):
    @classmethod
    def build(cls):
        cls.base = cls.commit("old.txt", BODY, CLEAN)
        # An unchanged file with the same text as old.txt. Git takes the source of a rename only from the files that
        # the commit deletes, so the renames below still pair with old.txt and not with this file.
        cls.commit("moved.txt", BODY, CLEAN)
        cls.rename_clean = cls.rename("old.txt", "new.txt", BODY, CLEAN)
        cls.rename_only = cls.rename("new.txt", "newer.txt", BODY, CLEAN)
        cls.rename_edit = cls.rename("newer.txt", "newest.txt", BODY + "clean added line\n", CLEAN)
        cls.rename_bad = cls.rename("newest.txt", "final.txt", BODY + "clean added line\n" + SAMPLES["powered-by"] + "\n",
                                    CLEAN)
        cls.put_allowed = cls.commit(cf.ALLOWED[0], BODY + SAMPLES["powered-by"] + "\n", CLEAN)
        cls.away = cls.rename(cf.ALLOWED[0], "away.txt", BODY + SAMPLES["powered-by"] + "\n", CLEAN)
        cls.commit("src.txt", BODY, CLEAN)
        cls.back = cls.rename("src.txt", cf.ALLOWED[0], BODY + SAMPLES["powered-by"] + "\n", CLEAN)
        # A file with a footprint line from before the range, renamed with no change
        cls.legacy = cls.commit("legacy.txt", OTHER + SAMPLES["powered-by"] + "\n", CLEAN)
        cls.legacy_moved = cls.rename("legacy.txt", "legacy2.txt", OTHER + SAMPLES["powered-by"] + "\n", CLEAN)
        # One commit with two renames, where the rename away from the allowed path is the second
        cls.pair = cls.commit("pair.txt", THIRD, CLEAN)
        cls.git("mv", "pair.txt", "pair2.txt")
        cls.two = cls.rename(cf.ALLOWED[0], "zz-away.txt", BODY + SAMPLES["powered-by"] + "\n", CLEAN)

    @classmethod
    def rename(cls, old, new, content, message):
        Path(cls.repo, new).parent.mkdir(parents=True, exist_ok=True)
        cls.git("mv", old, new)
        Path(cls.repo, new).write_text(content, encoding="utf-8")
        cls.git("add", new)
        cls.git("commit", "-q", "-m", message)
        return cls.git("rev-parse", "HEAD")

    def test_git_reports_these_as_renames(self):
        status = self.git("diff-tree", "--no-commit-id", "--name-status", "-M", self.rename_bad)
        self.assertTrue(status.startswith("R"), status)

    def test_pure_rename_passes(self):
        self.assert_clean(self.run_check(self.rename_clean, self.rename_only))

    def test_rename_with_clean_change_passes(self):
        self.assert_clean(self.run_check(self.rename_only, self.rename_edit))

    def test_rename_with_footprint_in_added_line_fails(self):
        self.assert_found(self.run_check(self.rename_edit, self.rename_bad), "powered-by", "commit .*\\(added lines\\)")

    def test_allowed_file_renamed_away_is_scanned(self):
        self.assert_found(self.run_check(self.put_allowed, self.away), "powered-by", "commit .*\\(added lines\\)")

    def test_file_renamed_to_the_allowed_path_passes(self):
        self.assert_clean(self.run_check(self.away, self.back))

    def test_file_with_old_footprint_renamed_without_change_passes(self):
        # Only the lines that the commit adds count, not the lines that the renamed file already had.
        self.assert_clean(self.run_check(self.legacy, self.legacy_moved))

    def test_git_lists_the_rename_from_the_allowed_path_second(self):
        fields = self.git("diff-tree", "--no-commit-id", "-r", "-M", "-z", "--name-status", self.two).split("\0")
        self.assertEqual([f for f in fields if f and not f.startswith("R")],
                         ["pair.txt", "pair2.txt", cf.ALLOWED[0], "zz-away.txt"])
        self.assertEqual(sum(f.startswith("R") for f in fields), 2)

    def test_second_rename_in_one_commit_is_scanned(self):
        self.assert_found(self.run_check(self.pair, self.two), "powered-by", "commit .*\\(added lines\\)")


class MergeTest(RepoCase):
    """The base branch gets a commit with footprints. Feature branches merge it in, some with a conflict."""

    @classmethod
    def build(cls):
        cls.base = cls.commit("c.txt", "shared\n", CLEAN)
        trunk = cls.git("rev-parse", "--abbrev-ref", "HEAD")
        cls.commit("c.txt", MAIN_LINE + "\n", CLEAN)
        cls.main = cls.commit("m.txt", SAMPLES["powered-by"] + "\n", f"feat(GH-3): add m\n\n{PLAIN_TRAILER}")

        cls.clean_merge = cls.merge(trunk, "f.txt", "feature\n")
        cls.trailer_merge = cls.merge(trunk, "f.txt", "feature\n", message=f"Merge main\n\n{PLAIN_TRAILER}")
        cls.kept_merge = cls.merge(trunk, "c.txt", "feature side\n", resolution=f"feature side\n{MAIN_LINE}\n")
        cls.own_merge = cls.merge(trunk, "c.txt", "feature side\n",
                                  resolution=f"feature side\n{MAIN_LINE}\n{SAMPLES['robot-emoji']}\n")

    @classmethod
    def merge(cls, trunk, name, content, resolution=None, message="Merge main into the branch"):
        """A feature branch from the base with one commit, and a merge of trunk into it. The new merge's SHA."""
        cls.branch = getattr(cls, "branch", 0) + 1
        cls.git("checkout", "-q", "-b", f"feature-{cls.branch}", cls.base)
        cls.commit(name, content, CLEAN)
        if resolution is None:
            cls.git("merge", "-q", "--no-ff", "-m", message, trunk)
        else:
            subprocess.run(["git", "-c", "user.name=Test User", "-c", "user.email=test@example.com", "merge", "-q",
                            "--no-ff", trunk], cwd=cls.repo, env=cls.env, capture_output=True, text=True)
            Path(cls.repo, name).write_text(resolution, encoding="utf-8")
            cls.git("add", name)
            cls.git("commit", "-q", "-m", message)
        merge = cls.git("rev-parse", "HEAD")
        cls.git("checkout", "-q", trunk)
        return merge

    def test_these_are_merge_commits(self):
        for sha in (self.clean_merge, self.trailer_merge, self.kept_merge, self.own_merge):
            with self.subTest(sha=sha):
                self.assertEqual(len(self.git("rev-list", "--parents", "-n", "1", sha).split()), 3)

    def test_clean_merge_of_the_base_branch_passes(self):
        # The base branch's commits have footprints, but they are not in the range.
        result = self.run_check(self.main, self.clean_merge)
        self.assert_clean(result)
        self.assertIn("2 commit(s)", result.stdout)

    def test_merge_message_with_trailer_fails(self):
        self.assert_found(self.run_check(self.main, self.trailer_merge), "co-author", "commit .*\\(message\\)")

    def test_resolution_that_keeps_a_parent_line_passes(self):
        self.assert_clean(self.run_check(self.main, self.kept_merge))

    def test_resolution_that_adds_a_footprint_fails(self):
        result = self.run_check(self.main, self.own_merge)
        self.assert_found(result, "robot-emoji", "commit .*Merge main.*\\(added lines\\)")
        self.assertNotIn("[powered-by]", result.stdout)


if __name__ == "__main__":
    unittest.main()
