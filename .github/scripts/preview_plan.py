"""Helpers for .github/workflows/preview.yml: whether to build a preview, its version and notes, and the removal of
old previews (docs/releasing.md, AgDR-0009). The workflow runs it; the app does not.

  plan    once a day: the newest commit on main whose Android CI run passed is built, unless the newest stable
          release or the newest preview already contains it. Gives build=true|false, version, commit, base and
          why, as step outputs. Stops with a message when main is 99 or more commits past the release.
  notes   the text of a preview's pre-release: the commits since the release it follows.
  prune   deletes preview pre-releases and their tags once they are 7 days old, always keeping the newest one.
          A stable release is never touched.

Versions: a stable release is X.Y.Z (tag vX.Y.Z). A preview is X.Y.(Z+1)-preview.N, where X.Y.Z is the newest
stable release and N is the number of commits on main since that release's tag, from 1 to 98 (tag
vX.Y.(Z+1)-preview.N). So 1.0.0 < 1.0.1-preview.1 < 1.0.1-preview.98 < 1.0.1 < 1.0.2-preview.1, and the version
codes (AgDR-0009) sort the same way. A preview's pre-release targets the full SHA of its commit.

Only the standard library is needed. The script talks to GitHub's REST API with GITHUB_TOKEN: read access for plan
and notes, contents: write for prune. Nothing is checked out, so no clone is needed to count the commits. To see
what it would do, read-only (the token comes from the environment and is never printed):
    GITHUB_TOKEN=$(gh auth token) python3 -I .github/scripts/preview_plan.py plan --repo OWNER/NAME
    GITHUB_TOKEN=$(gh auth token) python3 -I .github/scripts/preview_plan.py prune --repo OWNER/NAME --dry-run
Errors print as "::error::" lines, so GitHub shows them on the run. Exit status: 0 when fine, 1 when not.
"""
import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone

API = "https://api.github.com"
# [0-9], not \d: in Python \d also matches the digits of other scripts, and the version scheme takes ASCII digits only
STABLE = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)")
PREVIEW = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)-preview\.([1-9][0-9]*)")
SHA = re.compile(r"[0-9a-f]{40}")
MAX_N = 98  # AgDR-0009: N = 99 is a stable release
KEEP_DAYS = 7
CI = "android-ci.yml"  # the workflow that tests every push to main
BRANCH = "main"
# The files that the build takes from the built commit while build-apk.yml comes from main (see build_files_moved)
BUILD_FILES = (".github/", "buildSrc/", "gradle/", "build.gradle.kts", "app/build.gradle.kts", "settings.gradle.kts",
               "gradle.properties")
SELF = ".github/scripts/preview_plan.py"  # a commit without this file can't build a preview (see plan)


class PlanError(Exception):
    """A problem the owner can fix; its text goes to the run as an error."""


# ---- versions ------------------------------------------------------------------------------------

def tag_version(tag):
    """The version a tag names (v1.0.0 -> 1.0.0), or None."""
    if isinstance(tag, str) and tag.startswith("v") and (STABLE.fullmatch(tag[1:]) or PREVIEW.fullmatch(tag[1:])):
        return tag[1:]
    return None


def order(version):
    """A sort key for a version, None for anything else. A preview sorts after the release before it and before
    its own release: (X, Y, Z, N) with N from 1 to 98 for a preview and 99 for a stable release."""
    m = STABLE.fullmatch(version or "")
    if m:
        return (*map(int, m.groups()), 99)
    m = PREVIEW.fullmatch(version or "")
    if m:
        return tuple(map(int, m.groups()))
    return None


def is_release(r):
    """A published stable release (not a draft or a pre-release) of a version X.Y.Z."""
    return not r.get("draft") and not r.get("prerelease") and bool(STABLE.fullmatch(tag_version(r.get("tag_name")) or ""))


def is_preview(r):
    """A preview pre-release; a draft too, which is what a publication that failed half-way leaves."""
    return bool(r.get("prerelease")) and bool(PREVIEW.fullmatch(tag_version(r.get("tag_name")) or ""))


def newest(releases):
    return max(releases, key=lambda r: order(tag_version(r["tag_name"])), default=None)


def next_patch(version):
    x, y, z = map(int, STABLE.fullmatch(version).groups())
    if z >= 99:
        raise PlanError(f"The next preview after {version} would be {x}.{y}.{z + 1}, but PATCH stays at 99 or lower "
                        "(AgDR-0006). Make a new minor or major release first.")
    return f"{x}.{y}.{z + 1}"


def preview_version(base, n):
    """The version of the preview N commits after the stable release `base`."""
    if not 1 <= n <= MAX_N:
        raise PlanError(f"main is {n} commits past v{base}, and a preview can number only 1 to {MAX_N}. "
                        "Make a release first (docs/releasing.md).")
    return f"{next_patch(base)}-preview.{n}"


# ---- GitHub --------------------------------------------------------------------------------------

class GitHubError(Exception):
    def __init__(self, status, message):
        super().__init__(f"HTTP {status}: {message}")
        self.status = status


def call(token, path, method="GET"):
    """One request to GitHub's API."""
    headers = {"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28",
               "User-Agent": "hopscreen-preview-plan"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    try:
        with urllib.request.urlopen(urllib.request.Request(API + path, method=method, headers=headers),
                                    timeout=60) as resp:
            data = resp.read()
    except urllib.error.HTTPError as e:
        raise GitHubError(e.code, e.read().decode(errors="replace")[:300]) from None
    return json.loads(data) if data else None


def quote(name):
    return urllib.parse.quote(name, safe="")


def list_releases(repo, api):
    """Every release, drafts included when the token may see them."""
    found, page = [], 1
    while True:
        batch = api(f"/repos/{repo}/releases?per_page=100&page={page}")
        found += batch
        if len(batch) < 100:
            return found
        page += 1


def compare(repo, api, base, head):
    """GitHub's comparison of two refs: status is "ahead" when head is newer than base, "identical", "behind" when
    head is older, or "diverged"; ahead_by counts the commits that head has and base has not."""
    return api(f"/repos/{repo}/compare/{quote(base)}...{quote(head)}?per_page=1")


def build_files_moved(comparison):
    """The first build file that differs between a commit and the head of main, from GitHub's comparison of the
    two, or None. The reusable workflow build-apk.yml comes from main's head, but the checkout, release.py and the
    setup action come from the built commit, so a preview is built only when they are the same. GitHub lists at
    most 300 files; a full list may be cut short, so it counts as a difference."""
    files = comparison.get("files") or []
    for f in files:
        names = [f.get("filename", ""), f.get("previous_filename") or ""]
        for name in names:
            if name.startswith(BUILD_FILES):
                return name
    return "(more than 300 files changed)" if len(files) >= 300 else None


def tested(run, repo):
    """A CI run that passed for a push to main of this repository. Its conclusion is that of all its jobs. A pull
    request from a fork whose branch is also called main is not one, nor is a run still going or one that failed."""
    return (run.get("event") == "push" and run.get("head_branch") == BRANCH and run.get("conclusion") == "success"
            and bool(SHA.fullmatch(run.get("head_sha") or ""))
            and str((run.get("head_repository") or {}).get("full_name", "")).lower() == repo.lower())


# ---- the subcommands -----------------------------------------------------------------------------

def plan(repo, api, probe=True):
    """The daily decision: {"build": bool, "why": str, "version", "commit", "base", "n"} (None when not building)."""
    def no(why):
        return {"build": False, "why": why, "version": None, "commit": None, "base": None, "n": None}

    releases = list_releases(repo, api)
    base = newest([r for r in releases if is_release(r)])
    if base is None:
        return no("there is no stable release yet, and previews follow one")
    runs = api(f"/repos/{repo}/actions/workflows/{CI}/runs?branch={BRANCH}&event=push&status=success&per_page=30")
    run = next((r for r in runs.get("workflow_runs", []) if tested(r, repo)), None)
    if run is None:
        return no(f"no recent commit on {BRANCH} has passed {CI}")
    commit = run["head_sha"]
    moved = compare(repo, api, commit, BRANCH)
    if moved["status"] not in ("ahead", "identical"):
        return no(f"{commit[:7]}, the newest commit whose CI passed, is no longer on {BRANCH}")
    changed = build_files_moved(moved)
    if changed:
        return no(f"{commit[:7]}, the newest commit whose CI passed, has other build files than {BRANCH} "
                  f"({changed} changed). The next commit that passes CI is built.")
    if probe:
        # a commit from before previews has no way to take a preview version, so it would build a stable name
        try:
            api(f"/repos/{repo}/contents/{SELF}?ref={commit}")
        except GitHubError as e:
            if e.status != 404:
                raise
            return no(f"{commit[:7]}, the newest commit whose CI passed, is older than previews")
    preview = newest([r for r in releases if is_preview(r) and not r.get("draft")])
    for kind, rel in (("release", base), ("preview", preview)):
        if rel is not None and compare(repo, api, rel["tag_name"], commit)["status"] in ("identical", "behind"):
            return no(f"{commit[:7]}, the newest commit whose CI passed, is already in the {kind} {rel['tag_name']}")
    base_version = tag_version(base["tag_name"])
    n = compare(repo, api, base["tag_name"], commit)["ahead_by"]
    version = preview_version(base_version, n)
    since = f"the {preview['tag_name']} preview" if preview else f"the {base['tag_name']} release"
    return {"build": True, "why": f"{commit[:7]} passed CI and is newer than {since}", "version": version,
            "commit": commit, "base": base["tag_name"], "n": n}


def clean(subject):
    """A commit subject for Markdown notes, to sit in a code span: no mention, no HTML tag, no backtick."""
    return subject.replace("@", "@\u200b").replace("<", "&lt;").replace("`", "'").strip()


def notes(repo, api, version, commit, base):
    """The Markdown of a preview's pre-release."""
    if not PREVIEW.fullmatch(version) or not SHA.fullmatch(commit) or not STABLE.fullmatch(tag_version(base) or ""):
        raise PlanError("notes: needs a preview version, a full commit SHA and the tag of a stable release")
    url = f"https://github.com/{repo}"
    found = api(f"/repos/{repo}/compare/{quote(base)}...{commit}?per_page=100")
    rows = [f"- `{c['sha'][:7]}` `{clean(c['commit']['message'].split(chr(10), 1)[0])}`" for c in reversed(found["commits"])]
    if len(rows) < found["ahead_by"]:
        rows.append(f"- and {found['ahead_by'] - len(rows)} more ([the full list]({url}/compare/{base}...{commit}))")
    return "\n".join([
        f"A preview of Hopscreen, built automatically from commit [{commit[:7]}]({url}/commit/{commit}) on {BRANCH}. "
        f"CI passed for this commit, but nobody has tried this build in a car. For everyday use take the "
        f"[latest release]({url}/releases/latest).",
        "",
        "## Download",
        "",
        f"1. Download **Hopscreen-{version}.apk** below.",
        '2. Open it on your phone and tap Install. It is signed with the release key, so it installs over a release '
        "and keeps your settings. The next release installs over it the same way.",
        "",
        "To check the file, compare its SHA-256 with the line in `SHA256SUMS.txt`.",
        "",
        f"## Changes since {base}",
        "",
        *rows,
        "",
        f"A new preview is built each day when {BRANCH} has changed and CI has passed. Previews are removed after "
        f"{KEEP_DAYS} days, except the newest.",
        ""])


def stale(releases, now, days=KEEP_DAYS):
    """The preview pre-releases to delete: older than `days`, except the newest published one. A stable release is
    never in the list, nor is any other pre-release."""
    previews = [r for r in releases if is_preview(r)]
    keep = newest([r for r in previews if not r.get("draft")])
    cutoff = now - timedelta(days=days)

    def when(r):
        return datetime.fromisoformat((r.get("published_at") or r["created_at"]).replace("Z", "+00:00"))

    return [r for r in previews if r is not keep and when(r) < cutoff]


def prune(repo, api, now, days=KEEP_DAYS, dry_run=False):
    """Deletes the stale previews and their tags; returns their tags. The tag goes first: when its deletion fails (a
    tag rule, say), the release is still there and the next run tries again. The other order could leave a tag with
    no release, which no later run would list."""
    gone = []
    for r in stale(list_releases(repo, api), now, days):
        if not dry_run:
            if not r.get("draft"):  # a draft has no tag of its own
                try:
                    api(f"/repos/{repo}/git/refs/tags/{quote(r['tag_name'])}", "DELETE")
                except GitHubError as e:
                    if e.status not in (404, 422):  # already gone
                        raise
            api(f"/repos/{repo}/releases/{r['id']}", "DELETE")
        gone.append(r["tag_name"])
    return gone


def output(**values):
    """Step outputs: into $GITHUB_OUTPUT in a workflow, else printed."""
    lines = "".join(f"{k}={'' if v is None else str(v).lower() if isinstance(v, bool) else str(v).replace(chr(10), ' ')}\n"
                    for k, v in values.items())
    if os.environ.get("GITHUB_OUTPUT"):
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as f:
            f.write(lines)
    else:
        sys.stdout.write(lines)


def summary(text):
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
            f.write(text + "\n")


def main(argv=None):
    ap = argparse.ArgumentParser(description=(__doc__ or "").split("\n\n")[0])
    sub = ap.add_subparsers(dest="command", required=True)
    p = sub.add_parser("plan", help="whether to build a preview today, and its version (read-only)")
    p.add_argument("--no-probe", action="store_true",
                   help="skip the check that the commit has this script; for a read-only look before it is on main")
    p = sub.add_parser("notes", help="the text of a preview's pre-release")
    p.add_argument("--version", required=True)
    p.add_argument("--commit", required=True)
    p.add_argument("--base", required=True, help="the tag of the release the preview follows, such as v1.0.0")
    p.add_argument("--out", required=True)
    p = sub.add_parser("prune", help="delete preview pre-releases older than 7 days, except the newest")
    p.add_argument("--days", type=int, default=KEEP_DAYS)
    p.add_argument("--dry-run", action="store_true", help="only list what would be deleted")
    for p in sub.choices.values():
        p.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY"), help="OWNER/NAME")
    args = ap.parse_args(argv)
    if not args.repo:
        print("::error::needs --repo (or GITHUB_REPOSITORY)")
        return 1
    token = os.environ.get("GITHUB_TOKEN")
    api = lambda path, method="GET": call(token, path, method)
    try:
        if args.command == "plan":
            result = plan(args.repo, api, probe=not args.no_probe)
            summary(f"Preview: {'building ' + result['version'] if result['build'] else 'nothing to build'} "
                    f"({result['why']})")
            output(build=result["build"], version=result["version"], commit=result["commit"], base=result["base"],
                   why=result["why"])
        elif args.command == "notes":
            with open(args.out, "w", encoding="utf-8") as f:
                f.write(notes(args.repo, api, args.version, args.commit, args.base))
        else:
            if not token and not args.dry_run:
                raise PlanError("prune: needs GITHUB_TOKEN with contents: write")
            gone = prune(args.repo, api, datetime.now(timezone.utc), args.days, args.dry_run)
            summary(f"Previews {'that would be ' if args.dry_run else ''}removed: {', '.join(gone) or 'none'}")
    except (PlanError, GitHubError) as e:
        print(f"::error::{e}".replace("\r", " ").replace("\n", " "))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
