# Build the website as a static site with the Python standard library, publish it with GitHub Actions, and show the owner's supplied third-party logos

**Ticket**: #37
**Date**: 2026-12-05
**Status**: accepted (PR for #37). Updated by [AgDR-0019](AgDR-0019-usage-counts-aptabase.md) (#162): the site will send page views and download clicks to Aptabase in the EU, and its CSP will allow that one host. The website build ticket of AgDR-0019 makes the change.

## Context

- Issue #37 asks for a website for Hopscreen on GitHub Pages, in English and in Egyptian Arabic, with a download area, a troubleshooting page and a privacy page.
- The repository is a Kotlin Android app. It has no web toolchain and no Node project. The owner wants nothing added that needs a package registry.
- The site must work with no JavaScript. The only script is a small one that adds a theme button.
- The download must follow the latest release by itself and must not show a file that is not the release's APK.
- The owner wants a test suite that runs offline, in CI and on a laptop, and that fails when the site breaks. The owner's other project, Sedjem, has such a suite for its site.
- On 2026-12-05 the owner chose a monochrome look from the app's own palette, IBM Plex type, a logo slot for every car maker and phone-link app, and a privacy page that is a stub for now.
- The owner decided to show the logos of car makers and of Android Auto next to the claims about them, and supplied the files. The README already names these brands, so the site names them too.

## Options Considered

How to build the site:

| Option | For | Against |
|--------|-----|---------|
| Static site generator or framework (Astro, Jekyll, Hugo) | Many features | A new toolchain, a lock file and updates to keep; far more than five pages need |
| Hand-written HTML | No build | Two languages and many repeated parts drift apart |
| **A Python script (standard library only) that fills templates from one copy file for each language** | No install, no network, short, the tests can import it | We write the small build ourselves |

How to publish it:

| Option | For | Against |
|--------|-----|---------|
| A `gh-pages` branch | Simple | A branch of generated files; no tests gate the publication |
| **GitHub Actions with the `github-pages` environment** | The build and the tests run before the site changes; one workflow; deploys from `main` only | Pages must be set to "GitHub Actions" once, by the owner |

How to show a third-party logo:

| Option | For | Against |
|--------|-----|---------|
| Name in type only | No trademark question | Weaker for owners who look for their car's brand |
| Download logos in the build | Always current | The build fetches from the web; the files are not reviewed |
| **Logo files supplied by the owner, committed under `site/logos/`, shown with a text fallback** | Reviewed files; the build never fetches; a missing file still shows the name | The owner carries the trademark risk (below) |

## Decision

- `site/build.py` builds `_site/` with the Python standard library. The copy is in `site/copy/en.toml` and `ar.toml`, the pages are in `site/templates/`, and one stylesheet and one small script are copied as they are. The share pictures, the icons and the favicon are drawn in code from the app's mark (`site/art.py`).
- Tokens (colours, font sizes, radii) are in `site/DESIGN.md`. The stylesheet uses only those.
- IBM Plex is self-hosted as WOFF2 under the SIL Open Font License; the licence is in `site/fonts/`.
- `.github/workflows/pages.yml` builds and tests on a pull request that changes the site, its tests or the workflow. It deploys on a push to `main` that changes them, on a published release, and by hand. Only `main` deploys. A release event runs on the release's tag, so the release job asks for a run on `main`. Every action is pinned to a full commit SHA, and the top-level `permissions` is empty.
- The build reads the latest release (details through the API, and `SHA256SUMS.txt` only when GitHub has no digest). Before the first release, the download area says there is no release and links the Releases page and the build steps. A release that does not name an APK on `github.com` for this repository is not used.
- The offline tests are in `site/tests/` (standard library `unittest`). They parse every page strictly, follow every local address, refuse any address on another site, check tokens and contrast, check both languages for the same structure, and check the workflow text. They build the site with and without a release.
- Logos: the files in `site/logos/` were supplied by the owner. Each shows with the brand's name as its alternative text. The white form shows on the dark theme and the dark form on the light theme. A slot with no file (today Livan, CarbitLink and QDLink) shows the name in type. The build never downloads a logo. A test checks that every logo file is used, has alt text, and holds only shapes (no metadata, comment, script or address).
- Logo colours are the brands' own and are not palette tokens. The colour test leaves `site/logos/*.svg` out, and `DESIGN.md` says so.
- Every footer says: "Names and logos belong to their owners. Hopscreen is not affiliated with them."

## Consequences

- **Trademark risk.** The logos are other companies' marks. We have no licence from them. We use them to name the cars and apps that Hopscreen works with, and we say that we are not affiliated. A brand owner can still object. If one does, delete that brand's two files; the slot then shows the name in type with no other change. The owner made this choice and carries the risk.
- The owner must set Pages to use GitHub Actions (Settings, Pages) before the first deploy. Until then the workflow's deploy job fails and the build and test job still passes.
- A release that a workflow publishes with the workflow's own token starts no workflow. A release workflow added later must also start the Pages workflow.
- The site has no analytics, no cookies and no third-party requests. The privacy page is a stub; the privacy criterion of #37 is not met until the notice is written.
  Updated by AgDR-0019: after its website build ticket, the site sends page views and download clicks to `https://eu.aptabase.com`, with `connect-src` for that host in the CSP. The site tests then allow that one host. It still sets no cookie and stores nothing. A build without the key `SITE_COUNTS_KEY` leaves the script out.
  Updated on 2026-12-14 (#173): the privacy page is no longer a stub. It holds the full notice in both languages: the app's usage counts, this website's counts, location, the phone's logs and the other services.
- Adding or renaming a build input needs a matching path in the workflow. A test checks that every file under `site/` is covered.

## Artifacts

- Issue #37
- `site/build.py`, `site/art.py`, `site/DESIGN.md`, `site/copy/`, `site/templates/`, `site/site.css`, `site/site.js`, `site/fonts/`, `site/logos/`
- `site/tests/test_site.py`, `site/tests/support.py`
- `.github/workflows/pages.yml`
