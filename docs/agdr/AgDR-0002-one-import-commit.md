# One import commit in place of the imported history

**Ticket**: #32
**Date**: 2026-12-04
**Status**: executed

## Context

- Hopscreen started as a copy of an app that this file calls the parent app. The parent app is based on an older app, the original app. Both are GPL-3.0. The README Credits section names them.
- On 4 Dec 2026, `main` had 287 commits. 279 came with the imported code: 160 by the author of the original app and 119 by the author of the parent app, with co-author trailers in 128 of them. 8 were the owner's.
- GitHub builds the repository's Contributors list from the commits on the default branch. No setting hides an entry, so the list showed the imported history's authors and the tool named in the trailers.
- The owner wants the list to show Hopscreen's own work. The README Credits section is where the origins are credited (decision recorded on #15).
- GPL-3.0 requires the copyright notices of the original authors to stay with the code.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| Leave the history as it is | No force-push; full `git blame` | The list keeps all three names |
| Remove only the co-author trailers | The real authors keep their commits | Two of the three names stay; all SHAs change anyway |
| Write the owner's name into the imported commits | Keeps the commit history | States wrongly who wrote that code |
| **One import commit that holds the imported code, with the owner's commits replayed on top** | All three names go; the commit message and the README credit the origins openly | All SHAs change; `git blame` and `git bisect` stop at the import commit |

## Decision

- Replace the 279 imported commits with one root commit, `chore(GH-32): import the GPL-3.0 code base`. Its tree is the tree of the last imported commit (the parent app's `dcc80da`). Its message names both apps and both authors in plain text, with no trailers.
- Replay the owner's commits on top. The tree of the new `main` is the same as the tree of the old `main` (`b24faf5`).
- Force-push `main` with a lease on `b24faf5`. Delete the six `v1.x` tags and the seven old branches.
- Keep a full backup bundle of the old history on the owner's disk, outside the repository.
- Add copyright lines for the original authors to the README Credits section, and say there where the full history is.

## Consequences

- The Contributors list shows only the owner, after GitHub refreshes its cached counts.
- All commit SHAs changed. Links to old commits in earlier issue and PR comments point to commits that are no longer on `main`. GitHub keeps the refs of merged pull requests, so those pages still open.
- `git blame` and `git bisect` stop at the import commit. The history of the imported code stays in the repositories of the two earlier apps, and in the backup bundle.
- `git merge` from the two earlier apps no longer finds a common base. Changes from them come in as cherry-picks or patches, as #22 to #25 plan.
- The one commit that only the `updater-newer-only` branch had is kept as a patch next to the bundle, for #17.

## Artifacts

- Issue #32
- The import commit `4b1ab9c` and the new `main`
- `README.md`, Credits section
