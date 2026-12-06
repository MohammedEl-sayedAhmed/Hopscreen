"""Offline tests for .github/scripts/preview_plan.py. The repository is made up: a straight history of commits, a list
of releases and a list of CI runs, behind a stand-in for GitHub's API. Nothing here touches the network."""
import re
import sys
import unittest
import urllib.parse
from datetime import datetime, timedelta, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import preview_plan as pp  # noqa: E402
import release  # noqa: E402

REPO = "owner/Hopscreen"
NOW = datetime(2026, 12, 20, 12, 0, tzinfo=timezone.utc)


def sha(i):
    return f"{i:08x}" + "0" * 32


class Fake:
    """A stand-in for GitHub's API over a straight history. `history` is the list of commit numbers on main,
    oldest first; `tags` maps a tag name to a commit number; `runs` lists (commit number, conclusion)."""

    def __init__(self, count=10, tags=None, releases=(), runs=(), probe=True, changed=None):
        self.history = list(range(1, count + 1))
        self.tags = dict(tags or {})
        self.releases = list(releases)
        self.runs = list(runs)
        self.probe = probe
        self.changed = dict(changed or {})  # commit number -> the files that commit changes
        self.calls = []

    def at(self, ref):
        ref = urllib.parse.unquote(ref)
        if ref == "main":
            return self.history[-1]
        if ref in self.tags:
            return self.tags[ref]
        return int(ref[:8], 16)

    def __call__(self, path, method="GET"):
        self.calls.append((method, path))
        if m := re.fullmatch(r"/repos/[^/]+/[^/]+/releases\?per_page=100&page=(\d+)", path):
            page = int(m.group(1))
            return self.releases[(page - 1) * 100:page * 100]
        if "/actions/workflows/android-ci.yml/runs" in path:
            return {"workflow_runs": [
                {"event": "push", "head_branch": "main", "conclusion": conclusion, "head_sha": sha(n),
                 "head_repository": {"full_name": REPO}} for n, conclusion in self.runs]}
        if m := re.fullmatch(r"/repos/[^/]+/[^/]+/compare/(.+)\.\.\.([0-9a-f]{40}|main)\?per_page=(\d+)", path):
            base, head = self.at(m.group(1)), self.at(m.group(2))
            between = [n for n in self.history if base < n <= head]
            status = "identical" if base == head else "ahead" if head > base else "behind"
            commits = [{"sha": sha(n), "commit": {"message": f"change {n}\n\nbody"}} for n in between]
            files = [{"filename": name, "status": "modified"} for n in between for name in self.changed.get(n, [])]
            return {"status": status, "ahead_by": len(between), "commits": commits[:int(m.group(3))], "files": files}
        if "/contents/" in path:
            if self.probe:
                return {"name": "preview_plan.py"}
            raise pp.GitHubError(404, "Not Found")
        if method == "DELETE":
            return None
        raise AssertionError(f"unexpected request {method} {path}")


def stable(tag, day=1):
    return {"id": hash(tag) % 10**6, "tag_name": tag, "draft": False, "prerelease": False,
            "published_at": f"2026-12-{day:02d}T08:00:00Z", "created_at": f"2026-12-{day:02d}T08:00:00Z"}


def preview(tag, day, draft=False):
    return {"id": hash(tag) % 10**6, "tag_name": tag, "draft": draft, "prerelease": True,
            "published_at": None if draft else f"2026-12-{day:02d}T03:00:00Z", "created_at": f"2026-12-{day:02d}T03:00:00Z"}


class VersionTests(unittest.TestCase):
    def test_the_order(self):
        names = ["1.0.0", "1.0.1-preview.1", "1.0.1-preview.2", "1.0.1-preview.98", "1.0.1", "1.0.2-preview.1",
                 "1.0.2", "1.1.0-preview.1", "1.1.0", "2.0.0-preview.1", "2.0.0"]
        self.assertEqual(sorted(names, key=pp.order), names)

    def test_a_tag_gives_its_version(self):
        self.assertEqual(pp.tag_version("v1.0.1-preview.3"), "1.0.1-preview.3")
        self.assertEqual(pp.tag_version("v1.0.0"), "1.0.0")
        for bad in ("1.0.0", "v1.0", "v1.0.0-beta", "v1.0.1-preview.0", "v1.0.1-preview.01", "v1.0.0-preview", None, "",
                    "v1.100.0", "v01.0.0"):
            with self.subTest(bad=bad):
                self.assertIsNone(pp.tag_version(bad))

    def test_only_ascii_digits_make_a_version(self):
        arabic = "\u0661.\u0660.\u0660"
        self.assertIsNone(pp.order(arabic))
        self.assertIsNone(pp.order(f"{arabic}-preview.1"))
        self.assertIsNone(pp.tag_version("v" + arabic))
        self.assertFalse(pp.is_release({**stable("v" + arabic)}))
        self.assertIsNone(release.VERSION.fullmatch(arabic))

    def test_a_preview_is_the_next_patch_and_n(self):
        self.assertEqual(pp.preview_version("1.0.0", 1), "1.0.1-preview.1")
        self.assertEqual(pp.preview_version("1.0.0", 98), "1.0.1-preview.98")
        self.assertEqual(pp.preview_version("1.4.7", 12), "1.4.8-preview.12")
        self.assertEqual(pp.preview_version("1.0.98", 3), "1.0.99-preview.3")

    def test_n_above_98_stops_with_a_message_to_make_a_release(self):
        for n in (99, 100, 250):
            with self.subTest(n=n), self.assertRaises(pp.PlanError) as e:
                pp.preview_version("1.0.0", n)
            self.assertIn("Make a release first", str(e.exception))

    def test_n_below_1_is_refused(self):
        with self.assertRaises(pp.PlanError):
            pp.preview_version("1.0.0", 0)

    def test_the_patch_stays_at_99_or_lower(self):
        with self.assertRaises(pp.PlanError) as e:
            pp.preview_version("1.0.99", 1)
        self.assertIn("PATCH stays at 99 or lower", str(e.exception))


class KindTests(unittest.TestCase):
    def test_a_release_is_published_and_not_a_pre_release(self):
        self.assertTrue(pp.is_release(stable("v1.0.0")))
        self.assertFalse(pp.is_release({**stable("v1.0.0"), "draft": True}))
        self.assertFalse(pp.is_release({**stable("v1.0.0"), "prerelease": True}))
        self.assertFalse(pp.is_release(preview("v1.0.1-preview.1", 1)))
        self.assertFalse(pp.is_release(stable("nightly")))

    def test_a_preview_is_a_pre_release_with_a_preview_tag(self):
        self.assertTrue(pp.is_preview(preview("v1.0.1-preview.1", 1)))
        self.assertTrue(pp.is_preview(preview("v1.0.1-preview.1", 1, draft=True)))
        self.assertFalse(pp.is_preview({**preview("v1.0.1-preview.1", 1), "prerelease": False}))
        self.assertFalse(pp.is_preview({**preview("v1.0.1-rc.1", 1)}))
        self.assertFalse(pp.is_preview(stable("v1.0.0")))


class PlanTests(unittest.TestCase):
    def plan(self, fake, **kw):
        return pp.plan(REPO, fake, **kw)

    def test_builds_the_newest_tested_commit_after_the_release(self):
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")], runs=[(10, "success"), (9, "success")])
        result = self.plan(fake)
        self.assertTrue(result["build"])
        self.assertEqual(result["version"], "1.0.1-preview.6")  # commits 5 to 10
        self.assertEqual(result["commit"], sha(10))
        self.assertEqual(result["base"], "v1.0.0")
        self.assertEqual(result["n"], 6)

    def test_n_counts_the_commits_since_the_tag_of_the_newest_stable_release(self):
        fake = Fake(count=20, tags={"v1.0.0": 2, "v1.1.0": 15},
                    releases=[stable("v1.1.0", 3), stable("v1.0.0", 1)], runs=[(20, "success")])
        self.assertEqual(self.plan(fake)["version"], "1.1.1-preview.5")

    def test_the_newest_release_is_by_version_not_by_list_position(self):
        fake = Fake(count=20, tags={"v1.0.0": 2, "v1.1.0": 15},
                    releases=[stable("v1.0.0", 1), stable("v1.1.0", 3)], runs=[(20, "success")])
        self.assertEqual(self.plan(fake)["base"], "v1.1.0")

    def test_a_pre_release_or_draft_is_never_the_base(self):
        fake = Fake(count=10, tags={"v1.0.0": 4, "v1.0.1-preview.2": 6},
                    releases=[stable("v1.0.0"), preview("v1.0.1-preview.2", 5),
                              {**stable("v1.0.1", 5), "draft": True}],
                    runs=[(10, "success")])
        result = self.plan(fake)
        self.assertEqual(result["base"], "v1.0.0")
        self.assertEqual(result["version"], "1.0.1-preview.6")

    def test_picks_the_newest_commit_that_passed_and_skips_failed_and_running_ones(self):
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")],
                    runs=[(10, "failure"), (9, None), (8, "cancelled"), (7, "success"), (6, "success")])
        result = self.plan(fake)
        self.assertEqual(result["commit"], sha(7))
        self.assertEqual(result["version"], "1.0.1-preview.3")

    def test_builds_nothing_when_no_commit_passed(self):
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")], runs=[(10, "failure"), (9, None)])
        result = self.plan(fake)
        self.assertFalse(result["build"])
        self.assertIn("passed", result["why"])

    def test_ignores_a_run_that_is_not_a_push_to_main_of_this_repository(self):
        for change in ({"event": "pull_request"}, {"head_branch": "feature"},
                       {"head_repository": {"full_name": "someone/Hopscreen"}}, {"head_sha": "abc"}):
            with self.subTest(change=change):
                fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")], runs=[(10, "success")])
                original = fake.__call__

                def patched(path, method="GET", original=original, change=change):
                    data = original(path, method)
                    if "workflow_runs" in (data or {}):
                        data["workflow_runs"] = [{**r, **change} for r in data["workflow_runs"]]
                    return data

                self.assertFalse(pp.plan(REPO, patched)["build"])

    def test_builds_nothing_without_a_stable_release(self):
        fake = Fake(count=10, releases=[preview("v1.0.1-preview.1", 1)], runs=[(10, "success")])
        result = self.plan(fake)
        self.assertFalse(result["build"])
        self.assertIn("no stable release", result["why"])

    def test_builds_nothing_when_the_release_has_the_commit(self):
        fake = Fake(count=10, tags={"v1.0.0": 10}, releases=[stable("v1.0.0")], runs=[(10, "success")])
        result = self.plan(fake)
        self.assertFalse(result["build"])
        self.assertIn("already in the release v1.0.0", result["why"])

    def test_builds_nothing_when_the_release_is_newer_than_the_commit(self):
        fake = Fake(count=10, tags={"v1.0.0": 9}, releases=[stable("v1.0.0")], runs=[(7, "success")])
        self.assertFalse(self.plan(fake)["build"])

    def test_builds_nothing_when_the_newest_preview_has_the_commit(self):
        fake = Fake(count=10, tags={"v1.0.0": 4, "v1.0.1-preview.6": 10},
                    releases=[stable("v1.0.0"), preview("v1.0.1-preview.6", 19)], runs=[(10, "success")])
        result = self.plan(fake)
        self.assertFalse(result["build"])
        self.assertIn("already in the preview v1.0.1-preview.6", result["why"])

    def test_builds_when_main_moved_past_the_newest_preview(self):
        fake = Fake(count=12, tags={"v1.0.0": 4, "v1.0.1-preview.6": 10},
                    releases=[stable("v1.0.0"), preview("v1.0.1-preview.6", 19)], runs=[(12, "success")])
        result = self.plan(fake)
        self.assertTrue(result["build"])
        self.assertEqual(result["version"], "1.0.1-preview.8")
        self.assertIn("newer than the v1.0.1-preview.6 preview", result["why"])

    def test_a_draft_preview_does_not_count_as_built(self):
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0"), preview("v1.0.1-preview.6", 19, draft=True)],
                    runs=[(10, "success")])
        self.assertTrue(self.plan(fake)["build"])

    def test_n_above_98_stops(self):
        fake = Fake(count=120, tags={"v1.0.0": 20}, releases=[stable("v1.0.0")], runs=[(120, "success")])
        with self.assertRaises(pp.PlanError) as e:
            self.plan(fake)
        self.assertIn("Make a release first", str(e.exception))

    def test_n_of_98_builds_and_n_of_99_stops(self):
        fake = Fake(count=100, tags={"v1.0.0": 2}, releases=[stable("v1.0.0")], runs=[(100, "success")])
        self.assertEqual(self.plan(fake)["version"], "1.0.1-preview.98")
        fake = Fake(count=101, tags={"v1.0.0": 2}, releases=[stable("v1.0.0")], runs=[(101, "success")])
        with self.assertRaises(pp.PlanError):
            self.plan(fake)

    def test_a_commit_that_left_main_is_not_built(self):
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")], runs=[(11, "success")])
        fake.history = list(range(1, 11))
        original = fake.__call__

        def patched(path, method="GET"):
            if path.startswith(f"/repos/{REPO}/compare/{sha(11)}"):
                return {"status": "diverged", "ahead_by": 1, "commits": []}
            return original(path, method)

        result = pp.plan(REPO, patched)
        self.assertFalse(result["build"])
        self.assertIn("no longer on main", result["why"])

    def test_a_commit_without_this_script_is_not_built(self):
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")], runs=[(10, "success")], probe=False)
        result = self.plan(fake)
        self.assertFalse(result["build"])
        self.assertIn("older than previews", result["why"])
        self.assertTrue(self.plan(fake, probe=False)["build"])

    def test_a_red_newest_commit_with_an_older_one_already_previewed_builds_nothing(self):
        """The everyday form of acceptance criterion 3: main moved, but only to a commit that failed CI."""
        fake = Fake(count=10, tags={"v1.0.0": 4, "v1.0.1-preview.4": 8},
                    releases=[stable("v1.0.0"), preview("v1.0.1-preview.4", 19)],
                    runs=[(10, "failure"), (9, None), (8, "success")])
        result = self.plan(fake)
        self.assertFalse(result["build"])
        self.assertIn("already in the preview v1.0.1-preview.4", result["why"])

    def test_a_red_newest_commit_with_a_new_older_green_one_builds_the_green_one(self):
        """The owner's reading of the Scope: the newest commit whose CI passed, not only the newest commit."""
        fake = Fake(count=10, tags={"v1.0.0": 4, "v1.0.1-preview.2": 6},
                    releases=[stable("v1.0.0"), preview("v1.0.1-preview.2", 19)],
                    runs=[(10, "failure"), (8, "success")])
        result = self.plan(fake)
        self.assertEqual(result["commit"], sha(8))
        self.assertEqual(result["version"], "1.0.1-preview.4")

    def test_a_change_to_the_build_files_after_the_commit_stops_the_build(self):
        for name in (".github/workflows/build-apk.yml", ".github/scripts/release.py", ".github/actions/setup-android/action.yml",
                     "buildSrc/src/main/kotlin/V.kt", "gradle/libs.versions.toml", "app/build.gradle.kts",
                     "build.gradle.kts", "settings.gradle.kts", "gradle.properties"):
            with self.subTest(name=name):
                fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")], runs=[(9, "success")],
                            changed={10: [name]})
                result = self.plan(fake)
                self.assertFalse(result["build"])
                self.assertIn("other build files than main", result["why"])
                self.assertIn(name, result["why"])

    def test_a_change_after_the_commit_that_is_not_a_build_file_does_not_stop_it(self):
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")], runs=[(9, "success")],
                    changed={10: ["app/src/main/kotlin/Foo.kt", "docs/releasing.md", "README.md", "site/build.py"]})
        self.assertTrue(self.plan(fake)["build"])

    def test_a_change_in_or_before_the_commit_is_not_a_difference(self):
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")], runs=[(9, "success")],
                    changed={9: [".github/workflows/preview.yml"], 5: ["buildSrc/x.kt"]})
        self.assertTrue(self.plan(fake)["build"])

    def test_the_newest_commit_itself_has_the_build_files_of_main(self):
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")], runs=[(10, "success")],
                    changed={10: [".github/workflows/preview.yml"]})
        self.assertTrue(self.plan(fake)["build"])

    def test_a_renamed_build_file_counts(self):
        self.assertEqual(pp.build_files_moved({"files": [{"filename": "docs/x.md", "previous_filename": ".github/a.yml"}]}),
                         ".github/a.yml")

    def test_a_cut_short_list_of_files_counts_as_a_difference(self):
        files = [{"filename": f"app/src/F{i}.kt"} for i in range(300)]
        self.assertIn("300", pp.build_files_moved({"files": files}))
        self.assertIsNone(pp.build_files_moved({"files": files[:299]}))
        self.assertIsNone(pp.build_files_moved({}))

    def test_makes_only_read_requests(self):
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=[stable("v1.0.0")], runs=[(10, "success")])
        self.plan(fake)
        self.assertEqual({method for method, _ in fake.calls}, {"GET"})

    def test_reads_more_than_one_page_of_releases(self):
        many = [stable(f"v0.{i % 90}.{i // 90}", 1) for i in range(150)]
        fake = Fake(count=10, tags={"v1.0.0": 4}, releases=many + [stable("v1.0.0")], runs=[(10, "success")])
        fake.tags.update({r["tag_name"]: 1 for r in many})
        self.assertEqual(self.plan(fake)["base"], "v1.0.0")


class NotesTests(unittest.TestCase):
    def test_lists_the_commits_since_the_release_newest_first(self):
        fake = Fake(count=8, tags={"v1.0.0": 5})
        text = pp.notes(REPO, fake, "1.0.1-preview.3", sha(8), "v1.0.0")
        self.assertIn("Hopscreen-1.0.1-preview.3.apk", text)
        self.assertIn("## Changes since v1.0.0", text)
        self.assertLess(text.index("change 8"), text.index("change 7"))
        self.assertLess(text.index("change 7"), text.index("change 6"))
        self.assertNotIn("change 5", text)
        self.assertNotIn("\nbody", text)  # the subject line only
        self.assertIn("`0000000` `change 8`", text)
        self.assertIn("SHA256SUMS.txt", text)
        self.assertIn("releases/latest", text)

    def test_a_subject_cannot_mention_a_user_open_a_tag_or_leave_its_code_span(self):
        self.assertNotIn("@name", pp.clean("fix @name <b>"))
        self.assertIn("@\u200bname", pp.clean("fix @name"))  # the zero-width space is written as an escape here
        self.assertNotIn("<b>", pp.clean("fix @name <b>"))
        self.assertNotIn("`", pp.clean("fix `x` [a](http://example.com)"))

    def test_a_subject_with_a_link_sits_in_a_code_span(self):
        class Linked(Fake):
            def __call__(self, path, method="GET"):
                data = super().__call__(path, method)
                if data and data.get("commits"):
                    data["commits"][0]["commit"]["message"] = "see [here](http://example.com) `x`"
                return data
        text = pp.notes(REPO, Linked(count=8, tags={"v1.0.0": 7}), "1.0.1-preview.1", sha(8), "v1.0.0")
        self.assertIn("`see [here](http://example.com) 'x'`", text)

    def test_refuses_a_bad_version_or_commit(self):
        fake = Fake(count=8, tags={"v1.0.0": 5})
        for version, commit, base in (("1.0.1", sha(8), "v1.0.0"), ("1.0.1-preview.3", "abc", "v1.0.0"),
                                      ("1.0.1-preview.3", sha(8), "1.0.0"), ("1.0.1-preview.3", sha(8), "v1.0.1-preview.2")):
            with self.subTest(version=version, commit=commit, base=base), self.assertRaises(pp.PlanError):
                pp.notes(REPO, fake, version, commit, base)


class PruneTests(unittest.TestCase):
    def days_ago(self, n):
        return (NOW - timedelta(days=n)).strftime("%Y-%m-%dT%H:%M:%SZ")

    def rel(self, tag, days, **kw):
        base = preview(tag, 1, kw.get("draft", False)) if "-preview." in tag and kw.get("pre", True) else stable(tag)
        base.update({"published_at": None if kw.get("draft") else self.days_ago(days), "created_at": self.days_ago(days)})
        base.update({k: v for k, v in kw.items() if k not in ("pre",)})
        base["id"] = abs(hash(tag)) % 10**6
        return base

    def test_deletes_previews_older_than_7_days_except_the_newest(self):
        releases = [self.rel("v1.0.1-preview.9", 1), self.rel("v1.0.1-preview.5", 8), self.rel("v1.0.1-preview.4", 9),
                    self.rel("v1.0.1-preview.3", 6)]
        self.assertEqual([r["tag_name"] for r in pp.stale(releases, NOW)], ["v1.0.1-preview.5", "v1.0.1-preview.4"])

    def test_keeps_the_newest_preview_even_when_it_is_old(self):
        releases = [self.rel("v1.0.1-preview.9", 30), self.rel("v1.0.1-preview.5", 40)]
        self.assertEqual([r["tag_name"] for r in pp.stale(releases, NOW)], ["v1.0.1-preview.5"])

    def test_the_newest_is_by_version_not_by_date_or_list_position(self):
        releases = [self.rel("v1.0.2-preview.1", 20), self.rel("v1.0.1-preview.98", 10)]
        self.assertEqual([r["tag_name"] for r in pp.stale(releases, NOW)], ["v1.0.1-preview.98"])

    def test_the_boundary_is_7_days(self):
        releases = [self.rel("v1.0.1-preview.9", 0), self.rel("v1.0.1-preview.5", 7), self.rel("v1.0.1-preview.4", 8)]
        self.assertEqual([r["tag_name"] for r in pp.stale(releases, NOW)], ["v1.0.1-preview.4"])

    def test_never_a_stable_release(self):
        releases = [self.rel("v1.0.0", 400), self.rel("v1.0.1", 300), self.rel("v1.0.2-preview.2", 1),
                    self.rel("v1.0.2-preview.1", 10)]
        gone = [r["tag_name"] for r in pp.stale(releases, NOW)]
        self.assertEqual(gone, ["v1.0.2-preview.1"])
        self.assertNotIn("v1.0.0", gone)

    def test_only_when_there_is_no_preview_nothing_is_deleted(self):
        self.assertEqual(pp.stale([self.rel("v1.0.0", 400)], NOW), [])
        self.assertEqual(pp.stale([], NOW), [])

    def test_other_pre_releases_and_a_stable_with_a_preview_tag_are_not_touched(self):
        releases = [self.rel("v1.0.0", 400), {**self.rel("v1.1.0-rc.1", 90), "prerelease": True},
                    {**self.rel("v1.0.1-preview.2", 90), "prerelease": False}, self.rel("v1.0.1-preview.9", 1)]
        self.assertEqual(pp.stale(releases, NOW), [])

    def test_a_draft_is_never_the_one_kept_and_goes_when_old(self):
        releases = [self.rel("v1.0.1-preview.9", 1), self.rel("v1.0.1-preview.10", 20, draft=True)]
        self.assertEqual([r["tag_name"] for r in pp.stale(releases, NOW)], ["v1.0.1-preview.10"])

    def test_prune_deletes_the_release_and_its_tag(self):
        releases = [self.rel("v1.0.0", 400), self.rel("v1.0.1-preview.9", 1), self.rel("v1.0.1-preview.5", 8)]
        fake = Fake(releases=releases)
        gone = pp.prune(REPO, fake, NOW)
        self.assertEqual(gone, ["v1.0.1-preview.5"])
        deletes = [path for method, path in fake.calls if method == "DELETE"]
        self.assertEqual(len(deletes), 2)
        self.assertEqual(deletes[0], f"/repos/{REPO}/git/refs/tags/v1.0.1-preview.5")  # the tag first
        self.assertTrue(deletes[1].startswith(f"/repos/{REPO}/releases/"))

    def test_prune_removes_a_draft_without_a_tag(self):
        releases = [self.rel("v1.0.1-preview.9", 1), self.rel("v1.0.1-preview.5", 20, draft=True)]
        fake = Fake(releases=releases)
        self.assertEqual(pp.prune(REPO, fake, NOW), ["v1.0.1-preview.5"])
        self.assertEqual(len([1 for method, _ in fake.calls if method == "DELETE"]), 1)

    def test_a_tag_that_is_already_gone_is_fine(self):
        releases = [self.rel("v1.0.1-preview.9", 1), self.rel("v1.0.1-preview.5", 8)]
        fake = Fake(releases=releases)

        def api(path, method="GET"):
            if method == "DELETE" and "git/refs" in path:
                raise pp.GitHubError(422, "Reference does not exist")
            return fake(path, method)

        self.assertEqual(pp.prune(REPO, api, NOW), ["v1.0.1-preview.5"])

    def test_another_error_while_deleting_a_tag_is_raised(self):
        releases = [self.rel("v1.0.1-preview.9", 1), self.rel("v1.0.1-preview.5", 8)]
        fake = Fake(releases=releases)

        def api(path, method="GET"):
            if method == "DELETE" and "git/refs" in path:
                raise pp.GitHubError(403, "forbidden")
            return fake(path, method)

        with self.assertRaises(pp.GitHubError):
            pp.prune(REPO, api, NOW)

    def test_a_failed_tag_deletion_leaves_the_release_so_the_next_run_retries(self):
        """The release is deleted after its tag. Then a failure never leaves a tag that no later run lists."""
        releases = [self.rel("v1.0.1-preview.9", 1), self.rel("v1.0.1-preview.5", 8)]
        fake = Fake(releases=releases)

        def api(path, method="GET"):
            if method == "DELETE" and "git/refs" in path:
                raise pp.GitHubError(403, "forbidden")
            return fake(path, method)

        with self.assertRaises(pp.GitHubError):
            pp.prune(REPO, api, NOW)
        self.assertEqual([m for m, _ in fake.calls if m == "DELETE"], [])  # the release was not deleted
        self.assertEqual(pp.stale(releases, NOW)[0]["tag_name"], "v1.0.1-preview.5")  # the next run finds it again

    def test_a_dry_run_deletes_nothing(self):
        releases = [self.rel("v1.0.1-preview.9", 1), self.rel("v1.0.1-preview.5", 8)]
        fake = Fake(releases=releases)
        self.assertEqual(pp.prune(REPO, fake, NOW, dry_run=True), ["v1.0.1-preview.5"])
        self.assertEqual({method for method, _ in fake.calls}, {"GET"})

    def test_prune_with_nothing_to_delete_makes_no_delete(self):
        fake = Fake(releases=[self.rel("v1.0.0", 400), self.rel("v1.0.1-preview.9", 1)])
        self.assertEqual(pp.prune(REPO, fake, NOW), [])
        self.assertEqual({method for method, _ in fake.calls}, {"GET"})


if __name__ == "__main__":
    unittest.main()
