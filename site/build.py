"""Build Hopscreen's website, which GitHub Pages serves at https://mohammedel-sayedahmed.github.io/Hopscreen/: the
English pages at the top and the Egyptian Arabic ones under ar/. Standard library only.

Each page is a template (site/templates/) filled with the words of copy/en.toml or copy/ar.toml, so the two languages
have the same sections by construction. There are three pages in each language, the home page, the help page
(help/) and the privacy page (privacy/: the app's usage counts, this website's counts, location, the phone's logs,
the other services and how to ask a question), and one 404 page for both. Next to them go the stylesheet, the theme script,
the fonts the stylesheet names with their licence, the favicons, the app icons and two pictures drawn from the mark in
code (art.py): the 1200 x 630 share picture the pages name, and a 1280 x 640 social preview to upload in the
repository's settings.

The download area has two states. With the latest release's details (a folder given with --release, holding
release.json from `gh api repos/OWNER/NAME/releases/latest` and, for a release without digests, SHA256SUMS.txt) it
links the release's APK and shows its version, size and SHA-256. Without them it says there is no release yet and
links the Releases page. The build never fetches anything: .github/workflows/pages.yml downloads the files first.

The anonymous counts (counts.js; the privacy page, "This website"): with --counts-key, the key of the "Hopscreen
website" app in Aptabase's EU region, every page and the 404 page load counts.js, which sends page views and download
clicks from the published host only. Without a key the build leaves the script out, so the pages send nothing. The
workflow passes the key only to a build that deploys from main.

The cars list has a slot for each third-party logo (the car makers, CarbitLink, QDLink and Android Auto). A slot
shows the logo file when site/logos/<slot>.svg or .png exists, and the name in type when it does not. The owner
supplies those files; none is ever taken from the web.

    python site/build.py [out_dir] [--release DIR] [--counts-key KEY]   # out_dir defaults to _site/ in the repository
    python -m http.server 8000 -d _site                                  # then open http://127.0.0.1:8000/ and /ar/

site/DESIGN.md records the tokens, and site/tests/test_site.py checks the result.
"""
import argparse
import html
import json
import posixpath
import re
import shutil
import struct
import sys
import tomllib
from pathlib import Path
from urllib.parse import urlsplit

sys.path.insert(0, str(Path(__file__).resolve().parent))
import art  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
SITE = ROOT / "site"
URL = "https://mohammedel-sayedahmed.github.io/Hopscreen/"
BASE = urlsplit(URL).path  # /Hopscreen/, where the 404 page finds the site's files
REPO = "https://github.com/MohammedEl-sayedAhmed/Hopscreen"
LATEST = f"{REPO}/releases"  # without the release's details, the page of the releases
# the user guide, as GitHub shows it: one file for each language
GUIDE = {"en": f"{REPO}/blob/main/docs/guide.md", "ar": f"{REPO}/blob/main/docs/guide.ar.md"}
DOWNLOADS = f"{REPO}/releases/download/"
SHA256 = re.compile(r"[0-9a-f]{64}")
STABLE = re.compile(r"v(\d+(?:\.\d+)*)")

# Each page: its kind and language, and its file in the site
PAGES = {
    ("home", "en"): "index.html", ("home", "ar"): "ar/index.html",
    ("help", "en"): "help/index.html", ("help", "ar"): "ar/help/index.html",
    ("privacy", "en"): "privacy/index.html", ("privacy", "ar"): "ar/privacy/index.html",
}
LANGS = ("en", "ar")
NOT_FOUND = "404.html"
COPIED = ("site.css", "site.js")
# The anonymous counts (counts.js): the one address they go to, the one host they may be sent from, and the form of a
# key of Aptabase's EU region. The key itself comes from the workflow; without one the counting is left out.
COUNTER = "counts.js"
COUNTS_ENDPOINT = "https://eu.aptabase.com/api/v0/event"  # one event a request
COUNTS_HOST = urlsplit(URL).hostname
COUNTS_KEY_FORMAT = re.compile(r"A-EU-[A-Za-z0-9]{1,64}")
FONTS_LICENCE = "fonts/OFL-IBM-Plex.txt"
# the fonts each language's first view needs first
PRELOAD = {"en": ("ibm-plex-sans-latin-700", "ibm-plex-sans-latin-400"),
           "ar": ("ibm-plex-sans-arabic-arabic-700", "ibm-plex-sans-arabic-arabic-400", "ibm-plex-sans-latin-700")}

# The places for third-party logos, by file name, with the name each shows in type until its file is in site/logos/
LOGOS = {"geely": "Geely", "livan": "Livan", "chery": "Chery", "baic": "BAIC", "changan": "Changan", "jetour": "Jetour",
         "jac": "JAC", "gac": "GAC", "proton": "Proton", "carbitlink": "CarbitLink", "qdlink": "QDLink",
         "android-auto": "Android Auto"}
LOGO_TYPES = (".svg", ".png")
# The screenshots of the "See it" section, site/shots/<screen>-<lang>-<theme>.webp (site/make_shots.py makes them). The
# phone's screens come in a light and a dark form and follow the page's theme; the car's pages are always dark.
SHOTS = SITE / "shots"
PHONE_SCREENS = ("setup1", "setup2", "setup3", "setup4", "home", "settings", "help")
CAR_SCREENS = ("car-waiting", "car-closed")
# A logo file is <slot>-<variant>.<type>: the white form reads on the dark theme, the dark form on the light theme,
# and the colour form on either when it is the only one
VARIANTS = ("white", "dark", "color")
LOGO_SKIPPED = ("README.md", "manifest.json")

# The mark, from docs/logo.svg's 96 x 96 box: the needle (south half at 45%) over the dash
NEEDLE_NORTH = "M48 12L58 50L48 44L38 50Z"
NEEDLE_SOUTH = "M48 44L58 50L48 74L38 50Z"
DASH = "M16 82h64"
CLOCK = "10:24"  # the time on the car screen in the drawing, as in the app's screenshots
SUN = ('<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2'
       'M4.93 19.07l1.41-1.41M17.66 6.34l1.41-1.41"/>')
MOON = '<path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/>'

# Runs of English inside an Arabic line, each in its own left-to-right span, as sedjem's page does it
NBSP = "\N{NO-BREAK SPACE}"
LATIN_WORDS = re.compile(rf"(?:\d+(?:\.\d+)?[ {NBSP}](?=[A-Za-z]))?[A-Za-z][\w'’-]*(?:\.\w+)*"
                         rf"(?:(?:[ {NBSP}/]+|\s*→\s*)[A-Za-z0-9][\w'’-]*(?:\.\w+)*)*", re.ASCII)
MARKUP = re.compile(r"(<[^>]*>|&\w+;|\{\{[\w.-]+\}\})")  # tags, entities and placeholders, left as they are
IN_LATIN = '<span lang="en" dir="ltr" translate="no">'
PLACEHOLDER = re.compile(r"\{\{([\w.-]+)\}\}")


def note(message):
    print(f"warning: {message}", file=sys.stderr)


def count(value):
    """A size in bytes: a whole number, not a flag or text."""
    if isinstance(value, bool) or not isinstance(value, int) or value < 0:
        raise ValueError(f"{value!r} isn't a size")
    return value


def release(folder):
    """The latest release from folder: its version and its APK's name, size, address and SHA-256, from release.json.
    The SHA-256 is the one SHA256SUMS.txt gives, when the folder has it, or else GitHub's digest of the file; a file
    whose two differ shows none. None without a folder, and None with a line in the log when release.json is missing,
    isn't a release's or lists no APK: the page then says there is no release yet."""
    if folder is None:
        return None
    try:
        data = json.loads((Path(folder) / "release.json").read_text(encoding="utf-8"))
        tag = str(data["tag_name"])
        stable = STABLE.fullmatch(tag)
        if not stable or data.get("prerelease") or data.get("draft"):
            raise ValueError(f"{tag!r} isn't a release")
        sums = {}
        listed = Path(folder) / "SHA256SUMS.txt"
        if listed.is_file():
            for row in listed.read_text(encoding="utf-8").splitlines():
                parts = row.split()
                if len(parts) == 2 and SHA256.fullmatch(parts[0].lower()):
                    sums[parts[1].lstrip("*")] = parts[0].lower()
        for asset in data["assets"]:
            name = str(asset["name"])
            if not name.lower().endswith(".apk"):
                continue
            if asset["browser_download_url"] != f"{DOWNLOADS}{tag}/{name}":
                raise ValueError(f"{name} is served from {asset['browser_download_url']!r}")
            digest = str(asset.get("digest") or "").removeprefix("sha256:")
            sha = sums.get(name) or digest
            if sums.get(name) and digest and digest != sums[name]:
                note(f"{name}: SHA256SUMS.txt and GitHub's digest differ, so its SHA-256 is left out")
                sha = None
            return {"version": stable.group(1), "name": name, "size": count(asset["size"]),
                    "url": f"{DOWNLOADS}{tag}/{name}", "sha256": sha if SHA256.fullmatch(sha or "") else None}
        raise ValueError(f"{tag} has no APK")
    except FileNotFoundError:
        note("no release.json, so the download says there is no release yet")
    except (OSError, UnicodeDecodeError, ValueError, KeyError, TypeError, AttributeError) as e:
        note(f"release.json can't be used ({e!r}); the download says there is no release yet")
    return None


def size(n):
    """A file's size as GitHub's release page gives it, in megabytes of 1,048,576 bytes, with the bytes in its data
    element."""
    return f'<data value="{n}"><span lang="en" dir="ltr" translate="no">{n / 2 ** 20:,.1f} MB</span></data>'


def latin_runs(text):
    """Arabic copy with each run of Latin words in its own left-to-right span, marked as English and not to be
    translated, so a name or a path keeps its own order inside the right-to-left line."""
    text = text.replace("&nbsp;", NBSP)
    marked = "".join(part if MARKUP.fullmatch(part) else LATIN_WORDS.sub(lambda m: f"{IN_LATIN}{m.group()}</span>", part)
                     for part in MARKUP.split(text))
    return marked.replace(NBSP, "&nbsp;")


def copy(lang):
    """A language's words from copy/<lang>.toml as placeholders ("hero.title"). The [page] table and the keys ending
    in _alt are attribute text, so they are escaped; the rest is HTML, and the Arabic copy gets its Latin runs
    marked."""
    with open(SITE / "copy" / f"{lang}.toml", "rb") as f:
        tables = tomllib.load(f)
    words = {}
    for table, values in tables.items():
        for key, value in values.items():
            if table == "page" or key.endswith("_alt"):
                value = html.escape(value)
            elif lang == "ar":
                value = latin_runs(value)
            words[f"{table}.{key}"] = value
    return words


def fill(template, values):
    """The template with every {{name}} filled in, including those inside the values themselves."""
    def value(m):
        if m.group(1) not in values:
            raise SystemExit(f"nothing to fill {{{{{m.group(1)}}}}} with")
        return PLACEHOLDER.sub(value, values[m.group(1)])
    return PLACEHOLDER.sub(value, template)


def mark():
    return (f'<svg class="mark" viewBox="0 0 96 96" aria-hidden="true" focusable="false"><path class="n" d="{NEEDLE_NORTH}"/>'
            f'<path class="s" d="{NEEDLE_SOUTH}"/><path class="d" d="{DASH}"/></svg>')


def ring():
    """The mark in a thin ring, as on the phone in the drawing."""
    return (f'<svg class="ring" viewBox="0 0 100 100" aria-hidden="true" focusable="false"><circle class="idle" cx="50" cy="50" r="46"/>'
            f'<g transform="translate(50 50) scale(.42) translate(-48 -47)"><path class="mark-n" d="{NEEDLE_NORTH}"/>'
            f'<path class="mark-s" d="{NEEDLE_SOUTH}"/><path class="mark-d" d="{DASH}"/></g></svg>')


def stage(words):
    """The hero's drawing: the phone, the links and the car screen, all in code. The car screen shows the app's page
    while Android Auto starts: the name, the clock and the date in one half, the title and a moving line in the other."""
    return (f'<figure class="stage" role="img" aria-label="{words["page.stage_alt"]}">\n'
            f'<div class="node"><div class="phone">{ring()}<b lang="en" dir="ltr" translate="no">Hopscreen</b></div><span class="label cap">{words["hero.phone"]}</span></div>\n'
            f'<div class="links">'
            f'<div class="link"><span>{words["hero.usb"]}</span><b class="ln"></b></div>'
            f'<div class="link wifi"><span>{words["hero.wifi"]}</span><b class="ln"></b></div>'
            f'<div class="link back"><span>{words["hero.back"]}</span><b class="ln"></b></div></div>\n'
            f'<div class="node"><div class="car"><p class="name"><span lang="en" dir="ltr" translate="no">{mark()}Hopscreen</span></p>'
            f'<div class="now"><p class="clock">{CLOCK}</p><p class="date">{words["hero.date"]}</p></div>'
            f'<div class="state"><p class="title">{words["hero.starting"]}</p><div class="busy"></div></div></div>'
            f'<span class="label cap">{words["hero.car"]}</span></div>\n'
            f'</figure>')


def theme_button(words):
    name = words["page.theme_to_dark"]
    icons = "".join(f'<svg class="icon-{k}" viewBox="0 0 24 24" aria-hidden="true" focusable="false">{v}</svg>'
                    for k, v in (("light", SUN), ("dark", MOON)))
    return (f'<button class="theme" type="button" data-theme-switch data-to-dark="{name}" '
            f'data-to-light="{words["page.theme_to_light"]}" aria-label="{name}" title="{name}">{icons}</button>')


def kebab(words):
    dots = "".join(f'<circle cx="12" cy="{y}" r="2"/>' for y in (5, 12, 19))
    return (f'<span class="kebab" role="img" aria-label="{words["page.menu_alt"]}">'
            f'<svg viewBox="8 0 8 24" aria-hidden="true" focusable="false">{dots}</svg></span>')


def chevron():
    return '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M9 5l7 7-7 7"/></svg>'


def image_size(path):
    """(width, height) of a PNG or a WebP, or of an SVG from its viewBox or its width and height."""
    data = path.read_bytes()
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        return struct.unpack(">II", data[16:24])
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        kind = data[12:16]
        if kind == b"VP8 ":
            width, height = struct.unpack("<HH", data[26:30])
            return width & 0x3FFF, height & 0x3FFF
        if kind == b"VP8L":
            bits = int.from_bytes(data[21:25], "little")
            return (bits & 0x3FFF) + 1, ((bits >> 14) & 0x3FFF) + 1
        if kind == b"VP8X":
            return int.from_bytes(data[24:27], "little") + 1, int.from_bytes(data[27:30], "little") + 1
        raise SystemExit(f"{path} is a WebP of a kind this build can't size")
    text = data.decode("utf-8")
    box = re.search(r'viewBox="\s*[-\d.]+[\s,]+[-\d.]+[\s,]+([\d.]+)[\s,]+([\d.]+)\s*"', text)
    if box:
        return float(box.group(1)), float(box.group(2))
    both = re.search(r'<svg[^>]*\swidth="([\d.]+)(?:px)?"[^>]*\sheight="([\d.]+)(?:px)?"', text)
    if both:
        return float(both.group(1)), float(both.group(2))
    raise SystemExit(f"{path} has no size: give its <svg> a viewBox")


def logo_files(folder):
    """The logo files in folder, by slot and variant. Only <slot>-<variant>.<type> files of the named slots count;
    any other file is refused, so a misnamed file doesn't quietly leave its slot in type."""
    found = {}
    if folder and Path(folder).is_dir():
        for path in sorted(Path(folder).iterdir()):
            if path.name in LOGO_SKIPPED:
                continue
            slot, _, variant = path.stem.rpartition("-")
            if slot not in LOGOS or variant not in VARIANTS or path.suffix not in LOGO_TYPES:
                raise SystemExit(f"{path} is not a logo file (<slot>-<variant>.<type>; slots: {', '.join(LOGOS)}; "
                                 f"variants: {', '.join(VARIANTS)}; types: {', '.join(LOGO_TYPES)})")
            found.setdefault(slot, {})[variant] = path
    return found


def logo(slot, files, root):
    """A slot's markup: the logo file as an image with its name as the alt text and its real size (two images, one
    for each theme, when it has a light and a dark form), or the name in type."""
    name = LOGOS[slot]
    forms = files.get(slot)
    if not forms:
        picture = f'<span class="logo-name" lang="en" dir="ltr" translate="no">{name}</span>'
    else:
        on_light = forms.get("dark") or forms.get("color") or forms["white"]
        on_dark = forms.get("white") or forms.get("color") or forms["dark"]

        def img(path, extra=""):
            width, height = image_size(path)
            return (f'<img{extra} src="{root}logos/{path.name}" alt="{name}" width="{width:g}" height="{height:g}">')

        picture = img(on_light) if on_light == on_dark else img(on_light, ' class="on-light"') + img(on_dark, ' class="on-dark"')
    return f'<span class="logo" data-logo="{slot}">{picture}</span>'


def shot_files():
    """Every screenshot the pages use, by file name, in the order the pages list them. A missing file stops the build."""
    names = []
    for lang in LANGS:
        names += [f"{screen}-{lang}-{theme}.webp" for screen in PHONE_SCREENS for theme in ("light", "dark")]
        names += [f"{screen}-{lang}-dark.webp" for screen in CAR_SCREENS]
    for name in names:
        if not (SHOTS / name).is_file():
            raise SystemExit(f"{SHOTS / name} is missing; make the screenshots with site/make_shots.py")
    return names


def shot(screen, lang, words, root, themed, on=False):
    """One screenshot as a list item: the real size, the alt text in the page's language and lazy loading, so only the
    ones near the screen load. A phone screen has a light and a dark file: without JavaScript a <picture> follows the
    system's theme, and site.js follows the page's own switch (data-light and data-dark name the two files). A car page
    is one dark file."""
    light = f"{root}shots/{screen}-{lang}-light.webp"
    dark = f"{root}shots/{screen}-{lang}-dark.webp"
    width, height = image_size(SHOTS / f"{screen}-{lang}-dark.webp")
    alt = words[f"see.{screen.replace('-', '_')}_alt"]
    img = (f'width="{width}" height="{height}" alt="{alt}" loading="lazy" decoding="async"')
    li = '<li class="is-on">' if on else "<li>"
    if not themed:
        return f'{li}<img src="{dark}" {img}></li>'
    return (f'{li}<picture><source media="(prefers-color-scheme: dark)" srcset="{dark}">'
            f'<img src="{light}" data-light="{light}" data-dark="{dark}" {img}></picture></li>')


def gallery(lang, words, root):
    """The "See it" section's two tabs and their strips. Without JavaScript both strips show one after the other, each
    under its own heading, and the arrows and the tabs are hidden; site.js turns them on."""
    parts = []
    for kind, screens, themed, label in (("phone", PHONE_SCREENS, True, "see.phone_label_alt"),
                                         ("car", CAR_SCREENS, False, "see.car_label_alt")):
        items = "".join(shot(screen, lang, words, root, themed, on=(i == 0)) for i, screen in enumerate(screens))
        dots = "".join(f'<button class="dot" type="button"{" aria-current=\"true\"" if i == 0 else ""} aria-label="'
                       f'{words["see.dot_alt"].format(n=i + 1, total=len(screens))}"></button>' for i in range(len(screens)))
        parts.append(
            f'<div class="panel{" on" if kind == "phone" else ""}" role="tabpanel" id="panel-{kind}" aria-labelledby="tab-{kind}">'
            f'<h3 class="panel-title">{words[f"see.{kind}"]}</h3>\n'
            f'<ul class="reel" data-kind="{kind}" tabindex="0" aria-label="{words[label]}">{items}</ul>\n'
            f'<div class="reel-nav"><button class="reel-prev" type="button" aria-label="{words["see.prev_alt"]}" disabled>{chevron()}</button>'
            f'<div class="dots">{dots}</div>'
            f'<button class="reel-next" type="button" aria-label="{words["see.next_alt"]}">{chevron()}</button></div></div>')
    tabs = "".join(f'<button class="tab" type="button" role="tab" id="tab-{kind}" aria-controls="panel-{kind}" '
                   f'aria-selected="{"true" if kind == "phone" else "false"}"{"" if kind == "phone" else " tabindex=\"-1\""}>{words[f"see.{kind}"]}</button>'
                   for kind in ("phone", "car"))
    return (f'<div class="gallery"><div class="tabs" role="tablist" aria-label="{words["see.tabs_alt"]}">{tabs}</div>\n'
            + "\n".join(parts) + '</div>')


def download(rel, words):
    """The download area's two parts: the statement (the APK's version or "build it from source") and, with a
    release, the file's details."""
    if rel is None:
        return (f'<p class="big">{words["dl.none"]}</p><p>{words["dl.none_text"]}</p>\n'
                f'<div class="actions"><a class="btn" href="{REPO}#building">{words["dl.build"]}</a></div>', "")
    rows = [f'<div><dt>{words["dl.file"]}</dt><dd><span lang="en" dir="ltr" translate="no">{html.escape(rel["name"])}</span></dd></div>',
            f'<div><dt>{words["dl.size"]}</dt><dd>{size(rel["size"])}</dd></div>']
    if rel["sha256"]:
        rows.append(f'<div><dt>{words["dl.sha"]}</dt><dd><code lang="en" dir="ltr" translate="no">{rel["sha256"]}</code></dd></div>')
    return (f'<p class="big"><span lang="en" dir="ltr" translate="no">Hopscreen {rel["version"]}</span></p><p>{words["dl.with_text"]}</p>\n'
            f'<div class="actions"><a class="btn" href="{html.escape(rel["url"])}" data-download="apk" data-place="download">'
            f'{words["dl.get"]}</a></div>',
            f'<dl class="file">{"".join(rows)}</dl>')


def counts(src, page, lang, key, offered):
    """The script that counts a page, with what it needs on its element: the page and its language, the key, the
    address, the host it may send from and the version the page offers ("" before the first release). Nothing
    without a key."""
    if not key:
        return ""
    if not COUNTS_KEY_FORMAT.fullmatch(key):
        raise SystemExit("the counts key is not a key of Aptabase's EU region")
    return (f'<script src="{src}" defer data-page="{page}" data-lang="{lang}" data-key="{key}" '
            f'data-endpoint="{COUNTS_ENDPOINT}" data-host="{html.escape(COUNTS_HOST)}" '
            f'data-version="{html.escape(offered)}"></script>\n')


def directory(page):
    return posixpath.dirname(page)


def link(frm, to):
    """The relative address of page `to` from page `frm`, as a directory address ending in a slash."""
    target = directory(to) or "."
    here = directory(frm) or "."
    path = posixpath.relpath(target, here)
    return "./" if path == "." else path + "/"


def page_url(page):
    folder = directory(page)
    return URL + (folder + "/" if folder else "")


def og_image():
    return URL + "og.png"


def prepare(out):
    """An empty output folder. An existing one is emptied only if it holds an earlier build, and never if it is
    the repository or site/ itself."""
    out = out.resolve()
    if out in (ROOT, SITE) or out in ROOT.parents or SITE in out.parents:
        raise SystemExit(f"won't build into {out}")
    if out.exists() and any(out.iterdir()):
        if not ((out / "index.html").is_file() and (out / FONTS_LICENCE).is_file()):
            raise SystemExit(f"{out} is not empty and doesn't hold an earlier build; choose another folder")
        shutil.rmtree(out)
    out.mkdir(parents=True, exist_ok=True)
    return out


def fonts(css):
    """The font files the stylesheet's @font-face rules name."""
    return sorted(set(re.findall(r'url\("(fonts/[^"]+\.woff2)"\)', css)))


def favicon_svg():
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 96 96"><rect width="96" height="96" fill="{art.INK}"/>'
            f'<g transform="translate(48 48) scale(.8) translate(-48 -47)" fill="{art.TEXT}">'
            f'<path d="{NEEDLE_NORTH}"/><path d="{NEEDLE_SOUTH}" fill-opacity="{art.SOUTH_ALPHA}"/>'
            f'<path d="{DASH}" fill="none" stroke="{art.TEXT}" stroke-width="6" stroke-linecap="round"/></g></svg>\n')


def manifest():
    return json.dumps({"name": "Hopscreen", "short_name": "Hopscreen", "start_url": "./", "display": "browser",
                       "background_color": art.INK, "theme_color": art.INK,
                       "icons": [{"src": "icon-192.png", "sizes": "192x192", "type": "image/png"},
                                 {"src": "icon-512.png", "sizes": "512x512", "type": "image/png"}]}, indent=2) + "\n"


def build(out=ROOT / "_site", latest=None, logos=SITE / "logos", counts_key=""):
    """Build the site into out and return it. latest is the folder with the latest release's details, None for the
    download's "no release yet"; logos is the folder with the third-party logo files; counts_key is the website's
    Aptabase key, and an empty one leaves the counting out."""
    out = prepare(Path(out))
    rel = release(latest)
    offered = rel["version"] if rel else ""
    files = logo_files(logos)
    css = (SITE / "site.css").read_text(encoding="utf-8")
    words = {lang: copy(lang) for lang in LANGS}
    templates = {name: (SITE / "templates" / f"{name}.html").read_text(encoding="utf-8")
                 for name in ("base", "home", "help", "privacy", "404")}
    for (kind, lang), page in PAGES.items():
        other = next(l for l in LANGS if l != lang)
        root = "../" * len(Path(page).parent.parts)
        w = words[lang]
        statement, details = download(rel, w)
        values = dict(w, lang=lang, root=root, url=page_url(page), url_en=page_url(PAGES[(kind, "en")]),
                      url_ar=page_url(PAGES[(kind, "ar")]), og_image=og_image(), mark=mark(),
                      home=link(page, PAGES[("home", lang)]), help_href=link(page, PAGES[("help", lang)]),
                      privacy_href=link(page, PAGES[("privacy", lang)]), other_href=link(page, PAGES[(kind, other)]),
                      other_lang=other, other_dir=words[other]["page.dir"], other_name=words[other]["page.language"],
                      help_current=' aria-current="page"' if kind == "help" else "", theme=theme_button(w),
                      title=w[f"page.{kind}_title"], description=w[f"page.{kind}_description"],
                      preloads="\n".join(f'<link rel="preload" href="{root}fonts/{n}-normal.woff2" as="font" type="font/woff2" crossorigin>'
                                         for n in PRELOAD[lang]),
                      stage=stage(w), kebab=kebab(w), chevron=chevron(), releases_url=LATEST, guide_url=GUIDE[lang],
                      gallery=gallery(lang, w, root),
                      download=statement, download_file=details,
                      header_get=(f'<a class="pill get" href="{html.escape(rel["url"])}" data-download="apk" data-place="header">'
                                  f'{w["dl.get"]}</a>' if rel else ""),
                      counts=counts(root + COUNTER, kind, lang, counts_key, offered),
                      **{f"logo.{slot}": logo(slot, files, root) for slot in LOGOS})
        values["content"] = fill(templates[kind], values)
        target = out / page
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(fill(templates["base"], values), encoding="utf-8", newline="\n")
    # one 404 page for both languages, its files named from the site's path as Pages serves it at any depth
    lost = {"base": BASE, "mark": mark(), "og_image": og_image(), "page.not_found_title": words["en"]["page.not_found_title"],
            "page.not_found_description": words["en"]["page.not_found_description"],
            "counts": counts(BASE + COUNTER, "404", "en", counts_key, offered)}
    for lang in LANGS:
        lost[f"{lang}.lost.title"] = words[lang]["lost.title"]
        lost[f"{lang}.lost.text"] = words[lang]["lost.text"].replace("{{home}}", BASE + ("ar/" if lang == "ar" else ""))
    (out / NOT_FOUND).write_text(fill(templates["404"], lost), encoding="utf-8", newline="\n")
    for name in COPIED + ((COUNTER,) if counts_key else ()):
        shutil.copyfile(SITE / name, out / name)
    for name in fonts(css) + [FONTS_LICENCE]:
        (out / name).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(SITE / name, out / name)
    for forms in files.values():
        for path in forms.values():
            (out / "logos").mkdir(exist_ok=True)
            shutil.copyfile(path, out / "logos" / path.name)
    (out / "shots").mkdir()
    for name in shot_files():
        shutil.copyfile(SHOTS / name, out / "shots" / name)
    (out / "favicon.svg").write_text(favicon_svg(), encoding="utf-8", newline="\n")
    (out / "favicon.ico").write_bytes(art.ico(32))
    (out / "site.webmanifest").write_text(manifest(), encoding="utf-8", newline="\n")
    for name, size_px in (("apple-touch-icon.png", 180), ("icon-192.png", 192), ("icon-512.png", 512)):
        (out / name).write_bytes(art.icon(size_px))
    (out / "og.png").write_bytes(art.link_picture(1200, 630))
    (out / "social-preview.png").write_bytes(art.link_picture(1280, 640))
    return out


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=(__doc__ or "").split("\n\n")[0])
    ap.add_argument("out", nargs="?", type=Path, default=ROOT / "_site", help="the folder to build into (default _site/)")
    ap.add_argument("--release", type=Path, help="a folder with the latest release's release.json (and SHA256SUMS.txt "
                                                 "for a release without digests); without it the download says there "
                                                 "is no release yet")
    ap.add_argument("--counts-key", default="", help="the website's Aptabase key (A-EU-...); without it the pages "
                                                     "count nothing")
    args = ap.parse_args()
    print(f"built {build(args.out, latest=args.release, counts_key=args.counts_key)}")
