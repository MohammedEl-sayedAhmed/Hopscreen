"""Tests for the website (site/build.py), which has English pages at the top and Egyptian Arabic ones under ar/. The
site is built into temporary folders, once with no release and once with a made-up release (site/tests/support.py),
and checked as GitHub Pages serves it: every page parses strictly, every local link and file is in the build and
nothing loads from another site, every colour, font size, font and radius is a token of site/DESIGN.md and the text
colours read on their grounds, images have alt text and their real size, Arabic is marked as Arabic and the Arabic
pages read right to left, the two languages carry the same sections, images and numbers and point to each other, each
page has a title, a description and a share card of its own, the download works without JavaScript in both of its
states, the theme follows the system without JavaScript, the logo slots fall back to the name in type, the footer says
the names and logos are not Hopscreen's, nothing moves unless the reader allows it, the workflow rebuilds when a file
the build reads changes and reaches a published release, the build uses only the standard library, and the README
links the site near the top. A third build, with a made-up key, checks the anonymous counts (counts.js): they go to
Aptabase's EU address only, hold only the values of the fixed lists, and the privacy page says so in both languages.
Offline, standard library only.
Run: python -m unittest discover -s site/tests -v
"""
import ast
import fnmatch
import importlib.util
import json
import posixpath
import re
import struct
import sys
import tempfile
import unittest
import zlib
from collections import Counter
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent.parent.parent
sys.path.insert(0, str(Path(__file__).resolve().parent))
import support as fixture  # noqa: E402

_spec = importlib.util.spec_from_file_location("site_build", ROOT / "site" / "build.py")
build = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(build)
art = sys.modules["art"]

LANGS = ("en", "ar")
KINDS = ("home", "help", "privacy")
NAMED_COLOURS = re.compile(
    r"\b(?:white|black|red|green|blue|gr[ae]y|silver|orange|yellow|purple|pink|teal|navy|maroon|olive|lime|aqua|"
    r"fuchsia|cyan|magenta|brown|gold|indigo|violet|tomato|coral|salmon|khaki|beige|ivory|crimson)\b", re.I)
VOID = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr"}
ARABIC = re.compile("[" + chr(0x600) + "-" + chr(0x6FF) + "]")
LATIN_WORD = re.compile(r"[A-Za-z]{2,}")
RLM = "\N{RIGHT-TO-LEFT MARK}"
NBSP = "\N{NO-BREAK SPACE}"
FOOTER_LINE = {"en": "Names and logos belong to their owners. Hopscreen is not affiliated with them.",
               "ar": "الأسماء واللوجوهات ملك أصحابها. Hopscreen مش تابع لأي منهم."}
# the only sites a page may link to (links, never loads)
LINKED_HOSTS = {"github.com"}
# the words of the old privacy stub, which the notice replaced (#173)
STUB = {"en": "not written yet", "ar": "لسه ما اتكتبش"}
# what the privacy page's Location section must say: the setting's name, what is sent, and that it is not saved
LOCATION_WORDS = {"en": ["Send location to the car", "position, speed, altitude and heading, and the time of the reading", "does not save it"],
                  "ar": ["إرسال الموقع إلى السيارة", "موقعك وسرعتك وارتفاعك واتجاهك ووقت القراءة", "ومبيحفظوش"]}
# The anonymous counts (site/counts.js; the privacy page, "This website"): a made-up key for the build that counts,
# each event with its props and their values (None for the referrer, a host name), the system props, the one address
# they go to and the one rule the policy adds for it
FAKE_KEY = "A-EU-0000000000"
COUNTED = {"page_view": {"page": ["home", "help", "privacy", "404"], "lang": ["en", "ar"],
                         "device": ["phone", "tablet", "desktop"], "theme": ["light", "dark", "system"], "referrer": None,
                         "source": ["none", "linkedin", "x", "facebook", "reddit", "youtube", "telegram", "whatsapp",
                                    "email"]},
           "download": {"file": ["apk"], "place": ["header", "download"], "page": ["home", "help", "privacy", "404"],
                        "lang": ["en", "ar"]}}
SYSTEM_PROPS = ["locale", "appVersion", "isDebug", "sdkVersion", "osName"]
ENDPOINT = "https://eu.aptabase.com/api/v0/event"
CONNECT = "connect-src https://eu.aptabase.com"
# what the privacy page's website section must say in each language
WEBSITE_WORDS = {"en": ["page views and clicks on its download links", "Aptabase, on a server in the EU", "no cookie",
                        "keep nothing in your browser", "Do Not Track", "Global Privacy Control"],
                 "ar": ["Aptabase", "الاتحاد الأوروبي", "مبيحطّش كوكيز", "ومبيحفظش حاجة في متصفحك", "Do Not Track",
                        "Global Privacy Control"]}
# each prop's own clause and each extra value, in each language, so a clause that leaves the copy fails even when
# its words appear in another sentence
WEBSITE_CLAUSES = {
    "en": ["the page (home, help, privacy or not found)", "its language (en or ar)",
           "the screen size (phone, tablet or desktop)", "the theme (light, dark or system)",
           "the name of the site or app that linked here", "the tag of a shared link", "the file (apk)",
           "the place of the link (header or download section)", "the time", "the browser's language",
           "the system in one word (such as Android)", "the app version that the page offers", "random number",
           "the browser does not keep it", "the country and the region from your IP address",
           "a code from your IP address, the system and the browser's language", "The code changes each day",
           "on the same day can be linked", "up to five years", "when the browser reports that a program controls it"],
    "ar": ["الصفحة (الرئيسية أو المساعدة أو الخصوصية أو صفحة مش موجودة)", "ومقاس الشاشة (موبايل أو تابلت أو كمبيوتر)",
           "والثيم (فاتح أو غامق أو زي النظام)", "واسم الموقع أو التطبيق اللي جابك هنا", "ومكان اللينك (الهيدر أو قسم التحميل)",
           "الوقت", "ولغة المتصفح", "والنظام في كلمة واحدة (زي أندرويد)", "وإصدار التطبيق اللي الصفحة بتعرضه",
           "رقم عشوائي", "والمتصفح مبيحفظوش", "بيعرف البلد والمنطقة من عنوان الـ", "بيعمل كود من عنوان الـ",
           "الكود ده بيتغيّر كل يوم", "في نفس اليوم ممكن تترابط ببعض", "لحد خمس سنين",
           "المتصفح بيقول إن برنامج هو اللي بيتحكم فيه"]}
# The privacy notice (#173): its sections in order, the usage counts of the app first, then this website, the location,
# what stays on the phone, the other services and how to reach the project
PRIVACY_SECTIONS = ["usage", "usage-install", "usage-month", "usage-week", "usage-crash", "usage-car", "usage-fields",
                    "usage-never", "usage-where", "usage-off", "website", "location", "phone", "services", "contact"]
# the list of every event, field and value of the app's usage counts, which a unit test of the app compares with the code
USAGE_DOC = (ROOT / "docs" / "usage-counts.md").read_text(encoding="utf-8")
ISSUES = "https://github.com/MohammedEl-sayedAhmed/Hopscreen/issues"
# what the notice must say in each language, clause by clause, so a clause that leaves the copy fails
USAGE_CLAUSES = {
    "en": ["sends anonymous usage counts to Aptabase, on a server in the EU", "The app sends nothing before you tap OK",
           "The app from GitHub Releases sends the counts", "A build without the project's key sends nothing",
           "the build for Google Play", "Event: install", "Event: active_month", "Event: week_summary", "Event: crash",
           "Event: car_month", "its first run in each calendar month (UTC)", "a week (an ISO week, UTC)",
           "sends nothing. At the next start, the app queues the event and deletes the file",
           "come from that next start, not from the run that crashed", "at most 3 crash events a week",
           "The event never holds the error message", "sessions that ended before Android Auto started to stream the picture",
           '"Stop" and "Disconnect" before the picture are not failures', "An unplug before the picture is one",
           "for at most 5 cars", "The IDs of your car never leave the phone", "Your location, speed, heading, altitude or time zone",
           "Aptabase keeps the counts for up to five years", "the country and the region from the IP address of your phone",
           "a code from the IP address, the Android version, the app version and the language of the phone, which the app "
           "sends as its User-Agent", "The code changes each day, so the events of one phone on one day can be linked",
           "can point to one phone", "The keys for Aptabase are public",
           "the key of the app is in each APK of the releases and the previews",
           "Anyone can send counts with them", 'Open Settings, Privacy, and turn off "Send anonymous usage counts"',
           "no more than 3 crash events in the week",
           "The time of a session, or a record of each session. Only the totals of a week leave the phone. In a week "
           "with one session, the totals show the minutes of that session.",
           "Counts that the app already sent stay with Aptabase. They hold no lasting ID, but a rare value can still "
           'point to one phone (see "Where the counts go").',
           "unless that person adds the project's public key",
           "the brand, the model and the Android version of your phone", "A QDLink car also gets the screen size of your phone",
           "the Wi-Fi Direct name of your phone and its network address", "That name can hold your own name",
           'when you tap "Check for updates" or "Check now"',
           "the picture size of the last Android Auto session, and the time of the newest app exit that it looked at",
           "such as your phone's model, your car's name, its codes and software version, the versions of the apps, the "
           "name of your music app, and the local addresses of the car link",
           "api.github.com", "GitHub Pages", "No other service receives data from the app or this website",
           "Ask a privacy question or make a request in an issue on GitHub", "do not put personal data in it"],
    "ar": ["بيبعت أعداد استخدام مجهولة الهوية لـ Aptabase، على سيرفر في الاتحاد الأوروبي",
           "التطبيق مبيبعتش حاجة قبل ما تضغط «حسنًا»", "النسخة اللي من GitHub Releases هي اللي بتبعت الأعداد",
           "أي نسخة مفيهاش مفتاح المشروع مبتبعتش حاجة", "النسخة بتاعة Google Play", "الحدث: install",
           "الحدث: active_month", "الحدث: week_summary", "الحدث: crash", "الحدث: car_month",
           "أول مرة يشتغل في كل شهر (بتوقيت UTC)", "أسبوع (أسبوع ISO، بتوقيت UTC)",
           "ومبيبعتش حاجة. في التشغيل اللي بعده، التطبيق بيحط الحدث في الطابور وبيمسح الملف",
           "بتيجي من التشغيل اللي بعده، مش من التشغيل اللي اتعطّل", "3 أحداث crash بالكتير في الأسبوع",
           "الحدث عمره ما بيكون فيه رسالة الغلطة", "الجلسات اللي خلصت قبل ما Android Auto يبدأ يبعت الصورة",
           "«إيقاف» و«قطع الاتصال» قبل الصورة مش فشل", "أما فصل الكابل قبل الصورة فهو فشل", "لحد 5 عربيات",
           "بتوع عربيتك عمرها ما بتخرج من الموبايل", "موقعك، أو سرعتك، أو اتجاهك، أو ارتفاعك، أو المنطقة الزمنية",
           "بيحتفظ بالأعداد لحد خمس سنين", "بيعرف البلد والمنطقة من عنوان الـ IP بتاع موبايلك",
           "بيعمل كود من عنوان الـ IP، وإصدار أندرويد، وإصدار التطبيق، ولغة الموبايل، اللي التطبيق بيبعتهم كـ User-Agent بتاعه",
           "الكود ده بيتغيّر كل يوم، فأحداث الموبايل الواحد في نفس اليوم ممكن تترابط ببعض", "ممكن تشاور على موبايل واحد",
           "مفاتيح Aptabase عامة", "مفتاح التطبيق موجود في كل APK من الإصدارات ونسخ المعاينة", "أي حد يقدر يبعت أعداد بيها",
           "افتح الإعدادات، الخصوصية، واقفل «إرسال أعداد استخدام مجهولة الهوية»", "ولا أكتر من 3 أحداث crash في الأسبوع",
           "وقت الجلسة، أو سجلّ لكل جلسة. اللي بيخرج من الموبايل هو مجاميع الأسبوع بس. وفي أسبوع فيه جلسة واحدة، المجاميع "
           "بتبيّن دقايق الجلسة دي.",
           "الأعداد اللي التطبيق بعتها قبل كده بتفضل عند Aptabase. مفيهاش ID بيفضل، بس القيمة النادرة ممكن برضه تشاور على "
           "موبايل واحد (شوف «الأعداد بتروح فين»).", "إلا لو الشخص ده حط مفتاح المشروع العام",
           "وماركة موبايلك وموديله وإصدار أندرويد بتاعه", "وعربية QDLink بيوصلها كمان مقاس شاشة موبايلك",
           "اسم موبايلك على Wi-Fi Direct وعنوانه على الشبكة", "والاسم ده ممكن يكون فيه اسمك إنت",
           "ولما تضغط «البحث عن تحديثات» أو «ابحث الآن»",
           "ومقاس صورة آخر جلسة Android Auto، ووقت آخر خروج للتطبيق بصّ عليه",
           "تفاصيل زي موديل موبايلك، واسم عربيتك، وأكوادها وإصدار برنامجها، وإصدارات التطبيقات، واسم تطبيق الموسيقى بتاعك، "
           "والعناوين المحلية بتاعة الربط بالعربية",
           "api.github.com", "GitHub Pages",
           "مفيش أي خدمة تانية بيوصلها بيانات من التطبيق أو من الموقع الإلكتروني ده",
           "اسأل أي سؤال عن الخصوصية أو قدّم طلبك في issue على GitHub", "فمتكتبش فيه بيانات شخصية"]}
# claims the code does not support: the daily code links one day's events, the counts are on by default, there is no
# mail address, and the log upload is not in this release
FALSE_CLAIMS = {"en": ["never linked", "cannot be linked", "can't be linked", "can not be linked", "not be linked",
                       "no one can link", "opt-in", "off by default", "mailto:", "cloudflare", "30 days",
                       "uploads your logs", "is not stored", "never stored", "not on by default"],
                "ar": ["مبتترابطش", "مش ممكن تترابط", "مستحيل تترابط", "مقفولة من الأول", "mailto:", "Cloudflare",
                       "30 يوم"]}
# clauses that must stay in one section: the app's counts keep their own time limit, apart from the website's
SECTION_CLAUSES = {"en": {"usage-where": ["Aptabase keeps the counts for up to five years"]},
                   "ar": {"usage-where": ["بيحتفظ بالأعداد لحد خمس سنين"]}}
# other forms of the false claims, as patterns: that the counts cannot be linked, or that the project cannot tell
# which counts came from one phone (a rare value can point to one phone)
FALSE_PATTERNS = {"en": [r"never\W+(be\W+)?linked", r"can(no|')?t\W+(be\W+)?linked", r"cannot\W+tell\W+which\W+counts",
                         r"can(no|')?t\W+(tell|find|know)\W+which", r"impossible\W+to\W+link"],
                  "ar": [r"م(ي|ت)?قدرش\W+(ي|ت)?عرف\W+(أنهي|انهي|مين)", r"مستحيل\W+(ت|ي)?(ترابط|ربط|يعرف)",
                         r"مش\W+ممكن\W+(ت|ي)?(ترابط|ربط|يعرف)", r"عمره?ا?\W+ما\W+(بت|بي)?(ترابط|تربط)"]}
# contrast pairs the stylesheet uses for text: (text token, ground token), in each theme, at least 4.5:1 (WCAG AA)
LIGHT = {"bg": "#f6f6f7", "tile": "#ffffff", "raised": "#ececee", "text": "#111214", "text2": "#4d4e53", "muted": "#6b6c72"}
DARK = {"bg": "#111214", "tile": "#18191c", "raised": "#212226", "text": "#f4f4f5", "text2": "#a4a5aa", "muted": "#86878d"}


class Node:
    def __init__(self, tag, attrs, parent):
        self.tag, self.attrs, self.parent, self.children = tag, dict(attrs), parent, []

    def iter(self):
        yield self
        for child in self.children:
            if isinstance(child, Node):
                yield from child.iter()

    def find(self, test):
        return [n for n in self.iter() if test(n)]

    def text(self):
        return "".join(c if isinstance(c, str) else c.text() for c in self.children)

    def classes(self):
        return self.attrs.get("class", "").split()

    def nearest(self, attr):
        node = self
        while node is not None and attr not in node.attrs:
            node = node.parent
        return node.attrs[attr] if node is not None else None

    def inside(self, test):
        node = self
        while node is not None:
            if test(node):
                return True
            node = node.parent
        return False


class Strict(HTMLParser):
    """A tree of the page that records every end tag that doesn't close the element it should."""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.root = self.at = Node("#document", [], None)
        self.errors = []

    def handle_starttag(self, tag, attrs):
        node = Node(tag, attrs, self.at)
        self.at.children.append(node)
        if tag not in VOID:
            self.at = node

    def handle_startendtag(self, tag, attrs):
        self.at.children.append(Node(tag, attrs, self.at))

    def handle_endtag(self, tag):
        if tag in VOID:
            return
        if self.at.tag != tag:
            self.errors.append(f"</{tag}> where <{self.at.tag}> is open")
            while self.at.parent is not None and self.at.tag != tag:
                self.at = self.at.parent
        if self.at.parent is not None:
            self.at = self.at.parent

    def handle_data(self, data):
        self.at.children.append(data)


def parse(text):
    parser = Strict()
    parser.feed(text)
    parser.close()
    if parser.at is not parser.root:
        parser.errors.append(f"<{parser.at.tag}> is never closed")
    return parser.root, parser.errors


def visible_text(node):
    """The text a reader sees and hears: everything but scripts and styles, with a picture that carries a role and a
    label (the three-dot menu in the steps) read as its label."""
    if node.tag in ("script", "style"):
        return ""
    if node.attrs.get("role") == "img" and "aria-label" in node.attrs:
        return node.attrs["aria-label"]
    return "".join(c if isinstance(c, str) else visible_text(c) for c in node.children)


def html_unescape(text):
    import html
    return html.unescape(text)


def squash(text):
    return " ".join(text.replace(NBSP, " ").split())


def strip_comments(css):
    return re.sub(r"/\*.*?\*/", "", css, flags=re.S)


def png_size(path):
    data = Path(path).read_bytes()
    assert data[:8] == b"\x89PNG\r\n\x1a\n", f"{path} is not a PNG"
    return struct.unpack(">II", data[16:24])


def webp_chunks(path):
    """The chunks of a WebP file, as (four-letter name, data), read with the RIFF layout and nothing from the build."""
    data = Path(path).read_bytes()
    assert data[:4] == b"RIFF" and data[8:12] == b"WEBP", f"{path} is not a WebP"
    assert struct.unpack("<I", data[4:8])[0] == len(data) - 8, f"{path}: the RIFF size is wrong"
    at, found = 12, []
    while at < len(data):
        size = struct.unpack("<I", data[at + 4:at + 8])[0]
        found.append((data[at:at + 4].decode("ascii"), data[at + 8:at + 8 + size]))
        at += 8 + size + (size & 1)
    return found


def webp_size(path):
    (kind, body), *_ = webp_chunks(path)
    assert kind == "VP8 ", f"{path}: only lossy WebP is expected"
    width, height = struct.unpack("<HH", body[6:10])
    return width & 0x3FFF, height & 0x3FFF


def image_size(path):
    path = Path(path)
    if path.suffix == ".svg":
        return build.image_size(path)
    if path.suffix == ".webp":
        return webp_size(path)
    return png_size(path)


def hex_of(colour):
    """A CSS colour as #rrggbb, or None if it isn't a hex, rgb() or rgba() colour."""
    colour = colour.lower()
    if colour.startswith("#"):
        digits = colour[1:]
        if len(digits) in (3, 4):
            digits = "".join(c * 2 for c in digits)
        return "#" + digits[:6]
    m = re.fullmatch(r"rgba?\(\s*(\d+)[\s,]+(\d+)[\s,]+(\d+)(?:\s*[,/]\s*[\d.]+%?)?\s*\)", colour)
    return "#%02x%02x%02x" % tuple(int(v) for v in m.groups()) if m else None


def luminance(colour):
    channels = [int(colour[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    lin = [c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4 for c in channels]
    return 0.2126 * lin[0] + 0.7152 * lin[1] + 0.0722 * lin[2]


def contrast(a, b):
    la, lb = sorted((luminance(a), luminance(b)), reverse=True)
    return (la + 0.05) / (lb + 0.05)


def design():
    """DESIGN.md's frontmatter: (the text of the frontmatter, its colours, font families, font sizes, radii)."""
    front = (ROOT / "site" / "DESIGN.md").read_text(encoding="utf-8").split("---", 2)[1]
    colors = {c.lower() for c in re.findall(r'"(#[0-9a-fA-F]{6})"', front.split("typography:")[0])}
    fonts = {f.strip() for stack in re.findall(r'fontFamily: "([^"]+)"', front) for f in stack.split(",")}
    sizes = {float(v) for v in re.findall(r'fontSize: "(\d+(?:\.\d+)?)px"', front)}
    radii = {float(v) for v in re.findall(r'"(\d+)px"', front.split("rounded:")[1].split("spacing:")[0])}
    return front, colors, fonts, sizes, radii


class SiteTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        tmp = Path(cls.tmp.name)
        empty = tmp / "no-logos"
        empty.mkdir()
        cls.out = build.build(tmp / "none", logos=empty)  # the site as it is before the first release
        cls.rel = build.build(tmp / "release", latest=fixture.write_release(tmp / "rel"), logos=empty)
        # the site as the workflow builds it from main, with the website's key (a made-up one here)
        cls.counted = build.build(tmp / "counted", latest=fixture.write_release(tmp / "rel-counted"), logos=empty,
                                  counts_key=FAKE_KEY)
        cls.builds = {"none": cls.out, "release": cls.rel, "counted": cls.counted}
        cls.pages = {}
        for state, out in cls.builds.items():
            for page in [*build.PAGES.values(), build.NOT_FOUND]:
                cls.pages[(state, page)] = parse((out / page).read_text(encoding="utf-8"))
        cls.home = {lang: cls.pages[("none", build.PAGES[("home", lang)])][0] for lang in LANGS}
        cls.css = (cls.out / "site.css").read_text(encoding="utf-8")
        cls.js = (cls.out / "site.js").read_text(encoding="utf-8")
        cls.copy = {lang: build.copy(lang) for lang in LANGS}

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def root_of(self, state, kind, lang):
        return self.pages[(state, build.PAGES[(kind, lang)])][0]

    def local(self, out, page, url):
        """The built file a page's local address points to, or None for another site or an anchor."""
        parts = urlsplit(url)
        if parts.scheme or parts.netloc or not parts.path:
            return None
        path = parts.path
        if path.startswith("/"):
            self.assertTrue(path.startswith(build.BASE), f"{page}: {url} is outside the site's path")
            path = path[len(build.BASE):]
        else:
            path = posixpath.normpath(posixpath.join(posixpath.dirname(page), path)) + ("/" if path.endswith("/") else "")
        target = out / (path.lstrip("./") if path not in (".", "./") else "")
        return target / "index.html" if path.endswith("/") or target.is_dir() else target

    def resources(self, root):
        """(element, address) for everything a page loads: stylesheets, fonts, icons, scripts and images."""
        for node in root.iter():
            rel = node.attrs.get("rel", "")
            if node.tag == "link" and rel in ("stylesheet", "preload", "icon", "apple-touch-icon", "manifest"):
                yield node, node.attrs["href"]
            if node.tag in ("script", "img", "iframe", "embed", "video", "audio") and "src" in node.attrs:
                yield node, node.attrs["src"]
            for attr in ("srcset", "poster", "data"):
                if attr in node.attrs:
                    for candidate in node.attrs[attr].split(","):
                        yield node, candidate.split()[0]

    def each_page(self):
        for (state, page), (root, errors) in self.pages.items():
            yield state, page, root, errors

    # ---- the pages are whole -------------------------------------------------------------------------------

    def test_pages_parse(self):
        for state, page, root, errors in self.each_page():
            with self.subTest(state=state, page=page):
                self.assertEqual(errors, [])
                (html,) = root.find(lambda n: n.tag == "html")
                self.assertIn(html.attrs.get("lang"), ("en", "ar"))
                self.assertEqual(len(root.find(lambda n: n.tag == "h1")), 1 if page != build.NOT_FOUND else 2)
                levels = [int(n.tag[1]) for n in root.iter() if re.fullmatch(r"h[1-6]", n.tag)]
                self.assertTrue(all(b <= a + 1 for a, b in zip(levels, levels[1:])), f"a skipped level: {levels}")
                ids = [n.attrs["id"] for n in root.iter() if "id" in n.attrs]
                self.assertEqual(len(ids), len(set(ids)), "an id used twice")
                for n in root.find(lambda n: n.tag == "a" and n.attrs.get("href", "").startswith("#")):
                    self.assertIn(n.attrs["href"][1:], ids, f"no element for {n.attrs['href']}")
                self.assertTrue(root.find(lambda n: n.tag == "main"))
                if page != build.NOT_FOUND:
                    self.assertTrue(root.find(lambda n: n.tag == "a" and "skip" in n.classes()))
                self.assertNotIn("{{", (self.builds[state] / page).read_text(encoding="utf-8"))

    def test_every_local_address_is_in_the_build(self):
        checked = 0
        for state, page, root, _ in self.each_page():
            out = self.builds[state]
            for node in root.iter():
                urls = [node.attrs[a] for a in ("href", "src") if a in node.attrs]
                for url in urls:
                    target = self.local(out, page, url)
                    if target is None:
                        continue
                    with self.subTest(state=state, page=page, url=url):
                        self.assertTrue(target.is_file())
                        fragment = urlsplit(url).fragment
                        if fragment and target.suffix == ".html":  # a link into another page: its element exists
                            other, _ = parse(target.read_text(encoding="utf-8"))
                            self.assertIn(fragment, [n.attrs["id"] for n in other.iter() if "id" in n.attrs])
                    checked += 1
        for url in re.findall(r'url\(\s*["\']?([^"\')]+)', self.css):
            target = self.local(self.out, "site.css", url)
            with self.subTest(url=url):
                self.assertIsNotNone(target, "the stylesheet loads something from another site")
                self.assertTrue(target.is_file())
            checked += 1
        manifest = json.loads((self.out / "site.webmanifest").read_text(encoding="utf-8"))
        for icon in manifest["icons"]:
            self.assertTrue((self.out / icon["src"]).is_file())
            self.assertEqual("x".join(map(str, png_size(self.out / icon["src"]))), icon["sizes"])
        self.assertGreater(checked, 120)

    def test_nothing_loads_from_another_site(self):
        for state, page, root, _ in self.each_page():
            with self.subTest(state=state, page=page):
                self.assertFalse(root.find(lambda n: n.tag in ("iframe", "embed", "object", "video", "audio")))
                for node, url in self.resources(root):
                    parts = urlsplit(url)
                    self.assertFalse(parts.scheme or parts.netloc, f"<{node.tag}> loads {url} from another site")
                for node in root.find(lambda n: n.tag in ("link", "meta")):
                    url = node.attrs.get("href") or node.attrs.get("content", "")
                    if re.match(r"(?:[a-z]+:)?//", url):
                        self.assertTrue(url.startswith(build.URL), url)
                for a in root.find(lambda n: n.tag == "a" and re.match(r"https?://", n.attrs.get("href", ""))):
                    host = urlsplit(a.attrs["href"]).hostname
                    if not a.attrs["href"].startswith(build.URL):
                        self.assertIn(host, LINKED_HOSTS, a.attrs["href"])
                # no script of the page's own: the only ones are site.js and, in the build that counts, counts.js
                scripts = root.find(lambda n: n.tag == "script")
                names = ("site.js", build.COUNTER) if state == "counted" else ("site.js",)
                self.assertTrue(all(s.attrs.get("src", "").endswith(names) and not s.children for s in scripts))
                # the one absolute address outside the links and the head's cards is the counts' address
                elsewhere = {value for node in root.iter() if node.tag not in ("a", "link", "meta")
                             for value in node.attrs.values() if value and re.match(r"\s*(?:[a-z]+:)?//", value)}
                self.assertEqual(elsewhere, {ENDPOINT} if state == "counted" else set())
        self.assertNotIn("@import", self.css)
        self.assertNotRegex(self.js, r"fetch\(|XMLHttpRequest|sendBeacon|WebSocket|import\(|https?://")
        # counts.js sends one thing, with one fetch to the address on its element, and names no host of its own
        counter = (self.counted / build.COUNTER).read_text(encoding="utf-8")
        self.assertEqual(counter.count("fetch("), 1)
        self.assertNotRegex(counter, r"https?://|XMLHttpRequest|sendBeacon|WebSocket|EventSource|import\(|\.src\b|new Image")
        self.assertNotRegex(counter, r"[\"'`]//", "an address without its scheme")
        self.assertEqual(urlsplit(ENDPOINT).hostname, "eu.aptabase.com")
        self.assertEqual(build.COUNTS_ENDPOINT, ENDPOINT)
        for name in ("favicon.svg", "site.webmanifest"):
            self.assertNotRegex((self.out / name).read_text(encoding="utf-8").replace("http://www.w3.org/2000/svg", ""),
                                r"https?://")

    def test_the_build_publishes_only_what_the_pages_use(self):
        published = sorted(p.relative_to(self.out).as_posix() for p in self.out.rglob("*") if p.is_file())
        fonts = build.fonts(self.css)
        expected = sorted([*build.PAGES.values(), build.NOT_FOUND, *build.COPIED, *fonts, build.FONTS_LICENCE, "favicon.svg",
                           "favicon.ico", "site.webmanifest", "apple-touch-icon.png", "icon-192.png", "icon-512.png",
                           "og.png", "social-preview.png", *[f"shots/{name}" for name in build.shot_files()]])
        self.assertEqual(published, expected)
        # the screenshots on disk are the ones the pages use, no more
        self.assertEqual(sorted(p.name for p in (ROOT / "site" / "shots").iterdir()), sorted(build.shot_files()))
        # every font file on disk is one the stylesheet names, and the licence is next to them
        on_disk = sorted(p.relative_to(ROOT / "site").as_posix() for p in (ROOT / "site" / "fonts").iterdir())
        self.assertEqual(on_disk, sorted([*fonts, build.FONTS_LICENCE]))
        self.assertIn("SIL Open Font License", (ROOT / "site" / build.FONTS_LICENCE).read_text(encoding="utf-8"))

    def test_the_build_refuses_folders_that_arent_its_own(self):
        for folder in (ROOT, ROOT / "site", ROOT.parent):
            with self.subTest(folder=folder.name), self.assertRaises(SystemExit):
                build.prepare(folder)
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / "notes.txt").write_text("keep me", encoding="utf-8")
            with self.assertRaises(SystemExit):
                build.prepare(Path(tmp))
            self.assertTrue((Path(tmp) / "notes.txt").is_file())

    # ---- tokens ----------------------------------------------------------------------------------------------

    def test_every_colour_is_a_design_token(self):
        _, colors, _, _, _ = design()
        found = 0
        css = strip_comments(self.css)
        for colour in re.findall(r"#[0-9a-fA-F]{3,8}\b|\b(?:rgba?|hsla?|hwb|lab|lch|oklab|oklch|color|color-mix)\([^)]*\)", css):
            with self.subTest(colour=colour):
                self.assertTrue(colour.startswith("#"), "a colour as a hex token only")
                self.assertIn(hex_of(colour), colors, "not a token of DESIGN.md")
            found += 1
        for value in re.findall(r":\s*([^;{}]+)[;}]", css):
            self.assertNotRegex(value, NAMED_COLOURS, "a named colour")
        self.assertGreater(found, 40)
        for state, page, root, _ in self.each_page():
            for node in root.iter():
                self.assertNotRegex(node.attrs.get("style", ""), r"#[0-9a-fA-F]{3}|rgb|hsl", f"{page}: a colour in a style attribute")
                for attr in ("fill", "stroke", "stop-color", "flood-color"):
                    if attr in node.attrs:
                        self.assertIn(node.attrs[attr].lower(), ("none", "currentcolor"), f"{page}: {attr} on <{node.tag}>")
                if node.attrs.get("name") == "theme-color":
                    self.assertIn(node.attrs["content"], ("#f6f6f7", "#111214"))
        # the pictures drawn in code and the files that carry colours
        for name in ("INK", "TILE", "LINE", "TRACK", "TEXT", "MUTED"):
            self.assertIn(getattr(art, name), colors, name)
        for name in ("favicon.svg", "site.webmanifest"):
            for colour in re.findall(r"#[0-9a-fA-F]{6}\b", (self.out / name).read_text(encoding="utf-8")):
                self.assertIn(colour.lower(), colors, f"{name}: {colour}")

    def test_every_font_size_font_and_radius_is_a_design_token(self):
        front, _, fonts, sizes, radii = design()
        self.assertEqual(set(re.findall(r"IBM Plex[\w ]*", "|".join(fonts))), {"IBM Plex Sans", "IBM Plex Sans Arabic", "IBM Plex Mono"})
        css = strip_comments(self.css)
        px = lambda value: float(value[:-3]) * 16 if value.endswith("rem") else float(value[:-2])
        for stack in re.findall(r"(?:font-family|--sans|--code)\s*:\s*([^;}]+)", css):
            if "var(" not in stack:
                self.assertIn(stack.split(",")[0].strip().strip('"'), fonts, stack)
        for value in re.findall(r"(?:font-size|--fs-\w+)\s*:\s*(\d+(?:\.\d+)?(?:px|rem))\b", css):
            self.assertIn(px(value), sizes, value)
        for value in re.findall(r"font:\s*\d{3}\s+(\d+(?:\.\d+)?px)", css):
            self.assertIn(px(value), sizes, value)
        for value in re.findall(r"border-radius\s*:\s*(\d+px)", css):
            self.assertIn(px(value), radii, value)
        # the families the font files carry are the ones the stylesheet declares
        self.assertEqual(set(re.findall(r'@font-face \{ font-family: "([^"]+)"', css)),
                         {"IBM Plex Sans", "IBM Plex Sans Arabic", "IBM Plex Mono"})

    def test_text_colours_read_on_their_grounds(self):
        """Body and small text colours are at least 4.5:1 on the grounds they sit on, in the light and the dark set; the
        sets are the ones the stylesheet declares."""
        css = strip_comments(self.css)
        light = dict(re.findall(r"--([\w-]+):\s*(#[0-9a-f]{6});", re.search(r":root \{(.*?)\n\}", css, re.S).group(1)))
        dark = dict(re.findall(r"--([\w-]+):\s*(#[0-9a-f]{6});", re.search(r':root\[data-theme="dark"\] \{(.*?)\n\}', css, re.S).group(1)))
        for name, theme, expected in (("light", light, LIGHT), ("dark", dark, DARK)):
            for key, value in expected.items():
                self.assertEqual(theme[key], value, f"{name} {key}")
            for text in ("text", "text2", "muted"):
                for ground in ("bg", "tile"):
                    with self.subTest(theme=name, text=text, ground=ground):
                        self.assertGreaterEqual(contrast(theme[text], theme[ground]), 4.5)
            self.assertGreaterEqual(contrast(theme["text"], theme["raised"]), 4.5)
            self.assertGreaterEqual(contrast(theme["text2"], theme["raised"]), 4.5)
            self.assertGreaterEqual(contrast(theme["band-text"], theme["band-bg"]), 4.5)
            self.assertGreaterEqual(contrast(theme["band-text2"], theme["band-bg"]), 4.5)
        # the car screen is always dark, whatever the theme: its text on its ground
        self.assertGreaterEqual(contrast("#f4f4f5", "#111214"), 4.5)
        self.assertGreaterEqual(contrast("#86878d", "#111214"), 4.5)
        self.assertGreaterEqual(contrast("#a4a5aa", "#111214"), 4.5)

    def test_the_dark_theme_is_one_set_of_tokens(self):
        """The dark tokens are written twice, for the system's setting and for the reader's pick, as a media query and an
        attribute can't share a block; the two must say the same."""
        css = strip_comments(self.css)
        blocks = [{name: value.strip() for name, value in re.findall(r"([\w-]+)\s*:\s*([^;]+);", match.group(1))}
                  for match in (re.search(r':root:not\(\[data-theme="light"\]\)\s*\{([^}]*)\}', css),
                                re.search(r':root\[data-theme="dark"\]\s*\{([^}]*)\}', css))]
        self.assertEqual(blocks[0], blocks[1])
        self.assertEqual(blocks[0]["color-scheme"], "dark")
        self.assertIn("--bg", blocks[0])

    def test_the_mark_is_the_logos(self):
        """The needle and the dash are the geometry of docs/logo.svg, which the app's icon draws too."""
        logo = (ROOT / "docs" / "logo.svg").read_text(encoding="utf-8")
        paths = re.findall(r'<path d="([^"]+)"', logo)
        self.assertEqual(paths[:3], [build.NEEDLE_NORTH, build.NEEDLE_SOUTH, build.DASH])
        points = lambda d: tuple(tuple(map(int, p.split(","))) if "," in p else None for p in re.findall(r"\d+,\d+|\d+ \d+", d))
        compact = lambda d: [tuple(map(int, n)) for n in re.findall(r"(\d+)[ ,](\d+)", d.replace("L", " "))]
        self.assertEqual(compact(build.NEEDLE_NORTH)[:4], list(art.NEEDLE_NORTH))
        self.assertEqual(compact(build.NEEDLE_SOUTH)[:4], list(art.NEEDLE_SOUTH))
        self.assertEqual(art.MARK_CENTRE, (48, 47))
        self.assertIn('stroke-width="6"', logo)
        self.assertEqual(art.DASH_WIDTH, 6)
        self.assertIn('fill-opacity="0.45"', logo)

    # ---- images ---------------------------------------------------------------------------------------------

    def test_images_have_alt_text_and_their_real_size(self):
        tmp = Path(self.tmp.name)
        folder = fixture.write_logos(tmp / "logos-img", {"geely-dark.svg": (120, 40), "geely-white.svg": (120, 40),
                                                         "chery-color.png": (60, 20)})
        with_logos = build.build(tmp / "with-logos", logos=folder)
        images = 0
        for out, label in ((with_logos, "logos"), (self.out, "none")):
            for page in build.PAGES.values():
                root, _ = parse((out / page).read_text(encoding="utf-8"))
                for img in root.find(lambda n: n.tag == "img"):
                    with self.subTest(label, page=page, src=img.attrs.get("src")):
                        self.assertGreaterEqual(len(img.attrs.get("alt", "").split()), 1)
                        target = self.local(out, page, img.attrs["src"])
                        self.assertEqual((float(img.attrs["width"]), float(img.attrs["height"])), tuple(map(float, image_size(target))))
                    images += 1
        self.assertGreater(images, 0)
        # the pictures made in code are the size the pages and the manifest say
        self.assertEqual(png_size(self.out / "og.png"), (1200, 630))
        self.assertEqual(png_size(self.out / "social-preview.png"), (1280, 640))
        self.assertEqual(png_size(self.out / "apple-touch-icon.png"), (180, 180))
        self.assertEqual(png_size(self.out / "icon-192.png"), (192, 192))
        self.assertEqual(png_size(self.out / "icon-512.png"), (512, 512))
        ico = (self.out / "favicon.ico").read_bytes()
        self.assertEqual(struct.unpack("<HHH", ico[:6]), (0, 1, 1))
        self.assertEqual(png_size_bytes(ico[22:]), (32, 32))
        # the stage and the car screen's drawing are text-described and hidden from screen readers
        for lang in LANGS:
            (figure,) = self.home[lang].find(lambda n: n.tag == "figure" and "stage" in n.classes())
            self.assertEqual(figure.attrs.get("role"), "img")
            self.assertGreaterEqual(len(figure.attrs.get("aria-label", "").split()), 8)
            for svg in figure.find(lambda n: n.tag == "svg"):
                self.assertEqual(svg.attrs.get("aria-hidden"), "true")

    def test_the_share_pictures_are_drawn_in_code(self):
        """The pictures made by art.py are valid PNGs of full colour, small enough for the apps that fetch them, and
        the same each time."""
        for name, size in (("og.png", (1200, 630)), ("social-preview.png", (1280, 640))):
            data = (self.out / name).read_bytes()
            self.assertEqual((data[24], data[25]), (8, 2))  # 8 bits, RGB
            self.assertLess(len(data), 300_000)
            self.assertEqual(data, art.link_picture(*size))
            raw = zlib.decompress(b"".join(png_chunks(data, b"IDAT")))
            self.assertEqual(len(raw), size[1] * (1 + 3 * size[0]))

    # ---- languages --------------------------------------------------------------------------------------------

    def test_arabic_is_marked_as_arabic_and_reads_right_to_left(self):
        checked = 0
        for kind in KINDS:
            root = self.root_of("none", kind, "ar")
            (html,) = root.find(lambda n: n.tag == "html")
            self.assertEqual((html.attrs.get("lang"), html.attrs.get("dir")), ("ar", "rtl"))
            for node in root.iter():
                for child in node.children:
                    if isinstance(child, str) and ARABIC.search(child):
                        with self.subTest(kind, text=child.strip()[:40]):
                            self.assertEqual(node.nearest("lang"), "ar")
                            self.assertEqual(node.nearest("dir"), "rtl")
                        checked += 1
            # every run of Latin words in the page's own words is marked as English, left to right and not to be translated
            for node in root.iter():
                if node.tag in ("script", "style", "title") or node.inside(lambda n: n.tag in ("code", "svg")):
                    continue
                for child in node.children:
                    if isinstance(child, str) and LATIN_WORD.search(child):
                        with self.subTest(kind, latin=child.strip()[:40]):
                            self.assertEqual(node.nearest("lang"), "en")
                            self.assertEqual(node.nearest("dir"), "ltr")
        self.assertGreater(checked, 60)
        for kind in KINDS:
            root = self.root_of("none", kind, "en")
            (html,) = root.find(lambda n: n.tag == "html")
            self.assertEqual((html.attrs.get("lang"), html.attrs.get("dir")), ("en", "ltr"))
        # the layout mirrors through logical properties: no physical left or right in the stylesheet
        css = strip_comments(self.css)
        self.assertNotRegex(css, r"(?:margin|padding|border)-(?:left|right)\s*:|[{;\s](?:left|right)\s*:|text-align\s*:\s*(?:left|right)|float\s*:")
        self.assertNotRegex(css, r"(?:margin|padding)\s*:\s*[^;]*\b[1-9]\d*px\s+[1-9]\d*px\s+\d+px\s+\d+px", "a four-sided shorthand is physical")
        # the 404 page has a way back to each language, in its own direction
        root = self.pages[("none", build.NOT_FOUND)][0]
        (arabic,) = root.find(lambda n: n.attrs.get("lang") == "ar" and n.attrs.get("dir") == "rtl")
        self.assertTrue(ARABIC.search(arabic.text()))

    def test_the_two_languages_carry_the_same_sections_images_and_numbers(self):
        for kind in KINDS:
            en, ar = self.root_of("none", kind, "en"), self.root_of("none", kind, "ar")
            with self.subTest(kind):
                ids = lambda root: [n.attrs["id"] for n in root.iter() if "id" in n.attrs]
                self.assertEqual(ids(en), ids(ar))
                shape = lambda root: [(n.tag, tuple(n.classes())) for n in root.find(lambda x: x.tag == "main")[0].iter() if "translate" not in n.attrs]
                self.assertEqual(shape(en), shape(ar), "the two pages have different elements")
                numbers = {lang: Counter(re.findall(r"\d+(?:\.\d+)*", squash(visible_text(root)))) for lang, root in (("en", en), ("ar", ar))}
                self.assertEqual(numbers["en"], numbers["ar"])
        # the same copy keys, so no section is said in one language only
        for table in ("page", "nav", "hero", "how", "see", "cars", "dl", "setup", "help", "foot", "privacy", "lost"):
            self.assertEqual({k for k in self.copy["en"] if k.startswith(table + ".")}, {k for k in self.copy["ar"] if k.startswith(table + ".")})
        # and the same logo slots, in the same order
        slots = lambda root: [n.attrs["data-logo"] for n in root.find(lambda x: "data-logo" in x.attrs)]
        self.assertEqual(slots(self.home["en"]), slots(self.home["ar"]))

    def test_each_page_points_to_the_other(self):
        for kind in KINDS:
            urls = {lang: build.page_url(build.PAGES[(kind, lang)]) for lang in LANGS}
            for lang in LANGS:
                page = build.PAGES[(kind, lang)]
                root, other = self.root_of("none", kind, lang), "ar" if lang == "en" else "en"
                with self.subTest(kind, lang=lang):
                    canonical = [n.attrs["href"] for n in root.find(lambda n: n.tag == "link" and n.attrs.get("rel") == "canonical")]
                    self.assertEqual(canonical, [urls[lang]])
                    alternates = {n.attrs["hreflang"]: n.attrs["href"] for n in root.find(
                        lambda n: n.tag == "link" and n.attrs.get("rel") == "alternate")}
                    self.assertEqual(alternates, {"en": urls["en"], "ar": urls["ar"], "x-default": urls["en"]})
                    (switch,) = root.find(lambda n: n.tag == "a" and "pill" in n.classes() and "get" not in n.classes())
                    self.assertEqual((switch.attrs["lang"], switch.attrs["hreflang"]), (other, other))
                    self.assertEqual(self.local(self.out, page, switch.attrs["href"]), self.out / build.PAGES[(kind, other)])
                    self.assertEqual(switch.text(), {"en": "English", "ar": "العربية"}[other])
                    self.assertEqual(switch.attrs["dir"], {"en": "ltr", "ar": "rtl"}[other])
                    self.assertTrue(switch.inside(lambda n: n.tag == "header"))
        root = self.pages[("none", build.NOT_FOUND)][0]
        homes = {self.local(self.out, build.NOT_FOUND, n.attrs["href"]) for n in root.find(
            lambda n: n.tag == "a" and n.parent.tag == "p")}
        self.assertEqual(homes, {self.out / build.PAGES[("home", lang)] for lang in LANGS})

    def test_arabic_copy_follows_the_house_rules(self):
        """An RLM follows punctuation that sits between English runs in the Arabic copy, never an English page,
        never an English-only title and never after &amp;; and the Arabic says مبني, never متبني."""
        ar = (ROOT / "site" / "copy" / "ar.toml").read_text(encoding="utf-8")
        en = (ROOT / "site" / "copy" / "en.toml").read_text(encoding="utf-8")
        self.assertNotIn("متبني", ar)
        for lang in LANGS:
            for state, page, root, _ in self.each_page():
                pass
        for kind in KINDS:
            self.assertNotIn(RLM, (self.out / build.PAGES[(kind, "en")]).read_text(encoding="utf-8"))
        self.assertNotIn(RLM, en)
        self.assertNotIn("&amp;" + RLM, (self.out / "ar" / "index.html").read_text(encoding="utf-8"))
        # punctuation between two English runs is followed by the mark
        between = re.compile(r"[A-Za-z0-9)»”][ \t]*([،,;:؛])(?![‏])[ \t]*(?:\(|[A-Za-z])")
        for key, value in self.copy_text("ar").items():
            with self.subTest(key=key):
                self.assertIsNone(between.search(value), value)
        for page in (build.PAGES[("home", "en")], build.PAGES[("help", "en")], build.PAGES[("privacy", "en")]):
            root, _ = self.pages[("none", page)]
            (title,) = root.find(lambda n: n.tag == "title")
            self.assertNotIn(RLM, title.text())
        # every English-only <title> and Arabic one: Arabic titles carry Arabic
        for kind in KINDS:
            (title,) = self.root_of("none", kind, "ar").find(lambda n: n.tag == "title")
            self.assertTrue(ARABIC.search(title.text()))

    def copy_text(self, lang):
        import tomllib
        with open(ROOT / "site" / "copy" / f"{lang}.toml", "rb") as f:
            tables = tomllib.load(f)
        return {f"{t}.{k}": v for t, values in tables.items() for k, v in values.items()}

    def test_no_stray_space_before_punctuation(self):
        """A comma, a full stop or a colon never follows a space on a page: the space after the three-dot menu's
        icon was once left before its comma."""
        for state, page, root, _ in self.each_page():
            text = squash(visible_text(root))
            with self.subTest(state=state, page=page):
                self.assertIsNone(re.search(r"\s[,.،:؛;!?؟]", text), re.search(r".{20}\s[,.،:؛;!?؟].{5}", text))

    def test_the_copy_keeps_to_the_readme(self):
        """The site's facts are the README's: every number in the English copy is in the README (or is the hash's
        name, or the example date on the drawing's car screen), and every maker and model the cars list names is in it."""
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        numbers = set(re.findall(r"\d+", readme))
        # the privacy page lists the values of the usage counts, whose facts are docs/usage-counts.md's
        counted = set(re.findall(r"\d+", USAGE_DOC))
        for key, value in self.copy_text("en").items():
            if (key.startswith("page.") and key.endswith("_alt")) or key == "hero.date":
                continue
            for number in re.findall(r"\d+", re.sub(r"<[^>]+>|\{\{[^}]+\}\}|&\w+;", "", value)):
                with self.subTest(key=key, number=number):
                    self.assertTrue(number in numbers or (key == "dl.sha" and number == "256")
                                    or (key.startswith("privacy.") and number in counted), number)
        for name in build.LOGOS.values():
            if name != "Android Auto":
                self.assertIn(name, readme)
        for key in ("cars.emgrand", "cars.atlas"):
            for word in self.copy_text("en")[key].split():
                self.assertIn(word, readme)
        text = squash(visible_text(self.home["en"]))
        for phrase in ("Livan X3 Pro", "Chery Tiggo 8", "BAIC BJ30", "Changan CS35 Plus", "EC-KY-4350"):
            self.assertIn(phrase, text)
            self.assertIn(phrase, readme)

    # ---- head: title, description, cards ----------------------------------------------------------------------

    def test_every_page_allows_only_its_own_files(self):
        """A Content-Security-Policy right after the charset lets a page load only the site's own files, and no page
        has an inline script, a style block, a style attribute or an event handler that the policy would block."""
        for state, page, root, errors in self.each_page():
            with self.subTest(state=state, page=page):
                (head,) = root.find(lambda n: n.tag == "head")
                metas = [n for n in head.children if isinstance(n, Node) and n.tag == "meta"]
                self.assertEqual(metas[0].attrs.get("charset"), "utf-8")
                self.assertEqual(metas[1].attrs.get("http-equiv"), "Content-Security-Policy")
                policy = [part.strip() for part in metas[1].attrs["content"].split(";")]
                for rule in ("default-src 'self'", CONNECT, "object-src 'none'", "base-uri 'none'", "form-action 'none'"):
                    self.assertIn(rule, policy)
                # the counts' host is the one other site a page may talk to, and only to send (connect-src)
                self.assertEqual([p for p in policy if "http" in p], [CONNECT])
                self.assertFalse([p for p in policy if "unsafe" in p or "*" in p])
                for node in root.iter():
                    self.assertNotEqual(node.tag, "style")
                    self.assertFalse(node.tag == "script" and "src" not in node.attrs, "an inline script")
                    self.assertNotIn("style", node.attrs)
                    self.assertFalse([a for a in node.attrs if a.startswith("on")], f"an event handler on <{node.tag}>")

    def test_the_cars_intro_agrees_with_the_list(self):
        """The car tested with Hopscreen is named in the intro, so the intro never says there are no results."""
        for lang in LANGS:
            with self.subTest(lang=lang):
                self.assertIn("Hopscreen", self.copy[lang]["cars.emgrand27_where"])
                self.assertIn("Emgrand", self.copy[lang]["cars.intro"])
                self.assertIn("2027", self.copy[lang]["cars.intro"])
        self.assertNotIn("no car results", self.copy["en"]["cars.intro"])

    def test_title_description_and_share_card_on_every_page(self):
        for kind in KINDS:
            for lang in LANGS:
                page = build.PAGES[(kind, lang)]
                root = self.root_of("none", kind, lang)
                with self.subTest(kind, lang=lang):
                    url = build.page_url(page)
                    meta = {n.attrs.get("name") or n.attrs.get("property"): n.attrs.get("content")
                            for n in root.find(lambda n: n.tag == "meta")}
                    (title,) = root.find(lambda n: n.tag == "title")
                    self.assertIn("Hopscreen", title.text())
                    for key in ("description", "og:title", "og:description", "og:image", "og:image:alt", "og:url", "og:type",
                                "og:locale", "og:locale:alternate", "twitter:card", "twitter:title", "twitter:description",
                                "twitter:image", "twitter:image:alt"):
                        self.assertTrue(meta.get(key), key)
                    self.assertGreaterEqual(len(meta["description"]), 40)
                    self.assertEqual(meta["og:url"], url)
                    self.assertEqual((meta["og:locale"], meta["og:locale:alternate"]),
                                     ("en_US", "ar_EG") if lang == "en" else ("ar_EG", "en_US"))
                    self.assertEqual(meta["twitter:card"], "summary_large_image")
                    self.assertEqual((meta["twitter:title"], meta["twitter:description"]), (meta["og:title"], meta["og:description"]))
                    self.assertEqual(meta["og:title"], title.text())
                    for key in ("og:image", "twitter:image"):
                        self.assertEqual(meta[key], build.URL + "og.png")
                        self.assertEqual(png_size(self.out / meta[key][len(build.URL):]),
                                         (int(meta["og:image:width"]), int(meta["og:image:height"])))
                    self.assertEqual((meta["og:image:width"], meta["og:image:height"], meta["og:image:type"]), ("1200", "630", "image/png"))
                    self.assertEqual(meta["twitter:image:alt"], meta["og:image:alt"])
                    self.assertGreaterEqual(len(meta["og:image:alt"].split()), 8)
                    if lang == "ar":
                        self.assertTrue(ARABIC.search(title.text()) and ARABIC.search(meta["description"]))
                        self.assertTrue(ARABIC.search(meta["og:image:alt"]))
                    else:
                        self.assertFalse(ARABIC.search(title.text() + meta["description"] + meta["og:image:alt"]))
                    # the favicon set: svg, ico, apple touch icon and the manifest
                    rels = {(n.attrs["rel"], n.attrs.get("type") or n.attrs.get("sizes", "")) for n in root.find(lambda n: n.tag == "link")}
                    for want in (("icon", "image/svg+xml"), ("icon", "32x32"), ("apple-touch-icon", ""), ("manifest", "")):
                        self.assertIn(want, rels)
        # the titles and descriptions differ from page to page
        titles = {self.root_of("none", k, l).find(lambda n: n.tag == "title")[0].text() for k in KINDS for l in LANGS}
        self.assertEqual(len(titles), len(KINDS) * len(LANGS))
        root = self.pages[("none", build.NOT_FOUND)][0]
        meta = {n.attrs.get("name"): n.attrs.get("content") for n in root.find(lambda n: n.tag == "meta")}
        self.assertEqual(meta["robots"], "noindex")

    # ---- the pages' parts --------------------------------------------------------------------------------------

    def test_the_header_has_the_logo_with_the_name_and_no_download_button_before_a_release(self):
        for lang in LANGS:
            for state, out in self.builds.items():
                root = self.root_of(state, "home", lang)
                (header,) = root.find(lambda n: n.tag == "header")
                with self.subTest(lang=lang, state=state):
                    (brand,) = header.find(lambda n: "brand" in n.classes())
                    self.assertTrue(brand.find(lambda n: n.tag == "svg" and n.attrs.get("aria-hidden") == "true"))
                    self.assertEqual(squash(brand.text()), "Hopscreen")
                    self.assertTrue(brand.attrs.get("aria-label"))
                    buttons = header.find(lambda n: "get" in n.classes())
                    if state == "none":
                        self.assertEqual(buttons, [])
                        self.assertFalse(header.find(lambda n: n.tag == "a" and ".apk" in n.attrs.get("href", "")))
                    else:
                        (get,) = buttons
                        self.assertEqual(get.attrs["href"], f"{fixture.REPO}/releases/download/{fixture.TAG}/{fixture.APK}")

    def test_the_help_page_and_the_privacy_page(self):
        for lang in LANGS:
            home, help_ = self.home[lang], self.root_of("none", "help", lang)
            with self.subTest(lang):
                fixes = help_.find(lambda n: n.tag == "section" and "fix" in n.classes())
                self.assertEqual([f.attrs["id"] for f in fixes], ["fix-1", "fix-2", "fix-3", "fix-4"])
                for fix in fixes:
                    self.assertTrue(squash(fix.find(lambda n: n.tag == "h2")[0].text()) and squash(fix.find(lambda n: n.tag == "p")[0].text()))
                # the home page links each fix, and the known limits are on both
                links = {n.attrs["href"].split("#")[1] for n in home.find(lambda n: n.tag == "a" and "#fix-" in n.attrs.get("href", ""))}
                self.assertEqual(links, {"fix-1", "fix-2", "fix-3", "fix-4"})
                self.assertEqual(len(home.find(lambda n: "limits" in n.classes())), 1)
                self.assertEqual(len(help_.find(lambda n: "limits" in n.classes())), 1)
                privacy = self.root_of("none", "privacy", lang)
                # the notice replaced the stub (#173): no line says it is not written yet, on the page or in its description
                self.assertNotIn(STUB[lang], squash(visible_text(privacy)))
                self.assertNotIn(STUB[lang], self.copy_text(lang)["page.privacy_description"])
                self.assertFalse(privacy.find(lambda n: "stub" in n.classes()))
                self.assertTrue(privacy.find(lambda n: n.tag == "meta" and n.attrs.get("name") == "description"))
                # the privacy page says what is sent to the car, and only on the owner's choice
                (location,) = privacy.find(lambda n: n.tag == "section" and n.attrs.get("id") == "location")
                words = squash(visible_text(location))
                for needle in LOCATION_WORDS[lang]:
                    self.assertIn(needle, words)
                # every page links the privacy page and the help page from its footer
                for kind in KINDS:
                    root = self.root_of("none", kind, lang)
                    (footer,) = root.find(lambda n: n.tag == "footer")
                    page = build.PAGES[(kind, lang)]
                    targets = {self.local(self.out, page, a.attrs["href"]) for a in footer.find(lambda n: n.tag == "a" and "github" not in n.attrs.get("href", ""))}
                    self.assertIn(self.out / build.PAGES[("privacy", lang)], targets)
                    self.assertIn(self.out / build.PAGES[("help", lang)], targets)

    def test_the_privacy_page_says_what_the_website_counts_in_both_languages(self):
        """The privacy page has a "This website" section next to Location, in both languages: what is counted, each
        prop and value counts.js sends, that the counts keep nothing in the browser, where they go, and that Do Not
        Track or Global Privacy Control stops them. In the Arabic copy each run of English is isolated (AgDR-0016)."""
        for lang in LANGS:
            root = self.root_of("none", "privacy", lang)
            with self.subTest(lang):
                sections = [n.attrs["id"] for n in root.find(lambda n: n.tag == "section" and "fix" in n.classes())]
                self.assertEqual(sections, PRIVACY_SECTIONS)
                (website,) = root.find(lambda n: n.attrs.get("id") == "website")
                words = squash(visible_text(website))
                for needle in WEBSITE_WORDS[lang] + WEBSITE_CLAUSES[lang]:
                    self.assertIn(needle, words)
                self.assertEqual(len(website.find(lambda n: n.tag == "h2")), 1)
        # the English names every value that is a word, and the tags of shared links, in either language
        english = squash(visible_text(self.root_of("none", "privacy", "en").find(lambda n: n.attrs.get("id") == "website")[0]))
        arabic = squash(visible_text(self.root_of("none", "privacy", "ar").find(lambda n: n.attrs.get("id") == "website")[0]))
        for props in COUNTED.values():
            for prop, values in props.items():
                for value in values or ():
                    if value in ("none", "404"):  # no tag says nothing; the 404 page is "not found"
                        continue
                    with self.subTest(prop=prop, value=value):
                        self.assertRegex(english, rf"\b{value}\b")
        for value in COUNTED["page_view"]["source"][1:] + COUNTED["page_view"]["lang"] + ["apk"]:
            self.assertRegex(arabic, rf"\b{value}\b")
        # the Arabic: every Latin run in the section's copy sits between FSI and PDI (written \\u2068 and \\u2069 in
        # ar.toml), with no-break spaces inside a run of more than one word
        fsi, pdi = "\N{FIRST STRONG ISOLATE}", "\N{POP DIRECTIONAL ISOLATE}"
        for key, value in self.copy_text("ar").items():
            if not key.startswith("privacy.website_"):
                continue
            with self.subTest(key=key):
                self.assertEqual(value.count(fsi), value.count(pdi))
                self.assertNotRegex(re.sub(f"{fsi}[^{pdi}]*{pdi}", "", value), r"[A-Za-z]", "a Latin run that is not isolated")
                runs = re.findall(f"{fsi}([^{pdi}{fsi}]*){pdi}", value)
                self.assertEqual(len(runs), value.count(fsi), "an isolate inside another")
                for run in runs:
                    self.assertRegex(run, r"\A[A-Za-z]+(?:\N{NO-BREAK SPACE}[A-Za-z]+)*\Z")

    def usage_text(self, lang):
        """The visible text of the sections on the app's usage counts, without the isolates of the Arabic copy."""
        root = self.root_of("none", "privacy", lang)
        sections = root.find(lambda n: n.tag == "section" and n.attrs.get("id", "").startswith("usage"))
        parts = [visible_text(n) for s in sections for n in s.find(lambda n: n.tag in ("h2", "p", "li"))]
        return squash(" ".join(parts)).replace("\N{FIRST STRONG ISOLATE}", "").replace("\N{POP DIRECTIONAL ISOLATE}", "")

    def test_the_privacy_page_says_what_the_app_counts_in_both_languages(self):
        """The privacy notice (#173) replaces the stub. In both languages it says, clause by clause, what the app sends
        and when, where it goes, for how long, what Aptabase adds (the country, the region and the daily code), that the
        keys are public, how to turn the counts off, the other services, and how to reach the project on GitHub."""
        for lang in LANGS:
            text = self.usage_text(lang)
            root = self.root_of("none", "privacy", lang)
            page = squash(visible_text(root.find(lambda n: n.tag == "main")[0])).replace(
                "\N{FIRST STRONG ISOLATE}", "").replace("\N{POP DIRECTIONAL ISOLATE}", "")
            with self.subTest(lang):
                for clause in USAGE_CLAUSES[lang]:
                    self.assertIn(clause, page)
                for section_id, clauses in SECTION_CLAUSES[lang].items():
                    (section,) = root.find(lambda n, i=section_id: n.attrs.get("id") == i)
                    section_text = squash(visible_text(section)).replace("\N{FIRST STRONG ISOLATE}", "").replace(
                        "\N{POP DIRECTIONAL ISOLATE}", "")
                    for clause in clauses:
                        self.assertIn(clause, section_text, section_id)
                self.assertTrue(text)
                # each section has one heading and says something
                for section in root.find(lambda n: n.tag == "section" and "fix" in n.classes()):
                    self.assertEqual(len(section.find(lambda n: n.tag == "h2")), 1, section.attrs["id"])
                    self.assertTrue(section.find(lambda n: n.tag in ("p", "ul")), section.attrs["id"])
                # privacy questions go to the issues on GitHub, and the page names no mail address
                (contact,) = root.find(lambda n: n.attrs.get("id") == "contact")
                self.assertEqual([a.attrs["href"] for a in contact.find(lambda n: n.tag == "a")], [ISSUES])
                html_text = (self.out / build.PAGES[("privacy", lang)]).read_text(encoding="utf-8")
                self.assertNotRegex(html_text, r"[\w.+-]+@[\w-]+\.[a-z]{2,}", "a mail address")

    def test_the_privacy_page_lists_each_event_field_and_value_of_docs_usage_counts(self):
        """docs/usage-counts.md lists every event, field and value that the code can send (the app's
        UsageCountsDocTest compares the two). The privacy page names each of them in both languages, so the line
        "The privacy page lists each value." of the notice and of the guide is true."""
        row = re.compile(r"^\| `([A-Za-z0-9_]+)` \| (.+?) \| (.+) \|$", re.M)
        fields = row.findall(USAGE_DOC)
        events = re.findall(r"^### `([a-z_]+)`$", USAGE_DOC, re.M)
        self.assertEqual(events, ["install", "active_month", "week_summary", "crash", "car_month"])
        self.assertGreater(len(fields), 70)
        values = set()
        for _, cell, _ in fields:
            if cell.startswith("one of "):
                values |= set(re.findall(r"`([^`]+)`", cell))
            elif cell.startswith("whole number from "):
                values |= set(re.findall(r"`(\d+)`", cell))
            elif cell.startswith("pattern "):
                values |= set(re.findall(r"`([^`]+)`", cell.split(", else ", 1)[1])) if ", else " in cell else set()
            else:
                self.assertEqual(cell, "`true` or `false`")
                values |= {"true", "false"}
        names = events + [name for name, _, _ in fields]
        for lang in LANGS:
            text = self.usage_text(lang)
            for word in sorted(set(names) | values):
                with self.subTest(lang=lang, value=word):
                    self.assertRegex(text, rf"(?<![A-Za-z0-9_@.+-]){re.escape(word)}(?![A-Za-z0-9_@+-])")
        # the guide says that the page holds the list, in both languages
        self.assertIn("The privacy page lists each value.", (ROOT / "docs" / "guide.md").read_text(encoding="utf-8"))
        self.assertIn("صفحة الخصوصية فيها كل قيمة.", (ROOT / "docs" / "guide.ar.md").read_text(encoding="utf-8"))

    def test_the_privacy_page_makes_no_claim_that_the_code_does_not_support(self):
        """The page never says that the counts cannot be linked (Aptabase's daily code links one day's events), that
        they are off by default, or anything of the log upload, which comes in a later release; and it names no mail
        address. The tests of these words fail on a false claim that a later edit adds."""
        for lang in LANGS:
            root = self.root_of("none", "privacy", lang)
            text = squash(visible_text(root)).lower()
            source = (self.out / build.PAGES[("privacy", lang)]).read_text(encoding="utf-8").lower()
            for claim in FALSE_CLAIMS[lang]:
                with self.subTest(lang=lang, claim=claim):
                    self.assertNotIn(claim.lower(), text)
                    self.assertNotIn(claim.lower(), source)
            for pattern in FALSE_PATTERNS[lang]:
                with self.subTest(lang=lang, pattern=pattern):
                    self.assertNotRegex(text, pattern)
        # the made-up key of the tests is the only key the copy may ever show, and it does not
        for lang in LANGS:
            self.assertNotRegex((ROOT / "site" / "copy" / f"{lang}.toml").read_text(encoding="utf-8"), r"A-EU-[A-Za-z0-9]")

    def test_the_arabic_privacy_notice_isolates_each_latin_run(self):
        """In the Arabic copy of the notice (#173), every Latin run sits between FSI and PDI (written \\u2068 and
        \\u2069 in ar.toml), with no-break spaces inside a run of more than one word and no plain space, as AgDR-0016
        decides. The website section has its own test; the Location section is the earlier approved text."""
        fsi, pdi = "\N{FIRST STRONG ISOLATE}", "\N{POP DIRECTIONAL ISOLATE}"
        checked = 0
        for key, value in self.copy_text("ar").items():
            if not key.startswith("privacy.") or key.startswith(("privacy.website_", "privacy.location_")):
                continue
            with self.subTest(key=key):
                self.assertEqual(value.count(fsi), value.count(pdi))
                self.assertNotRegex(re.sub(f"{fsi}[^{pdi}]*{pdi}", "", value), r"[A-Za-z]", "a Latin run that is not isolated")
                runs = re.findall(f"{fsi}([^{pdi}{fsi}]*){pdi}", value)
                self.assertEqual(len(runs), value.count(fsi), "an isolate inside another")
                for run in runs:
                    self.assertRegex(run, r"\A[\w.+@/'-]+(?:\N{NO-BREAK SPACE}[\w.+@/'-]+)*\Z")
                checked += len(runs)
        self.assertGreater(checked, 300)

    def test_each_page_counts_once_with_the_websites_key(self):
        """In the build that counts, each page and the 404 page has one counting script, deferred, from the site
        itself, with the key, the EU address, the published host, the page, its language and the version on its
        element. Every value it names is on the fixed lists."""
        self.assertEqual(build.COUNTS_HOST, "mohammedel-sayedahmed.github.io")
        self.assertTrue((self.counted / build.COUNTER).is_file())
        for page in [*build.PAGES.values(), build.NOT_FOUND]:
            root, _ = self.pages[("counted", page)]
            with self.subTest(page):
                (counter,) = root.find(lambda n: n.tag == "script" and "data-key" in n.attrs)
                self.assertEqual(self.local(self.counted, page, counter.attrs["src"]), self.counted / build.COUNTER)
                self.assertIn("defer", counter.attrs)
                self.assertTrue(counter.inside(lambda n: n.tag == "head"))
                kind = next((k for (k, l), p in build.PAGES.items() if p == page), "404")
                lang = "ar" if page.startswith("ar/") else "en"
                self.assertEqual({k: v for k, v in counter.attrs.items() if k.startswith("data-")},
                                 {"data-page": kind, "data-lang": lang, "data-key": FAKE_KEY, "data-endpoint": ENDPOINT,
                                  "data-host": build.COUNTS_HOST, "data-version": "0.1.0"})
                self.assertIn(counter.attrs["data-page"], COUNTED["page_view"]["page"])
                self.assertIn(counter.attrs["data-lang"], COUNTED["page_view"]["lang"])

    def test_the_counts_check_before_they_send_and_hold_only_the_listed_values(self):
        """counts.js stops before anything is sent when Do Not Track or Global Privacy Control is on, when automation
        drives the browser (navigator.webdriver) or when the page isn't on the published host; keeps nothing in the
        browser; and sends only the two events, with the props, values and system props of the fixed lists, checked
        again on the way out. A shared link's tag comes from ?source=, ?ref=, ?src= or utm_source=. The download links
        name what they are from the same lists."""
        js = (self.counted / build.COUNTER).read_text(encoding="utf-8")
        self.assertEqual(js, (ROOT / "site" / build.COUNTER).read_text(encoding="utf-8"))
        code = re.sub(r"/\*.*?\*/|//[^\n]*", "", js, flags=re.S)
        before = code[:code.index("function send(")]
        self.assertRegex(before, r'\n  if \(nav\.doNotTrack === "1" \|\| window\.doNotTrack === "1" \|\| '
                                 r'nav\.globalPrivacyControl === true\) return;')
        self.assertRegex(before, r'\n  if \(nav\.webdriver === true\) return;')
        self.assertRegex(before, r'\n  if \(!script \|\| !window\.fetch \|\| location\.hostname !== script\.getAttribute\("data-host"\)\) return;')
        self.assertNotRegex(code, r"(?i)localStorage|sessionStorage|indexedDB|cookie|caches|openDatabase")
        # the request, exactly: no extra header, no referrer, no cookie, and the body below
        init = re.search(r"fetch\(endpoint, \{(.*?)\}\)\.catch", code, re.S).group(1)
        self.assertEqual(" ".join(init.split()),
                         'method: "POST", keepalive: true, credentials: "omit", cache: "no-store", '
                         'referrerPolicy: "no-referrer", headers: {"App-Key": key, "Content-Type": "application/json"}, '
                         'body: JSON.stringify({timestamp: new Date().toISOString(), sessionId: session, eventName: name, '
                         'systemProps: SYSTEM, props: props})')
        # the referrer is a host name only: the pattern, and the function that takes the host from the address
        self.assertIn("\n  var HOST = " + r"/^[a-z0-9._:\[\]-]{1,60}$/;" + "\n", code)
        referrer = re.search(r"\n  function referrer\(\) \{(.*?)\n  \}\n", code, re.S).group(1)
        self.assertEqual(" ".join(referrer.split()),
                         'var host; try { host = new URL(document.referrer).hostname.toLowerCase().replace(/^www\\./, ""); '
                         '} catch (e) { return "none"; } return !host || host === location.hostname.replace(/^www\\./, "") '
                         '? "none" : host.slice(0, 60);')
        # the events and their props, and the system props, exactly
        self.assertEqual(json.loads(re.search(r"var EVENTS = (\{.*?\});", code, re.S).group(1)), COUNTED)
        system = re.search(r"var SYSTEM = \{(.*?)\};", code, re.S).group(1)
        self.assertEqual(re.findall(r"(?:^|,)\s*(\w+):", system), SYSTEM_PROPS)
        # and their values: the language and the version cut short, and the system as one word from a fixed list
        self.assertEqual(" ".join(system.split()),
                         'locale: (nav.language || "").slice(0, 10), appVersion: (script.getAttribute("data-version") '
                         '|| "").slice(0, 50), isDebug: false, sdkVersion: "hopscreen-site@1", osName: system()')
        words = re.search(r"\n  function system\(\) \{.*?\n    return (.*?);\n  \}\n", code, re.S).group(1)
        self.assertEqual(re.sub(r'"(?:Android|iOS|Windows|macOS|Linux|other)"|/[a-z|]+/i\.test\(said\)|[?:\s]', "", words), "")
        self.assertEqual({name: re.findall(r"(\w+):", props) for name, props in re.findall(r'send\("(\w+)", \{([^}]*)\}\)', code)},
                         {name: list(props) for name, props in COUNTED.items()})
        body = re.search(r"body: JSON\.stringify\(\{(.*?)\}\)", code, re.S).group(1)
        self.assertEqual(re.findall(r"(\w+):", body), ["timestamp", "sessionId", "eventName", "systemProps", "props"])
        self.assertIn("if (!checked(name, props)) return;", code)
        self.assertIn("allowed[prop].indexOf(value) >= 0", code)
        # ?source=linkedin and ?ref=linkedin give source: linkedin, as do Sedjem's ?src= and utm_source=
        self.assertIn('tags = [query.get("source"), query.get("ref"), query.get("src"), query.get("utm_source")];', code)
        self.assertIn('EVENTS.page_view.source.indexOf(tag) >= 0', code)
        # the download links: the header's and the download section's, each naming the file and its place
        for page in build.PAGES.values():
            root, _ = self.pages[("counted", page)]
            links = root.find(lambda n: n.tag == "a" and "data-download" in n.attrs)
            places = [n.attrs["data-place"] for n in links]
            with self.subTest(page):
                self.assertEqual(places, ["header", "download"] if page in (build.PAGES[("home", l)] for l in LANGS) else ["header"])
                for link in links:
                    self.assertIn(link.attrs["data-download"], COUNTED["download"]["file"])
                    self.assertIn(link.attrs["data-place"], COUNTED["download"]["place"])
                    self.assertTrue(link.attrs["href"].endswith(".apk"))
                # every link to the APK is counted
                apk = root.find(lambda n: n.tag == "a" and n.attrs.get("href", "").endswith(".apk"))
                self.assertEqual(apk, links)

    def test_without_a_key_nothing_counts(self):
        """A build without a key has no counting script on any page and no counts.js, and never names the counts'
        address. A key of another kind is refused, and the message does not repeat it."""
        for state in ("none", "release"):
            self.assertFalse((self.builds[state] / build.COUNTER).exists())
            for page in [*build.PAGES.values(), build.NOT_FOUND]:
                with self.subTest(state=state, page=page):
                    root, _ = self.pages[(state, page)]
                    self.assertFalse(root.find(lambda n: n.tag == "script" and "data-key" in n.attrs))
                    self.assertNotIn("aptabase.com/api", (self.builds[state] / page).read_text(encoding="utf-8"))
        for key in ("A-US-3941212028", "A-SH-1234567890", "A-EU-", "eu-3941212028", 'A-EU-1" onload="x'):
            with self.subTest(key), self.assertRaises(SystemExit) as refused:
                build.counts(build.COUNTER, "home", "en", key, "")
            self.assertNotIn(key, str(refused.exception))
        self.assertEqual(build.counts(build.COUNTER, "home", "en", "", "1.0.0"), "")

    def test_the_footer_says_the_names_and_logos_are_not_hopscreens(self):
        for state, page, root, _ in self.each_page():
            if page == build.NOT_FOUND:
                continue
            lang = "ar" if page.startswith("ar/") else "en"
            (footer,) = root.find(lambda n: n.tag == "footer")
            text = squash(visible_text(footer))
            with self.subTest(state=state, page=page):
                self.assertIn(FOOTER_LINE[lang], text)
        # the README's own wording about Google stays where it fits
        text = squash(visible_text(self.home["en"].find(lambda n: n.tag == "footer")[0]))
        self.assertIn("Android Auto is a trademark of Google LLC", text)
        # a quiet star line in the footer, linking the repository
        for lang in LANGS:
            (star,) = self.home[lang].find(lambda n: "star" in n.classes())
            self.assertEqual([a.attrs["href"] for a in star.find(lambda n: n.tag == "a")], [fixture.REPO])
            self.assertTrue(star.inside(lambda n: n.tag == "footer"))

    # ---- the download -------------------------------------------------------------------------------------------

    def download(self, state, lang):
        (section,) = self.root_of(state, "home", lang).find(lambda n: n.attrs.get("id") == "download")
        return section

    def test_the_download_works_without_javascript_and_says_when_there_is_no_release(self):
        releases = f"{fixture.REPO}/releases"
        for lang in LANGS:
            section = self.download("none", lang)
            hrefs = [a.attrs["href"] for a in section.find(lambda n: n.tag == "a")]
            with self.subTest(lang):
                self.assertIn(releases, hrefs)  # the Releases page
                self.assertIn(f"{fixture.REPO}#building", hrefs)  # until then, the source
                self.assertFalse([h for h in hrefs if h.endswith(".apk")])
                self.assertFalse(section.find(lambda n: n.tag in ("dl", "data", "code")))
                # plain links: no script, no handler, in the page or the section
                self.assertFalse(section.find(lambda n: n.tag in ("script", "button") or any(a.startswith("on") for a in n.attrs)))
            self.assertIn("No release yet" if lang == "en" else "مفيش إصدار", squash(visible_text(section)))

    def test_with_a_release_the_download_is_its_apk_with_its_version_size_and_sha256(self):
        url = f"{fixture.REPO}/releases/download/{fixture.TAG}/{fixture.APK}"
        for lang in LANGS:
            section = self.download("release", lang)
            with self.subTest(lang):
                (button,) = section.find(lambda n: n.tag == "a" and "btn" in n.classes())
                self.assertEqual(button.attrs["href"], url)
                text = squash(visible_text(section))
                self.assertIn("Hopscreen 0.1.0", text)
                self.assertIn(fixture.APK, text)
                (size,) = section.find(lambda n: n.tag == "data")
                self.assertEqual((size.attrs["value"], squash(size.text())), (str(fixture.SIZE), "7.0 MB"))
                (sha,) = section.find(lambda n: n.tag == "code")
                self.assertEqual(sha.text(), fixture.SHA)
                self.assertIn(f"{fixture.REPO}/releases", [a.attrs["href"] for a in section.find(lambda n: n.tag == "a")])
                self.assertFalse(section.find(lambda n: n.tag in ("script", "button")))

    def test_the_sha256_comes_from_the_release_and_a_release_that_cannot_be_used_is_none(self):
        tmp = Path(self.tmp.name)

        def state(name, data=None, sums=None):
            folder = fixture.write_release(tmp / name, data, sums)
            return build.release(folder)

        self.assertEqual(state("a")["sha256"], fixture.SHA)  # GitHub's digest
        self.assertEqual(state("b", fixture.release_json(digest=False), fixture.SUMS)["sha256"], fixture.SHA)  # SHA256SUMS.txt
        self.assertIsNone(state("c", fixture.release_json(digest=False))["sha256"])  # neither: none shown
        other = f"{fixture.OTHER_SHA}  {fixture.APK}\n"
        self.assertIsNone(state("d", None, other)["sha256"])  # they differ: none shown
        # not a release the page may offer
        self.assertIsNone(state("e", fixture.release_json(prerelease=True)))
        self.assertIsNone(state("f", fixture.release_json(draft=True)))
        self.assertIsNone(state("g", fixture.release_json(tag="v0.1.0-preview.1")))
        data = fixture.release_json()
        data["assets"] = [a for a in data["assets"] if not a["name"].endswith(".apk")]
        self.assertIsNone(state("h", data))  # no APK in it
        data = fixture.release_json()
        data["assets"][0]["browser_download_url"] = "https://example.com/Hopscreen.apk"
        self.assertIsNone(state("i", data))  # served from another site
        data = fixture.release_json()
        data["assets"][0]["size"] = "big"
        self.assertIsNone(state("j", data))
        broken = tmp / "k"
        broken.mkdir()
        (broken / "release.json").write_text("not json", encoding="utf-8")
        self.assertIsNone(build.release(broken))
        self.assertIsNone(build.release(tmp / "missing"))
        self.assertIsNone(build.release(None))
        # a release that can't be used leaves the page in the no-release state
        out = build.build(tmp / "broken-site", latest=broken)
        root, _ = parse((out / "index.html").read_text(encoding="utf-8"))
        (section,) = root.find(lambda n: n.attrs.get("id") == "download")
        self.assertIn("No release yet", squash(visible_text(section)))

    # ---- the theme, the logo slots, motion -----------------------------------------------------------------------

    def test_the_theme_follows_the_system_without_javascript(self):
        css = strip_comments(self.css)
        # the system's setting alone picks the theme: color-scheme, and the dark tokens under the media query
        self.assertIn("color-scheme: light dark;", css)
        self.assertRegex(css, r'@media \(prefers-color-scheme: dark\) \{\s*:root:not\(\[data-theme="light"\]\) \{')
        for state, page, root, _ in self.each_page():
            (html,) = root.find(lambda n: n.tag == "html")
            self.assertNotIn("data-theme", html.attrs, "only site.js picks a theme, so the page follows the system without it")
            self.assertNotIn("class", html.attrs)
        # the button is not shown unless site.js ran: hidden by default, shown under .can-switch-theme
        self.assertRegex(css, r"\n\.theme \{[^}]*display: none;")
        self.assertRegex(css, r"\n\.can-switch-theme \.theme \{ display: inline-flex; \}")
        self.assertIn('root.classList.add("can-switch-theme")', self.js)
        self.assertNotRegex(css, r"\n\.theme \{[^}]*display: (?:inline-flex|flex|block)")
        # the button: named for what a press does, in the page's language, with a sun and a moon hidden from screen readers
        names = {}
        for lang in LANGS:
            for kind in KINDS:
                root = self.root_of("none", kind, lang)
                (button,) = root.find(lambda n: n.tag == "button" and "data-theme-switch" in n.attrs)
                with self.subTest(lang=lang, kind=kind):
                    self.assertTrue(button.inside(lambda n: n.tag == "header"))
                    self.assertEqual(button.attrs.get("type"), "button")
                    names[lang] = (button.attrs["data-to-dark"], button.attrs["data-to-light"])
                    self.assertEqual(len(set(names[lang])), 2)
                    self.assertEqual((button.attrs["aria-label"], button.attrs["title"]), (names[lang][0], names[lang][0]))
                    icons = button.find(lambda n: n.tag == "svg")
                    self.assertEqual([i.classes() for i in icons], [["icon-light"], ["icon-dark"]])
                    self.assertEqual({i.attrs.get("aria-hidden") for i in icons}, {"true"})
        self.assertEqual(names["en"], ("Switch to the dark theme", "Switch to the light theme"))
        self.assertTrue(all(ARABIC.search(n) for n in names["ar"]))
        self.assertRegex(css, r"\n\.theme \.icon-light \{ display: var\(--view-dark\); \}\n\.theme \.icon-dark \{ display: var\(--view-light\); \}")
        # site.js keeps only a real pick, under the site's own key, and the system's theme is no pick
        self.assertRegex(self.js, r'var KEY = "hopscreen-site-theme";')
        self.assertIn('choice === "light" || choice === "dark" ? choice : "system"', self.js)
        self.assertIn('choice = to === systems() ? "system" : to;', self.js)
        self.assertIn("localStorage.removeItem(KEY)", self.js)
        # the browser's bars match the header, which is ink in both themes
        themes = [n.attrs["content"] for n in self.home["en"].find(lambda n: n.attrs.get("name") == "theme-color")]
        self.assertEqual(themes, ["#111214"])

    def test_the_logo_slots_fall_back_to_the_name_in_type(self):
        for lang in LANGS:
            for state in self.builds:
                root = self.root_of(state, "home", lang)
                slots = root.find(lambda n: "data-logo" in n.attrs)
                with self.subTest(lang=lang, state=state):
                    self.assertGreaterEqual({s.attrs["data-logo"] for s in slots}, set(build.LOGOS))
                    for slot in slots:
                        name = build.LOGOS[slot.attrs["data-logo"]]
                        self.assertFalse(slot.find(lambda n: n.tag == "img"), "no logo file yet")
                        (word,) = slot.find(lambda n: "logo-name" in n.classes())
                        self.assertEqual((word.text(), word.attrs["lang"], word.attrs["dir"], word.attrs["translate"]), (name, "en", "ltr", "no"))

    def test_logo_files_fill_their_slots(self):
        tmp = Path(self.tmp.name)
        folder = fixture.write_logos(tmp / "logos", {"geely-dark.svg": (120, 40), "geely-white.svg": (120, 40), "chery-color.png": (60, 20),
                                                    "qdlink-white.svg": (100, 30)})
        (folder / "README.md").write_text("notes", encoding="utf-8")
        (folder / "manifest.json").write_text("{}", encoding="utf-8")
        out = build.build(tmp / "logo-site", logos=folder)
        root, _ = parse((out / "index.html").read_text(encoding="utf-8"))
        slot = lambda name: root.find(lambda n: n.attrs.get("data-logo") == name)
        # a light and a dark form: two images, one for each theme, the dark form on the light theme
        geely = slot("geely")[0]
        imgs = geely.find(lambda n: n.tag == "img")
        self.assertEqual([(i.classes(), i.attrs["src"]) for i in imgs], [(["on-light"], "logos/geely-dark.svg"), (["on-dark"], "logos/geely-white.svg")])
        self.assertTrue(all(i.attrs["alt"] == "Geely" for i in imgs))
        self.assertFalse(geely.find(lambda n: "logo-name" in n.classes()))
        # one form only: one image for both themes
        (chery,) = slot("chery")[0].find(lambda n: n.tag == "img")
        self.assertEqual((chery.attrs["src"], chery.attrs["alt"], chery.attrs.get("class")), ("logos/chery-color.png", "Chery", None))
        (qd,) = slot("qdlink")[0].find(lambda n: n.tag == "img")
        self.assertEqual(qd.attrs["src"], "logos/qdlink-white.svg")
        # the others stay in type
        self.assertFalse(slot("proton")[0].find(lambda n: n.tag == "img"))
        self.assertTrue(slot("proton")[0].find(lambda n: "logo-name" in n.classes()))
        # the files are published, unchanged, and nothing else comes with them
        for name in ("geely-dark.svg", "geely-white.svg", "chery-color.png", "qdlink-white.svg"):
            self.assertEqual((out / "logos" / name).read_bytes(), (folder / name).read_bytes())
        self.assertEqual(sorted(p.name for p in (out / "logos").iterdir()), sorted(["geely-dark.svg", "geely-white.svg", "chery-color.png", "qdlink-white.svg"]))
        # on the Arabic page too, from its own depth
        root_ar, _ = parse((out / "ar" / "index.html").read_text(encoding="utf-8"))
        (img,) = root_ar.find(lambda n: n.attrs.get("data-logo") == "chery")[0].find(lambda n: n.tag == "img")
        self.assertEqual(img.attrs["src"], "../logos/chery-color.png")
        # the stylesheet shows the form that reads on the theme on show
        css = strip_comments(self.css)
        self.assertIn(".logo .on-light { display: var(--view-light); }", css)
        self.assertIn(".logo .on-dark { display: var(--view-dark); }", css)
        # a file that is not a slot's, or has a name of no variant, is refused rather than left out
        for bad in ("lada-white.svg", "geely.svg", "geely-blue.svg", "geely-white.gif"):
            with self.subTest(bad), tempfile.TemporaryDirectory() as d:
                (Path(d) / bad).write_text("<svg/>", encoding="utf-8")
                with self.assertRaises(SystemExit):
                    build.logo_files(d)
        # the repository holds only files the owner supplied, under site/logos/, in names the build accepts
        for path in (ROOT / "site" / "logos").iterdir():
            if path.name not in build.LOGO_SKIPPED:
                build.logo_files(ROOT / "site" / "logos")

    def test_every_supplied_logo_is_shown_with_its_name_and_carries_nothing_extra(self):
        """The logo files in site/logos/ are the owner's. Each one is on the home page in both languages, with the brand's
        name as its alt text and the size its file has; none holds metadata, a comment, a script or an address other than
        the SVG namespace. Their colours are the brands' own, so the colour test leaves site/logos/*.svg out on purpose
        (DESIGN.md says so)."""
        folder = ROOT / "site" / "logos"
        files = sorted(p for p in folder.iterdir() if p.name not in build.LOGO_SKIPPED)
        self.assertGreaterEqual(len(files), 18)
        with tempfile.TemporaryDirectory() as tmp:
            out = build.build(Path(tmp) / "real", logos=folder)
            for lang in LANGS:
                root = parse((out / build.PAGES[("home", lang)]).read_text(encoding="utf-8"))[0]
                shown = {}
                for img in root.find(lambda n: n.tag == "img" and n.attrs.get("src", "").split("/")[-2:-1] == ["logos"]):
                    shown[img.attrs["src"].split("/")[-1]] = img
                self.assertEqual(sorted(shown), [p.name for p in files], f"{lang}: a logo file is not shown, or is shown twice over")
                for name, img in shown.items():
                    with self.subTest(lang=lang, logo=name):
                        slot = name.rsplit("-", 1)[0]
                        self.assertEqual(img.attrs["alt"], build.LOGOS[slot])
                        width, height = build.image_size(folder / name)
                        self.assertEqual((float(img.attrs["width"]), float(img.attrs["height"])), (round(width, 2), round(height, 2)))
                        self.assertTrue((out / "logos" / name).is_file())
            self.assertFalse((out / "logos" / "README.md").exists())
        for path in files:
            with self.subTest(file=path.name):
                text = path.read_text(encoding="utf-8")
                self.assertNotRegex(text, r"<metadata|<!--|<script|<foreignObject|<image|<style|\son\w+=|<!DOCTYPE|<\?xml", "extra content")
                self.assertEqual(re.findall(r"https?://[^\s\"'<>)]+", text), ["http://www.w3.org/2000/svg"], "an address other than the SVG namespace")
                self.assertNotIn("href", text)
                self.assertTrue(text.lstrip().startswith("<svg "))
                self.assertIn("viewBox=", text)
        # the white form reads on the dark theme and the dark form on the light one: each slot has both
        slots = {p.name.rsplit("-", 1)[0] for p in files}
        for slot in slots:
            self.assertEqual(sorted(p.name for p in files if p.name.rsplit("-", 1)[0] == slot), [f"{slot}-dark.svg", f"{slot}-white.svg"])

    def test_nothing_moves_unless_the_reader_allows_it(self):
        """Every animation, and smooth scrolling, sits inside prefers-reduced-motion: no-preference. The car's line ends after
        a few turns and stays under five seconds in all. One animation may loop for ever, by the owner's decision (it fails
        WCAG 2.2.2, which DESIGN.md says): the flow on the hero arrows, and nothing else."""
        css = strip_comments(self.css)
        self.assertNotRegex(css, r"Infinity|animation-iteration-count")
        blocks = re.findall(r"@media \(prefers-reduced-motion: no-preference\) \{(.*?)\n\}", css, re.S)
        guarded = "".join(blocks)
        self.assertTrue(guarded)
        outside = css
        for block in blocks:
            outside = outside.replace(block, "")
        # the endless animation: only in the guard, and only on the arrow layer
        self.assertNotIn("infinite", outside, "an endless animation outside prefers-reduced-motion: no-preference")
        endless = re.findall(r"([^{}]+)\{[^{}]*\binfinite\b[^{}]*\}", guarded)
        self.assertEqual([selector.strip() for selector in endless], [".ln::before"], "an endless animation on something other than the arrow layer")
        self.assertNotIn(".ln::before", outside, "the arrow layer is drawn outside the guard, so reduced motion would still show it")
        self.assertNotIn("flow-x", re.sub(r"@keyframes flow-x \{[^\n]*\n", "", outside))
        self.assertIn("flow-y", guarded)
        self.assertNotRegex(outside, r"animation\s*:|animation-name|scroll-behavior\s*:\s*smooth|transition\s*:")
        for duration, count in re.findall(r"animation\s*:\s*\w+\s+(\d+)ms\s+\w+\s+(\d+)\s*;", guarded):
            self.assertLessEqual(int(duration) * int(count), 5000)
        self.assertRegex(guarded, r"\.car \.busy::after \{ animation: pass 2400ms linear 2; \}")
        # the script moves nothing either
        self.assertNotRegex(self.js, r"setInterval|requestAnimationFrame|\.animate\(|setTimeout")
        # without motion the white part of the car's line still shows, at rest on the line
        self.assertRegex(outside, r"\.car \.busy::after \{[^}]*inset-inline-start: 22%; width: 30%;[^}]*background: #f4f4f5;")
        for lang in LANGS:
            self.assertEqual(len(self.home[lang].find(lambda n: "busy" in n.classes())), 1)

    def test_the_drawing_shows_the_apps_page_on_the_car_screen(self):
        """The name, the clock and the date, and the title over its line, in each language."""
        for lang, date in (("en", "Monday 28 December"), ("ar", "الاثنين، 28 ديسمبر")):
            with self.subTest(lang=lang):
                (car,) = self.home[lang].find(lambda n: "car" in n.classes())
                shown = {name: car.find(lambda n, name=name: name in n.classes())[0].text().strip() for name in ("name", "clock", "date")}
                self.assertEqual(shown, {"name": "Hopscreen", "clock": "10:24", "date": date})
                self.assertIn("Android", car.find(lambda n: "title" in n.classes())[0].text())
                self.assertEqual(car.find(lambda n: "ring" in n.classes()), [])

    def test_a_footer_link_never_wraps_alone(self):
        """The footer's links sit in a two-column grid, so the last one has a cell of its own rather than wrapping."""
        css = strip_comments(self.css)
        self.assertRegex(css, r"\.foot-links \{[^}]*display: grid; grid-template-columns: repeat\(2, minmax\(0, 1fr\)\)")
        for lang in LANGS:
            (links,) = self.home[lang].find(lambda n: "foot-links" in n.classes())
            self.assertEqual(len(links.find(lambda n: n.tag == "li")), 5)

    # ---- the "See it" gallery -------------------------------------------------------------------------------

    def gallery_panels(self, lang):
        """(kind, panel, strip) for the gallery's two panels on a home page."""
        out = []
        for kind in ("phone", "car"):
            (panel,) = self.home[lang].find(lambda n: n.attrs.get("id") == f"panel-{kind}")
            (strip,) = panel.find(lambda n: "reel" in n.classes())
            out.append((kind, panel, strip))
        return out

    def test_every_screenshot_exists_has_alt_in_its_language_the_real_size_and_no_metadata(self):
        shots = ROOT / "site" / "shots"
        names = build.shot_files()
        self.assertEqual(len(names), 2 * (7 * 2 + 2))
        for name in names:
            with self.subTest(name):
                chunks = [kind for kind, _ in webp_chunks(shots / name)]
                self.assertEqual(chunks, ["VP8 "], "a WebP chunk beyond the picture: EXIF, XMP or a colour profile")
                self.assertEqual(webp_size(shots / name), (1200, 540) if name.startswith("car-") else (450, 1000))
                self.assertLess((shots / name).stat().st_size, 60_000)
        for lang in LANGS:
            screens = 0
            for kind, panel, strip in self.gallery_panels(lang):
                for img in strip.find(lambda n: n.tag == "img"):
                    screens += 1
                    src = img.attrs["src"]
                    with self.subTest(lang=lang, src=src):
                        self.assertIn(f"-{lang}-", src, "a shot in the other language")
                        self.assertEqual((int(img.attrs["width"]), int(img.attrs["height"])), webp_size(self.out / "shots" / posixpath.basename(src)))
                        alt = img.attrs["alt"]
                        self.assertGreaterEqual(len(alt.split()), 4)
                        if lang == "ar":
                            self.assertTrue(ARABIC.search(alt), alt)
                        else:
                            self.assertFalse(ARABIC.search(alt), alt)
                        self.assertEqual(img.attrs.get("loading"), "lazy")
                        if kind == "phone":
                            self.assertTrue(src.endswith(f"-{lang}-light.webp"))
                            self.assertTrue(img.attrs["data-dark"].endswith(f"-{lang}-dark.webp"))
                            self.assertEqual(img.attrs["data-light"], src)
                        else:
                            self.assertTrue(src.endswith("-dark.webp"), "the car pages are always dark")
            self.assertEqual(screens, 9)
        # no captions: nothing in the strip but the pictures
        for _, _, strip in self.gallery_panels("en"):
            self.assertFalse(strip.find(lambda n: n.tag in ("figcaption", "p", "span", "h3")))

    def test_the_gallery_has_tabs_arrows_and_a_dot_for_each_screen(self):
        for lang in LANGS:
            root = self.home[lang]
            (tablist,) = root.find(lambda n: n.attrs.get("role") == "tablist")
            self.assertGreaterEqual(len(tablist.attrs["aria-label"].split()), 1)
            tabs = tablist.find(lambda n: n.attrs.get("role") == "tab")
            self.assertEqual([t.tag for t in tabs], ["button", "button"])
            self.assertEqual([t.attrs["aria-selected"] for t in tabs], ["true", "false"])
            self.assertEqual([t.attrs.get("tabindex") for t in tabs], [None, "-1"])
            for tab, (kind, panel, strip) in zip(tabs, self.gallery_panels(lang)):
                with self.subTest(lang=lang, kind=kind):
                    self.assertEqual(tab.attrs["aria-controls"], panel.attrs["id"])
                    self.assertEqual(panel.attrs["role"], "tabpanel")
                    self.assertEqual(panel.attrs["aria-labelledby"], tab.attrs["id"])
                    self.assertEqual(strip.attrs["tabindex"], "0", "a scroller the keyboard can reach")
                    self.assertGreaterEqual(len(strip.attrs["aria-label"].split()), 2)
                    items = strip.find(lambda n: n.tag == "li")
                    prev, = panel.find(lambda n: "reel-prev" in n.classes())
                    nxt, = panel.find(lambda n: "reel-next" in n.classes())
                    for button, label in ((prev, "see.prev_alt"), (nxt, "see.next_alt")):
                        self.assertEqual(button.tag, "button")
                        self.assertEqual(button.attrs["type"], "button")
                        self.assertEqual(html_unescape(button.attrs["aria-label"]), html_unescape(self.copy[lang][label]))
                    self.assertIn("disabled", prev.attrs, "no earlier screen at the start")
                    self.assertNotIn("disabled", nxt.attrs)
                    # a dot for each screen, each a labelled button, the first one the current one
                    dots = panel.find(lambda n: "dot" in n.classes())
                    self.assertEqual(len(dots), len(items))
                    self.assertTrue(all(d.tag == "button" and d.attrs["type"] == "button" and d.attrs["aria-label"] for d in dots))
                    self.assertEqual([d.attrs.get("aria-current") for d in dots], ["true"] + [None] * (len(items) - 1))
                    self.assertEqual(len({d.attrs["aria-label"] for d in dots}), len(dots))
                    self.assertEqual([i.classes() for i in items], [["is-on"]] + [[]] * (len(items) - 1))
                    # the arrows, the dots and the arrows' order in the row: previous, dots, next
                    (row,) = panel.find(lambda n: "reel-nav" in n.classes())
                    self.assertEqual([c.attrs.get("class", "").split()[0] for c in row.children if not isinstance(c, str)],
                                     ["reel-prev", "dots", "reel-next"])

    def test_the_gallery_works_without_javascript(self):
        """Without site.js both strips show, one after the other, each under its heading, as plain scrollers; the tabs, arrows
        and dots are shown only once site.js adds can-reel; nothing in the markup is hidden."""
        css = strip_comments(self.css)
        for lang in LANGS:
            for _, panel, _ in self.gallery_panels(lang):
                self.assertFalse(panel.find(lambda n: "hidden" in n.attrs))
                (title,) = panel.find(lambda n: "panel-title" in n.classes())
                self.assertEqual(title.tag, "h3")
        self.assertRegex(css, r"\n\.tabs \{ display: none;")
        self.assertRegex(css, r"\n\.can-reel \.tabs \{ display: inline-flex; \}")
        self.assertRegex(css, r"\n\.reel-nav \{ display: none;")
        self.assertRegex(css, r"\n\.can-reel \.reel-nav \{ display: flex; \}")
        self.assertRegex(css, r"\.can-reel \.panel:not\(\.on\) \{ display: none; \}")
        self.assertRegex(css, r"\.can-reel \.panel-title \{ display: none; \}")
        # the dimmed neighbours need the script too: without it every shot shows at full size
        self.assertNotRegex(css.replace(".can-reel .reel > li", ""), r"\.reel > li\s*\{[^}]*(?:opacity|transform)")
        self.assertIn('classList.add("can-reel")', self.js)
        # a strip with no visible scroll bar, in both engines, still a native scroller
        self.assertRegex(css, r"\.reel \{[^}]*overflow: auto hidden;")
        self.assertRegex(css, r"\.reel \{[^}]*scrollbar-width: none;")
        self.assertRegex(css, r"\.reel::-webkit-scrollbar \{ display: none; \}")
        self.assertRegex(css, r"\.reel \{[^}]*scroll-snap-type: x mandatory;")
        self.assertNotRegex(css, r"scrollbar-width: (?:auto|thin)|overflow-x: scroll|overflow: scroll")

    def test_the_gallery_has_no_autoplay_and_smooth_scrolling_only_for_those_who_allow_motion(self):
        """No autoplay, and the focus style's scale and opacity change (and the smooth scrolling) sit inside
        prefers-reduced-motion: no-preference, so with reduced motion the change is instant."""
        css = strip_comments(self.css)
        self.assertNotRegex(self.js, r"setInterval|setTimeout|requestAnimationFrame|autoplay|\.animate\(")
        for lang in LANGS:
            self.assertNotRegex(squash(visible_text(self.home[lang])), r"autoplay")
            self.assertFalse(self.home[lang].find(lambda n: "autoplay" in n.attrs or "autoplay" in n.attrs.get("class", "")))
        blocks = "".join(re.findall(r"@media \(prefers-reduced-motion: no-preference\) \{(.*?)\n\}", css, re.S))
        self.assertRegex(blocks, r"\.can-reel \.reel > li \{ transition: transform 300ms ease, opacity 300ms ease; \}")
        self.assertRegex(blocks, r"\.reel \{ scroll-behavior: smooth; \}")
        outside = css
        for block in re.findall(r"@media \(prefers-reduced-motion: no-preference\) \{(.*?)\n\}", css, re.S):
            outside = outside.replace(block, "")
        self.assertNotRegex(outside, r"transition|(?<!over)scroll-behavior")
        # the focus style is scale and opacity only: no tilt, no depth
        focus = re.findall(r"\.reel > li[^{]*\{([^}]*)\}", css)
        self.assertTrue(any("scale(0.8)" in rule and "opacity: 0.45" in rule for rule in focus))
        self.assertNotRegex(css, r"perspective|rotate[XYZ3]|translate3d|preserve-3d")
        # the script asks for no smooth behaviour of its own: the stylesheet decides
        self.assertNotRegex(self.js, r"behavior")

    def test_the_tabs_are_small_and_the_gallery_style_plugs_in_at_one_hook(self):
        css = strip_comments(self.css)
        _, _, _, sizes, _ = design()
        front = design()[0]
        self.assertIn('tab-height: "32px"', front)
        self.assertRegex(css, r"--tab-height: 32px;")
        self.assertRegex(css, r"\.tab \{[^}]*min-height: var\(--tab-height\);[^}]*font: 500 var\(--fs-small\)")
        self.assertGreaterEqual(32, 24, "WCAG 2.5.8: at least 24px")
        self.assertRegex(css, r"\.dot \{ width: 24px; height: 24px;", "a dot's hit area is at least 24px")
        self.assertRegex(css, r"\.tab:focus-visible \{")
        for token in ("shot-phone", "shot-car", "shot-gap", "tab-height"):
            self.assertIn(token, front)
        # the hook: one block of the stylesheet and one function of the script
        self.assertEqual(self.css.count("STYLE HOOK"), 1)
        self.assertEqual(self.js.count("STYLE HOOK"), 1)
        self.assertEqual(len(re.findall(r"function place\(", self.js)), 1)
        self.assertIn("place(reel,", self.js)

    def test_the_gallery_follows_the_themes_switch_without_loading_both(self):
        """site.js swaps the phone shots' files for the shown theme, from data-light and data-dark; it switches the
        <picture> sources off, since those follow the system only; no image is preloaded."""
        self.assertRegex(self.js, r"MutationObserver\(syncShots\)")
        self.assertRegex(self.js, r'attributeFilter: \["data-theme"\]')
        self.assertIn('source.media = "not all"', self.js)
        self.assertNotRegex(self.js, r"new Image\(|\.srcset|preload")
        for lang in LANGS:
            self.assertFalse(self.home[lang].find(lambda n: n.tag == "link" and "shots/" in n.attrs.get("href", "")))
            for img in self.home[lang].find(lambda n: n.tag == "img" and "data-dark" in n.attrs):
                (picture,) = [n for n in self.home[lang].find(lambda x: x.tag == "picture") if img in n.children]
                (source,) = picture.find(lambda n: n.tag == "source")
                self.assertEqual(source.attrs["media"], "(prefers-color-scheme: dark)")
                self.assertEqual(source.attrs["srcset"], img.attrs["data-dark"])

    def test_the_readme_shows_the_shots_in_light_and_dark_with_the_same_alt_text(self):
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        en = self.copy_text("en")
        for screen in build.PHONE_SCREENS:
            with self.subTest(screen):
                match = re.search(rf'<picture><source media="\(prefers-color-scheme: dark\)" srcset="site/shots/{screen}-en-dark\.webp">'
                                  rf'<img src="site/shots/{screen}-en-light\.webp" alt="([^"]+)" width="150" height="333" /></picture>', readme)
                self.assertIsNotNone(match)
                self.assertEqual(html_unescape(match.group(1)), en[f"see.{screen}_alt"])
                self.assertTrue((ROOT / "site" / "shots" / f"{screen}-en-light.webp").is_file())
        for screen in build.CAR_SCREENS:
            with self.subTest(screen):
                match = re.search(rf'<img src="site/shots/{screen}-en-dark\.webp" alt="([^"]+)" width="400" height="180" />', readme)
                self.assertIsNotNone(match)
                self.assertEqual(html_unescape(match.group(1)), en[f"see.{screen.replace('-', '_')}_alt"])
        self.assertNotIn("-ar-", readme, "the README is English")
        self.assertLess(readme.index("## Screenshots"), readme.index("## Download"))

    # ---- the workflow, the README, the build --------------------------------------------------------------------

    def workflow(self):
        return (ROOT / ".github" / "workflows" / "pages.yml").read_text(encoding="utf-8")

    def test_the_workflow_rebuilds_when_a_file_the_build_reads_changes(self):
        workflow = self.workflow()
        for event in ("push", "pull_request"):
            paths = re.search(rf"\n  {event}:\n(?:    branches: \[main\]\n)?    paths:\n((?:      - .+\n)+)", workflow).group(1)
            patterns = [p.strip()[2:].strip('"') for p in paths.splitlines()]
            sources = [p.relative_to(ROOT).as_posix() for p in (ROOT / "site").rglob("*") if p.is_file()
                       and "__pycache__" not in p.parts]
            self.assertGreater(len(sources), 25)
            for source in sources:  # the build, its pages, styles, copy, fonts and logos, and the tests
                with self.subTest(event=event, source=source):
                    self.assertTrue(any(fnmatch.fnmatch(source, p) for p in patterns))
            self.assertTrue(any(fnmatch.fnmatch(".github/workflows/pages.yml", p) for p in patterns))
            # the tests read these from outside site/: the README, the logo, the user guide with its pictures, the
            # build page, and the workflows whose Gradle tasks the build page names
            for source in ("README.md", "docs/logo.svg", "docs/guide.md", "docs/guide.ar.md", "docs/assets/hero-en.png",
                           "docs/building.md", ".github/workflows/android-ci.yml", ".github/workflows/codeql.yml",
                           ".github/workflows/build-apk.yml"):
                with self.subTest(event=event, source=source):
                    self.assertTrue(any(fnmatch.fnmatch(source, p) for p in patterns))
        self.assertIn("\n  workflow_dispatch:\n", workflow)
        self.assertIn("branches: [main]", workflow)
        self.assertIn('python -m unittest discover -s site/tests -v', workflow)
        self.assertIn('python site/build.py _site --release "$RUNNER_TEMP/release"', workflow)
        # the build reads nothing outside site/ except the README the tests read and docs/logo.svg they compare
        text = (ROOT / "site" / "build.py").read_text(encoding="utf-8")
        self.assertNotRegex(text, r'ROOT / "(?!site"|_site")')

    def test_the_workflow_is_pinned_least_privileged_and_deploys_from_main_only(self):
        workflow = self.workflow()
        self.assertRegex(workflow, r"\npermissions: \{\}\n")
        self.assertRegex(workflow, r"\nconcurrency:\n  group: pages-")
        self.assertIn("cancel-in-progress: ${{ github.event_name == 'pull_request' }}", workflow)
        jobs = re.split(r"\n  (?=[\w-]+:\n    name:)", workflow.split("\njobs:\n", 1)[1])
        self.assertEqual(len(jobs), 3)
        for job in jobs:
            name = job.split(":", 1)[0]
            with self.subTest(job=name):
                self.assertRegex(job, r"timeout-minutes: \d+")
                self.assertRegex(job, r"\n    permissions:\n      [\w-]+: (?:read|write)")
                self.assertIn("step-security/harden-runner@", job)
                self.assertLess(job.index("step-security/harden-runner@"), min(i for i in (job.find("uses: actions/"), job.find("run:")) if i >= 0))
        # every action is pinned to a full commit SHA, with its version in a comment
        uses = re.findall(r"uses: ([\w./-]+)@(\S+)(.*)", workflow)
        self.assertGreaterEqual(len(uses), 6)
        for action, ref, rest in uses:
            with self.subTest(action=action):
                self.assertRegex(ref, r"[0-9a-f]{40}")
                self.assertRegex(rest, r"# v\d+\.\d+\.\d+")
        # the same pins as the repository's other workflows, so the one version of each is kept up to date together
        others = "".join(p.read_text(encoding="utf-8") for p in (ROOT / ".github" / "workflows").glob("*.yml") if p.name != "pages.yml")
        for action, ref, _ in uses:
            if f"{action}@" in others:
                self.assertIn(f"{action}@{ref}", others)
        by_name = {j.split(":", 1)[0]: j for j in jobs}
        deploy = by_name["deploy"]
        self.assertIn("if: github.ref == 'refs/heads/main' && github.event_name != 'pull_request'", deploy)
        self.assertIn("pages: write", deploy)
        self.assertIn("id-token: write", deploy)
        self.assertIn("name: github-pages", deploy)
        self.assertIn("needs: build", deploy)
        self.assertNotIn("pages: write", workflow.replace(deploy, ""))
        self.assertNotIn("id-token: write", workflow.replace(deploy, ""))
        self.assertIn("contents: read", by_name["build"])
        self.assertNotRegex(workflow, r"fetch-depth: 0|ref: stats|git (?:fetch|clone|checkout|pull)")
        self.assertIn("persist-credentials: false", workflow)
        # a pull request builds and tests; it never uploads or deploys
        self.assertIn("if: github.event_name != 'pull_request'\n        uses: actions/upload-pages-artifact@", workflow)

    def test_the_workflow_passes_the_counts_key_only_to_a_build_that_deploys(self):
        """The repository variable SITE_COUNTS_KEY reaches the build only on main, on a push or on the run a release
        starts, never on a pull request. It goes through the step's environment, never into the script's text."""
        workflow = self.workflow()
        self.assertEqual(workflow.count("vars.SITE_COUNTS_KEY"), 1)
        (step,) = re.findall(r"\n      - name: Build\n.*?\n(?=\n      - )", workflow, re.S)
        self.assertIn("COUNTS_KEY: ${{ github.ref == 'refs/heads/main' && (github.event_name == 'push' || "
                      "github.event_name == 'workflow_dispatch') && vars.SITE_COUNTS_KEY || '' }}", step)
        self.assertIn('run: python site/build.py _site --release "$RUNNER_TEMP/release" --counts-key "$COUNTS_KEY"', step)
        self.assertNotIn("pull_request", step.split("COUNTS_KEY:")[1].split("\n")[0])
        run = step.split("run:", 1)[1]
        self.assertNotIn("${{", run)

    def test_a_published_release_reaches_the_site(self):
        """A release runs the workflow on its tag, which the github-pages environment doesn't deploy from, so a job
        asks for a run on main; pre-releases leave the download alone. The build reads the latest release through the
        API, and its SHA256SUMS.txt only when GitHub has no digest of the APK; one that can't be read leaves a warning
        and the no-release wording."""
        workflow = self.workflow()
        self.assertIn("\n  release:\n    types: [published]\n", workflow)
        (job,) = re.findall(r"\n  on-main:\n.*?(?=\n\n  \w)", workflow, re.S)
        self.assertIn("if: github.event_name == 'release' && !github.event.release.prerelease", job)
        self.assertIn("actions: write", job)
        self.assertIn('gh workflow run pages.yml --ref main --repo "$GITHUB_REPOSITORY"', job)
        self.assertNotIn("actions: write", workflow.replace(job, ""))
        self.assertIn("if: github.event_name != 'release'", workflow.split("\n  build:\n")[1].split("\n    runs-on:")[0])
        (step,) = re.findall(r"\n      - name: Download the latest release.*?\n(?=\n      - )", workflow, re.S)
        self.assertIn('gh api "repos/$GITHUB_REPOSITORY/releases/latest" > "$folder/release.json"', step)
        self.assertIn("""jq -e '[.assets[] | select(.name | endswith(".apk")) | .digest] | all'""", step)
        self.assertIn('"repos/$GITHUB_REPOSITORY/releases/assets/$id"', step)
        self.assertEqual(step.count("::warning::"), 2)
        self.assertNotRegex(step, r"gh release download|curl|wget")
        self.assertIn("--release", workflow)

    def test_the_install_steps_are_on_the_page_in_both_languages_and_in_the_readme(self):
        """Install first (Install unknown apps, then Install), then the note on signing keys (a debug build must go
        first), before the app's own steps; the README says the same two things."""
        for lang in LANGS:
            text = squash(visible_text(self.home[lang]))
            for key in ("setup.s0", "setup.s0_text", "setup.s0_old"):
                with self.subTest(lang=lang, key=key):
                    self.assertIn(squash(re.sub(r"<[^>]+>", "", self.copy[lang][key])), text)
            self.assertLess(text.index(squash(self.copy[lang]["setup.s0"])), text.index(squash(self.copy[lang]["setup.s1"])))
        self.assertIn("Install unknown apps", self.copy["en"]["setup.s0_text"])
        self.assertIn("Install unknown apps", self.copy["ar"]["setup.s0_text"])
        self.assertIn("browser or Files app", self.copy["en"]["setup.s0_text"])
        self.assertIn("A debug build has a different key", self.copy["en"]["setup.s0_old"])
        self.assertIn("debug", self.copy["ar"]["setup.s0_old"])
        readme = squash((ROOT / "README.md").read_text(encoding="utf-8").replace('"', "\u201c", 1))
        for fact in ("Install unknown apps", "browser or Files app", "tap Install",
                     "Releases and previews are signed with the same key", "a newer one installs over an older one",
                     "A debug build has a different key", "uninstall it first"):
            with self.subTest(fact=fact):
                self.assertIn(fact, readme)
                self.assertIn(fact, squash(re.sub(r"<[^>]+>", "", " ".join(self.copy["en"][k] for k in ("setup.s0_text", "setup.s0_old")))).replace("\u201c", "").replace("\u201d", ""))

    def readme_cars(self):
        """The rows of the README's car table, as dictionaries keyed by the header."""
        lines = [l for l in (ROOT / "README.md").read_text(encoding="utf-8").splitlines() if l.startswith("| ")]
        cells = [[c.strip() for c in l.strip("|").split("|")] for l in lines]
        self.assertEqual(cells[0], ["Car", "Link type", "Cable or wireless", "Status"])
        return [dict(zip(cells[0], row)) for row in cells[1:]]

    def test_every_car_the_readme_reports_working_is_on_both_pages(self):
        """The README's car table is the site's list: each car, as the site names it (model, then year), is on the
        English and the Arabic home page, and the site names no car that the table does not have."""
        rows = self.readme_cars()
        cars = []
        for row in rows:
            self.assertIn(row["Status"], ("Reported working", "Tested with Hopscreen, December 2026"))
            if row["Car"].startswith("One other"):
                continue
            name = re.sub(r"\s*\(.*\)\s*$", "", row["Car"])
            year = re.match(r"(\d{4}) (.+)", name)
            car = f"{year.group(2)} {year.group(1)}" if year else name
            if car not in cars:
                cars.append(car)
        self.assertEqual(cars, ["Geely Emgrand 2027", "Geely Emgrand 2026", "Geely Atlas Pro 2023", "Livan X3 Pro",
                                "Chery Tiggo 8", "BAIC BJ30", "Changan CS35 Plus"])
        for lang in LANGS:
            text = squash(visible_text(self.home[lang]))
            for car in cars:
                with self.subTest(lang=lang, car=car):
                    self.assertIn(car, text)
        # the 2027 car: QDLink over cable, tested in December 2026, and nothing more (no head unit, no wireless)
        self.assertEqual(rows[0], {"Car": "2027 Geely Emgrand", "Link type": "QDLink", "Cable or wireless": "Cable",
                                   "Status": "Tested with Hopscreen, December 2026"})
        self.assertEqual(sum("2027" in row["Car"] for row in rows), 1)
        for lang in LANGS:
            row = next(n for n in self.home[lang].find(lambda n: "car-row" in n.classes() and "2027" in n.text()))
            self.assertEqual(len(row.find(lambda n: n.tag == "dt")), 1)
            self.assertIn("QDLink", row.text())
            self.assertNotIn("CarbitLink", row.text())
            self.assertNotRegex(row.text(), r"EC-KY|لاسلكي|wireless", "a claim the logs do not support")

    def test_the_readme_shows_the_logos_of_the_site_in_light_and_dark(self):
        """The logo row above the car table shows each reported make that has a file, and no make that is only likely
        to work: the dark file on the light theme and the white file on the dark theme."""
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        found = re.findall(r'<picture><source media="\(prefers-color-scheme: dark\)" srcset="site/logos/([a-z-]+)-white\.svg">'
                           r'<img src="site/logos/([a-z-]+)-dark\.svg" alt="([^"]+)" width="\d+" height="\d+" /></picture>', readme)
        self.assertEqual([slot for slot, _, _ in found], ["geely", "chery", "baic", "changan"])
        for white, dark, alt in found:
            with self.subTest(white):
                self.assertEqual(white, dark)
                self.assertEqual(alt, build.LOGOS[white])
                self.assertTrue((ROOT / "site" / "logos" / f"{white}-white.svg").is_file())
                self.assertTrue((ROOT / "site" / "logos" / f"{white}-dark.svg").is_file())
        self.assertEqual(readme.count("site/logos/"), 2 * len(found))
        self.assertLess(readme.index("## Will it work in my car?"), readme.index("site/logos/geely"))
        self.assertLess(readme.index("site/logos/changan"), readme.index("| Car |"))

    def test_readme_links_the_site_near_the_top(self):
        top = (ROOT / "README.md").read_text(encoding="utf-8").splitlines()[:25]
        self.assertTrue(any(build.URL in line for line in top))

    def test_build_uses_only_the_standard_library_and_never_fetches(self):
        for name in ("build.py", "art.py"):
            tree = ast.parse((ROOT / "site" / name).read_text(encoding="utf-8"))
            modules = {alias.name for node in ast.walk(tree) if isinstance(node, ast.Import) for alias in node.names}
            modules |= {node.module for node in ast.walk(tree) if isinstance(node, ast.ImportFrom)}
            with self.subTest(name):
                self.assertLessEqual({m.split(".")[0] for m in modules} - {"art"}, set(sys.stdlib_module_names))
                self.assertFalse({m for m in modules if m.split(".")[0] in ("http", "socket", "ssl", "subprocess", "ftplib")
                                  or m in ("urllib", "urllib.request")}, modules)
        for path in (ROOT / "site" / "tests").glob("*.py"):
            tree = ast.parse(path.read_text(encoding="utf-8"))
            modules = {alias.name for node in ast.walk(tree) if isinstance(node, ast.Import) for alias in node.names}
            modules |= {node.module for node in ast.walk(tree) if isinstance(node, ast.ImportFrom)}
            with self.subTest(path.name):
                self.assertLessEqual({m.split(".")[0] for m in modules} - {"support"}, set(sys.stdlib_module_names))


def png_chunks(data, kind):
    at, found = 8, []
    while at < len(data):
        size = struct.unpack(">I", data[at:at + 4])[0]
        if data[at + 4:at + 8] == kind:
            found.append(data[at + 8:at + 8 + size])
        at += 12 + size
    return found


def png_size_bytes(data):
    return struct.unpack(">II", data[16:24])


if __name__ == "__main__":
    unittest.main()
